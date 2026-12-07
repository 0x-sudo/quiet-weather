package dev.quietweather.ui.radar

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.data.MapSettings
import dev.quietweather.map.MapFrame
import dev.quietweather.map.RAIN_OPACITY
import dev.quietweather.model.Fmt
import dev.quietweather.model.UnitPrefs
import dev.quietweather.model.WindUnit
import dev.quietweather.ui.theme.numeric
import kotlin.math.roundToInt

internal enum class MapField(@param:StringRes val label: Int, @param:StringRes val description: Int, val icon: Int) {
    RADAR(R.string.radar_title, R.string.map_layer_radar_detail, R.drawable.ic_radar),
    RAIN(R.string.map_layer_rain, R.string.map_layer_rain_detail, R.drawable.ic_umbrella),
    SATELLITE(R.string.map_layer_satellite, R.string.map_layer_satellite_detail, R.drawable.ic_sunrise),
    INFRARED(R.string.map_layer_ir, R.string.map_layer_ir_detail, R.drawable.ic_cloud),
    WIND(R.string.map_layer_wind, R.string.map_layer_wind_detail, R.drawable.ic_wind),
}

@Composable
internal fun MapTimeline(
    field: MapField,
    prefs: MapSettings,
    units: UnitPrefs,
    frames: List<MapFrame>,
    index: Int,
    format: (Long) -> String,
    motion: Boolean,
    playing: Boolean,
    canPlay: Boolean,
    onPlay: (Boolean) -> Unit,
    onScrub: (Int) -> Unit,
    onField: (MapField) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (field == MapField.RADAR || field == MapField.RAIN) {
        ButtonGroup(
            overflowIndicator = {},
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            customItem(
                buttonGroupContent = {
                    ToggleButton(
                        checked = field == MapField.RADAR, onCheckedChange = { onField(MapField.RADAR) },
                        modifier = Modifier.weight(1f), shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    ) { Text(stringResource(R.string.map_observed)) }
                },
                menuContent = {},
            )
            customItem(
                buttonGroupContent = {
                    ToggleButton(
                        checked = field == MapField.RAIN, onCheckedChange = { onField(MapField.RAIN) },
                        modifier = Modifier.weight(1f), shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                    ) { Text(stringResource(R.string.map_forecast)) }
                },
                menuContent = {},
            )
        }
    }
    val frame = frames.getOrNull(index)
    val stamp = frame?.let { format(it.time) }
    if (stamp != null) Text(stamp, style = MaterialTheme.typography.titleMediumEmphasized.numeric())
    when (field) {
        MapField.RADAR -> RadarLegend(prefs)
        MapField.RAIN -> {
            Text(stringResource(R.string.map_hourly_precip), style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
            LegendStrip(
                forecastColors, RAIN_OPACITY, stringResource(R.string.map_hourly_precip),
                stringResource(R.string.map_precip_trace), cappedReading(Fmt.precip(150.0, units)),
            )
        }
        MapField.WIND -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(R.drawable.ic_arrow_up), stringResource(R.string.map_wind_arrow),
                Modifier.size(18.dp).rotate(90f), tint = colors.onSurfaceVariant)
            Text(cappedReading(Fmt.wind(WIND_ARROW_MAX_KMH, units), prefix = units.wind == WindUnit.BEAUFORT),
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        MapField.INFRARED -> LegendStrip(
            listOf(Color.Black, Color.White), 1f, stringResource(R.string.map_layer_ir),
            stringResource(R.string.map_ir_warmer), stringResource(R.string.map_ir_colder),
        )
        MapField.SATELLITE -> Unit
    }
    if (stamp == null) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (motion && field != MapField.SATELLITE) {
            val action = stringResource(
                if (field == MapField.WIND) {
                    if (playing) R.string.map_stop_particles else R.string.map_play_particles
                } else if (playing) R.string.radar_pause else R.string.radar_play,
            )
            FilledIconToggleButton(
                checked = playing, onCheckedChange = onPlay,
                enabled = canPlay,
                modifier = Modifier.size(56.dp),
                shapes = IconButtonDefaults.toggleableShapes(
                    shape = RoundedCornerShape(20.dp), checkedShape = RoundedCornerShape(28.dp),
                ),
                colors = IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
                    checkedContainerColor = colors.primary, checkedContentColor = colors.onPrimary,
                ),
            ) {
                SolidPlayback(playing, action)
            }
        }
        if (frames.size > 1) Column(Modifier.weight(1f)) {
            val slider = remember(frames.size, field) {
                SliderState(index.toFloat(), steps = frames.size - 2, trackRange = 0f..frames.lastIndex.toFloat())
            }
            slider.value = index.toFloat()
            Slider(
                state = slider,
                onValueChange = { onScrub(it.roundToInt().coerceIn(frames.indices)) },
                modifier = Modifier.semantics { stateDescription = stamp },
                colors = SliderDefaults.colors(
                    thumbColor = colors.primary, activeTrackColor = colors.primary, activeTickColor = colors.onPrimary,
                ),
            )

        }
    }
}

private fun cappedReading(value: String, prefix: Boolean = false): String =
    if (prefix) "$value+" else "${value.substringBeforeLast(' ')}+ ${value.substringAfterLast(' ')}"

// Sampled from GeoMet GetLegendGraphic for the CAPA24-LINEAR style used by the tiles.
private val forecastColors = listOf(
    Color(0xFFB6D4FE), Color(0xFFA6CBFE), Color(0xFF89B5FE), Color(0xFF3BA1F2), Color(0xFF23E5D9),
    Color(0xFF33EAC9), Color(0xFF64FE99), Color(0xFFFEF700), Color(0xFFFE6B00), Color(0xFFF00500),
    Color(0xFF990000), Color(0xFF350000),
)

@Composable
private fun SolidPlayback(pausedIcon: Boolean, label: String) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp).semantics { contentDescription = label }) {
        val path = Path()
        if (pausedIcon) {
            for (x in listOf(0.22f, 0.59f)) path.addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    rect = androidx.compose.ui.geometry.Rect(size.width * x, size.height * 0.14f,
                        size.width * (x + 0.22f), size.height * 0.86f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.8.dp.toPx()),
                ),
            )
        } else {
            path.moveTo(size.width * 0.23f, size.height * 0.13f)
            path.quadraticTo(size.width * 0.23f, size.height * 0.04f, size.width * 0.33f, size.height * 0.10f)
            path.lineTo(size.width * 0.88f, size.height * 0.44f)
            path.quadraticTo(size.width * 0.97f, size.height / 2, size.width * 0.88f, size.height * 0.56f)
            path.lineTo(size.width * 0.33f, size.height * 0.90f)
            path.quadraticTo(size.width * 0.23f, size.height * 0.96f, size.width * 0.23f, size.height * 0.87f)
            path.close()
        }
        drawPath(path, color)
    }
}
