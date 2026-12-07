package dev.quietweather.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.text.format.DateFormat
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.quietweather.R
import dev.quietweather.data.LocationProvider
import dev.quietweather.data.SettingsStore
import dev.quietweather.data.WeatherRepository
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherBundle
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The installed catalog is defined by WidgetKind and the corresponding manifest providers.
 * Config activity: WidgetConfigActivity (exported, APPWIDGET_CONFIGURE).
 * Background refresh: RefreshWorker (CoroutineWorker) refreshes every place used by a widget (+ current location
 * if permitted) via WeatherRepository.refresh, then calls updateAll.
 */
object WidgetUpdater {
    internal val revisions = MutableStateFlow<Map<Int, Long>>(emptyMap())
    private val updateLock = Mutex()

    /** Re-render only widgets whose displayed inputs changed. */
    suspend fun updateAll(context: Context): Unit = withContext(Dispatchers.IO) {
        updateLock.withLock {
            val manager = GlanceAppWidgetManager(context)
            val prefs = widgetPreferences(context)
            val units = SettingsStore.get(context).units
            val systemIs24 = DateFormat.is24HourFormat(context)
            val environment = widgetEnvironmentHash(context, units, systemIs24)
            val now = System.currentTimeMillis()
            val byPlace = mutableMapOf<String, WeatherBundle?>()
            val placeHashes = mutableMapOf<Pair<WidgetKind, String>, Int>()
            for (kind in WidgetKind.entries) {
                for (id in kind.ids(context)) {
                    val config = WidgetConfig.get(context, id)
                    val placeId = resolveWidgetPlace(context, config.placeId)?.id ?: config.placeId
                    val weatherHash = if (placeId == null) 0 else placeHashes.getOrPut(kind to placeId) {
                        if (placeId !in byPlace) byPlace[placeId] = WeatherRepository.cached(context, placeId)
                        val weather = WidgetWeather(config, placeId, byPlace[placeId], units, systemIs24, now)
                        weather.contentHash(kind)
                    }
                    val hash = hashOf(environment, placeId, config.background.name, weatherHash)
                    val key = "render_hash_$id"
                    if (prefs.contains(key) && prefs.getInt(key, 0) == hash) continue
                    val glanceId = runCatching { manager.getGlanceIdBy(id) }.getOrNull() ?: continue
                    // An already running Glance session will not call provideGlance again.
                    revisions.update { it + (id to ((it[id] ?: 0) + 1)) }
                    kind.widget.update(context, glanceId)
                    prefs.edit().putInt(key, hash).apply()
                }
            }
        }
    }

    internal suspend fun rememberInitialRender(context: Context, id: Int, kind: WidgetKind, weather: WidgetWeather) =
        withContext(Dispatchers.IO) {
            updateLock.withLock {
                val prefs = widgetPreferences(context)
                val key = "render_hash_$id"
                if (!prefs.contains(key)) {
                    // A first settings change must not redraw widgets that already use their own style.
                    val environment = widgetEnvironmentHash(context, weather.units, weather.systemIs24)
                    val hash = hashOf(environment, weather.placeId, weather.config.background.name, weather.contentHash(kind))
                    prefs.edit().putInt(key, hash).apply()
                }
            }
        }

    internal suspend fun remove(context: Context, widgetId: Int) = withContext(Dispatchers.IO) {
        updateLock.withLock {
            WidgetConfig.remove(context, widgetId)
            revisions.update { it - widgetId }
        }
    }

    /** Enqueue unique periodic RefreshWorker with the interval from settings (KEEP unless interval changed → UPDATE). */
    @Synchronized
    fun schedule(context: Context): Unit {
        val manager = AppWidgetManager.getInstance(context)
        val hasWidgets = manager.getInstalledProvidersForPackage(context.packageName, null)
            .any { manager.getAppWidgetIds(it.provider).isNotEmpty() }
        if (hasWidgets) watchWidgetConfiguration(context.applicationContext)
        val prefs = widgetPreferences(context)
        val interval = if (hasWidgets) SettingsStore.get(context).refreshMinutes else 0
        val lastInterval = prefs.getInt("refresh_minutes", 0)
        if (requestedInterval == interval || (requestedInterval == null && interval == 0 && lastInterval == 0)) return
        val previousRequest = requestedInterval
        requestedInterval = interval
        val requestNumber = ++scheduleRequestNumber
        val work = WorkManager.getInstance(context)
        val result = if (interval == 0) {
            work.cancelUniqueWork(PERIODIC_REFRESH).result
        } else {
            val policy = if (interval == (previousRequest ?: lastInterval)) {
                ExistingPeriodicWorkPolicy.KEEP
            } else {
                ExistingPeriodicWorkPolicy.UPDATE
            }
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(interval.toLong(), TimeUnit.MINUTES)
                .setConstraints(connected)
                .build()
            work.enqueueUniquePeriodicWork(PERIODIC_REFRESH, policy, request).result
        }
        result.addListener({
            synchronized(this) {
                if (requestNumber == scheduleRequestNumber) {
                    if (runCatching { result.get() }.isSuccess) {
                        prefs.edit().putInt("refresh_minutes", interval).apply()
                    } else {
                        requestedInterval = null
                    }
                }
            }
        }, Runnable::run)
    }

    /** One-off immediate refresh (expedited where allowed). */
    fun refreshNow(context: Context): Unit {
        val request = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setConstraints(connected)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "widget_refresh_${AppWidgetManager.INVALID_APPWIDGET_ID}",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private var requestedInterval: Int? = null
    private var scheduleRequestNumber = 0
    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
}

private const val WIDGET_ID = "app_widget_id"
private const val WIDGET_MAX_AGE = 30 * 60_000L
private const val PERIODIC_REFRESH = "widget_periodic_refresh"

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val widgetId = inputData.getInt(WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val force = widgetId != AppWidgetManager.INVALID_APPWIDGET_ID
        val ids = WidgetKind.entries.flatMap { it.ids(context).asList() }
        val targets = if (force) ids.filter { it == widgetId } else ids
        if (targets.isEmpty()) return@withContext Result.success()

        val selections = targets.map { WidgetConfig.get(context, it).placeId }.distinct()
        if (Place.CURRENT_ID in selections &&
            (force || WeatherRepository.isStale(context, Place.CURRENT_ID, WIDGET_MAX_AGE)) &&
            LocationProvider.hasPermission(context)
        ) {
            val failure = LocationProvider.locate(context).exceptionOrNull()
            if (failure is CancellationException) throw failure
        }
        val places = selections.mapNotNull { resolveWidgetPlace(context, it) }.distinctBy { it.id }
        var refreshFailed = false
        for (place in places) {
            if (force || WeatherRepository.isStale(context, place.id, WIDGET_MAX_AGE)) {
                val failure = WeatherRepository.refresh(context, place, force = force).exceptionOrNull()
                if (failure is CancellationException) throw failure
                if (failure != null) refreshFailed = true
            }
        }
        WidgetUpdater.updateAll(context)
        if (refreshFailed && runAttemptCount < 2) Result.retry() else Result.success()
    }

    // WorkManager uses a foreground service for expedited work before Android 12.
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = "widget_refresh"
        manager.createNotificationChannel(
            NotificationChannel(channel, context.getString(R.string.widget_refresh), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_refresh)
            .setContentTitle(context.getString(R.string.widget_refreshing))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
        return ForegroundInfo(id.hashCode() and Int.MAX_VALUE, notification)
    }
}
