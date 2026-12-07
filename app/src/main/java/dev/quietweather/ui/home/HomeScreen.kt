package dev.quietweather.ui.home

import android.net.ConnectivityManager
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.withoutVisualEffect
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarScrollBehavior
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.data.AppSettings
import dev.quietweather.data.AstroCalc
import dev.quietweather.data.HomeSection
import dev.quietweather.model.Astro
import dev.quietweather.model.Condition
import dev.quietweather.model.DailyPoint
import dev.quietweather.model.Fmt
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherBundle
import dev.quietweather.ui.components.AirQualityCard
import dev.quietweather.ui.components.AlertCard
import dev.quietweather.ui.components.DailyForecastRow
import dev.quietweather.ui.components.DetailsGrid
import dev.quietweather.ui.components.HourlyForecastRow
import dev.quietweather.ui.components.LocalChartAnimationsEnabled
import dev.quietweather.ui.components.LocalChartCurrentTemperatureC
import dev.quietweather.ui.components.NowcastCard
import dev.quietweather.ui.components.SectionCard
import dev.quietweather.ui.components.ShapedIcon
import dev.quietweather.ui.components.SunMoonCard
import dev.quietweather.ui.components.charts.MINUTE_MILLIS
import dev.quietweather.ui.components.charts.rememberChartNow
import dev.quietweather.ui.feedback.LocalFeedback
import dev.quietweather.ui.radar.RadarPreviewCard
import dev.quietweather.ui.theme.rememberWeatherColors
import dev.quietweather.ui.theme.weatherAnimationsEnabled
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val toolbarClearance = 88.dp

private val homeTopInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)

private val homeBottomInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)

@Composable
internal fun rememberManualRefresh(weather: HomeWeather, visiblePlaceId: String?, feedbackActive: Boolean): (Place) -> Unit {
    val feedback = LocalFeedback.current
    // Only the observer follows the visible page. The refresh itself can finish after navigation.
    val resultScope = key(feedbackActive, visiblePlaceId) { rememberCoroutineScope() }
    return remember(weather, feedback, resultScope) {
        { target ->
            if (!weather[target.id].refreshing) {
                feedback.prepareConfirmation()
                weather.refresh(target, force = true)
                if (feedbackActive && target.id == visiblePlaceId) resultScope.launch {
                    val result = snapshotFlow { weather[target.id] }.first { !it.refreshing }
                    if (result.failed) feedback.reject() else if (result.bundle != null) feedback.confirm()
                }
            }
        }
    }
}

