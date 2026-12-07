package dev.quietweather.ui.components.charts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.model.Fmt
import dev.quietweather.model.HourlyPoint
import dev.quietweather.model.UnitPrefs
import dev.quietweather.ui.theme.numeric
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun DayTemperaturePlot(
    hours: List<HourlyPoint>,
    units: UnitPrefs,
    zone: ZoneId,
    systemIs24: Boolean,
    modifier: Modifier,
) {
    if (hours.isEmpty()) return

    val data = remember(hours) { hours.sortedBy { it.time }.distinctBy { it.time } }
    val temp = remember(data) { data.map { it.temperatureC }.filter(Double::isFinite) }
    val feels = remember(data) { data.map { it.apparentC }.filter(Double::isFinite) }
    val lowest = minOf(temp.minOrNull() ?: Double.POSITIVE_INFINITY, feels.minOrNull() ?: Double.POSITIVE_INFINITY)
    val highest = maxOf(temp.maxOrNull() ?: Double.NEGATIVE_INFINITY, feels.maxOrNull() ?: Double.NEGATIVE_INFINITY)
    val peak = remember(data) {
        data.maxOf { it.precipitationMm.takeIf(Double::isFinite) ?: 0.0 }.coerceAtLeast(0.0)
    }
    val precipLimit = peak.coerceAtLeast(1.0)
    val now = rememberChartNow()
    val current = remember(data, now) {
        derivedStateOf {
            val millis = now.value
            data.lastOrNull { millis >= it.time && millis - it.time < HOUR_MILLIS }
        }
    }.value

    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelMedium.numeric()
    val measurer = rememberTextMeasurer()
    val plotStart = data.first().time - HOUR_MILLIS / 2
    val plotDuration = data.last().time - plotStart + HOUR_MILLIS / 2
    fun fraction(time: Long): Float = (time - plotStart).toFloat() / plotDuration

    val ticks = remember(data, zone, units, systemIs24, labelStyle, measurer) {
        data.filter { Instant.ofEpochMilli(it.time).atZone(zone).hour % 3 == 0 }.ifEmpty { listOf(data.first()) }
            .map { HourTick(fraction(it.time), measurer.measure(Fmt.hour(it.time, zone, units, systemIs24), labelStyle)) }
    }
    val lowLabel = measurer.measure(chartTemperature(lowest, units), labelStyle)
    val highLabel = measurer.measure(chartTemperature(highest, units), labelStyle)
    val zeroLabel = if (peak > 0) measurer.measure(Fmt.precip(0.0, units), labelStyle) else null
    val peakLabel = if (peak > 0) measurer.measure(Fmt.precip(precipLimit, units), labelStyle) else null
    val tempLegend = stringResource(R.string.chart_temperature)
    val feelsLegend = stringResource(R.string.chart_feels_like)
    val precipLegend = stringResource(R.string.chart_precipitation)
    val description = stringResource(
        R.string.chart_detail_description,
        chartTemperature(temp.minOrNull() ?: Double.NaN, units, withUnit = true),
        chartTemperature(temp.maxOrNull() ?: Double.NaN, units, withUnit = true),
        chartTemperature(feels.minOrNull() ?: Double.NaN, units, withUnit = true),
        chartTemperature(feels.maxOrNull() ?: Double.NaN, units, withUnit = true),
        Fmt.precip(peak, units),
    ) + (current?.let {
        stringResource(
            R.string.chart_detail_now,
            chartTemperature(it.temperatureC, units, withUnit = true),
        )
    } ?: "")
    val progress = rememberBarProgress()

    Column(modifier) {
        FlowRow(
            Modifier.padding(bottom = 8.dp).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LegendItem(tempLegend, colors.primary)
            LegendItem(feelsLegend, colors.secondary, dashed = true)
            if (peak > 0) LegendItem(precipLegend, colors.tertiary)
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val gap = with(density) { 5.dp.toPx() }
            val halfTick = ticks.maxOf { it.label.size.width } / 2f
            val left = maxOf(halfTick, maxOf(lowLabel.size.width, highLabel.size.width) + gap)
            val right = maxOf(halfTick, maxOf(zeroLabel?.size?.width ?: 0, peakLabel?.size?.width ?: 0) + gap)
            val viewport = with(density) {
                if (constraints.hasBoundedWidth) maxWidth.toPx() else 320.dp.toPx()
            }
            val tickRows = if (viewport - left - right >= ticks.minimumPlotWidth(1, gap)) 1 else 2
            val plotWidth = maxOf(viewport - left - right, ticks.minimumPlotWidth(tickRows, gap), gap * 4)
            val tickHeight = ticks.maxOf { it.label.size.height }.toFloat()
            val axisHeight = maxOf(lowLabel.size.height, highLabel.size.height, zeroLabel?.size?.height ?: 0, peakLabel?.size?.height ?: 0)
            val chartWidth = with(density) { (left + plotWidth + right).toDp() }
            val chartHeight = with(density) { 192.dp + (axisHeight / 2f + tickHeight * tickRows).toDp() }

            Spacer(
                Modifier.horizontalScroll(rememberScrollState())
                    .width(chartWidth).height(chartHeight)
                    .semantics { contentDescription = description }
                    .drawWithCache {
                        val plotRight = left + plotWidth
                        val top = axisHeight / 2f + gap
                        val bottom = size.height - tickHeight * tickRows - axisHeight / 2f - gap * 2
                        fun x(time: Long) = left + fraction(time) * plotWidth
                        fun y(celsius: Double): Float {
                            if (highest <= lowest) return (top + bottom) / 2
                            return bottom - ((celsius - lowest) / (highest - lowest)).toFloat() * (bottom - top)
                        }

                        fun positions(value: (HourlyPoint) -> Double) = data.map {
                            val tempC = value(it)
                            if (tempC.isFinite()) Offset(x(it.time), y(tempC)) else null
                        }

                        val temperature = positions(HourlyPoint::temperatureC)
                        val feelsLike = positions(HourlyPoint::apparentC)
                        val tempLine = linePath(temperature)
                        val feelsLine = linePath(feelsLike)
                        val lineStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                        val feelsStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash)
                        val barWidth = minOf(plotWidth * HOUR_MILLIS / plotDuration * 0.62f, 12.dp.toPx())
                        val barRadius = CornerRadius(minOf(barWidth / 2, 3.dp.toPx()))
                        val barColor = colors.tertiary.copy(alpha = 0.40f)
                        val barHeights = data.mapNotNull { point ->
                            if (point.precipitationMm.isFinite() && point.precipitationMm > 0) {
                                val height = ((point.precipitationMm / precipLimit).toFloat() * (bottom - top))
                                    .coerceAtLeast(2.dp.toPx())
                                Offset(x(point.time) - barWidth / 2, height)
                            } else null
                        }
                        val nowX = current?.let { x(it.time) }
                        val nowY = current?.temperatureC?.takeIf(Double::isFinite)?.let(::y)
                        val singleTemp = temperature.filterNotNull().singleOrNull()
                        val singleFeels = feelsLike.filterNotNull().singleOrNull()
                        val flatLabels = lowLabel.layoutInput.text == highLabel.layoutInput.text

                        onDrawBehind {
                            val gridWidth = 1.dp.toPx()
                            drawLine(colors.outlineVariant, Offset(left, top), Offset(plotRight, top), gridWidth)
                            drawLine(colors.outlineVariant, Offset(left, bottom), Offset(plotRight, bottom), gridWidth)
                            nowX?.let {
                                drawLine(colors.primary, Offset(it, top), Offset(it, bottom), gridWidth)
                            }
                            val growth = progress.value.coerceIn(0f, 1f)
                            if (growth > 0f) {
                                barHeights.forEach { bar ->
                                    val height = bar.y * growth
                                    val offset = Offset(bar.x, bottom - height)
                                    val barSize = Size(barWidth, height)
                                    drawRoundRect(barColor, offset, barSize, barRadius)
                                }
                            }
                            drawPath(feelsLine, colors.secondary, style = feelsStroke)
                            drawPath(tempLine, colors.primary, style = lineStroke)
                            singleFeels?.let { drawCircle(colors.secondary, radius = feelsStroke.width, center = it) }
                            singleTemp?.let { drawCircle(colors.primary, radius = lineStroke.width, center = it) }
                            if (nowX != null && nowY != null) {
                                val center = Offset(nowX, nowY)
                                drawCircle(colors.surface, radius = 5.dp.toPx(), center = center)
                                drawCircle(colors.primary, radius = 4.dp.toPx(), center = center)
                            }

                            val labelColor = colors.onSurfaceVariant
                            if (flatLabels) {
                                drawText(lowLabel, labelColor, Offset(left - gap - lowLabel.size.width, (top + bottom - lowLabel.size.height) / 2))
                            } else {
                                drawText(highLabel, labelColor, Offset(left - gap - highLabel.size.width, top - highLabel.size.height / 2f))
                                drawText(lowLabel, labelColor, Offset(left - gap - lowLabel.size.width, bottom - lowLabel.size.height / 2f))
                            }
                            if (peakLabel != null && zeroLabel != null) {
                                drawText(peakLabel, labelColor, Offset(plotRight + gap, top - peakLabel.size.height / 2f))
                                drawText(zeroLabel, labelColor, Offset(plotRight + gap, bottom - zeroLabel.size.height / 2f))
                            }
                            ticks.forEachIndexed { index, tick ->
                                val x = left + tick.fraction * plotWidth - tick.label.size.width / 2f
                                val y = bottom + axisHeight / 2f + gap + (index % tickRows) * tickHeight
                                drawText(tick.label, labelColor, Offset(x, y))
                            }
                        }
                    },
            )
        }
    }
}

private data class HourTick(val fraction: Float, val label: TextLayoutResult)

private fun List<HourTick>.minimumPlotWidth(tickRows: Int, gap: Float): Float =
    (tickRows until size).maxOfOrNull { index ->
        val previous = this[index - tickRows]
        val next = this[index]
        val labelSpace = (previous.label.size.width + next.label.size.width) / 2f + gap
        labelSpace / (next.fraction - previous.fraction)
    } ?: 0f

private fun linePath(points: List<Offset?>): Path = Path().apply {
    var connected = false
    points.forEach { point ->
        if (point != null) {
            if (connected) lineTo(point.x, point.y) else moveTo(point.x, point.y)
        }
        connected = point != null
    }
}

@Composable
private fun LegendItem(label: String, color: Color, dashed: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Spacer(
            Modifier.size(width = 16.dp, height = 8.dp).drawWithCache {
                val stroke = 2.dp.toPx()
                val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null
                onDrawBehind {
                    drawLine(color, Offset(stroke, center.y), Offset(size.width - stroke, center.y), stroke, StrokeCap.Round, dash)
                }
            },
        )
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    }
}
