package dev.quietweather.map

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import dev.quietweather.model.Condition
import dev.quietweather.model.Place
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.maplibre.spatialk.geojson.Position

internal data class MapHour(
    val time: Long,
    val temp: Double?,
    val rainChance: Int?,
    val precipitation: Double?,
    val wind: Double?,
    val bearing: Int?,
    val condition: Condition,
    val daylight: Boolean,
    val sunshineSeconds: Double?,
)

internal data class PointForecast(val zone: String, val hours: List<MapHour>) {
    fun at(time: Long): MapHour? = hours.lastOrNull { it.time <= time && time - it.time < MAP_HOUR }

    fun nextSix(time: Long): List<MapHour> {
        val start = at(time)?.time ?: return emptyList()
        return hours.filter { it.time in start until start + 6 * MAP_HOUR }
    }
}

private const val FORECAST = "https://api.open-meteo.com/v1/forecast"
private const val POINT_FIELDS = "temperature_2m,precipitation_probability,precipitation,wind_speed_10m," +
    "wind_direction_10m,weather_code,is_day,sunshine_duration"

internal suspend fun MapRequests.points(places: List<Place>): List<PointForecast?>? {
    if (places.isEmpty()) return emptyList()
    require(places.size <= 8)
    val keys = places.map { "${coordinate(it.latitude)},${coordinate(it.longitude)}" }
    return pointLock.withLock {
        val now = android.os.SystemClock.elapsedRealtime()
        val found = keys.associateWith { key -> pointCache.get(key)?.takeIf { it.second > now }?.first }.toMutableMap()
        val missing = found.keys.filter { found[it] == null }.sorted()
        if (missing.isNotEmpty()) {
            val fetched = fetchPoints(missing)
            for ((i, key) in missing.withIndex()) {
                fetched?.getOrNull(i)?.let { result ->
                    found[key] = result
                    pointCache.put(key, result to now + 15 * 60_000L)
                }
            }
            if (fetched == null && found.values.all { it == null }) return@withLock null
        }
        keys.map(found::get)
    }
}

private suspend fun MapRequests.fetchPoints(coordinates: List<String>): List<PointForecast?>? {
    val url = mapQuery(
        FORECAST,
        "latitude" to coordinates.joinToString(",") { it.substringBefore(',') },
        "longitude" to coordinates.joinToString(",") { it.substringAfter(',') },
        "hourly" to POINT_FIELDS, "timezone" to "auto", "timeformat" to "unixtime",
        "past_days" to "3", "forecast_days" to "4",
    )
    val raw = text(url, ttl = 15 * 60_000L) ?: return null
    return withContext(Dispatchers.Default) {
        parseMapData {
            val values = responseRows(raw)
            coordinates.indices.map { index -> values.getOrNull(index)?.let(::pointForecast) }
        }
    }
}

private fun pointForecast(item: JSONObject): PointForecast? {
    val hourly = item.optJSONObject("hourly") ?: return null
    val time = hourly.optJSONArray("time") ?: return null
    val values = POINT_FIELDS.split(',').associateWith(hourly::optJSONArray)
    return PointForecast(item.optString("timezone", "UTC"), List(time.length()) { index ->
        fun number(key: String) = values[key]?.finite(index)
        MapHour(
            time = time.getLong(index) * 1000L,
            temp = number("temperature_2m"),
            rainChance = number("precipitation_probability")?.roundToInt()?.takeIf { it in 0..100 },
            precipitation = number("precipitation"),
            wind = number("wind_speed_10m"),
            bearing = number("wind_direction_10m")?.roundToInt(),
            condition = Condition.fromWmo(number("weather_code")?.roundToInt() ?: -1),
            daylight = number("is_day") != 0.0,
            sunshineSeconds = number("sunshine_duration"),
        )
    })
}

internal data class WindCell(val position: Position, val hours: Map<Long, WindVector>)
internal data class WindVector(val east: Double, val north: Double)
internal data class WindRegion(val latitudes: List<Double>, val longitudes: List<Double>)

internal fun longitudeNear(longitude: Double, reference: Double): Double =
    reference + ((longitude - reference + 180) % 360 + 360) % 360 - 180

internal fun windRegion(topLeft: Position, bottomRight: Position, centerLongitude: Double): WindRegion {
    fun axis(low: Double, high: Double, min: Double, max: Double, budget: Int): List<Double> {
        // Multiples of the model spacing keep small pans on the same cached grid.
        var step = 0.25
        while (high - low > step * (budget - 2)) step *= 2
        val first = floor(low / step).toInt()
        val last = maxOf(first + 1, ceil(high / step).toInt())
        return (first..last).map { (it * step).coerceIn(min, max) }.distinct()
    }
    val west = longitudeNear(topLeft.longitude, centerLongitude)
    var east = longitudeNear(bottomRight.longitude, centerLongitude)
    if (east < west) east += 360
    return WindRegion(
        axis(bottomRight.latitude, topLeft.latitude, -90.0, 90.0, 12),
        axis(west, east, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, 8),
    )
}

