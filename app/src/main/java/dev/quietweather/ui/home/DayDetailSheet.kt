package dev.quietweather.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.quietweather.R
import dev.quietweather.data.AppSettings
import dev.quietweather.model.DailyPoint
import dev.quietweather.model.Fmt
import dev.quietweather.model.HourlyPoint
import dev.quietweather.model.UnitPrefs
import dev.quietweather.model.WeatherBundle
import dev.quietweather.ui.components.ConditionIcon
import dev.quietweather.ui.components.DayHourlyChart
import dev.quietweather.ui.components.LocalChartAnimationsEnabled
import dev.quietweather.ui.components.LocalChartCurrentTemperatureC
import dev.quietweather.ui.components.MetricTile
import dev.quietweather.ui.components.conditionLabel
import dev.quietweather.ui.components.sharedWindValue
import dev.quietweather.ui.theme.numeric
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import java.text.NumberFormat
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DayDetailSheet(bundle: WeatherBundle, day: DailyPoint, settings: AppSettings, systemIs24: Boolean, onDismiss: () -> Unit) {
    val zone = remember(bundle.timezone) { bundle.zone }
    val units = settings.units
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    val animate = weatherAnimationsEnabled()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        CompositionLocalProvider(
            LocalChartCurrentTemperatureC provides bundle.current.temperatureC,
            LocalChartAnimationsEnabled provides settings.animations,
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        Fmt.dayLong(day.epochDay), Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineMediumEmphasized,
                    )
                    IconButton(onClick = {
                        if (animate) scope.launch {
                            sheet.hide()
                            onDismiss()
                        } else onDismiss()
                    }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.home_close_day))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConditionIcon(day.condition, isDay = true, tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(conditionLabel(day.condition)), style = MaterialTheme.typography.titleMediumEmphasized)
                }
                key(bundle.place.id, day.epochDay) {
                    DayForecast(bundle, day.epochDay, zone, units, systemIs24)
                }

                DayTemperature(day, units)
                val unavailable = stringResource(R.string.home_missing_temperature)
                val wind = day.windMaxKmh.takeIf { it.isFinite() && it >= 0 }?.let { Fmt.wind(it, units) }
                val gust = day.gustMaxKmh.takeIf { it.isFinite() && it >= 0 }?.let { Fmt.wind(it, units) }
                DayMetrics(
                    listOf(
                        ForecastMetric(
                            R.string.home_precipitation,
                            day.precipitationSumMm.takeIf(Double::isFinite)?.let { Fmt.precip(it, units) } ?: unavailable,
                            R.drawable.ic_umbrella,
                            day.precipitationProbabilityMax?.takeUnless { it == 0 && day.precipitationSumMm == 0.0 }
                                ?.let { stringResource(R.string.home_precip_chance, Fmt.percent(it)) },
                        ),
                        ForecastMetric(
                            R.string.home_wind, wind ?: unavailable, R.drawable.ic_wind,
                            listOfNotNull(
                                day.windDominantDeg.takeIf { it >= 0 }?.let(Fmt::windDirection),
                                gust?.let { stringResource(R.string.metric_gusts, sharedWindValue(it, units, wind != null)) },
                            ).joinToString(" · ").ifEmpty { null },
                            gust?.let {
                                val gustLabel = stringResource(R.string.metric_gusts, it)
                                listOfNotNull(day.windDominantDeg.takeIf { it >= 0 }?.let(Fmt::windDirection), gustLabel)
                                    .joinToString(" · ")
                            },
                        ),
                        ForecastMetric(
                            R.string.home_uv,
                            day.uvIndexMax?.takeIf { it.isFinite() && it >= 0 }
                                ?.let { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(it) } ?: unavailable,
                            R.drawable.ic_uv,
                        ),
                        ForecastMetric(
                            R.string.home_sunrise, day.sunrise?.let { Fmt.time(it, zone, units, systemIs24) } ?: unavailable,
                            R.drawable.ic_sunrise,
                        ),
                        ForecastMetric(
                            R.string.home_sunset, day.sunset?.let { Fmt.time(it, zone, units, systemIs24) } ?: unavailable,
                            R.drawable.ic_sunset,
                        ),
                    ),
                )
            }
        }
    }
}

