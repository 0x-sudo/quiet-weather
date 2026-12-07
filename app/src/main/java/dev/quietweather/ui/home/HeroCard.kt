package dev.quietweather.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.quietweather.R
import dev.quietweather.model.UnitPrefs
import dev.quietweather.model.TempUnit
import dev.quietweather.model.WeatherBundle
import dev.quietweather.ui.components.ConditionIcon
import dev.quietweather.ui.components.HeroBackdrop
import dev.quietweather.ui.components.charts.chartTemperature
import dev.quietweather.ui.components.conditionLabel
import dev.quietweather.ui.theme.numeric
import dev.quietweather.ui.theme.rememberWeatherColors
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import kotlin.math.abs

@Composable
internal fun HeroCard(bundle: WeatherBundle, units: UnitPrefs, alertCount: Int, showHighLow: Boolean) {
    val current = bundle.current
    val colors = rememberWeatherColors(current.condition, current.isDay)
    val type = MaterialTheme.typography
    val animate = weatherAnimationsEnabled()
    Surface(
        Modifier.fillMaxWidth(),
        MaterialTheme.shapes.extraLarge,
        color = colors.container,
        contentColor = colors.onContainer,
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
                val backdrop = lerp(colors.base, colors.accent, 0.45f).copy(alpha = 0.25f)
                HeroBackdrop(current.condition, current.isDay, backdrop, Modifier.matchParentSize(), animate)
                ConditionIcon(
                    current.condition, current.isDay, Modifier.size(66.dp),
                    tint = colors.base, accentTint = colors.accent,
                )
            }
            val temperature = if (current.temperatureC.isFinite()) chartTemperature(current.temperatureC, units)
                else stringResource(R.string.home_missing_temperature)
            val spokenTemperature = temperature(current.temperatureC, units, withUnit = true)
            Text(
                text = temperature,
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spokenTemperature },
                maxLines = 1,
                autoSize = remember { TextAutoSize.StepBased(minFontSize = 40.sp, maxFontSize = 120.sp, stepSize = 2.sp) },
                style = type.displayLargeEmphasized.numeric().copy(
                    fontSize = 120.sp,
                    lineHeight = 1.em,
                    letterSpacing = (-0.045).em,
                    textAlign = TextAlign.Center,
                ),
            )
            Text(
                stringResource(conditionLabel(current.condition)),
                style = type.titleLargeEmphasized,
                textAlign = TextAlign.Center,
            )
            val today = if (showHighLow) bundle.today() else null
            val difference = abs(current.apparentC - current.temperatureC) * if (units.temp == TempUnit.F) 1.8 else 1.0
            val showFeelsLike = difference.isFinite() && difference >= 3
            if (showFeelsLike || today != null) {
                FlowRow(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val chipColor = lerp(colors.container, colors.base, 0.16f)
                    if (showFeelsLike) {
                        HeroPill(
                            stringResource(R.string.home_feels_like, chartTemperature(current.apparentC, units)),
                            stringResource(R.string.home_feels_like, chartTemperature(current.apparentC, units, withUnit = true)),
                            chipColor,
                            colors.onContainer,
                        )
                    }
                    if (today != null) {
                        HeroPill(
                            stringResource(
                                R.string.home_high_low,
                                if (today.maxC.isFinite()) chartTemperature(today.maxC, units)
                                else stringResource(R.string.home_missing_temperature),
                                if (today.minC.isFinite()) chartTemperature(today.minC, units)
                                else stringResource(R.string.home_missing_temperature),
                            ),
                            stringResource(
                                R.string.home_high_low_spoken,
                                temperature(today.maxC, units),
                                temperature(today.minC, units),
                            ),
                            chipColor,
                            colors.onContainer,
                        )
                    }
                }
            }
            if (alertCount > 0) {
                val scheme = MaterialTheme.colorScheme
                val description = pluralStringResource(R.plurals.home_active_alerts, alertCount, alertCount)
                Surface(
                    Modifier.padding(top = 8.dp),
                    shape = CircleShape,
                    color = scheme.errorContainer,
                    contentColor = scheme.onErrorContainer,
                ) {
                    Row(
                        Modifier.clearAndSetSemantics { contentDescription = description }.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_alert), null, Modifier.size(18.dp))
                        Text(alertCount.toString(), style = type.labelLargeEmphasized.numeric())
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroPill(text: String, description: String, color: Color, contentColor: Color) {
    Surface(shape = CircleShape, color = color, contentColor = contentColor) {
        Text(
            text,
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                .clearAndSetSemantics { contentDescription = description },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLargeEmphasized.numeric(),
        )
    }
}

@Composable
internal fun temperature(celsius: Double, units: UnitPrefs, withUnit: Boolean = true): String =
    if (celsius.isFinite()) chartTemperature(celsius, units, withUnit) else stringResource(R.string.home_unavailable)
