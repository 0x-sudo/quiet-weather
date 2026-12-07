package dev.quietweather.data

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import dev.quietweather.data.prefs.locateDevice
import dev.quietweather.model.DistanceUnit
import dev.quietweather.model.Place
import dev.quietweather.model.PrecipUnit
import dev.quietweather.model.PressureUnit
import dev.quietweather.model.TempUnit
import dev.quietweather.model.UnitPrefs
import dev.quietweather.model.WindUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale
import kotlin.enums.enumEntries

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class ColorSource { DYNAMIC, WEATHER, PRESET }
enum class Palette { SKY, SUNSET, FOREST, LAVENDER, SAND, MONO }
enum class WidgetBackgroundStyle { SOLID, TRANSLUCENT, TRANSPARENT }

enum class ForecastModel(val apiValue: String) {
    BEST_MATCH("best_match"),
    ECMWF("ecmwf_ifs025"),
    GFS("gfs_seamless"),
    ICON("icon_seamless"),
    GEM("gem_seamless"),
    METEO_FRANCE("meteofrance_seamless"),
    UK_MET_OFFICE("ukmo_seamless"),
    JMA("jma_seamless"),
}

enum class HomeSection { ALERTS, NOWCAST, HOURLY, DAILY, AIR_QUALITY, DETAILS, SUN_MOON, RADAR }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val colorSource: ColorSource = ColorSource.DYNAMIC,
    val palette: Palette = Palette.SKY,
    val pureBlack: Boolean = false,
    val animations: Boolean = true,
    val units: UnitPrefs = UnitPrefs(),
    val model: ForecastModel = ForecastModel.BEST_MATCH,
    /** Visible sections in display order. Missing = hidden. */
    val sections: List<HomeSection> = HomeSection.entries.toList(),
    /** Widget/background refresh interval. One of 30, 60, 120, 180. */
    val refreshMinutes: Int = 60,
    val useCurrentLocation: Boolean = true,
    val widgetBackgroundStyle: WidgetBackgroundStyle = WidgetBackgroundStyle.SOLID,
)

/**
 * SharedPreferences-backed. Thread-safe. Lazily initialised from any entry point (activity, widget, worker).
 * Unit defaults: region of the current location, else the phone's format region (US/LR/MM → °F, mph, in, inHg, mi).
 */
object SettingsStore {
    /** Await before first composition. Publishes the real saved values, including location opt-out. */
    suspend fun preload(context: Context): Unit = withContext(Dispatchers.IO) {
        settings(context)
        PlacesStore.places(context)
        AppearancePrefs.settings(context)
    }

    fun settings(context: Context): StateFlow<AppSettings> = synchronized(Preferences) {
        Preferences.settings(context).state
    }

    fun get(context: Context): AppSettings = settings(context).value

    fun update(context: Context, transform: (AppSettings) -> AppSettings): Unit = synchronized(Preferences) {
        Preferences.settings(context).update(transform)
    }
}

/**
 * Saved places (ordered). The current-location place (id = Place.CURRENT_ID) is stored separately with its last
 * known coordinates and is listed first when AppSettings.useCurrentLocation is true.
 */
object PlacesStore {
    /** Ordered list as shown on Home (current location first when enabled and known). */
    fun places(context: Context): StateFlow<List<Place>> = synchronized(Preferences) {
        Preferences.places(context).state
    }

    fun all(context: Context): List<Place> = places(context).value

    fun find(context: Context, id: String): Place? = synchronized(Preferences) {
        val places = Preferences.places(context)
        if (id == Place.CURRENT_ID) places.current else places.saved.firstOrNull { it.id == id }
    }

    fun add(context: Context, place: Place): Unit = synchronized(Preferences) {
        if (place.id.isBlank() || place.id == Place.CURRENT_ID || place.isCurrentLocation) return
        if (!place.hasValidCoordinates()) return
        val places = Preferences.places(context)
        val distance = FloatArray(1)
        val duplicate = places.saved.any { saved ->
            if (saved.id == place.id) return@any true
            Location.distanceBetween(saved.latitude, saved.longitude, place.latitude, place.longitude, distance)
            distance[0] <= 1_000f
        }
        if (duplicate) return
        places.save(places.saved + place)
    }

    fun remove(context: Context, id: String): Unit = synchronized(Preferences) {
        val places = Preferences.places(context)
        places.save(places.saved.filterNot { it.id == id })
    }

