package dev.quietweather.ui.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarScrollBehavior
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.model.Place
import dev.quietweather.ui.theme.weatherAnimationsEnabled

internal enum class WeatherDestination(
    @StringRes val label: Int,
    @DrawableRes val filled: Int,
    @DrawableRes val outline: Int,
) {
    TODAY(R.string.home_today, R.drawable.ic_nav_today_filled, R.drawable.ic_nav_today_outline),
    MAP(R.string.home_map, R.drawable.ic_nav_map_filled, R.drawable.ic_nav_map_outline),
    PLACES(R.string.home_places, R.drawable.ic_nav_places_filled, R.drawable.ic_nav_places_outline),
    SETTINGS(R.string.home_settings, R.drawable.ic_nav_settings_filled, R.drawable.ic_nav_settings_outline),
}

private val itemSize = 48.dp
private val barInset = 4.dp
private val refreshSize = 56.dp
private val refreshGap = 8.dp
internal val weatherNavigationClearance = 76.dp

@Composable
internal fun WeatherNavigation(
    selected: WeatherDestination,
    place: Place?,
    weather: HomeWeather,
    onRefresh: (Place) -> Unit,
    scrollBehavior: FloatingToolbarScrollBehavior,
    onSelect: (WeatherDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val animate = weatherAnimationsEnabled()
    val motion = MaterialTheme.motionScheme
    val colors = MaterialTheme.colorScheme
    val container = colors.surfaceContainerLow
    val indicator = colors.primaryContainer
    val unselectedInk = navigationInk(colors.onSurfaceVariant, container)
    val selectedInk = navigationInk(colors.onPrimaryContainer, indicator)
    val spatial = if (animate) motion.defaultSpatialSpec<Dp>() else snap()
    val indicatorCenter by animateDpAsState(
        itemSize * (selected.ordinal + 0.5f), spatial, label = "Navigation indicator position",
    )
    val tooltipPosition = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above)
    val showRefresh = selected == WeatherDestination.TODAY && place != null
    val scroll = if (selected == WeatherDestination.TODAY) scrollBehavior.floatingScrollBehaviorModifier else Modifier
    Row(
        modifier.then(scroll)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = container,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f)),
            shadowElevation = 4.dp,
        ) {
            Row(
                Modifier.selectableGroup().padding(barInset).drawBehind {
                    val start = indicatorCenter.toPx()
                    val x = if (layoutDirection == LayoutDirection.Ltr) start else size.width - start
                    drawCircle(indicator, radius = 22.dp.toPx(), center = Offset(x, size.height / 2))
                },
            ) {
                WeatherDestination.entries.forEach { item ->
                    val current = item == selected
                    val label = stringResource(item.label)
                    TooltipBox(
                        positionProvider = tooltipPosition,
                        tooltip = { PlainTooltip { Text(label) } },
                        state = rememberTooltipState(),
                    ) {
                        Box(
                            Modifier.size(itemSize).clip(CircleShape)
                                .semantics { contentDescription = label }
                                .selectable(current, role = Role.Tab, onClick = { onSelect(item) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (animate) {
                                AnimatedContent(
                                    targetState = current,
                                    transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                                    label = "Navigation icon",
                                ) { filled ->
                                    NavigationIcon(item, filled, selectedInk, unselectedInk)
                                }
                            } else {
                                NavigationIcon(item, current, selectedInk, unselectedInk)
                            }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = showRefresh,
            enter = if (animate) expandHorizontally(animationSpec = motion.defaultSpatialSpec()) + fadeIn(motion.fastEffectsSpec())
                else EnterTransition.None,
            exit = if (animate) shrinkHorizontally(animationSpec = motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec())
                else ExitTransition.None,
        ) {
            if (place != null) {
                RefreshButton(place, weather, onRefresh, Modifier.padding(start = refreshGap), active = showRefresh)
            }
        }
    }
}

@Composable
private fun NavigationIcon(item: WeatherDestination, selected: Boolean, selectedInk: Color, unselectedInk: Color) {
    Icon(
        painterResource(if (selected) item.filled else item.outline),
        contentDescription = null,
        modifier = Modifier.size(24.dp),
        tint = if (selected) selectedInk else unselectedInk,
    )
}

@Composable
private fun RefreshButton(
    place: Place, weather: HomeWeather, onRefresh: (Place) -> Unit, modifier: Modifier, active: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val tint = navigationInk(colors.onPrimary, colors.primary)
    FloatingToolbarDefaults.VibrantFloatingActionButton(
        onClick = { if (active) onRefresh(place) },
        modifier = modifier.size(refreshSize).then(if (active) Modifier else Modifier.clearAndSetSemantics {}),
        containerColor = colors.primary,
        contentColor = tint,
    ) {
        if (weather[place.id].refreshing) {
            val label = stringResource(R.string.home_refreshing)
            val indicator = Modifier.size(28.dp).clearAndSetSemantics { contentDescription = label }
            if (weatherAnimationsEnabled()) LoadingIndicator(modifier = indicator, color = tint)
            else LoadingIndicator(progress = { 0.5f }, modifier = indicator, color = tint)
        } else {
            Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.home_refresh))
        }
    }
}

private fun navigationInk(preferred: Color, container: Color): Color {
    val background = container.luminance() + 0.05f
    val ink = preferred.luminance() + 0.05f
    if (maxOf(ink, background) / minOf(ink, background) >= 4.5f) return preferred
    return if (background >= 0.229f) Color.Black else Color.White
}
