package dev.quietweather.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HapticIntensity { OFF, SUBTLE, NORMAL }
enum class FeedbackSounds { AUTO, ON, OFF }

data class FeedbackSettings(
    val haptics: HapticIntensity = HapticIntensity.SUBTLE,
    val sounds: FeedbackSounds = FeedbackSounds.AUTO,
)

object FeedbackPrefs {
    private var store: Store? = null

    @Synchronized
    fun settings(context: Context): StateFlow<FeedbackSettings> = store(context).state

    @Synchronized
    fun update(context: Context, transform: (FeedbackSettings) -> FeedbackSettings) {
        store(context).update(transform)
    }

    private fun store(context: Context): Store = store ?: Store(context).also { store = it }

    private class Store(context: Context) {
        private val prefs = context.applicationContext.getSharedPreferences("feedback", Context.MODE_PRIVATE)
        private val flow = MutableStateFlow(read())
        val state = flow.asStateFlow()

        fun update(transform: (FeedbackSettings) -> FeedbackSettings) {
            val next = transform(flow.value)
            if (next == flow.value) return
            prefs.edit()
                .putString("haptics", next.haptics.name)
                .putString("sounds", next.sounds.name)
                .apply()
            flow.value = next
        }

        private fun read(): FeedbackSettings {
            val defaults = FeedbackSettings()
            val values = prefs.all
            return FeedbackSettings(
                haptics = HapticIntensity.entries.find { it.name == values["haptics"] } ?: defaults.haptics,
                sounds = FeedbackSounds.entries.find { it.name == values["sounds"] } ?: defaults.sounds,
            )
        }
    }
}