    fun move(context: Context, fromIndex: Int, toIndex: Int): Unit = synchronized(Preferences) {
        val places = Preferences.places(context)
        if (fromIndex == toIndex || fromIndex !in places.saved.indices || toIndex !in places.saved.indices) return
        val reordered = places.saved.toMutableList()
        reordered.add(toIndex, reordered.removeAt(fromIndex))
        places.save(reordered)
    }

    /** Save last known current location (or null to clear). */
    fun setCurrent(context: Context, place: Place?): Unit = synchronized(Preferences) {
        if (place != null && !place.hasValidCoordinates()) return
        Preferences.places(context).saveCurrent(place?.copy(id = Place.CURRENT_ID, isCurrentLocation = true))
        place?.countryCode?.let { Preferences.settings(context).setRegion(it) }
    }
}

/**
 * Framework LocationManager only (no Play Services). Coarse is enough.
 */
object LocationProvider {
    val permissions: Array<String> get() = arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Get a fresh-ish fix (last known if < 30 min old, else getCurrentLocation with 15 s timeout),
     * reverse geocode the name, save it via PlacesStore.setCurrent, and return it.
     */
    suspend fun locate(context: Context): Result<Place> = locateDevice(context.applicationContext)
}

// A single lock keeps settings changes and the visible place list in sync.
private object Preferences {
    private var settings: StoredSettings? = null
    private var places: StoredPlaces? = null

    fun settings(context: Context): StoredSettings = settings ?: StoredSettings(
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE),
    ).also { settings = it }

    fun places(context: Context): StoredPlaces = places ?: StoredPlaces(
        context.applicationContext.getSharedPreferences("places", Context.MODE_PRIVATE),
        settings(context).state.value.useCurrentLocation,
    ).also { places = it }

    fun showCurrentLocation(show: Boolean) {
        places?.showCurrentLocation(show)
    }
}

private class StoredSettings(private val prefs: SharedPreferences) {
    // Unit defaults follow the region where the user actually is (from current location), falling back to the
    // phone's format region. Units the user picked explicitly are stored and always win.
    private var defaults = defaultsFor(prefs.getString(KEY_REGION, null) ?: Locale.getDefault(Locale.Category.FORMAT).country)

    fun setRegion(countryCode: String) {
        val code = countryCode.uppercase(Locale.ROOT)
        if (code.length != 2 || prefs.getString(KEY_REGION, null) == code) return
        defaults = defaultsFor(code)
        prefs.edit().putString(KEY_REGION, code).apply()
        publish(read())
    }
    private val flow = MutableStateFlow(defaults)
    val state = flow.asStateFlow()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        synchronized(Preferences) { publish(read()) }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
        publish(read())
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val before = read()
        val after = transform(before)
        if (before != after) {
            prefs.edit().apply {
                if (before.themeMode != after.themeMode) putString("themeMode", after.themeMode.name)
                if (before.colorSource != after.colorSource) putString("colorSource", after.colorSource.name)
                if (before.palette != after.palette) putString("palette", after.palette.name)
                if (before.pureBlack != after.pureBlack) putBoolean("pureBlack", after.pureBlack)
                if (before.animations != after.animations) putBoolean("animations", after.animations)
                if (before.model != after.model) putString("model", after.model.name)
                if (before.sections != after.sections) putString("sections", after.sections.joinToString(",") { it.name })
                if (before.refreshMinutes != after.refreshMinutes) putInt("refreshMinutes", after.refreshMinutes)
                if (before.useCurrentLocation != after.useCurrentLocation) {
                    putBoolean("useCurrentLocation", after.useCurrentLocation)
                }
                if (before.units != after.units) putUnits(before.units, after.units)
                if (before.widgetBackgroundStyle != after.widgetBackgroundStyle) {
                    putString("widgetBackgroundStyle", after.widgetBackgroundStyle.name)
                }
            }.apply()
        }
        publish(read())
    }

    private fun publish(settings: AppSettings) {
        flow.value = settings
        Preferences.showCurrentLocation(flow.value.useCurrentLocation)
    }

    private fun read(): AppSettings {
        val values = prefs.all
        return AppSettings(
            themeMode = values.enum("themeMode", defaults.themeMode),
            colorSource = values.enum("colorSource", defaults.colorSource),
            palette = values.enum("palette", defaults.palette),
            pureBlack = values["pureBlack"] as? Boolean ?: defaults.pureBlack,
            animations = values["animations"] as? Boolean ?: defaults.animations,
            units = UnitPrefs(
                temp = values.enum("temp", defaults.units.temp),
                wind = values.enum("wind", defaults.units.wind),
                precip = values.enum("precip", defaults.units.precip),
                pressure = values.enum("pressure", defaults.units.pressure),
                distance = values.enum("distance", defaults.units.distance),
                clock24 = values["clock24"] as? Boolean,
            ),
            model = values.enum("model", defaults.model),
            sections = (values["sections"] as? String)?.split(',')?.mapNotNull { name ->
                HomeSection.entries.firstOrNull { it.name == name }
            } ?: defaults.sections,
            refreshMinutes = when (val minutes = values["refreshMinutes"] as? Int) {
                30, 60, 120, 180 -> minutes
                else -> defaults.refreshMinutes
            },
            useCurrentLocation = values["useCurrentLocation"] as? Boolean ?: defaults.useCurrentLocation,
            widgetBackgroundStyle = values.enum("widgetBackgroundStyle", defaults.widgetBackgroundStyle),
        )
    }
}

