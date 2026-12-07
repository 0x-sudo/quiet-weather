package dev.quietweather.data.net

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONException
import org.json.JSONObject
import java.io.StringReader

/** The large arrays contain only numbers or null. NaN represents a missing sample. */
internal class ForecastSeries(private val columns: Map<String, DoubleArray>) {
    val times = columns["time"] ?: throw JSONException("Missing series time")
    operator fun get(key: String) = columns[key]
    fun number(key: String, index: Int) = columns[key].value(index)
    fun epochMillis(key: String, index: Int) = number(key, index)?.toLong()?.times(1000L)

    inline fun <T : Any> map(transform: ForecastSeries.(Int, Long) -> T?): List<T> = buildList(times.size) {
        for (i in times.indices) {
            val time = times[i]
            if (time.isFinite()) transform(i, time.toLong() * 1000L)?.let(::add)
        }
    }
}

internal fun DoubleArray?.value(index: Int): Double? = this?.getOrNull(index)?.takeIf(Double::isFinite)

internal class ForecastJson(
    val timezone: String,
    val offset: Int,
    val current: JSONObject,
    val hourly: ForecastSeries,
    val daily: ForecastSeries,
    val minutely: ForecastSeries?,
) {
    companion object {
        fun parse(raw: String): ForecastJson = JsonReader(StringReader(raw)).use { reader ->
            var zone: String? = null
            var offset: Int? = null
            var current: JSONObject? = null
            var hourly: ForecastSeries? = null
            var daily: ForecastSeries? = null
            var minutely: ForecastSeries? = null
            with(reader) {
                beginObject()
                while (hasNext()) {
                    when (nextName()) {
                        "timezone" -> zone = nextString()
                        "utc_offset_seconds" -> offset = nextInt()
                        "current" -> current = JSONObject().also { values ->
                            beginObject()
                            while (hasNext()) {
                                val key = nextName()
                                val value = number()
                                if (value.isFinite()) values.put(key, value)
                            }
                            endObject()
                        }
                        "hourly" -> hourly = series(384, 1024)
                        "daily" -> daily = series(16, 64)
                        "minutely_15" -> if (peek() == JsonToken.BEGIN_OBJECT) minutely = series(16, 1024) else skipValue()
                        else -> skipValue()
                    }
                }
                endObject()
            }
            ForecastJson(zone ?: throw JSONException("Missing timezone"), offset ?: throw JSONException("Missing UTC offset"),
                current ?: throw JSONException("Missing current weather"), hourly ?: throw JSONException("Missing hourly forecast"),
                daily ?: throw JSONException("Missing daily forecast"), minutely)
        }

        private fun JsonReader.series(expected: Int, max: Int): ForecastSeries? {
            val columns = HashMap<String, DoubleArray>()
            beginObject()
            while (hasNext()) {
                val key = nextName()
                if (peek() != JsonToken.BEGIN_ARRAY) {
                    skipValue()
                    continue
                }
                beginArray()
                var data = DoubleArray(columns["time"]?.size?.coerceAtLeast(1) ?: expected)
                var count = 0
                while (hasNext()) {
                    if (count == data.size) {
                        if (count == max) throw JSONException("Too many forecast steps")
                        data = data.copyOf(minOf(data.size * 2, max))
                    }
                    data[count++] = number()
                }
                endArray()
                columns[key] = if (count == data.size) data else data.copyOf(count)
            }
            endObject()
            return if ("time" in columns) ForecastSeries(columns) else null
        }

        private fun JsonReader.number(): Double = when (peek()) {
            JsonToken.NUMBER -> nextDouble()
            JsonToken.STRING -> nextString().toDoubleOrNull() ?: Double.NaN
            else -> { skipValue(); Double.NaN }
        }
    }
}
