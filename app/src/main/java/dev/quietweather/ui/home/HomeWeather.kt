package dev.quietweather.ui.home

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.quietweather.data.LocationProvider
import dev.quietweather.data.PlacesStore
import dev.quietweather.data.SettingsStore
import dev.quietweather.data.WeatherRepository
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherBundle
import dev.quietweather.widget.WidgetUpdater
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class WeatherPage(
    val bundle: WeatherBundle? = null,
    val refreshing: Boolean = false,
    val failed: Boolean = false,
)

internal class HomeWeather(private val context: Context, private val scope: CoroutineScope, initial: WeatherBundle? = null) {
    private val emptyPage = WeatherPage()
    private val pages = ConcurrentHashMap<String, MutableState<WeatherPage>>()
    private val cacheLoads = mutableMapOf<String, Deferred<Unit>>()
    private val refreshing = mutableSetOf<String>()
    private val forceRequests = mutableSetOf<String>()

    var locationFailed by mutableStateOf(false)
        private set
    private var findingLocation = false

    init {
        initial?.let(::show)
    }

    private fun page(id: String) = pages.computeIfAbsent(id) { mutableStateOf(emptyPage) }

    operator fun get(placeId: String?): WeatherPage = placeId?.let { page(it).value } ?: emptyPage

    fun loadCache(placeId: String): Deferred<Unit> = cacheLoads.getOrPut(placeId) {
        scope.async { readCache(placeId) }
    }

    suspend fun watchUpdates() {
        WeatherRepository.updates.collect { if (it in cacheLoads) readCache(it) }
    }

    fun findLocation(retryWithoutFix: Boolean = false) {
        if (findingLocation) return
        findingLocation = true
        locationFailed = false
        scope.launch {
            try {
                locationFailed = CurrentLocation.find(context, retryWithoutFix) == null
            } finally {
                findingLocation = false
            }
        }
    }

    fun refresh(place: Place, force: Boolean = false) {
        val id = place.id
        var state by page(id)
        if (force && !state.refreshing) {
            forceRequests.add(id)
            state = state.copy(refreshing = true, failed = false)
        }
        if (!refreshing.add(id)) return
        scope.launch {
            try {
                loadCache(id).await()
                val target = if (place.isCurrentLocation && LocationProvider.hasPermission(context)) {
                    CurrentLocation.find(context) ?: place
                } else {
                    place
                }
                val cached = state.bundle
                val stale = withContext(Dispatchers.Default) {
                    cached == null || cached.model != SettingsStore.get(context).model.apiValue ||
                        cached.place != target.copy(timezone = target.timezone?.takeIf(String::isNotBlank) ?: cached.timezone) ||
                        WeatherRepository.isStale(context, id)
                }
                val forced = forceRequests.remove(id)
                if (stale || forced) {
                    state = state.copy(refreshing = true, failed = false)
                    WeatherRepository.refresh(context, target, force = forced)
                        .onSuccess { bundle ->
                            show(bundle)
                            scope.launch(Dispatchers.IO) {
                                try {
                                    WidgetUpdater.updateAll(context)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    Log.w("QuietWeather", "Widget update failed", failure)
                                }
                            }
                        }
                        .onFailure { state = state.copy(failed = true) }
                }
            } finally {
                refreshing.remove(id)
                forceRequests.remove(id)
                if (state.refreshing) state = state.copy(refreshing = false)
            }
        }
    }

    private suspend fun readCache(placeId: String) {
        withContext(Dispatchers.Default) { WeatherRepository.cached(context, placeId) }?.let(::show)
    }

    private fun show(bundle: WeatherBundle) {
        var state by page(bundle.place.id)
        if (bundle.fetchedAt > (state.bundle?.fetchedAt ?: Long.MIN_VALUE)) {
            state = state.copy(bundle = bundle, failed = false)
        }
    }
}

// Keep the location budget through activity recreation and share it with first-run discovery.
private object CurrentLocation {
    private const val INTERVAL_MILLIS = 15 * 60_000L
    private val mutex = Mutex()
    private var lastAttempt: Long? = null

    suspend fun find(context: Context, retryWithoutFix: Boolean = false): Place? = mutex.withLock {
        val saved = PlacesStore.find(context, Place.CURRENT_ID)
        val now = SystemClock.elapsedRealtime()
        val attemptedRecently = lastAttempt?.let { now - it < INTERVAL_MILLIS } ?: false
        if (!LocationProvider.hasPermission(context) || (attemptedRecently && !(retryWithoutFix && saved == null))) {
            return@withLock saved
        }
        lastAttempt = now
        LocationProvider.locate(context).getOrNull() ?: saved
    }
}
