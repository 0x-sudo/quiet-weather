package dev.quietweather.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.size
import dev.quietweather.MainActivity
import dev.quietweather.data.SettingsStore
import dev.quietweather.data.WeatherRepository
import dev.quietweather.model.UnitPrefs
import dev.quietweather.model.WeatherBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class WidgetKind(
    val receiver: Class<out GlanceAppWidgetReceiver>,
    private val previewSizes: Set<DpSize>,
) {
    NOW(NowWidgetReceiver::class.java, setOf(size(48, 48), size(108, 48))),
    NOW_SQUARE(NowSquareWidgetReceiver::class.java, setOf(size(108, 108))),
    CLOCK(ClockWidgetReceiver::class.java, setOf(size(248, 48))),
    HOURLY(HourlyWidgetReceiver::class.java, setOf(size(244, 48))),
    AIR(AirQualityWidgetReceiver::class.java, setOf(size(48, 48))),
    SUN(SunWidgetReceiver::class.java, setOf(size(108, 48)));

    val widget: GlanceAppWidget = WeatherWidget(this, previewSizes)
    fun configPreviewSize(widthDp: Int): DpSize =
        if (this == NOW && widthDp.dp >= nowPillMinWidth) previewSizes.last() else previewSizes.first()

    fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, receiver))

    companion object {
        fun forId(context: Context, id: Int): WidgetKind? {
            val provider = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider
            return entries.firstOrNull { ComponentName(context, it.receiver) == provider }
        }
    }
}

private fun size(width: Int, height: Int) = DpSize(width.dp, height.dp)

internal val nowPillMinWidth = 85.dp

abstract class WeatherWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        // A combined enable/update broadcast leaves goAsync() to Glance's onUpdate.
        WidgetUpdater.schedule(context)
        WidgetUpdater.refreshNow(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val result = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WidgetUpdater.schedule(app)
            } finally {
                result?.finish()
            }
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        if (appWidgetIds.isNotEmpty()) publishWidgetPreviews(context)
    }
}

class NowWidgetReceiver : WeatherWidgetReceiver() {
    override val glanceAppWidget get() = WidgetKind.NOW.widget
}

class NowSquareWidgetReceiver : WeatherWidgetReceiver() {
    override val glanceAppWidget get() = WidgetKind.NOW_SQUARE.widget
}

class ClockWidgetReceiver : WeatherWidgetReceiver() {
    override val glanceAppWidget get() = WidgetKind.CLOCK.widget
}

class HourlyWidgetReceiver : WeatherWidgetReceiver() {
    override val glanceAppWidget get() = WidgetKind.HOURLY.widget
}

class AirQualityWidgetReceiver : WeatherWidgetReceiver() {
    override val glanceAppWidget get() = WidgetKind.AIR.widget
}

class SunWidgetReceiver : WeatherWidgetReceiver() {
    override val glanceAppWidget get() = WidgetKind.SUN.widget
}

internal data class WidgetWeather(
    val config: WidgetConfig,
    val placeId: String?,
    val bundle: WeatherBundle?,
    val units: UnitPrefs,
    val systemIs24: Boolean,
    val now: Long = System.currentTimeMillis(),
)

private class WeatherWidget(
    private val kind: WidgetKind,
    previewSizes: Set<DpSize>,
) : GlanceAppWidget() {
    override val stateDefinition = null
    // Exact supplies launcher dimensions so the silhouette can keep its proportions.
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(previewSizes)

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val weather = sampleWidgetWeather(context)
        provideContent { WeatherCard(kind, weather) }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId): Unit = coroutineScope {
        val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val initialRevision = WidgetUpdater.revisions.value[widgetId]
        val initial = load(context, widgetId)
        WidgetUpdater.rememberInitialRender(context, widgetId, kind, initial)
        val snapshots = flow {
            var lastRevision = initialRevision
            WidgetUpdater.revisions.map { it[widgetId] }.distinctUntilChanged().collect { revision ->
                if (revision != lastRevision) {
                    emit(load(context, widgetId))
                    lastRevision = revision
                }
            }
        }.stateIn(this, SharingStarted.Lazily, initial)
        provideContent {
            val weather by snapshots.collectAsState()
            WeatherCard(kind, weather, widgetId)
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        WidgetUpdater.remove(context, GlanceAppWidgetManager(context).getAppWidgetId(glanceId))
    }

    private suspend fun load(context: Context, widgetId: Int): WidgetWeather = withContext(Dispatchers.IO) {
        val config = WidgetConfig.get(context, widgetId)
        val place = resolveWidgetPlace(context, config.placeId)
        val placeId = place?.id ?: config.placeId
        val bundle = placeId?.let { WeatherRepository.cached(context, it) }
        WidgetWeather(
            config,
            placeId,
            bundle,
            SettingsStore.get(context).units,
            DateFormat.is24HourFormat(context),
        )
    }
}

@Composable
internal fun WeatherCard(kind: WidgetKind, weather: WidgetWeather, widgetId: Int? = null) {
    val context = LocalContext.current.applicationContext
    val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    WidgetTheme(night, widgetPaletteHash(context)) {
        WeatherPanel(kind, weather, widgetId)
    }
}

@Composable
private fun WeatherPanel(kind: WidgetKind, weather: WidgetWeather, widgetId: Int?) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val style = weather.config.background
    val host = LocalSize.current
    val tinyNow = kind == WidgetKind.NOW && host.width < nowPillMinWidth
    val squareNow = kind == WidgetKind.NOW_SQUARE
    val air = kind == WidgetKind.AIR
    val size = when {
        tinyNow || air -> minOf(host.width, host.height, 64.dp).let { DpSize(it, it) }
        squareNow -> minOf(host.width, host.height, 120.dp).let { DpSize(it, it) }
        else -> DpSize(
            minOf(host.width, if (kind == WidgetKind.NOW || kind == WidgetKind.SUN) 148.dp else 320.dp),
            minOf(host.height, 58.dp),
        )
    }
    val clock = kind == WidgetKind.CLOCK && style != WidgetBackground.TRANSPARENT
    val fill = if (clock) colors.secondaryContainer else LocalWidgetFill.current
    val ink = if (clock) colors.onSecondaryContainer else colors.onSurface
    val outer = GlanceModifier.fillMaxSize().appWidgetBackground()
    val panel = if (widgetId == null) outer else outer.clickable(
        actionStartActivity(
            Intent(context, MainActivity::class.java)
                .setData(Uri.Builder().scheme("quietweather").authority("widget")
                    .appendPath(widgetId.toString()).appendPath(weather.placeId.orEmpty()).build())
                .putExtra(MainActivity.EXTRA_PLACE_ID, weather.placeId),
        ),
    )
    CompositionLocalProvider(
        LocalWidgetInk provides ink,
    ) {
        Box(panel, contentAlignment = Alignment.Center) {
            Box(GlanceModifier.size(size.width, size.height), contentAlignment = Alignment.Center) {
                if (style != WidgetBackground.TRANSPARENT) {
                    val alpha = if (style == WidgetBackground.TRANSLUCENT) 0.90f else 1f
                    when {
                        tinyNow -> ShapeMask(MaterialShapes.Cookie9Sided, size.width, size.height, fill, alpha = alpha)
                        air -> ShapeMask(MaterialShapes.Clover4Leaf, size.width, size.height, fill, alpha = alpha)
                        else -> PanelMask(size.width, size.height, stadium = !squareNow, fill, alpha)
                    }
                }
                WidgetContents(kind, weather, size)
            }
        }
    }
}
