package dev.quietweather.model

import android.icu.text.DisplayContext
import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import android.icu.util.ULocale
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class TempUnit { C, F }
enum class WindUnit { KMH, MS, MPH, KN, BEAUFORT }
enum class PrecipUnit { MM, IN }
enum class PressureUnit { HPA, INHG, MMHG }
enum class DistanceUnit { KM, MI }

data class UnitPrefs(
    val temp: TempUnit = TempUnit.C,
    val wind: WindUnit = WindUnit.KMH,
    val precip: PrecipUnit = PrecipUnit.MM,
    val pressure: PressureUnit = PressureUnit.HPA,
    val distance: DistanceUnit = DistanceUnit.KM,
    /** null = follow system setting. */
    val clock24: Boolean? = null,
)

/**
 * Formatting helpers used by app + widgets. Locale-aware (Locale.getDefault()).
 */
object Fmt {
    private val compass = arrayOf(
        "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
        "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW",
    )
    private val beaufortThresholds = intArrayOf(1, 6, 12, 20, 29, 39, 50, 62, 75, 89, 103, 118)

    /** "21°" (withUnit=false) or "21°C". Rounded half-up. */
    fun temp(celsius: Double, units: UnitPrefs, withUnit: Boolean = false): String =
        "${number(tempValue(celsius, units))}°${if (withUnit) units.temp.name else ""}"

    /** Rounded integer in the chosen unit. */
    fun tempValue(celsius: Double, units: UnitPrefs): Int {
        val value = if (units.temp == TempUnit.F) celsius * 9 / 5 + 32 else celsius
        val whole = value.toInt()
        if (whole == Int.MAX_VALUE || whole == Int.MIN_VALUE) return whole
        return when {
            value - whole >= 0.5 -> whole + 1
            whole - value >= 0.5 -> whole - 1
            else -> whole
        }
    }

    /** "12 km/h", "3 m/s", "8 mph", "6 kn", "Bft 3". */
    fun wind(kmh: Double, units: UnitPrefs): String = when (units.wind) {
        WindUnit.KMH -> "${number(kmh)} km/h"
        WindUnit.MS -> "${number(kmh / 3.6)} m/s"
        WindUnit.MPH -> "${number(kmh / 1.609344)} mph"
        WindUnit.KN -> "${number(kmh / 1.852)} kn"
        WindUnit.BEAUFORT -> "Bft ${number(beaufort(kmh))}"
    }

    /** 16-point compass label, e.g. "NNW". */
    fun windDirection(degrees: Int): String =
        compass[((Math.floorMod(degrees, 360) + 11.25) / 22.5).toInt() % compass.size]

    /** "2.4 mm" / "0.09 in"; "0 mm" for zero. */
    fun precip(mm: Double, units: UnitPrefs): String = when (units.precip) {
        PrecipUnit.MM -> "${number(mm, 1)} mm"
        PrecipUnit.IN -> "${number(mm / 25.4, 2)} in"
    }

    /** "1013 hPa" / "29.92 inHg" / "760 mmHg". */
    fun pressure(hpa: Double, units: UnitPrefs): String = when (units.pressure) {
        PressureUnit.HPA -> "${number(hpa)} hPa"
        PressureUnit.INHG -> "${number(hpa / 33.8638866667, 2)} inHg"
        PressureUnit.MMHG -> "${number(hpa / 1.33322387415)} mmHg"
    }

    /** "10 km" / "6.2 mi"; under 1 km show "800 m" / "0.5 mi". */
    fun distance(meters: Double, units: UnitPrefs): String = when {
        units.distance == DistanceUnit.MI -> "${number(meters / 1609.344, 1)} mi"
        meters < 1000 -> "${number(meters)} m"
        else -> "${number(meters / 1000, 1)} km"
    }

    fun percent(value: Int): String =
        formats().percent.format(value / 100.0)

    /** Clock time "3:45 PM" or "15:45" in the zone. use24 resolves units.clock24 ?: systemIs24. */
    fun time(epochMillis: Long, zone: ZoneId, units: UnitPrefs, systemIs24: Boolean): String =
        clock(epochMillis, zone, if (units.clock24 ?: systemIs24) "HH:mm" else "h:mm a")

    /** Compact hour label "3 PM" / "15". */
    fun hour(epochMillis: Long, zone: ZoneId, units: UnitPrefs, systemIs24: Boolean): String =
        clock(epochMillis, zone, if (units.clock24 ?: systemIs24) "HH" else "h a")

    /** "Mon"; "Today" handled by caller. */
    fun dayShort(epochDay: Long): String = formatter("EEE").format(LocalDate.ofEpochDay(epochDay))

    /** "Monday, 7 December". */
    fun dayLong(epochDay: Long): String =
        formatter("EEEE, d MMMM").format(LocalDate.ofEpochDay(epochDay))

