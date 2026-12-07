package dev.quietweather.map

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import org.maplibre.spatialk.geojson.Position

/** NOAA fractional-year approximation. Altitude and sunset bearing are geometric. */
internal class MapSun(time: Long) {
    private val utc = Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC)
    private val minutes = utc.toLocalTime().toSecondOfDay() / 60.0
    private val gamma = 2 * PI / utc.toLocalDate().lengthOfYear() * (utc.dayOfYear - 1 + (minutes / 60 - 12) / 24)
    private val equation = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) -
        0.014615 * cos(2 * gamma) - 0.040849 * sin(2 * gamma))
    private val declination = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) -
        0.006758 * cos(2 * gamma) + 0.000907 * sin(2 * gamma) -
        0.002697 * cos(3 * gamma) + 0.00148 * sin(3 * gamma)

    fun altitude(position: Position): Double {
        val lat = Math.toRadians(position.latitude)
        val angle = Math.toRadians((minutes + equation) / 4 + position.longitude - 180)
        return Math.toDegrees(asin((sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(angle)).coerceIn(-1.0, 1.0)))
    }

    fun sunsetBearing(position: Position): Int? {
        val lat = Math.toRadians(position.latitude)
        val sunset = Math.toRadians(-0.833)
        val ratio = (sin(declination) - sin(lat) * sin(sunset)) / (cos(lat) * cos(sunset))
        return ratio.takeIf { it in -1.0..1.0 }?.let { (360 - Math.toDegrees(acos(it))).roundToInt() % 360 }
    }

    private fun eveningCrossing(position: Position, altitude: Double): Long? {
        val lat = Math.toRadians(position.latitude)
        val ratio = (sin(Math.toRadians(altitude)) - sin(lat) * sin(declination)) / (cos(lat) * cos(declination))
        if (ratio !in -1.0..1.0) return null
        val utcMinutes = 720 - 4 * position.longitude - equation + 4 * Math.toDegrees(acos(ratio))
        return utc.toLocalDate().toEpochDay() * 24 * MAP_HOUR + (utcMinutes * 60_000).roundToLong()
    }

    companion object {
        fun evening(position: Position, time: Long, zone: ZoneId): SolarEvening {
            val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
            val noon = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            val sun = MapSun(noon)
            fun crossing(altitude: Double): Long? {
                val event = sun.eveningCrossing(position, altitude) ?: return null
                val eventDay = Instant.ofEpochMilli(event).atZone(zone).toLocalDate()
                return event + (day.toEpochDay() - eventDay.toEpochDay()) * 24 * MAP_HOUR
            }
            return SolarEvening(crossing(6.0), crossing(-0.833), crossing(-4.0))
        }
    }
}

internal data class SolarEvening(val goldenStart: Long?, val sunset: Long?, val goldenEnd: Long?)
