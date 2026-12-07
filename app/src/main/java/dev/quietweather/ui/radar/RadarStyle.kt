package dev.quietweather.ui.radar

import android.util.AtomicFile
import android.util.LruCache
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import dev.quietweather.data.MapTheme
import dev.quietweather.map.requestMapText
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.map.MapState
import org.maplibre.compose.map.StyleLoadState

internal sealed interface RadarStyle {
    data object Loading : RadarStyle
    data object Failed : RadarStyle
    data class Ready(val style: BaseStyle.Json, val accents: Map<String, Color>) : RadarStyle
}

@Composable
internal fun rememberRadarStyle(
    theme: MapTheme, darkMap: Boolean, retry: Int, liveAccents: Boolean = false, active: Boolean = true,
): RadarStyle {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val palette = remember(theme, darkMap, scheme) {
        if (theme == MapTheme.THEMED) MapPalette(scheme, darkMap) else null
    }
    // A live map updates these three paints through style global state.
    val base = if (liveAccents) remember(palette?.copy(
        primary = Color.Unspecified, water = Color.Unspecified, parks = Color.Unspecified,
    )) { palette } else palette
    val cacheKey = theme to base
    fun cached() = styles.get(cacheKey)?.takeIf { it.second > System.currentTimeMillis() }?.first
    var style by remember(context, theme, retry) {
        mutableStateOf<RadarStyle>(if (retry == 0) cached() ?: RadarStyle.Loading else RadarStyle.Loading)
    }
    LaunchedEffect(context, cacheKey, retry, active) {
        if (!active) return@LaunchedEffect
        if (retry == 0) cached()?.let { style = it; return@LaunchedEffect }
        if (base != null && style is RadarStyle.Ready) delay(250)
        val loaded = withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "map-styles")
            loadStyle(directory, theme, base, refresh = retry > 0) { text, modified ->
                val ready = RadarStyle.Ready(BaseStyle.Json(text), base?.accents().orEmpty())
                styles.put(cacheKey, ready to modified + 24 * 60 * 60_000L)
                withContext(Dispatchers.Main.immediate) { style = ready }
            }
        }
        if (!loaded) style = RadarStyle.Failed
    }
    return style
}

private val styleLock = Mutex()
private val styles = LruCache<Pair<MapTheme, MapPalette?>, Pair<RadarStyle.Ready, Long>>(4)
internal fun clearRadarStyles() = styles.evictAll()

private suspend fun loadStyle(
    directory: File, theme: MapTheme, palette: MapPalette?, refresh: Boolean, publish: suspend (String, Long) -> Unit,
): Boolean =
    styleLock.withLock {
        val name = when (theme) {
            MapTheme.THEMED, MapTheme.LIGHT -> "positron"
            MapTheme.DARK -> "dark"
            MapTheme.BRIGHT -> "liberty"
            MapTheme.FIORD -> "fiord"
        }
        val original = AtomicFile(File(directory, "$name.json"))
        val themed = palette?.let { AtomicFile(File(directory, "themed-v4-${it.hashCode().toUInt().toString(16)}.json")) }
        val age = System.currentTimeMillis() - original.baseFile.lastModified()
        val freshEnough = age in 0 until 24 * 60 * 60 * 1000L && !refresh
        if (freshEnough && themed != null && themed.baseFile.lastModified() >= original.baseFile.lastModified()) {
            themed.readTextOrNull()?.let {
                publish(it, original.baseFile.lastModified())
                return@withLock true
            }
        }
        val saved = original.readTextOrNull()
        val download = if (!freshEnough || saved == null) {
            requestMapText("https://tiles.openfreemap.org/styles/$name", 512 * 1024)
        } else null
        val fresh = download?.let(::parseStyle)
        val document = fresh ?: saved?.let(::parseStyle) ?: return@withLock false
        val modified = if (fresh != null) System.currentTimeMillis() else original.baseFile.lastModified()
        if (fresh == null && themed != null && themed.baseFile.lastModified() >= modified) {
            themed.readTextOrNull()?.let {
                publish(it, modified)
                return@withLock true
            }
        }
        removeRasterBasemap(document)
        if (palette != null) themeLayers(document, palette)
        val rewritten = document.toString()
        // Let the renderer install the style while the IO dispatcher persists it for the next launch.
        publish(rewritten, modified)
        if (fresh != null) original.writeTextIfPossible(download)
        if (themed == null) return@withLock true
        themed.writeTextIfPossible(rewritten)
        directory.listFiles { file -> file.name.startsWith("themed-") && file.extension == "json" }
            ?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { it.delete() }
        true
    }

