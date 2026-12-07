package dev.quietweather.ui.components.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.model.Fmt
import dev.quietweather.model.MinutelyPoint
import dev.quietweather.model.UnitPrefs
import dev.quietweather.ui.theme.numeric
import java.time.ZoneId

private const val STEP_MILLIS = 15 * MINUTE_MILLIS
private const val WINDOW_MILLIS = 2 * HOUR_MILLIS

@Composable
internal fun NowcastTimeline(
    points: List<MinutelyPoint>,
    units: UnitPrefs,
    zone: ZoneId,
    systemIs24: Boolean,
    modifier: Modifier,
) {
    if (points.isEmpty()) return

    val now = rememberChartNow().value
    val forecast = remember(points, now) { rainWindow(points, now) } ?: return
    val start = (forecast.first { it.precipitationMm > 0 }.time - STEP_MILLIS).coerceAtLeast(now)
    val end = forecast.last { it.precipitationMm > 0 }.time.coerceAtMost(now + WINDOW_MILLIS)
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val tickStyle = type.labelMedium.numeric()
    val progress = rememberBarProgress()
    val descriptions = forecast.filter { it.time > start && it.time - STEP_MILLIS < end }.map { point ->
        stringResource(
            R.string.chart_nowcast_step,
            Fmt.time(point.time.coerceAtMost(end), zone, units, systemIs24),
            Fmt.precip(point.precipitationMm, units),
        )
    }.joinToString(" ")

    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.tertiaryContainer) {
        Column(Modifier.padding(20.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(8.dp, 12.dp).background(colors.onTertiaryContainer, CircleShape))
                Text(stringResource(R.string.chart_precipitation), color = colors.onTertiaryContainer, style = type.labelLarge)
            }
            Spacer(
                Modifier.padding(top = 12.dp).fillMaxWidth().height(56.dp)
                    .semantics { contentDescription = descriptions }
                    .drawWithCache {
                        val gap = 3.dp.toPx()
                        val peak = forecast.maxOf { it.precipitationMm }
                        val baseline = size.height - 1.dp.toPx()
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        val barPath = Path()
                        val maxRadius = 4.dp.toPx()
                        fun x(time: Long) = ((time - start).toDouble() / (end - start)).toFloat() * size.width
                        val bars = forecast.filter { it.precipitationMm > 0 }.map { point ->
                            val leftEdge = x((point.time - STEP_MILLIS).coerceAtLeast(start))
                            val finish = x(point.time.coerceAtMost(end))
                            val width = finish - leftEdge
                            val inset = minOf(gap / 2, width / 4)
                            val fraction = (point.precipitationMm / peak).toFloat()
                            val height = (baseline * fraction).coerceAtLeast(2.dp.toPx())
                            val left = if (rtl) size.width - finish else leftEdge
                            Offset(left + inset, width - 2 * inset) to height
                        }
                        onDrawBehind {
                            val growth = progress.value.coerceIn(0f, 1f)
                            drawLine(
                                colors.onTertiaryContainer.copy(alpha = 0.24f),
                                Offset(0f, baseline), Offset(size.width, baseline), 1.dp.toPx(),
                            )
                            if (growth > 0f) {
                                barPath.rewind()
                                bars.forEach { (bar, targetHeight) ->
                                    val height = targetHeight * growth
                                    val radius = CornerRadius(minOf(maxRadius, bar.y / 2, height))
                                    barPath.addRoundRect(
                                        RoundRect(
                                            left = bar.x, top = baseline - height,
                                            right = bar.x + bar.y, bottom = baseline,
                                            topLeftCornerRadius = radius, topRightCornerRadius = radius,
                                        ),
                                    )
                                }
                                drawPath(barPath, colors.onTertiaryContainer)
                            }
                        }
                    },
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (start == now) stringResource(R.string.chart_now) else Fmt.time(start, zone, units, systemIs24),
                    Modifier.weight(1f),
                    color = colors.onTertiaryContainer, style = tickStyle,
                )
                Text(
                    Fmt.time(end, zone, units, systemIs24), Modifier.weight(1f),
                    color = colors.onTertiaryContainer, style = tickStyle, textAlign = TextAlign.End,
                )
            }
        }
    }
}

private fun rainWindow(points: List<MinutelyPoint>, now: Long): List<MinutelyPoint>? {
    val end = now + WINDOW_MILLIS
    // Open-Meteo reports each sum at the end of its 15-minute interval.
    return points.filter {
        it.time > now && it.time - STEP_MILLIS < end && it.precipitationMm.isFinite() && it.precipitationMm >= 0
    }.sortedBy { it.time }.distinctBy { it.time }.takeIf { steps -> steps.any { it.precipitationMm > 0 } }
}
