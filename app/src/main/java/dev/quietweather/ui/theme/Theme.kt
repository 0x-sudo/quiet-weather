package dev.quietweather.ui.theme

import android.app.UiModeManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quietweather.data.AppSettings
import dev.quietweather.data.AppearancePrefs
import dev.quietweather.data.ColorfulAccents
import dev.quietweather.data.ColorSource
import dev.quietweather.data.Palette
import dev.quietweather.data.ThemeMode
import dev.quietweather.model.Condition

private val motion = MotionScheme.expressive()
private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val LocalWeatherAnimations = staticCompositionLocalOf<Boolean?> { null }

@Composable
internal fun weatherAnimationsEnabled(): Boolean = LocalWeatherAnimations.current
    ?: ((rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f)

@Composable
fun QuietWeatherTheme(
    settings: AppSettings,
    condition: Condition? = null,
    isDay: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val appearance by remember(context) { AppearancePrefs.settings(context) }.collectAsStateWithLifecycle()
    val dark = isAppInDarkTheme(settings)
    val animate = settings.animations && weatherAnimationsEnabled()
    val weatherSeed = condition?.let { weatherSeed(it, isDay) }

    val systemContrast = rememberSystemContrast()
    val dynamicSource = settings.colorSource == ColorSource.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val scheme = if (dynamicSource) {
        val configuration = LocalConfiguration.current
        val dynamic = remember(context, configuration, dark, systemContrast) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        val accentSeed = weatherSeed ?: paletteSeed(Palette.SKY)
        remember(dynamic, dark, appearance.colorfulAccents, accentSeed, systemContrast) {
            val useWeatherAccents = when (appearance.colorfulAccents) {
                ColorfulAccents.AUTO -> dynamic.primary.isLowChroma()
                ColorfulAccents.ON -> true
                ColorfulAccents.OFF -> false
            }
            if (useWeatherAccents) {
                val accents = seedColorScheme(accentSeed, dark)
                dynamic.withAccents(if (systemContrast == 0f) accents else accents.withContrast(appearance.contrast, systemContrast))
            } else dynamic
        }
    } else {
        val seed = weatherSeed.takeIf { settings.colorSource == ColorSource.WEATHER } ?: paletteSeed(settings.palette)
        remember(seed, dark) { seedColorScheme(seed, dark) }
    }

    val pureBlack = dark && settings.pureBlack
    val target = remember(scheme, pureBlack, appearance.contrast, systemContrast, dynamicSource) {
        val base = if (pureBlack) scheme.withPureBlack() else scheme
        // Android's dynamic roles already include system contrast. Only custom roles need the shift.
        if (dynamicSource && systemContrast != 0f) base else base.withContrast(appearance.contrast, systemContrast)
    }
    // Switch light/dark as a unit so text never fades through its background color.
    val colorScheme = if (animate) key(dark) { animatedColorScheme(target) } else target

    val window = LocalActivity.current?.window
    if (window != null) {
        SideEffect(window, dark) {
            with(WindowCompat.getInsetsController(window, window.decorView)) {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(LocalWeatherAnimations provides animate) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = motion,
            shapes = shapes,
            typography = rememberWeatherTypography(
                appearance.fontWeightAdjust, appearance.fontWidth, appearance.fontRoundness,
            ),
            content = content,
        )
    }
}

@Composable
private fun rememberSystemContrast(): Float {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return 0f
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(UiModeManager::class.java) } ?: return 0f
    var contrast by remember(manager) { mutableFloatStateOf(manager.contrast) }
    DisposableEffect(manager, context) {
        val listener = UiModeManager.ContrastChangeListener { contrast = it }
        manager.addContrastChangeListener(context.mainExecutor, listener)
        contrast = manager.contrast
        onDispose { manager.removeContrastChangeListener(listener) }
    }
    return contrast
}

/** Seed color for a condition. */
fun weatherSeed(condition: Condition, isDay: Boolean): Color = when (condition) {
    Condition.CLEAR, Condition.MAINLY_CLEAR -> if (isDay) Color(0xFFF6B637) else Color(0xFF5B6CC9)
    Condition.PARTLY_CLOUDY -> Color(0xFF6F9FD8)
    Condition.OVERCAST, Condition.UNKNOWN -> Color(0xFF8796A8)
    Condition.FOG -> Color(0xFF9AA3A8)
    Condition.DRIZZLE, Condition.FREEZING_DRIZZLE, Condition.RAIN, Condition.FREEZING_RAIN,
    Condition.RAIN_SHOWERS -> Color(0xFF3F7FBF)
    Condition.HEAVY_RAIN -> Color(0xFF2F5F9F)
    Condition.SNOW, Condition.HEAVY_SNOW, Condition.SNOW_GRAINS,
    Condition.SNOW_SHOWERS -> Color(0xFF9FC3E6)
    Condition.THUNDERSTORM -> Color(0xFF7A4FB8)
    Condition.THUNDERSTORM_HAIL -> Color(0xFF6B5B95)
}

/** Seed color for a preset palette (for swatches in Settings). */
fun paletteSeed(palette: Palette): Color = when (palette) {
    Palette.SKY -> Color(0xFF3F7FBF)
    Palette.SUNSET -> Color(0xFFC56552)
    Palette.FOREST -> Color(0xFF527D62)
    Palette.LAVENDER -> Color(0xFF8770B2)
    Palette.SAND -> Color(0xFFAA8352)
    Palette.MONO -> Color(0xFF707070)
}

/** True when the resolved theme is dark (for radar basemap choice etc.). */
@Composable
fun isAppInDarkTheme(settings: AppSettings): Boolean = when (settings.themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
private fun animatedColorScheme(target: ColorScheme): ColorScheme {
    val progress = remember { Animatable(1f) }
    var start by remember { mutableStateOf(target) }
    var end by remember { mutableStateOf(target) }

    LaunchedEffect(target) {
        if (end !== target) {
            val current = start.blend(end, progress.value)
            progress.snapTo(0f)
            start = current
            end = target
            progress.animateTo(1f, motion.defaultEffectsSpec())
        }
    }

    return start.blend(end, progress.value)
}
