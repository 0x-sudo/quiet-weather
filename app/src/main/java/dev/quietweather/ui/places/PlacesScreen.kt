package dev.quietweather.ui.places

import android.content.Context
import android.location.Location
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quietweather.R
import dev.quietweather.data.AppSettings
import dev.quietweather.data.LocationProvider
import dev.quietweather.data.PlacesStore
import dev.quietweather.data.SettingsStore
import dev.quietweather.data.WeatherRepository
import dev.quietweather.model.CurrentWeather
import dev.quietweather.model.Fmt
import dev.quietweather.model.Place
import dev.quietweather.model.TempUnit
import dev.quietweather.model.UnitPrefs
import dev.quietweather.ui.components.ShapedConditionIcon
import dev.quietweather.ui.feedback.Feedback
import dev.quietweather.ui.feedback.LocalFeedback
import dev.quietweather.ui.feedback.rememberFeedback
import dev.quietweather.ui.settings.ManagementActions
import dev.quietweather.ui.settings.ManagementBadge
import dev.quietweather.ui.settings.ManagementHeader
import dev.quietweather.ui.settings.ManagementIcon
import dev.quietweather.ui.settings.ManagementScaffold
import dev.quietweather.ui.settings.ManagementSwitchRow
import dev.quietweather.ui.settings.ManagementTone
import dev.quietweather.ui.settings.SettingsGlyph
import dev.quietweather.ui.settings.SettingsGlyphIcon
import dev.quietweather.ui.settings.managementRowColors
import dev.quietweather.ui.settings.managementScope
import dev.quietweather.ui.settings.managementShape
import dev.quietweather.ui.theme.numeric
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Manage places: expressive search field (debounced WeatherRepository.search), results list, saved list with
 * reorder (up/down or drag) and delete (with undo snackbar), current-location toggle row (asks permission via
 * onRequestLocation). Each saved row shows cached temp + icon when available. Tapping a place → onOpenPlace.
 */