    /** "20 min", "2 h", "13 h 42 min", or "<1 min". */
    fun duration(seconds: Double): String {
        val minutes = (seconds.coerceAtLeast(0.0) / 60).toLong()
        val remainder = minutes % 60
        return when {
            minutes == 0L -> "<${number(1)} min"
            minutes < 60 -> "${number(minutes)} min"
            remainder == 0L -> "${number(minutes / 60)} h"
            else -> "${number(minutes / 60)} h ${number(remainder)} min"
        }
    }

    /** "Just now", "5 min ago", "2 h ago", "Yesterday". */
    fun relative(epochMillis: Long, now: Long = System.currentTimeMillis()): String {
        val formatter = RelativeDateTimeFormatter.getInstance(
            ULocale.forLocale(Locale.getDefault()), null, RelativeDateTimeFormatter.Style.SHORT,
            DisplayContext.CAPITALIZATION_FOR_BEGINNING_OF_SENTENCE,
        )
        val minutes = (now.toDouble() - epochMillis).coerceAtLeast(0.0) / 60_000
        return when {
            minutes < 1 -> formatter.format(Direction.PLAIN, AbsoluteUnit.NOW)
            minutes < 60 -> formatter.format(minutes.toLong().toDouble(), Direction.LAST, RelativeUnit.MINUTES)
            minutes < 1440 -> formatter.format((minutes / 60).toLong().toDouble(), Direction.LAST, RelativeUnit.HOURS)
            else -> {
                val zone = ZoneId.systemDefault()
                val date = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
                val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                val days = ChronoUnit.DAYS.between(date, today)
                if (days == 1L) formatter.format(Direction.LAST, AbsoluteUnit.DAY)
                else formatter.format(days.toDouble(), Direction.LAST, RelativeUnit.DAYS)
            }
        }
    }

    /** Beaufort number 0..12 from km/h. */
    fun beaufort(kmh: Double): Int = beaufortThresholds.count { kmh >= it }

    private fun number(value: Number, digits: Int = 0): String = formats().number.apply {
        maximumFractionDigits = digits
    }.format(value)

    private fun clock(epochMillis: Long, zone: ZoneId, pattern: String): String =
        formatter(pattern).withZone(zone).format(Instant.ofEpochMilli(epochMillis))

    private fun formatter(pattern: String): DateTimeFormatter = formats().run {
        dates.getOrPut(pattern) { DateTimeFormatter.ofPattern(pattern, locale).withDecimalStyle(DecimalStyle.of(locale)) }
    }

    // NumberFormat is mutable. A worker must not change another worker's rounding or locale.
    private class Formats(val locale: Locale) {
        val number: NumberFormat = NumberFormat.getNumberInstance(locale).apply {
            isGroupingUsed = false
            roundingMode = RoundingMode.HALF_UP
        }
        val percent: NumberFormat by lazy(LazyThreadSafetyMode.NONE) { NumberFormat.getPercentInstance(locale) }
        val dates = mutableMapOf<String, DateTimeFormatter>()
    }
    private val localFormats = ThreadLocal<Formats>()

    private fun formats(): Formats {
        val locale = Locale.getDefault()
        return localFormats.get()?.takeIf { it.locale == locale } ?: Formats(locale).also(localFormats::set)
    }
}

/** AQI categories (US EPA scale; EU scale mapped to its own 6 bands). */
enum class AqiCategory { GOOD, MODERATE, UNHEALTHY_SENSITIVE, UNHEALTHY, VERY_UNHEALTHY, HAZARDOUS }

object AqiScale {
    fun us(aqi: Int): AqiCategory = when {
        aqi <= 50 -> AqiCategory.GOOD
        aqi <= 100 -> AqiCategory.MODERATE
        aqi <= 150 -> AqiCategory.UNHEALTHY_SENSITIVE
        aqi <= 200 -> AqiCategory.UNHEALTHY
        aqi <= 300 -> AqiCategory.VERY_UNHEALTHY
        else -> AqiCategory.HAZARDOUS
    }

    fun eu(aqi: Int): AqiCategory = when {
        aqi <= 20 -> AqiCategory.GOOD
        aqi <= 40 -> AqiCategory.MODERATE
        aqi <= 60 -> AqiCategory.UNHEALTHY_SENSITIVE
        aqi <= 80 -> AqiCategory.UNHEALTHY
        aqi <= 100 -> AqiCategory.VERY_UNHEALTHY
        else -> AqiCategory.HAZARDOUS
    }

    /** Standard EPA color for the category, ARGB. */
    fun colorArgb(category: AqiCategory): Int = when (category) {
        AqiCategory.GOOD -> 0xFF00E400.toInt()
        AqiCategory.MODERATE -> 0xFFFFFF00.toInt()
        AqiCategory.UNHEALTHY_SENSITIVE -> 0xFFFF7E00.toInt()
        AqiCategory.UNHEALTHY -> 0xFFFF0000.toInt()
        AqiCategory.VERY_UNHEALTHY -> 0xFF8F3F97.toInt()
        AqiCategory.HAZARDOUS -> 0xFF7E0023.toInt()
    }
}
