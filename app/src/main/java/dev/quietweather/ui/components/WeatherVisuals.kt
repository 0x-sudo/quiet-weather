package dev.quietweather.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.res.painterResource
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.MutableCubic
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.TransformResult
import androidx.graphics.shapes.toPath
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.quietweather.R
import dev.quietweather.model.Condition
import dev.quietweather.ui.theme.rememberWeatherColors
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import kotlin.math.roundToInt

@DrawableRes
fun conditionIcon(condition: Condition, isDay: Boolean): Int = when (condition) {
    Condition.CLEAR -> if (isDay) R.drawable.wx_clear_day else R.drawable.wx_clear_night
    Condition.MAINLY_CLEAR, Condition.PARTLY_CLOUDY ->
        if (isDay) R.drawable.wx_partly_cloudy_day else R.drawable.wx_partly_cloudy_night
    Condition.OVERCAST -> R.drawable.wx_cloudy
    Condition.FOG -> R.drawable.wx_fog
    Condition.DRIZZLE -> R.drawable.wx_drizzle
    Condition.FREEZING_DRIZZLE, Condition.FREEZING_RAIN -> R.drawable.wx_freezing_rain
    Condition.RAIN -> R.drawable.wx_rain
    Condition.HEAVY_RAIN -> R.drawable.wx_heavy_rain
    Condition.SNOW -> R.drawable.wx_snow
    Condition.HEAVY_SNOW -> R.drawable.wx_heavy_snow
    Condition.SNOW_GRAINS -> R.drawable.wx_sleet
    Condition.RAIN_SHOWERS -> if (isDay) R.drawable.wx_showers_day else R.drawable.wx_showers_night
    Condition.SNOW_SHOWERS -> R.drawable.wx_snow_showers
    Condition.THUNDERSTORM -> R.drawable.wx_thunder
    Condition.THUNDERSTORM_HAIL -> R.drawable.wx_hail
    Condition.UNKNOWN -> R.drawable.wx_unknown
}

@DrawableRes
fun conditionIconAccent(condition: Condition, isDay: Boolean): Int? =
    when (conditionIcon(condition, isDay)) {
        R.drawable.wx_clear_day -> R.drawable.wx_clear_day_accent
        R.drawable.wx_clear_night -> R.drawable.wx_clear_night_accent
        R.drawable.wx_partly_cloudy_day -> R.drawable.wx_partly_cloudy_day_accent
        R.drawable.wx_partly_cloudy_night -> R.drawable.wx_partly_cloudy_night_accent
        R.drawable.wx_cloudy -> R.drawable.wx_cloudy_accent
        R.drawable.wx_fog -> R.drawable.wx_fog_accent
        R.drawable.wx_drizzle -> R.drawable.wx_drizzle_accent
        R.drawable.wx_freezing_rain -> R.drawable.wx_freezing_rain_accent
        R.drawable.wx_rain -> R.drawable.wx_rain_accent
        R.drawable.wx_heavy_rain -> R.drawable.wx_heavy_rain_accent
        R.drawable.wx_snow -> R.drawable.wx_snow_accent
        R.drawable.wx_heavy_snow -> R.drawable.wx_heavy_snow_accent
        R.drawable.wx_sleet -> R.drawable.wx_sleet_accent
        R.drawable.wx_showers_day -> R.drawable.wx_showers_day_accent
        R.drawable.wx_showers_night -> R.drawable.wx_showers_night_accent
        R.drawable.wx_snow_showers -> R.drawable.wx_snow_showers_accent
        R.drawable.wx_thunder -> R.drawable.wx_thunder_accent
        R.drawable.wx_hail -> R.drawable.wx_hail_accent
        R.drawable.wx_unknown -> R.drawable.wx_unknown_accent
        else -> null
    }

/** String resource with the plain-language condition label. */
@StringRes
fun conditionLabel(condition: Condition): Int = when (condition) {
    Condition.CLEAR -> R.string.condition_clear
    Condition.MAINLY_CLEAR -> R.string.condition_mainly_clear
    Condition.PARTLY_CLOUDY -> R.string.condition_partly_cloudy
    Condition.OVERCAST -> R.string.condition_overcast
    Condition.FOG -> R.string.condition_fog
    Condition.DRIZZLE -> R.string.condition_drizzle
    Condition.FREEZING_DRIZZLE -> R.string.condition_freezing_drizzle
    Condition.RAIN -> R.string.condition_rain
    Condition.HEAVY_RAIN -> R.string.condition_heavy_rain
    Condition.FREEZING_RAIN -> R.string.condition_freezing_rain
    Condition.SNOW -> R.string.condition_snow
    Condition.HEAVY_SNOW -> R.string.condition_heavy_snow
    Condition.SNOW_GRAINS -> R.string.condition_snow_grains
    Condition.RAIN_SHOWERS -> R.string.condition_rain_showers
    Condition.SNOW_SHOWERS -> R.string.condition_snow_showers
    Condition.THUNDERSTORM -> R.string.condition_thunderstorm
    Condition.THUNDERSTORM_HAIL -> R.string.condition_thunderstorm_hail
    Condition.UNKNOWN -> R.string.condition_unknown
}

