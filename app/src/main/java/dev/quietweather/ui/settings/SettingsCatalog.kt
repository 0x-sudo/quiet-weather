package dev.quietweather.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quietweather.R
import dev.quietweather.data.AppSettings
import dev.quietweather.data.AppearancePrefs
import dev.quietweather.data.AppearanceSettings
import dev.quietweather.data.ColorSource
import dev.quietweather.data.FeedbackPrefs
import dev.quietweather.data.FeedbackSettings
import dev.quietweather.data.LocationProvider
import dev.quietweather.data.MapPrefs
import dev.quietweather.data.MapSettings
import dev.quietweather.data.SettingsStore
import dev.quietweather.model.Place
import dev.quietweather.ui.feedback.Feedback
import dev.quietweather.ui.feedback.LocalFeedback
import dev.quietweather.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun rememberSettingsControls(settings: AppSettings, snackbar: SnackbarHostState): SettingsControls {
    val context = LocalContext.current
    val app = context.applicationContext
    val feedback = LocalFeedback.current
    val appearance by remember(app) { AppearancePrefs.settings(app) }.collectAsStateWithLifecycle()
    val maps by remember(app) { MapPrefs.settings(app) }.collectAsStateWithLifecycle()
    val sound by remember(app) { FeedbackPrefs.settings(app) }.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val writes = remember(context, feedback, snackbar, scope) {
        SettingsActions(context, feedback, snackbar, scope)
    }
    var hasPermission by remember { mutableStateOf(LocationProvider.hasPermission(app)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = LocationProvider.hasPermission(app)
        if (hasPermission) writes.update { it.copy(useCurrentLocation = true) }
    }
    LifecycleResumeEffect(app) {
        hasPermission = LocationProvider.hasPermission(app)
        onPauseOrDispose {}
    }
    return SettingsControls(settings, appearance, maps, sound, writes, hasPermission) { enabled ->
        feedback.toggle(enabled)
        if (enabled && !hasPermission) permission.launch(LocationProvider.permissions)
        else writes.update { it.copy(useCurrentLocation = enabled) }
    }
}

internal class SettingsActions(
    private val context: Context,
    val feedback: Feedback,
    private val snackbar: SnackbarHostState,
    private val scope: CoroutineScope,
) {
    val app: Context = context.applicationContext
    private var resetUndo: Job? = null

    fun update(transform: (AppSettings) -> AppSettings) {
        val before = SettingsStore.get(app)
        SettingsStore.update(app, transform)
        val after = SettingsStore.get(app)
        if (after.refreshMinutes != before.refreshMinutes) {
            managementScope.launch(Dispatchers.IO) { WidgetUpdater.schedule(app) }
        }
        if (after.units != before.units || after.useCurrentLocation != before.useCurrentLocation ||
            after.widgetBackgroundStyle != before.widgetBackgroundStyle || after.withAppearance(before) != after
        ) updateWidgets()
        if (after.withAppearance(before) != after) resetUndo?.cancel()
    }

    fun appearance(updateWidgetsNow: Boolean = true, transform: (AppearanceSettings) -> AppearanceSettings) {
        val before = AppearancePrefs.settings(app).value
        AppearancePrefs.update(app, transform)
        if (AppearancePrefs.settings(app).value != before) {
            resetUndo?.cancel()
            if (updateWidgetsNow) updateWidgets()
        }
    }

    fun resetAppearance() {
        val previous = SettingsStore.get(app)
        val appearance = AppearancePrefs.settings(app).value
        val defaults = defaultAppearance
        if (previous.withAppearance(defaults) == previous && appearance == AppearanceSettings()) return
        feedback.tick()
        resetUndo?.cancel()
        SettingsStore.update(app) { it.withAppearance(defaults) }
        AppearancePrefs.update(app) { AppearanceSettings() }
        updateWidgets()
        resetUndo = scope.launch {
            val result = snackbar.showSnackbar(
                app.getString(R.string.settings_appearance_reset),
                actionLabel = app.getString(R.string.settings_undo),
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) {
                feedback.tick()
                SettingsStore.update(app) { it.withAppearance(previous) }
                AppearancePrefs.update(app) { appearance }
                updateWidgets()
            }
        }
    }

    fun updateWidgets() {
        managementScope.launch(Dispatchers.IO) {
            try {
                WidgetUpdater.updateAll(app)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("QuietWeather", "Widget update failed", failure)
            }
        }
    }

    fun openUrl(url: String) {
        launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    fun openAppSettings() {
        launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null)))
    }

    private fun launch(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbar.showSnackbar(context.getString(R.string.settings_no_browser)) }
        }
    }
}

internal val defaultAppearance = AppSettings(
    colorSource = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ColorSource.DYNAMIC else ColorSource.PRESET,
)

