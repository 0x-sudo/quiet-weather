package dev.quietweather.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.model.Condition
import dev.quietweather.model.DailyPoint
import dev.quietweather.model.Fmt
import dev.quietweather.model.HourlyPoint
import dev.quietweather.model.MinutelyPoint
import dev.quietweather.model.UnitPrefs
import dev.quietweather.ui.components.charts.DayTemperaturePlot
import dev.quietweather.ui.components.charts.NowcastTimeline
import dev.quietweather.ui.components.charts.chartTemperature
import dev.quietweather.ui.components.charts.monotonePath
import dev.quietweather.ui.theme.numeric
import dev.quietweather.ui.theme.rememberWeatherColors
import java.time.ZoneId

/*
 * Pure presentational composables. Use MaterialTheme colors/typography/shapes/motionScheme only.
 * Draw charts/visuals with Canvas. Every composable must look good in light, dark, pure black, and at 200% font scale.
 * systemIs24: pass android.text.format.DateFormat.is24HourFormat(context) from the caller.
 */

/** The host supplies the current reading for the place shown by the daily list. */
internal val LocalChartCurrentTemperatureC = compositionLocalOf<Double?> { null }

/** The host supplies the app's animation setting. */
internal val LocalChartAnimationsEnabled = compositionLocalOf { true }

