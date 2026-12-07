package dev.quietweather.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quietweather.R
import dev.quietweather.data.AstroCalc
import dev.quietweather.data.SettingsStore
import dev.quietweather.model.AirQuality
import dev.quietweather.model.AlertSeverity
import dev.quietweather.model.AqiScale
import dev.quietweather.model.Astro
import dev.quietweather.model.Condition
import dev.quietweather.model.DailyPoint
import dev.quietweather.model.Fmt
import dev.quietweather.model.MoonPhase
import dev.quietweather.model.UnitPrefs
import dev.quietweather.model.WeatherAlert
import dev.quietweather.model.WindUnit
import dev.quietweather.model.WeatherBundle
import dev.quietweather.ui.components.metrics.AqiReading
import dev.quietweather.ui.components.metrics.CloudRing
import dev.quietweather.ui.components.metrics.CompassDrawing
import dev.quietweather.ui.components.metrics.FeelsLikeTrack
import dev.quietweather.ui.components.metrics.HumidityGauge
import dev.quietweather.ui.components.metrics.LunarDisk
import dev.quietweather.ui.components.metrics.PollenReadings
import dev.quietweather.ui.components.metrics.PollutantReadings
import dev.quietweather.ui.components.metrics.PrecipitationBar
import dev.quietweather.ui.components.metrics.PressureDrawing
import dev.quietweather.ui.components.metrics.ReadingText
import dev.quietweather.ui.components.metrics.SunArc
import dev.quietweather.ui.components.metrics.UvDrawing
import dev.quietweather.ui.components.metrics.VisibilityBar
import dev.quietweather.ui.components.metrics.decimalReading
import dev.quietweather.ui.radar.severityLabel
import dev.quietweather.ui.theme.numeric
import dev.quietweather.ui.theme.tonalPalette
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/** Section container with an optional icon, title, and trailing slot. */
@Composable
fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    @DrawableRes icon: Int? = null,
    content: @Composable () -> Unit,
): Unit = SectionSurface(title, modifier, trailing, icon, MaterialTheme.colorScheme.surfaceContainerLow, content)

@Composable
private fun SectionSurface(
    title: String?,
    modifier: Modifier,
    trailing: (@Composable () -> Unit)?,
    @DrawableRes icon: Int?,
    container: Color,
    content: @Composable () -> Unit,
): Unit {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = container,
        contentColor = colors.onSurface,
    ) {
        Column(Modifier.padding(20.dp)) {
            if (title != null || trailing != null || icon != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (icon != null) {
                        val (iconContainer, iconContent) = when (icon) {
                            R.drawable.ic_air -> colors.tertiaryContainer to colors.onTertiaryContainer
                            R.drawable.ic_info -> colors.primaryContainer to colors.onPrimaryContainer
                            else -> colors.secondaryContainer to colors.onSecondaryContainer
                        }
                        ShapedIcon(icon, iconContainer, iconContent)
                    }
                    if (title != null) {
                        Text(
                            title,
                            Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleLargeEmphasized,
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    trailing?.invoke()
                }
                Spacer(Modifier.height(16.dp))
            }
            content()
        }
    }
}

