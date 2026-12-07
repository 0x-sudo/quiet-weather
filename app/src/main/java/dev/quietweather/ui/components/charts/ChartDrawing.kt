package dev.quietweather.ui.components.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import dev.quietweather.R
import dev.quietweather.model.Fmt
import dev.quietweather.model.UnitPrefs
import dev.quietweather.ui.components.LocalChartAnimationsEnabled
import kotlinx.coroutines.delay

internal const val MINUTE_MILLIS = 60_000L
internal const val HOUR_MILLIS = 60 * MINUTE_MILLIS

@Composable
internal fun chartTemperature(celsius: Double, units: UnitPrefs, withUnit: Boolean = false): String {
    if (!celsius.isFinite()) return stringResource(if (withUnit) R.string.chart_unavailable else R.string.chart_missing_value)
    val locales = LocalConfiguration.current.locales
    return remember(celsius, units.temp, withUnit, locales) { Fmt.temp(celsius, units, withUnit) }
}

@Composable
internal fun rememberChartNow(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(MINUTE_MILLIS - System.currentTimeMillis().mod(MINUTE_MILLIS))
        value = System.currentTimeMillis()
    }
}

@Composable
internal fun rememberBarProgress(): State<Float> {
    val enabled = LocalChartAnimationsEnabled.current
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val progress = remember(enabled) { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(progress) {
        if (enabled) progress.animateTo(1f, spec)
    }
    return progress.asState()
}

/** Monotone Hermite interpolation for equally spaced points, with no overshoot at a turn or plateau. */
internal fun monotonePath(points: List<Offset>): Path {
    val changes = points.zipWithNext { left, right -> right.y - left.y }
    val tangents = FloatArray(points.size)
    tangents[0] = changes.first()
    tangents[tangents.lastIndex] = changes.last()
    for (index in 1 until tangents.lastIndex) {
        val left = changes[index - 1]
        val right = changes[index]
        if ((left > 0f && right > 0f) || (left < 0f && right < 0f)) {
            tangents[index] = 2 * left * right / (left + right)
        }
    }

    return Path().apply {
        moveTo(points.first().x, points.first().y)
        changes.indices.forEach { index ->
            val left = points[index]
            val right = points[index + 1]
            val third = (right.x - left.x) / 3
            cubicTo(
                left.x + third, left.y + tangents[index] / 3,
                right.x - third, right.y - tangents[index + 1] / 3,
                right.x, right.y,
            )
        }
    }
}
