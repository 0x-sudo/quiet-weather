package dev.quietweather.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

internal object Http {
    suspend fun get(url: String): String = withTimeoutOrNull(10_000L) {
        request(url) { connection ->
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept-Encoding", "gzip")

            val status = connection.responseCode
            if (status !in 200..299) {
                val body = try {
                    connection.errorStream?.let { stream ->
                        stream.use {
                            connection.decoded(stream).bufferedReader().use { reader ->
                                val buffer = CharArray(256)
                                val count = reader.read(buffer)
                                if (count > 0) String(buffer, 0, count).trim() else ""
                            }
                        }
                    }.orEmpty()
                } catch (_: IOException) {
                    ""
                }
                throw IOException(if (body.isEmpty()) "HTTP $status" else "HTTP $status: $body")
            }
            connection.inputStream.use { stream ->
                LimitedResponse(connection.decoded(stream), 2 * 1024 * 1024).bufferedReader().use { it.readText() }
            }
        }
    } ?: throw SocketTimeoutException("Weather request timed out")

    /** Abort an active socket when a search, refresh or optional feed is cancelled. */
    suspend fun <T> request(url: String, read: (HttpURLConnection) -> T): T = suspendCancellableCoroutine { caller ->
        val active = AtomicReference<HttpURLConnection?>()
        val task = FutureTask<Unit> {
            caller.resumeWith(runCatching {
                val connection = URI(url).toURL().openConnection() as HttpURLConnection
                active.set(connection)
                try {
                    if (!caller.isActive) throw CancellationException()
                    connection.setRequestProperty("User-Agent", "QuietWeather/0.1 (Android)")
                    read(connection)
                } finally {
                    active.set(null)
                    connection.disconnect()
                }
            })
        }
        caller.invokeOnCancellation {
            task.cancel(true)
            active.get()?.let { connection ->
                Dispatchers.IO.dispatch(caller.context) { connection.disconnect() }
            }
        }
        Dispatchers.IO.dispatch(caller.context, task)
    }

    private fun HttpURLConnection.decoded(stream: InputStream): InputStream =
        if ("gzip".equals(contentEncoding, ignoreCase = true)) GZIPInputStream(stream) else stream
}
