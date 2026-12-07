package dev.quietweather.data

import android.content.Context
import dev.quietweather.data.net.OpenMeteo
import dev.quietweather.data.net.WeatherCache
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherBundle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Fetches Open-Meteo forecast, air quality and regional alerts. Shares results between app and widgets.
 */
object WeatherRepository {
    private const val APP_MAX_AGE = 15 * 60_000L
    private val refreshed = MutableSharedFlow<String>(extraBufferCapacity = 16)
    private data class PlaceKey(val app: Context, val deviceProtected: Boolean, val id: String)
    private fun key(context: Context, id: String) = PlaceKey(context.applicationContext, context.isDeviceProtectedStorage, id)
    private val refreshLocks = mutableMapOf<PlaceKey, RefreshLock>()

    private class RefreshLock {
        val mutex = Mutex()
        var users = 0
        @Volatile var cleared = false
        var place: Place? = null
        var model: String? = null
        var result: Result<WeatherBundle>? = null
    }

    /** Emits the placeId every time a bundle for that place is refreshed. */
    val updates: SharedFlow<String> = refreshed.asSharedFlow()

    /** Cached bundle (may be stale) or null. Disk read + parse: call off the main thread. */
    fun cached(context: Context, placeId: String): WeatherBundle? =
        WeatherCache.read(WeatherCache.directory(context.filesDir, placeId))

    /** Age check helper: true when there is no cache or it is older than maxAgeMillis. */
    fun isStale(context: Context, placeId: String, maxAgeMillis: Long = 15 * 60_000L): Boolean {
        val modified = WeatherCache.lastModified(WeatherCache.directory(context.filesDir, placeId))
        return modified == 0L || System.currentTimeMillis() - modified !in 0L..maxAgeMillis
    }

    /**
     * Fetch, write cache, emit update, return bundle. If force=false and cache is fresher than 15 min, return cache.
     * Forecast failure = failure. Air quality or alerts failure = bundle without them (never fail for those).
     */
    suspend fun refresh(context: Context, place: Place, force: Boolean = false): Result<WeatherBundle> =
        weatherResult { refreshPlace(context, place, force) }

    private suspend fun refreshPlace(context: Context, place: Place, force: Boolean): WeatherBundle {
        // Register before dispatch: an immediate network failure must also be shared with queued callers.
        val key = key(context, place.id)
        val refresh = synchronized(refreshLocks) {
            refreshLocks.getOrPut(key, ::RefreshLock).also { it.users++ }
        }
        return try {
            withContext(Dispatchers.IO) {
                refresh.mutex.withLock {
                    val directory = WeatherCache.directory(context.filesDir, place.id)
                    val model = SettingsStore.get(context).model.apiValue
                    check(!refresh.cleared) { "Place cache cleared" }
                    if (place == refresh.place && model == refresh.model) {
                        refresh.result?.let { return@withLock it.getOrThrow() }
                    }
                    if (!force) {
                        val age = System.currentTimeMillis() - WeatherCache.lastModified(directory)
                        val cached = if (age in 0L..APP_MAX_AGE) WeatherCache.read(directory) else null
                        if (cached != null && cached.model == model &&
                            cached.place == place.copy(timezone = place.timezone?.takeIf(String::isNotBlank) ?: cached.timezone) &&
                            System.currentTimeMillis() - cached.fetchedAt in 0L..APP_MAX_AGE
                        ) {
                            return@withLock cached
                        }
                    }
                    val result = weatherResult { fetch(directory, place, model, refresh) }
                    refresh.place = place
                    refresh.model = model
                    refresh.result = result
                    result.getOrThrow()
                }
            }
        } finally {
            synchronized(refreshLocks) {
                if (--refresh.users == 0 && refreshLocks[key] === refresh) refreshLocks.remove(key)
            }
        }
    }

    private suspend fun fetch(directory: File, place: Place, model: String, refresh: RefreshLock) = coroutineScope {
        val air = async(Dispatchers.Default) { weatherResult { OpenMeteo.parseAir(OpenMeteo.air(place)) }.getOrNull() }
        val alerts = async { AlertsService.fetch(place) }
        val forecast = withContext(Dispatchers.Default) {
            OpenMeteo.parseForecast(OpenMeteo.forecast(place, model), place, model, System.currentTimeMillis(), null, emptyList())
        }
        val bundle = forecast.copy(air = air.await(), alerts = alerts.await())
        WeatherCache.write(directory, bundle) { !refresh.cleared }
        refreshed.emit(place.id)
        bundle
    }

    /** City search via Open-Meteo geocoding (count=10). Place.id = "geo:<open-meteo id>". */
    suspend fun search(query: String, language: String = Locale.getDefault().language): Result<List<Place>> = weatherResult {
        if (query.isBlank()) return@weatherResult emptyList()
        val raw = OpenMeteo.search(query.trim(), language)
        withContext(Dispatchers.Default) { OpenMeteo.parseSearch(raw) }
    }

    /** Remove cached files for a place. */
    fun clear(context: Context, placeId: String) {
        val directory = WeatherCache.directory(context.filesDir, placeId)
        val key = key(context, placeId)
        WeatherCache.clear(directory) {
            synchronized(refreshLocks) { refreshLocks.remove(key)?.cleared = true }
        }
    }

    private inline fun <T> weatherResult(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }
}
