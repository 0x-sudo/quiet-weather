package dev.quietweather.ui.radar

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quietweather.R
import dev.quietweather.data.MapPrefs
import dev.quietweather.data.MapSettings
import dev.quietweather.data.MapTheme
import dev.quietweather.data.SettingsStore
import dev.quietweather.map.MapFrame
import dev.quietweather.map.MapTile
import dev.quietweather.model.Place
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.layers.Anchor
import org.maplibre.compose.map.MapSnapshotException
import org.maplibre.compose.style.BaseStyle

@Composable
fun RadarPreviewCard(
    place: Place, darkMap: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier, active: Boolean = true,
): Unit {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    var inViewport by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val visible = active && inViewport && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val settings by remember(context) { SettingsStore.settings(context) }.collectAsStateWithLifecycle()
    val prefs by remember(context) { MapPrefs.settings(context) }.collectAsStateWithLifecycle()
    val motion = settings.animations && weatherAnimationsEnabled() && visible
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .onSizeChanged { size = it }
            .onVisibilityChanged(minDurationMs = 100, minFractionVisible = 0f) { inViewport = it }
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.radar_open), onClick = onOpen),
    ) {
        var frame: MapFrame? = null
        var failed = false
        if (visible && size.width > 0 && size.height > 0) {
            val feed = radarFeed(remember(context) { RadarStore.get(context) }, retry = 0, active = true)
            frame = feed.frames.lastOrNull()?.mapFrame(prefs)
            val style = rememberRadarStyle(prefs.theme, darkMap, retry = 0)
            val tile = frame?.tile
            val drawing = if (style is RadarStyle.Ready && (tile != null || feed.failed)) {
                PreviewImage(radarCamera(place), style, tile, prefs.radarOpacity, size, Modifier.matchParentSize())
            } else MapDrawing.LOADING
            failed = style == RadarStyle.Failed || drawing == MapDrawing.FAILED || (feed.failed && frame == null)
            if (!failed && drawing == MapDrawing.LOADING) RadarLoading(motion, Modifier.align(Alignment.Center))
        }
        Column(
            Modifier.fillMaxWidth().heightIn(min = 200.dp).padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_radar), null)
                    Text(
                        when {
                            failed -> stringResource(R.string.radar_unavailable)
                            else -> stringResource(R.string.radar_title)
                        },
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
            RadarAttribution(prefs.theme, darkMap, Modifier.padding(top = 8.dp), radarVisible = frame != null)
        }
    }
}

private data class PreviewKey(
    val camera: CameraPosition, val style: BaseStyle, val tile: MapTile?, val opacity: Float,
    val size: IntSize, val density: Float, val fontScale: Float, val direction: LayoutDirection,
    val marker: Color, val stroke: Color,
)
private data class PreviewBitmap(val key: PreviewKey, val image: ImageBitmap, val captured: Long)
@Volatile private var lastPreview: PreviewBitmap? = null
internal fun clearRadarPreview() { lastPreview = null }

@Composable
private fun PreviewImage(
    camera: CameraPosition, style: RadarStyle.Ready, tile: MapTile?, opacity: Float, size: IntSize, modifier: Modifier,
): MapDrawing {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val colors = MaterialTheme.colorScheme
    val key = PreviewKey(camera, style.style, tile, opacity, size, density.density, density.fontScale, direction,
        colors.primary, colors.surface)
    return key(key) {
        var failedCapture by remember { mutableStateOf(false) }
        val tooLarge = size.width.toLong() * size.height > 1_572_864
        val image by produceState(lastPreview?.takeIf {
            it.key == key && SystemClock.elapsedRealtime() - it.captured < RadarStore.FRAME_REFRESH_MS
        }?.image) {
            if (value != null) return@produceState
            // Large tablet/window previews use the regular map instead of retaining a large bitmap.
            if (tooLarge) return@produceState
            val snapshotter = weatherRuntime.createSnapshotter(style.style) {
                if (tile != null) Anchor.Below({ it.type == "symbol" }) {
                    RadarRaster(tile, opacity, current = true, softenPrecipitation = true)
                }
                LocationMarker(camera.center, key.marker, key.stroke)
            }
            try {
                value = withTimeoutOrNull(15_000L) {
                    snapshotter.capture(with(density) { size.toSize().toDpSize() }) {
                        cameraPosition = camera
                        this.density = density
                        layoutDirection = direction
                    }
                }?.also { lastPreview = PreviewBitmap(key, it, SystemClock.elapsedRealtime()) }
            } catch (_: MapSnapshotException) {
                // A partial offline basemap can still render in the regular map.
            } finally {
                snapshotter.close()
            }
            failedCapture = value == null
        }
        val bitmap = image
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, modifier, contentScale = ContentScale.FillBounds)
            MapDrawing.READY
        } else if (failedCapture || tooLarge) {
            val map = rememberRadarMap(camera, style, tile, null, opacity)
            RadarMap(map, interactive = false, modifier = modifier)
            radarMapDrawing(map, style, tile?.url, null)
        } else MapDrawing.LOADING
    }
}

