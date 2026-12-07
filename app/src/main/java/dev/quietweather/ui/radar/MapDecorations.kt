package dev.quietweather.ui.radar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.UiComposable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.map.MapHour
import dev.quietweather.map.MapSun
import dev.quietweather.map.MapWarning
import dev.quietweather.map.WindCell
import dev.quietweather.map.WindVector
import dev.quietweather.map.longitudeNear
import dev.quietweather.model.AlertSeverity
import dev.quietweather.model.Fmt
import dev.quietweather.model.Place
import dev.quietweather.model.UnitPrefs
import dev.quietweather.ui.components.ShapedConditionIcon
import dev.quietweather.ui.theme.numeric
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.compose.camera.Viewport
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.image
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.layers.Anchor
import org.maplibre.compose.layers.FillLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.map.LocalViewport
import org.maplibre.compose.overlay.MapOverlayScope
import org.maplibre.compose.util.MaplibreComposable
import org.maplibre.spatialk.geojson.Position

internal data class WeatherPin(val place: Place, val hour: MapHour?)
internal const val WIND_ARROW_MAX_KMH = 35.0

@Composable
@MaplibreComposable
internal fun WarningLayers(
    warnings: List<MapWarning>, colors: Map<AlertSeverity, Color>, open: (MapWarning) -> Unit,
) {
    Anchor.Below({ it.type == "symbol" }) {
        val groups = remember(warnings) { warnings.filter { it.polygons.isNotEmpty() }.groupBy { it.severity } }
        for (severity in AlertSeverity.entries.asReversed()) {
            val group = groups[severity] ?: continue
            key(severity) { WarningGroup(severity, group, colors.getValue(severity), open) }
        }
    }
}

@Composable
@MaplibreComposable
private fun WarningGroup(severity: AlertSeverity, group: List<MapWarning>, color: Color, open: (MapWarning) -> Unit) {
    val data = remember(group) {
        val features = group.map { warning ->
            val polygons = warning.polygons.map { polygon ->
                polygon.map { ring -> (ring + listOf(ring.first())).map { listOf(it.longitude, it.latitude) } }
            }
            JSONObject().put("type", "Feature").put("properties", JSONObject().put("warning", warning.id))
                .put("geometry", JSONObject().put("type", "MultiPolygon").put("coordinates", JSONArray(polygons)))
        }
        org.maplibre.compose.sources.GeoJsonData.JsonString(
            JSONObject().put("type", "FeatureCollection").put("features", JSONArray(features)).toString(),
        )
    }
    val source = org.maplibre.compose.sources.rememberGeoJsonSource(data)
    val hatch = remember(color) { warningHatch(color) }
    val id = "warning-${severity.ordinal}"
    FillLayer(
        id = id, source = source, pattern = image(hatch),
        onClick = { features ->
            val selected = features.firstOrNull()?.properties?.get("warning")?.jsonPrimitive?.contentOrNull
            val warning = group.firstOrNull { it.id == selected }
            if (warning == null) ClickResult.Pass else {
                open(warning)
                ClickResult.Consume
            }
        },
    )
    LineLayer(id = "$id-border", source = source, width = const(1.dp), color = const(color.copy(alpha = 0.8f)))
}

private fun warningHatch(color: Color): ImageBitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(color.copy(alpha = 0.15f).toArgb())
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.copy(alpha = 0.52f).toArgb()
        strokeWidth = 1.4f
    }
    canvas.drawLine(-2f, 2f, 18f, -18f, paint)
    canvas.drawLine(-2f, 18f, 18f, -2f, paint)
    canvas.drawLine(-2f, 34f, 18f, 14f, paint)
    return bitmap.asImageBitmap()
}

@Composable
@UiComposable
internal fun MapOverlayScope.MapDecorations(
    pins: List<WeatherPin>,
    warnings: List<MapWarning>,
    wind: List<WindCell>,
    time: Long,
    particles: Boolean,
    sun: MapSun?,
    units: UnitPrefs,
    rainMode: Boolean,
    openPlace: (Place) -> Unit,
    openWarning: (MapWarning) -> Unit,
) {
    if (sun != null || wind.isNotEmpty()) {
        LocalViewport.current?.let { viewport ->
            if (sun != null) SolarBands(viewport, sun)
            if (wind.isNotEmpty()) WindOverlay(viewport, wind, time, particles)
        }
    }
    val colors = MaterialTheme.colorScheme
    for (warning in warnings.take(16)) {
        val ring = warning.polygons.firstOrNull()?.firstOrNull() ?: continue
        val center = remember(ring) {
            Position(latitude = ring.sumOf(Position::latitude) / ring.size, longitude = ring.sumOf(Position::longitude) / ring.size)
        }
        Surface(
            onClick = { openWarning(warning) },
            modifier = Modifier.placedAt(center, Alignment.Center),
            shape = RoundedCornerShape(50), color = colors.errorContainer, contentColor = colors.onErrorContainer,
        ) {
            Icon(painterResource(R.drawable.ic_alert), warning.title, Modifier.padding(8.dp).size(20.dp))
        }
    }
    for ((place, hour) in pins) {
        val position = Position(longitude = place.longitude, latitude = place.latitude)
        Surface(
            onClick = { openPlace(place) }, modifier = Modifier.placedAt(position, Alignment.Center),
            shape = RoundedCornerShape(50), color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer,
            shadowElevation = 2.dp,
        ) {
            Row(
                Modifier.padding(start = 3.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hour != null) ShapedConditionIcon(hour.condition, hour.daylight, size = 32.dp)
                else Icon(painterResource(R.drawable.ic_location), null, Modifier.padding(5.dp).size(22.dp))
                val forecast = if (rainMode) hour?.rainChance?.let(Fmt::percent) else hour?.temp?.let { Fmt.temp(it, units) }
                Text(
                    stringResource(R.string.map_pin_value, place.name, forecast ?: stringResource(R.string.map_dash)),
                    style = MaterialTheme.typography.labelLarge.numeric(),
                )
            }
        }
    }
}

