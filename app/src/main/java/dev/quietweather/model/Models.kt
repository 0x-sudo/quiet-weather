package dev.quietweather.model

import java.time.LocalDate
import java.time.ZoneId

/** Weather condition mapped from WMO weather codes. */
enum class Condition {
    CLEAR, MAINLY_CLEAR, PARTLY_CLOUDY, OVERCAST, FOG,
    DRIZZLE, FREEZING_DRIZZLE, RAIN, HEAVY_RAIN, FREEZING_RAIN,
    SNOW, HEAVY_SNOW, SNOW_GRAINS, RAIN_SHOWERS, SNOW_SHOWERS,
    THUNDERSTORM, THUNDERSTORM_HAIL, UNKNOWN;

    val isPrecipitation: Boolean
        get() = when (this) {
            CLEAR, MAINLY_CLEAR, PARTLY_CLOUDY, OVERCAST, FOG, UNKNOWN -> false
            DRIZZLE, FREEZING_DRIZZLE, RAIN, HEAVY_RAIN, FREEZING_RAIN, SNOW, HEAVY_SNOW, SNOW_GRAINS,
            RAIN_SHOWERS, SNOW_SHOWERS, THUNDERSTORM, THUNDERSTORM_HAIL -> true
        }

    companion object {
        fun fromWmo(code: Int): Condition = when (code) {
            0 -> CLEAR
            1 -> MAINLY_CLEAR
            2 -> PARTLY_CLOUDY
            3 -> OVERCAST
            45, 48 -> FOG
            51, 53, 55 -> DRIZZLE
            56, 57 -> FREEZING_DRIZZLE
            61, 63 -> RAIN
            65 -> HEAVY_RAIN
            66, 67 -> FREEZING_RAIN
            71, 73 -> SNOW
            75 -> HEAVY_SNOW
            77 -> SNOW_GRAINS
            80, 81, 82 -> RAIN_SHOWERS
            85, 86 -> SNOW_SHOWERS
            95 -> THUNDERSTORM
            96, 99 -> THUNDERSTORM_HAIL
            else -> UNKNOWN
        }
    }
}

data class Place(
    val id: String,
    val name: String,
    val region: String? = null,
    val country: String? = null,
    val countryCode: String? = null,
    val latitude: Double,
    val longitude: Double,
    val timezone: String? = null,
    val isCurrentLocation: Boolean = false,
) {
    companion object {
        const val CURRENT_ID = "current"
    }
}

/** All temperatures °C, wind km/h, precipitation mm, snowfall cm, pressure hPa, visibility m. Times are epoch millis UTC. */
data class CurrentWeather(
    val time: Long,
    val temperatureC: Double,
    val apparentC: Double,
    val humidity: Int,
    val dewPointC: Double,
    val isDay: Boolean,
    val condition: Condition,
    val weatherCode: Int,
    val precipitationMm: Double,
    val rainMm: Double,
    val showersMm: Double,
    val snowfallCm: Double,
    val cloudCover: Int,
    val pressureHpa: Double,
    val surfacePressureHpa: Double,
    val windKmh: Double,
    val gustKmh: Double,
    val windDirectionDeg: Int,
    val visibilityM: Double?,
    val uvIndex: Double?,
)

data class HourlyPoint(
    val time: Long,
    val temperatureC: Double,
    val apparentC: Double,
    val humidity: Int = 0,
    val dewPointC: Double = temperatureC,
    val precipitationProbability: Int?,
    val precipitationMm: Double,
    val snowfallCm: Double = 0.0,
    val condition: Condition,
    val weatherCode: Int,
    val isDay: Boolean,
    val cloudCover: Int = 0,
    val windKmh: Double = 0.0,
    val gustKmh: Double = windKmh,
    val windDirectionDeg: Int = 0,
    val visibilityM: Double? = null,
    val uvIndex: Double? = null,
    val pressureHpa: Double = 1013.25,
)

/** 15-minute precipitation (nowcast). */
data class MinutelyPoint(
    val time: Long,
    val precipitationMm: Double,
)

data class DailyPoint(
    /** LocalDate.toEpochDay() in the place's time zone. */
    val epochDay: Long,
    val condition: Condition,
    val weatherCode: Int,
    val maxC: Double,
    val minC: Double,
    val apparentMaxC: Double,
    val apparentMinC: Double,
    val sunrise: Long?,
    val sunset: Long?,
    val daylightSeconds: Double,
    val sunshineSeconds: Double?,
    val uvIndexMax: Double?,
    val precipitationSumMm: Double,
    val rainSumMm: Double,
    val snowfallSumCm: Double,
    val precipitationHours: Double,
    val precipitationProbabilityMax: Int?,
    val windMaxKmh: Double,
    val gustMaxKmh: Double,
    val windDominantDeg: Int,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(epochDay)
}

