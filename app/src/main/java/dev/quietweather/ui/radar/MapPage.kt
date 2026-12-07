package dev.quietweather.ui.radar

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quietweather.R
import dev.quietweather.data.MapPrefs
import dev.quietweather.data.MapTheme
import dev.quietweather.data.PlacesStore
import dev.quietweather.data.SettingsStore
import dev.quietweather.data.WeatherRepository
import dev.quietweather.map.FinderMode
import dev.quietweather.map.MAP_HOUR
import dev.quietweather.map.MAP_MIN_ZOOM
import dev.quietweather.map.MapFrame
import dev.quietweather.map.MapHour
import dev.quietweather.map.MapRequests
import dev.quietweather.map.MapSun
import dev.quietweather.map.MapWarning
import dev.quietweather.map.NearbyMatch
import dev.quietweather.map.PointForecast
import dev.quietweather.map.RAIN_OPACITY
import dev.quietweather.map.WindCell
import dev.quietweather.map.distance
import dev.quietweather.map.findNearby
import dev.quietweather.map.mapPoint
import dev.quietweather.map.pointAddress
import dev.quietweather.map.points
import dev.quietweather.map.precipitationFrames
import dev.quietweather.map.satelliteFrames
import dev.quietweather.map.warnings
import dev.quietweather.map.wind
import dev.quietweather.map.windRegion
import dev.quietweather.model.AlertSeverity
import dev.quietweather.model.Fmt
import dev.quietweather.model.Place
import dev.quietweather.ui.feedback.LocalFeedback
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.map.MapState
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position

private sealed interface MapSheet {
    data object Layers : MapSheet
    data object Warnings : MapSheet
    data object Places : MapSheet
    data object Credits : MapSheet
    data class Forecast(val place: Place, val save: Boolean = false) : MapSheet
    data class Warning(val warning: MapWarning) : MapSheet
    data class Finder(val mode: FinderMode, val time: Long, val baseline: Place) : MapSheet
}

