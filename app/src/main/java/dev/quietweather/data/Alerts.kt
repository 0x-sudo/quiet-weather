package dev.quietweather.data

import dev.quietweather.data.alerts.fetchMeteoAlarm
import dev.quietweather.data.alerts.fetchNws
import dev.quietweather.data.alerts.lunarDay
import dev.quietweather.model.Astro
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherAlert
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Active alerts for a place. US: NWS. Europe: MeteoAlarm. Elsewhere: empty list.
 * Must never throw: return empty list on any failure. Sorted by severity, then onset.
 */
object AlertsService {
    private data class Key(val place: Place, val locale: Locale)
    private data class Entry(val checked: Long, val alerts: List<WeatherAlert>)
    private val recent = LinkedHashMap<Key, Entry>(8, 0.75f, true)
    private val ttl = TimeUnit.MINUTES.toNanos(2)

    suspend fun fetch(place: Place): List<WeatherAlert> {
        if (place.latitude !in -90.0..90.0 || place.longitude !in -180.0..180.0) return emptyList()
        val key = Key(place, Locale.getDefault())
        val now = System.currentTimeMillis()
        synchronized(recent) {
            recent[key]?.takeIf { System.nanoTime() - it.checked < ttl }?.let { hit ->
                return hit.alerts.filter { it.expires == null || it.expires > now }
            }
        }
        val alerts = try {
            withTimeoutOrNull(8_000L) {
                val country = place.countryCode?.uppercase(Locale.ROOT)
                val fetched = if (country == "US" || (country == null && inUs(place))) {
                    fetchNws(place, now)
                } else {
                    fetchMeteoAlarm(place, country, now)
                }
                fetched.distinctBy(WeatherAlert::id).sortedWith(
                    compareBy<WeatherAlert> { it.severity }.thenBy { it.onset ?: Long.MAX_VALUE },
                )
            } ?: return emptyList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return emptyList()
        }
        synchronized(recent) {
            recent[key] = Entry(System.nanoTime(), alerts)
            if (recent.size > 8) recent.remove(recent.entries.first().key)
        }
        return alerts
    }

    private fun inUs(place: Place): Boolean {
        val (lat, lon) = place.latitude to place.longitude
        return (lat in 24.0..49.5 && lon in -125.0..-66.0) ||
            (lat in 51.0..72.0 && (lon in -180.0..-130.0 || lon in 172.0..180.0)) ||
            (lat in 18.5..22.5 && lon in -161.0..-154.5) ||
            (lat in 17.8..18.6 && lon in -67.4..-65.1)
    }
}

/**
 * Pure local astronomy (no network): moon phase/illumination, moonrise/moonset.
 */
object AstroCalc {
    /** Moon data for the given local date at the place. moonrise/moonset null when the event does not happen that day. */
    fun forDay(epochDay: Long, latitude: Double, longitude: Double, zone: ZoneId): Astro =
        lunarDay(epochDay, latitude, longitude, zone)

    /** Sun position 0..1 between sunrise and sunset (clamped), or null if night / unknown. */
    fun sunProgress(sunrise: Long?, sunset: Long?, now: Long): Float? {
        if (sunrise == null || sunset == null || sunrise >= sunset || now !in sunrise..sunset) return null
        return ((now.toDouble() - sunrise) / (sunset.toDouble() - sunrise)).toFloat().coerceIn(0f, 1f)
    }
}
