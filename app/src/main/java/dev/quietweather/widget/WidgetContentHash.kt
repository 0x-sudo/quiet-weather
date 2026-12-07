package dev.quietweather.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import dev.quietweather.data.AppearancePrefs
import dev.quietweather.data.AstroCalc
import dev.quietweather.model.Fmt
import dev.quietweather.model.UnitPrefs
import kotlin.math.roundToInt

internal fun hashOf(vararg values: Any?): Int = values.contentHashCode()

internal fun widgetPaletteHash(context: Context): Int =
    if (Build.VERSION.SDK_INT >= 31) hashOf(
        context.getColor(android.R.color.system_neutral1_500),
        context.getColor(android.R.color.system_neutral2_500),
        context.getColor(android.R.color.system_accent2_500),
    ) else 0

internal fun widgetEnvironmentHash(context: Context, units: UnitPrefs, systemIs24: Boolean): Int {
    val config = context.resources.configuration
    val appearance = AppearancePrefs.settings(context).value
    return hashOf(
        units.temp.name, units.clock24, systemIs24,
        config.locales.toLanguageTags(), config.fontScale, config.uiMode and Configuration.UI_MODE_NIGHT_MASK,
        appearance.contrast.name,
        widgetPaletteHash(context),
    )
}

/** Hash just the data a widget can display, including changes caused by the clock. */
internal fun WidgetWeather.contentHash(kind: WidgetKind): Int {
    val bundle = bundle ?: return 0
    val current = bundle.current
    val condition = hashOf(current.condition.name, current.isDay)
    val temp = Fmt.tempValue(current.temperatureC, units)
    return when (kind) {
        WidgetKind.NOW, WidgetKind.NOW_SQUARE -> hashOf(condition, temp)
        WidgetKind.CLOCK -> hashOf(condition, temp, bundle.timezone)
        WidgetKind.HOURLY -> nextHours(bundle).fold(bundle.zone.id.hashCode()) { hash, hour ->
            31 * hash + hashOf(hour.time, hour.condition.name, hour.isDay, Fmt.tempValue(hour.temperatureC, units))
        }
        WidgetKind.AIR -> aqi(bundle)?.hashCode() ?: 0
        WidgetKind.SUN -> {
            val today = today(bundle)
            val progress = AstroCalc.sunProgress(today?.sunrise, today?.sunset, now)
            hashOf(current.isDay, bundle.zone.id, today?.sunrise, today?.sunset, progress?.let { (it * 100).roundToInt() })
        }
    }
}
