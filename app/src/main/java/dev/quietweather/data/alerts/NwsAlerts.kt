package dev.quietweather.data.alerts

import dev.quietweather.model.Place
import dev.quietweather.model.WeatherAlert
import org.json.JSONObject

internal suspend fun fetchNws(place: Place, now: Long): List<WeatherAlert> = alertRequest(
    "https://api.weather.gov/alerts/active?point=${place.latitude},${place.longitude}",
    "application/geo+json",
) { input ->
    val features = JSONObject(input.reader(Charsets.UTF_8).readText()).getJSONArray("features")
    buildList {
        for (index in 0 until features.length()) {
            val feature = features.optJSONObject(index) ?: continue
            val fields = feature.optJSONObject("properties") ?: continue
            val type = fields.text("messageType")
            if (fields.text("status") != "Actual" || (type != "Alert" && type != "Update")) continue
            val event = fields.text("event") ?: continue
            val url = fields.text("@id") ?: feature.text("id")
            val id = fields.text("id") ?: url ?: continue
            val expires = alertTime(fields.text("expires"))
            val ends = alertTime(fields.text("ends"))
            if ((expires != null && expires <= now) || (ends != null && ends <= now)) continue
            add(WeatherAlert(
                id = id,
                event = event,
                headline = fields.text("headline") ?: event,
                description = fields.text("description").orEmpty(),
                instruction = fields.text("instruction"),
                severity = alertSeverity(fields.text("severity")),
                onset = alertTime(fields.text("onset")) ?: alertTime(fields.text("effective")),
                expires = if (expires != null && ends != null) minOf(expires, ends) else expires ?: ends,
                senderName = fields.text("senderName"),
                source = "NWS",
                url = url,
            ))
        }
    }
}

private fun JSONObject.text(key: String): String? = (opt(key) as? String)?.takeIf(String::isNotBlank)