/** Horizontally scrolling hourly forecast with a smooth temperature curve and meaningful precipitation chances. */
@Composable
fun HourlyForecastRow(
    hours: List<HourlyPoint>,
    units: UnitPrefs,
    zone: ZoneId,
    systemIs24: Boolean,
    modifier: Modifier = Modifier,
) {
    if (hours.isEmpty()) return

    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val timeStyle = type.labelMedium
    val nowStyle = type.labelMediumEmphasized
    val tempStyle = type.labelLargeEmphasized.numeric()
    val chanceStyle = type.labelSmall.numeric()
    val now = stringResource(R.string.chart_now)
    val locale = LocalConfiguration.current.locales
    val resources = LocalResources.current
    val missing = stringResource(R.string.chart_missing_value)
    val timeLabels = remember(hours, now, zone, units, systemIs24, locale) {
        hours.mapIndexed { index, hour -> if (index == 0) now else Fmt.hour(hour.time, zone, units, systemIs24) }
    }
    val temperatures = remember(hours, units, missing, locale) {
        hours.map { if (it.temperatureC.isFinite()) Fmt.temp(it.temperatureC, units) else missing }
    }
    val chances = remember(hours, locale) {
        hours.map { hour -> hour.precipitationProbability?.let(Fmt::percent) }
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val (columnWidth, tempLabelHeight, chanceHeight) = remember(
        timeLabels, temperatures, chances, measurer, timeStyle, nowStyle, tempStyle, chanceStyle, density,
    ) {
        val tempSizes = temperatures.distinct().map { measurer.measure(it, tempStyle).size }
        val chanceSizes = hours.indices.filter { (hours[it].precipitationProbability ?: -1) >= VISIBLE_RAIN_CHANCE }
            .mapNotNull { chances[it] }.distinct().map { measurer.measure(it, chanceStyle).size }
        val width = maxOf(
            measurer.measure(now, nowStyle).size.width,
            timeLabels.drop(1).distinct().maxOfOrNull { measurer.measure(it, timeStyle).size.width } ?: 0,
            tempSizes.maxOf { it.width },
            chanceSizes.maxOfOrNull { it.width } ?: 0,
        )
        with(density) {
            Triple(
                maxOf(56.dp, width.toDp() + 16.dp),
                tempSizes.maxOf { it.height }.toDp(),
                chanceSizes.maxOfOrNull { (it.height + 2.dp.roundToPx()).toDp() } ?: 0.dp,
            )
        }
    }
    val scroll = rememberLazyListState()
    val scale = remember(hours, scroll) {
        derivedStateOf(structuralEqualityPolicy()) {
            val visible = scroll.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull()?.index ?: 0
            val last = visible.lastOrNull()?.index ?: hours.lastIndex
            hourlyTemperatureScale(hours, first, last)
        }
    }
    val plotTop = tempLabelHeight + 6.dp
    val plotHeight = 28.dp
    val bandHeight = plotTop + plotHeight + 7.dp
    val offsets = remember(hours, scale, plotTop) {
        derivedStateOf {
            val (center, span) = scale.value
            hours.map { hour ->
                hour.temperatureC.takeIf(Double::isFinite)?.let {
                    plotTop + plotHeight * (0.5 + (center - it) / span).coerceIn(0.0, 1.0).toFloat()
                }
            }
        }
    }
    Box(modifier.padding(vertical = 8.dp).clipToBounds()) {
        HourlyTemperatureBand(
            offsets, columnWidth, scroll,
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(bandHeight),
        )
        LazyRow(state = scroll) {
            items(hours.size) { index ->
                val hour = hours[index]
                val isNow = index == 0
                val colors = rememberWeatherColors(hour.condition, hour.isDay)
                val condition = stringResource(conditionLabel(hour.condition))
                val temperature = chartTemperature(hour.temperatureC, units, withUnit = true)
                val chance = chances[index]
                val time = timeLabels[index]
                val description = remember(time, condition, temperature, chance, resources, locale) {
                    resources.getString(R.string.chart_hour_description, time, condition, temperature) +
                        (chance?.let { resources.getString(R.string.chart_hour_chance, it) } ?: "")
                }
                Column(
                    Modifier.width(columnWidth).clearAndSetSemantics { contentDescription = description },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ForecastTime(time, isNow, timeStyle, nowStyle)
                    Spacer(Modifier.height(4.dp))
                    ConditionIcon(
                        hour.condition, hour.isDay, Modifier.size(28.dp),
                        tint = lerp(scheme.onSurfaceVariant, colors.base, 0.25f),
                        accentTint = lerp(scheme.onSurfaceVariant, colors.accent, 0.30f),
                    )
                    if (chanceHeight > 0.dp) {
                        Box(Modifier.height(chanceHeight), contentAlignment = Alignment.Center) {
                            if (chance != null && (hour.precipitationProbability ?: -1) >= VISIBLE_RAIN_CHANCE) {
                                Text(chance, color = scheme.onSurfaceVariant, style = chanceStyle)
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(bandHeight)) {
                        Text(
                            temperatures[index],
                            Modifier.fillMaxWidth().offset {
                                val y = offsets.value[index] ?: (plotTop + plotHeight / 2)
                                IntOffset(0, (y - tempLabelHeight - 4.dp).roundToPx())
                            },
                            color = scheme.onSurface, textAlign = TextAlign.Center, style = tempStyle,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ForecastTime(
    label: String,
    marked: Boolean,
    style: TextStyle,
    markedStyle: TextStyle = style,
) {
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = if (marked) colors.onSurface else colors.onSurfaceVariant,
            style = if (marked) markedStyle else style, maxLines = 1, softWrap = false)
        Spacer(Modifier.size(10.dp, 2.dp).then(
            if (marked) Modifier.background(colors.primary, CircleShape) else Modifier,
        ))
    }
}

@Composable
private fun HourlyTemperatureBand(
    offsets: State<List<Dp?>>,
    columnWidth: Dp,
    scroll: LazyListState,
    modifier: Modifier,
) {
    val color = MaterialTheme.colorScheme.primary
    val columnPx = with(LocalDensity.current) { columnWidth.roundToPx() }
    Spacer(modifier.drawWithCache {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val segments = mutableListOf<MutableList<Offset>>()
        var segment = mutableListOf<Offset>()
        offsets.value.forEachIndexed { index, y ->
            if (y != null) {
                val x = columnPx * (index + 0.5f)
                segment += Offset(if (rtl) size.width - x else x, y.toPx())
            } else if (segment.isNotEmpty()) {
                segments += segment
                segment = mutableListOf()
            }
        }
        if (segment.isNotEmpty()) segments += segment

        val curves = segments.filter { it.size > 1 }.map { points ->
            val line = monotonePath(points)
            val area = Path().apply {
                addPath(line)
                lineTo(points.last().x, size.height)
                lineTo(points.first().x, size.height)
                close()
            }
            line to area
        }
        val dots = segments.flatten()
        val fill = Brush.verticalGradient(
            listOf(color.copy(alpha = 0.20f), color.copy(alpha = 0f)),
            startY = dots.minOfOrNull { it.y } ?: 0f,
        )
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        val dotRadius = 2.75.dp.toPx()
        onDrawBehind {
            val scrolled = scroll.firstVisibleItemIndex * columnPx + scroll.firstVisibleItemScrollOffset
            translate(left = if (rtl) scrolled.toFloat() else -scrolled.toFloat()) {
                curves.forEach { (line, area) ->
                    drawPath(area, fill)
                    drawPath(line, color, style = stroke)
                }
                dots.forEach { drawCircle(color, radius = dotRadius, center = it) }
            }
        }
    })
}

private fun hourlyTemperatureScale(hours: List<HourlyPoint>, first: Int, last: Int): Pair<Double, Double> {
    var low = Double.POSITIVE_INFINITY
    var high = Double.NEGATIVE_INFINITY
    for (index in first..minOf(last, hours.lastIndex)) {
        val value = hours[index].temperatureC
        if (value.isFinite()) {
            low = minOf(low, value)
            high = maxOf(high, value)
        }
    }
    if (!low.isFinite()) return 0.0 to 6.0
    return (low + (high - low) / 2) to (high - low).coerceAtLeast(6.0)
}
private const val VISIBLE_RAIN_CHANCE = 40
private const val COOL_TEMP_C = -15.0
private const val WARM_TEMP_C = 35.0

/** Scrollable day cards with aligned min/max ranges on one temperature scale. */
@Composable
fun DailyForecastRow(
    days: List<DailyPoint>,
    units: UnitPrefs,
    onDayClick: (DailyPoint) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (days.isEmpty()) return

    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val dayStyle = type.labelMedium
    val tempStyle = type.labelLargeEmphasized.numeric()
    val minStyle = type.labelMedium.numeric()
    val chanceStyle = type.labelSmall.numeric()
    val today = stringResource(R.string.chart_today)
    val currentC = LocalChartCurrentTemperatureC.current?.takeIf(Double::isFinite)
    val locales = LocalConfiguration.current.locales
    val resources = LocalResources.current
    val missing = stringResource(R.string.chart_missing_value)
    val (lows, highs) = remember(days, units.temp, missing, locales) {
        fun label(celsius: Double) = if (celsius.isFinite()) Fmt.temp(celsius, units) else missing
        days.map { label(it.minC) } to days.map { label(it.maxC) }
    }
    val (low, high) = remember(days) {
        val values = days.flatMap { listOf(it.minC, it.maxC) }.filter(Double::isFinite)
        val minimum = values.minOrNull() ?: 0.0
        minimum to (values.maxOrNull() ?: minimum)
    }
    val span = high - low
    val dayNames = remember(days, today, locales) {
        days.mapIndexed { index, day -> if (index == 0) today else Fmt.dayShort(day.epochDay) }
    }
    val chances = remember(days, locales) {
        days.map { it.precipitationProbabilityMax?.let(Fmt::percent) }
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val (columnWidth, chanceHeight) = remember(
        days, dayNames, lows, highs, chances, dayStyle, tempStyle, chanceStyle, measurer, density,
    ) {
        with(density) {
            val chanceSizes = days.indices.filter { (days[it].precipitationProbabilityMax ?: -1) >= VISIBLE_RAIN_CHANCE }
                .mapNotNull { chances[it] }.distinct().map { measurer.measure(it, chanceStyle).size }
            val width = maxOf(
                dayNames.distinct().maxOf { measurer.measure(it, dayStyle).size.width }.toDp(),
                (lows + highs).distinct().maxOf { measurer.measure(it, tempStyle).size.width }.toDp(),
                chanceSizes.maxOfOrNull { it.width }?.toDp() ?: 0.dp,
            )
            maxOf(56.dp, width + 12.dp) to (chanceSizes.maxOfOrNull { it.height }?.toDp() ?: 0.dp)
        }
    }
    val cool = rememberWeatherColors(Condition.RAIN, isDay = true).base
    val warm = rememberWeatherColors(Condition.CLEAR, isDay = true).base
    val surface = scheme.surfaceContainerLow
    val scroll = rememberLazyListState()

    LazyRow(
        modifier.fillMaxWidth().drawWithCache {
            val edge = 10.dp.toPx()
            val start = Brush.horizontalGradient(listOf(surface, Color.Transparent), endX = edge)
            val end = Brush.horizontalGradient(listOf(Color.Transparent, surface), startX = size.width - edge, endX = size.width)
            val rtl = layoutDirection == LayoutDirection.Rtl
            onDrawWithContent {
                drawContent()
                if (if (rtl) scroll.canScrollForward else scroll.canScrollBackward) {
                    drawRect(start, size = Size(edge, size.height))
                }
                if (if (rtl) scroll.canScrollBackward else scroll.canScrollForward) {
                    drawRect(end, Offset(size.width - edge, 0f), Size(edge, size.height))
                }
            }
        },
        state = scroll,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        itemsIndexed(days, key = { _, day -> day.epochDay }, contentType = { _, _ -> "day" }) { index, day ->
            val isToday = index == 0
            val colors = rememberWeatherColors(day.condition, isDay = true)
            val ink = scheme.onSurface
            val dayName = if (isToday) today else remember(day.epochDay, locales) { Fmt.dayLong(day.epochDay) }
            val condition = stringResource(conditionLabel(day.condition))
            val minimum = chartTemperature(day.minC, units, withUnit = true)
            val maximum = chartTemperature(day.maxC, units, withUnit = true)
            val current = currentC.takeIf { isToday }
            val chance = chances[index]
            val description = remember(dayName, condition, minimum, maximum, chance, current, units.temp, locales, resources) {
                resources.getString(R.string.chart_day_description, dayName, condition, minimum, maximum) +
                    (chance?.let { resources.getString(R.string.chart_hour_chance, it) } ?: "") +
                    (current?.let { resources.getString(R.string.chart_day_current, Fmt.temp(it, units, withUnit = true)) } ?: "")
            }
            Column(
                Modifier.width(columnWidth).clip(RoundedCornerShape(16.dp))
                    .semantics(mergeDescendants = true) { contentDescription = description }
                    .clickable(role = Role.Button) { onDayClick(day) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.clearAndSetSemantics {},
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ForecastTime(dayNames[index], isToday, dayStyle)
                    ConditionIcon(
                        day.condition, isDay = true, Modifier.size(24.dp),
                        tint = lerp(scheme.onSurfaceVariant, colors.base, 0.25f),
                        accentTint = lerp(scheme.onSurfaceVariant, colors.accent, 0.30f),
                    )
                    if (chanceHeight > 0.dp) {
                        Box(Modifier.height(chanceHeight), contentAlignment = Alignment.Center) {
                            if (chance != null && (day.precipitationProbabilityMax ?: -1) >= VISIBLE_RAIN_CHANCE) {
                                Text(chance, color = scheme.onSurfaceVariant, style = chanceStyle, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    Text(highs[index], color = ink, style = tempStyle, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(16.dp).height(52.dp).drawWithCache {
                        val radius = 5.dp.toPx()
                        val inset = radius + 1.dp.toPx()
                        fun y(c: Double): Float {
                            val fraction = if (span > 0.0) ((c - low) / span).toFloat() else 0.5f
                            return size.height - inset - (size.height - 2 * inset) * fraction
                        }
                        val warmY = y(WARM_TEMP_C)
                        val coolY = y(COOL_TEMP_C)
                        // Anchor the gradient in Celsius so a given temperature keeps its color.
                        val gradient = if (warmY < coolY) {
                            Brush.verticalGradient(listOf(warm, cool), startY = warmY, endY = coolY)
                        } else {
                            val fraction = ((low - COOL_TEMP_C) / (WARM_TEMP_C - COOL_TEMP_C)).coerceIn(0.0, 1.0)
                            SolidColor(lerp(cool, warm, fraction.toFloat()))
                        }
                        val left = size.width / 2 - radius
                        val top = (y(maxOf(day.minC, day.maxC)) - radius).coerceAtLeast(0f)
                        val bottom = (y(minOf(day.minC, day.maxC)) + radius).coerceAtMost(size.height)
                        val currentDot = current?.let { Offset(size.width / 2, y(it.coerceIn(low, high))) }
                        val track = ink.copy(alpha = 0.10f)
                        onDrawBehind {
                            drawRoundRect(track, Offset(left, 0f), Size(radius * 2, size.height), CornerRadius(radius))
                            if (day.minC.isFinite() && day.maxC.isFinite()) {
                                drawRoundRect(gradient, Offset(left, top), Size(radius * 2, bottom - top), CornerRadius(radius))
                            }
                            if (currentDot != null) {
                                drawCircle(surface, inset, currentDot)
                                drawCircle(ink, radius * 0.48f, currentDot)
                            }
                        }
                    })
                    Text(lows[index], color = scheme.onSurfaceVariant, style = minStyle, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** Detailed hourly chart for one day (temperature line + precipitation bars + feels-like line), used in Day detail sheet. */
@Composable
fun DayHourlyChart(
    hours: List<HourlyPoint>,
    units: UnitPrefs,
    zone: ZoneId,
    systemIs24: Boolean,
    modifier: Modifier = Modifier,
) {
    DayTemperaturePlot(hours, units, zone, systemIs24, modifier)
}

/** Nowcast: time markers + 15-minute precipitation bars for the next 2 h. Renders nothing if no precipitation. */
@Composable
fun NowcastCard(
    points: List<MinutelyPoint>,
    units: UnitPrefs,
    zone: ZoneId,
    systemIs24: Boolean,
    modifier: Modifier = Modifier,
) {
    NowcastTimeline(points, units, zone, systemIs24, modifier)
}
