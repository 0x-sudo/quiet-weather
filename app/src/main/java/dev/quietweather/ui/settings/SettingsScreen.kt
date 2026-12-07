package dev.quietweather.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quietweather.R
import dev.quietweather.data.AppSettings
import dev.quietweather.data.PlacesStore
import dev.quietweather.ui.radar.RadarScreen
import dev.quietweather.ui.theme.isAppInDarkTheme
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import java.text.Normalizer
import java.util.Locale

internal enum class SettingsPage(
    @StringRes val title: Int,
    val tone: ManagementTone,
    val parent: SettingsPage? = null,
) {
    ROOT(R.string.settings_title, ManagementTone.PRIMARY),
    APPEARANCE(R.string.settings_appearance, ManagementTone.PRIMARY),
    UNITS(R.string.settings_units, ManagementTone.SECONDARY),
    MODEL(R.string.settings_forecast_model, ManagementTone.SECONDARY),
    HOME(R.string.settings_home_sections, ManagementTone.SECONDARY),
    MAPS(R.string.settings_maps, ManagementTone.TERTIARY),
    MAP_PREVIEW(R.string.settings_preview_map, ManagementTone.TERTIARY, MAPS),
    MAP_CREDITS(R.string.settings_map_credits, ManagementTone.TERTIARY),
    FEEDBACK(R.string.settings_feedback, ManagementTone.PRIMARY),
    WIDGETS(R.string.settings_widgets, ManagementTone.SECONDARY),
    LOCATION(R.string.settings_location, ManagementTone.TERTIARY),
    ABOUT(R.string.settings_about, ManagementTone.PRIMARY),
    CREDITS(R.string.settings_credits, ManagementTone.PRIMARY, ABOUT),
    LICENSES(R.string.settings_licenses, ManagementTone.PRIMARY, ABOUT),
}

internal data class SettingRow(
    @StringRes val title: Int,
    @DrawableRes val icon: Int?,
    val keywords: String = "",
    val terms: List<Int> = emptyList(),
    val destination: SettingsPage? = null,
    val glyph: SettingsGlyph? = null,
    val content: @Composable (RowPosition) -> Unit,
)

internal data class SettingGroup(@StringRes val title: Int?, val rows: List<SettingRow>)

internal data class RowPosition(val first: Boolean, val last: Boolean)

private data class SearchResult(val page: SettingsPage, val row: SettingRow)

