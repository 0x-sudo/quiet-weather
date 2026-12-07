package dev.quietweather.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.util.LruCache
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.pill
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.toPath
import dev.quietweather.R
import dev.quietweather.data.AppearancePrefs
import dev.quietweather.data.Palette
import dev.quietweather.ui.theme.seedColorScheme
import dev.quietweather.ui.theme.paletteSeed
import dev.quietweather.ui.theme.withContrast
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal val LocalWidgetInk = staticCompositionLocalOf { ColorProvider(Color.Black) }
internal val LocalWidgetFill = staticCompositionLocalOf { ColorProvider(Color.White) }

@Composable
internal fun WidgetTheme(night: Boolean, wallpaperTone: Int, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val contrast = AppearancePrefs.settings(context).value.contrast
    val (colors, fill) = remember(context, wallpaperTone, night, contrast) {
        val scheme = if (Build.VERSION.SDK_INT >= 31) {
            if (night) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            seedColorScheme(paletteSeed(Palette.SKY), night)
        }
        val tuned = scheme.withContrast(contrast)
        androidx.glance.material3.ColorProviders(tuned) to ColorProvider(tuned.surfaceContainerHigh)
    }
    GlanceTheme(colors) {
        CompositionLocalProvider(LocalWidgetFill provides fill, content = content)
    }
}

private enum class Art { ROUND, STADIUM, SUN_ARC, MOON, RING }

private data class MaskKey(
    val shape: Any,
    val width: Int,
    val height: Int,
    val density: Float,
    val end: Int = 0,
)

private val masks = object : LruCache<MaskKey, Bitmap>(3 * 1024 * 1024) {
    override fun sizeOf(key: MaskKey, value: Bitmap) = value.allocationByteCount

    override fun create(key: MaskKey): Bitmap {
        // Launchers can drop ALPHA_8 images when applying a RemoteViews tint.
        val bitmap = Bitmap.createBitmap(key.width, key.height, Bitmap.Config.ARGB_8888)
        val width = key.width.toFloat()
        val height = key.height.toFloat()
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        val polygon = when (val shape = key.shape) {
            is RoundedPolygon -> shape
            Art.ROUND -> RoundedPolygon.rectangle(width, height, CornerRounding(minOf(28f * key.density, height / 2, width / 2)))
            Art.STADIUM -> RoundedPolygon.pill(width, height)
            else -> null
        }
        if (polygon != null) {
            val (left, top, right, bottom) = polygon.calculateBounds(approximate = false)
            val path = polygon.toPath()
            path.transform(Matrix().apply {
                setRectToRect(RectF(left, top, right, bottom), RectF(0f, 0f, width, height), Matrix.ScaleToFit.FILL)
            })
            canvas.drawPath(path, paint)
            return bitmap
        }

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        when (key.shape) {
            Art.SUN_ARC, Art.MOON -> drawSunArc(canvas, paint, key)
            Art.RING -> {
                paint.strokeWidth = width * 0.073f
                val inset = paint.strokeWidth / 2 + 0.5f
                canvas.drawOval(inset, inset, width - inset, height - inset, paint)
            }
        }
        return bitmap
    }
}

private fun drawSunArc(canvas: Canvas, paint: Paint, key: MaskKey) {
    val width = key.width.toFloat()
    val height = key.height.toFloat()
    val night = key.shape == Art.MOON
    val radius = minOf(height * 0.135f, width * 0.10f, 7f * key.density)
    val halo = radius * 1.4f
    val inset = halo + key.density
    val horizon = height - radius * 2.2f
    val dome = RectF(inset, inset, width - inset, 2 * horizon - inset)
    val sweep = maxOf(0, key.end) * 1.8f

    paint.strokeWidth = key.density
    paint.alpha = 82
    canvas.drawLine(inset, horizon, width - inset, horizon, paint)
    paint.strokeWidth = minOf(2.5f * key.density, radius * 0.6f)
    paint.alpha = if (night) 73 else 113
    canvas.drawArc(dome, 180f + sweep, 180f - sweep, false, paint)
    if (sweep > 0f) {
        paint.alpha = 225
        canvas.drawArc(dome, 180f, sweep, false, paint)
    }

    paint.style = Paint.Style.FILL
    if (key.end >= 0) {
        val angle = (180f + sweep) * PI / 180
        val x = dome.centerX() + dome.width() / 2 * cos(angle).toFloat()
        val y = dome.centerY() + dome.height() / 2 * sin(angle).toFloat()
        paint.alpha = 56
        canvas.drawCircle(x, y, halo, paint)
        paint.alpha = 255
        canvas.drawCircle(x, y, radius, paint)
    } else if (night) {
        val x = dome.centerX()
        val y = horizon + radius
        val moon = Path().apply {
            moveTo(x, y - radius)
            cubicTo(x - 1.8f * radius, y - radius, x - 1.25f * radius, y + 1.6f * radius,
                x + 0.65f * radius, y + 0.74f * radius)
            cubicTo(x + radius, y + 0.60f * radius, x + 1.14f * radius, y + 0.32f * radius,
                x + radius, y + 0.09f * radius)
            cubicTo(x + 0.03f * radius, y + 0.53f * radius, x - 0.35f * radius, y - 0.42f * radius,
                x, y - radius)
            close()
        }
        paint.alpha = 245
        canvas.drawPath(moon, paint)
    }
}

