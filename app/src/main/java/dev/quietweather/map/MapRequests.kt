package dev.quietweather.map

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.GZIPInputStream
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.w3c.dom.Element

internal const val MAP_HOUR = 3_600_000L

/** Small metadata/forecast cache. MapLibre owns the tile cache and tile request lifecycle. */
internal class MapRequests(context: Context) {
    private val directory by lazy { File(context.cacheDir, "map-data") }
    internal val pointLock = Mutex()
    internal val pointCache = android.util.LruCache<String, Pair<PointForecast, Long>>(32)
    companion object {
        private val locks = Array(8) { Mutex() }
        private val io = Dispatchers.IO.limitedParallelism(4)
    }

    suspend fun text(
        url: String,
        ttl: Long,
        limit: Int = 512 * 1024,
        accept: String = "*/*",
        stale: Long = 24 * MAP_HOUR,
    ): String? = locks[Math.floorMod(url.hashCode(), locks.size)].withLock {
        withContext(io) {
            val name = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
                .take(16).joinToString("") { "%02x".format(it) }
            val file = File(directory, "$name.json")
            val cache = AtomicFile(file)
            val age = System.currentTimeMillis() - file.lastModified()
            fun saved(): String? = try {
                cache.readFully().toString(Charsets.UTF_8)
            } catch (_: IOException) {
                null
            }
            if (age in 0 until ttl) saved()?.let { return@withContext it }
            val fresh = requestMapText(url, limit, accept)
            if (fresh == null) return@withContext if (age in 0 until stale) saved() else null
            if (ttl > 0) {
                try {
                    val out = cache.startWrite()
                    try {
                        out.write(fresh.toByteArray())
                        cache.finishWrite(out)
                    } catch (_: IOException) {
                        cache.failWrite(out)
                    }
                    directory.listFiles { item -> item.extension == "json" }?.sortedByDescending { it.lastModified() }
                        ?.drop(64)?.forEach(File::delete)
                } catch (_: IOException) {
                    // A failed cache write must not discard a valid response.
                }
            }
            fresh
        }
    }

}

/** Called on an IO dispatcher. Close a blocked socket when its layer or viewport is replaced. */
internal suspend fun <T> mapConnection(url: String, read: (HttpURLConnection) -> T): T =
    suspendCancellableCoroutine { pending ->
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        pending.invokeOnCancellation {
            Dispatchers.IO.dispatch(EmptyCoroutineContext) { connection.disconnect() }
        }
        try {
            if (!pending.isActive) return@suspendCancellableCoroutine
            connection.connectTimeout = 7_000
            connection.readTimeout = 8_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "QuietWeather/0.1 (Android)")
            pending.resume(read(connection))
        } catch (e: Exception) {
            pending.resumeWithException(e)
        } finally {
            connection.disconnect()
        }
    }

internal fun HttpURLConnection.readMapBytes(limit: Int): ByteArray? = inputStream.use { raw ->
    val input = if (contentEncoding.equals("gzip", true)) GZIPInputStream(raw) else raw
    input.use {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = it.read(buffer)
            if (size < 0) break
            if (out.size() + size > limit) return null
            out.write(buffer, 0, size)
        }
        out.toByteArray()
    }
}

internal suspend fun requestMapText(
    url: String, limit: Int, accept: String = "*/*", onRateLimit: (HttpURLConnection) -> Unit = {},
): String? = try {
    mapConnection(url) { connection ->
        connection.setRequestProperty("Accept", accept)
        connection.setRequestProperty("Accept-Encoding", "gzip")
        when (connection.responseCode) {
            200 -> connection.readMapBytes(limit)?.toString(Charsets.UTF_8)
            429 -> { onRateLimit(connection); null }
            else -> null
        }
    }
} catch (_: IOException) {
    null
}

internal fun mapQuery(base: String, vararg values: Pair<String, String>): String =
    base + values.joinToString("&", prefix = "?") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }

internal inline fun <T> parseMapData(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

internal fun parseMapXml(text: String): Element {
    // The supported feeds do not use DTDs. Reject them before handing input to Android's parser.
    require(!text.contains("<!DOCTYPE", ignoreCase = true))
    return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(text.byteInputStream()).documentElement
}

internal fun Element.elements(tag: String): List<Element> =
    getElementsByTagNameNS("*", tag).let { children -> List(children.length) { children.item(it) as Element } }

internal fun Element.children(tag: String): List<Element> =
    (0 until childNodes.length).mapNotNull { (childNodes.item(it) as? Element)?.takeIf { e -> e.localName == tag } }

internal fun Element.value(tag: String): String? =
    children(tag).firstOrNull()?.textContent?.trim()?.takeIf(String::isNotEmpty)

internal fun epochMillis(value: String?): Long? = value?.let { parseMapData { Instant.parse(it).toEpochMilli() } }