/** Tonal metric tile with an emphasized value and optional supporting text and visual. */
@Composable
fun MetricTile(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    @DrawableRes icon: Int? = null,
    tileColors: Pair<Color, Color>? = null,
    singleLineTitle: Boolean = false,
    spokenSupporting: String? = null,
    visual: (@Composable () -> Unit)? = null,
): Unit {
    val colors = MaterialTheme.colorScheme
    val (container, onContainer) = when (icon) {
        R.drawable.ic_humidity, R.drawable.ic_pressure, R.drawable.ic_cloud, R.drawable.ic_sunset ->
            colors.secondaryContainer to colors.onSecondaryContainer
        R.drawable.ic_wind, R.drawable.ic_visibility -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    val (tileColor, tileInk) = tileColors ?: (lerp(colors.surfaceContainer, container, .58f) to onContainer)
    Surface(modifier, shape = RoundedCornerShape(20.dp), color = tileColor, contentColor = tileInk) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    val shape = when (icon) {
                        R.drawable.ic_thermometer, R.drawable.ic_visibility -> MaterialShapes.Cookie4Sided
                        R.drawable.ic_wind, R.drawable.ic_umbrella -> MaterialShapes.Clover4Leaf
                        R.drawable.ic_pressure, R.drawable.ic_sunrise -> MaterialShapes.Pill
                        R.drawable.ic_uv, R.drawable.ic_cloud -> MaterialShapes.Flower
                        else -> MaterialShapes.Cookie6Sided
                    }
                    ShapedIcon(icon, container, onContainer, shape = shape, size = 32.dp)
                }
                val style = MaterialTheme.typography.labelLargeEmphasized
                Text(
                    title,
                    style = style,
                    maxLines = if (singleLineTitle) 1 else Int.MAX_VALUE,
                    autoSize = if (singleLineTitle) TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize) else null,
                )
            }
            ReadingText(value, style = MaterialTheme.typography.headlineMediumEmphasized.numeric(), compactUnit = true)
            if (supporting != null) {
                ReadingText(supporting, style = MaterialTheme.typography.bodySmall, spokenOverride = spokenSupporting)
            }
            if (visual != null) {
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { visual() }
            }
        }
    }
}

/** AQI gauge with a disclosure for pollutants and pollen. */
@Composable
fun AirQualityCard(air: AirQuality, useEuropean: Boolean, modifier: Modifier = Modifier): Unit {
    val aqi = if (useEuropean) air.europeanAqi else air.usAqi
    val colors = MaterialTheme.colorScheme
    val category = aqi?.let { if (useEuropean) AqiScale.eu(it) else AqiScale.us(it) }
    val palette = remember(category) { category?.let { Color(AqiScale.colorArgb(it)).tonalPalette(0.10f) } }
    val dark = colors.surface.luminance() < 0.5f
    val container = palette?.get(if (colors.surface == Color.Black) 14 else if (dark) 19 else 94)
        ?.let { lerp(colors.surfaceContainerLow, it, 0.68f) }
        ?: colors.surfaceContainerLow
    val pollutantContainer = palette?.get(if (dark) 30 else 86) ?: colors.secondaryContainer
    val pollutantContent = if (palette != null) colors.onSurface else colors.onSecondaryContainer
    val hasDetails = remember(air) {
        listOf(air.pm25, air.pm10, air.ozone, air.nitrogenDioxide, air.sulphurDioxide, air.carbonMonoxide)
            .any { it != null && it.isFinite() && it >= 0 } || air.pollen.any { it.grainsPerM3.isFinite() && it.grainsPerM3 >= 0 }
    }
    val expandedLabel = stringResource(R.string.metric_expanded)
    val collapsedLabel = stringResource(R.string.metric_collapsed)
    var expanded by rememberSaveable { mutableStateOf(false) }
    SectionSurface(null, modifier, null, null, container) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AqiReading(aqi, category, useEuropean)
            if (!expanded) PollenReadings(air.pollen, actionableOnly = true)
            if (hasDetails) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)
                        .semantics {
                            stateDescription = if (expanded) expandedLabel else collapsedLabel
                        },
                ) {
                    Text(stringResource(R.string.metric_details))
                    Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(if (expanded) 180f else 0f))
                }
            }
            if (expanded && hasDetails) {
                PollutantReadings(air, pollutantContainer, pollutantContent)
                PollenReadings(air.pollen)
            }
        }
    }
}

