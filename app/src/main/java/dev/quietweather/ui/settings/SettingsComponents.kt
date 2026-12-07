package dev.quietweather.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import dev.quietweather.R
import dev.quietweather.ui.theme.weatherAnimationsEnabled

@Composable
private fun settingsShape(position: RowPosition, interaction: MutableInteractionSource? = null): RoundedCornerShape {
    val pressed = interaction?.collectIsPressedAsState()?.value == true
    val target = if (pressed) 28.dp else 8.dp
    val seam = if (weatherAnimationsEnabled()) {
        animateDpAsState(target, MaterialTheme.motionScheme.fastSpatialSpec(), label = "Setting corners").value.coerceIn(8.dp, 28.dp)
    } else target
    val top = if (position.first) 28.dp else seam
    val bottom = if (position.last) 28.dp else seam
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
internal fun SettingsBadge(@DrawableRes icon: Int?, tone: ManagementTone, glyph: SettingsGlyph? = null) {
    val colors = MaterialTheme.colorScheme
    val (container, ink) = when (tone) {
        ManagementTone.PRIMARY -> colors.primaryContainer to colors.onPrimaryContainer
        ManagementTone.SECONDARY -> colors.secondaryContainer to colors.onSecondaryContainer
        ManagementTone.TERTIARY -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    Box(Modifier.size(40.dp).background(container, CircleShape), contentAlignment = Alignment.Center) {
        if (glyph != null) {
            SettingsGlyphIcon(glyph, ink, Modifier.size(22.dp))
        } else if (icon != null) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(icon), null, Modifier.size(22.dp), tint = ink,
            )
        }
    }
}

@Composable
private fun SettingsLabel(
    title: String,
    description: String?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            title, style = MaterialTheme.typography.titleMediumEmphasized,
            color = if (selected) colors.onSecondaryContainer else colors.onSurface,
        )
        if (description != null) {
            Text(
                description, style = MaterialTheme.typography.bodyMedium,
                color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun SettingsLink(
    title: String,
    @DrawableRes icon: Int?,
    tone: ManagementTone,
    position: RowPosition,
    description: String? = null,
    external: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    glyph: SettingsGlyph? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().clip(settingsShape(position, interaction))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val action = if (onClick == null) Modifier else Modifier.clickable(
            interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick,
        )
        Row(
            Modifier.weight(1f).then(action).heightIn(min = if (description == null) 56.dp else 72.dp)
                .padding(start = 12.dp, end = if (trailing == null) 16.dp else 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsBadge(icon, tone, glyph)
            SettingsLabel(title, description, Modifier.weight(1f))
            if (onClick != null) {
                val angle = when {
                    !external -> 180f
                    LocalLayoutDirection.current == LayoutDirection.Ltr -> 135f
                    else -> -135f
                }
                ManagementIcon(
                    R.drawable.ic_back,
                    modifier = Modifier.size(18.dp).rotate(angle),
                )
            }
        }
        if (trailing != null) Box(Modifier.padding(end = 12.dp)) { trailing() }
    }
}

@Composable
internal fun SettingsSwitch(
    checked: Boolean,
    onChange: ((Boolean) -> Unit)? = null,
    label: String? = null,
) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        modifier = if (label == null) Modifier else Modifier.semantics { contentDescription = label },
        thumbContent = {
            ManagementIcon(
                if (checked) R.drawable.ic_check else R.drawable.ic_close,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
    )
}

@Composable
internal fun SettingsSwitchRow(
    @StringRes title: Int,
    @DrawableRes icon: Int,
    tone: ManagementTone,
    position: RowPosition,
    checked: Boolean,
    description: String? = null,
    emphasized: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val highlighted = emphasized && checked
    Row(
        Modifier.fillMaxWidth().clip(settingsShape(position, interaction))
            .background(if (highlighted) colors.secondaryContainer else colors.surfaceContainer)
            .toggleable(checked, interaction, ripple(), role = Role.Switch, onValueChange = onChange)
            .heightIn(min = if (description == null) 56.dp else 72.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsBadge(icon, tone)
        SettingsLabel(stringResource(title), description, Modifier.weight(1f), selected = highlighted)
        SettingsSwitch(checked)
    }
}

@Composable
internal fun SettingsRadioRow(
    @StringRes title: Int,
    @StringRes description: Int?,
    position: RowPosition,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(settingsShape(position, interaction))
            .background(if (selected) colors.secondaryContainer else colors.surfaceContainer)
            .selectable(selected, interaction, ripple(), role = Role.RadioButton, onClick = onClick)
            .heightIn(min = if (description == null) 56.dp else 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        SettingsLabel(stringResource(title), description?.let { stringResource(it) }, Modifier.weight(1f), selected)
    }
}

@Composable
internal fun SettingsControl(
    @StringRes title: Int,
    @DrawableRes icon: Int?,
    tone: ManagementTone,
    position: RowPosition,
    description: String? = null,
    glyph: SettingsGlyph? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = settingsShape(position),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsBadge(icon, tone, glyph)
                SettingsLabel(stringResource(title), description, Modifier.weight(1f))
            }
            content()
        }
    }
}

