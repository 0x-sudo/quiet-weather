package dev.quietweather.ui.radar

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.quietweather.MainActivity
import dev.quietweather.R
import dev.quietweather.map.FinderMode
import dev.quietweather.map.MAP_HOUR
import dev.quietweather.map.MapRequests
import dev.quietweather.map.MapSun
import dev.quietweather.map.MapWarning
import dev.quietweather.map.NearbyMatch
import dev.quietweather.map.PointForecast
import dev.quietweather.map.distance
import dev.quietweather.map.pointAddress
import dev.quietweather.map.points
import dev.quietweather.model.AlertSeverity
import dev.quietweather.model.DistanceUnit
import dev.quietweather.model.Fmt
import dev.quietweather.model.Place
import dev.quietweather.model.UnitPrefs
import dev.quietweather.ui.components.ConditionIcon
import dev.quietweather.ui.components.ShapedIcon
import dev.quietweather.ui.components.conditionLabel
import dev.quietweather.ui.feedback.rememberFeedback
import dev.quietweather.ui.places.saveNewPlace
import dev.quietweather.ui.theme.numeric
import dev.quietweather.ui.theme.rememberWeatherColors
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import org.maplibre.spatialk.geojson.Position

internal data class MapOverlays(val warnings: Boolean = false, val places: Boolean = true, val sun: Boolean = false)

@Composable
internal fun MapSheetFrame(
    title: String,
    onDismiss: () -> Unit,
    titleDetail: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheet,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)
                if (titleDetail != null) {
                    val colors = MaterialTheme.colorScheme
                    Surface(shape = RoundedCornerShape(14.dp),
                        color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                        Text(titleDetail, Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium.numeric(), maxLines = 1, softWrap = false)
                    }
                }
            }
            content()
        }
    }
}

@Composable
internal fun MapLayerSheet(
    selected: MapField,
    overlays: MapOverlays,
    select: (MapField) -> Unit,
    update: (MapOverlays) -> Unit,
    openWarnings: () -> Unit,
    openPlaces: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    MapSheetFrame(stringResource(R.string.map_layers), onDismiss) {
        val feedback = rememberFeedback()
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((index, field) in MapField.entries.withIndex()) {
                val active = field == selected
                val accent = when (field) {
                    MapField.RADAR, MapField.WIND -> colors.primaryContainer to colors.onPrimaryContainer
                    MapField.RAIN, MapField.INFRARED -> colors.secondaryContainer to colors.onSecondaryContainer
                    MapField.SATELLITE -> colors.tertiaryContainer to colors.onTertiaryContainer
                }
                ListItem(
                    leadingContent = {
                        val shape = when (field) {
                            MapField.RADAR -> MaterialShapes.Cookie9Sided
                            MapField.RAIN -> MaterialShapes.Puffy
                            MapField.SATELLITE -> MaterialShapes.Sunny
                            MapField.INFRARED -> MaterialShapes.Clover4Leaf
                            MapField.WIND -> MaterialShapes.Cookie6Sided
                        }
                        ShapedIcon(field.icon, accent.first, accent.second, shape = shape)
                    },
                    trailingContent = { RadioButton(active, onClick = null) },
                    modifier = Modifier.heightIn(min = 56.dp).clickable(role = Role.RadioButton) {
                        if (!active) feedback.tick()
                        select(field)
                    },
                    shapes = mapRowShapes(index, MapField.entries.size),
                    colors = ListItemDefaults.colors(containerColor = if (active)
                        lerp(colors.surfaceContainer, colors.secondaryContainer, 0.55f) else colors.surfaceContainer),
                ) { Text(stringResource(field.label)) }
            }
        }
        Text(stringResource(R.string.map_overlays), Modifier.padding(start = 8.dp, top = 8.dp),
            style = MaterialTheme.typography.titleMediumEmphasized)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            OverlayOption(R.string.map_warnings, overlays.warnings, 0, {
                ShapedIcon(R.drawable.ic_alert, colors.errorContainer, colors.onErrorContainer, shape = MaterialShapes.Cookie6Sided)
            }) { update(overlays.copy(warnings = it)); feedback.toggle(it) }
            OverlayOption(R.string.map_places, overlays.places, 1, {
                ShapedIcon(R.drawable.ic_places, colors.secondaryContainer, colors.onSecondaryContainer, shape = MaterialShapes.Puffy)
            }) { update(overlays.copy(places = it)); feedback.toggle(it) }
            OverlayOption(R.string.map_day_night, overlays.sun, 2, {
                ShapedIcon(R.drawable.ic_sunset, colors.tertiaryContainer, colors.onTertiaryContainer, shape = MaterialShapes.Sunny)
            }) { update(overlays.copy(sun = it)); feedback.toggle(it) }
        }
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MapListLink(R.string.map_warning_list, R.drawable.ic_alert, 0, openWarnings)
            MapListLink(R.string.map_places_list, R.drawable.ic_places, 1, openPlaces)
        }
    }
}