@Composable
fun SettingsScreen(settings: AppSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val snackbar = remember { SnackbarHostState() }
    val controls = rememberSettingsControls(settings, snackbar)
    val places by remember(context) { PlacesStore.places(context) }.collectAsStateWithLifecycle()
    val mapPlace = places.firstOrNull()
    val focus = LocalFocusManager.current
    val savedPages = rememberSaveableStateHolder()
    var page by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }
    var jump by rememberSaveable { mutableIntStateOf(0) }
    val search = rememberTextFieldState()
    val query = search.text.toString()
    var backProgress by remember { mutableFloatStateOf(0f) }
    fun navigate(target: SettingsPage, row: Int) {
        focus.clearFocus()
        search.clearText()
        jump = row
        page = target
    }
    val open: (SettingsPage, Int) -> Unit = { target, row ->
        savedPages.removeState(target.name)
        navigate(target, row)
    }
    val back = {
        when {
            page != SettingsPage.ROOT -> navigate(page.parent ?: SettingsPage.ROOT, 0)
            query.isNotEmpty() -> { search.clearText(); focus.clearFocus() }
            else -> Unit
        }
    }
    val localBack = page != SettingsPage.ROOT || query.isNotEmpty()
    val animate = weatherAnimationsEnabled()
    BackHandler(enabled = localBack && !animate, onBack = back)
    PredictiveBackHandler(enabled = localBack && animate) { events ->
        try {
            events.collect { backProgress = it.progress }
            back()
        } finally {
            backProgress = 0f
        }
    }

    LaunchedEffect(page, mapPlace) {
        if (page == SettingsPage.MAP_PREVIEW && mapPlace == null) navigate(SettingsPage.MAPS, 0)
    }
    val pages = controls.catalog(mapPlace) { open(it, 0) }
    val results = if (query.isBlank()) emptyList() else remember(query, pages, configuration) {
        val words = searchText(query).split(Regex("\\s+")).filter(String::isNotBlank)
        pages.flatMap { (owner, groups) ->
            groups.flatMap { group ->
                group.rows.mapNotNull { row ->
                    val title = context.getString(row.title)
                    val aliases = row.terms.joinToString(" ") { context.getString(it) }
                    val catalog = searchText("$title ${row.keywords} $aliases")
                    if (words.all { it in catalog }) SearchResult(owner, row) else null
                }
            }
        }.distinctBy { it.row.title }
            .sortedByDescending { searchText(context.getString(it.row.title)).startsWith(searchText(query)) }
    }
    val motion = MaterialTheme.motionScheme
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    AnimatedContent(
        targetState = page,
        modifier = modifier,
        label = "Settings page",
        transitionSpec = {
            if (animate) {
                val returning = targetState == SettingsPage.ROOT || initialState.parent == targetState
                val direction = if (returning) -forward else forward
                (fadeIn(motion.defaultEffectsSpec()) +
                    slideInHorizontally(motion.defaultSpatialSpec()) { direction * it / 8 }) togetherWith
                    (fadeOut(motion.fastEffectsSpec()) +
                        slideOutHorizontally(motion.defaultSpatialSpec()) { -direction * it / 8 })
            } else {
                EnterTransition.None togetherWith ExitTransition.None
            }
        },
    ) { current ->
        Box(Modifier.fillMaxSize().graphicsLayer {
            if (current == page) {
                scaleX = 1f - backProgress * 0.06f
                scaleY = scaleX
            }
        }) {
            savedPages.SaveableStateProvider(current.name) {
                when {
                    current == SettingsPage.LICENSES -> LicensesScreen(back)
                    current == SettingsPage.MAP_PREVIEW && mapPlace != null ->
                        RadarScreen(mapPlace, isAppInDarkTheme(settings), back)
                    else -> {
                        val contentPage = if (current == SettingsPage.MAP_PREVIEW) SettingsPage.MAPS else current
                        SettingsPageContent(
                            page = contentPage,
                            groups = pages.getValue(contentPage),
                            jump = jump.takeIf { current == page } ?: 0,
                            search = search,
                            results = results,
                            onResult = { result ->
                                val destination = result.row.destination
                                if (destination != null) open(destination, 0)
                                else open(result.page, result.row.title)
                            },
                            snackbar = snackbar.takeIf { current == page },
                            onBack = back,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPageContent(
    page: SettingsPage,
    groups: List<SettingGroup>,
    jump: Int,
    search: TextFieldState,
    results: List<SearchResult>,
    onResult: (SearchResult) -> Unit,
    snackbar: SnackbarHostState?,
    onBack: () -> Unit,
) {
    val isRoot = page == SettingsPage.ROOT
    val searching = isRoot && search.text.isNotBlank()
    val state = rememberLazyListState()
    LaunchedEffect(jump) {
        if (jump == 0) return@LaunchedEffect
        val keys = groups.flatMap { group -> listOfNotNull(group.title) + group.rows.map { it.title } }
        val index = keys.indexOf(jump)
        if (index >= 0) state.scrollToItem(index + if (isRoot) 1 else 0)
    }
    LaunchedEffect(searching) {
        if (searching) state.scrollToItem(0)
    }
    ManagementScaffold(
        title = stringResource(page.title),
        backLabel = stringResource(R.string.settings_back),
        onBack = onBack.takeUnless { isRoot },
        snackbarHostState = snackbar,
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
                state = state,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (isRoot) item("search") { SettingsSearch(search) }
                if (searching) {
                    item("results") {
                        ManagementHeader(
                            stringResource(if (results.isEmpty()) R.string.settings_no_results else R.string.settings_results),
                            Modifier.padding(start = 12.dp, top = 20.dp, bottom = 8.dp),
                        )
                    }
                    results.forEachIndexed { index, result ->
                        item("result-${result.page.name}-${result.row.title}") {
                            SettingsLink(
                                title = stringResource(result.row.title),
                                icon = result.row.icon,
                                tone = (result.row.destination ?: result.page).tone,
                                position = RowPosition(index == 0, index == results.lastIndex),
                                description = if (result.page != SettingsPage.ROOT) stringResource(result.page.title) else null,
                                 onClick = { onResult(result) },
                                glyph = result.row.glyph,
                            )
                        }
                    }
                } else {
                    for (group in groups) {
                        group.title?.let { title ->
                            item("heading-$title") {
                                ManagementHeader(
                                    stringResource(title),
                                    Modifier.padding(start = 12.dp, top = 18.dp, bottom = 6.dp),
                                )
                            }
                        }
                        group.rows.forEachIndexed { index, row ->
                            item(row.title) { row.content(RowPosition(index == 0, index == group.rows.lastIndex)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSearch(search: TextFieldState) {
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.settings_search)
    TextField(
        state = search,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = CircleShape,
        placeholder = { Text(label) },
        leadingIcon = { SettingsGlyphIcon(SettingsGlyph.SEARCH, colors.onSurfaceVariant, Modifier.size(24.dp)) },
        trailingIcon = if (search.text.isEmpty()) null else {
            { IconButton(onClick = { search.clearText() }) {
                ManagementIcon(R.drawable.ic_close, stringResource(R.string.settings_clear_search))
            } }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { focus.clearFocus() },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerHigh,
            unfocusedContainerColor = colors.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

private val combiningMarks = Regex("\\p{M}+")

private fun searchText(value: String): String =
    Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(combiningMarks, "")