@OptIn(FlowPreview::class)
@Composable
fun RadarScreen(place: Place, darkMap: Boolean, onBack: (() -> Unit)? = null, bottomClearance: Dp = 0.dp): Unit {
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val visible = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val settings by remember(context) { SettingsStore.settings(context) }.collectAsStateWithLifecycle()
    val prefs by remember(context) { MapPrefs.settings(context) }.collectAsStateWithLifecycle()
    val saved by remember(context) { PlacesStore.places(context) }.collectAsStateWithLifecycle()
    val motion = settings.animations && weatherAnimationsEnabled() && visible
    val location = remember(place.latitude, place.longitude) { radarCamera(place) }
    val requests = remember(context) { MapRequests(context.applicationContext) }
    val store = remember(context) { RadarStore.get(context) }
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val units = settings.units
    val zone = remember(place) { mapZone(place.timezone) }
    val system24 = remember(context, visible) { DateFormat.is24HourFormat(context) }

    var field by rememberSaveable { mutableStateOf(MapField.RADAR) }
    var showWarnings by rememberSaveable { mutableStateOf(false) }
    var showPlaces by rememberSaveable { mutableStateOf(true) }
    var showSun by rememberSaveable { mutableStateOf(false) }
    val overlays = MapOverlays(showWarnings, showPlaces, showSun)
    var sheet by remember { mutableStateOf<MapSheet?>(null) }
    var selection by remember { mutableStateOf<Position?>(null) }
    var selectedTime by remember(field) { mutableStateOf<Long?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var playing by remember(field, motion, retry) { mutableStateOf(false) }
    var timelineHeight by remember { mutableIntStateOf(0) }
    var headerHeight by remember { mutableIntStateOf(0) }
    val now by produceState(System.currentTimeMillis(), visible) {
        while (visible && isActive) {
            value = System.currentTimeMillis()
            delay(30_000L)
        }
    }
    val runWindow = now / (15 * 60_000L)
    val radar = radarFeed(store, retry, active = visible && field == MapField.RADAR)
    var remoteFrames by remember(field, retry) { mutableStateOf<List<MapFrame>?>(null) }
    var framesFailed by remember(field, retry) { mutableStateOf(false) }
    LaunchedEffect(visible, field, retry, runWindow) {
        if (!visible) return@LaunchedEffect
        val loaded = when (field) {
            MapField.RAIN -> withContext(Dispatchers.Default) { requests.precipitationFrames(now) }
            MapField.SATELLITE, MapField.INFRARED -> withContext(Dispatchers.Default) {
                requests.satelliteFrames(infrared = field == MapField.INFRARED, now = now)
            }
            else -> return@LaunchedEffect
        }
        framesFailed = loaded.isNullOrEmpty()
        if (!framesFailed) remoteFrames = loaded
    }
    var settled by remember(location) { mutableStateOf(location.center) }
    var settledZoom by remember(location) { mutableStateOf(location.zoom) }
    var wind by remember(retry, field) { mutableStateOf<List<WindCell>?>(null) }
    var windFailed by remember(retry, field) { mutableStateOf(false) }
    val frames = remember(field, radar.frames, prefs, remoteFrames, wind) {
        when (field) {
            MapField.RADAR -> radar.frames.map { it.mapFrame(prefs) }
            MapField.WIND -> wind.orEmpty().flatMap { it.hours.keys }.distinct().sorted().map { MapFrame(it) }
            else -> remoteFrames.orEmpty()
        }
    }
    val latest = field == MapField.RADAR || field == MapField.SATELLITE || field == MapField.INFRARED
    val index = frames.indexOfFirst { it.time == selectedTime }.takeIf { it >= 0 }
        ?: if (latest) frames.lastIndex else if (frames.isEmpty()) -1 else 0
    val frame = frames.getOrNull(index)
    val time = frame?.time ?: now
    val following = if (playing && field != MapField.WIND) {
        frames.getOrNull(index + 1) ?: frames.firstOrNull()?.takeIf { field == MapField.INFRARED && frames.size > 1 }
    } else null
    val shownAt = remember(frame) { SystemClock.elapsedRealtime() }
    val irOutOfRange = field == MapField.INFRARED && !goesVisible(settled)
    val tile = frame?.tile?.takeUnless { irOutOfRange }
    val nextTile = following?.tile?.takeUnless { irOutOfRange }
    val style = rememberRadarStyle(prefs.theme, darkMap, retry, liveAccents = true, active = visible)
    val pulse = remember { Animatable(0f) }

    val warningsRequested = showWarnings || sheet == MapSheet.Warnings
    var warningAnchor by remember { mutableStateOf<Place?>(null) }
    var warningData by remember(retry, warningAnchor) { mutableStateOf<List<MapWarning>?>(null) }
    var warningLoading by remember { mutableStateOf(false) }
    val centerPoint = remember(settled) { mapPoint(settled) }
    LaunchedEffect(warningsRequested, centerPoint) {
        if (warningsRequested && warningAnchor?.let { distance(it, centerPoint) > 140_000 } != false) {
            warningAnchor = centerPoint
        }
    }
    LaunchedEffect(visible, warningsRequested, warningAnchor, retry, runWindow) {
        val anchor = warningAnchor ?: return@LaunchedEffect
        if (!visible || !warningsRequested) {
            warningLoading = false
            return@LaunchedEffect
        }
        warningLoading = true
        val position = Position(longitude = anchor.longitude, latitude = anchor.latitude)
        val address = pointAddress(context, position)
        warningData = withContext(Dispatchers.Default) { requests.warnings(position, address, place, now) }
        warningLoading = false
    }
    val warnings = remember(warningData, now) { warningData.orEmpty().filter { it.expiry == null || it.expiry > now } }
    val warningColors = mapOf(
        AlertSeverity.EXTREME to colors.error,
        AlertSeverity.SEVERE to Color(0xFFDB6A31),
        AlertSeverity.MODERATE to Color(0xFFE4A629),
        AlertSeverity.MINOR to colors.tertiary,
        AlertSeverity.UNKNOWN to colors.outline,
    )
    val visiblePlaces = remember(saved, centerPoint, settledZoom, showPlaces) {
        // This ceiling bounds network and marker work when the user zooms out to a continent.
        val radius = (780_000 / Math.pow(2.0, settledZoom - 5)).coerceAtLeast(2_000.0)
        if (!showPlaces) emptyList() else saved.asSequence().filterNot(Place::isCurrentLocation)
            .map { it to distance(centerPoint, it) }.filter { it.second < radius }
            .sortedBy { it.second }.take(24).map { it.first }.toList()
    }
    var pinData by remember { mutableStateOf<Map<String, PointForecast?>>(emptyMap()) }
    LaunchedEffect(visible, visiblePlaces, runWindow) {
        if (visible && visiblePlaces.isNotEmpty()) {
            pinData = withContext(Dispatchers.IO) {
                buildMap {
                    val missing = mutableListOf<Place>()
                    for (savedPlace in visiblePlaces) {
                        val bundle = WeatherRepository.cached(context, savedPlace.id)
                        if (bundle == null || bundle.hourly.firstOrNull()?.time?.let { it <= now - 2 * MAP_HOUR } != true) {
                            missing.add(savedPlace)
                        } else {
                            put(savedPlace.id, PointForecast(bundle.timezone, bundle.hourly.map {
                                MapHour(it.time, it.temperatureC.takeIf(Double::isFinite), it.precipitationProbability,
                                    it.precipitationMm, it.windKmh, it.windDirectionDeg, it.condition, it.isDay, null)
                            }))
                        }
                    }
                    for (batch in missing.chunked(8)) {
                        val forecasts = requests.points(batch).orEmpty()
                        batch.forEachIndexed { i, savedPlace -> put(savedPlace.id, forecasts.getOrNull(i)) }
                    }
                }
            }
        }
    }
    val pins = remember(visiblePlaces, pinData, time) { visiblePlaces.map { WeatherPin(it, pinData[it.id]?.at(time)) } }
    val sun = remember(showSun, time / 60_000) { if (showSun) MapSun(time) else null }
    val solarDay = if (showSun) Instant.ofEpochMilli(time).atZone(zone).toLocalDate() else null
    val evening = remember(solarDay, location.center, zone) {
        solarDay?.let { MapSun.evening(location.center, time, zone) }
    }

    fun openPoint(position: Position, save: Boolean = false) {
        if (!position.latitude.isFinite() || !position.longitude.isFinite()) return
        selection = position
        sheet = MapSheet.Forecast(mapPoint(position), save)
    }
    val map = key(location, retry) {
        val opacity = when (field) {
            MapField.RADAR -> prefs.radarOpacity
            MapField.RAIN -> RAIN_OPACITY
            else -> 0.82f
        }
        rememberRadarMap(
            location, style, tile, nextTile, opacity,
            coverage = field == MapField.RADAR && frame != null, selection = selection,
            softenPrecipitation = field == MapField.RADAR || field == MapField.RAIN,
            extraLayers = {
                if (showWarnings) WarningLayers(warnings, warningColors) { sheet = MapSheet.Warning(it) }
            },
        )
    }
    if (visible && prefs.theme == MapTheme.THEMED && style is RadarStyle.Ready) ApplyRadarAccents(map, style, darkMap)
    val drawing = if (visible) radarMapDrawing(map, style, tile?.url, nextTile?.url) else MapDrawing.LOADING
    val manifestFailed = field == MapField.RADAR && radar.failed
    val failed = drawing == MapDrawing.FAILED || framesFailed || windFailed || (manifestFailed && frame == null)
    LaunchedEffect(map, visible) {
        if (!visible) return@LaunchedEffect
        snapshotFlow { if (map.isCameraMoving) null else map.cameraPosition }.debounce(450L).filterNotNull()
            .collect { camera ->
                settled = camera.center
                settledZoom = camera.zoom
            }
    }
    LaunchedEffect(map, visible, field, runWindow) {
        if (!visible || field != MapField.WIND) return@LaunchedEffect
        snapshotFlow {
            val viewport = map.viewport
            if (map.isCameraMoving || viewport == null) return@snapshotFlow null
            val topLeft = viewport.positionFromScreenLocation(DpOffset.Zero) ?: return@snapshotFlow null
            val bottomRight = viewport.positionFromScreenLocation(
                DpOffset(viewport.size.width, viewport.size.height),
            ) ?: return@snapshotFlow null
            windRegion(topLeft, bottomRight, map.cameraPosition.center.longitude)
        }.collectLatest { region ->
            if (region == null) return@collectLatest
            delay(450L)
            val cells = requests.wind(region)
            windFailed = cells.isNullOrEmpty()
            if (!windFailed) wind = cells
        }
    }
    val windField = field == MapField.WIND
    LaunchedEffect(map, motion, style, sheet == null, windField) {
        if (motion && style is RadarStyle.Ready && sheet == null) {
            val displayClock = coroutineContext[MonotonicFrameClock] ?: return@LaunchedEffect
            // Match the wind particles' cadence so the ring does not redraw the wind field at 60 Hz.
            val clock = if (windField) object : MonotonicFrameClock {
                override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                    delay(29)
                    return displayClock.withFrameNanos(onFrame)
                }
            } else displayClock
            snapshotFlow { map.isCameraMoving }.collectLatest { moving ->
                if (!moving) withContext(clock) {
                    while (isActive) {
                        pulse.animateTo(1f, tween(((1f - pulse.value) * 1800).toInt(), easing = LinearEasing))
                        pulse.snapTo(0f)
                    }
                }
            }
        }
    }
    LaunchedEffect(playing, following, drawing, visible, sheet == null, failed, irOutOfRange) {
        if (!playing || field == MapField.WIND || !visible || sheet != null) return@LaunchedEffect
        if (following == null || failed || irOutOfRange) {
            playing = false
        } else if (drawing == MapDrawing.READY) {
            val duration = if (field == MapField.INFRARED && index == frames.lastIndex) 950 else 500
            delay((duration - (SystemClock.elapsedRealtime() - shownAt)).coerceAtLeast(80))
            selectedTime = following.time
            if (field != MapField.INFRARED && index + 1 == frames.lastIndex) playing = false
        }
    }

    val interactions = MapInteractions {
        camera { rotate { enabled = false }; pitch { enabled = false } }
        callbacks {
            click {
                onUnhandled { event ->
                    val point = event.position
                    if (point == null) ClickResult.Pass else {
                        openPoint(point)
                        ClickResult.Consume
                    }
                }
            }
            longClick {
                onEvent { event ->
                    val point = event.position
                    if (point == null) ClickResult.Pass else {
                        openPoint(point, save = true)
                        ClickResult.Consume
                    }
                }
            }
        }
    }
    val bottomInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    val mapLabel = stringResource(R.string.radar_map, place.name)
    val pointAction = stringResource(R.string.map_point_at_center)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val coldFrame = if (visible && field == MapField.RADAR && radar.cold) radar.frames.lastOrNull() else null
        val width = maxWidth
        val height = maxHeight
        LaunchedEffect(map, coldFrame) {
            if (coldFrame != null && !map.isCameraMoving) {
                val viewport = map.viewport
                val center = viewport?.positionFromScreenLocation(DpOffset(width / 2, height / 2)) ?: location.center
                val zoom = if (viewport != null) map.cameraPosition.zoom else location.zoom
                coldFrame.warmViewport(center, zoom, width.value, height.value, prefs)
            }
        }
        if (visible) RadarMap(
            map, interactive = true, interactions = interactions,
            viewportInsets = PaddingValues(
                top = with(density) { headerHeight.toDp() },
                bottom = with(density) { (timelineHeight + bottomInsets.getBottom(density)).toDp() } + 8.dp + bottomClearance,
            ),
            modifier = Modifier.fillMaxSize().semantics {
                contentDescription = mapLabel
                customActions = listOf(CustomAccessibilityAction(pointAction) {
                    openPoint(map.cameraPosition.center)
                    true
                })
            },
            overlay = {
                // Animate only this ring. Updating a native circle paint would redraw the entire map each vsync.
                if (motion && sheet == null && style is RadarStyle.Ready) {
                    Canvas(Modifier.placedAt(location.center, Alignment.Center).size(40.dp).graphicsLayer()) {
                        val progress = pulse.value
                        val radius = (8f + 12f * progress).dp.toPx()
                        val inner = 7.dp.toPx()
                        drawCircle(colors.primary, (radius + inner) / 2f, alpha = 0.23f * (1f - progress),
                            style = Stroke(radius - inner))
                    }
                }
                MapDecorations(
                    pins, if (showWarnings) warnings else emptyList(),
                    wind.orEmpty(), time, playing && motion && sheet == null && field == MapField.WIND && !map.isCameraMoving,
                    sun, units, field == MapField.RAIN, { openSavedPlace(context, it) }, { sheet = MapSheet.Warning(it) },
                )
            },
        )
        if (!failed && !playing && !irOutOfRange && (frame == null || drawing == MapDrawing.LOADING)) {
            RadarLoading(motion, Modifier.align(Alignment.Center))
        }
        Column(Modifier.align(Alignment.TopCenter).onSizeChanged { headerHeight = it.height }) {
            TopAppBar(
                title = { Text(stringResource(R.string.map_title), style = MaterialTheme.typography.headlineSmallEmphasized) },
                navigationIcon = {
                    if (onBack != null) {
                        FilledTonalIconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.radar_back))
                        }
                    }
                },
                expandedHeight = 72.dp * density.fontScale.coerceAtLeast(1f),
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
                    colors.surface.copy(alpha = 0.93f), colors.surface.copy(alpha = 0.58f), Color.Transparent,
                ))).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MapAction(stringResource(field.label), field.icon,
                    active = true, action = stringResource(R.string.map_layers)) { sheet = MapSheet.Layers }
                MapAction(stringResource(R.string.map_drier), R.drawable.ic_umbrella) {
                    sheet = MapSheet.Finder(FinderMode.DRIER, maxOf(time, now), mapPoint(selection ?: map.cameraPosition.center))
                }
                MapAction(stringResource(R.string.map_sunnier), R.drawable.ic_sunrise) {
                    sheet = MapSheet.Finder(FinderMode.SUNNIER, maxOf(time, now), mapPoint(selection ?: map.cameraPosition.center))
                }
            }
        }
        val controlsHeight = maxHeight * 0.44f
        Column(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottomInsets)
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp + bottomClearance),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (field == MapField.RADAR && frame != null) {
                        val newest = frames.last().time
                        if (now - newest > 30 * 60_000L) {
                            MapPill(stringResource(R.string.map_frame_age, Fmt.relative(newest, now)))
                        }
                        MapPill(stringResource(R.string.map_no_coverage), mask = true)
                    }
                    if (evening != null) {
                        val start = evening.goldenStart
                        val end = evening.goldenEnd
                        val label = when {
                            start != null && end != null && start < end -> {
                                val from = Fmt.time(start, zone, units, system24)
                                val to = Fmt.time(end, zone, units, system24)
                                val period = to.substringAfterLast(' ', missingDelimiterValue = "")
                                val startTime = if (period.isEmpty()) from else from.removeSuffix(" $period")
                                stringResource(R.string.map_golden_window, startTime, to)
                            }
                            evening.sunset != null -> stringResource(
                                R.string.map_sunset_at, Fmt.time(evening.sunset, zone, units, system24),
                            )
                            else -> stringResource(R.string.map_no_sunset)
                        }
                        MapPill(label)
                    }
                    if (irOutOfRange) MapPill(stringResource(R.string.map_ir_region))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { sheet = MapSheet.Credits }, modifier = Modifier.size(48.dp)) {
                            Box(Modifier.size(32.dp).background(colors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_info), stringResource(R.string.radar_map_credits),
                                    Modifier.size(20.dp), tint = colors.onSecondaryContainer)
                            }
                        }
                        RadarAttribution(prefs.theme, darkMap, Modifier.weight(1f, fill = false),
                            radarVisible = field == MapField.RADAR && frame != null)
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZoomControls(map)
                    FilledTonalIconButton(
                        onClick = {
                            if (motion) scope.launch { map.animateCamera(CameraUpdate(center = location.center, zoom = location.zoom)) }
                            else map.setCameraPosition(location)
                        },
                        modifier = Modifier.size(48.dp),
                    ) { Icon(painterResource(R.drawable.ic_my_location), stringResource(R.string.radar_recenter)) }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth().onSizeChanged { timelineHeight = it.height },
                shape = RoundedCornerShape(28.dp), color = colors.surfaceContainer,
            ) {
                Column(
                    Modifier.heightIn(max = controlsHeight).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (failed || manifestFailed) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.map_layer_unavailable),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.radar_retry)) }
                    }
                    MapTimeline(
                        field, prefs, units, frames, index,
                        format = { frameTime(it, now, zone, units, system24, field == MapField.SATELLITE) },
                        motion = motion, playing = playing, canPlay = !failed && !irOutOfRange && frames.size > 1,
                        onPlay = { next ->
                            if (playing != next) feedback.toggle(next)
                            if (next && index == frames.lastIndex && field != MapField.WIND) selectedTime = frames.firstOrNull()?.time
                            playing = next
                        },
                        onScrub = { target ->
                            if (target != index) feedback.scrub(target)
                            if (field != MapField.WIND) playing = false
                            selectedTime = frames[target].time
                        },
                        onField = { next ->
                            if (field != next) feedback.tick()
                            field = next
                        },
                    )
                }
            }
        }
    }

    val dismiss = { sheet = null }
    when (val activeSheet = sheet) {
        MapSheet.Layers -> MapLayerSheet(
            selected = field, overlays = overlays,
            select = { field = it; sheet = null },
            update = { showWarnings = it.warnings; showPlaces = it.places; showSun = it.sun },
            openWarnings = { sheet = MapSheet.Warnings },
            openPlaces = { sheet = MapSheet.Places }, onDismiss = dismiss,
        )
        MapSheet.Credits -> MapCreditsSheet(field, showWarnings, dismiss)
        MapSheet.Warnings -> WarningsListSheet(warningData, warningLoading, motion, { sheet = MapSheet.Warning(it) }, dismiss)
        MapSheet.Places -> MapSheetFrame(stringResource(R.string.map_places), dismiss) {
            val list = saved.filterNot(Place::isCurrentLocation)
            if (list.isEmpty()) Text(stringResource(R.string.map_no_places))
            for (item in list) {
                val suffix = pinData[item.id]?.at(time)?.temp?.let { Fmt.temp(it, units) }
                ListItem(
                    leadingContent = { Icon(painterResource(R.drawable.ic_location), null) },
                    modifier = Modifier.clickable(role = Role.Button) { openSavedPlace(context, item) },
                ) { Text(if (suffix != null) stringResource(R.string.map_pin_value, item.name, suffix) else item.name) }
            }
        }
        is MapSheet.Warning -> WarningSheet(activeSheet.warning, units, zone, dismiss)
        is MapSheet.Forecast -> key(activeSheet) {
            val point = activeSheet.place
            val savedPlace = saved.firstOrNull { !it.isCurrentLocation && (it.id == point.id || distance(it, point) <= 1_000) }
            val devicePlace = saved.firstOrNull(Place::isCurrentLocation)
            MapPointSheet(point, savedPlace, devicePlace, activeSheet.save, requests, time, units, visible, motion, dismiss)
        }
        is MapSheet.Finder -> {
            var matches by remember(activeSheet) { mutableStateOf<List<NearbyMatch>?>(null) }
            var loading by remember(activeSheet) { mutableStateOf(true) }
            LaunchedEffect(activeSheet, visible) {
                if (!visible) return@LaunchedEffect
                val candidates = saved.filterNot(Place::isCurrentLocation) + map.visibleNamedPlaces()
                matches = withContext(Dispatchers.Default) {
                    requests.findNearby(activeSheet.mode, activeSheet.baseline, candidates, activeSheet.time)
                }
                loading = false
            }
            FinderSheet(activeSheet.mode, activeSheet.time, matches, loading, units, zone, motion, {
                selection = Position(longitude = it.longitude, latitude = it.latitude)
                sheet = MapSheet.Forecast(it)
            }, dismiss)
        }
        null -> Unit
    }
}