internal fun RadarFrame.mapFrame(settings: MapSettings) =
    MapFrame(epochSeconds * 1000L, MapTile(tileUrl(settings), 7, RADAR_TILE_SIZE))

internal data class RadarFeed(val frames: List<RadarFrame> = emptyList(), val failed: Boolean = false, val cold: Boolean = false)

private const val FIRST_MANIFEST_RETRY_MS = 2_000L

@Composable
internal fun radarFeed(store: RadarStore, retry: Int, active: Boolean): RadarFeed =
    produceState(RadarFeed(), store, retry, active) {
        if (!active) return@produceState
        val saved = store.savedFrames()
        if (saved != null) value = RadarFeed(saved)
        var retryDelay = FIRST_MANIFEST_RETRY_MS
        while (isActive) {
            val frames = store.frames()
            if (frames == null) {
                value = value.copy(failed = true, cold = false)
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(RadarStore.FRAME_REFRESH_MS)
            } else {
                value = RadarFeed(frames, cold = saved == null && value.frames.isEmpty())
                retryDelay = FIRST_MANIFEST_RETRY_MS
                delay(RadarStore.FRAME_REFRESH_MS)
            }
        }
    }.value

@Composable
internal fun RadarLoading(animate: Boolean, modifier: Modifier) {
    if (animate) ContainedLoadingIndicator(modifier = modifier)
    else ContainedLoadingIndicator(progress = { 0.5f }, modifier = modifier)
}

private val rainColors = listOf(
    Color(0x96CEC087), Color(0xFF00A3E0), Color(0xFF005588), Color(0xFFFFAA00), Color(0xFFC10000), Color(0xFFFF77FF),
)
private val snowColors = listOf(Color(0xFFBFFFFF), Color(0xFF7FBFFF), Color(0xFF4F8FFF), Color(0xFF2F6FFF), Color(0xFF002FFF))

@Composable
internal fun RadarLegend(prefs: MapSettings) {
    LegendStrip(
        rainColors, prefs.radarOpacity, stringResource(R.string.radar_intensity),
        stringResource(R.string.radar_light), stringResource(R.string.radar_heavy),
    )
    if (prefs.snow) LegendStrip(
        snowColors, prefs.radarOpacity, stringResource(R.string.radar_snow_intensity),
        stringResource(R.string.radar_light_snow), stringResource(R.string.radar_heavy_snow),
    )
}

@Composable
internal fun LegendStrip(colors: List<Color>, opacity: Float, label: String, light: String, heavy: String) {
    val gradient = remember(colors, opacity) { Brush.horizontalGradient(colors.map { it.copy(alpha = it.alpha * opacity) }) }
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(light, style = MaterialTheme.typography.labelSmall)
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(50)).background(gradient)
            .semantics { contentDescription = label })
        Text(heavy, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun RadarAttribution(theme: MapTheme, darkMap: Boolean, modifier: Modifier = Modifier, radarVisible: Boolean = false) {
    val darkBackground = when (theme) {
        MapTheme.THEMED -> darkMap
        MapTheme.DARK, MapTheme.FIORD -> true
        MapTheme.LIGHT, MapTheme.BRIGHT -> false
    }
    val colors = MaterialTheme.colorScheme
    val ink = if (darkBackground == darkMap) colors.onSurfaceVariant else if (darkBackground) Color.White else Color.Black
    val halo = if (darkBackground == darkMap) colors.surface else if (darkBackground) Color.Black else Color.White
    Text(
        stringResource(if (radarVisible) R.string.radar_attribution_with_radar else R.string.radar_attribution), modifier, color = ink,
        style = MaterialTheme.typography.labelSmall.copy(shadow = Shadow(
            halo, blurRadius = with(LocalDensity.current) { 1.5.dp.toPx() },
        )),
    )
}
