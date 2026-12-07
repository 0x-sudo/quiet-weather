package dev.quietweather.benchmark

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.quietweather.data.PlacesStore
import dev.quietweather.data.SettingsStore
import dev.quietweather.data.net.OpenMeteo
import dev.quietweather.data.net.WeatherCache
import dev.quietweather.model.Place
import org.json.JSONArray
import org.json.JSONObject

/** Shell-only receiver in the profile target APK. Never included in the released app. */
class ForecastFixture : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val hour = now / 3_600_000 * 3_600
        val day = hour / 86_400 * 86_400
        val places = listOf(
            Place("fixture", "Lisbon", latitude = 38.72, longitude = -9.14, timezone = "UTC"),
            Place("fixture-porto", "Porto", latitude = 41.15, longitude = -8.61, timezone = "UTC"),
        )
        val forecast = JSONObject().apply {
            put("timezone", "UTC")
            put("utc_offset_seconds", 0)
            put("current", JSONObject().put("time", hour).put("temperature_2m", 19).put("weather_code", 2))
            put("hourly", JSONObject().apply {
                put("time", JSONArray(List(384) { hour + 3600 * it }))
                put("temperature_2m", JSONArray(List(384) { 17 + it % 6 }))
                put("weather_code", JSONArray(List(384) { it % 4 }))
            })
            put("daily", JSONObject().apply {
                put("time", JSONArray(List(16) { day + 86_400 * it }))
                put("temperature_2m_min", JSONArray(List(16) { 12 + it % 3 }))
                put("temperature_2m_max", JSONArray(List(16) { 18 + it % 5 }))
                put("weather_code", JSONArray(List(16) { it % 4 }))
            })
        }.toString()
        SettingsStore.update(context) { it.copy(useCurrentLocation = false) }
        // The normal launcher opens the first saved place. Keep the test target deterministic.
        for (saved in PlacesStore.all(context)) PlacesStore.remove(context, saved.id)
        for (place in places) {
            PlacesStore.add(context, place)
            val bundle = OpenMeteo.parseForecast(forecast, place, "best_match", now, null, emptyList())
            WeatherCache.write(WeatherCache.directory(context.filesDir, place.id), bundle) { true }
            check(PlacesStore.find(context, place.id) == place)
        }
        // The benchmark force-stops the process; drain the stores' pending apply() writes.
        for (name in listOf("places", "settings")) {
            check(context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().commit())
        }
        resultCode = Activity.RESULT_OK
    }
}
