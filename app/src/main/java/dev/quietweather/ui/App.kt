package dev.quietweather.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarExitDirection
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quietweather.R
import dev.quietweather.data.LocationProvider
import dev.quietweather.data.PlacesStore
import dev.quietweather.data.SettingsStore
import dev.quietweather.data.WeatherRepository
import dev.quietweather.model.Place
import dev.quietweather.ui.home.DayDetailSheet
import dev.quietweather.ui.home.HomeScreen
import dev.quietweather.ui.home.HomeWeather
import dev.quietweather.ui.home.WeatherDestination
import dev.quietweather.ui.home.WeatherNavigation
import dev.quietweather.ui.home.rememberManualRefresh
import dev.quietweather.ui.home.weatherNavigationClearance
import dev.quietweather.ui.places.PlacesScreen
import dev.quietweather.ui.feedback.LocalFeedback
import dev.quietweather.ui.radar.RadarScreen
import dev.quietweather.ui.settings.SettingsScreen
import dev.quietweather.ui.theme.QuietWeatherTheme
import dev.quietweather.ui.theme.isAppInDarkTheme
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext

@Composable
fun App(startPlaceId: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val startup by produceState<HomeStartup?>(null, context, startPlaceId) {
        value = readHomeStartup(context, startPlaceId, scope)
    }
    App(startPlaceId, emptyFlow(), startup)
}

internal class HomeStartup(val systemIs24: Boolean, val weather: HomeWeather)

internal suspend fun readHomeStartup(
    context: Context,
    startPlaceId: String?,
    scope: CoroutineScope,
): HomeStartup = withContext(Dispatchers.IO) {
    SettingsStore.preload(context)
    val places = PlacesStore.all(context)
    val selected = places.firstOrNull { it.id == startPlaceId } ?: places.firstOrNull()
    val clock = DateFormat.is24HourFormat(context)
    val forecast = selected?.let { WeatherRepository.cached(context, it.id) }
    HomeStartup(clock, HomeWeather(context.applicationContext, scope, forecast))
}

