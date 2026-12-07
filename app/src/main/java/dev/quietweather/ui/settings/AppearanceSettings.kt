package dev.quietweather.ui.settings

import android.app.UiModeManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import dev.quietweather.R
import dev.quietweather.data.AppearanceContrast
import dev.quietweather.data.AppearanceSettings
import dev.quietweather.data.ColorSource
import dev.quietweather.data.ColorfulAccents
import dev.quietweather.data.Palette
import dev.quietweather.data.ThemeMode
import dev.quietweather.model.Condition
import dev.quietweather.model.TempUnit
import dev.quietweather.ui.components.ConditionIcon
import dev.quietweather.ui.components.HeroBackdrop
import dev.quietweather.ui.components.conditionLabel
import dev.quietweather.ui.theme.numeric
import dev.quietweather.ui.theme.paletteSeed
import dev.quietweather.ui.theme.seedColorScheme
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import kotlin.math.roundToInt

private val tone = ManagementTone.PRIMARY
private val accents = listOf(
    Choice(ColorfulAccents.AUTO, R.string.settings_auto),
    Choice(ColorfulAccents.ON, R.string.settings_on),
    Choice(ColorfulAccents.OFF, R.string.settings_off),
)
private val contrasts = listOf(
    Choice(AppearanceContrast.STANDARD, R.string.settings_standard),
    Choice(AppearanceContrast.MEDIUM, R.string.settings_medium),
    Choice(AppearanceContrast.HIGH, R.string.settings_high),
)
private val fonts = listOf(
    Choice(Triple(0, 100, 100), R.string.settings_default),
    Choice(Triple(35, 103, 100), R.string.settings_rounded),
    Choice(Triple(0, 115, 35), R.string.settings_wide),
    Choice(Triple(0, 90, 25), R.string.settings_compact),
)