private fun parseStyle(json: String): JSONObject? = try {
    JSONObject(json).takeIf {
        it.optInt("version") == 8 && it.optJSONObject("sources") != null && it.optJSONArray("layers") != null
    }
} catch (_: JSONException) {
    null
}

private fun removeRasterBasemap(style: JSONObject) {
    val sources = style.getJSONObject("sources")
    val rasterSources = sources.keys().asSequence().filter {
        val type = sources.optJSONObject(it)?.optString("type")
        type == "raster" || type == "raster-dem"
    }.toSet()
    val layers = style.getJSONArray("layers")
    for (index in layers.length() - 1 downTo 0) {
        val layer = layers.optJSONObject(index) ?: continue
        if (layer.optString("source") in rasterSources) layers.remove(index)
    }
    if (style.optJSONObject("terrain")?.optString("source") in rasterSources) style.remove("terrain")
    rasterSources.forEach(sources::remove)
}

private data class MapPalette(
    val land: Color,
    val landcover: Color,
    val residential: Color,
    val water: Color,
    val parks: Color,
    val buildings: Color,
    val boundary: Color,
    val primary: Color,
    val label: Color,
    val cityLabel: Color,
    val halo: Color,
    val dark: Boolean,
) {
    constructor(scheme: ColorScheme, dark: Boolean) : this(
        land = scheme.surfaceContainerLowest,
        landcover = scheme.surfaceContainerLow,
        residential = scheme.surfaceContainerLow,
        water = scheme.secondary.copy(alpha = if (dark) 0.12f else 0.16f)
            .compositeOver(scheme.secondaryContainer),
        parks = scheme.tertiary.copy(alpha = if (dark) 0.065f else 0.075f)
            .compositeOver(scheme.surfaceContainerLowest),
        buildings = scheme.surfaceContainerHigh.copy(alpha = 0.72f).compositeOver(scheme.surfaceContainerLowest),
        boundary = scheme.outlineVariant,
        primary = scheme.primary,
        label = scheme.onSurfaceVariant,
        cityLabel = scheme.onSurface.copy(alpha = 0.45f).compositeOver(scheme.onSurfaceVariant),
        halo = scheme.surface,
        dark = dark,
    )
}

private fun themeLayers(style: JSONObject, palette: MapPalette) {
    val state = style.optJSONObject("state") ?: JSONObject().also { style.put("state", it) }
    for ((name, color) in palette.accents()) state.put(name, JSONObject().put("default", color.rgba()))
    val layers = style.getJSONArray("layers")
    for (index in 0 until layers.length()) {
        val layer = layers.optJSONObject(index) ?: continue
        val id = layer.optString("id")
        val source = layer.optString("source-layer")
        val paint = layer.optJSONObject("paint") ?: JSONObject().also { layer.put("paint", it) }
        when (layer.optString("type")) {
            "background" -> paint.putColor("background-color", palette.land)
            "fill" -> {
                val color = when (source) {
                    "building" -> palette.buildings
                    "landuse" -> palette.residential
                    else -> palette.landcover
                }
                when {
                    source == "water" -> paint.putAccent("fill-color", "qw-water")
                    source == "park" || source == "landcover" && "wood" in id -> paint.putAccent("fill-color", "qw-parks")
                    else -> paint.putColor("fill-color", color)
                }
                if (paint.has("fill-outline-color")) paint.putColor("fill-outline-color", palette.boundary.copy(alpha = 0.22f))
            }
            "line" -> when {
                source == "waterway" -> paint.putAccent("line-color", "qw-water")
                source == "boundary" -> {
                    paint.putColor("line-color", palette.boundary)
                    paint.put("line-opacity", if (id == "boundary_2") 0.58 else 0.37)
                    paint.put("line-dasharray", JSONArray(listOf(2.5, 2.0)))
                    paint.put("line-width", zoomRamp(4, 0.7, 9, 1.0, 14, 1.4))
                }
                source == "transportation" && !id.startsWith("railway") -> themeRoad(layer, paint, id, palette)
                else -> {
                    paint.putColor("line-color", palette.boundary)
                    paint.put("line-opacity", 0.38)
                    paint.put("line-width", zoomRamp(10, 0.6, 16, 1.8))
                }
            }
            "symbol" -> layer.optJSONObject("layout")?.takeIf { it.has("text-field") }?.let { layout ->
                themeLabel(layer, layout, paint, id, source, palette)
            }
        }
    }
}

