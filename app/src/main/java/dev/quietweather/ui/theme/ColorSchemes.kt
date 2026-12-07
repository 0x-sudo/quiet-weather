package dev.quietweather.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.quietweather.data.AppearanceContrast
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun seedColorScheme(seed: Color, dark: Boolean): ColorScheme {
    val lab = seed.convert(ColorSpaces.Oklab)
    val hue = atan2(lab.blue, lab.green)
    val chroma = hypot(lab.green, lab.blue)
    val mono = chroma < 0.001f
    val primaryChroma = if (mono) 0f else chroma.coerceIn(0.085f, 0.19f)
    val primary = TonalPalette(hue, primaryChroma)
    val secondary = TonalPalette(hue + (PI / 12).toFloat(), primaryChroma * 0.45f)
    val tertiary = TonalPalette(hue + (PI / 3).toFloat(), primaryChroma * 0.75f)
    val neutral = TonalPalette(hue, if (mono) 0f else 0.012f)
    val variant = TonalPalette(hue, if (mono) 0f else 0.028f)
    val error = TonalPalette((25 * PI / 180).toFloat(), 0.20f)

    val accent = if (dark) 80 else 40
    val onAccent = if (dark) 20 else 100
    val container = if (dark) 30 else 90
    val onContainer = if (dark) 90 else 30
    val surface = neutral[if (dark) 6 else 98]
    val onSurface = neutral[if (dark) 90 else 10]

    return ColorScheme(
        primary = primary[accent],
        onPrimary = primary[onAccent],
        primaryContainer = primary[container],
        onPrimaryContainer = primary[onContainer],
        inversePrimary = primary[if (dark) 40 else 80],
        secondary = secondary[accent],
        onSecondary = secondary[onAccent],
        secondaryContainer = secondary[container],
        onSecondaryContainer = secondary[onContainer],
        tertiary = tertiary[accent],
        onTertiary = tertiary[onAccent],
        tertiaryContainer = tertiary[container],
        onTertiaryContainer = tertiary[onContainer],
        background = surface,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = variant[if (dark) 30 else 90],
        onSurfaceVariant = variant[if (dark) 80 else 30],
        surfaceTint = primary[accent],
        inverseSurface = neutral[if (dark) 90 else 20],
        inverseOnSurface = neutral[if (dark) 20 else 95],
        error = error[accent],
        onError = error[onAccent],
        errorContainer = error[container],
        onErrorContainer = error[onContainer],
        outline = variant[if (dark) 60 else 50],
        outlineVariant = variant[if (dark) 30 else 80],
        scrim = Color.Black,
        surfaceDim = neutral[if (dark) 6 else 87],
        surfaceBright = neutral[if (dark) 24 else 98],
        surfaceContainerLowest = neutral[if (dark) 4 else 100],
        surfaceContainerLow = neutral[if (dark) 10 else 96],
        surfaceContainer = neutral[if (dark) 12 else 94],
        surfaceContainerHigh = neutral[if (dark) 17 else 92],
        surfaceContainerHighest = neutral[if (dark) 22 else 90],
        primaryFixed = primary[90],
        primaryFixedDim = primary[80],
        onPrimaryFixed = primary[10],
        onPrimaryFixedVariant = primary[30],
        secondaryFixed = secondary[90],
        secondaryFixedDim = secondary[80],
        onSecondaryFixed = secondary[10],
        onSecondaryFixedVariant = secondary[30],
        tertiaryFixed = tertiary[90],
        tertiaryFixedDim = tertiary[80],
        onTertiaryFixed = tertiary[10],
        onTertiaryFixedVariant = tertiary[30],
    )
}

internal fun Color.isLowChroma(): Boolean {
    val lab = convert(ColorSpaces.Oklab)
    // HCT chroma 16 is roughly 0.04 in OKLab around the Material primary tones.
    return hypot(lab.green, lab.blue) < 0.04f
}

internal fun ColorScheme.withAccents(accents: ColorScheme): ColorScheme = copy(
    primary = accents.primary,
    onPrimary = accents.onPrimary,
    primaryContainer = accents.primaryContainer,
    onPrimaryContainer = accents.onPrimaryContainer,
    inversePrimary = accents.inversePrimary,
    primaryFixed = accents.primaryFixed,
    primaryFixedDim = accents.primaryFixedDim,
    onPrimaryFixed = accents.onPrimaryFixed,
    onPrimaryFixedVariant = accents.onPrimaryFixedVariant,
    secondary = accents.secondary,
    onSecondary = accents.onSecondary,
    secondaryContainer = accents.secondaryContainer,
    onSecondaryContainer = accents.onSecondaryContainer,
    secondaryFixed = accents.secondaryFixed,
    secondaryFixedDim = accents.secondaryFixedDim,
    onSecondaryFixed = accents.onSecondaryFixed,
    onSecondaryFixedVariant = accents.onSecondaryFixedVariant,
    tertiary = accents.tertiary,
    onTertiary = accents.onTertiary,
    tertiaryContainer = accents.tertiaryContainer,
    onTertiaryContainer = accents.onTertiaryContainer,
    tertiaryFixed = accents.tertiaryFixed,
    tertiaryFixedDim = accents.tertiaryFixedDim,
    onTertiaryFixed = accents.onTertiaryFixed,
    onTertiaryFixedVariant = accents.onTertiaryFixedVariant,
)