/** MD3E MaterialShapes polygon used for the hero backdrop of this condition. */
fun conditionShape(condition: Condition, isDay: Boolean): RoundedPolygon = when (condition) {
    Condition.CLEAR -> if (isDay) MaterialShapes.VerySunny else MaterialShapes.Cookie12Sided
    Condition.MAINLY_CLEAR -> if (isDay) MaterialShapes.Sunny else MaterialShapes.Cookie9Sided
    Condition.PARTLY_CLOUDY -> if (isDay) MaterialShapes.Puffy else MaterialShapes.Clover4Leaf
    Condition.OVERCAST -> MaterialShapes.Clover8Leaf
    Condition.FOG -> MaterialShapes.Pill
    Condition.DRIZZLE, Condition.FREEZING_DRIZZLE -> MaterialShapes.Cookie6Sided
    Condition.RAIN, Condition.FREEZING_RAIN -> MaterialShapes.Bun
    Condition.HEAVY_RAIN -> MaterialShapes.Cookie4Sided
    Condition.RAIN_SHOWERS -> MaterialShapes.Cookie7Sided
    Condition.SNOW, Condition.HEAVY_SNOW, Condition.SNOW_GRAINS,
    Condition.SNOW_SHOWERS -> MaterialShapes.Flower
    Condition.THUNDERSTORM -> MaterialShapes.SoftBurst
    Condition.THUNDERSTORM_HAIL -> MaterialShapes.SoftBoom
    Condition.UNKNOWN -> MaterialShapes.Oval
}

@Composable
fun ConditionIcon(
    condition: Condition,
    isDay: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    contentDescription: String? = null,
    accentTint: Color = MaterialTheme.colorScheme.tertiary,
) {
    Box(modifier, propagateMinConstraints = true) {
        conditionIconAccent(condition, isDay)?.let { accent ->
            Icon(
                painterResource(accent),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                tint = accentTint,
            )
        }
        Icon(painterResource(conditionIcon(condition, isDay)), contentDescription, tint = tint)
    }
}

/** Draws the current hero shape and morphs to the latest condition when motion is enabled. */
@Composable
fun HeroBackdrop(
    condition: Condition,
    isDay: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val polygon = conditionShape(condition, isDay)
    val target = remember(polygon) { HeroShape(polygon.centeredForRotation()) }
    val shouldAnimate = animate && weatherAnimationsEnabled()
    var visible by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    if (shouldAnimate) LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    val running = shouldAnimate && visible && resumed
    val motion = MaterialTheme.motionScheme
    val accent = rememberWeatherColors(condition, isDay).accent.copy(alpha = 0.18f)
    val latestTarget by rememberUpdatedState(target)
    var displayed by remember(running) { mutableStateOf(target) }
    var morph by remember(running) { mutableStateOf<Morph?>(null) }
    val progress = remember { Animatable(0f) }

    val angle = remember { Animatable(0f) }
    if (running) {
        LaunchedEffect(motion) {
            // Finish the current morph before starting the latest one, so rapid changes don't snap.
            snapshotFlow { latestTarget }.collect { next ->
                if (next.polygon != displayed.polygon) {
                    val nextMorph = Morph(displayed.polygon, next.polygon)
                    progress.snapTo(0f)
                    morph = nextMorph
                    progress.animateTo(1f, motion.slowSpatialSpec())
                    displayed = next
                    morph = null
                }
            }
        }
        LaunchedEffect(angle) {
            while (true) {
                val remaining = (40_000 * (1f - angle.value / 360f)).roundToInt()
                angle.animateTo(360f, tween(remaining, easing = LinearEasing))
                angle.snapTo(0f)
            }
        }
    }

    val morphPath = remember { Path() }
    val cubic = remember { MutableCubic() }

    val visibility = if (shouldAnimate) Modifier.onVisibilityChanged(minFractionVisible = 0f) { visible = it }
        else Modifier
    Canvas(modifier.then(visibility).graphicsLayer()) {
        val path = morph?.let {
            it.writePath(progress.value.coerceIn(0f, 1f), morphPath, cubic)
            morphPath
        } ?: (if (running) displayed else target).path
        val diameter = size.minDimension
        val rotation = if (shouldAnimate) angle.value else 0f
        withTransform({
            translate(center.x + diameter * 0.15f, center.y - diameter * 0.15f)
            rotate(22f - rotation, pivot = Offset.Zero)
            scale(diameter * 0.68f, diameter * 0.68f, pivot = Offset.Zero)
        }) {
            drawPath(path, accent)
        }
        withTransform({
            translate(center.x, center.y)
            rotate(rotation, pivot = Offset.Zero)
            scale(diameter * 0.9f, diameter * 0.9f, pivot = Offset.Zero)
        }) {
            drawPath(path, color)
        }
    }
}

private class HeroShape(val polygon: RoundedPolygon) {
    val path = polygon.toPath().asComposePath()
}

private fun RoundedPolygon.centeredForRotation(): RoundedPolygon {
    val bounds = calculateMaxBounds()
    val diameter = bounds[2] - bounds[0]
    val x = centerX
    val y = centerY
    return transformed { px, py -> TransformResult((px - x) / diameter, (py - y) / diameter) }
}

private fun Morph.writePath(progress: Float, path: Path, cubic: MutableCubic) {
    path.rewind()
    var first = true
    forEachCubic(progress, cubic) { segment ->
        if (first) {
            path.moveTo(segment.anchor0X, segment.anchor0Y)
            first = false
        }
        path.cubicTo(
            segment.control0X, segment.control0Y,
            segment.control1X, segment.control1Y,
            segment.anchor1X, segment.anchor1Y,
        )
    }
    path.close()
}
