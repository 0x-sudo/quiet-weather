package dev.quietweather.ui.theme

import android.util.LruCache
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import dev.quietweather.model.Condition
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class WeatherColors(val container: Color, val onContainer: Color, val base: Color, val accent: Color)

private const val RADIANS_PER_DEGREE = (PI / 180).toFloat()
private data class PaletteKey(val condition: Condition, val isDay: Boolean, val primary: Color, val surface: Color)

// Forecast rows often repeat the same condition. Share the gamut search across cells and pages.
private val palettes = object : LruCache<PaletteKey, WeatherColors>(96) {
    override fun create(key: PaletteKey): WeatherColors = key.colors()
}

@Composable
fun rememberWeatherColors(condition: Condition, isDay: Boolean): WeatherColors {
    val scheme = MaterialTheme.colorScheme
    val primary = scheme.primary
    val surface = scheme.surface
    return remember(condition, isDay, primary, surface) { palettes.get(PaletteKey(condition, isDay, primary, surface)) }
}

private fun PaletteKey.colors(): WeatherColors {
    val seed = weatherSeed(condition, isDay).convert(ColorSpaces.Oklab)
    val target = primary.convert(ColorSpaces.Oklab)
    val seedHue = atan2(seed.blue, seed.green)
    val hue = if (hypot(target.green, target.blue) < 0.018f) {
        seedHue
    } else {
        val delta = atan2(target.blue, target.green) - seedHue
        val shift = 0.3f * atan2(sin(delta), cos(delta))
        seedHue + shift.coerceIn(-30 * RADIANS_PER_DEGREE, 30 * RADIANS_PER_DEGREE)
    }
    val palette = TonalPalette(hue, hypot(seed.green, seed.blue).coerceIn(0.095f, 0.19f))
    // The opaque layer is the foreground cloud for mainly clear, and the bolt for thunder.
    val base = when {
        condition == Condition.MAINLY_CLEAR && isDay -> TonalPalette(hue + 165 * RADIANS_PER_DEGREE, 0.14f)
        condition == Condition.THUNDERSTORM -> TonalPalette(80 * RADIANS_PER_DEGREE, 0.16f)
        else -> palette
    }
    val accentHue = when (condition) {
        Condition.MAINLY_CLEAR, Condition.PARTLY_CLOUDY ->
            if (isDay) 80 * RADIANS_PER_DEGREE else hue + 55 * RADIANS_PER_DEGREE
        Condition.THUNDERSTORM, Condition.THUNDERSTORM_HAIL -> hue - 25 * RADIANS_PER_DEGREE
        Condition.CLEAR -> hue - 35 * RADIANS_PER_DEGREE
        else -> hue - 50 * RADIANS_PER_DEGREE
    }
    val accent = TonalPalette(accentHue, 0.16f)
    val dark = surface.luminance() < 0.5f
    val containerTone = if (surface == Color.Black) 26 else if (dark) 30 else 90
    return WeatherColors(
        container = palette[containerTone],
        onContainer = palette[if (dark) 94 else 20],
        base = base[if (dark) 84 else 35],
        accent = accent[if (dark) 80 else 40],
    )
}
