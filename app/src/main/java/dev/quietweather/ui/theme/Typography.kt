package dev.quietweather.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.em
import dev.quietweather.R

val GoogleSansFlex: FontFamily = googleSansFlex(width = 100f, roundness = 0f, opticalSize = 18f, weightAdjust = 0)
private val defaultRounded = googleSansFlex(width = 112f, roundness = 100f, opticalSize = 48f, weightAdjust = 0)

val GoogleSansFlexRounded: FontFamily
    @Composable get() = MaterialTheme.typography.displaySmallEmphasized.fontFamily ?: defaultRounded

@Composable
fun TextStyle.numeric(): TextStyle = copy(
    fontFamily = GoogleSansFlexRounded,
    textGeometricTransform = MaterialTheme.typography.displaySmallEmphasized.textGeometricTransform,
    fontFeatureSettings = "tnum",
)

private fun googleSansFlex(width: Float, roundness: Float, opticalSize: Float, weightAdjust: Int): FontFamily =
    FontFamily((400..900 step 100).map { weight ->
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight(weight),
            style = FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight((weight + weightAdjust).coerceIn(350, 900)),
                FontVariation.width(width.coerceAtLeast(100f)),
                FontVariation.Setting("ROND", roundness),
                FontVariation.Setting("opsz", opticalSize),
            ),
        )
    })

// The bundled wdth axis starts at 100; scale glyphs for the narrower preferences.
private fun widthTransform(width: Float): TextGeometricTransform? =
    if (width < 100f) TextGeometricTransform(scaleX = width / 100f) else null

@Composable
internal fun rememberWeatherTypography(weightAdjust: Int, width: Int, roundness: Int): Typography =
    remember(weightAdjust, width, roundness) { weatherTypography(weightAdjust, width, roundness) }

private fun weatherTypography(weightAdjust: Int, width: Int, roundness: Int): Typography = with(Typography()) {
    val regular = if (width == 100 && weightAdjust == 0) GoogleSansFlex
        else googleSansFlex(width.toFloat(), 0f, 18f, weightAdjust)
    // Keep the default display width at 112 while allowing the slider to reach both ends.
    val roundedWidth = 112f + (width - 100) * if (width < 100) 2.2f else 0.2f
    val rounded = if (width == 100 && roundness == 100 && weightAdjust == 0) defaultRounded
        else googleSansFlex(roundedWidth, roundness.toFloat(), 48f, weightAdjust)
    val regularTransform = widthTransform(width.toFloat())
    val roundedTransform = widthTransform(roundedWidth)

    fun TextStyle.text(weight: FontWeight? = fontWeight): TextStyle =
        copy(fontFamily = regular, fontWeight = weight, textGeometricTransform = regularTransform)

    fun TextStyle.heading(weight: FontWeight, roundedHeading: Boolean = false): TextStyle = copy(
        fontFamily = if (roundedHeading) rounded else regular,
        fontWeight = weight,
        textGeometricTransform = if (roundedHeading) roundedTransform else regularTransform,
        letterSpacing = (-0.025).em,
    )

    copy(
        displayLarge = displayLarge.heading(FontWeight.SemiBold),
        displayMedium = displayMedium.heading(FontWeight.SemiBold),
        displaySmall = displaySmall.heading(FontWeight.SemiBold),
        headlineLarge = headlineLarge.heading(FontWeight.SemiBold),
        headlineMedium = headlineMedium.heading(FontWeight.SemiBold),
        headlineSmall = headlineSmall.heading(FontWeight.SemiBold),
        titleLarge = titleLarge.text(FontWeight.Medium),
        titleMedium = titleMedium.text(),
        titleSmall = titleSmall.text(),
        bodyLarge = bodyLarge.text(),
        bodyMedium = bodyMedium.text(),
        bodySmall = bodySmall.text(),
        labelLarge = labelLarge.text(),
        labelMedium = labelMedium.text(),
        labelSmall = labelSmall.text(),
        displayLargeEmphasized = displayLargeEmphasized.heading(FontWeight.ExtraBold),
        displayMediumEmphasized = displayMediumEmphasized.heading(FontWeight.ExtraBold),
        displaySmallEmphasized = displaySmallEmphasized.heading(FontWeight.ExtraBold, roundedHeading = true),
        headlineLargeEmphasized = headlineLargeEmphasized.heading(FontWeight.ExtraBold, roundedHeading = true),
        headlineMediumEmphasized = headlineMediumEmphasized.heading(FontWeight.Bold),
        headlineSmallEmphasized = headlineSmallEmphasized.heading(FontWeight.Bold),
        titleLargeEmphasized = titleLargeEmphasized.text(FontWeight.Bold),
        titleMediumEmphasized = titleMediumEmphasized.text(FontWeight.SemiBold),
        titleSmallEmphasized = titleSmallEmphasized.text(FontWeight.SemiBold),
        bodyLargeEmphasized = bodyLargeEmphasized.text(FontWeight.Medium),
        bodyMediumEmphasized = bodyMediumEmphasized.text(FontWeight.Medium),
        bodySmallEmphasized = bodySmallEmphasized.text(FontWeight.Medium),
        labelLargeEmphasized = labelLargeEmphasized.text(FontWeight.SemiBold),
        labelMediumEmphasized = labelMediumEmphasized.text(FontWeight.SemiBold),
        labelSmallEmphasized = labelSmallEmphasized.text(FontWeight.SemiBold),
    )
}