private fun themeRoad(layer: JSONObject, paint: JSONObject, id: String, palette: MapPalette) {
    if (id.endsWith("_casing")) {
        paint.put("line-opacity", 0)
        return
    }
    paint.putAccent("line-color", "qw-primary")
    val lightBoost = if (palette.dark) 1.0 else 1.2
    when {
        "motorway" in id -> {
            paint.put("line-opacity", zoomRamp(5, 0.23 * lightBoost, 9, 0.27 * lightBoost))
            paint.put("line-width", zoomRamp(4, 0.7, 8, 1.15, 11, 1.8, 16, 4.6))
        }
        "major" in id -> {
            // OpenFreeMap draws trunk, primary, secondary and tertiary roads in the same layer.
            fun classes(trunk: Double, primary: Double, secondary: Double, tertiary: Double): JSONArray =
                JSONArray(listOf(
                    "match", listOf("get", "class"),
                    "trunk", trunk * lightBoost, "primary", primary * lightBoost,
                    "secondary", secondary * lightBoost, "tertiary", tertiary * lightBoost, 0.0,
                ))
            paint.put("line-opacity", zoomRamp(
                5, classes(0.20, 0.11, 0.0, 0.0),
                9, classes(0.23, 0.17, 0.10, 0.07),
                14, classes(0.29, 0.23, 0.16, 0.12),
            ))
            paint.put("line-width", zoomRamp(5, 0.7, 9, 1.1, 12, 1.75, 16, 3.6))
        }
        else -> {
            val path = id == "highway_path" || id == "road_pier"
            val minZoom = if (path) 13 else 10
            layer.put("minzoom", maxOf(layer.optInt("minzoom"), minZoom))
            paint.put("line-opacity", zoomRamp(minZoom, 0.0, 14, 0.11 * lightBoost, 16, 0.16 * lightBoost))
            paint.put("line-width", zoomRamp(minZoom, 0.55, 14, 1.0, 16, if (path) 1.2 else 1.8))
        }
    }
}

private fun themeLabel(
    layer: JSONObject, layout: JSONObject, paint: JSONObject, id: String, source: String, palette: MapPalette,
) {
    val city = id.startsWith("label_city")
    paint.putColor("text-color", if (city) palette.cityLabel else palette.label)
    paint.putColor("text-halo-color", palette.halo)
    paint.put("text-halo-width", 1.2)
    paint.put("text-halo-blur", 0.2)
    when {
        id == "label_state" -> {
            layout.put("text-letter-spacing", 0.17)
            layout.put("text-font", JSONArray(listOf("Noto Sans Regular")))
            paint.put("text-opacity", 0.65)
        }
        id == "label_town" -> layer.put("minzoom", 7)
        id == "label_other" || id == "label_village" -> layer.put("minzoom", 10)
        city -> layout.put("text-padding", 5)
        source == "transportation_name" -> {
            val minZoom = when {
                id == "highway-name-minor" -> 13.8
                "shield" in id -> 13.0
                else -> maxOf(layer.optDouble("minzoom"), 12.5)
            }
            layer.put("minzoom", minZoom)
            paint.put("text-opacity", 0.88)
            paint.put("icon-opacity", 0.46)
        }
    }
}

private fun zoomRamp(vararg stops: Any): JSONArray = JSONArray(listOf("interpolate", listOf("linear"), listOf("zoom")) + stops)

private fun MapPalette.accents() = mapOf("qw-water" to water, "qw-parks" to parks, "qw-primary" to primary)

@Composable
internal fun ApplyRadarAccents(map: MapState, style: RadarStyle.Ready, dark: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val accents = remember(scheme, dark) { MapPalette(scheme, dark).accents() }
    val load = map.style.loadState
    val applied = remember(map, style, load) { style.accents.toMutableMap() }
    LaunchedEffect(map, style, load, accents) {
        if (load != StyleLoadState.Ready || map.style.baseStyle != style.style || applied == accents) return@LaunchedEffect
        delay(250)
        for ((name, color) in accents) if (applied.put(name, color) != color) {
            map.style.globalState.setProperty(name, JsonPrimitive(color.rgba()))
        }
    }
}

private fun JSONObject.putAccent(key: String, name: String) {
    put(key, JSONArray(listOf("to-color", listOf("global-state", name))))
}

private fun JSONObject.putColor(key: String, color: Color) { put(key, color.rgba()) }

private fun Color.rgba(): String {
    return "rgba(${(red * 255f).roundToInt()},${(green * 255f).roundToInt()},${(blue * 255f).roundToInt()},$alpha)"
}