@Composable
private fun WindOverlay(viewport: Viewport, cells: List<WindCell>, time: Long, particles: Boolean) {
    val color = MaterialTheme.colorScheme.primary
    val hour = time / dev.quietweather.map.MAP_HOUR * dev.quietweather.map.MAP_HOUR
    val grid = remember(cells, hour) { WindGrid(cells.mapNotNull { c -> c.hours[hour]?.let { c.position to it } }.toMap()) }
    val projected = remember(viewport, grid) {
        val columns = (viewport.size.width.value / 48).roundToInt().coerceIn(1, 16)
        val rows = (viewport.size.height.value / 52).roundToInt().coerceIn(1, 20)
        buildList {
            for (row in 0 until rows) for (column in 0 until columns) {
                val sample = DpOffset(
                    viewport.size.width * ((column + 0.5f) / columns),
                    viewport.size.height * ((row + 0.5f) / rows),
                )
                val wind = viewport.positionFromScreenLocation(sample)?.let(grid::sample) ?: continue
                add(sample to wind)
            }
        }
    }
    // Keep the settled arrows in a hardware layer when particles or the location ring move.
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        for ((point, vector) in projected) {
            val magnitude = hypot(vector.east, vector.north)
            if (magnitude < 0.5) continue
            val strength = (magnitude / WIND_ARROW_MAX_KMH).coerceIn(0.0, 1.0).toFloat()
            val length = (9 + 13 * strength).dp.toPx()
            val center = Offset(point.x.toPx(), point.y.toPx())
            val unit = Offset((vector.east / magnitude).toFloat(), (-vector.north / magnitude).toFloat())
            val head = center + unit * (length / 2)
            val back = head - unit * 4.dp.toPx()
            val wing = Offset(unit.y, -unit.x) * 3.dp.toPx()
            val ink = color.copy(alpha = 0.32f + 0.44f * strength)
            drawLine(ink, center - unit * (length / 2), head, 1.7.dp.toPx(), StrokeCap.Round)
            drawLine(ink, head, back + wing, 1.7.dp.toPx(), StrokeCap.Round)
            drawLine(ink, head, back - wing, 1.7.dp.toPx(), StrokeCap.Round)
        }
    }
    if (particles && projected.isNotEmpty()) WindParticles(viewport, grid, color)
}

private class WindGrid(cells: Map<Position, WindVector>) {
    private val latitudes = cells.keys.map(Position::latitude).distinct().sorted()
    private val longitudes = cells.keys.map(Position::longitude).distinct().sorted()
    private val longitudeCenter = (longitudes.firstOrNull()?.let { it + longitudes.last() } ?: 0.0) / 2
    private val vectors = latitudes.map { lat -> longitudes.map { lon -> cells[Position(lon, lat)] } }

    fun sample(point: Position): WindVector? {
        val longitude = longitudeNear(point.longitude, longitudeCenter)
        val iy = latitudes.binarySearch(point.latitude)
        val ix = longitudes.binarySearch(longitude)
        val s = if (iy >= 0) iy else -iy - 2
        val n = if (iy >= 0) iy else s + 1
        val w = if (ix >= 0) ix else -ix - 2
        val e = if (ix >= 0) ix else w + 1
        if (s < 0 || w < 0 || n >= latitudes.size || e >= longitudes.size) return null
        val sw = vectors[s][w] ?: return null
        val se = vectors[s][e] ?: return null
        val nw = vectors[n][w] ?: return null
        val ne = vectors[n][e] ?: return null
        val x = if (e == w) 0.0 else (longitude - longitudes[w]) / (longitudes[e] - longitudes[w])
        val y = if (n == s) 0.0 else (point.latitude - latitudes[s]) / (latitudes[n] - latitudes[s])
        fun blend(a: Double, b: Double, c: Double, d: Double) = (a + (b - a) * x) * (1 - y) + (c + (d - c) * x) * y
        return WindVector(blend(sw.east, se.east, nw.east, ne.east), blend(sw.north, se.north, nw.north, ne.north))
    }
}

