package dev.quietweather.data.prefs

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.location.LocationManager.FUSED_PROVIDER
import android.location.LocationManager.GPS_PROVIDER
import android.location.LocationManager.NETWORK_PROVIDER
import android.location.LocationManager.PASSIVE_PROVIDER
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import dev.quietweather.data.LocationProvider
import dev.quietweather.data.PlacesStore
import dev.quietweather.model.Place
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume

private const val LOCATION_TIMEOUT_MS = 15_000L
private const val MAX_FIX_AGE_NANOS = 30 * 60 * 1_000_000_000L
private const val GEOCODE_TIMEOUT_MS = 3_000L
private const val CURRENT_LOCATION_NAME = "Current location"

private data class NamedFix(val elapsedNanos: Long, val locale: Locale, val place: Place)
@Volatile private var namedFix: NamedFix? = null

internal suspend fun locateDevice(context: Context): Result<Place> = withContext(Dispatchers.IO) {
    try {
        checkLocationPermission(context)
        val manager = checkNotNull(context.getSystemService(LocationManager::class.java)) { "Location is unavailable" }
        val fix = manager.findFix(context)
        val locale = Locale.getDefault()
        namedFix?.takeIf {
            it.elapsedNanos == fix.elapsedRealtimeNanos && it.locale == locale &&
                it.place.latitude == fix.latitude && it.place.longitude == fix.longitude
        }?.let {
            ensureActive()
            checkLocationPermission(context)
            PlacesStore.setCurrent(context, it.place)
            return@withContext Result.success(it.place)
        }
        val address = reverseGeocode(context, fix)
        ensureActive()
        checkLocationPermission(context)

        val place = Place(
            id = Place.CURRENT_ID,
            name = address?.locality ?: address?.subAdminArea ?: address?.adminArea ?: CURRENT_LOCATION_NAME,
            region = address?.adminArea,
            country = address?.countryName,
            countryCode = address?.countryCode,
            latitude = fix.latitude,
            longitude = fix.longitude,
            isCurrentLocation = true,
        )
        PlacesStore.setCurrent(context, place)
        if (address != null) namedFix = NamedFix(fix.elapsedRealtimeNanos, locale, place)
        Result.success(place)
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        Result.failure(e)
    }
}

private fun checkLocationPermission(context: Context) {
    if (!LocationProvider.hasPermission(context)) throw SecurityException("Location permission is required")
}

@SuppressLint("MissingPermission")
private suspend fun LocationManager.findFix(context: Context): Location {
    check(LocationManagerCompat.isLocationEnabled(this)) { "Location is off" }

    val all = allProviders
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(FUSED_PROVIDER)
        add(NETWORK_PROVIDER)
        add(GPS_PROVIDER)
        add(PASSIVE_PROVIDER)
    }
    val available = providers.filter { it in all }
    val newest = available.mapNotNull { provider -> tryProvider { getLastKnownLocation(provider) } }
        .maxByOrNull { it.elapsedRealtimeNanos }
    if (newest != null) {
        val age = SystemClock.elapsedRealtimeNanos() - newest.elapsedRealtimeNanos
        if (age in 0 until MAX_FIX_AGE_NANOS) return newest
    }

    val enabled = getProviders(true)
    val active = available.filter { it != PASSIVE_PROVIDER && it in enabled }
    val candidates = active.ifEmpty { available.filter { it in enabled } }
    check(candidates.isNotEmpty()) { "No location provider is available" }
    val fix = withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) currentFix(context, candidates) else legacyFix(candidates)
    }
    checkLocationPermission(context)
    check(LocationManagerCompat.isLocationEnabled(this)) { "Location is off" }
    return checkNotNull(fix) { "Could not get a location in time" }
}

@RequiresApi(Build.VERSION_CODES.R)
@SuppressLint("MissingPermission")
private suspend fun LocationManager.currentFix(context: Context, providers: List<String>): Location? {
    val fixes = Channel<Location?>(providers.size)
    val requests = providers.map { it to CancellationSignal() }
    try {
        for ((provider, signal) in requests) {
            val started = tryProvider {
                getCurrentLocation(provider, signal, context.mainExecutor) { fixes.trySend(it) }
            }
            if (started == null) fixes.trySend(null)
        }
        repeat(providers.size) { fixes.receive()?.let { return it } }
        return null
    } finally {
        requests.forEach { (_, signal) -> signal.cancel() }
        fixes.cancel()
    }
}

@SuppressLint("MissingPermission")
private suspend fun LocationManager.legacyFix(providers: List<String>): Location? {
    val fix = CompletableDeferred<Location>()
    val listener = LocationListenerCompat { location -> fix.complete(location) }
    try {
        var started = false
        for (provider in providers) {
            if (tryProvider { requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper()) } != null) {
                started = true
            }
        }
        return if (started) fix.await() else null
    } finally {
        tryProvider { removeUpdates(listener) }
    }
}

// A provider can disappear or reject coarse permission on older Android versions.
private inline fun <T> tryProvider(request: () -> T): T? = try {
    request()
} catch (_: IllegalArgumentException) {
    null
} catch (_: SecurityException) {
    null
}

private suspend fun reverseGeocode(context: Context, fix: Location): Address? = try {
    if (!Geocoder.isPresent()) null else {
        val geocoder = Geocoder(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            withTimeoutOrNull(GEOCODE_TIMEOUT_MS) { geocoder.asyncGeocode(fix) }
        } else geocoder.legacyGeocode(fix)
    }
} catch (_: IOException) {
    null
} catch (e: RuntimeException) {
    if (e is CancellationException) throw e
    null
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private suspend fun Geocoder.asyncGeocode(fix: Location): Address? = suspendCancellableCoroutine { continuation ->
    getFromLocation(fix.latitude, fix.longitude, 1, object : Geocoder.GeocodeListener {
        override fun onGeocode(addresses: MutableList<Address>) = continuation.resume(addresses.firstOrNull())
        override fun onError(errorMessage: String?) = continuation.resume(null)
    })
}

@Suppress("DEPRECATION")
private fun Geocoder.legacyGeocode(fix: Location): Address? =
    getFromLocation(fix.latitude, fix.longitude, 1)?.firstOrNull()