private const val KEY_REGION = "unitRegion"

private fun defaultsFor(country: String) = AppSettings(
    colorSource = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ColorSource.DYNAMIC else ColorSource.PRESET,
    units = when (country.uppercase(Locale.ROOT)) {
        "US", "LR", "MM" -> UnitPrefs(TempUnit.F, WindUnit.MPH, PrecipUnit.IN, PressureUnit.INHG, DistanceUnit.MI)
        "GB" -> UnitPrefs(wind = WindUnit.MPH, distance = DistanceUnit.MI)
        else -> UnitPrefs()
    },
)

private inline fun <reified E : Enum<E>> Map<String, *>.enum(key: String, default: E): E =
    enumEntries<E>().firstOrNull { it.name == this[key] } ?: default

private fun SharedPreferences.Editor.putUnits(before: UnitPrefs, after: UnitPrefs) {
    if (before.temp != after.temp) putString("temp", after.temp.name)
    if (before.wind != after.wind) putString("wind", after.wind.name)
    if (before.precip != after.precip) putString("precip", after.precip.name)
    if (before.pressure != after.pressure) putString("pressure", after.pressure.name)
    if (before.distance != after.distance) putString("distance", after.distance.name)
    if (before.clock24 != after.clock24) {
        val clock24 = after.clock24
        if (clock24 == null) remove("clock24") else putBoolean("clock24", clock24)
    }
}

private class StoredPlaces(private val prefs: SharedPreferences, private var showCurrent: Boolean) {
    var saved: List<Place>
        private set
    var current: Place?
        private set

    init {
        val values = prefs.all
        saved = readSaved(values["saved"] as? String)
        current = (values["current"] as? String)?.let { json ->
            readJson { JSONObject(json).toPlace()?.copy(id = Place.CURRENT_ID, isCurrentLocation = true) }
        }
    }

    private val flow = MutableStateFlow(visiblePlaces())
    val state = flow.asStateFlow()

    fun save(places: List<Place>) {
        if (saved == places) return
        prefs.edit().putString("saved", JSONArray(places.map { it.toJson() }).toString()).apply()
        saved = places
        flow.value = visiblePlaces()
    }

    fun saveCurrent(place: Place?) {
        if (current == place) return
        prefs.edit().putString("current", place?.toJson()?.toString()).apply()
        current = place
        flow.value = visiblePlaces()
    }

    fun showCurrentLocation(show: Boolean) {
        if (showCurrent == show) return
        showCurrent = show
        flow.value = visiblePlaces()
    }

    private fun visiblePlaces(): List<Place> = current?.takeIf { showCurrent }?.let { listOf(it) + saved } ?: saved
}

private fun readSaved(json: String?): List<Place> {
    val array = json?.let { readJson { JSONArray(it) } } ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        array.optJSONObject(index)?.toPlace()?.takeUnless { it.id == Place.CURRENT_ID }
    }
}

private inline fun <T> readJson(read: () -> T): T? = try {
    read()
} catch (_: JSONException) {
    null
}

private fun Place.hasValidCoordinates(): Boolean = latitude in -90.0..90.0 && longitude in -180.0..180.0

private fun JSONObject.toPlace(): Place? {
    val id = opt("id") as? String ?: return null
    val name = opt("name") as? String ?: return null
    return Place(
        id = id,
        name = name,
        region = opt("region") as? String,
        country = opt("country") as? String,
        countryCode = opt("countryCode") as? String,
        latitude = optDouble("latitude"),
        longitude = optDouble("longitude"),
        timezone = opt("timezone") as? String,
    ).takeIf { id.isNotBlank() && it.hasValidCoordinates() }
}

private fun Place.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("region", region)
    .put("country", country)
    .put("countryCode", countryCode)
    .put("latitude", latitude)
    .put("longitude", longitude)
    .put("timezone", timezone)