internal fun SettingsControls.appearancePage(): List<SettingGroup> {
    val dynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val source = if (!dynamic && settings.colorSource == ColorSource.DYNAMIC) ColorSource.PRESET else settings.colorSource
    val mode = SettingRow(
        R.string.settings_theme, R.drawable.ic_sunrise, "night day system dark mode light mode",
        terms = themeChoices.map { it.label },
    ) { position ->
        SettingsControl(R.string.settings_theme, R.drawable.ic_sunrise, tone, position) {
            ThemeModeCards(settings.themeMode, source, settings.palette) { mode ->
                if (mode != settings.themeMode) {
                    feedback.tick()
                    actions.update { it.copy(themeMode = mode) }
                }
            }
        }
    }
    val amoled = SettingRow(R.string.settings_pure_black, R.drawable.ic_moon, "amoled oled pitch black") { position ->
        SettingsSwitchRow(
            R.string.settings_pure_black, R.drawable.ic_moon, tone, position, settings.pureBlack,
        ) { enabled ->
            feedback.toggle(enabled)
            actions.update { it.copy(pureBlack = enabled) }
        }
    }
    val palette = SettingRow(R.string.settings_palette, R.drawable.ic_palette, "colour swatches monochrome",
        terms = paletteChoices.map { it.second },
    ) { position ->
        val enabled = source == ColorSource.PRESET
        val detail = if (enabled) paletteChoices.first { it.first == settings.palette }.second else R.string.settings_palette_summary
        SettingsControl(
            R.string.settings_palette, R.drawable.ic_palette, tone, position,
            stringResource(detail),
        ) {
            PalettePicker(settings.palette, enabled) {
                if (it != settings.palette) {
                    feedback.tick()
                    actions.update { current -> current.copy(palette = it) }
                }
            }
        }
    }
    val colorful = SettingRow(R.string.settings_colorful, R.drawable.ic_sunrise, "colourful vibrant accent wallpaper monochrome") { position ->
        val enabled = source == ColorSource.DYNAMIC
        SettingsControl(
            R.string.settings_colorful, R.drawable.ic_sunrise, tone, position,
            if (enabled) null else stringResource(R.string.settings_colorful_disabled),
        ) {
            ConnectedChoices(appearance.colorfulAccents, accents, enabled) { level ->
                feedback.tick()
                actions.appearance { it.copy(colorfulAccents = level) }
            }
        }
    }
    val contrast = SettingRow(R.string.settings_contrast, R.drawable.ic_visibility, "accessibility text legibility") { position ->
        val systemContrast = systemContrast()
        SettingsControl(
            R.string.settings_contrast, R.drawable.ic_visibility, tone, position,
            if (systemContrast != 0f) stringResource(R.string.settings_contrast_system) else null,
        ) {
            ConnectedChoices(appearance.contrast, contrasts) { level ->
                feedback.tick()
                actions.appearance { it.copy(contrast = level) }
            }
        }
    }
    return listOf(
        SettingGroup(null, listOf(
            SettingRow(
                R.string.settings_live_preview, R.drawable.ic_sunrise, "reset defaults try sample",
                terms = listOf(R.string.settings_reset_appearance),
            ) {
                AppearancePreview(
                    settings.units.temp,
                    settings.withAppearance(defaultAppearance) != settings || appearance != AppearanceSettings(),
                    actions::resetAppearance,
                )
            },
        )),
        SettingGroup(R.string.settings_display, listOfNotNull(mode, amoled.takeUnless { settings.themeMode == ThemeMode.LIGHT })),
        SettingGroup(R.string.settings_colors, listOf(
            choiceRow(
                R.string.settings_color_source, R.drawable.ic_palette, tone, "colour wallpaper material you monet",
                source, colorChoices.filter { dynamic || it.value != ColorSource.DYNAMIC },
            ) { value -> actions.update { it.copy(colorSource = value) } },
            palette, colorful, contrast,
        )),
        SettingGroup(R.string.settings_typography, listOf(
            SettingRow(R.string.settings_font_preview, R.drawable.ic_visibility, "type typography lettering editable sample") { position ->
                FontPreview(position)
            },
            choiceRow(
                R.string.settings_font_presets, null, tone, "font styles typography typeface",
                Triple(appearance.fontWeightAdjust, appearance.fontWidth, appearance.fontRoundness), fonts,
                glyph = SettingsGlyph.WEIGHT,
            ) { (weight, width, roundness) ->
                actions.appearance { it.copy(fontWeightAdjust = weight, fontWidth = width, fontRoundness = roundness) }
            },
            fontSlider(
                R.string.settings_font_weight, SettingsGlyph.WEIGHT, appearance.fontWeightAdjust,
                -100f..200f, "bold thickness grade", ::weightLabel,
            ) { value ->
                copy(fontWeightAdjust = value)
            },
            fontSlider(
                R.string.settings_font_width, SettingsGlyph.WIDTH, appearance.fontWidth, 90f..115f, "wide narrow condensed",
                { stringResource(R.string.settings_font_width_value, it) },
            ) { value ->
                copy(fontWidth = value)
            },
            fontSlider(
                R.string.settings_font_roundness, SettingsGlyph.ROUNDNESS, appearance.fontRoundness, 0f..100f, "rounded corners",
                { stringResource(R.string.settings_font_roundness_value, it) },
            ) { value ->
                copy(fontRoundness = value)
            },
        )),
        SettingGroup(R.string.settings_motion, listOf(
            SettingRow(R.string.settings_animations, R.drawable.ic_play, "motion reduce effects transition") { position ->
                SettingsSwitchRow(
                    R.string.settings_animations, R.drawable.ic_play, tone, position, settings.animations,
                ) { enabled ->
                    feedback.toggle(enabled)
                    actions.update { it.copy(animations = enabled) }
                }
            },
        )),
    )
}

private fun SettingsControls.fontSlider(
    @StringRes title: Int,
    glyph: SettingsGlyph,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    keywords: String,
    label: @Composable (Int) -> String,
    change: AppearanceSettings.(Int) -> AppearanceSettings,
) = SettingRow(title, null, "font typography $keywords", glyph = glyph) { position ->
    val description = label(value)
    SettingsControl(title, null, tone, position, description, glyph) {
        SettingsSlider(title, value.toFloat(), range, { next ->
            actions.appearance(updateWidgetsNow = false) { it.change(next.roundToInt()) }
        }, valueLabel = description) {
            feedback.tick()
            actions.updateWidgets()
        }
    }
}