@Composable
private fun mapRowShapes(index: Int, count: Int): ListItemShapes {
    val shape = RoundedCornerShape(
        topStart = if (index == 0) 24.dp else 6.dp, topEnd = if (index == 0) 24.dp else 6.dp,
        bottomStart = if (index == count - 1) 24.dp else 6.dp, bottomEnd = if (index == count - 1) 24.dp else 6.dp,
    )
    return ListItemDefaults.shapes(shape = shape, selectedShape = shape)
}

@Composable
private fun OverlayOption(label: Int, checked: Boolean, index: Int, badge: @Composable () -> Unit, update: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    ListItem(
        checked = checked, onCheckedChange = update, leadingContent = badge,
        trailingContent = { Switch(checked, onCheckedChange = null) },
        shapes = mapRowShapes(index, 3),
        colors = ListItemDefaults.colors(
            containerColor = colors.surfaceContainer,
            selectedContainerColor = colors.surfaceContainerHigh,
        ),
    ) { Text(stringResource(label)) }
}

@Composable
private fun MapListLink(label: Int, icon: Int, index: Int, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    ListItem(
        onClick = onClick, shapes = mapRowShapes(index, 2),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        leadingContent = { Icon(painterResource(icon), null, tint = ink) },
        trailingContent = {
            Canvas(Modifier.size(20.dp)) {
                val tip = center + Offset(2.dp.toPx() * direction, 0f)
                val arm = 4.dp.toPx()
                drawLine(ink, tip - Offset(arm * direction, arm), tip, 1.8.dp.toPx(), StrokeCap.Round)
                drawLine(ink, tip - Offset(arm * direction, -arm), tip, 1.8.dp.toPx(), StrokeCap.Round)
            }
        },
    ) { Text(stringResource(label)) }
}

