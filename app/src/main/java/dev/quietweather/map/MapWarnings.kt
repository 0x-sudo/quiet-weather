package dev.quietweather.map

import android.location.Address
import dev.quietweather.model.AlertSeverity
import dev.quietweather.model.Place
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.spatialk.geojson.Position
import org.w3c.dom.Element

internal data class MapWarning(
    val id: String,
    val title: String,
    val instruction: String?,
    val issue: Long?,
    val expiry: Long?,
    val severity: AlertSeverity,
    val source: String,
    val issuer: String?,
    val polygons: List<List<List<Position>>>,
)

internal suspend fun MapRequests.warnings(
    center: Position, address: Address?, fallback: Place?, now: Long,
): List<MapWarning>? {
    val local = fallback?.takeIf { distance(it, mapPoint(center)) < 250_000 }
    val country = (address?.countryCode ?: local?.countryCode)?.uppercase(Locale.ROOT)
    val warnings = when (country) {
        "US" -> nwsWarnings(center)
        in meteoCountries -> capWarnings(meteoCountries.getValue(checkNotNull(country)), address, now)
        null -> if (center.latitude in 26.0..47.0 && center.longitude in -120.0..-75.0) nwsWarnings(center) else null
        else -> null
    }
    return warnings?.filter { it.expiry == null || it.expiry > now }
        ?.distinctBy(MapWarning::id)?.sortedBy(MapWarning::severity)
}

private suspend fun MapRequests.nwsWarnings(position: Position): List<MapWarning>? {
    val point = String.format(Locale.ROOT, "%.3f,%.3f", position.latitude, position.longitude)
    val state = text("https://api.weather.gov/points/$point", 24 * MAP_HOUR, accept = "application/geo+json")
        ?.let { raw ->
            parseMapData {
                JSONObject(raw).getJSONObject("properties").getJSONObject("relativeLocation")
                    .getJSONObject("properties").getString("state").takeIf { it.matches(Regex("[A-Z]{2}")) }
            }
        }
    val area = if (state == null) "point=$point" else "area=$state"
    val raw = text(
        "https://api.weather.gov/alerts/active?$area", 5 * 60_000L, limit = 3 * 1024 * 1024,
        accept = "application/geo+json", stale = MAP_HOUR,
    ) ?: return null
    return parseMapData {
        val features = JSONObject(raw).getJSONArray("features")
        List(features.length()) { features.getJSONObject(it) }.mapNotNull { feature ->
            val data = feature.optJSONObject("properties") ?: return@mapNotNull null
            val id = data.string("id") ?: feature.string("id") ?: return@mapNotNull null
            MapWarning(
                id, data.string("headline") ?: data.string("event") ?: return@mapNotNull null,
                data.string("instruction") ?: data.string("description"),
                epochMillis(data.string("sent")), epochMillis(data.string("ends")) ?: epochMillis(data.string("expires")),
                severity(data.string("severity")), "NWS", data.string("senderName"), rings(feature.optJSONObject("geometry")),
            )
        }
    }
}

private const val METEO_ALARM = "https://feeds.meteoalarm.org"

private suspend fun MapRequests.capWarnings(country: String, address: Address?, now: Long): List<MapWarning>? {
    val raw = text("$METEO_ALARM/feeds/meteoalarm-legacy-atom-$country", 5 * 60_000L,
        limit = 6 * 1024 * 1024, stale = MAP_HOUR)
        ?: return null
    val capUrl = Regex("${Regex.escape(METEO_ALARM)}/api/v1/warnings/feeds-$country/[\\w-]+")
    val language = Locale.getDefault().language
    val names = listOfNotNull(address?.locality, address?.subAdminArea, address?.adminArea).filter { it.length >= 3 }
    return withContext(Dispatchers.Default) {
        val entries = parseMapData { parseMapXml(raw).elements("entry") } ?: return@withContext null
        val active = entries.filter { item ->
            item.value("status")?.equals("Actual", true) != false &&
                item.value("message_type")?.equals("Cancel", true) != true &&
                (epochMillis(item.value("expires")) ?: Long.MAX_VALUE) > now
        }
        val groups = active.groupBy { item ->
            item.children("link").firstOrNull { capUrl.matches(it.getAttribute("href")) }?.getAttribute("href")
                ?: item.value("identifier") ?: item.value("id")
        }
        val warnings = groups.mapNotNull { (id, group) ->
            if (id == null) return@mapNotNull null
            val nearby = group.firstOrNull { item ->
                val area = item.value("areaDesc").orEmpty()
                names.any { area.contains(it, ignoreCase = true) }
            }
            val best = nearby ?: group.first()
            capInfo(id, best, best.elements("polygon").mapNotNull(::capPolygon))?.let { it to (nearby != null) }
        }.sortedWith(compareByDescending<Pair<MapWarning, Boolean>> { it.second }.thenBy { it.first.severity })
        // shortcut: bound CAP detail requests; other active entries stay in the warning list.
        val (detailCandidates, remaining) = warnings.map { it.first }.partition { capUrl.matches(it.id) }
        val details = detailCandidates.take(24).map { fallback ->
            async {
                val detail = text(fallback.id, 10 * 60_000L, stale = MAP_HOUR)?.let { parseMapData { parseMapXml(it) } }
                    ?: return@async fallback
                if (detail.value("status")?.equals("Actual", true) == false ||
                    detail.value("msgType")?.equals("Cancel", true) == true ||
                    detail.value("scope")?.equals("Public", true) == false
                ) return@async null
                val info = detail.children("info")
                val localized = info.firstOrNull { it.value("language")?.startsWith(language) == true }
                    ?: info.firstOrNull { it.value("language")?.startsWith("en") == true } ?: info.firstOrNull()
                    ?: return@async fallback
                val geometry = localized.elements("polygon").mapNotNull(::capPolygon) +
                    localized.elements("circle").mapNotNull(::capCircle)
                capInfo(fallback.id, localized, geometry, detail.value("sent")) ?: fallback
            }
        }.awaitAll().filterNotNull()
        details + detailCandidates.drop(24) + remaining
    }
}

