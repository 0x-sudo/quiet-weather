package dev.quietweather.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.lifecycle.lifecycleScope
import dev.quietweather.R
import dev.quietweather.data.PlacesStore
import dev.quietweather.data.SettingsStore
import dev.quietweather.data.WeatherRepository
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherBundle
import dev.quietweather.ui.theme.QuietWeatherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_CANCELED, result)
        val kind = WidgetKind.forId(this, widgetId)
        if (kind == null) {
            finish()
            return
        }
        publishWidgetPreviews(this)
        val selection = WidgetConfig.get(this, widgetId)
        val initialPlace = if (selection.placeId == Place.CURRENT_ID) {
            Place.CURRENT_ID
        } else {
            resolveWidgetPlace(this, selection.placeId)?.id ?: Place.CURRENT_ID
        }
        setContent {
            val settings by SettingsStore.settings(this).collectAsState()
            QuietWeatherTheme(settings) {
                var placeId by rememberSaveable { mutableStateOf(initialPlace) }
                var style by rememberSaveable {
                    mutableStateOf(selection.background.name.takeUnless { selection.usesDefaultBackground })
                }
                var saving by remember { mutableStateOf(false) }
                var saveFailed by remember { mutableStateOf(false) }
                val places by PlacesStore.places(this).collectAsState()
                val cities = places.filterNot { it.id == Place.CURRENT_ID }
                val chosen = if (placeId == Place.CURRENT_ID || cities.any { it.id == placeId }) {
                    placeId
                } else {
                    cities.firstOrNull()?.id ?: Place.CURRENT_ID
                }
                val background = WidgetBackground.valueOf(style ?: settings.widgetBackgroundStyle.name)
                val bundle by key(chosen) {
                    produceState<WeatherBundle?>(null) {
                        value = withContext(Dispatchers.IO) {
                            resolveWidgetPlace(this@WidgetConfigActivity, chosen)?.let {
                                WeatherRepository.cached(this@WidgetConfigActivity, it.id)
                            }
                        }
                    }
                }
                val renderer = remember { GlanceRemoteViews() }
                val size = remember(kind, widgetId) {
                    val options = AppWidgetManager.getInstance(this).getAppWidgetOptions(widgetId)
                    kind.configPreviewSize(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))
                }
                val preview by produceState<android.widget.RemoteViews?>(null, chosen, bundle, background, settings.units) {
                    val context = this@WidgetConfigActivity
                    val weather = WidgetWeather(WidgetConfig(chosen, background), chosen, bundle,
                        settings.units, DateFormat.is24HourFormat(context))
                    value = renderer.compose(context, size) { WeatherCard(kind, weather) }.remoteViews
                }
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.widget_config_title), style = MaterialTheme.typography.headlineLargeEmphasized)
                        Column(Modifier.selectableGroup()) {
                            Text(stringResource(R.string.widget_place), style = MaterialTheme.typography.titleMedium)
                            Choice(stringResource(R.string.widget_current_location), chosen == Place.CURRENT_ID, !saving) {
                                placeId = Place.CURRENT_ID
                            }
                            for (city in cities) {
                                Choice(city.name, chosen == city.id, !saving) { placeId = city.id }
                            }
                        }
                        Column(Modifier.selectableGroup()) {
                            Text(stringResource(R.string.widget_background), style = MaterialTheme.typography.titleMedium)
                            for (option in WidgetBackground.entries) {
                                Choice(stringResource(option.label), background == option, !saving) { style = option.name }
                            }
                        }
                        Text(stringResource(R.string.widget_preview), style = MaterialTheme.typography.titleMedium)
                        val views = preview
                        key(views) {
                            AndroidView(
                                factory = { context ->
                                    FrameLayout(context).apply {
                                        views?.let { addView(it.apply(context, this)) }
                                    }
                                },
                                modifier = Modifier.align(Alignment.CenterHorizontally).width(size.width).height(size.height),
                            )
                        }
                        if (saveFailed) {
                            Text(stringResource(R.string.widget_save_failed), color = MaterialTheme.colorScheme.error)
                        }
                        Button(
                            modifier = Modifier.align(Alignment.End),
                            enabled = !saving,
                            onClick = {
                                saving = true
                                saveFailed = false
                                lifecycleScope.launch {
                                    val context = applicationContext
                                    if (WidgetKind.forId(context, widgetId) == null) {
                                        finish()
                                        return@launch
                                    }
                                    val config = WidgetConfig(chosen, background, usesDefaultBackground = style == null)
                                    val saved = withContext(Dispatchers.IO) { config.save(context, widgetId) }
                                    if (!saved) {
                                        saving = false
                                        saveFailed = true
                                        return@launch
                                    }
                                    WidgetUpdater.updateAll(context)
                                    WidgetUpdater.refreshNow(context)
                                    setResult(RESULT_OK, result)
                                    finish()
                                }
                            },
                        ) {
                            Text(stringResource(R.string.widget_save))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
