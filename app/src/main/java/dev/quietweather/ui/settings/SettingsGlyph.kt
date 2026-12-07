package dev.quietweather.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale

internal enum class SettingsGlyph { SEARCH, WEIGHT, WIDTH, ROUNDNESS, HAPTICS, SOUND, DOCUMENT, CODE }

@Composable
internal fun SettingsGlyphIcon(glyph: SettingsGlyph, ink: Color, modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (glyph) {
                SettingsGlyph.SEARCH -> {
                    drawCircle(ink, 6.75f, Offset(10.25f, 10.25f), style = stroke)
                    drawLine(ink, Offset(15.3f, 15.3f), Offset(20.5f, 20.5f), 2f, StrokeCap.Round)
                }
                SettingsGlyph.WEIGHT -> {
                    val letter = Path().apply { moveTo(5f, 19f); lineTo(12f, 5f); lineTo(19f, 19f) }
                    drawPath(letter, ink, style = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawLine(ink, Offset(8f, 14.5f), Offset(16f, 14.5f), 2.8f, StrokeCap.Round)
                }
                SettingsGlyph.WIDTH -> {
                    val arrows = Path().apply {
                        moveTo(8f, 7f); lineTo(3f, 12f); lineTo(8f, 17f)
                        moveTo(3f, 12f); lineTo(21f, 12f)
                        moveTo(16f, 7f); lineTo(21f, 12f); lineTo(16f, 17f)
                    }
                    drawPath(arrows, ink, style = stroke)
                }
                SettingsGlyph.ROUNDNESS -> {
                    val corner = Path().apply {
                        moveTo(5f, 19f)
                        lineTo(5f, 13f)
                        quadraticTo(5f, 5f, 13f, 5f)
                        lineTo(19f, 5f)
                    }
                    drawPath(corner, ink, style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(Path().apply { moveTo(9f, 19f); lineTo(19f, 19f); lineTo(19f, 9f) },
                        ink.copy(alpha = 0.5f), style = stroke)
                }
                SettingsGlyph.HAPTICS -> {
                    drawRoundRect(ink, Offset(8f, 4f), Size(8f, 16f), CornerRadius(2.5f), style = stroke)
                    drawLine(ink, Offset(4f, 8f), Offset(4f, 16f), 2f, StrokeCap.Round)
                    drawLine(ink, Offset(20f, 8f), Offset(20f, 16f), 2f, StrokeCap.Round)
                }
                SettingsGlyph.SOUND -> {
                    val speaker = Path().apply {
                        moveTo(3f, 9f); lineTo(7f, 9f); lineTo(12f, 5f); lineTo(12f, 19f)
                        lineTo(7f, 15f); lineTo(3f, 15f); close()
                    }
                    drawPath(speaker, ink)
                    val wave = Path().apply { moveTo(16f, 7f); quadraticTo(22f, 12f, 16f, 17f) }
                    drawPath(wave, ink, style = stroke)
                }
                SettingsGlyph.DOCUMENT -> {
                    drawRoundRect(ink, Offset(5f, 3f), Size(14f, 18f), CornerRadius(3f), style = stroke)
                    drawLine(ink, Offset(9f, 9f), Offset(15f, 9f), 2f, StrokeCap.Round)
                    drawLine(ink, Offset(9f, 14f), Offset(14f, 14f), 2f, StrokeCap.Round)
                }
                SettingsGlyph.CODE -> {
                    val code = Path().apply {
                        moveTo(7f, 7f); lineTo(2f, 12f); lineTo(7f, 17f)
                        moveTo(17f, 7f); lineTo(22f, 12f); lineTo(17f, 17f)
                        moveTo(14f, 5f); lineTo(10f, 19f)
                    }
                    drawPath(code, ink, style = stroke)
                }
            }
        }
    }
}