@Composable
internal fun MapPointSheet(
    point: Place,
    savedPlace: Place?,
    devicePlace: Place?,
    saveOnOpen: Boolean,
    requests: MapRequests,
    instant: Long,
    units: UnitPrefs,
    visible: Boolean,
    motion: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val system24 = DateFormat.is24HourFormat(context)
    val position = remember(point) { Position(longitude = point.longitude, latitude = point.latitude) }
    var named by remember(point) { mutableStateOf(point) }
    var forecast by remember(point) { mutableStateOf<PointForecast?>(null) }
    var loading by remember(point) { mutableStateOf(true) }
    var retry by remember(point) { mutableIntStateOf(0) }
    LaunchedEffect(point, retry, visible) {
        if (!visible) return@LaunchedEffect
        loading = true
        forecast = requests.points(listOf(point))?.firstOrNull()
        loading = false
    }
    val zone = remember(forecast, point, savedPlace) { mapZone(forecast?.zone ?: savedPlace?.timezone ?: point.timezone) }
    val hour = forecast?.at(instant)
    val away = remember(point, devicePlace) { devicePlace?.let { distance(it, point) } }
    val bearing = remember(instant, position) { MapSun(instant).sunsetBearing(position) }
    val colors = MaterialTheme.colorScheme
    MapSheetFrame(
        savedPlace?.name ?: named.name, onDismiss,
        titleDetail = away?.let { meters ->
            val step = if (units.distance == DistanceUnit.MI) 1609.344 else 1000.0
            Fmt.distance(if (meters < step) meters else (meters / step).roundToInt() * step, units)
        },
    ) {
        val feedback = rememberFeedback()
        fun save() {
            if (saveNewPlace(context, named.copy(timezone = forecast?.zone ?: named.timezone))) feedback.confirm()
        }
        LaunchedEffect(point, savedPlace, saveOnOpen, visible) {
            if (!visible || savedPlace != null) return@LaunchedEffect
            feedback.prepareConfirmation()
            val address = pointAddress(context, position)
            named = point.copy(
                name = address?.locality ?: address?.subAdminArea ?: address?.adminArea ?: point.name,
                region = address?.adminArea, country = address?.countryName, countryCode = address?.countryCode,
            )
            if (saveOnOpen) save()
        }
        if (loading) RadarLoading(motion, Modifier.align(Alignment.CenterHorizontally))
        if (hour == null && !loading) {
            Text(stringResource(R.string.map_point_unavailable))
            if (forecast == null) TextButton(onClick = { retry++ }) { Text(stringResource(R.string.radar_retry)) }
        }
        if (hour != null) {
            val weatherColors = rememberWeatherColors(hour.condition, hour.daylight)
            Surface(
                shape = RoundedCornerShape(24.dp), color = weatherColors.container,
                contentColor = weatherColors.onContainer, modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ConditionIcon(
                        hour.condition, hour.daylight, Modifier.size(36.dp),
                        tint = weatherColors.onContainer,
                        accentTint = lerp(weatherColors.onContainer, weatherColors.container, 0.36f),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(hour.temp?.let { Fmt.temp(it, units, withUnit = true) } ?: stringResource(R.string.map_dash),
                            style = MaterialTheme.typography.headlineMediumEmphasized.numeric())
                        Text(stringResource(conditionLabel(hour.condition)))
                    }
                }
            }
        }
        val minTileWidth = 92.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        FlowRow(
            Modifier.fillMaxWidth(), maxItemsInEachRow = 3,
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            hour?.rainChance?.let { rain ->
                PointReading(R.drawable.ic_humidity, stringResource(R.string.map_rain_chance), Fmt.percent(rain), null,
                    colors.primaryContainer, colors.onPrimaryContainer, Modifier.widthIn(min = minTileWidth).weight(1f))
            }
            hour?.wind?.let { wind ->
                val label = if (hour.bearing == null) stringResource(R.string.map_layer_wind)
                else stringResource(R.string.map_wind_bearing, Fmt.windDirection(hour.bearing))
                PointReading(R.drawable.ic_wind, label, Fmt.wind(wind, units), hour.bearing?.let(Fmt::windDirection),
                    colors.secondaryContainer, colors.onSecondaryContainer, Modifier.widthIn(min = minTileWidth).weight(1f))
            }
            val sunset = if (bearing != null) stringResource(R.string.map_sunset_bearing, bearing, Fmt.windDirection(bearing))
            else stringResource(R.string.map_no_sunset_short)
            PointReading(R.drawable.ic_sunset, stringResource(R.string.map_sunset_label), sunset, null,
                colors.tertiaryContainer, colors.onTertiaryContainer, Modifier.widthIn(min = minTileWidth).weight(1f))
        }
        if (hour != null) {
            val next = forecast?.nextSix(instant).orEmpty()
            if (next.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (sample in next) Surface(
                        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(Fmt.hour(sample.time, zone, units, system24), style = MaterialTheme.typography.labelSmall)
                            ConditionIcon(
                                sample.condition, sample.daylight, Modifier.size(24.dp),
                                tint = colors.onSurfaceVariant,
                                accentTint = lerp(colors.onSurfaceVariant, colors.secondary, 0.45f),
                                contentDescription = stringResource(conditionLabel(sample.condition)),
                            )
                            Text(sample.temp?.let { Fmt.temp(it, units) } ?: stringResource(R.string.map_dash))
                            if (sample.rainChance != 0) {
                                Text(sample.rainChance?.let(Fmt::percent) ?: stringResource(R.string.map_dash),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilledTonalButton(onClick = ::save, enabled = savedPlace == null, modifier = Modifier.heightIn(min = 48.dp)) {
                if (savedPlace == null) Text(stringResource(R.string.map_save_place))
                else Icon(painterResource(R.drawable.ic_check), stringResource(R.string.map_saved_place), Modifier.size(20.dp))
            }
            if (savedPlace != null) OutlinedButton(onClick = {
                onDismiss()
                openSavedPlace(context, savedPlace)
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.map_open_forecast))
            }
        }
    }
}

@Composable
private fun PointReading(icon: Int, label: String, value: String, detail: String?, tone: Color, ink: Color, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val spoken = stringResource(R.string.map_point_reading, label, value)
    Surface(
        modifier.clearAndSetSemantics { contentDescription = spoken },
        RoundedCornerShape(20.dp), color = lerp(colors.surfaceContainer, tone, 0.35f),
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, Modifier.size(18.dp), tint = ink)
            Column {
                Text(value, style = MaterialTheme.typography.titleSmallEmphasized.numeric())
                if (detail != null) Text(detail, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun WarningSheet(warning: MapWarning, units: UnitPrefs, zone: ZoneId, onDismiss: () -> Unit) {
    val system24 = DateFormat.is24HourFormat(LocalContext.current)
    fun format(time: Long) = "${Fmt.dayShort(Instant.ofEpochMilli(time).atZone(zone).toLocalDate().toEpochDay())} · ${Fmt.time(time, zone, units, system24)}"
    MapSheetFrame(warning.title, onDismiss) {
        val colors = MaterialTheme.colorScheme
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShapedIcon(R.drawable.ic_alert, colors.errorContainer, colors.onErrorContainer, size = 48.dp)
            Text(stringResource(severityLabel(warning.severity)), style = MaterialTheme.typography.titleMediumEmphasized)
        }
        warning.instruction?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        warning.issue?.let { Text(stringResource(R.string.map_warning_issued, format(it))) }
        warning.expiry?.let { Text(stringResource(R.string.map_warning_expires, format(it))) }
        Text(stringResource(R.string.map_warning_source, warning.issuer ?: warning.source))
        if (warning.polygons.isEmpty()) Text(stringResource(R.string.map_warning_no_boundary))
    }
}

@Composable
internal fun WarningsListSheet(
    warnings: List<MapWarning>?, loading: Boolean, motion: Boolean,
    select: (MapWarning) -> Unit, onDismiss: () -> Unit,
) {
    MapSheetFrame(stringResource(R.string.map_warning_list), onDismiss) {
        when {
            loading -> RadarLoading(motion, Modifier.align(Alignment.CenterHorizontally))
            warnings == null -> Text(stringResource(R.string.map_warnings_unavailable))
            warnings.isEmpty() -> Text(stringResource(R.string.map_no_warnings))
            else -> for (warning in warnings) {
                ListItem(
                    leadingContent = { Icon(painterResource(R.drawable.ic_alert), null) },
                    supportingContent = {
                        Text(if (warning.polygons.isEmpty()) stringResource(R.string.map_warning_no_boundary)
                        else stringResource(severityLabel(warning.severity)))
                    },
                    modifier = Modifier.clickable(role = Role.Button) { select(warning) },
                ) { Text(warning.title) }
            }
        }
    }
}

@Composable
internal fun FinderSheet(
    mode: FinderMode, time: Long, matches: List<NearbyMatch>?, loading: Boolean,
    units: UnitPrefs, zone: ZoneId, motion: Boolean,
    select: (Place) -> Unit, onDismiss: () -> Unit,
) {
    val system24 = DateFormat.is24HourFormat(LocalContext.current)
    MapSheetFrame(stringResource(if (mode == FinderMode.DRIER) R.string.map_drier else R.string.map_sunnier), onDismiss) {
        Text(stringResource(R.string.map_finder_window, Fmt.time(time, zone, units, system24),
            Fmt.time(time + 6 * MAP_HOUR, zone, units, system24)), style = MaterialTheme.typography.labelLarge)
        when {
            loading -> RadarLoading(motion, Modifier.align(Alignment.CenterHorizontally))
            matches == null -> Text(stringResource(R.string.map_compare_unavailable))
            matches.isEmpty() -> Text(stringResource(R.string.map_no_difference))
            else -> for (match in matches) {
                val reason = if (mode == FinderMode.DRIER) stringResource(R.string.map_finder_rain, match.difference.roundToInt())
                else stringResource(R.string.map_finder_sun, Fmt.duration(match.difference))
                ListItem(
                    leadingContent = { Icon(painterResource(if (mode == FinderMode.DRIER) R.drawable.ic_umbrella else R.drawable.ic_sunrise), null) },
                    supportingContent = { Text(stringResource(R.string.map_finder_reason, Fmt.distance(match.meters, units), reason)) },
                    modifier = Modifier.clickable(role = Role.Button) { select(match.place) },
                ) { Text(match.place.name) }
            }
        }
    }
}

@Composable
internal fun MapCreditsSheet(field: MapField, warnings: Boolean, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val providers = when (field) {
        MapField.RADAR -> listOf(Triple(R.string.radar_credit_rainviewer, field.description, "https://www.rainviewer.com/"))
        MapField.RAIN -> listOf(Triple(R.string.map_credit_eccc, R.string.map_layer_rain_detail, "https://eccc-msc.github.io/open-data/"))
        MapField.SATELLITE, MapField.INFRARED ->
            listOf(Triple(R.string.map_credit_nasa, field.description, "https://www.earthdata.nasa.gov/data/tools/gibs"))
        MapField.WIND -> listOf(Triple(R.string.map_credit_ecmwf, field.description, "https://www.ecmwf.int/"))
    }
    val alerts = if (warnings) listOf(
        Triple(R.string.map_credit_nws, R.string.map_warnings, "https://www.weather.gov/"),
        Triple(R.string.map_credit_meteoalarm, R.string.map_warnings, "https://meteoalarm.org/"),
    ) else emptyList()
    MapSheetFrame(stringResource(R.string.radar_map_credits), onDismiss) {
        for ((name, detail, url) in providers + alerts + baseCredits) {
            ListItem(
                supportingContent = { Text(stringResource(detail)) },
                modifier = Modifier.clickable(role = Role.Button) { uriHandler.openUri(url) },
            ) { Text(stringResource(name)) }
        }
    }
}

private val baseCredits = listOf(
    Triple(R.string.radar_credit_openfreemap, R.string.radar_credit_openfreemap_detail, "https://openfreemap.org/"),
    Triple(R.string.radar_credit_openmaptiles, R.string.radar_credit_openmaptiles_detail, "https://openmaptiles.org/"),
    Triple(R.string.radar_credit_osm, R.string.radar_credit_osm_detail, "https://www.openstreetmap.org/copyright"),
    Triple(R.string.map_credit_openmeteo, R.string.map_credit_openmeteo_detail, "https://open-meteo.com/"),
    Triple(R.string.radar_credit_maplibre, R.string.radar_credit_maplibre_detail, "https://maplibre.org/"),
)

internal fun openSavedPlace(context: android.content.Context, place: Place) {
    context.startActivity(android.content.Intent(context, MainActivity::class.java)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(MainActivity.EXTRA_PLACE_ID, place.id))
}

internal fun mapZone(id: String?): ZoneId =
    id?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

internal fun severityLabel(severity: AlertSeverity): Int = when (severity) {
    AlertSeverity.EXTREME -> R.string.map_warning_extreme
    AlertSeverity.SEVERE -> R.string.map_warning_severe
    AlertSeverity.MODERATE -> R.string.map_warning_moderate
    AlertSeverity.MINOR -> R.string.map_warning_minor
    AlertSeverity.UNKNOWN -> R.string.map_warnings
}