@Composable
private fun weightLabel(adjustment: Int): String = when {
    adjustment < 0 -> stringResource(R.string.settings_font_weight_lighter, adjustment)
    adjustment == 0 -> stringResource(R.string.settings_font_weight_regular)
    adjustment < 100 -> stringResource(R.string.settings_font_weight_heavier, adjustment)
    else -> stringResource(R.string.settings_font_weight_bold, adjustment)
}

@Composable
private fun systemContrast(): Float {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return 0f
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(UiModeManager::class.java) } ?: return 0f
    var contrast by remember(manager) { mutableFloatStateOf(manager.contrast) }
    DisposableEffect(manager, context) {
        val listener = UiModeManager.ContrastChangeListener { contrast = it }
        manager.addContrastChangeListener(context.mainExecutor, listener)
        onDispose { manager.removeContrastChangeListener(listener) }
    }
    return contrast
}

@Composable
private fun FontPreview(position: RowPosition) {
    val example = stringResource(R.string.settings_font_example)
    val sample = rememberTextFieldState(example)
    SettingsControl(R.string.settings_font_preview, R.drawable.ic_visibility, tone, position) {
        OutlinedTextField(
            state = sample,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.settings_edit_sample)) },
            textStyle = MaterialTheme.typography.headlineLargeEmphasized,
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
            shape = RoundedCornerShape(16.dp),
        )
    }
}

