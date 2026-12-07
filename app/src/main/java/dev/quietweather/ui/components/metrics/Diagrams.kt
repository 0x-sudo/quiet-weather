package dev.quietweather.ui.components.metrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.model.AqiCategory
import dev.quietweather.model.AqiScale
import dev.quietweather.model.Astro
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun CompassDrawing(direction: Int, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.size(52.dp)) {
        val radius = size.minDimension / 2 - 1.dp.toPx()
        if (radius <= 0f) return@Canvas
        drawCircle(colors.surfaceContainerHighest, radius)
        repeat(16) { tick ->
            val cardinal = tick % 4 == 0
            val angle = tick * 22.5f - 90f
            drawLine(
                color = if (tick == 0) colors.primary else colors.outline,
                start = center.polar(radius * if (cardinal) .66f else .79f, angle),
                end = center.polar(radius * .9f, angle),
                strokeWidth = if (cardinal) 2.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        val angle = (direction % 360) - 90f
        val tip = center.polar(radius * .62f, angle)
        val tail = center.polar(radius * .48f, angle + 180f)
        val arrow = Path().apply {
            moveTo(tail.x, tail.y)
            lineTo(tip.x, tip.y)
            val left = tip.polar(radius * .41f, angle + 145f)
            val right = tip.polar(radius * .41f, angle - 145f)
            moveTo(left.x, left.y)
            lineTo(tip.x, tip.y)
            lineTo(right.x, right.y)
        }
        drawPath(arrow, colors.primary, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun UvDrawing(index: Double?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.width(92.dp).height(52.dp)) {
        val inset = 8.dp.toPx()
        val radius = minOf(size.width / 2 - inset, size.height - 2 * inset)
        if (radius <= 0f) return@Canvas
        val pivot = Offset(center.x, (size.height + radius) / 2)
        val circle = Rect(center = pivot, radius = radius)
        val stroke = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
        if (index == null || !index.isFinite()) {
            drawArc(colors.surfaceVariant, 180f, 180f, false, circle.topLeft, circle.size, style = stroke)
            return@Canvas
        }
        val ramp = Brush.sweepGradient(
            0f to Color(0xFF6850A4),
            .5f to Color(0xFF2E8B57),
            .61f to Color(0xFFB18A06),
            .73f to Color(0xFFCD5C14),
            .84f to Color(0xFFC93C42),
            .98f to Color(0xFF6850A4),
            center = pivot,
        )
        drawArc(ramp, 180f, 180f, false, circle.topLeft, circle.size, style = stroke)
        val knob = pivot.polar(radius, 180f + 180f * (index / 11).coerceIn(0.0, 1.0).toFloat())
        drawCircle(colors.surface, 5.5.dp.toPx(), knob)
        drawCircle(colors.onSurface, 2.5.dp.toPx(), knob)
    }
}

@Composable
internal fun PressureDrawing(hpa: Double, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.size(56.dp)) {
        val radius = size.minDimension / 2 - 4.dp.toPx()
        if (radius <= 0f) return@Canvas
        val circle = Rect(center = center, radius = radius)
        drawArc(
            colors.surfaceContainerHighest, 150f, 240f, false, circle.topLeft, circle.size,
            style = Stroke(6.dp.toPx(), cap = StrokeCap.Round),
        )
        repeat(11) { tick ->
            val major = tick % 5 == 0
            val angle = 150f + tick * 24f
            drawLine(
                if (major) colors.onSurfaceVariant else colors.outline,
                center.polar(radius * if (major) .66f else .8f, angle),
                center.polar(radius * .97f, angle),
                strokeWidth = if (major) 2.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        if (hpa.isFinite()) {
            val fraction = ((hpa - 950) / 100).coerceIn(0.0, 1.0).toFloat()
            val angle = 150f + 240f * fraction
            drawLine(colors.primary, center, center.polar(radius * .69f, angle), 3.dp.toPx(), StrokeCap.Round)
            drawCircle(colors.primary, 4.dp.toPx())
        }
    }
}

@Composable
internal fun HumidityGauge(percent: Int) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(width = 48.dp, height = 48.dp)) {
        val gaugeWidth = 24.dp.toPx().coerceAtMost(size.width)
        val inset = 2.dp.toPx()
        if (gaugeWidth <= 2 * inset || size.height <= 2 * inset) return@Canvas
        val left = (size.width - gaugeWidth) / 2
        val chamber = Rect(left, 0f, left + gaugeWidth, size.height)
        val radius = CornerRadius(gaugeWidth / 2)
        drawRoundRect(colors.surfaceContainerHighest, chamber.topLeft, chamber.size, radius)
        val inner = chamber.deflate(inset)
        val mask = Path().apply { addRoundRect(RoundRect(inner, CornerRadius(inner.width / 2))) }
        clipPath(mask) {
            val level = inner.bottom - inner.height * percent / 100f
            drawRect(colors.primary, Offset(inner.left, level), Size(inner.width, inner.bottom - level))
        }
        val tickStart = chamber.right + 3.dp.toPx()
        repeat(3) { tick ->
            val y = chamber.height * (.25f + tick * .25f)
            drawLine(colors.outline, Offset(tickStart, y), Offset(tickStart + 3.dp.toPx(), y), 1.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
internal fun FeelsLikeTrack(actualC: Double, feelsLikeC: Double) {
    val colors = MaterialTheme.colorScheme
    val marker = LocalContentColor.current
    val gradient = Brush.horizontalGradient(listOf(colors.primary, colors.tertiary))
    Canvas(Modifier.width(104.dp).height(24.dp)) {
        val inset = 7.dp.toPx()
        val length = size.width - 2 * inset
        if (length <= 0f) return@Canvas
        val start = Offset(inset, center.y)
        drawLine(gradient, start, Offset(size.width - inset, center.y), 6.dp.toPx(), StrokeCap.Round)
        if (!actualC.isFinite() || !feelsLikeC.isFinite()) return@Canvas
        val delta = (feelsLikeC - actualC).coerceIn(-100.0, 100.0)
        val distance = (delta / (abs(delta) + 5.0)).toFloat() * length / 2
        val actual = Offset(center.x - distance, center.y)
        val feelsLike = Offset(center.x + distance, center.y)
        drawCircle(colors.surface, 5.5.dp.toPx(), actual)
        drawCircle(marker, 4.dp.toPx(), actual, style = Stroke(1.dp.toPx()))
        drawCircle(colors.surface, 4.dp.toPx(), feelsLike)
        drawCircle(marker, 2.5.dp.toPx(), feelsLike)
    }
}

@Composable
internal fun VisibilityBar(meters: Double?) {
    // 24 km is about the largest visibility Open-Meteo typically reports.
    MetricBar(meters?.div(24_000))
}

@Composable
internal fun PrecipitationBar(hours: Double?) = MetricBar(hours?.div(24))

@Composable
private fun MetricBar(progress: Double?) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.width(92.dp).height(24.dp)) {
        val inset = 4.dp.toPx()
        val length = size.width - 2 * inset
        if (length <= 0f) return@Canvas
        val start = Offset(inset, center.y)
        val end = Offset(size.width - inset, center.y)
        drawLine(colors.surfaceContainerHighest, start, end, 7.dp.toPx(), StrokeCap.Round)
        val fraction = progress?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f
        if (fraction > 0f) {
            drawLine(colors.primary, start, start.copy(x = inset + fraction * length), 7.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
internal fun CloudRing(percent: Int) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = 6.dp.toPx()
            val radius = (size.minDimension - stroke) / 2
            if (radius <= 0f) return@Canvas
            val ring = Stroke(stroke, cap = StrokeCap.Round)
            drawCircle(colors.surfaceVariant, radius, style = ring)
            when {
                percent >= 100 -> drawCircle(colors.secondary, radius, style = ring)
                percent > 0 -> {
                    val circle = Rect(center = center, radius = radius)
                    // Count the rounded caps in the sweep so near-full values still show a gap.
                    val capAngle = atan2(stroke / 2, radius) * (180 / PI).toFloat()
                    val sweep = (percent * 3.6f - 2 * capAngle).coerceAtLeast(.1f)
                    drawArc(
                        colors.secondary, -90f + capAngle, sweep, false, circle.topLeft, circle.size,
                        style = ring,
                    )
                }
            }
        }
        Icon(painterResource(R.drawable.ic_cloud), null, Modifier.size(22.dp))
    }
}

@Composable
internal fun SunArc(progress: Float?, afterSunset: Boolean, beforeSunrise: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.width(220.dp).height(88.dp)) {
        val inset = 10.dp.toPx()
        val nightSpace = 21.dp.toPx()
        val radius = minOf(center.x - inset, size.height - nightSpace - inset)
        if (radius <= 0f) return@Canvas
        val pivot = Offset(center.x, size.height - nightSpace)
        val circle = Rect(center = pivot, radius = radius)
        val arcColor = if (progress != null) colors.tertiary else colors.onSurfaceVariant.copy(alpha = .42f)
        if (progress != null && progress > 0f) {
            val point = pivot.polar(radius, 180f + progress * 180f)
            val daylight = Path().apply {
                arcTo(circle, 180f, progress * 180f, forceMoveTo = true)
                lineTo(point.x, pivot.y)
                close()
            }
            drawPath(daylight, colors.tertiary.copy(alpha = .18f))
        }
        val dash = if (progress == null) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())) else null
        drawArc(
            arcColor, 180f, 180f, false, circle.topLeft, circle.size,
            style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash),
        )
        val sunrise = Offset(circle.left, pivot.y)
        val sunset = Offset(circle.right, pivot.y)
        drawLine(arcColor.copy(alpha = .46f), sunrise, sunset, 1.5.dp.toPx(), StrokeCap.Round)
        drawCircle(arcColor, 2.5.dp.toPx(), sunrise)
        drawCircle(arcColor, 2.5.dp.toPx(), sunset)
        val sun = when {
            progress != null -> pivot.polar(radius, 180f + progress * 180f)
            afterSunset -> sunset.copy(y = sunset.y + 11.dp.toPx())
            beforeSunrise -> sunrise.copy(y = sunrise.y + 11.dp.toPx())
            else -> null
        }
        if (sun != null) {
            val sunColor = if (progress != null) colors.tertiary else colors.tertiary.copy(alpha = .66f)
            drawCircle(sunColor.copy(alpha = .17f), 9.dp.toPx(), sun)
            drawCircle(sunColor, 4.5.dp.toPx(), sun)
        }
    }
}

@Composable
internal fun LunarDisk(astro: Astro, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val shadow = if (dark) colors.surfaceContainerHighest else colors.onSurfaceVariant
    val lit = if (dark) colors.tertiary else colors.tertiaryContainer
    val fraction = astro.moonIllumination.coerceIn(0.0, 1.0).toFloat()
    Canvas(modifier.size(88.dp)) {
        val radius = size.minDimension * .37f
        drawCircle(shadow, radius)
        if (fraction > 0f) {
            val limb = Rect(center = center, radius = radius)
            // The horizontal radius of the projected terminator changes sign at half illumination.
            val terminator = radius * (1f - 2f * fraction)
            val ellipse = Rect(center.x - abs(terminator), limb.top, center.x + abs(terminator), limb.bottom)
            val phase = Path().apply {
                arcTo(limb, -90f, 180f, forceMoveTo = true)
                if (terminator != 0f) arcTo(ellipse, 90f, if (terminator > 0f) -180f else 180f, forceMoveTo = false)
                close()
            }
            scale(scaleX = if (astro.moonAge <= .5) 1f else -1f, scaleY = 1f, pivot = center) {
                drawPath(phase, lit)
            }
        }
        drawCircle(colors.outline, radius, style = Stroke(1.dp.toPx()))
    }
}

@Composable
internal fun AqiArc(category: AqiCategory, fraction: Float, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        val inset = 10.dp.toPx()
        val radius = minOf(center.x - inset, size.height - 2 * inset)
        if (radius <= 0f) return@Canvas
        val pivot = Offset(center.x, size.height - inset)
        val circle = Rect(center = pivot, radius = radius)
        val stroke = Stroke(minOf(8.dp.toPx(), radius * .068f), cap = StrokeCap.Round)
        val border = Stroke(stroke.width + 1.5.dp.toPx(), cap = StrokeCap.Round)
        AqiCategory.entries.forEachIndexed { index, band ->
            val start = 183f + index * 30f
            drawArc(colors.outline, start, 24f, false, circle.topLeft, circle.size, style = border)
            drawArc(
                Color(AqiScale.colorArgb(band)), start, 24f, false, circle.topLeft, circle.size,
                style = stroke,
            )
        }
        val position = pivot.polar(radius, 183f + category.ordinal * 30f + fraction * 24f)
        drawCircle(colors.surface, 6.dp.toPx(), position)
        drawCircle(colors.onSurface, 3.dp.toPx(), position)
    }
}

private fun Offset.polar(radius: Float, degrees: Float): Offset {
    val radians = degrees * (PI / 180).toFloat()
    return Offset(x + radius * cos(radians), y + radius * sin(radians))
}