enum class PollenType { ALDER, BIRCH, GRASS, MUGWORT, OLIVE, RAGWEED }

data class Pollen(val type: PollenType, val grainsPerM3: Double)

data class AqiPoint(val time: Long, val usAqi: Int?, val europeanAqi: Int?)

/** Pollutants in µg/m³ (carbon monoxide too). */
data class AirQuality(
    val time: Long,
    val usAqi: Int?,
    val europeanAqi: Int?,
    val pm25: Double?,
    val pm10: Double?,
    val ozone: Double?,
    val nitrogenDioxide: Double?,
    val sulphurDioxide: Double?,
    val carbonMonoxide: Double?,
    val dust: Double?,
    val uvIndex: Double?,
    /** Empty when the region has no pollen data. Only non-null values. */
    val pollen: List<Pollen>,
    /** Hourly AQI when supplied by the provider; current-only requests leave it empty. */
    val hourly: List<AqiPoint>,
)

enum class AlertSeverity { EXTREME, SEVERE, MODERATE, MINOR, UNKNOWN }

data class WeatherAlert(
    val id: String,
    val event: String,
    val headline: String,
    val description: String,
    val instruction: String?,
    val severity: AlertSeverity,
    val onset: Long?,
    val expires: Long?,
    val senderName: String?,
    /** e.g. "NWS", "MeteoAlarm". */
    val source: String,
    val url: String?,
)

enum class MoonPhase {
    NEW, WAXING_CRESCENT, FIRST_QUARTER, WAXING_GIBBOUS, FULL, WANING_GIBBOUS, LAST_QUARTER, WANING_CRESCENT
}

data class Astro(
    /** 0.0 = new moon, 0.5 = full moon, → 1.0 = next new moon. */
    val moonAge: Double,
    /** Illuminated fraction 0..1. */
    val moonIllumination: Double,
    val phase: MoonPhase,
    val moonrise: Long?,
    val moonset: Long?,
)

data class WeatherBundle(
    val place: Place,
    val fetchedAt: Long,
    /** IANA time zone of the place, from Open-Meteo `timezone=auto`. */
    val timezone: String,
    val utcOffsetSeconds: Int,
    /** Open-Meteo model api value used, e.g. "best_match". */
    val model: String,
    val current: CurrentWeather,
    /** Starts at local midnight of today; includes past hours of today. */
    val hourly: List<HourlyPoint>,
    /** Today first. */
    val daily: List<DailyPoint>,
    /** Next ~2-4 h; may be empty when the model has no 15-minute data. */
    val minutely15: List<MinutelyPoint>,
    val air: AirQuality?,
    val alerts: List<WeatherAlert>,
) {
    private val forecastZone by lazy(LazyThreadSafetyMode.PUBLICATION) { runCatching { ZoneId.of(timezone) }.getOrNull() }
    val zone: ZoneId get() = forecastZone ?: ZoneId.systemDefault()

    fun today(): DailyPoint? = daily.firstOrNull()

    /** Hours starting with the current hour. */
    fun hourlyFromNow(count: Int = 24, now: Long = System.currentTimeMillis()): List<HourlyPoint> {
        require(count >= 0)
        val start = (endOfHoursWhile { it <= now } - 1).coerceAtLeast(0)
        return hourly.subList(start, start + minOf(count, hourly.size - start))
    }

    fun hourlyForDay(epochDay: Long): List<HourlyPoint> {
        if (hourly.isEmpty()) return emptyList()
        // Reject out-of-range days before converting to LocalDate or epoch millis.
        if (epochDay !in (Math.floorDiv(hourly.first().time, 86_400_000L) - 1)..
            (Math.floorDiv(hourly.last().time, 86_400_000L) + 1)) return emptyList()
        val date = LocalDate.ofEpochDay(epochDay)
        val localZone = zone
        val start = date.atStartOfDay(localZone).toEpochSecond()
        val end = date.plusDays(1).atStartOfDay(localZone).toEpochSecond()
        return hourly.subList(
            endOfHoursWhile { Math.floorDiv(it, 1000L) < start },
            endOfHoursWhile { Math.floorDiv(it, 1000L) < end },
        )
    }

    /** First index after the matching prefix of a chronological series. */
    private inline fun endOfHoursWhile(matches: (Long) -> Boolean): Int {
        var low = 0
        var high = hourly.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (matches(hourly[mid].time)) low = mid + 1 else high = mid
        }
        return low
    }
}