@Composable
private fun AppearancePreview(tempUnit: TempUnit, canReset: Boolean, onReset: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val condition = Condition.PARTLY_CLOUDY
    fun degrees(celsius: Int) = if (tempUnit == TempUnit.F) (celsius * 1.8 + 32).roundToInt() else celsius
    Surface(shape = RoundedCornerShape(28.dp), color = colors.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Surface(shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 8.dp, bottomEnd = 8.dp),
                color = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_live_preview), style = type.labelLargeEmphasized)
                        Text(stringResource(R.string.settings_degrees, degrees(22)), style = type.displaySmallEmphasized.numeric())
                        Text(stringResource(conditionLabel(condition)), style = type.titleMediumEmphasized)
                    }
                    Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                        HeroBackdrop(condition, true, colors.secondaryContainer, Modifier.matchParentSize(), animate = false)
                        ConditionIcon(condition, true, Modifier.size(44.dp), tint = colors.onSecondaryContainer)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf(
                    Triple(R.string.settings_preview_now, condition, 22),
                    Triple(R.string.settings_preview_hour, Condition.CLEAR, 23),
                    Triple(R.string.settings_preview_two_hours, Condition.CLEAR, 24),
                ).forEachIndexed { index, (time, sky, celsius) ->
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        color = when (index) {
                            0 -> colors.secondaryContainer
                            1 -> colors.tertiaryContainer
                            else -> colors.surfaceContainerHigh
                        },
                    ) {
                        Column(
                            Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(stringResource(time), style = type.labelMedium)
                            ConditionIcon(sky, true, Modifier.size(20.dp), tint = colors.primary)
                            Text(stringResource(R.string.settings_degrees, degrees(celsius)), style = type.titleSmall.numeric())
                        }
                    }
                }
            }
            TextButton(onReset, enabled = canReset, modifier = Modifier.align(Alignment.End)) {
                ManagementIcon(R.drawable.ic_refresh, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.settings_reset_appearance), Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun ThemeModeCards(selected: ThemeMode, source: ColorSource, palette: Palette, select: (ThemeMode) -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val colors = MaterialTheme.colorScheme
    val seed = if (source == ColorSource.WEATHER) colors.primary else paletteSeed(palette)
    val (light, dark) = remember(source, seed, context, configuration) {
        if (source == ColorSource.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dynamicLightColorScheme(context) to dynamicDarkColorScheme(context)
        } else {
            seedColorScheme(seed, dark = false) to seedColorScheme(seed, dark = true)
        }
    }
    val type = MaterialTheme.typography.labelLargeEmphasized
    val measurer = rememberTextMeasurer()
    val titles = themeChoices.map { it.value to stringResource(it.label) }
    val minimum = with(LocalDensity.current) {
        titles.maxOf { (_, label) -> measurer.measure(label, style = type).size.width }.toDp() + 32.dp
    }
    BoxWithConstraints {
        val inline = maxWidth >= (minimum * 3 + 16.dp).coerceAtLeast(242.dp)
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = if (inline) 3 else 1,
        ) {
            titles.forEach { (value, label) ->
                val checked = value == selected
                val shape = RoundedCornerShape(if (checked) 20.dp else 12.dp)
                Column(
                    Modifier.weight(1f).clip(shape)
                        .background(if (checked) colors.secondaryContainer else colors.surfaceContainerHighest)
                        .selectable(checked, role = Role.RadioButton, onClick = { select(value) })
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Canvas(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(8.dp))) {
                        if (value == ThemeMode.SYSTEM) {
                            clipRect(right = size.width / 2f) { drawThemeCard(light) }
                            clipRect(left = size.width / 2f) { drawThemeCard(dark) }
                        } else drawThemeCard(if (value == ThemeMode.LIGHT) light else dark)
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(label, style = type, color = if (checked) colors.onSecondaryContainer else colors.onSurface)
                        if (checked) ManagementIcon(R.drawable.ic_check, modifier = Modifier.padding(start = 2.dp).size(14.dp))
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawThemeCard(colors: ColorScheme) {
    drawRect(colors.surface)
    drawRoundRect(colors.primary, Offset(size.width * 0.15f, size.height * 0.18f),
        Size(size.width * 0.45f, size.height * 0.10f), CornerRadius(8f))
    drawRoundRect(colors.primaryContainer, Offset(size.width * 0.13f, size.height * 0.38f),
        Size(size.width * 0.74f, size.height * 0.38f), CornerRadius(12f))
    drawCircle(colors.tertiary, size.height * 0.10f, Offset(size.width * 0.68f, size.height * 0.57f))
    drawRoundRect(colors.onPrimaryContainer, Offset(size.width * 0.23f, size.height * 0.53f),
        Size(size.width * 0.23f, size.height * 0.08f), CornerRadius(8f))
}

@Composable
private fun PalettePicker(selected: Palette, enabled: Boolean, onSelect: (Palette) -> Unit) {
    BoxWithConstraints {
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            maxItemsInEachRow = if (maxWidth < 308.dp) 3 else 6,
        ) {
            paletteChoices.forEachIndexed { index, (palette, name) ->
                val morph = remember(palette) {
                    val shape = when (index % 3) {
                        0 -> MaterialShapes.Cookie6Sided
                        1 -> MaterialShapes.Clover4Leaf
                        else -> MaterialShapes.Cookie4Sided
                    }
                    Morph(shape, MaterialShapes.Flower)
                }
                val checked = palette == selected
                val label = stringResource(name)
                val seed = paletteSeed(palette)
                val target = if (checked) 1f else 0f
                val progress = if (weatherAnimationsEnabled()) {
                    animateFloatAsState(target, MaterialTheme.motionScheme.fastSpatialSpec(), label = "Palette shape")
                } else null
                val path = remember { android.graphics.Path() }
                Box(
                    Modifier.size(48.dp).alpha(if (enabled) 1f else 0.38f).clip(CircleShape)
                        .selectable(checked, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(palette) })
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(40.dp)) {
                        val shape = morph.toPath((progress?.value ?: target).coerceIn(0f, 1f), path).asComposePath()
                        scale(size.width, size.height, pivot = Offset.Zero) { drawPath(shape, seed) }
                    }
                    if (checked) {
                        Icon(
                            painterResource(R.drawable.ic_check), null, Modifier.size(20.dp),
                            tint = if (seed.luminance() > 0.179f) Color.Black else Color.White,
                        )
                    }
                }
            }
        }
    }
}