@Composable
internal fun HomeScreen(
    feedbackActive: Boolean,
    settings: AppSettings,
    systemIs24: Boolean,
    onForecastDrawn: ((String) -> Unit)?,
    places: List<Place>,
    pager: PagerState,
    weather: HomeWeather,
    darkMap: Boolean,
    waitingForLocation: Boolean,
    locationFailed: Boolean,
    onRequestLocation: () -> Unit,
    onPlaces: () -> Unit,
    onRefresh: (Place) -> Unit,
    toolbarScroll: FloatingToolbarScrollBehavior,
    onDay: (Place, DailyPoint) -> Unit,
    onRadar: (Place) -> Unit,
) {
    val place = places.getOrNull(pager.currentPage)
    val page = weather[place?.id]
    val now = rememberChartNow()
    val snackbar = remember { SnackbarHostState() }
    val error = stringResource(R.string.home_refresh_error)
    val retry = stringResource(R.string.home_retry)
    val showError = page.failed && page.bundle != null
    var firstPageReady by remember { mutableStateOf(false) }
    val feedback = LocalFeedback.current
    LaunchedEffect(pager, places, feedbackActive) {
        if (!feedbackActive || places.size < 2) return@LaunchedEffect
        var startPlace: String? = null
        pager.interactionSource.interactions.collectLatest { interaction ->
            when (interaction) {
                is DragInteraction.Start -> startPlace = places.getOrNull(pager.settledPage)?.id
                is DragInteraction.Cancel -> startPlace = null
                is DragInteraction.Stop -> {
                    val from = startPlace
                    startPlace = null
                    snapshotFlow { pager.isScrollInProgress }.first { !it }
                    if (from != null && places.getOrNull(pager.settledPage)?.id != from) feedback.tick()
                }
            }
        }
    }

    LaunchedEffect(place?.id, showError, error, retry, onRefresh) {
        if (showError && place != null) {
            val result = snackbar.showSnackbar(error, retry, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onRefresh(place)
        }
    }

    Box(Modifier.fillMaxSize().nestedScroll(toolbarScroll)) {
        if (places.isEmpty()) {
            EmptyHome(waitingForLocation, locationFailed, onRequestLocation, onPlaces)
        } else {
            HorizontalPager(
                pager,
                key = { places[it].id },
                beyondViewportPageCount = if (firstPageReady && places.size > 1) 1 else 0,
                modifier = Modifier.fillMaxSize(),
            ) { index ->
                val item = places[index]
                HomePage(
                    place = item,
                    index = index,
                    count = places.size,
                    state = weather[item.id],
                    settings = settings,
                    systemIs24 = systemIs24,
                    now = now,
                    darkMap = darkMap,
                    onLoadCache = { weather.loadCache(item.id).await() },
                    onRefresh = { onRefresh(item) },
                    onDay = { onDay(item, it) },
                    onRadar = onRadar,
                    isVisible = { pager.layoutInfo.visiblePagesInfo.any { it.key == item.id } },
                    onReady = { firstPageReady = true },
                    onDrawn = if (onForecastDrawn != null && index == pager.currentPage) {
                        { onForecastDrawn(item.id) }
                    } else null,
                )
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(homeBottomInsets)
                .padding(bottom = toolbarClearance),
        )
    }
}

@Composable
private fun HomeHeader(place: Place?, index: Int = 0, count: Int = 0, chip: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, end = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            place?.name ?: stringResource(R.string.app_name),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmallEmphasized,
        )
        if (chip != null) {
            val colors = MaterialTheme.colorScheme
            Surface(shape = CircleShape, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                Text(chip, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        if (count > 1) PageDots(index, count)
    }
}

@Composable
private fun weatherChip(bundle: WeatherBundle, settings: AppSettings, systemIs24: Boolean, now: State<Long>, zone: ZoneId): String? {
    val isStale by remember(bundle.fetchedAt, now) {
        derivedStateOf { now.value - bundle.fetchedAt > 60 * MINUTE_MILLIS }
    }
    if (isStale) {
        val context = LocalContext.current
        val stale by remember(bundle.fetchedAt, now, context) {
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            derivedStateOf {
                val hours = (now.value - bundle.fetchedAt) / (60 * MINUTE_MILLIS)
                hours to (connectivity?.let { it.activeNetwork == null } == true)
            }
        }
        val (hours, offline) = stale
        return stringResource(if (offline) R.string.home_offline_old else R.string.home_forecast_old, hours)
    }
    val precip by remember(bundle, now, zone) { derivedStateOf { bundle.headerPrecipitation(now.value, zone) } }
    val onset = precip ?: return null
    val compact = !(settings.units.clock24 ?: systemIs24) && Instant.ofEpochMilli(onset.at).atZone(zone).minute == 0
    val time = if (compact) Fmt.hour(onset.at, zone, settings.units, systemIs24)
        else Fmt.time(onset.at, zone, settings.units, systemIs24)
    return stringResource(if (onset.snow) R.string.home_snow_from else R.string.home_rain_from, time)
}

@Composable
private fun PageDots(index: Int, count: Int) {
    val label = stringResource(R.string.home_page, index + 1, count)
    val first = (index - 3).coerceIn(0, (count - 7).coerceAtLeast(0))
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label }.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        repeat(minOf(count, 7)) { dot ->
            val selected = first + dot == index
            val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(if (selected) 16.dp else 6.dp, 6.dp).background(color, CircleShape))
        }
    }
}

