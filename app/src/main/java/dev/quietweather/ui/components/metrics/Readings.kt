package dev.quietweather.ui.components.metrics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.quietweather.R
import dev.quietweather.model.AirQuality
import dev.quietweather.model.AqiCategory
import dev.quietweather.model.AqiScale
import dev.quietweather.model.Pollen
import dev.quietweather.model.PollenType
import dev.quietweather.ui.theme.numeric
import java.math.RoundingMode
import java.text.NumberFormat

private val usBands = intArrayOf(0, 50, 100, 150, 200, 300, 500)
private val euBands = intArrayOf(0, 20, 40, 60, 80, 100, 120)

@Composable
internal fun AqiReading(index: Int?, category: AqiCategory?, european: Boolean) {
    val colors = MaterialTheme.colorScheme
    val scale = stringResource(if (european) R.string.metric_aqi_eu else R.string.metric_aqi_us)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(scale, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        if (index == null || category == null) {
            Text(stringResource(R.string.metric_unavailable), style = MaterialTheme.typography.headlineMedium)
            return@Column
        }
        val bands = if (european) euBands else usBands
        val lower = bands[category.ordinal]
        val upper = bands[category.ordinal + 1]
        val fraction = ((index - lower.toFloat()) / (upper - lower)).coerceIn(0f, 1f)
        BoxWithConstraints(Modifier.widthIn(max = 272.dp).fillMaxWidth()) {
            val large = maxWidth >= with(LocalDensity.current) { 220.sp.toDp() }
            val valueStyle = if (large) MaterialTheme.typography.displaySmallEmphasized else MaterialTheme.typography.headlineMediumEmphasized
            Box(
                Modifier.fillMaxWidth().heightIn(min = maxWidth / 2 + 12.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                AqiArc(category, fraction, Modifier.matchParentSize())
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(decimalReading(index), style = valueStyle.numeric())
                    Text(stringResource(category.nameId(european)), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private fun AqiCategory.nameId(european: Boolean): Int = when (this) {
    AqiCategory.GOOD -> R.string.metric_aqi_good
    AqiCategory.MODERATE -> if (european) R.string.metric_aqi_fair else R.string.metric_moderate
    AqiCategory.UNHEALTHY_SENSITIVE -> if (european) R.string.metric_moderate else R.string.metric_aqi_sensitive
    AqiCategory.UNHEALTHY -> if (european) R.string.metric_aqi_poor else R.string.metric_aqi_unhealthy
    AqiCategory.VERY_UNHEALTHY -> if (european) R.string.metric_aqi_very_poor else R.string.metric_aqi_very_unhealthy
    AqiCategory.HAZARDOUS -> if (european) R.string.metric_aqi_extremely_poor else R.string.metric_aqi_hazardous
}

private enum class Pollutant(val symbol: Int, val spokenName: Int) {
    PM25(R.string.metric_pm25, R.string.metric_pm25_spoken),
    PM10(R.string.metric_pm10, R.string.metric_pm10_spoken),
    OZONE(R.string.metric_o3, R.string.metric_o3_spoken),
    NITROGEN_DIOXIDE(R.string.metric_no2, R.string.metric_no2_spoken),
    SULPHUR_DIOXIDE(R.string.metric_so2, R.string.metric_so2_spoken),
    CARBON_MONOXIDE(R.string.metric_co, R.string.metric_co_spoken),
}

@Composable
internal fun PollutantReadings(air: AirQuality, container: Color, content: Color) {
    val concentrations = listOf(air.pm25, air.pm10, air.ozone, air.nitrogenDioxide, air.sulphurDioxide, air.carbonMonoxide)
    if (concentrations.none { it != null && it.isFinite() && it >= 0 }) return
    Text(stringResource(R.string.metric_pollutant_unit), style = MaterialTheme.typography.labelMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pollutant.entries.forEachIndexed { index, pollutant ->
            val value = concentrations[index]?.takeIf { it.isFinite() && it >= 0 } ?: return@forEachIndexed
            val number = decimalReading(value)
            val spoken = stringResource(R.string.metric_pollutant_spoken, stringResource(pollutant.spokenName), number)
            Surface(
                modifier = Modifier.clearAndSetSemantics { contentDescription = spoken },
                shape = CircleShape,
                color = container,
                contentColor = content,
            ) {
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(pollutant.symbol), style = MaterialTheme.typography.labelLargeEmphasized)
                    Text(
                        number,
                        style = MaterialTheme.typography.labelMedium.numeric(),
                    )
                }
            }
        }
    }
}

@Composable
internal fun PollenReadings(pollen: List<Pollen>, actionableOnly: Boolean = false) {
    val available = pollen.mapNotNull {
        if (!it.grainsPerM3.isFinite() || it.grainsPerM3 < 0) return@mapNotNull null
        val level = pollenLevel(it)
        if (actionableOnly && level != R.string.metric_high && level != R.string.metric_very_high) return@mapNotNull null
        it to level
    }
    if (available.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!actionableOnly) Text(
            stringResource(R.string.metric_pollen), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmallEmphasized,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((reading, level) in available) {
                val type = when (reading.type) {
                    PollenType.ALDER -> R.string.metric_alder
                    PollenType.BIRCH -> R.string.metric_birch
                    PollenType.GRASS -> R.string.metric_grass
                    PollenType.MUGWORT -> R.string.metric_mugwort
                    PollenType.OLIVE -> R.string.metric_olive
                    PollenType.RAGWEED -> R.string.metric_ragweed
                }
                val band = when (level) {
                    R.string.metric_low -> AqiCategory.GOOD
                    R.string.metric_moderate -> AqiCategory.MODERATE
                    R.string.metric_high -> AqiCategory.UNHEALTHY_SENSITIVE
                    else -> AqiCategory.UNHEALTHY
                }
                Surface(shape = CircleShape, color = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).background(Color(AqiScale.colorArgb(band)), CircleShape))
                        Text(
                            stringResource(R.string.metric_pollen_level, stringResource(type), stringResource(level)),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

// National Allergy Bureau count bands in grains/m³, grouped by tree, grass, and weed.
private fun pollenLevel(pollen: Pollen): Int {
    val (moderate, high, veryHigh) = when (pollen.type) {
        PollenType.GRASS -> Triple(5, 20, 200)
        PollenType.MUGWORT, PollenType.RAGWEED -> Triple(10, 50, 500)
        else -> Triple(15, 90, 1500)
    }
    return when {
        pollen.grainsPerM3 < moderate -> R.string.metric_low
        pollen.grainsPerM3 < high -> R.string.metric_moderate
        pollen.grainsPerM3 < veryHigh -> R.string.metric_high
        else -> R.string.metric_very_high
    }
}

internal fun decimalReading(value: Number): String = NumberFormat.getNumberInstance().apply {
    isGroupingUsed = false
    maximumFractionDigits = 1
    roundingMode = RoundingMode.HALF_UP
}.format(value)

private val spokenUnits = mapOf(
    "°C" to R.string.metric_unit_celsius,
    "°F" to R.string.metric_unit_fahrenheit,
    "°" to R.string.metric_unit_degrees,
    "km/h" to R.string.metric_unit_kmh,
    "m/s" to R.string.metric_unit_ms,
    "mph" to R.string.metric_unit_mph,
    "kn" to R.string.metric_unit_knots,
    "Bft" to R.string.metric_unit_beaufort,
    "mm" to R.string.metric_unit_mm,
    "in" to R.string.metric_unit_inches,
    "hPa" to R.string.metric_unit_hpa,
    "inHg" to R.string.metric_unit_inhg,
    "mmHg" to R.string.metric_unit_mmhg,
    "km" to R.string.metric_unit_km,
    "mi" to R.string.metric_unit_miles,
    "m" to R.string.metric_unit_meters,
    "h" to R.string.metric_unit_hours,
    "min" to R.string.metric_unit_minutes,
)
private val unitsPattern = Regex(
    """(?<=\p{Nd})[\p{Zs}\t]*(${spokenUnits.keys.filter { it != "Bft" }.joinToString("|") { Regex.escape(it) }})(?!\p{L})|\b(Bft)(?=[\p{Zs}\t]+\p{Nd})""",
)

@Composable
internal fun ReadingText(value: String, style: TextStyle, compactUnit: Boolean = false, spokenOverride: String? = null) {
    val spoken = StringBuilder()
    val source = spokenOverride ?: value
    val display = if (compactUnit) AnnotatedString.Builder(value) else null
    var start = 0
    for (match in unitsPattern.findAll(source)) {
        val suffix = match.groups[1]?.value
        val unit = checkNotNull(suffix ?: match.groups[2]?.value)
        spoken.append(source, start, match.range.first)
        if (suffix != null) spoken.append(' ')
        spoken.append(stringResource(spokenUnits.getValue(unit)))
        start = match.range.last + 1
        if (display != null && suffix != null) {
            display.addStyle(SpanStyle(fontSize = style.fontSize * .68f), match.range.first, start)
        }
    }
    if (start > 0) spoken.append(source, start, source.length)
    val description = if (start > 0) spoken.toString() else spokenOverride
    val modifier = if (description == null) Modifier else Modifier.clearAndSetSemantics { contentDescription = description }
    val textStyle = style.copy(fontFeatureSettings = "tnum")
    if (display != null) Text(display.toAnnotatedString(), modifier, style = textStyle)
    else Text(value, modifier, style = textStyle)
}
