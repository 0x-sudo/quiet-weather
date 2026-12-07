package dev.quietweather.ui.radar

import android.content.Context
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.util.AtomicFile
import dev.quietweather.data.MapSettings
import dev.quietweather.map.RainViewerTiles
import dev.quietweather.map.MapResources
import dev.quietweather.map.requestMapText
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

internal const val RADAR_TILE_SIZE = 512

internal data class RadarFrame(val epochSeconds: Long, val tileRoot: String) {
    fun tileUrl(settings: MapSettings): String {
        val smooth = if (settings.smooth) 1 else 0
        val snow = if (settings.snow) 1 else 0
        return "$tileRoot/$RADAR_TILE_SIZE/{z}/{x}/{y}/${settings.radarColorScheme.id}/${smooth}_$snow.png"
    }
}

internal class RadarStore private constructor(context: Context) : ComponentCallbacks2 {
    private data class Manifest(val frames: List<RadarFrame>, val savedAt: Long)

    private val manifestLock = Mutex()
    // Keep using the previous manifest so upgrades can show saved frames offline.
    private val manifestFile by lazy { AtomicFile(File(context.cacheDir, "tiles/radar.json")) }
    @Volatile private var manifest: Manifest? = null

    init { context.registerComponentCallbacks(this) }

    override fun onTrimMemory(level: Int) {
        MapResources.trim()
        clearRadarPreview()
        clearRadarStyles()
    }
    @Deprecated("Legacy Android memory callback")
    override fun onLowMemory() = onTrimMemory(0)
    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    suspend fun savedFrames(): List<RadarFrame>? = manifest?.frames ?: withContext(Dispatchers.IO) {
        manifestLock.withLock {
            if (manifest == null) {
                val savedAt = manifestFile.baseFile.lastModified()
                manifest = manifestFile.readTextOrNull()?.let(::parseFrames)?.let { Manifest(it, savedAt) }
            }
            manifest?.frames
        }
    }

    suspend fun frames(): List<RadarFrame>? = withContext(Dispatchers.IO) {
        manifestLock.withLock {
            val saved = manifest
            if (saved != null && System.currentTimeMillis() - saved.savedAt in 0 until FRAME_REFRESH_MS) {
                return@withLock saved.frames
            }
            RainViewerTiles.awaitSlot()
            val text = requestMapText(MANIFEST_URL, 64 * 1024) {
                RainViewerTiles.rateLimited(it)
            } ?: return@withLock null
            val frames = parseFrames(text) ?: return@withLock null
            currentCoroutineContext().ensureActive()
            manifest = Manifest(frames, System.currentTimeMillis())
            manifestFile.writeTextIfPossible(text)
            frames
        }
    }

    private fun parseFrames(text: String): List<RadarFrame>? = try {
        val document = JSONObject(text)
        val host = document.getString("host").trimEnd('/')
        require(host == "https://tilecache.rainviewer.com")
        val past = document.getJSONObject("radar").getJSONArray("past")
        buildList {
            for (index in 0 until past.length()) {
                val entry = past.optJSONObject(index) ?: continue
                val path = entry.optString("path")
                val time = entry.optLong("time")
                if (time in 1..9_999_999_999L && FRAME_PATH.matches(path)) {
                    add(RadarFrame(time, host + path))
                }
            }
        }.distinctBy(RadarFrame::epochSeconds).sortedBy(RadarFrame::epochSeconds).takeIf { it.isNotEmpty() }
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    companion object {
        internal const val FRAME_REFRESH_MS = 5 * 60 * 1000L
        private const val MANIFEST_URL = "https://api.rainviewer.com/public/weather-maps.json"
        private val FRAME_PATH = Regex("/v2/radar/[a-zA-Z0-9_-]{1,80}")
        private var instance: RadarStore? = null

        @Synchronized
        fun get(context: Context): RadarStore =
            instance ?: RadarStore(context.applicationContext).also { instance = it }
    }
}

internal fun AtomicFile.readTextOrNull(): String? = try {
    readFully().toString(Charsets.UTF_8)
} catch (_: IOException) {
    null
}

internal fun AtomicFile.writeTextIfPossible(text: String) {
    val output = try {
        startWrite()
    } catch (_: IOException) {
        return
    }
    try {
        output.write(text.toByteArray(Charsets.UTF_8))
        finishWrite(output)
    } catch (_: IOException) {
        failWrite(output)
    }
}