@Composable
private fun DayTemperature(day: DailyPoint, units: UnitPrefs) {
    val colors = MaterialTheme.colorScheme
    val missing = stringResource(R.string.home_missing_temperature)
    val high = if (day.maxC.isFinite()) temperature(day.maxC, units, withUnit = false) else missing
    val low = if (day.minC.isFinite()) temperature(day.minC, units, withUnit = false) else missing
    val spoken = stringResource(
        R.string.home_high_low_spoken, temperature(day.maxC, units), temperature(day.minC, units),
    )
    val values = listOf(day.minC, day.maxC, day.apparentMinC, day.apparentMaxC).filter(Double::isFinite)
    val lower = values.minOrNull() ?: 0.0
    val upper = values.maxOrNull() ?: lower
    // Give a constant range room for a centered dot.
    val scale = if (lower == upper) (lower - 0.5)..(upper + 0.5) else lower..upper
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                val style = MaterialTheme.typography.displaySmallEmphasized.numeric()
                Text(
                    stringResource(R.string.home_temperature_high_low, high, low), Modifier.weight(1f, fill = false),
                    style = style,
                    autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = style.fontSize),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text("°${units.temp.name}", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
            }
            TemperatureRange(
                R.string.home_temperature_actual, day.minC, day.maxC, scale, units, colors.onSecondaryContainer,
            )
            TemperatureRange(
                R.string.home_day_feels_like, day.apparentMinC, day.apparentMaxC, scale, units,
                colors.onSecondaryContainer.copy(alpha = 0.68f),
            )
        }
    }
}

@Composable
private fun TemperatureRange(
    label: Int, low: Double, high: Double, scale: ClosedFloatingPointRange<Double>, units: UnitPrefs, ink: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMediumEmphasized)
        if (low.isFinite() && high.isFinite()) {
            val summary = stringResource(R.string.home_day_range, temperature(low, units), temperature(high, units))
            val track = LocalContentColor.current.copy(alpha = 0.16f)
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                    val radius = 2.dp.toPx()
                    fun position(value: Double): Offset {
                        val fraction = ((value - scale.start) / (scale.endInclusive - scale.start)).toFloat()
                        val fromLeft = if (layoutDirection == LayoutDirection.Ltr) fraction else 1f - fraction
                        return Offset(radius + fromLeft * (size.width - 2 * radius), center.y)
                    }
                    drawLine(track, position(scale.start), position(scale.endInclusive), radius * 2, StrokeCap.Round)
                    if (low == high) drawCircle(ink, radius, position(low))
                    else drawLine(ink, position(low), position(high), radius * 2, StrokeCap.Round)
                }

            }
        } else {
            Text(stringResource(R.string.home_missing_temperature), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun DayForecast(bundle: WeatherBundle, epochDay: Long, zone: ZoneId, units: UnitPrefs, systemIs24: Boolean) {
    val hours by produceState<List<HourlyPoint>?>(null, bundle, epochDay) {
        value = withContext(Dispatchers.Default) { bundle.hourlyForDay(epochDay) }
    }
    val points = hours ?: return
    HomeForecastCard(R.string.home_hourly) {
        if (points.isNotEmpty()) {
            DayHourlyChart(points, units, zone, systemIs24)
        } else {
            Text(stringResource(R.string.home_hourly_unavailable), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private data class ForecastMetric(
    val title: Int,
    val value: String,
    val icon: Int,
    val supporting: String? = null,
    val spokenSupporting: String? = null,
)

@Composable
private fun DayMetrics(metrics: List<ForecastMetric>) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        metrics.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach {
                    MetricTile(
                        stringResource(it.title), it.value, Modifier.weight(1f), it.supporting, it.icon,
                        tileColors = colors.surfaceContainerHigh to colors.onSurface,
                        singleLineTitle = true,
                        spokenSupporting = it.spokenSupporting,
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