private suspend fun MapState.visibleNamedPlaces(): List<Place> {
    val viewport = viewport ?: return emptyList()
    val area = DpRect(0.dp, 0.dp, viewport.size.width, viewport.size.height)
    val labels = style.layers.filter { it.type == "symbol" && it.sourceLayer == "place" }.map { it.id }.toSet()
    if (labels.isEmpty()) return emptyList()
    return queryRenderedFeatures(area, layerIds = labels).mapNotNull { feature ->
        val geometry = feature.geometry as? Point ?: return@mapNotNull null
        val properties = feature.properties ?: return@mapNotNull null
        val kind = properties["class"]?.jsonPrimitive?.contentOrNull
        if (kind !in setOf("city", "town", "village", "suburb", "hamlet")) return@mapNotNull null
        val name = (properties["name:latin"] ?: properties["name"])?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        mapPoint(geometry.coordinates, name.lineSequence().first().take(80))
    }.distinctBy(Place::id)
}

private fun goesVisible(position: Position) =
    position.longitude in -153.0..8.0 && position.latitude in -62.0..62.0

private fun frameTime(epoch: Long, now: Long, zone: java.time.ZoneId, units: dev.quietweather.model.UnitPrefs, system24: Boolean, day: Boolean): String {
    if (day) return Fmt.dayLong(Math.floorDiv(epoch, 24 * MAP_HOUR))
    val date = Instant.ofEpochMilli(epoch).atZone(zone).toLocalDate()
    val time = Fmt.time(epoch, zone, units, system24)
    val weekday = Fmt.dayShort(date.toEpochDay())
    return if (date != Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) "$weekday · $time" else time
}

