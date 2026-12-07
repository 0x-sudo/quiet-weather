package dev.quietweather.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.ui.components.ShapedIcon
import dev.quietweather.ui.theme.GoogleSansFlexRounded
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

// Cache writes and widget updates must finish after the user leaves these screens.
internal val managementScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

@Composable
internal fun ManagementScaffold(
    title: String,
    backLabel: String,
    onBack: (() -> Unit)?,
    snackbarHostState: SnackbarHostState? = null,
    snackbarBottomClearance: Dp = 0.dp,
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = if (weatherAnimationsEnabled()) {
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    } else {
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior(snapAnimationSpec = null, flingAnimationSpec = null)
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(
                        title,
                        Modifier.semantics { heading() },
                        style = LocalTextStyle.current.copy(
                            fontFamily = GoogleSansFlexRounded,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                    )
                },
                navigationIcon = {
                    if (onBack != null) {
                        FilledTonalIconButton(
                            onClick = onBack,
                            modifier = Modifier.padding(start = 8.dp).size(48.dp),
                            shape = CircleShape,
                        ) { ManagementIcon(R.drawable.ic_back, backLabel) }
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = {
            if (snackbarHostState != null) SnackbarHost(snackbarHostState, Modifier.padding(bottom = snackbarBottomClearance))
        },
        content = content,
    )
}

@Composable
internal fun ManagementHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        modifier = modifier.semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmallEmphasized,
    )
}

@Composable
internal fun ManagementIcon(@DrawableRes icon: Int, description: String? = null, modifier: Modifier = Modifier) {
    Icon(painterResource(icon), contentDescription = description, modifier = modifier)
}

internal enum class ManagementTone { PRIMARY, SECONDARY, TERTIARY }

@Composable
internal fun ManagementBadge(@DrawableRes icon: Int, tone: ManagementTone) {
    val scheme = MaterialTheme.colorScheme
    when (tone) {
        ManagementTone.PRIMARY -> ShapedIcon(icon, scheme.primaryContainer, scheme.onPrimaryContainer)
        ManagementTone.SECONDARY -> ShapedIcon(
            icon, scheme.secondaryContainer, scheme.onSecondaryContainer, shape = MaterialShapes.Clover4Leaf,
        )
        ManagementTone.TERTIARY -> ShapedIcon(
            icon, scheme.tertiaryContainer, scheme.onTertiaryContainer, shape = MaterialShapes.Cookie4Sided,
        )
    }
}

internal fun managementShape(index: Int, count: Int): RoundedCornerShape {
    val top = if (index == 0) 28.dp else 6.dp
    val bottom = if (index == count - 1) 28.dp else 6.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
internal fun managementRowColors(highlighted: Boolean = false) = MaterialTheme.colorScheme.run {
    val highlight = onSecondaryContainer
    ListItemDefaults.segmentedColors(
        containerColor = if (highlighted) secondaryContainer else surfaceContainer,
        contentColor = if (highlighted) highlight else onSurface,
        supportingContentColor = if (highlighted) highlight else onSurfaceVariant,
        selectedContainerColor = secondaryContainer,
        selectedContentColor = highlight,
        selectedSupportingContentColor = highlight,
    )
}

@Composable
internal fun ManagementToggle(checked: Boolean) {
    Switch(checked, onCheckedChange = null, thumbContent = {
        ManagementIcon(
            if (checked) R.drawable.ic_check else R.drawable.ic_close,
            modifier = Modifier.size(SwitchDefaults.IconSize),
        )
    })
}

@Composable
internal fun ManagementActions(
    label: String,
    content: @Composable ColumnScope.(() -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val dismiss = { expanded = false }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(48.dp)) {
            ManagementIcon(R.drawable.ic_expand, label)
        }
        DropdownMenu(expanded, onDismissRequest = dismiss) { content(dismiss) }
    }
}

@Composable
internal fun ManagementSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    @DrawableRes icon: Int,
    tone: ManagementTone,
    index: Int = 0,
    count: Int = 1,
    highlighted: Boolean = false,
) {
    SegmentedListItem(
        shapes = ListItemDefaults.shapes(shape = managementShape(index, count)),
        modifier = Modifier.heightIn(min = 56.dp).toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange),
        leadingContent = { ManagementBadge(icon, tone) },
        trailingContent = { ManagementToggle(checked) },
        colors = managementRowColors(highlighted),
    ) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
    }
}