internal fun AppSettings.withAppearance(source: AppSettings): AppSettings = copy(
    themeMode = source.themeMode,
    colorSource = source.colorSource,
    palette = source.palette,
    pureBlack = source.pureBlack,
    animations = source.animations,
)

internal class SettingsControls(
    val settings: AppSettings,
    val appearance: AppearanceSettings,
    val maps: MapSettings,
    val sound: FeedbackSettings,
    val actions: SettingsActions,
    val hasPermission: Boolean,
    val setCurrentLocation: (Boolean) -> Unit,
) {
    val feedback: Feedback get() = actions.feedback

    fun catalog(mapPlace: Place?, open: (SettingsPage) -> Unit): Map<SettingsPage, List<SettingGroup>> = mapOf(
        SettingsPage.ROOT to homePage(open),
        SettingsPage.APPEARANCE to appearancePage(),
        SettingsPage.UNITS to unitsPage(),
        SettingsPage.MODEL to modelPage(),
        SettingsPage.HOME to homeSectionsPage(),
        SettingsPage.MAPS to mapsPage(mapPlace, open),
        SettingsPage.MAP_CREDITS to creditsPage(mapAttributions, ManagementTone.TERTIARY),
        SettingsPage.FEEDBACK to feedbackPage(),
        SettingsPage.WIDGETS to widgetsPage(),
        SettingsPage.LOCATION to locationPage(),
        SettingsPage.ABOUT to aboutPage(open),
        SettingsPage.CREDITS to creditsPage(attributions, ManagementTone.PRIMARY),
    )

    private fun homePage(open: (SettingsPage) -> Unit) = listOf(
        SettingGroup(R.string.settings_make_it_yours, listOf(
            pageLink(SettingsPage.APPEARANCE, R.drawable.ic_palette, R.string.settings_appearance_summary, open),
        )),
        SettingGroup(R.string.settings_weather, listOf(
            pageLink(SettingsPage.UNITS, R.drawable.ic_thermometer, R.string.settings_units_summary, open),
            pageLink(SettingsPage.MODEL, R.drawable.ic_cloud, null, open),
            pageLink(SettingsPage.HOME, R.drawable.ic_visibility, R.string.settings_home_summary, open),
        )),
        SettingGroup(R.string.settings_map_group, listOf(
            pageLink(SettingsPage.MAPS, R.drawable.ic_radar, R.string.settings_maps_summary, open),
            pageLink(SettingsPage.MAP_CREDITS, null, null, open, glyph = SettingsGlyph.DOCUMENT),
        )),
        SettingGroup(R.string.settings_device_group, listOf(
            pageLink(SettingsPage.FEEDBACK, null, null, open, glyph = SettingsGlyph.SOUND),
            pageLink(
                SettingsPage.WIDGETS, R.drawable.ic_calendar, R.string.settings_widgets_summary, open,
                tone = ManagementTone.PRIMARY,
            ),
            pageLink(
                SettingsPage.LOCATION, R.drawable.ic_my_location, R.string.settings_location_summary, open,
                tone = ManagementTone.PRIMARY,
                trailing = {
                    SettingsSwitch(
                        checked = settings.useCurrentLocation,
                        onChange = setCurrentLocation,
                        label = stringResource(R.string.settings_current_location),
                    )
                },
            ),
        )),
        SettingGroup(R.string.settings_app_group, listOf(
            pageLink(
                SettingsPage.ABOUT, R.drawable.ic_info, R.string.settings_about_summary, open,
                tone = ManagementTone.SECONDARY,
            ),
        )),
    )
}

internal fun pageLink(
    page: SettingsPage,
    @DrawableRes icon: Int?,
    @StringRes searchAlias: Int?,
    open: (SettingsPage) -> Unit,
    tone: ManagementTone = page.tone,
    trailing: (@Composable () -> Unit)? = null,
    glyph: SettingsGlyph? = null,
) = SettingRow(page.title, icon, terms = listOfNotNull(searchAlias), destination = page, glyph = glyph) { position ->
    SettingsLink(
        title = stringResource(page.title),
        icon = icon,
        tone = tone,
        position = position,
        onClick = { open(page) },
        trailing = trailing,
        glyph = glyph,
    )
}

internal fun <T> SettingsControls.choiceRow(
    @StringRes title: Int,
    @DrawableRes icon: Int?,
    tone: ManagementTone,
    keywords: String,
    value: T,
    choices: List<Choice<T>>,
    @StringRes description: Int? = null,
    glyph: SettingsGlyph? = null,
    onChange: (T) -> Unit,
) = SettingRow(title, icon, keywords, terms = choices.flatMap { listOfNotNull(it.label, it.spokenLabel) }, glyph = glyph) { position ->
    SettingsControl(title, icon, tone, position, description?.let { stringResource(it) }, glyph) {
        ConnectedChoices(value, choices) {
            feedback.tick()
            onChange(it)
        }
    }
}
