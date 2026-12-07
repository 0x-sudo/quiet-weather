package dev.quietweather.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MapTheme { THEMED, LIGHT, DARK, BRIGHT, FIORD }

enum class RadarColorScheme(val id: Int) { UNIVERSAL_BLUE(2) }

data class MapSettings(
    val theme: MapTheme = MapTheme.THEMED,
    val radarOpacity: Float = 0.75f,
    val radarColorScheme: RadarColorScheme = RadarColorScheme.UNIVERSAL_BLUE,
    val smooth: Boolean = true,
    val snow: Boolean = false,
)

object MapPrefs {
    private val defaults = MapSettings()
    private var stored: StoredMapSettings? = null

    @Synchronized
    fun settings(context: Context): StateFlow<MapSettings> = store(context).state

    fun get(context: Context): MapSettings = settings(context).value

    @Synchronized
    fun update(context: Context, transform: (MapSettings) -> MapSettings) {
        val store = store(context)
        val proposed = transform(store.state.value)
        store.update(proposed.copy(radarOpacity = opacityInRange(proposed.radarOpacity)))
    }

    private fun store(context: Context): StoredMapSettings = stored ?: StoredMapSettings(
        context.applicationContext.getSharedPreferences("map", Context.MODE_PRIVATE),
    ).also { stored = it }

    private fun opacityInRange(opacity: Float): Float =
        if (opacity.isNaN()) defaults.radarOpacity else opacity.coerceIn(0.4f, 1f)

    private class StoredMapSettings(private val prefs: SharedPreferences) {
        private val flow = MutableStateFlow(read())
        val state = flow.asStateFlow()

        fun update(settings: MapSettings) {
            if (settings == flow.value) return
            prefs.edit()
                .putString("theme", settings.theme.name)
                .putFloat("radarOpacity", settings.radarOpacity)
                .putString("radarColorScheme", settings.radarColorScheme.name)
                .putBoolean("smooth", settings.smooth)
                .putBoolean("snow", settings.snow)
                .apply()
            flow.value = settings
        }

        private fun read(): MapSettings {
            val values = prefs.all
            return MapSettings(
                theme = MapTheme.entries.firstOrNull { it.name == values["theme"] } ?: defaults.theme,
                radarOpacity = opacityInRange(values["radarOpacity"] as? Float ?: defaults.radarOpacity),
                radarColorScheme = RadarColorScheme.entries.firstOrNull { it.name == values["radarColorScheme"] }
                    ?: defaults.radarColorScheme,
                smooth = values["smooth"] as? Boolean ?: defaults.smooth,
                snow = values["snow"] as? Boolean ?: defaults.snow,
            )
        }
    }
}