@Composable
internal fun PanelMask(width: Dp, height: Dp, stadium: Boolean, tint: ColorProvider, alpha: Float) {
    Mask(if (stadium) Art.STADIUM else Art.ROUND, width, height, tint, GlanceModifier.fillMaxSize(), alpha)
}

@Composable
internal fun ShapeMask(polygon: RoundedPolygon, width: Dp, height: Dp, tint: ColorProvider, alpha: Float = 1f) =
    Mask(polygon, width, height, tint, GlanceModifier.size(width, height), alpha)

@Composable
internal fun SunArc(width: Dp, height: Dp, progress: Float?, night: Boolean) {
    Mask(if (night) Art.MOON else Art.SUN_ARC, width, height, LocalWidgetInk.current,
        GlanceModifier.size(width, height), end = progress?.let { (it * 100).roundToInt() } ?: -1)
}

@Composable
internal fun Ring(side: Dp, tone: ColorProvider) =
    Mask(Art.RING, side, side, tone, GlanceModifier.size(side))

@Composable
private fun Mask(
    shape: Any, width: Dp, height: Dp, tint: ColorProvider, modifier: GlanceModifier,
    alpha: Float = 1f, end: Int = 0,
) {
    val density = LocalContext.current.resources.displayMetrics.density
    val image = remember(shape, width, height, density, end) {
        // Panel interiors are flat; only the outside edges need pixels.
        val scale = minOf(density, 256f / maxOf(width.value, height.value))
        val key = MaskKey(shape, (width.value * scale).roundToInt().coerceAtLeast(1),
            (height.value * scale).roundToInt().coerceAtLeast(1), scale, end)
        ImageProvider(checkNotNull(masks.get(key)))
    }
    Image(image, null, alpha, modifier, ContentScale.FillBounds, ColorFilter.tint(tint))
}

@Composable
internal fun WidgetText(
    text: String,
    fontSize: Int,
    modifier: GlanceModifier = GlanceModifier,
    bold: Boolean = false,
    lines: Int = 1,
    color: ColorProvider = LocalWidgetInk.current,
    align: TextAlign = TextAlign.Start,
    fit: Dp? = null,
    compact: Boolean = false,
) {
    val display = LocalContext.current.resources.displayMetrics
    val targetPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSize.toFloat(), display)
    val size = remember(text, bold, fit, compact, display.density, targetPx) {
        val limit = if (compact) minOf(targetPx, fontSize * display.density * 1.24f) else targetPx
        val fittedPx = if (fit == null) limit else {
            val paint = Paint().apply {
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                textSize = limit
            }
            val textWidth = paint.measureText(text)
            if (textWidth > 0) minOf(limit, limit * fit.value * display.density / textWidth) else limit
        }
        if (Build.VERSION.SDK_INT >= 34) {
            TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, fittedPx, display)
        } else {
            fittedPx * fontSize / targetPx
        }
    }
    if (bold && fontSize >= 24) {
        val context = LocalContext.current
        val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, display)
        val numberWidth = remember(text, px, display.density, fit) {
            val paint = Paint().apply {
                typeface = Typeface.DEFAULT_BOLD
                textSize = px
            }
            val width = (paint.measureText(text) / display.density + 2f).dp
            if (fit == null) width else minOf(width, fit)
        }
        val numberSize = px / display.density
        val argb = color.getColor(context).toArgb()
        val number = remember(context, text, numberSize, argb) {
            RemoteViews(context.packageName, R.layout.widget_number).apply {
                setTextViewText(R.id.widget_number, text)
                setTextViewTextSize(R.id.widget_number, TypedValue.COMPLEX_UNIT_DIP, numberSize)
                setTextColor(R.id.widget_number, argb)
            }
        }
        AndroidRemoteViews(number, modifier.size(numberWidth, (numberSize * 1.14f).dp))
    } else {
        Text(text, modifier, TextStyle(color = color, fontSize = size.sp,
            fontWeight = if (bold) FontWeight.Bold else null, textAlign = align), maxLines = lines)
    }
}