/** 2-column grid of MetricTiles with mini visuals. */
@Composable
fun DetailsGrid(bundle: WeatherBundle, units: UnitPrefs, systemIs24: Boolean, modifier: Modifier = Modifier): Unit {
    val current = bundle.current
    val today = bundle.today()
    val unavailable = stringResource(R.string.metric_unavailable)
    val uv = current.uvIndex?.takeIf { it.isFinite() && it >= 0 }
    val visibility = current.visibilityM?.takeIf { it.isFinite() && it >= 0 }
    val humidity = current.humidity.coerceIn(0, 100)
    val cloudCover = current.cloudCover.coerceIn(0, 100)
    fun measurement(value: Double, format: (Double) -> String) =
        value.takeIf { it.isFinite() && it >= 0 }?.let(format) ?: unavailable
    val wind = measurement(current.windKmh) { Fmt.wind(it, units) }
    val gust = current.gustKmh.takeIf { it.isFinite() && it >= 0 }?.let { Fmt.wind(it, units) }
    SectionCard(stringResource(R.string.metric_details), modifier, icon = R.drawable.ic_info) {
        BoxWithConstraints {
            val wide = maxWidth >= with(LocalDensity.current) { 264.sp.toDp() }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow(wide) { tile ->
                    MetricTile(
                        stringResource(R.string.metric_feels_like),
                        current.apparentC.takeIf(Double::isFinite)?.let { Fmt.temp(it, units, withUnit = true) } ?: unavailable,
                        tile, icon = R.drawable.ic_thermometer,
                    ) { FeelsLikeTrack(current.temperatureC, current.apparentC) }
                    MetricTile(
                        stringResource(R.string.metric_humidity), Fmt.percent(humidity), tile,
                        current.dewPointC.takeIf(Double::isFinite)?.let {
                            stringResource(R.string.metric_dew_point, Fmt.temp(it, units, withUnit = true))
                        },
                        R.drawable.ic_humidity,
                    ) { HumidityGauge(humidity) }
                }
                DetailRow(wide) { tile ->
                    MetricTile(
                        stringResource(R.string.metric_wind), wind, tile,
                        gust?.let { stringResource(R.string.metric_gusts, sharedWindValue(it, units, wind != unavailable)) },
                        R.drawable.ic_wind,
                        spokenSupporting = gust?.let { stringResource(R.string.metric_gusts, it) },
                    ) {
                        if (current.windDirectionDeg >= 0) WindCompass(current.windDirectionDeg)
                    }
                    MetricTile(
                        stringResource(R.string.metric_uv), uv?.let(::decimalReading) ?: unavailable, tile,
                        uv?.let { stringResource(uvCategory(it)) },
                        R.drawable.ic_uv,
                    ) { UvDrawing(uv, Modifier) }
                }
                DetailRow(wide) { tile ->
                    MetricTile(
                        stringResource(R.string.metric_pressure), measurement(current.pressureHpa) { Fmt.pressure(it, units) }, tile,
                        icon = R.drawable.ic_pressure,
                    ) { PressureDial(current.pressureHpa) }
                    MetricTile(
                        stringResource(R.string.metric_visibility), visibility?.let { Fmt.distance(it, units) } ?: unavailable,
                        tile, icon = R.drawable.ic_visibility,
                    ) { VisibilityBar(visibility) }
                }
                DetailRow(wide) { tile ->
                    val hours = today?.precipitationHours?.takeIf { it.isFinite() && it >= 0 }
                    val duration = when {
                        hours == null || hours == 0.0 -> null
                        else -> {
                            val label = when {
                                today.snowfallSumCm > 0 && today.rainSumMm > 0 -> R.string.metric_mixed_duration
                                today.snowfallSumCm > 0 || today.condition in snowConditions -> R.string.metric_snow_duration
                                else -> R.string.metric_rain_duration
                            }
                            val formattedHours = if (hours < .1) {
                                stringResource(R.string.metric_precip_trace, decimalReading(.1))
                            } else {
                                decimalReading(hours)
                            }
                            stringResource(label, formattedHours)
                        }
                    }
                    MetricTile(
                        stringResource(R.string.metric_precipitation),
                        measurement(today?.precipitationSumMm ?: Double.NaN) { Fmt.precip(it, units) }, tile,
                        duration,
                        R.drawable.ic_umbrella,
                    ) { PrecipitationBar(hours) }
                    MetricTile(
                        stringResource(R.string.metric_cloud_cover), Fmt.percent(cloudCover), tile,
                        icon = R.drawable.ic_cloud,
                    ) { CloudRing(cloudCover) }
                }
            }
        }
    }
}

