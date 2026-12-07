package dev.quietweather.data.alerts

import dev.quietweather.model.AlertSeverity
import dev.quietweather.data.net.Http
import dev.quietweather.data.net.LimitedResponse
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.Locale

internal suspend fun <T> alertRequest(
    url: String,
    accept: String,
    timeoutMs: Int = 6_000,
    parse: (InputStream) -> T,
): T = Http.request(url) { connection ->
    connection.connectTimeout = timeoutMs
    connection.readTimeout = timeoutMs
    connection.instanceFollowRedirects = false
    connection.setRequestProperty("Accept", accept)
    if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Alert feed unavailable")
    connection.inputStream.buffered().use { parse(LimitedResponse(it, 16 * 1024 * 1024)) }
}

internal fun alertTime(value: String?): Long? = try {
    value?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
} catch (_: DateTimeParseException) {
    null
}

internal fun alertSeverity(value: String?): AlertSeverity = when (value?.lowercase(Locale.ROOT)) {
    "extreme" -> AlertSeverity.EXTREME
    "severe" -> AlertSeverity.SEVERE
    "moderate" -> AlertSeverity.MODERATE
    "minor" -> AlertSeverity.MINOR
    else -> AlertSeverity.UNKNOWN
}