@Composable
fun PlacesScreen(
    settings: AppSettings,
    onOpenPlace: (Place) -> Unit,
    onRequestLocation: () -> Unit,
    bottomClearance: Dp,
): Unit {
    val context = LocalContext.current.applicationContext
    val feedback = LocalFeedback.current
    val focusManager = LocalFocusManager.current
    val places by remember(context) { PlacesStore.places(context) }.collectAsStateWithLifecycle()
    val saved = remember(places) { places.filterNot { it.id == Place.CURRENT_ID } }
    val field = rememberTextFieldState()
    val query = field.text.trim().toString()
    var search by remember(query) { mutableStateOf<Result<List<Place>>?>(null) }
    LaunchedEffect(query) {
        if (query.isNotEmpty()) {
            delay(300)
            feedback.prepareConfirmation()
            search = WeatherRepository.search(query)
        }
    }
    val results = remember(search) { search?.getOrNull().orEmpty().distinctBy(Place::id) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var deletion by remember { mutableStateOf<Job?>(null) }

    fun remove(place: Place, menu: Feedback) {
        val before = savedPlaces(context)
        val index = before.indexOfFirst { it.id == place.id }
        if (index < 0) return
        deletion?.cancel()
        deletion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            PlacesStore.remove(context, place.id)
            menu.tick()
            try {
                val result = snackbar.showSnackbar(
                    message = context.getString(R.string.places_removed, place.name),
                    actionLabel = context.getString(R.string.places_undo),
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed && PlacesStore.find(context, place.id) == null) {
                    restorePlace(context, place, before, index)
                    if (PlacesStore.find(context, place.id) != null) feedback.tick()
                }
            } finally {
                queuePlaceTask(place.id) {
                    withContext(Dispatchers.IO) {
                        if (PlacesStore.find(context, place.id) == null) WeatherRepository.clear(context, place.id)
                    }
                }
            }
        }
    }

    val matchingNames = remember(results) { results.groupingBy { it.name }.eachCount() }
    val savedNames = remember(saved) { saved.groupingBy { it.name }.eachCount() }
    ManagementScaffold(
        stringResource(R.string.places_title),
        stringResource(R.string.places_back),
        null,
        snackbar,
        snackbarBottomClearance = bottomClearance,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp + bottomClearance),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            item {
                TextField(
                    state = field,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    placeholder = { Text(stringResource(R.string.places_search)) },
                    leadingIcon = {
                        SettingsGlyphIcon(SettingsGlyph.SEARCH, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(24.dp))
                    },
                    trailingIcon = if (field.text.isNotEmpty()) {
                        {
                            IconButton(onClick = { field.clearText() }) {
                                ManagementIcon(R.drawable.ic_close, stringResource(R.string.places_clear_search))
                            }
                        }
                    } else null,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    onKeyboardAction = { focusManager.clearFocus() },
                    shape = CircleShape,
                    colors = TextFieldDefaults.tonalColors(),
                )
            }
            if (query.isNotEmpty()) {
                if (results.isEmpty()) {
                    item {
                        when {
                            search == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (weatherAnimationsEnabled()) {
                                    val description = stringResource(R.string.places_searching)
                                    ContainedLoadingIndicator(Modifier.clearAndSetSemantics { contentDescription = description })
                                } else {
                                    Text(stringResource(R.string.places_searching), Modifier.padding(16.dp))
                                }
                            }
                            search?.isFailure == true -> PlacesMessage(R.string.places_search_failed)
                            else -> PlacesMessage(R.string.places_no_results)
                        }
                    }
                }
                itemsIndexed(results, key = { _, place -> "result:${place.id}" }, contentType = { _, _ -> "result" }) { index, place ->
                    val region = place.area().takeIf { matchingNames[place.name] != 1 && it.isNotEmpty() }
                    val flag = remember(place.countryCode) { countryFlag(place.countryCode) }
                    SegmentedListItem(
                        onClick = {
                            val added = saveNewPlace(context, place)
                            val selected = findSavedMatch(context, place)
                            if (selected != null) {
                                if (added) feedback.confirm()
                                queuePlaceTask(selected.id) { WeatherRepository.refresh(context, selected) }
                                focusManager.clearFocus()
                                onOpenPlace(selected)
                            }
                        },
                        shapes = ListItemDefaults.shapes(shape = managementShape(index, results.size)),
                        modifier = Modifier.heightIn(min = 56.dp),
                        leadingContent = {
                            if (flag == null) ManagementBadge(R.drawable.ic_location, ManagementTone.SECONDARY)
                            else Box(
                                Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(flag, Modifier.clearAndSetSemantics {})
                            }
                        },
                        supportingContent = region?.let { { Text(it) } },
                        colors = managementRowColors(),
                    ) {
                        Text(place.name, style = MaterialTheme.typography.titleMediumEmphasized)
                    }
                }
            }
            item {
                Box(Modifier.padding(top = if (query.isEmpty()) 0.dp else 10.dp)) {
                    ManagementSwitchRow(
                        title = stringResource(R.string.places_current_location),
                        checked = settings.useCurrentLocation,
                        onCheckedChange = { enabled ->
                            if (enabled && !LocationProvider.hasPermission(context)) onRequestLocation()
                            else if (enabled != settings.useCurrentLocation) {
                                SettingsStore.update(context) { it.copy(useCurrentLocation = enabled) }
                                feedback.toggle(enabled)
                            }
                        },
                        icon = R.drawable.ic_my_location,
                        tone = ManagementTone.PRIMARY,
                        highlighted = settings.useCurrentLocation,
                    )
                }
            }
            if (saved.isNotEmpty()) item { PlacesHeader(R.string.places_saved) }
            itemsIndexed(saved, key = { _, place -> "saved:${place.id}" }, contentType = { _, _ -> "saved" }) { index, place ->
                SavedPlaceRow(
                    place = place,
                    showRegion = savedNames[place.name] != 1,
                    units = settings.units,
                    index = index,
                    count = saved.size,
                    onMove = { step, menu ->
                        val list = savedPlaces(context)
                        val from = list.indexOfFirst { it.id == place.id }
                        if (from >= 0 && from + step in list.indices) {
                            PlacesStore.move(context, from, from + step)
                            menu.tick()
                        }
                    },
                    onDelete = { menu -> remove(place, menu) },
                    onClick = { onOpenPlace(place) },
                )
            }
        }
    }
}

@Composable
private fun PlacesHeader(title: Int) {
    ManagementHeader(stringResource(title), Modifier.padding(start = 16.dp, top = 10.dp, bottom = 6.dp))
}