@Composable
private fun MapAction(label: String, icon: Int, active: Boolean = false, action: String? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FilledTonalButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = if (active) ButtonDefaults.filledTonalButtonColors(
            containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
        ) else ButtonDefaults.filledTonalButtonColors(),
    ) {
        Icon(painterResource(icon), action, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun MapPill(text: String, mask: Boolean = false) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (mask) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
            Text(text, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ZoomControls(map: MapState) {
    val canZoomIn by remember(map) { derivedStateOf { map.cameraPosition.zoom < MAP_MAX_ZOOM } }
    val canZoomOut by remember(map) { derivedStateOf { map.cameraPosition.zoom > MAP_MIN_ZOOM } }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (direction in listOf(1, -1)) {
            val inwards = direction > 0
            val label = stringResource(if (inwards) R.string.radar_zoom_in else R.string.radar_zoom_out)
            val top = if (inwards) 24.dp else 5.dp
            val bottom = if (inwards) 5.dp else 24.dp
            FilledTonalIconButton(
                onClick = {
                    val camera = map.cameraPosition
                    map.setCameraPosition(camera.copy(zoom = (camera.zoom + direction).coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)))
                },
                enabled = if (inwards) canZoomIn else canZoomOut,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
            ) {
                val color = LocalContentColor.current
                Canvas(Modifier.size(16.dp).semantics { contentDescription = label }) {
                    drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), StrokeCap.Round)
                    if (inwards) drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}