internal fun ColorScheme.withContrast(contrast: AppearanceContrast, systemContrast: Float = 0f): ColorScheme {
    val shift = if (systemContrast != 0f) (20 * systemContrast).roundToInt() else when (contrast) {
        AppearanceContrast.STANDARD -> 0
        AppearanceContrast.MEDIUM -> 10
        AppearanceContrast.HIGH -> 20
    }
    if (shift == 0) return this

    fun Color.awayFrom(background: Color): Color {
        val luma = luminance()
        val tone = if (luma <= 0.008856f) luma * 903.2963f else 116f * cbrt(luma.toDouble()).toFloat() - 16f
        val delta = if (luma > background.luminance()) shift else -shift
        val shifted = tonalPalette()[(tone.roundToInt() + delta).coerceIn(0, 100)]
        if (shift < 0) {
            val fg = shifted.luminance() + 0.05f
            val bg = background.luminance() + 0.05f
            if (maxOf(fg, bg) / minOf(fg, bg) < 4.5f) return this
        }
        return shifted
    }

    return copy(
        onPrimary = onPrimary.awayFrom(primary),
        onPrimaryContainer = onPrimaryContainer.awayFrom(primaryContainer),
        onPrimaryFixed = onPrimaryFixed.awayFrom(primaryFixedDim),
        onPrimaryFixedVariant = onPrimaryFixedVariant.awayFrom(primaryFixedDim),
        onSecondary = onSecondary.awayFrom(secondary),
        onSecondaryContainer = onSecondaryContainer.awayFrom(secondaryContainer),
        onSecondaryFixed = onSecondaryFixed.awayFrom(secondaryFixedDim),
        onSecondaryFixedVariant = onSecondaryFixedVariant.awayFrom(secondaryFixedDim),
        onTertiary = onTertiary.awayFrom(tertiary),
        onTertiaryContainer = onTertiaryContainer.awayFrom(tertiaryContainer),
        onTertiaryFixed = onTertiaryFixed.awayFrom(tertiaryFixedDim),
        onTertiaryFixedVariant = onTertiaryFixedVariant.awayFrom(tertiaryFixedDim),
        onBackground = onBackground.awayFrom(background),
        onSurface = onSurface.awayFrom(surface),
        onSurfaceVariant = onSurfaceVariant.awayFrom(surfaceVariant),
        inverseOnSurface = inverseOnSurface.awayFrom(inverseSurface),
        onError = onError.awayFrom(error),
        onErrorContainer = onErrorContainer.awayFrom(errorContainer),
        outline = outline.awayFrom(surface),
        outlineVariant = outlineVariant.awayFrom(surface),
    )
}

internal fun Color.tonalPalette(maxChroma: Float = Float.MAX_VALUE): TonalPalette {
    val lab = convert(ColorSpaces.Oklab)
    return TonalPalette(atan2(lab.blue, lab.green), hypot(lab.green, lab.blue).coerceAtMost(maxChroma))
}

internal fun ColorScheme.withPureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color(0xFF080808),
    surfaceContainerLow = Color(0xFF0D0D0D),
    surfaceContainer = Color(0xFF141414),
    surfaceContainerHigh = Color(0xFF1C1C1C),
    surfaceContainerHighest = Color(0xFF252525),
    surfaceBright = Color(0xFF292929),
)