@Composable
private fun PlacesMessage(message: Int) {
    Text(
        text = stringResource(message),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SavedPlaceRow(
    place: Place,
    showRegion: Boolean,
    units: UnitPrefs,
    index: Int,
    count: Int,
    onMove: (Int, Feedback) -> Unit,
    onDelete: (Feedback) -> Unit,
    onClick: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val current by produceState<CurrentWeather?>(null, context, place.id) {
        WeatherRepository.updates.onSubscription { emit(place.id) }.filter { it == place.id }.collect {
            value = withContext(Dispatchers.IO) { WeatherRepository.cached(context, place.id)?.current }
        }
    }
    val region = place.area().takeIf { showRegion && it.isNotEmpty() }
    val weather = current
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.shapes(shape = managementShape(index, count)),
        modifier = Modifier.heightIn(min = 68.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        leadingContent = {
            if (weather == null) {
                ManagementBadge(R.drawable.ic_location, ManagementTone.TERTIARY)
            } else {
                ShapedConditionIcon(weather.condition, weather.isDay, size = 44.dp)
            }
        },
        supportingContent = region?.let { { Text(it) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (weather != null) PlaceTemperature(weather, units)
                ManagementActions(stringResource(R.string.places_actions, place.name)) { dismiss ->
                    val menu = rememberFeedback()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.places_move_up, place.name)) },
                        leadingIcon = { ManagementIcon(R.drawable.ic_arrow_up) },
                        enabled = index > 0,
                        onClick = { onMove(-1, menu); dismiss() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.places_move_down, place.name)) },
                        leadingIcon = { ManagementIcon(R.drawable.ic_arrow_down) },
                        enabled = index < count - 1,
                        onClick = { onMove(1, menu); dismiss() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.places_remove, place.name)) },
                        leadingIcon = { ManagementIcon(R.drawable.ic_delete) },
                        onClick = { onDelete(menu); dismiss() },
                    )
                }
            }
        },
        colors = managementRowColors(),
    ) {
        Text(place.name, style = MaterialTheme.typography.titleMediumEmphasized)
    }
}

@Composable
private fun PlaceTemperature(weather: CurrentWeather, units: UnitPrefs) {
    val spoken = stringResource(
        if (units.temp == TempUnit.C) R.string.places_degrees_celsius else R.string.places_degrees_fahrenheit,
        Fmt.tempValue(weather.temperatureC, units),
    )
    Text(
        Fmt.temp(weather.temperatureC, units),
        Modifier.clearAndSetSemantics { contentDescription = spoken },
        style = MaterialTheme.typography.headlineSmallEmphasized.numeric(),
    )
}

private fun Place.area(): String =
    listOfNotNull(region, country).filter(String::isNotBlank).distinct().joinToString(", ")

private fun countryFlag(countryCode: String?): String? {
    val code = countryCode?.uppercase() ?: return null
    if (code.length != 2 || code.any { it !in 'A'..'Z' }) return null
    return buildString {
        code.forEach { append(Character.toChars(0x1F1E6 + (it - 'A'))) }
    }
}

private fun savedPlaces(context: Context) = PlacesStore.all(context).filterNot { it.id == Place.CURRENT_ID }

internal fun saveNewPlace(context: Context, place: Place): Boolean {
    if (PlacesStore.find(context, place.id) != null) return false
    PlacesStore.add(context, place)
    // The store can also reject a different geocoder ID within one kilometre.
    return PlacesStore.find(context, place.id) != null
}

private fun findSavedMatch(context: Context, place: Place): Place? {
    PlacesStore.find(context, place.id)?.let { return it }
    if (place.latitude !in -90.0..90.0 || place.longitude !in -180.0..180.0) return null
    val distance = FloatArray(1)
    // PlacesStore.add also treats different geocoder IDs within one kilometer as duplicates.
    return savedPlaces(context).firstOrNull {
        Location.distanceBetween(it.latitude, it.longitude, place.latitude, place.longitude, distance)
        distance[0] <= 1_000f
    }
}

private fun restorePlace(context: Context, place: Place, before: List<Place>, index: Int) {
    PlacesStore.add(context, place)
    val saved = savedPlaces(context)
    val from = saved.indexOfFirst { it.id == place.id }
    if (from < 0) return
    val following = before.drop(index + 1).firstNotNullOfOrNull { neighbor ->
        saved.indexOfFirst { it.id == neighbor.id }.takeIf { it >= 0 }
    }
    val preceding = before.take(index).asReversed().firstNotNullOfOrNull { neighbor ->
        saved.indexOfFirst { it.id == neighbor.id }.takeIf { it >= 0 }
    }
    PlacesStore.move(context, from, following ?: preceding?.plus(1) ?: from)
}

private val placeTasks = mutableMapOf<String, Job>()

// Tasks for one place run in order so clearing its old cache cannot overtake its own refresh.
private fun queuePlaceTask(id: String, task: suspend () -> Unit) {
    val previous = placeTasks[id]
    val next = managementScope.launch(start = CoroutineStart.LAZY) {
        try {
            previous?.join()
            task()
        } finally {
            if (placeTasks[id] === coroutineContext[Job]) placeTasks.remove(id)
        }
    }
    placeTasks[id] = next
    next.start()
}
