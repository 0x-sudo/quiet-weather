package dev.quietweather.map

import android.os.SystemClock
import android.util.LruCache
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.maplibre.compose.resource.MapResourceError
import org.maplibre.compose.resource.MapResourceLoad
import org.maplibre.compose.resource.MapResourceLoadRequest
import org.maplibre.compose.resource.MapResourceProvider

/** Charge only network misses, across coverage, animation, snapshots and the manifest. */
internal object RainViewerTiles {
    private val starts = ArrayDeque<Long>(100)
    private var retryAt = 0L

    @Synchronized
    private fun reserve(now: Long): Long {
        while (starts.isNotEmpty() && now - starts.first() >= 60_000L) starts.removeFirst()
        val wait = maxOf(retryAt - now, if (starts.size >= 100) starts.first() + 60_000L - now else 0L)
        if (wait == 0L) starts.addLast(now)
        return wait
    }

    suspend fun awaitSlot() {
        while (true) {
            val wait = reserve(SystemClock.elapsedRealtime())
            if (wait == 0L) return
            delay(wait)
        }
    }

    @Synchronized
    fun rateLimited(connection: HttpURLConnection): Instant {
        val now = System.currentTimeMillis()
        val seconds = connection.getHeaderField("Retry-After")?.toLongOrNull()
        val millis = seconds?.coerceIn(1, Long.MAX_VALUE / 2000)?.times(1000L)
            ?: (connection.getHeaderFieldDate("Retry-After", now + 60_000L) - now).coerceAtLeast(1000L)
        retryAt = maxOf(retryAt, SystemClock.elapsedRealtime() + millis)
        return Instant.fromEpochMilliseconds(now + millis)
    }
}

internal const val MAP_MIN_ZOOM = 3.0

internal object MapResources {
    private const val PLANET = "https://tiles.openfreemap.org/planet"

    // Keep the low-resolution fallback within the map's supported zooms. A world tile
    // otherwise loads glyph ranges for distant labels before the local tiles arrive.
    private fun localFallback(data: ByteArray): ByteArray = try {
        val source = JSONObject(data.toString(Charsets.UTF_8))
        val minimum = minOf(MAP_MIN_ZOOM.toInt(), source.optInt("maxzoom", 22))
        if (source.optInt("minzoom") >= minimum) data
        else source.put("minzoom", minimum).toString().toByteArray(Charsets.UTF_8)
    } catch (_: JSONException) {
        data
    }

    // The renderer may request the same fresh tile again on the return leg of a pan.
    private val recent = object : LruCache<String, MapResourceLoad.Bytes>(512 * 1024) {
        override fun sizeOf(key: String, value: MapResourceLoad.Bytes) = value.bytes.size.coerceAtLeast(1)
    }
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    fun trim() = recent.evictAll()

    suspend fun warm(url: String) {
        withContext(Dispatchers.IO) { tile(url, null) }
    }

    val provider = MapResourceProvider(
        accepts = { it.url == PLANET || it.url.startsWith("https://tilecache.rainviewer.com/v2/") },
        load = { request ->
            if (request.loadingMethod == MapResourceLoadRequest.LoadingMethod.CacheOnly) {
                request.priorData?.let { MapResourceLoad.Bytes(it, request.priorEtag, modified = request.priorModified,
                    expires = request.priorExpires) } ?: MapResourceLoad.Failed(MapResourceError.Connection, "Not cached")
            } else tile(request.url, request)
        },
    )

    private suspend fun tile(url: String, request: MapResourceLoadRequest?): MapResourceLoad {
        val done = CompletableDeferred<Unit>()
        while (true) {
            val sameTile = pending.putIfAbsent(url, done) ?: break
            sameTile.await()
        }
        try {
            recent.get(url)?.let { hit ->
                if ((hit.expires?.toEpochMilliseconds() ?: 0L) > System.currentTimeMillis() &&
                    (request?.priorEtag == null || request.priorEtag == hit.etag)) return hit
                recent.remove(url)
            }
            val rainViewer = url != PLANET
            if (rainViewer) RainViewerTiles.awaitSlot()
            return try {
                mapConnection(url) { connection ->
                    request?.priorEtag?.let { connection.setRequestProperty("If-None-Match", it) }
                    request?.priorModified?.let { connection.ifModifiedSince = it.toEpochMilliseconds() }
                    val status = connection.responseCode
                    val directives = connection.getHeaderField("Cache-Control").orEmpty().lowercase().split(',').map { it.trim() }
                    val maxAge = directives.firstOrNull { it.startsWith("max-age=") }
                        ?.substringAfter('=')?.toLongOrNull()?.coerceIn(0, Int.MAX_VALUE.toLong())
                    val now = System.currentTimeMillis()
                    val age = connection.getHeaderFieldInt("Age", 0).coerceAtLeast(0) * 1000L
                    val responseTime = minOf(now - age, connection.date.takeIf { it > 0 } ?: now)
                    val expires = (maxAge?.let { responseTime + it * 1000L } ?: connection.expiration)
                        .takeIf { it > 0 }?.let(Instant::fromEpochMilliseconds)
                    val modified = connection.lastModified.takeIf { it > 0 }?.let(Instant::fromEpochMilliseconds)
                    when (status) {
                        200 -> connection.readMapBytes(2 * 1024 * 1024)?.let { bytes ->
                            val body = if (rainViewer) bytes else localFallback(bytes)
                            val response = MapResourceLoad.Bytes(body, connection.getHeaderField("ETag"),
                                "must-revalidate" in directives || "no-cache" in directives, modified, expires)
                            if (expires != null && !response.mustRevalidate && "no-store" !in directives &&
                                bytes.size <= recent.maxSize()) recent.put(url, response)
                            response
                        } ?: MapResourceLoad.Failed(MapResourceError.Other, "Tile exceeds size limit")
                        204, 404 -> MapResourceLoad.NoContent(modified, expires)
                        304 -> MapResourceLoad.NotModified(modified, expires)
                        429 -> MapResourceLoad.Failed(MapResourceError.RateLimit, "Rate limited",
                            if (rainViewer) RainViewerTiles.rateLimited(connection) else null)
                        else -> MapResourceLoad.Failed(if (status >= 500) MapResourceError.Server else MapResourceError.Other,
                            "HTTP $status")
                    }
                }
            } catch (_: IOException) {
                MapResourceLoad.Failed(MapResourceError.Connection, "Tile connection failed")
            }
        } finally {
            pending.remove(url, done)
            done.complete(Unit)
        }
    }
}