@Composable
private fun HomePage(
    place: Place,
    index: Int,
    count: Int,
    state: WeatherPage,
    settings: AppSettings,
    systemIs24: Boolean,
    now: State<Long>,
    darkMap: Boolean,
    onLoadCache: suspend () -> Unit,
    onRefresh: () -> Unit,
    onDay: (DailyPoint) -> Unit,
    onRadar: (Place) -> Unit,
    isVisible: () -> Boolean,
    onReady: () -> Unit,
    onDrawn: (() -> Unit)?,
) {
    LaunchedEffect(Unit) { onLoadCache() }
    val animate = weatherAnimationsEnabled()
    val motion = MaterialTheme.motionScheme
    val bundle = state.bundle

    CompositionLocalProvider(
        LocalChartCurrentTemperatureC provides bundle?.current?.temperatureC,
        LocalChartAnimationsEnabled provides settings.animations,
    ) {
        AnimatedContent(
            targetState = bundle != null,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                if (animate && onDrawn == null) fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
                else EnterTransition.None togetherWith ExitTransition.None
            },
            label = "Weather content",
        ) { hasWeather ->
            if (hasWeather && bundle != null) {
                val pullState = rememberPullToRefreshState()
                val feedback = LocalFeedback.current
                LaunchedEffect(pullState, state.refreshing) {
                    if (state.refreshing) return@LaunchedEffect
                    var armed = pullState.distanceFraction > 0f
                    snapshotFlow {
                        when {
                            pullState.distanceFraction <= 0f -> 0
                            !pullState.isAnimating && pullState.distanceFraction >= 1f -> 2
                            else -> 1
                        }
                    }.collect { stage ->
                        if (stage == 0) armed = false
                        if (stage == 2 && !armed) {
                            armed = true
                            feedback.threshold()
                        }
                    }
                }
                val refreshLabel = stringResource(R.string.home_refresh)
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize().semantics {
                        if (!state.refreshing) {
                            customActions = listOf(CustomAccessibilityAction(refreshLabel) {
                                onRefresh()
                                true
                            })
                        }
                    },
                    state = pullState,
                    indicator = {
                        // At rest the indicator is clipped out, including its morphing polygons.
                        val pulled by remember(pullState) { derivedStateOf { pullState.distanceFraction > 0f } }
                        if (!pulled && !state.refreshing) return@PullToRefreshBox
                        val position = Modifier.align(Alignment.TopCenter).windowInsetsPadding(homeTopInsets)
                        if (animate) {
                            PullToRefreshDefaults.LoadingIndicator(pullState, state.refreshing, position)
                        } else {
                            PullToRefreshDefaults.IndicatorBox(pullState, state.refreshing, position) {
                                LoadingIndicator(progress = {
                                    if (state.refreshing) 0.5f else pullState.distanceFraction.coerceIn(0f, 1f)
                                })
                            }
                        }
                    },
                ) {
                    WeatherSections(bundle, state.refreshing, index, count, settings, systemIs24, now, darkMap, onDay, onRadar, isVisible, onReady, onDrawn)
                }
            } else {
                Column(
                    Modifier.fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = toolbarClearance),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HomeHeader(place, index, count)
                    if (state.failed) {
                        SectionCard(stringResource(R.string.home_refresh_error)) {
                            Button(onClick = onRefresh) { Text(stringResource(R.string.home_retry)) }
                        }
                    } else {
                        Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                            HomeLoadingIndicator()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherSections(
    bundle: WeatherBundle,
    refreshing: Boolean,
    index: Int,
    count: Int,
    settings: AppSettings,
    systemIs24: Boolean,
    now: State<Long>,
    darkMap: Boolean,
    onDay: (DailyPoint) -> Unit,
    onRadar: (Place) -> Unit,
    isVisible: () -> Boolean,
    onReady: () -> Unit,
    onDrawn: (() -> Unit)?,
) {
    val zone = remember(bundle.timezone) { bundle.zone }
    val alerts by remember(bundle.alerts, now) {
        derivedStateOf { bundle.alerts.filter { it.expires == null || it.expires > now.value } }
    }
    val upcomingRain by remember(bundle.minutely15, now) {
        derivedStateOf {
            val at = now.value
            bundle.minutely15.any {
                it.time > at && it.time - at < 135 * MINUTE_MILLIS &&
                    it.precipitationMm.isFinite() && it.precipitationMm > 0
            }
        }
    }
    val units = settings.units
    val listState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val animate = weatherAnimationsEnabled() && onDrawn == null
    // Launch and prefetched pages must be readable on their first visible frame.
    var entered by rememberSaveable { mutableStateOf(onDrawn != null || !isVisible()) }
    val entrances = remember(animate, entered) {
        if (animate && !entered) List(HomeSection.entries.size + 1) { Animatable(0f) } else emptyList()
    }
    val motion = MaterialTheme.motionScheme
    LaunchedEffect(animate, onDrawn == null) {
        if (onDrawn != null) return@LaunchedEffect
        if (animate && !entered) {
            val firstItems = snapshotFlow { if (isVisible()) listState.layoutInfo.visibleItemsInfo else emptyList() }
                .first { it.isNotEmpty() }
            val firstTypes = firstItems.mapTo(mutableSetOf()) { it.contentType }
            coroutineScope {
                entrances.forEachIndexed { stage, progress ->
                    val type = if (stage == 0) "hero" else settings.sections.getOrNull(stage - 1)
                    if (type in firstTypes) launch {
                        delay(stage * 45L)
                        progress.animateTo(1f, motion.defaultSpatialSpec())
                    } else progress.snapTo(1f)
                }
            }
        }
        entered = true
        onReady()
    }
    val safePadding = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val edge = rememberOverscrollEffect()
    val surface = MaterialTheme.colorScheme.surface
    val stretch = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && edge != null && onDrawn == null
    // Stretch one opaque layer instead of drawing text and paths into a new target at the edge.
    val viewport = if (stretch) Modifier.overscroll(edge)
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .background(surface) else Modifier
    val firstDraw = if (onDrawn == null) Modifier else Modifier.drawWithContent {
        drawContent()
        val visible = listState.layoutInfo.visibleItemsInfo
        val hasForecast = visible.any { it.contentType == "hero" || it.contentType is HomeSection }
        if (hasForecast) onDrawn()
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().then(viewport).then(firstDraw),
            overscrollEffect = remember(edge) { if (stretch) edge?.withoutVisualEffect() else edge },
            state = listState,
            contentPadding = PaddingValues(
                start = safePadding.calculateStartPadding(direction) + 16.dp,
                top = safePadding.calculateTopPadding(),
                end = safePadding.calculateEndPadding(direction) + 16.dp,
                bottom = safePadding.calculateBottomPadding() + toolbarClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("header", contentType = "header") {
                HomeHeader(bundle.place, index, count, if (refreshing) null else weatherChip(bundle, settings, systemIs24, now, zone))
            }
            item("hero", contentType = "hero") {
                Box(if (animate && !entered) Modifier.sectionEntrance { entrances[0].value } else Modifier) {
                    HeroCard(bundle, units, alerts.size, showHighLow = HomeSection.DAILY !in settings.sections || bundle.daily.isEmpty())
                }
            }
            settings.sections.forEachIndexed { position, section ->
                val entrance = if (animate && !entered) {
                    Modifier.sectionEntrance { entrances[position + 1].value }
                } else Modifier
                when (section) {
                    HomeSection.ALERTS -> items(alerts, key = { "alert:${it.id}" }, contentType = { section }) {
                        AlertCard(it, zone, units, systemIs24, entrance)
                    }
                    HomeSection.NOWCAST -> if (upcomingRain) item(section.name, contentType = section) {
                        NowcastCard(bundle.minutely15, units, zone, systemIs24, entrance)
                    }
                    HomeSection.HOURLY -> if (bundle.hourly.isNotEmpty()) item(section.name, contentType = section) {
                        val hours by remember(bundle, now) { derivedStateOf { bundle.hourlyFromNow(count = 48, now = now.value) } }
                        HomeForecastCard(R.string.home_hourly, entrance) {
                            HourlyForecastRow(hours, units, zone, systemIs24)
                        }
                    }
                    HomeSection.DAILY -> if (bundle.daily.isNotEmpty()) item(section.name, contentType = section) {
                        HomeForecastCard(R.string.home_daily, entrance) {
                            DailyForecastRow(bundle.daily, units, onDay)
                        }
                    }
                    HomeSection.AIR_QUALITY -> bundle.air?.let { air ->
                        item(section.name, contentType = section) {
                            val useEuropean = bundle.place.countryCode?.uppercase(Locale.ROOT) in europeanAqiCountries
                            AirQualityCard(air, useEuropean, entrance)
                        }
                    }
                    HomeSection.DETAILS -> item(section.name, contentType = section) { DetailsGrid(bundle, units, systemIs24, entrance) }
                    HomeSection.SUN_MOON -> bundle.today()?.let { today ->
                        item(section.name, contentType = section) {
                            val place = bundle.place
                            val astro by produceState<Astro?>(null, today.epochDay, place, zone) {
                                value = withContext(Dispatchers.Default) {
                                    AstroCalc.forDay(today.epochDay, place.latitude, place.longitude, zone)
                                }
                            }
                            val nextSunrise = remember(bundle, today.epochDay) {
                                bundle.daily.firstOrNull { it.epochDay == today.epochDay + 1 }?.sunrise
                            }
                            astro?.let { SunMoonCard(today, it, zone, units, systemIs24, entrance, now.value, nextSunrise) }
                        }
                    }
                    HomeSection.RADAR -> item(section.name, contentType = section) {
                        RadarPreviewCard(bundle.place, darkMap, { onRadar(bundle.place) }, entrance)
                    }
                }
            }
            item("attribution", contentType = "attribution") {
                Text(
                    stringResource(R.string.attribution_open_meteo),
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        Box(
            Modifier.fillMaxWidth().height(safePadding.calculateTopPadding() + 12.dp)
                .drawWithCache {
                    val scrim = Brush.verticalGradient(
                        0f to surface.copy(alpha = 0.95f),
                        0.65f to surface.copy(alpha = 0.88f),
                        1f to Color.Transparent,
                    )
                    onDrawBehind { if (scrolled) drawRect(scrim) }
                },
        )
    }
}

private fun Modifier.sectionEntrance(progress: () -> Float): Modifier = graphicsLayer {
    val fraction = progress()
    alpha = fraction.coerceIn(0f, 1f)
    translationY = (1f - fraction) * 16.dp.toPx()
}

@Composable
internal fun HomeForecastCard(title: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(title)
    Surface(
        modifier.fillMaxWidth(), RoundedCornerShape(28.dp),
        color = colors.surfaceContainerLow, contentColor = colors.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Box(Modifier.fillMaxWidth().height(1.dp).semantics {
                heading()
                contentDescription = label
            })
            content()
        }
    }
}

// EU member states plus the rest of the EEA, the UK and Switzerland.
private val europeanAqiCountries = setOf(
    "AT", "BE", "BG", "CH", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FR", "GB", "GR", "HR", "HU",
    "IE", "IS", "IT", "LI", "LT", "LU", "LV", "MT", "NL", "NO", "PL", "PT", "RO", "SE", "SI", "SK",
)

@Composable
private fun EmptyHome(waitingForLocation: Boolean, locationFailed: Boolean, onLocation: () -> Unit, onPlaces: () -> Unit) {
    val sunny = rememberWeatherColors(Condition.CLEAR, isDay = true)
    val cloudy = rememberWeatherColors(Condition.PARTLY_CLOUDY, isDay = true)
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = toolbarClearance),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HomeHeader(place = null)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = cloudy.container,
            contentColor = cloudy.onContainer,
        ) {
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (waitingForLocation) {
                    HomeLoadingIndicator()
                } else {
                    Box(Modifier.size(152.dp, 122.dp)) {
                        Box(
                            Modifier.align(Alignment.TopEnd).size(104.dp)
                                .background(sunny.base, MaterialShapes.VerySunny.toShape()),
                        )
                        ShapedIcon(
                            R.drawable.ic_location,
                            container = cloudy.base,
                            content = cloudy.container,
                            modifier = Modifier.align(Alignment.BottomStart),
                            shape = MaterialShapes.Cookie6Sided,
                            size = 96.dp,
                        )
                    }
                }
                if (waitingForLocation || locationFailed) {
                    Text(
                        stringResource(if (waitingForLocation) R.string.home_locating else R.string.home_location_error),
                        Modifier.semantics { heading() }, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                }
                if (!waitingForLocation) {
                    if (locationFailed) Text(
                        stringResource(R.string.home_location_hint), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onLocation) {
                        Text(stringResource(if (locationFailed) R.string.home_retry else R.string.home_use_location))
                    }
                }
                FilledTonalButton(onClick = onPlaces) { Text(stringResource(R.string.home_search_city)) }
            }
        }
    }
}

@Composable
private fun HomeLoadingIndicator() {
    val label = stringResource(R.string.home_loading)
    val modifier = Modifier.clearAndSetSemantics { contentDescription = label }
    if (weatherAnimationsEnabled()) ContainedLoadingIndicator(modifier = modifier)
    else ContainedLoadingIndicator(progress = { 0.5f }, modifier = modifier)
}