@Composable
private fun WindParticles(viewport: Viewport, grid: WindGrid, color: Color) {
    val tick = remember { mutableLongStateOf(0L) }
    val count = 56
    val heads = remember(viewport, grid) { FloatArray(count * 2) { Float.NaN } }
    val segments = remember { FloatArray(count * 4) }
    val paint = remember(color) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.copy(alpha = 0.75f).toArgb()
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
    }
    val rng = remember { Random(27) }
    val lastFrame = remember { LongArray(1) }
    LaunchedEffect(Unit) {
        while (isActive) {
            withFrameNanos { tick.longValue = it }
            delay(29)
        }
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        val nanos = tick.longValue
        val frame = nanos / 32_000_000L
        val previous = lastFrame[0]
        lastFrame[0] = nanos
        val elapsed = ((nanos - previous) / 16_666_667f).coerceIn(0f, 2f)
        var used = 0
        for (i in 0 until count) {
            var point = Offset(heads[i * 2], heads[i * 2 + 1])
            if (point.x.isNaN() || (frame + i * 17) % 75 == 0L) {
                point = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height)
            }
            val coordinate = viewport.positionFromScreenLocation(DpOffset(point.x.toDp(), point.y.toDp()))
            val vector = coordinate?.let(grid::sample)
            if (vector == null || point.x !in 0f..size.width || point.y !in 0f..size.height) {
                heads[i * 2] = Float.NaN
                continue
            }
            val velocity = Offset(vector.east.toFloat(), -vector.north.toFloat()) * 0.11.dp.toPx()
            heads[i * 2] = point.x + velocity.x * elapsed
            heads[i * 2 + 1] = point.y + velocity.y * elapsed
            segments[used++] = point.x - velocity.x * 4f
            segments[used++] = point.y - velocity.y * 4f
            segments[used++] = point.x
            segments[used++] = point.y
        }
        paint.strokeWidth = 1.6.dp.toPx()
        drawContext.canvas.nativeCanvas.drawLines(segments, 0, used, paint)
    }
}

private data class SunVertex(val xy: Offset, val altitude: Double)

@Composable
private fun SolarBands(viewport: Viewport, sun: MapSun) {
    val colors = MaterialTheme.colorScheme
    val night = Color(0xFF0A1230).copy(alpha = if (colors.surface.red < 0.5f) 0.28f else 0.18f)
    val golden = Color(0xFFE6A842).copy(alpha = 0.27f)
    val paths = remember(viewport, sun) {
        val nightPath = Path()
        val goldPath = Path()
        val terminator = Path()
        val columns = 24
        val rows = 24
        val grid = List(rows + 1) { y ->
            List(columns + 1) { x ->
                val xy = Offset(x * viewport.size.width.value / columns, y * viewport.size.height.value / rows)
                val point = viewport.positionFromScreenLocation(DpOffset(xy.x.dp, xy.y.dp))
                SunVertex(xy, point?.let(sun::altitude) ?: 90.0)
            }
        }
        for (y in 0 until rows) for (x in 0 until columns) {
            val a = grid[y][x]
            val b = grid[y][x + 1]
            val c = grid[y + 1][x + 1]
            val d = grid[y + 1][x]
            for (triangle in listOf(listOf(a, b, c), listOf(a, c, d))) {
                val nightPolygon = clipSun(triangle, -0.833, below = true)
                nightPath.addSunPolygon(nightPolygon)
                val exact = nightPolygon.filter { it.altitude == -0.833 }
                if (exact.size == 2) {
                    terminator.moveTo(exact[0].xy.x, exact[0].xy.y)
                    terminator.lineTo(exact[1].xy.x, exact[1].xy.y)
                }
                goldPath.addSunPolygon(clipSun(clipSun(triangle, 6.0, below = true), -4.0, below = false))
            }
        }
        Triple(nightPath, goldPath, terminator)
    }
    Canvas(Modifier.fillMaxSize()) {
        drawSunPath(paths.first, night)
        drawSunPath(paths.second, golden)
        val pixelScale = density
        withTransform({ scale(pixelScale, pixelScale, Offset.Zero) }) {
            drawPath(paths.third, colors.tertiary.copy(alpha = 0.78f), style = Stroke(width = 1.1f))
        }
    }
}

private fun DrawScope.drawSunPath(path: Path, color: Color) {
    val scale = density
    withTransform({ scale(scale, scale, Offset.Zero) }) {
        drawPath(path, color)
    }
}

private fun Path.addSunPolygon(points: List<SunVertex>) {
    if (points.size < 3) return
    moveTo(points[0].xy.x, points[0].xy.y)
    for (p in points.drop(1)) lineTo(p.xy.x, p.xy.y)
    close()
}

private fun clipSun(vertices: List<SunVertex>, altitude: Double, below: Boolean): List<SunVertex> = buildList {
    if (vertices.isEmpty()) return@buildList
    fun inside(point: SunVertex) = if (below) point.altitude <= altitude else point.altitude >= altitude
    var a = vertices.last()
    for (b in vertices) {
        if (inside(a) != inside(b)) {
            val step = ((altitude - a.altitude) / (b.altitude - a.altitude)).toFloat()
            add(SunVertex(a.xy + (b.xy - a.xy) * step, altitude))
        }
        if (inside(b)) add(b)
        a = b
    }
}
