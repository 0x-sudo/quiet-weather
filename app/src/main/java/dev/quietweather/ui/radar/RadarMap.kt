package dev.quietweather.ui.radar

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.UiComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.quietweather.data.MapSettings
import dev.quietweather.map.MAP_MIN_ZOOM
import dev.quietweather.map.MapResources
import dev.quietweather.map.MapTile
import dev.quietweather.map.radarCoverage
import dev.quietweather.map.rewriteWeatherTile
import dev.quietweather.model.Place
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan
import kotlin.time.Duration
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.interpolate
import org.maplibre.compose.expressions.dsl.linear
import org.maplibre.compose.expressions.dsl.zoom
import org.maplibre.compose.expressions.value.RasterResampling
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.layers.Anchor
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.RasterLayer
import org.maplibre.compose.map.AndroidRenderMode
import org.maplibre.compose.map.CameraConstraints
import org.maplibre.compose.map.MapEvent
import org.maplibre.compose.map.MapState
import org.maplibre.compose.map.MapUiOptions
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.RenderStats
import org.maplibre.compose.map.StyleLoadState
import org.maplibre.compose.map.createMapRuntime
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.overlay.MapOverlayScope
import org.maplibre.compose.resource.MapRequestInterceptor
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.sources.rememberRasterTileSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.style.TransitionOptions
import org.maplibre.compose.util.MaplibreComposable
import org.maplibre.spatialk.geojson.Position

// Vector base map stays sharp to street level; radar (native z7) is overscaled by MapLibre.
internal const val MAP_MAX_ZOOM = 16.0
private val noTransition = TransitionOptions(duration = Duration.ZERO)
private val radarConstraints = CameraConstraints {
    minZoom = MAP_MIN_ZOOM
    maxZoom = MAP_MAX_ZOOM
    maxPitch = 0.0
}
private val radarInteractions = MapInteractions { camera { rotate { enabled = false } } }
internal val weatherRuntime by lazy {
    createMapRuntime {
        requestInterceptor = MapRequestInterceptor(rewriteUrl = { rewriteWeatherTile(it.url) })
        resourceProvider = MapResources.provider
    }
}

internal enum class MapDrawing { LOADING, READY, FAILED }

internal fun radarCamera(place: Place): CameraPosition = CameraPosition(
    center = Position(
        latitude = place.latitude.takeIf { it.isFinite() }?.coerceIn(-85.051129, 85.051129) ?: 0.0,
        longitude = place.longitude.takeIf { it.isFinite() }?.coerceIn(-180.0, 180.0) ?: 0.0,
    ),
    zoom = 5.0,
)

/** Start visible tiles while the native style is installing its sources. */
internal suspend fun RadarFrame.warmViewport(
    center: Position, zoom: Double, width: Float, height: Float, settings: MapSettings,
) = coroutineScope {
    val z = zoom.roundToInt().coerceIn(0, 7)
    val count = 1 shl z
    val x = (center.longitude + 180.0) / 360 * count
    val y = (1 - asinh(tan(Math.toRadians(center.latitude))) / PI) * 0.5 * count
    val tileWidth = RADAR_TILE_SIZE * 2.0.pow(zoom - z)
    // Bound a tablet's speculative work to at most nine tiles; native handles the rest.
    val halfWidth = (width / (2 * tileWidth)).coerceAtMost(1.0)
    val halfHeight = (height / (2 * tileWidth)).coerceAtMost(1.0)
    val template = tileUrl(settings)
    val north = floor(y - halfHeight).toInt().coerceAtLeast(0)
    val south = (ceil(y + halfHeight).toInt() - 1).coerceAtMost(count - 1)
    for (row in north..south) for (column in floor(x - halfWidth).toInt() until ceil(x + halfWidth).toInt()) {
        val url = template.replace("{z}/{x}/{y}", "$z/${Math.floorMod(column, count)}/$row")
        launch { MapResources.warm(url) }
    }
}