private val snowConditions = setOf(Condition.SNOW, Condition.HEAVY_SNOW, Condition.SNOW_GRAINS, Condition.SNOW_SHOWERS)

@Composable
private fun DetailRow(wide: Boolean, content: @Composable (Modifier) -> Unit) {
    if (wide) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            content(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content(Modifier.fillMaxWidth()) }
    }
}

private fun uvCategory(uv: Double): Int = when {
    uv < 3 -> R.string.metric_low
    uv < 6 -> R.string.metric_moderate
    uv < 8 -> R.string.metric_high
    uv < 11 -> R.string.metric_very_high
    else -> R.string.metric_extreme
}

/** Sun path and lunar phase, with local rise and set times. */
@Composable
internal fun SunMoonCard(
    today: DailyPoint,
    astro: Astro,
    zone: ZoneId,
    units: UnitPrefs,
    systemIs24: Boolean,
    modifier: Modifier,
    now: Long,
    nextSunrise: Long?,
) {
    val colors = MaterialTheme.colorScheme
    val unavailable = stringResource(R.string.metric_unavailable)
    val noEvent = stringResource(R.string.metric_no_event)
    fun time(epochMillis: Long?) = epochMillis?.let {
        Fmt.time(it, zone, units, systemIs24).replace(' ', '\u00A0')
    } ?: unavailable
    val sunrise = today.sunrise
    val sunset = today.sunset
    val afterSunset = sunset != null && now >= sunset
    val estimate = if (afterSunset && nextSunrise == null) {
        sunrise?.let { Instant.ofEpochMilli(it).atZone(zone).plusDays(1).toInstant().toEpochMilli() }
    } else null
    val upcomingSunrise = if (afterSunset) nextSunrise ?: estimate else sunrise
    val riseTime = time(upcomingSunrise)
    val rise = when {
        estimate != null -> stringResource(R.string.metric_tomorrow_approx, riseTime)
        afterSunset && nextSunrise != null -> stringResource(R.string.metric_tomorrow, riseTime)
        else -> riseTime
    }
    val spokenRise = if (estimate != null) stringResource(R.string.metric_tomorrow_about, riseTime) else rise
    val progress = if (afterSunset) null else AstroCalc.sunProgress(sunrise, sunset, now)
    val section = stringResource(R.string.metric_sun_moon)
    SectionCard(null, modifier.semantics { contentDescription = section }) {
        BoxWithConstraints {
            val wide = maxWidth >= with(LocalDensity.current) { 314.sp.toDp() }
            DetailRow(wide) { panel ->
                SkyPanel(panel, colors.tertiaryContainer, colors.onTertiaryContainer) {
                    SunArc(
                        progress, afterSunset = afterSunset, beforeSunrise = sunrise != null && sunrise > now,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    SkyTimes {
                        SkyTime(R.drawable.ic_sunrise, stringResource(R.string.metric_sunrise), rise, Modifier.weight(1f),
                            if (upcomingSunrise == null) noEvent else spokenRise)
                        SkyTime(R.drawable.ic_sunset, stringResource(R.string.metric_sunset), time(sunset), Modifier.weight(1f),
                            if (sunset == null) noEvent else time(sunset))
                    }
                }
                SkyPanel(panel, colors.secondaryContainer, colors.onSecondaryContainer) {
                    val phase = stringResource(phaseName(astro.phase))
                    val illumination = astro.moonIllumination.takeIf(Double::isFinite)
                    val percent = illumination?.let { Fmt.percent((it.coerceIn(0.0, 1.0) * 100).roundToInt()) }
                    val spoken = percent?.let {
                        stringResource(R.string.metric_moon_description, phase, stringResource(R.string.metric_illumination, it))
                    } ?: phase
                    Column(
                        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MoonPhaseView(astro)
                        Text(percent ?: unavailable, style = MaterialTheme.typography.titleMediumEmphasized.numeric())
                    }
                    SkyTimes {
                        SkyTime(R.drawable.ic_sunrise, stringResource(R.string.metric_moonrise), time(astro.moonrise), Modifier.weight(1f),
                            if (astro.moonrise == null) noEvent else time(astro.moonrise))
                        SkyTime(R.drawable.ic_sunset, stringResource(R.string.metric_moonset), time(astro.moonset), Modifier.weight(1f),
                            if (astro.moonset == null) noEvent else time(astro.moonset))
                    }
                }
            }
        }
    }
}

@Composable
private fun SkyPanel(
    modifier: Modifier,
    container: Color,
    onContainer: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier, RoundedCornerShape(20.dp),
        color = lerp(MaterialTheme.colorScheme.surfaceContainer, container, .46f),
        contentColor = onContainer,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
private fun SkyTimes(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

@Composable
private fun SkyTime(icon: Int, label: String, time: String, modifier: Modifier, spokenTime: String) {
    val spoken = stringResource(R.string.metric_sky_event, label, spokenTime)
    Column(
        modifier.clearAndSetSemantics { contentDescription = spoken },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(20.dp))
        Text(time, style = MaterialTheme.typography.labelMediumEmphasized.numeric(),
            textAlign = TextAlign.Center)
    }
}

internal fun sharedWindValue(formatted: String, units: UnitPrefs, hasPrimaryReading: Boolean): String = when {
    !hasPrimaryReading -> formatted
    units.wind == WindUnit.BEAUFORT -> formatted.substringAfter(' ')
    else -> formatted.substringBeforeLast(' ')
}

private fun phaseName(phase: MoonPhase): Int = when (phase) {
    MoonPhase.NEW -> R.string.metric_moon_new
    MoonPhase.WAXING_CRESCENT -> R.string.metric_moon_waxing_crescent
    MoonPhase.FIRST_QUARTER -> R.string.metric_moon_first_quarter
    MoonPhase.WAXING_GIBBOUS -> R.string.metric_moon_waxing_gibbous
    MoonPhase.FULL -> R.string.metric_moon_full
    MoonPhase.WANING_GIBBOUS -> R.string.metric_moon_waning_gibbous
    MoonPhase.LAST_QUARTER -> R.string.metric_moon_last_quarter
    MoonPhase.WANING_CRESCENT -> R.string.metric_moon_waning_crescent
}

/** Alert card; error container for SEVERE/EXTREME, tertiary container otherwise. Expandable description. */
@Composable
fun AlertCard(alert: WeatherAlert, zone: ZoneId, units: UnitPrefs, systemIs24: Boolean, modifier: Modifier = Modifier): Unit {
    val colors = MaterialTheme.colorScheme
    val severe = alert.severity == AlertSeverity.SEVERE || alert.severity == AlertSeverity.EXTREME
    var expanded by rememberSaveable(alert.id) { mutableStateOf(false) }
    val description = alert.description.trim().ifBlank { alert.headline.trim().takeUnless { it == alert.event }.orEmpty() }
    val instruction = alert.instruction?.trim().orEmpty()
    val canExpand = description.isNotBlank() || instruction.isNotBlank()
    val timeRange = alertTimeRange(alert, zone, units, systemIs24)
    val sender = alert.senderName?.trim()?.takeUnless { it.isBlank() || it.equals(alert.source, ignoreCase = true) }
    val source = if (sender == null) alert.source else stringResource(R.string.metric_alert_issuer, sender, alert.source)
    val context = LocalContext.current
    val settings = remember(context) { SettingsStore.settings(context) }.collectAsStateWithLifecycle()
    val sizeModifier = if (settings.value.animations && canExpand) {
        Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())
    } else {
        Modifier
    }
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = if (severe) colors.errorContainer else colors.tertiaryContainer,
        contentColor = if (severe) colors.onErrorContainer else colors.onTertiaryContainer,
    ) {
        Column(sizeModifier) {
            val action = if (canExpand) {
                val label = stringResource(if (expanded) R.string.metric_alert_collapse else R.string.metric_alert_expand)
                val state = stringResource(if (expanded) R.string.metric_expanded else R.string.metric_collapsed)
                Modifier.semantics { stateDescription = state }
                    .clickable(role = Role.Button, onClickLabel = label) { expanded = !expanded }
            } else {
                Modifier
            }
            Row(
                Modifier.fillMaxWidth().then(action).heightIn(min = 48.dp).padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShapedIcon(
                    R.drawable.ic_alert,
                    if (severe) colors.error else colors.tertiary,
                    if (severe) colors.onError else colors.onTertiary,
                    shape = MaterialShapes.Cookie4Sided,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(alert.event.ifBlank { alert.headline }, style = MaterialTheme.typography.titleLargeEmphasized)
                    if (alert.severity != AlertSeverity.UNKNOWN) {
                        Text(stringResource(severityLabel(alert.severity)), style = MaterialTheme.typography.labelLarge)
                    }
                    if (timeRange != null) Text(timeRange, style = MaterialTheme.typography.bodyMedium)
                    if (source.isNotBlank()) {
                        Text(stringResource(R.string.metric_alert_source, source), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (canExpand) {
                    Icon(
                        painterResource(R.drawable.ic_expand), null,
                        Modifier.size(24.dp).rotate(if (expanded) 180f else 0f),
                    )
                }
            }
            if (expanded && canExpand) {
                Column(
                    Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium)
                    if (instruction.isNotBlank() && instruction != description) {
                        Text(instruction, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun alertTimeRange(alert: WeatherAlert, zone: ZoneId, units: UnitPrefs, systemIs24: Boolean): String? {
    fun date(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate().toEpochDay()
    fun clock(time: Long) = Fmt.time(time, zone, units, systemIs24)
    val start = alert.onset
    val end = alert.expires
    val startDate = start?.let(::date)
    val endDate = end?.let(::date)
    val from = start?.let { stringResource(R.string.metric_alert_date_time, Fmt.dayLong(date(it)), clock(it)) }
    val to = end?.let {
        if (startDate == endDate) clock(it) else stringResource(R.string.metric_alert_date_time, Fmt.dayLong(date(it)), clock(it))
    }
    return when {
        from != null && to != null -> stringResource(R.string.metric_alert_range, from, to)
        from != null -> stringResource(R.string.metric_alert_from, from)
        to != null -> stringResource(R.string.metric_alert_until, to)
        else -> null
    }
}

/** Small visuals usable inside MetricTile. */
@Composable
fun WindCompass(directionDeg: Int, modifier: Modifier = Modifier): Unit {
    val direction = Fmt.windDirection(directionDeg)
    CompassDrawing(directionDeg, modifier.semantics { contentDescription = direction })
}

@Composable
fun UvGauge(uvIndex: Double, modifier: Modifier = Modifier): Unit {
    UvDrawing(uvIndex, modifier)
}

@Composable
fun PressureDial(hpa: Double, modifier: Modifier = Modifier): Unit {
    PressureDrawing(hpa, modifier)
}

@Composable
fun MoonPhaseView(astro: Astro, modifier: Modifier = Modifier): Unit {
    LunarDisk(astro, modifier)
}