internal fun ColorScheme.blend(end: ColorScheme, fraction: Float): ColorScheme {
    if (fraction <= 0f || this === end) return this
    if (fraction >= 1f) return end

    fun mix(from: Color, to: Color): Color = if (from == to) from else lerp(from, to, fraction)

    return ColorScheme(
        primary = mix(primary, end.primary),
        onPrimary = mix(onPrimary, end.onPrimary),
        primaryContainer = mix(primaryContainer, end.primaryContainer),
        onPrimaryContainer = mix(onPrimaryContainer, end.onPrimaryContainer),
        inversePrimary = mix(inversePrimary, end.inversePrimary),
        secondary = mix(secondary, end.secondary),
        onSecondary = mix(onSecondary, end.onSecondary),
        secondaryContainer = mix(secondaryContainer, end.secondaryContainer),
        onSecondaryContainer = mix(onSecondaryContainer, end.onSecondaryContainer),
        tertiary = mix(tertiary, end.tertiary),
        onTertiary = mix(onTertiary, end.onTertiary),
        tertiaryContainer = mix(tertiaryContainer, end.tertiaryContainer),
        onTertiaryContainer = mix(onTertiaryContainer, end.onTertiaryContainer),
        background = mix(background, end.background),
        onBackground = mix(onBackground, end.onBackground),
        surface = mix(surface, end.surface),
        onSurface = mix(onSurface, end.onSurface),
        surfaceVariant = mix(surfaceVariant, end.surfaceVariant),
        onSurfaceVariant = mix(onSurfaceVariant, end.onSurfaceVariant),
        surfaceTint = mix(surfaceTint, end.surfaceTint),
        inverseSurface = mix(inverseSurface, end.inverseSurface),
        inverseOnSurface = mix(inverseOnSurface, end.inverseOnSurface),
        error = mix(error, end.error),
        onError = mix(onError, end.onError),
        errorContainer = mix(errorContainer, end.errorContainer),
        onErrorContainer = mix(onErrorContainer, end.onErrorContainer),
        outline = mix(outline, end.outline),
        outlineVariant = mix(outlineVariant, end.outlineVariant),
        scrim = mix(scrim, end.scrim),
        surfaceDim = mix(surfaceDim, end.surfaceDim),
        surfaceBright = mix(surfaceBright, end.surfaceBright),
        surfaceContainerLowest = mix(surfaceContainerLowest, end.surfaceContainerLowest),
        surfaceContainerLow = mix(surfaceContainerLow, end.surfaceContainerLow),
        surfaceContainer = mix(surfaceContainer, end.surfaceContainer),
        surfaceContainerHigh = mix(surfaceContainerHigh, end.surfaceContainerHigh),
        surfaceContainerHighest = mix(surfaceContainerHighest, end.surfaceContainerHighest),
        primaryFixed = mix(primaryFixed, end.primaryFixed),
        primaryFixedDim = mix(primaryFixedDim, end.primaryFixedDim),
        onPrimaryFixed = mix(onPrimaryFixed, end.onPrimaryFixed),
        onPrimaryFixedVariant = mix(onPrimaryFixedVariant, end.onPrimaryFixedVariant),
        secondaryFixed = mix(secondaryFixed, end.secondaryFixed),
        secondaryFixedDim = mix(secondaryFixedDim, end.secondaryFixedDim),
        onSecondaryFixed = mix(onSecondaryFixed, end.onSecondaryFixed),
        onSecondaryFixedVariant = mix(onSecondaryFixedVariant, end.onSecondaryFixedVariant),
        tertiaryFixed = mix(tertiaryFixed, end.tertiaryFixed),
        tertiaryFixedDim = mix(tertiaryFixedDim, end.tertiaryFixedDim),
        onTertiaryFixed = mix(onTertiaryFixed, end.onTertiaryFixed),
        onTertiaryFixedVariant = mix(onTertiaryFixedVariant, end.onTertiaryFixedVariant),
    )
}

internal class TonalPalette(hue: Float, private val chroma: Float) {
    private val hueA = cos(hue)
    private val hueB = sin(hue)
    private val tones = arrayOfNulls<Color>(101)

    operator fun get(tone: Int): Color {
        if (tone == 0) return Color.Black
        if (tone == 100) return Color.White
        return tones[tone] ?: makeTone(tone).also { tones[tone] = it }
    }

    private fun makeTone(tone: Int): Color {
        // M3 tone is L*. Match its luminance while preserving the OKLCH hue.
        val luminance = if (tone <= 8) tone / 903.2963f else {
            val l = (tone + 16) / 116f
            l * l * l
        }
        val lightness = cbrt(luminance.toDouble()).toFloat()

        fun rgb(chroma: Float): Color {
            val linear = Color(lightness, chroma * hueA, chroma * hueB, colorSpace = ColorSpaces.Oklab)
                .convert(ColorSpaces.LinearExtendedSrgb)
            val scale = luminance / (0.2126f * linear.red + 0.7152f * linear.green + 0.0722f * linear.blue)
            return Color(
                red = linear.red * scale,
                green = linear.green * scale,
                blue = linear.blue * scale,
                colorSpace = ColorSpaces.LinearExtendedSrgb,
            )
        }

        val desired = rgb(chroma)
        if (desired.isInSrgbGamut()) return desired.convert(ColorSpaces.Srgb)

        // Chroma reduction keeps the requested tone and hue when the color is outside sRGB.
        var inGamut = 0f
        var outOfGamut = chroma
        var best = rgb(0f)
        repeat(9) {
            val mid = (inGamut + outOfGamut) / 2
            val candidate = rgb(mid)
            if (candidate.isInSrgbGamut()) {
                inGamut = mid
                best = candidate
            } else {
                outOfGamut = mid
            }
        }
        return best.convert(ColorSpaces.Srgb)
    }

    private fun Color.isInSrgbGamut(): Boolean =
        red in 0f..1f && green in 0f..1f && blue in 0f..1f
}
