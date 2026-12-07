package dev.quietweather.data.alerts

import dev.quietweather.model.Astro
import dev.quietweather.model.MoonPhase
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

private const val RADIANS = PI / 180

internal fun lunarDay(epochDay: Long, latitude: Double, longitude: Double, zone: ZoneId): Astro {
    val date = LocalDate.ofEpochDay(epochDay)
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val noon = daysSinceJ2000(date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
    val moon = coordinates(noon)
    val solarAnomaly = (357.5291092 + 0.98560028 * noon) * RADIANS
    val solarLongitude = (280.46646 + 0.98564736 * noon +
        1.914602 * sin(solarAnomaly) + 0.019993 * sin(2 * solarAnomaly) +
        0.000289 * sin(3 * solarAnomaly)) * RADIANS
    val separation = (moon.longitude - solarLongitude) % (2 * PI)
    val age = (separation / (2 * PI) + 1) % 1
    val elongation = acos((cos(moon.latitude) * cos(separation)).coerceIn(-1.0, 1.0))
    val sunDistance = 149_598_000.0
    val phaseAngle = atan2(sunDistance * sin(elongation), moon.distance - sunDistance * cos(elongation))
    val fraction = (1 + cos(phaseAngle)) / 2
    val phase = MoonPhase.entries[(age * 8).roundToInt() % 8]

    var rise: Long? = null
    var set: Long? = null
    if (latitude in -90.0..90.0 && longitude in -180.0..180.0 && start < end) {
        val lat = latitude * RADIANS
        val lon = longitude * RADIANS
        var previous = start
        var previousAltitude = altitude(start, lat, lon)
        while (previous < end && (rise == null || set == null)) {
            val time = minOf(previous + 600_000, end)
            val elevation = altitude(time, lat, lon)
            if ((elevation >= 0) != (previousAltitude >= 0)) {
                val crossing = previous + ((time - previous) * previousAltitude /
                    (previousAltitude - elevation)).roundToLong()
                if (crossing < end) {
                    if (elevation > previousAltitude && rise == null) rise = crossing
                    if (elevation < previousAltitude && set == null) set = crossing
                }
            }
            previous = time
            previousAltitude = elevation
        }
    }
    return Astro(age, fraction, phase, rise, set)
}

private fun altitude(time: Long, latitude: Double, longitude: Double): Double {
    val days = daysSinceJ2000(time)
    val moon = coordinates(days)
    val obliquity = (23.439291 - 0.000000356 * days) * RADIANS
    val rightAscension = atan2(
        sin(moon.longitude) * cos(obliquity) - tan(moon.latitude) * sin(obliquity),
        cos(moon.longitude),
    )
    val declination = asin(
        sin(moon.latitude) * cos(obliquity) + cos(moon.latitude) * sin(obliquity) * sin(moon.longitude),
    )
    val hourAngle = (280.46061837 + 360.98564736629 * days) * RADIANS + longitude - rightAscension
    val elevation = asin((sin(latitude) * sin(declination) +
        cos(latitude) * cos(declination) * cos(hourAngle)).coerceIn(-1.0, 1.0))
    // Apparent upper limb at the horizon: parallax minus lunar semidiameter and refraction.
    val horizon = 0.7275 * asin(6378.14 / moon.distance) - 0.5667 * RADIANS
    return elevation - horizon
}

private fun daysSinceJ2000(epochMillis: Long): Double = epochMillis / 86_400_000.0 - 10_957.5

private data class LunarCoordinates(val longitude: Double, val latitude: Double, val distance: Double)

// Truncated Meeus lunar series (Astronomical Algorithms, chapter 47).
private fun coordinates(days: Double): LunarCoordinates {
    val elongation = (297.8501921 + 12.19074912 * days) * RADIANS
    val solarAnomaly = (357.5291092 + 0.98560028 * days) * RADIANS
    val anomaly = (134.9633964 + 13.06499295 * days) * RADIANS
    val latitudeArgument = (93.2720950 + 13.22935024 * days) * RADIANS
    val twiceElongation = 2 * elongation
    val meanLongitude = 218.3164477 + 13.17639648 * days
    val longitude = meanLongitude + 6.288774 * sin(anomaly) +
        1.274027 * sin(twiceElongation - anomaly) + 0.658314 * sin(twiceElongation) +
        0.213618 * sin(2 * anomaly) - 0.185116 * sin(solarAnomaly) -
        0.114332 * sin(2 * latitudeArgument) + 0.058793 * sin(twiceElongation - 2 * anomaly) +
        0.057066 * sin(twiceElongation - solarAnomaly - anomaly) +
        0.053322 * sin(twiceElongation + anomaly) + 0.045758 * sin(twiceElongation - solarAnomaly) -
        0.040923 * sin(solarAnomaly - anomaly) - 0.034720 * sin(elongation) -
        0.030383 * sin(solarAnomaly + anomaly)
    val latitude = 5.128122 * sin(latitudeArgument) + 0.280602 * sin(anomaly + latitudeArgument) +
        0.277693 * sin(anomaly - latitudeArgument) + 0.173237 * sin(twiceElongation - latitudeArgument) +
        0.055413 * sin(twiceElongation - anomaly + latitudeArgument) +
        0.046271 * sin(twiceElongation - anomaly - latitudeArgument) +
        0.032573 * sin(twiceElongation + latitudeArgument) + 0.017198 * sin(2 * anomaly + latitudeArgument)
    val distance = 385000.56 - 20905.355 * cos(anomaly) - 3699.111 * cos(twiceElongation - anomaly) -
        2955.968 * cos(twiceElongation) - 569.925 * cos(2 * anomaly)
    return LunarCoordinates(longitude * RADIANS, latitude * RADIANS, distance)
}