internal suspend fun MapRequests.wind(region: WindRegion): List<WindCell>? {
    // A native bounding-box response grows with area. Sample the same model at a fixed number of points.
    val positions = region.latitudes.flatMap { lat -> region.longitudes.map { lon -> Position(lon, lat) } }
    check(positions.size in 1..96)
    val url = mapQuery(
        FORECAST,
        "latitude" to positions.joinToString(",") { it.latitude.toString() },
        "longitude" to positions.joinToString(",") { longitudeNear(it.longitude, 0.0).toString() },
        "models" to "ecmwf_ifs025", "cell_selection" to "nearest",
        "hourly" to "wind_speed_10m,wind_direction_10m", "forecast_hours" to "14",
        "timeformat" to "unixtime",
    )
    val raw = text(url, 15 * 60_000L) ?: return null
    return withContext(Dispatchers.Default) {
        parseMapData {
            responseRows(raw).mapIndexedNotNull { index, item ->
                val position = positions.getOrNull(item.optInt("location_id", index)) ?: return@mapIndexedNotNull null
                val hourly = item.optJSONObject("hourly") ?: return@mapIndexedNotNull null
                val times = hourly.optJSONArray("time") ?: return@mapIndexedNotNull null
                val speeds = hourly.optJSONArray("wind_speed_10m") ?: return@mapIndexedNotNull null
                val directions = hourly.optJSONArray("wind_direction_10m") ?: return@mapIndexedNotNull null
                val hours = buildMap {
                    for (i in 0 until times.length()) {
                        val speed = speeds.finite(i) ?: continue
                        val from = directions.finite(i) ?: continue
                        val angle = Math.toRadians(from)
                        put(times.getLong(i) * 1000L, WindVector(-speed * kotlin.math.sin(angle), -speed * kotlin.math.cos(angle)))
                    }
                }
                WindCell(position, hours)
            }.takeIf { cells -> cells.any { it.hours.isNotEmpty() } }
        }
    }
}

private fun responseRows(raw: String): List<JSONObject> = when (val value = JSONTokener(raw).nextValue()) {
    is JSONArray -> (0 until value.length()).map { value.getJSONObject(it) }
    is JSONObject -> listOf(value)
    else -> emptyList()
}

private fun JSONArray.finite(index: Int) = optDouble(index).takeIf(Double::isFinite)
private fun coordinate(degrees: Double) = String.format(Locale.ROOT, "%.4f", degrees)

internal fun mapPoint(position: Position, name: String = "${coordinate(position.latitude)}, ${coordinate(position.longitude)}"): Place {
    val longitude = longitudeNear(position.longitude, 0.0)
    return Place(
        id = "map:${coordinate(position.latitude)}:${coordinate(longitude)}",
        name = name, latitude = position.latitude, longitude = longitude,
    )
}

internal suspend fun pointAddress(context: Context, position: Position): Address? = runInterruptible(Dispatchers.IO) {
    if (!Geocoder.isPresent()) return@runInterruptible null
    parseMapData {
        @Suppress("DEPRECATION")
        Geocoder(context).getFromLocation(position.latitude, mapPoint(position).longitude, 1)?.firstOrNull()
    }
}

internal fun distance(from: Place, to: Place): Double {
    val result = FloatArray(1)
    Location.distanceBetween(from.latitude, from.longitude, to.latitude, to.longitude, result)
    return result[0].toDouble()
}

internal enum class FinderMode { DRIER, SUNNIER }

internal data class NearbyMatch(val place: Place, val meters: Double, val difference: Double)

internal suspend fun MapRequests.findNearby(
    mode: FinderMode,
    baseline: Place,
    named: List<Place>,
    time: Long,
): List<NearbyMatch>? {
    val candidates = ArrayList<Place>(7)
    for ((place, meters) in named.map { it to distance(baseline, it) }.sortedBy { it.second }) {
        if (candidates.size == 7) break
        if (meters !in 1_500.0..200_000.0) continue
        if (candidates.any { it.name.equals(place.name, true) || distance(it, place) < 1_500.0 }) continue
        candidates.add(place)
    }
    if (candidates.isEmpty()) return emptyList()
    val forecasts = points(listOf(baseline) + candidates) ?: return null
    fun score(forecast: PointForecast?): Double? {
        val hours = forecast?.nextSix(time) ?: return null
        if (hours.size != 6 || abs(hours.first().time - time) >= MAP_HOUR) return null
        return when (mode) {
            FinderMode.DRIER -> hours.mapNotNull(MapHour::rainChance).takeIf { it.size == 6 }?.maxOrNull()?.toDouble()
            FinderMode.SUNNIER -> hours.mapNotNull(MapHour::sunshineSeconds).takeIf { it.size == 6 }?.sum()
        }
    }
    val base = score(forecasts.firstOrNull()) ?: return null
    val scores = candidates.mapIndexedNotNull { index, place ->
        val value = score(forecasts.getOrNull(index + 1)) ?: return@mapIndexedNotNull null
        val change = if (mode == FinderMode.DRIER) base - value else value - base
        NearbyMatch(place, distance(baseline, place), change)
    }
    if (scores.isEmpty()) return null
    val minimum = if (mode == FinderMode.DRIER) 15.0 else 1800.0
    return scores.filter { it.difference >= minimum }
        .sortedWith(compareByDescending<NearbyMatch> { it.difference }.thenBy { it.meters }).take(3)
}