@Composable
internal fun App(startPlaceId: String?, placeRequests: Flow<String>, startup: HomeStartup?) {
    val context = LocalContext.current.applicationContext
    val feedback = LocalFeedback.current
    var forecastDrawn by remember { mutableStateOf(false) }
    ReportDrawnWhen { forecastDrawn }
    if (startup == null) return
    val systemIs24 = rememberSystem24Hour(startup.systemIs24)
    val settings by remember(context) { SettingsStore.settings(context) }.collectAsStateWithLifecycle()
    val places by remember(context) { PlacesStore.places(context) }.collectAsStateWithLifecycle()
    val weather = startup.weather
    val savedHome = rememberSaveableStateHolder()
    var destination by rememberSaveable { mutableStateOf(WeatherDestination.TODAY) }
    var mapPlaceId by rememberSaveable { mutableStateOf<String?>(null) }
    var requestedPlaceId by rememberSaveable(startPlaceId) { mutableStateOf(startPlaceId) }
    val pager = rememberPagerState(
        initialPage = places.indexOfFirst { it.id == requestedPlaceId }.coerceAtLeast(0),
        pageCount = { places.size },
    )
    var dayPlaceId by rememberSaveable { mutableStateOf<String?>(null) }
    var epochDay by rememberSaveable { mutableStateOf<Long?>(null) }

    fun closeDay() {
        dayPlaceId = null
        epochDay = null
    }

    fun openPlace(id: String) {
        closeDay()
        requestedPlaceId = id
        destination = WeatherDestination.TODAY
    }

    LaunchedEffect(placeRequests) { placeRequests.collect(::openPlace) }
    val requestedPage = places.indexOfFirst { it.id == requestedPlaceId }
    LaunchedEffect(requestedPlaceId, requestedPage) {
        if (requestedPage >= 0) {
            pager.scrollToPage(requestedPage)
            requestedPlaceId = null
        }
    }

    var hasLocationPermission by remember { mutableStateOf(LocationProvider.hasPermission(context)) }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        hasLocationPermission = LocationProvider.hasPermission(context)
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    fun useCurrentLocation() {
        val changed = !SettingsStore.get(context).useCurrentLocation
        SettingsStore.update(context) { it.copy(useCurrentLocation = true) }
        if (changed) feedback.toggle(true)
        weather.findLocation(retryWithoutFix = true)
    }

    val locationLauncher = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        hasLocationPermission = LocationProvider.hasPermission(context)
        if (hasLocationPermission) useCurrentLocation()
        else if (it.isNotEmpty()) feedback.reject()
    }
    val requestLocation = {
        hasLocationPermission = LocationProvider.hasPermission(context)
        if (hasLocationPermission) useCurrentLocation() else locationLauncher.launch(LocationProvider.permissions)
    }
    val hasCurrentPlace = places.any(Place::isCurrentLocation)
    LaunchedEffect(resumed, settings.useCurrentLocation, hasLocationPermission, hasCurrentPlace) {
        if (resumed && settings.useCurrentLocation && hasLocationPermission && !hasCurrentPlace) {
            weather.findLocation()
        }
    }

    LaunchedEffect(weather) { weather.watchUpdates() }
    val settledPlace = places.getOrNull(pager.settledPage)
    LaunchedEffect(resumed, destination, settledPlace, settings.model, hasLocationPermission, requestedPage) {
        if (resumed && destination == WeatherDestination.TODAY &&
            (requestedPage < 0 || pager.settledPage == requestedPage)
        ) {
            settledPlace?.let { weather.refresh(it) }
        }
    }
    LaunchedEffect(places, dayPlaceId) {
        if (dayPlaceId != null && places.none { it.id == dayPlaceId }) closeDay()
    }

    val weatherTheme by remember(weather, pager, places) {
        derivedStateOf {
            val place = places.getOrNull(pager.currentPage)
            weather[place?.id].bundle?.current?.let { it.condition to it.isDay }
        }
    }
    QuietWeatherTheme(settings, weatherTheme?.first, weatherTheme?.second ?: true) {
        val animate = weatherAnimationsEnabled()
        val darkMap = isAppInDarkTheme(settings)
        val motion = MaterialTheme.motionScheme
        val forward = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
        val canGoBack = destination != WeatherDestination.TODAY
        val goHome = { destination = WeatherDestination.TODAY }
        var backProgress by remember { mutableFloatStateOf(0f) }
        val toolbarScroll = FloatingToolbarDefaults.exitAlwaysScrollBehavior(
            exitDirection = FloatingToolbarExitDirection.Bottom,
            snapAnimationSpec = if (animate) motion.fastSpatialSpec() else snap(),
        )
        LaunchedEffect(destination, toolbarScroll) {
            if (destination != WeatherDestination.TODAY) {
                toolbarScroll.state.offset = 0f
                toolbarScroll.state.contentOffset = 0f
            }
        }
        val visiblePlace = places.getOrNull(pager.currentPage)
        val feedbackActive = resumed && !canGoBack && dayPlaceId == null && requestedPlaceId == null
        val manualRefresh = rememberManualRefresh(weather, visiblePlace?.id, feedbackActive)
        val goPlaces = { destination = WeatherDestination.PLACES }
        BackHandler(enabled = canGoBack && !animate, onBack = goHome)
        PredictiveBackHandler(enabled = canGoBack && animate) { events ->
            try {
                events.collect { backProgress = it.progress }
                goHome()
            } finally {
                backProgress = 0f
            }
        }

        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            AnimatedContent(
                targetState = destination,
                modifier = Modifier.fillMaxSize(),
                label = "Destination",
                transitionSpec = {
                    if (animate) {
                        val direction = if (targetState.ordinal < initialState.ordinal) -forward else forward
                        (fadeIn(motion.defaultEffectsSpec()) +
                            slideInHorizontally(motion.defaultSpatialSpec()) { direction * it / 8 }) togetherWith
                            (fadeOut(motion.fastEffectsSpec()) +
                                slideOutHorizontally(motion.defaultSpatialSpec()) { -direction * it / 8 })
                    } else {
                        EnterTransition.None togetherWith ExitTransition.None
                    }
                },
            ) { screen ->
                Surface(
                    Modifier.fillMaxSize().graphicsLayer {
                        if (screen != WeatherDestination.TODAY) {
                            val progress = backProgress
                            scaleX = 1f - 0.05f * progress
                            scaleY = scaleX
                        }
                    },
                ) {
                    when (screen) {
                        WeatherDestination.TODAY -> savedHome.SaveableStateProvider("home") {
                            HomeScreen(
                                feedbackActive = feedbackActive,
                                settings = settings,
                                systemIs24 = systemIs24,
                                onForecastDrawn = if (forecastDrawn) null else { id ->
                                    if (destination == WeatherDestination.TODAY && places.getOrNull(pager.currentPage)?.id == id &&
                                        (requestedPage < 0 || requestedPage == pager.currentPage)
                                    ) forecastDrawn = true
                                },
                                places = places,
                                pager = pager,
                                weather = weather,
                                darkMap = darkMap,
                                waitingForLocation = settings.useCurrentLocation && hasLocationPermission && !weather.locationFailed,
                                locationFailed = settings.useCurrentLocation && hasLocationPermission && weather.locationFailed,
                                onRequestLocation = requestLocation,
                                onPlaces = goPlaces,
                                onRefresh = manualRefresh,
                                toolbarScroll = toolbarScroll,
                                onDay = { place, day ->
                                    dayPlaceId = place.id
                                    epochDay = day.epochDay
                                },
                                onRadar = {
                                    mapPlaceId = it.id
                                    destination = WeatherDestination.MAP
                                },
                            )
                        }
                        WeatherDestination.PLACES -> PlacesScreen(
                            settings, { openPlace(it.id) }, requestLocation, weatherNavigationClearance,
                        )
                        WeatherDestination.SETTINGS -> SettingsScreen(
                            settings, Modifier.padding(bottom = weatherNavigationClearance),
                        )
                        WeatherDestination.MAP -> {
                            val place = places.firstOrNull { it.id == mapPlaceId } ?: settledPlace
                            if (place != null) {
                                RadarScreen(
                                    weather[place.id].bundle?.place ?: place,
                                    darkMap,
                                    bottomClearance = weatherNavigationClearance,
                                )
                            } else {
                                Column(
                                    Modifier.fillMaxSize().padding(24.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(stringResource(R.string.map_title), style = MaterialTheme.typography.headlineSmallEmphasized)
                                    Text(stringResource(R.string.home_map_choose_place), textAlign = TextAlign.Center)
                                    FilledTonalButton(onClick = goPlaces) {
                                        Text(stringResource(R.string.home_places))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (places.isNotEmpty() || destination != WeatherDestination.TODAY) {
                WeatherNavigation(
                    selected = destination,
                    place = visiblePlace,
                    weather = weather,
                    onRefresh = manualRefresh,
                    scrollBehavior = toolbarScroll,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onSelect = {
                        if (destination != it) {
                            closeDay()
                            if (it == WeatherDestination.MAP) mapPlaceId = visiblePlace?.id
                            destination = it
                            feedback.tick()
                        }
                    },
                )
            }

            if (destination == WeatherDestination.TODAY) {
                val bundle = weather[dayPlaceId].bundle
                val day = bundle?.daily?.firstOrNull { it.epochDay == epochDay }
                if (bundle != null && day != null) {
                    DayDetailSheet(bundle, day, settings, systemIs24, onDismiss = ::closeDay)
                }
            }
        }
    }
}

@Composable
private fun rememberSystem24Hour(initial: Boolean): Boolean {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return produceState(initial, context, configuration) {
        val changes = Channel<Unit>(Channel.CONFLATED)
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { changes.trySend(Unit) }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { changes.trySend(Unit) }
        }
        val resolver = context.contentResolver
        resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.TIME_12_24), false, observer)
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_TIME_CHANGED))
        try {
            changes.trySend(Unit)
            for (change in changes) {
                value = withContext(Dispatchers.IO) { DateFormat.is24HourFormat(context) }
            }
        } finally {
            context.unregisterReceiver(receiver)
            resolver.unregisterContentObserver(observer)
            changes.close()
        }
    }.value
}
