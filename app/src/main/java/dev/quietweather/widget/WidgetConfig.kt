package dev.quietweather.widget

import android.content.Context
import dev.quietweather.R
import dev.quietweather.data.PlacesStore
import dev.quietweather.data.SettingsStore
import dev.quietweather.model.Place

internal enum class WidgetBackground(val label: Int) {
    SOLID(R.string.widget_background_solid),
    TRANSLUCENT(R.string.widget_background_translucent),
    TRANSPARENT(R.string.widget_background_transparent),
}

internal data class WidgetConfig(
    val placeId: String?,
    val background: WidgetBackground = WidgetBackground.SOLID,
    val usesDefaultBackground: Boolean = false,
) {
    fun save(context: Context, widgetId: Int): Boolean = widgetPreferences(context).edit()
        .putString("place_$widgetId", placeId)
        .putString("background_$widgetId", background.name.takeUnless { usesDefaultBackground })
        .commit()

    companion object {
        fun get(context: Context, widgetId: Int): WidgetConfig {
            val prefs = widgetPreferences(context)
            val place = prefs.getString("place_$widgetId", null)
            val saved = prefs.getString("background_$widgetId", null)
            val background = WidgetBackground.entries.firstOrNull { it.name == saved }
            val settings = SettingsStore.get(context)
            return WidgetConfig(
                place ?: Place.CURRENT_ID.takeIf { settings.useCurrentLocation },
                background ?: WidgetBackground.valueOf(settings.widgetBackgroundStyle.name),
                usesDefaultBackground = background == null,
            )
        }

        fun remove(context: Context, widgetId: Int) {
            widgetPreferences(context).edit().remove("place_$widgetId").remove("background_$widgetId")
                .remove("render_hash_$widgetId").apply()
        }
    }
}

internal fun widgetPreferences(context: Context) =
    context.getSharedPreferences("widget_config", Context.MODE_PRIVATE)

internal fun resolveWidgetPlace(context: Context, placeId: String?): Place? =
    placeId?.let { PlacesStore.find(context, it) } ?: PlacesStore.all(context).firstOrNull()
