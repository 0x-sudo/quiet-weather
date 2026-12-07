package dev.quietweather.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ColorfulAccents { AUTO, ON, OFF }

enum class AppearanceContrast { STANDARD, MEDIUM, HIGH }

data class AppearanceSettings(
    // Default follows the phone's wallpaper colors exactly; users can opt in to weather accents.
    val colorfulAccents: ColorfulAccents = ColorfulAccents.OFF,
    val fontWeightAdjust: Int = 0,
    val fontWidth: Int = 100,
    val fontRoundness: Int = 100,
    val contrast: AppearanceContrast = AppearanceContrast.STANDARD,
) {
    private companion object {
        val weightRange = -100..200
        val widthRange = 90..115
        val roundnessRange = 0..100
    }

    internal fun normalized(): AppearanceSettings = copy(
        fontWeightAdjust = fontWeightAdjust.coerceIn(weightRange),
        fontWidth = fontWidth.coerceIn(widthRange),
        fontRoundness = fontRoundness.coerceIn(roundnessRange),
    )
}

object AppearancePrefs {
    private var store: Store? = null

    @Synchronized
    fun settings(context: Context): StateFlow<AppearanceSettings> = store(context).state

    @Synchronized
    fun update(context: Context, transform: (AppearanceSettings) -> AppearanceSettings) {
        store(context).update(transform)
    }

    private fun store(context: Context): Store = store ?: Store(context).also { store = it }

    private class Store(context: Context) {
        private val prefs = context.applicationContext.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        private val flow = MutableStateFlow(read())
        val state = flow.asStateFlow()

        fun update(transform: (AppearanceSettings) -> AppearanceSettings) {
            val next = transform(flow.value).normalized()
            if (next == flow.value) return
            prefs.edit()
                .putString("colorfulAccents", next.colorfulAccents.name)
                .putInt("fontWeightAdjust", next.fontWeightAdjust)
                .putInt("fontWidth", next.fontWidth)
                .putInt("fontRoundness", next.fontRoundness)
                .putString("contrast", next.contrast.name)
                .apply()
            flow.value = next
        }

        private fun read(): AppearanceSettings {
            val defaults = AppearanceSettings()
            val values = prefs.all
            return AppearanceSettings(
                colorfulAccents = ColorfulAccents.entries.firstOrNull { it.name == values["colorfulAccents"] }
                    ?: defaults.colorfulAccents,
                fontWeightAdjust = values["fontWeightAdjust"] as? Int ?: defaults.fontWeightAdjust,
                fontWidth = values["fontWidth"] as? Int ?: defaults.fontWidth,
                fontRoundness = values["fontRoundness"] as? Int ?: defaults.fontRoundness,
                contrast = AppearanceContrast.entries.firstOrNull { it.name == values["contrast"] } ?: defaults.contrast,
            ).normalized()
        }
    }
}
