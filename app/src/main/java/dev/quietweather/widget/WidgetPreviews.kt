package dev.quietweather.widget

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.text.format.DateFormat
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import dev.quietweather.R
import dev.quietweather.data.AppearancePrefs
import dev.quietweather.data.SettingsStore
import dev.quietweather.model.AirQuality
import dev.quietweather.model.Condition
import dev.quietweather.model.CurrentWeather
import dev.quietweather.model.DailyPoint
import dev.quietweather.model.HourlyPoint
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherBundle
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val previewLock = Mutex()
private val previewScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private var watchingConfiguration = false
private var completedToken: String? = null
private const val PREVIEW_BACKOFF_MS = 30 * 60_000L

@Synchronized
internal fun watchWidgetConfiguration(app: Context) {
    if (watchingConfiguration) return
    app.registerComponentCallbacks(object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            previewScope.launch { WidgetUpdater.updateAll(app) }
            publishWidgetPreviews(app)
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onLowMemory() = Unit
    })
    if (Build.VERSION.SDK_INT >= 35) {
        previewScope.launch {
            AppearancePrefs.settings(app).map { it.contrast }
                .distinctUntilChanged().drop(1).collect { publishWidgetPreviews(app) }
        }
    }
    watchingConfiguration = true
}

internal fun publishWidgetPreviews(context: Context) {
    if (Build.VERSION.SDK_INT < 35) return
    val app = context.applicationContext
    watchWidgetConfiguration(app)
    previewScope.launch {
        previewLock.withLock {
            val config = app.resources.configuration
            val wallpaperTone = widgetPaletteHash(app)
            val updated = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
            val nightMode = config.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val appearance = AppearancePrefs.settings(app).value
            val token = "$updated:$nightMode:${config.locales.toLanguageTags()}:$wallpaperTone:${appearance.contrast}"
            if (completedToken == token) return@withLock
            val prefs = widgetPreferences(app)
            val stale = WidgetKind.entries.filter { prefs.getString("preview_${it.name}", null) != token }
            if (stale.isEmpty()) {
                completedToken = token
                return@withLock
            }
            val now = System.currentTimeMillis()
            val pending = stale.filter { now - prefs.getLong("preview_limited_${it.name}", 0) !in 0 until PREVIEW_BACKOFF_MS }
            if (pending.isEmpty()) return@withLock
            val manager = GlanceAppWidgetManager(app)
            val changes = prefs.edit()
            var published = 0
            for (kind in pending) {
                try {
                    when (manager.setWidgetPreviews(kind.receiver.kotlin)) {
                        GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS -> {
                            changes.putString("preview_${kind.name}", token).remove("preview_limited_${kind.name}")
                            published++
                        }
                        GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_RATE_LIMITED ->
                            changes.putLong("preview_limited_${kind.name}", now)
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Log.w("QuietWeatherWidgets", "Could not publish ${kind.name} preview", exception)
                }
            }
            changes.apply()
            if (published == stale.size) completedToken = token
        }
    }
}

internal fun sampleWidgetWeather(context: Context): WidgetWeather {
    val zone = ZoneId.systemDefault()
    val date = LocalDate.now(zone)
    val now = date.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()
    val place = Place("sample", context.getString(R.string.widget_sample_place), countryCode = "PT",
        latitude = 38.72, longitude = -9.14)
    val current = CurrentWeather(
        now, 21.0, 20.0, 54, 11.0, true, Condition.PARTLY_CLOUDY, 2,
        0.0, 0.0, 0.0, 0.0, 40, 1020.0, 1020.0, 12.0, 15.0, 320, 10000.0, 3.0,
    )
    val conditions = listOf(Condition.PARTLY_CLOUDY, Condition.CLEAR, Condition.MAINLY_CLEAR,
        Condition.OVERCAST, Condition.RAIN_SHOWERS, Condition.PARTLY_CLOUDY, Condition.CLEAR)
    val hourly = conditions.mapIndexed { index, condition ->
        HourlyPoint(
            now + index * 3_600_000L, 21.0 + (index % 4), 20.0, 54, 11.0,
            listOf(10, 10, 5, 0, 20, 60, 20)[index], 0.0, 0.0, condition, 0,
            true, 40, 12.0, 15.0, 320, 10000.0, 3.0, 1020.0,
        )
    }
    val daily = conditions.mapIndexed { index, condition ->
        val day = date.plusDays(index.toLong())
        DailyPoint(
            day.toEpochDay(), condition, 0, 23.0 - index / 2, 14.0 + index % 3, 21.0, 13.0,
            day.atTime(7, 10).atZone(zone).toInstant().toEpochMilli(),
            day.atTime(18, 48).atZone(zone).toInstant().toEpochMilli(),
            41_880.0, null, 3.0, 0.0, 0.0, 0.0, 0.0, 20, 12.0, 15.0, 320,
        )
    }
    val air = AirQuality(now, 32, 18, null, null, null, null, null, null, null, 3.0, emptyList(), emptyList())
    val bundle = WeatherBundle(place, now, zone.id, 0, "sample", current, hourly, daily, emptyList(), air, emptyList())
    return WidgetWeather(WidgetConfig(null), null, bundle, SettingsStore.get(context).units, DateFormat.is24HourFormat(context), now)
}