@Composable
@UiComposable
internal fun rememberRadarMap(
    camera: CameraPosition,
    style: RadarStyle,
    tile: MapTile?,
    nextTile: MapTile?,
    opacity: Float,
    coverage: Boolean = false,
    selection: Position? = null,
    softenPrecipitation: Boolean = true,
    extraLayers: @Composable @MaplibreComposable () -> Unit = {},
): MapState {
    val colors = MaterialTheme.colorScheme
    val center = camera.center
    val layers: @Composable @MaplibreComposable () -> Unit = {
        if (style is RadarStyle.Ready) {
            Anchor.Below({ it.type == "symbol" }) {
                for (frame in listOfNotNull(tile, nextTile)) {
                    // A fully transparent layer is skipped by the renderer, so it cannot warm the next tiles.
                    key(frame.url) {
                        RadarRaster(frame, opacity, current = frame == tile, softenPrecipitation = softenPrecipitation)
                    }
                }
                if (coverage) {
                    val mask = rememberRasterTileSource(tiles = listOf(radarCoverage.url), tileSize = radarCoverage.size) {
                        maxZoom = radarCoverage.maxZoom
                    }
                    RasterLayer(
                        id = "coverage", source = mask, opacity = const(0.26f),
                        brightnessMin = const(if (colors.surface.red < 0.5f) 0.50f else 0.12f),
                    )
                }
            }
            extraLayers()
            LocationMarker(center, colors.primary, colors.surface)
            if (selection != null && selection != center) {
                val selected = rememberGeoJsonSource(
                    GeoJsonData.JsonString("""{"type":"Point","coordinates":[${selection.longitude},${selection.latitude}]}"""),
                )
                CircleLayer(
                    id = "forecast-point", source = selected,
                    color = const(colors.tertiary), radius = const(6.dp),
                    strokeColor = const(colors.surface), strokeWidth = const(2.dp),
                )
            }
        }
    }
    return rememberMapState(
        runtime = weatherRuntime,
        baseStyle = (style as? RadarStyle.Ready)?.style ?: BaseStyle.Empty,
        initialCameraPosition = camera,
        content = layers,
    )
}

@Composable
@MaplibreComposable
internal fun LocationMarker(center: Position, color: Color, stroke: Color) {
    val data = remember(center) {
        GeoJsonData.JsonString("""{"type":"Point","coordinates":[${center.longitude},${center.latitude}]}""")
    }
    CircleLayer(
        id = "quiet-weather-location", source = rememberGeoJsonSource(data), color = const(color),
        radius = const(5.dp), strokeColor = const(stroke), strokeWidth = const(2.dp),
    )
}

@Composable
@MaplibreComposable
internal fun RadarRaster(tile: MapTile, opacity: Float, current: Boolean, softenPrecipitation: Boolean) {
    val radar = rememberRasterTileSource(tiles = listOf(tile.url), tileSize = tile.size) {
        maxZoom = tile.maxZoom
    }
    RasterLayer(
        id = radarLayerId(tile.url),
        source = radar,
        opacity = when {
            !current -> const(0.001f)
            softenPrecipitation -> interpolate(linear(), zoom(),
                tile.maxZoom to const(opacity), 11 to const(opacity * 0.68f), 15 to const(opacity * 0.48f))
            else -> const(opacity)
        },
        opacityTransition = noTransition,
        resampling = const(RasterResampling.Linear),
        fadeDuration = const(Duration.ZERO),
    )
}

private fun radarLayerId(url: String) = "quiet-weather-radar-${url.hashCode().toUInt().toString(16)}"

@Composable
internal fun radarMapDrawing(map: MapState, style: RadarStyle, radarUrl: String?, nextUrl: String?): MapDrawing {
    if (style == RadarStyle.Loading) return MapDrawing.LOADING
    if (style == RadarStyle.Failed || map.style.loadState is StyleLoadState.Failed) return MapDrawing.FAILED

    var drawing by remember(map, style, radarUrl, nextUrl) { mutableStateOf(MapDrawing.LOADING) }
    LaunchedEffect(map, style, radarUrl, nextUrl) {
        val layers = listOfNotNull(radarUrl, nextUrl).map(::radarLayerId)
        val timeout = launch {
            delay(15_000L)
            drawing = MapDrawing.FAILED
        }
        // A full basemap frame can arrive after layer attachment, before the new tiles start rendering.
        var sawPartial = layers.isEmpty()
        map.events.first { event ->
            if (map.style.loadState != StyleLoadState.Ready || layers.any { map.style.layers[it] == null }) {
                return@first false
            }
            when {
                event == MapEvent.Idle -> true // A fully cached layer can go straight to idle.
                event !is MapEvent.FrameRendered -> false
                event.stats?.mode == RenderStats.Mode.Partial -> { sawPartial = true; false }
                else -> sawPartial && event.stats?.mode == RenderStats.Mode.Full
            }
        }
        timeout.cancel()
        drawing = MapDrawing.READY
    }
    return drawing
}

@Composable
internal fun RadarMap(
    map: MapState,
    interactive: Boolean,
    modifier: Modifier,
    viewportInsets: PaddingValues = PaddingValues(0.dp),
    interactions: MapInteractions = radarInteractions,
    overlay: @Composable @UiComposable MapOverlayScope.() -> Unit = {},
) {
    val load = MaterialTheme.colorScheme.surfaceContainerLowest
    val ui = remember(interactive, load) {
        MapUiOptions(if (interactive) MapUiOptions.Standard else MapUiOptions.None) {
            // Keep the map and controls in the same window buffer during playback and predictive back.
            renderMode = AndroidRenderMode.Texture
            loadColor = load
        }
    }
    MaplibreMap(
        modifier = modifier,
        state = map,
        viewportInsets = viewportInsets,
        cameraConstraints = radarConstraints,
        interactions = if (interactive) interactions else MapInteractions.None,
        uiOptions = ui,
        overlay = overlay, // The screen and preview show their own provider credits.
    )
}
