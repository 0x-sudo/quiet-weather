package dev.quietweather.data.net

import dev.quietweather.model.AlertSeverity
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherAlert
import dev.quietweather.model.WeatherBundle
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal object WeatherCache {
    private const val FORECAST = "forecast.json"
    private const val AIR = "air.json"
    private const val ALERTS = "alerts.json"
    private const val META = "meta.json"
    private const val BINARY = "bundle.qw"
    private val locks = Array(16) { Any() }
    private val memory = LinkedHashMap<File, WeatherBundle>(8, 0.75f, true)
    private fun lock(directory: File) = locks[directory.hashCode() and (locks.size - 1)]

    fun directory(filesDir: File, id: String): File {
        // Provider IDs are safe path components. Avoid starting the crypto provider on a cold widget read.
        val numericCity = id.length in 5..23 && id.startsWith("geo:") && (4 until id.length).all { id[it] in '0'..'9' }
        val name = if (numericCity || id == Place.CURRENT_ID) id else hashed(id)
        return File(filesDir, "weather/$name")
    }

    private fun hashed(id: String): String =
        MessageDigest.getInstance("SHA-256").digest(id.encodeToByteArray()).toHexString()

    private fun oldDirectory(directory: File): File =
        if (directory.name == Place.CURRENT_ID || directory.name.startsWith("geo:")) {
            File(directory.parentFile, hashed(directory.name))
        } else directory

    fun lastModified(directory: File): Long {
        synchronized(memory) { memory[directory]?.let { return it.fetchedAt } }
        return File(directory, BINARY).lastModified().takeIf { it != 0L }
            ?: File(legacyDirectory(oldDirectory(directory)), FORECAST).lastModified()
    }

    fun read(directory: File): WeatherBundle? {
        synchronized(memory) { memory[directory]?.let { return it } }
        return synchronized(lock(directory)) {
            synchronized(memory) { memory[directory]?.let { return it } }
            val bundle = try {
                val binary = File(directory, BINARY)
                if (binary.isFile) binary.inputStream().use(BundleSnapshot::read)
                else readLegacy(legacyDirectory(oldDirectory(directory)))
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: IllegalStateException) { // Invalid JSON token in a legacy response.
                null
            }
            bundle?.also { remember(directory, it) }
        }
    }

    private fun readLegacy(source: File): WeatherBundle? {
        val forecast = File(source, FORECAST)
        if (!forecast.isFile) return null
        val metadata = JSONObject(File(source, META).readText())
        val place = Place(
            id = metadata.getString("id"),
            name = metadata.getString("name"),
            region = metadata.string("region"),
            country = metadata.string("country"),
            countryCode = metadata.string("countryCode"),
            latitude = metadata.getDouble("latitude"),
            longitude = metadata.getDouble("longitude"),
            timezone = metadata.string("timezone"),
            isCurrentLocation = metadata.optBoolean("isCurrentLocation"),
        )
        val air = optional(source, AIR)?.let { raw -> optionalJson { OpenMeteo.parseAir(raw) } }
        val alerts = optional(source, ALERTS)?.let { raw -> optionalJson { parseAlerts(raw) } }.orEmpty()
        return OpenMeteo.parseForecast(forecast.readText(), place, metadata.getString("model"), metadata.getLong("fetchedAt"), air, alerts)
    }

    fun write(directory: File, bundle: WeatherBundle, valid: () -> Boolean) = synchronized(lock(directory)) {
        if (!valid()) throw IOException("Place cache cleared")
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Can't create weather cache")
        val stage = File(directory, "$BINARY.tmp")
        val binary = File(directory, BINARY)
        try {
            stage.outputStream().use { BundleSnapshot.write(it, bundle) }
            Files.move(stage.toPath(), binary.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            remember(directory, bundle)
        } finally {
            stage.delete()
        }
        val old = oldDirectory(directory)
        if (old != directory) {
            old.deleteRecursively()
        } else if (File(old, FORECAST).exists()) {
            for (name in listOf(FORECAST, AIR, ALERTS, META)) File(old, name).delete()
        }
        sibling(old, "previous").deleteRecursively()
        sibling(old, "stage").deleteRecursively()
        Unit
    }

    fun clear(directory: File, invalidate: () -> Unit = {}): Unit = synchronized(lock(directory)) {
        invalidate()
        synchronized(memory) { memory.remove(directory) }
        val old = oldDirectory(directory)
        sibling(old, "stage").deleteRecursively()
        sibling(old, "previous").deleteRecursively()
        if (old != directory) old.deleteRecursively()
        directory.deleteRecursively()
    }

    private fun legacyDirectory(directory: File): File =
        if (File(directory, FORECAST).isFile) directory else sibling(directory, "previous")

    private fun sibling(directory: File, suffix: String): File =
        File(directory.parentFile, "${directory.name}.$suffix")

    private fun remember(directory: File, bundle: WeatherBundle) = synchronized(memory) {
        memory[directory] = bundle
        if (memory.size > 8) memory.remove(memory.entries.first().key)
    }

    private fun optional(directory: File, name: String): String? = try {
        File(directory, name).takeIf(File::isFile)?.readText()
    } catch (_: IOException) {
        null
    }

    private inline fun <T> optionalJson(parse: () -> T): T? = try {
        parse()
    } catch (_: JSONException) {
        null
    }

    private fun parseAlerts(raw: String): List<WeatherAlert> {
        val alerts = JSONArray(raw)
        return buildList(alerts.length()) {
            for (index in 0 until alerts.length()) {
                val alert = alerts.getJSONObject(index)
                add(
                    WeatherAlert(
                        id = alert.getString("id"),
                        event = alert.getString("event"),
                        headline = alert.getString("headline"),
                        description = alert.getString("description"),
                        instruction = alert.string("instruction"),
                        severity = AlertSeverity.entries.firstOrNull { it.name == alert.string("severity") }
                            ?: AlertSeverity.UNKNOWN,
                        onset = if (alert.isNull("onset")) null else alert.getLong("onset"),
                        expires = if (alert.isNull("expires")) null else alert.getLong("expires"),
                        senderName = alert.string("senderName"),
                        source = alert.getString("source"),
                        url = alert.string("url"),
                    ),
                )
            }
        }
    }
}
