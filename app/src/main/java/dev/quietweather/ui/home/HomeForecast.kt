package dev.quietweather.ui.home

import dev.quietweather.model.Condition
import dev.quietweather.model.WeatherBundle
import java.time.Instant
import java.time.ZoneId

private const val QUARTER_HOUR = 15 * 60_000L
private const val HOUR = 4 * QUARTER_HOUR

internal data class HeaderPrecipitation(val at: Long, val snow: Boolean)

/** Uses the interval ending at each forecast timestamp, with 15-minute data taking priority. */
internal fun WeatherBundle.headerPrecipitation(now: Long, zone: ZoneId): HeaderPrecipitation? {
    val endOfDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    var minuteIndex = 0
    var hourIndex = 0
    var at = now
    if (current.condition.isPrecipitation || current.precipitationMm > 0) return null

    while (at < endOfDay && at - now <= 6 * HOUR) {
        while (minuteIndex < minutely15.size && minutely15[minuteIndex].time <= at) minuteIndex++
        while (hourIndex < hourly.size && hourly[hourIndex].time <= at) hourIndex++
        val nextMinute = minutely15.getOrNull(minuteIndex)?.takeIf { it.precipitationMm.isFinite() }
        val minute = nextMinute?.takeIf { it.time - QUARTER_HOUR <= at }
        val hour = hourly.getOrNull(hourIndex)?.takeIf { it.time - HOUR <= at }
        val amount = minute?.precipitationMm ?: hour?.precipitationMm ?: return null
        if (!amount.isFinite() || amount < 0) return null
        if (amount > 0) {
            if (at == now) return null
            return when (hour?.condition) {
                Condition.SNOW, Condition.HEAVY_SNOW, Condition.SNOW_GRAINS, Condition.SNOW_SHOWERS ->
                    HeaderPrecipitation(at, snow = true)
                Condition.DRIZZLE, Condition.FREEZING_DRIZZLE, Condition.RAIN, Condition.HEAVY_RAIN,
                Condition.FREEZING_RAIN, Condition.RAIN_SHOWERS, Condition.THUNDERSTORM,
                Condition.THUNDERSTORM_HAIL -> HeaderPrecipitation(at, snow = false)
                else -> null
            }
        }
        at = if (minute != null) minute.time else {
            val minuteStart = nextMinute?.time?.minus(QUARTER_HOUR)
            minOf(checkNotNull(hour).time, minuteStart ?: Long.MAX_VALUE)
        }
    }

    return null
}
