package dev.quietweather.map

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.pow

internal data class MapTile(val url: String, val maxZoom: Int, val size: Int = 256)
internal data class MapFrame(val time: Long, val tile: MapTile? = null)

internal const val GEOMET = "https://geo.weather.gc.ca/geomet"
private const val PRECIP = "GDPS_15km_Precip-Accum1h"
private const val WMS_PREFIX = "https://geo.weather.gc.ca/quiet-weather/capa24-interpolated/"
private const val RAIN_TILE_SIZE = 512
private const val RAIN_MAX_ZOOM = 7
internal const val RAIN_OPACITY = 0.70f
private const val GIBS = "https://gibs.earthdata.nasa.gov/wmts/epsg3857/best"
private const val TRUE_COLOR = "VIIRS_NOAA20_CorrectedReflectance_TrueColor"
private const val INFRARED = "GOES-East_ABI_Band13_Clean_Infrared"

internal val radarCoverage = MapTile(
    "https://tilecache.rainviewer.com/v2/coverage/0/512/{z}/{x}/{y}/0/0_0.png", 7, 512,
)

internal suspend fun MapRequests.precipitationFrames(now: Long): List<MapFrame>? {
    val xml = text("$GEOMET?service=WMS&version=1.3.0&request=GetCapabilities&layers=$PRECIP", 15 * 60_000)
        ?: return null
    return parseMapData {
        val layer = parseMapXml(xml).elements("Layer").first { it.value("Name") == PRECIP }
        val dimensions = layer.children("Dimension")
        val time = dimensions.first { it.getAttribute("name") == "time" }.textContent.trim()
        val run = epochMillis(dimensions.firstOrNull { it.getAttribute("name") == "reference_time" }?.getAttribute("default"))
        val nextHour = (now / MAP_HOUR + 1) * MAP_HOUR
        val earliest = maxOf(nextHour, run?.plus(MAP_HOUR) ?: nextHour)
        timeValues(time, earliest, now + 25 * MAP_HOUR).map { valid ->
            MapFrame(valid, MapTile("$WMS_PREFIX${run ?: 0}/$valid/{z}/{x}/{y}.png", RAIN_MAX_ZOOM, RAIN_TILE_SIZE))
        }
    }
}

/** GeoMet accepts EPSG:3857, but the native tile engine does not expand a BBOX placeholder. */
internal fun rewriteWeatherTile(url: String): String? {
    if (!url.startsWith(WMS_PREFIX)) return null
    val parts = url.removePrefix(WMS_PREFIX).removeSuffix(".png").split('/')
    if (parts.size != 5) return null
    val run = parts[0].toLongOrNull() ?: return null
    val valid = parts[1].toLongOrNull() ?: return null
    val z = parts[2].toIntOrNull()?.takeIf { it in 0..RAIN_MAX_ZOOM } ?: return null
    val count = 1 shl z
    val x = parts[3].toIntOrNull()?.takeIf { it in 0 until count } ?: return null
    val y = parts[4].toIntOrNull()?.takeIf { it in 0 until count } ?: return null
    val halfWorld = 20_037_508.342789244
    val width = 2 * halfWorld / 2.0.pow(z)
    val west = -halfWorld + x * width
    val north = halfWorld - y * width
    val bbox = listOf(west, north - width, west + width, north).joinToString(",")
    val values = arrayOf(
        "service" to "WMS", "version" to "1.3.0", "request" to "GetMap", "layers" to PRECIP,
        "styles" to "CAPA24-LINEAR", "crs" to "EPSG:3857", "bbox" to bbox,
        "width" to RAIN_TILE_SIZE.toString(), "height" to RAIN_TILE_SIZE.toString(),
        "INTERPOLATION" to "TRUE",
        "format" to "image/png", "transparent" to "true", "time" to Instant.ofEpochMilli(valid).toString(),
    )
    return if (run > 0) mapQuery(GEOMET, *values, "DIM_REFERENCE_TIME" to Instant.ofEpochMilli(run).toString())
    else mapQuery(GEOMET, *values)
}

internal suspend fun MapRequests.satelliteFrames(infrared: Boolean, now: Long): List<MapFrame>? {
    val layer = if (infrared) INFRARED else TRUE_COLOR
    val maxZoom = if (infrared) 6 else 9
    val matrix = "GoogleMapsCompatible_Level$maxZoom"
    val size = if (infrared) 12 else 3
    val today = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate()
    val start = today.minusDays(4).toString()
    val end = today.plusDays(1).toString()
    val xml = text("$GIBS/1.0.0/$layer/default/$matrix/all/$start--$end.xml", 20 * 60_000) ?: return null
    return parseMapData {
        parseMapXml(xml).elements("Domain")
            .flatMap { timeValues(it.textContent.trim(), now - 5 * 24 * MAP_HOUR, now) }
            .distinct().sorted().takeLast(size).map { valid ->
                val iso = Instant.ofEpochMilli(valid)
                val time = if (infrared) iso.truncatedTo(ChronoUnit.SECONDS).toString() else iso.toString().take(10)
                val extension = if (infrared) "png" else "jpeg"
                MapFrame(valid, MapTile("$GIBS/$layer/default/$time/$matrix/{z}/{y}/{x}.$extension", maxZoom))
            }
    }
}

private fun timeValues(text: String, earliest: Long, latest: Long): List<Long> = buildList {
    fun epoch(raw: String): Long? = epochMillis(raw)
        ?: parseMapData { LocalDate.parse(raw).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
    for (value in text.split(',')) {
        val parts = value.trim().split('/')
        val start = epoch(parts.first()) ?: continue
        if (parts.size != 3) {
            if (start in earliest..latest) add(start)
            continue
        }
        val end = minOf(epoch(parts[1]) ?: continue, latest)
        val step = parseMapData { java.time.Duration.parse(parts[2]).toMillis() }
            ?.takeIf { it >= 60_000L } ?: continue
        val skip = ((earliest - start + step - 1) / step).coerceAtLeast(0)
        var time = start + skip * step
        while (time <= end && size < 800) {
            add(time)
            time += step
        }
    }
}.distinct().sorted()