@Composable
internal fun <T> ConnectedChoices(
    selected: T,
    choices: List<Choice<T>>,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val labels = choices.map { it to stringResource(it.label) }
    val labelStyle = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val gap = ButtonGroupDefaults.ConnectedSpaceBetween
    val horizontalPadding = 8.dp
    val minWidth = with(LocalDensity.current) {
        val widest = labels.maxOf { (_, text) -> measurer.measure(text, style = labelStyle).size.width }
        maxOf(48.dp, widest.toDp() + horizontalPadding * 2 + 2.dp)
    }
    val scheme = MaterialTheme.colorScheme
    val colors = ToggleButtonDefaults.colors(
        containerColor = scheme.surfaceContainerHighest,
        contentColor = scheme.onSurface,
        checkedContainerColor = scheme.primary,
        checkedContentColor = scheme.onPrimary,
    )
    BoxWithConstraints {
        val perRow = ((maxWidth + gap) / (minWidth + gap)).toInt().coerceAtLeast(1)
        val rowCount = (labels.size + perRow - 1) / perRow
        val balancedSize = (labels.size + rowCount - 1) / rowCount
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(gap)) {
            labels.chunked(balancedSize).forEach { row ->
                ButtonGroup(
                    overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    row.forEachIndexed { optionIndex, (choice, text) ->
                        val checked = choice.value == selected
                        customItem(
                            buttonGroupContent = {
                                ToggleButton(
                                    checked = checked,
                                    onCheckedChange = { if (it) onSelect(choice.value) },
                                    enabled = enabled,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shapes = when {
                                        row.size == 1 -> ButtonGroupDefaults.connectedLeadingButtonShapes(shape = CircleShape)
                                        optionIndex == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                        optionIndex == row.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                    },
                                    colors = colors,
                                    contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 8.dp),
                                ) {
                                    val spoken = choice.spokenLabel?.let { stringResource(it) }
                                    Text(
                                        text,
                                        if (spoken == null) Modifier else Modifier.clearAndSetSemantics { contentDescription = spoken },
                                        style = labelStyle,
                                    )
                                }
                            },
                            menuContent = { menu ->
                                SelectableDropdownMenuItem(
                                    selected = checked,
                                    shapes = MenuDefaults.itemShapes(),
                                    enabled = enabled,
                                    onClick = { menu.dismiss(); if (!checked) onSelect(choice.value) },
                                    text = { Text(choice.spokenLabel?.let { stringResource(it) } ?: text) },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsSlider(
    @StringRes title: Int,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    valueLabel: String? = null,
    onFinish: () -> Unit,
) {
    val label = stringResource(title)
    val slider = remember(range) { SliderState(value, trackRange = range) }
    slider.value = value
    Slider(
        state = slider,
        onValueChange = onChange,
        onValueChangeFinished = onFinish,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = label
            if (valueLabel != null) stateDescription = valueLabel
        },
    )
}