private fun capInfo(
    id: String, node: Element, polygons: List<List<List<Position>>>, sent: String? = null,
): MapWarning? {
    val title = node.value("headline") ?: node.value("title") ?: node.value("event") ?: return null
    return MapWarning(
        id, title, node.value("instruction") ?: node.value("description"),
        epochMillis(sent ?: node.value("sent") ?: node.value("effective") ?: node.value("published")),
        epochMillis(node.value("expires")), severity(node.value("severity")), "MeteoAlarm", node.value("senderName"), polygons,
    )
}

private fun capPolygon(node: Element): List<List<Position>>? {
    val ring = node.textContent.trim().split(Regex("\\s+")).mapNotNull { pair ->
        val values = pair.split(',')
        position(values.getOrNull(0)?.toDoubleOrNull(), values.getOrNull(1)?.toDoubleOrNull())
    }
    return ring.takeIf { it.size >= 3 }?.let { listOf(it) }
}

private fun capCircle(node: Element): List<List<Position>>? {
    val values = node.textContent.trim().split(Regex("[,\\s]+")).mapNotNull(String::toDoubleOrNull)
    if (values.size != 3) return null
    val center = position(values[0], values[1]) ?: return null
    val radius = values[2].takeIf { it in 0.01..1000.0 } ?: return null
    val lat = Math.toRadians(center.latitude)
    val lon = Math.toRadians(center.longitude)
    val angle = radius / 6371.0
    return listOf(List(48) { i ->
        val bearing = i * Math.PI / 24
        val y = kotlin.math.asin(kotlin.math.sin(lat) * kotlin.math.cos(angle) +
            kotlin.math.cos(lat) * kotlin.math.sin(angle) * kotlin.math.cos(bearing))
        val x = lon + kotlin.math.atan2(kotlin.math.sin(bearing) * kotlin.math.sin(angle) * kotlin.math.cos(lat),
            kotlin.math.cos(angle) - kotlin.math.sin(lat) * kotlin.math.sin(y))
        Position(longitude = (Math.toDegrees(x) + 540) % 360 - 180, latitude = Math.toDegrees(y))
    })
}

private fun rings(geometry: JSONObject?): List<List<List<Position>>> {
    val coordinates = geometry?.optJSONArray("coordinates") ?: return emptyList()
    fun polygon(value: JSONArray): List<List<Position>> =
        List(value.length()) { value.optJSONArray(it) }.filterNotNull().mapNotNull { ring ->
            List(ring.length()) { ring.optJSONArray(it) }.mapNotNull { p ->
                p?.let { position(it.optDouble(1), it.optDouble(0)) }
            }.takeIf { it.size >= 3 }
        }
    return when (geometry.optString("type")) {
        "Polygon" -> listOf(polygon(coordinates))
        "MultiPolygon" -> List(coordinates.length()) { coordinates.optJSONArray(it) }.filterNotNull().map(::polygon)
        else -> emptyList()
    }.filter { it.isNotEmpty() }
}

private fun position(lat: Double?, lon: Double?) =
    if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) Position(longitude = lon, latitude = lat)
    else null

private fun JSONObject.string(key: String) = optString(key).takeIf { it.isNotBlank() && it != "null" }

private fun severity(value: String?) = AlertSeverity.entries.firstOrNull { it.name.equals(value, true) } ?: AlertSeverity.UNKNOWN

private val meteoCountries = mapOf(
    "AD" to "andorra", "AT" to "austria", "BE" to "belgium", "BA" to "bosnia-herzegovina",
    "BG" to "bulgaria", "HR" to "croatia", "CY" to "cyprus", "CZ" to "czechia",
    "DK" to "denmark", "EE" to "estonia", "FI" to "finland", "FR" to "france",
    "DE" to "germany", "GR" to "greece", "HU" to "hungary", "IS" to "iceland",
    "IE" to "ireland", "IT" to "italy", "LV" to "latvia", "LT" to "lithuania",
    "LU" to "luxembourg", "MT" to "malta", "MD" to "moldova", "ME" to "montenegro",
    "NL" to "netherlands", "MK" to "republic-of-north-macedonia", "NO" to "norway",
    "PL" to "poland", "PT" to "portugal", "RO" to "romania", "RS" to "serbia",
    "SK" to "slovakia", "SI" to "slovenia", "ES" to "spain", "SE" to "sweden",
    "CH" to "switzerland", "UA" to "ukraine", "GB" to "united-kingdom",
)
