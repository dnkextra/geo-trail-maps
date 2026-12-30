package org.geotrailmaps.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.geotrailmaps.render.BasemapSource
import org.geotrailmaps.render.CustomBasemap
import org.geotrailmaps.render.Tile
import org.json.JSONArray
import org.json.JSONObject

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _coordinateFormat = MutableStateFlow(
        enumOrDefault(prefs.getString("coordinateFormat", null), CoordinateFormat.DECIMAL),
    )
    val coordinateFormat: StateFlow<CoordinateFormat> = _coordinateFormat

    private val _units = MutableStateFlow(enumOrDefault(prefs.getString("units", null), Units.METRIC))
    val units: StateFlow<Units> = _units

    private val _customBasemaps = MutableStateFlow(loadCustomBasemaps())
    /** Background map sources the user added. */
    val customBasemaps: StateFlow<List<CustomBasemap>> = _customBasemaps

    private val _basemaps = MutableStateFlow(BasemapSource.builtIn + _customBasemaps.value.map { it.toSource() })
    /** Every background map that can be chosen: the built-in ones, then the user's own. */
    val basemaps: StateFlow<List<BasemapSource>> = _basemaps

    private var defaultBasemapId = prefs.getString("basemapSource", null) ?: BasemapSource.OSM.id
    private val _defaultBasemap = MutableStateFlow(_basemaps.value.firstOrNull { it.id == defaultBasemapId })
    /**
     * The background map set in Settings (null = none): what a map gets the first time it's
     * opened. After that each map keeps its own ([MapEntry.basemap]).
     */
    val defaultBasemap: StateFlow<BasemapSource?> = _defaultBasemap

    fun setDefaultBasemap(value: BasemapSource?) {
        defaultBasemapId = value?.id ?: NO_BASEMAP
        prefs.edit { putString("basemapSource", defaultBasemapId) }
        _defaultBasemap.value = value
    }

    /** Adds a custom source, or replaces the one with the same id. */
    fun saveCustomBasemap(source: CustomBasemap) {
        val list = _customBasemaps.value
        setCustomBasemaps(if (list.any { it.id == source.id }) list.map { if (it.id == source.id) source else it } else list + source)
    }

    /** Maps using it, and the default if it was this one, fall back to no background. */
    fun deleteCustomBasemap(id: String) = setCustomBasemaps(_customBasemaps.value.filter { it.id != id })

    private fun setCustomBasemaps(list: List<CustomBasemap>) {
        val json = JSONArray()
        for (c in list) {
            json.put(
                JSONObject().put("id", c.id).put("name", c.name).put("url", c.urlTemplate)
                    .put("attribution", c.attribution).put("maxZoom", c.maxZoom),
            )
        }
        prefs.edit { putString("customBasemaps", json.toString()) }
        _customBasemaps.value = list
        _basemaps.value = BasemapSource.builtIn + list.map { it.toSource() }
        _defaultBasemap.value = _basemaps.value.firstOrNull { it.id == defaultBasemapId }
    }

    private fun loadCustomBasemaps(): List<CustomBasemap> = runCatching {
        val json = JSONArray(prefs.getString("customBasemaps", null) ?: return emptyList())
        List(json.length()) {
            val o = json.getJSONObject(it)
            CustomBasemap(o.getString("id"), o.getString("name"), o.getString("url"), o.optString("attribution"), o.optInt("maxZoom", Tile.MAX_ZOOM))
        }
    }.getOrDefault(emptyList())

    private val _recentIcons = MutableStateFlow(
        prefs.getString("recentIcons", null)?.let { s -> runCatching { JSONArray(s).let { a -> List(a.length()) { a.getString(it) } } }.getOrNull() }.orEmpty(),
    )
    /** Point icons in the order they were last used, most recent first. */
    val recentIcons: StateFlow<List<String>> = _recentIcons

    fun iconUsed(icon: String) {
        val list = PointIcons.used(_recentIcons.value, icon)
        prefs.edit { putString("recentIcons", JSONArray(list).toString()) }
        _recentIcons.value = list
    }

    init {
        // Names typed were once counted here for suggestions; they now come from the features themselves.
        if (prefs.contains("nameCounts")) prefs.edit { remove("nameCounts") }
        // Drawn features once started with the last choice made; they now start with the open map.
        if (prefs.contains("newFeatureScope")) prefs.edit { remove("newFeatureScope") }
    }

    /** Whether Layers has once explained the icon toggles on its layers' lines. */
    var iconTogglesHintShown: Boolean
        get() = prefs.getBoolean("iconTogglesHintShown", false)
        set(value) = prefs.edit { putBoolean("iconTogglesHintShown", value) }

    /** Whether the "tap to show controls" hint has been shown once. */
    var fullscreenHintShown: Boolean
        get() = prefs.getBoolean("fullscreenHintShown", false)
        set(value) = prefs.edit { putBoolean("fullscreenHintShown", value) }

    /** Whether the notice about what routes can get wrong has been acknowledged. */
    var routeNoticeShown: Boolean
        get() = prefs.getBoolean("routeNoticeShown", false)
        set(value) = prefs.edit { putBoolean("routeNoticeShown", value) }

    /** How many times starting navigation has listed the buzzes (it stops after a few). */
    var buzzLegendShown: Int
        get() = prefs.getInt("buzzLegendShown", 0)
        set(value) = prefs.edit { putInt("buzzLegendShown", value) }

    /** Whether the last file imported was kept with all maps: the next one starts the same way. */
    var importToAllMaps: Boolean
        get() = prefs.getBoolean("importToAllMaps", false)
        set(value) = prefs.edit { putBoolean("importToAllMaps", value) }

    private val _showNearby = MutableStateFlow(prefs.getBoolean("showNearby", true))
    /** Whether a map also shows the features kept with other maps that come near it (see [nearbyPart]), and routes there use their trails. */
    val showNearby: StateFlow<Boolean> = _showNearby

    fun setShowNearby(value: Boolean) {
        prefs.edit { putBoolean("showNearby", value) }
        _showNearby.value = value
    }

    private val _googleBackup = MutableStateFlow(prefs.getBoolean(GOOGLE_BACKUP, false))
    /** Whether Android may back the app up to the user's Google account (see [AppBackupAgent]). Off unless turned on, for privacy. */
    val googleBackup: StateFlow<Boolean> = _googleBackup

    fun setGoogleBackup(value: Boolean) {
        prefs.edit { putBoolean(GOOGLE_BACKUP, value) }
        _googleBackup.value = value
    }

    private val _reopenLastMap = MutableStateFlow(prefs.getBoolean("reopenLastMap", true))
    /** Whether the app starts on the map left open last time, when you're on or near it. */
    val reopenLastMap: StateFlow<Boolean> = _reopenLastMap

    fun setReopenLastMap(value: Boolean) {
        prefs.edit { putBoolean("reopenLastMap", value) }
        _reopenLastMap.value = value
    }

    private val _useWhileLocked = MutableStateFlow(prefs.getBoolean("useWhileLocked", false))
    /** Whether the app shows over the lock screen while recording or navigating: see [org.geotrailmaps.ScreenLock]. */
    val useWhileLocked: StateFlow<Boolean> = _useWhileLocked

    fun setUseWhileLocked(value: Boolean) {
        prefs.edit { putBoolean("useWhileLocked", value) }
        _useWhileLocked.value = value
    }

    /** The map open when the app was last used; null if it was left on another screen. */
    var lastOpenMap: String?
        get() = prefs.getString("lastOpenMap", null)
        set(value) = prefs.edit { putString("lastOpenMap", value) }

    private val _mapSort = MutableStateFlow(enumOrDefault(prefs.getString("mapSort", null), MapSort.NAME))
    val mapSort: StateFlow<MapSort> = _mapSort

    fun setMapSort(value: MapSort) {
        prefs.edit { putString("mapSort", value.name) }
        _mapSort.value = value
    }

    fun setCoordinateFormat(value: CoordinateFormat) {
        prefs.edit { putString("coordinateFormat", value.name) }
        _coordinateFormat.value = value
    }

    fun setUnits(value: Units) {
        prefs.edit { putString("units", value.name) }
        _units.value = value
    }

    private val _trackAccuracy = MutableStateFlow(enumOrDefault(prefs.getString("trackAccuracy", null), TrackAccuracy.NORMAL))
    /** Read by the recorder for each fix, so a change applies to a recording already running. */
    val trackAccuracy: StateFlow<TrackAccuracy> = _trackAccuracy

    fun setTrackAccuracy(value: TrackAccuracy) {
        prefs.edit { putString("trackAccuracy", value.name) }
        _trackAccuracy.value = value
    }

    private val _routeMargin = MutableStateFlow(prefs.getInt("routeMargin", DEFAULT_MARGIN_M))
    /** How far (m) from a Live Route still counts as on it. */
    val routeMargin: StateFlow<Int> = _routeMargin

    fun setRouteMargin(value: Int) {
        prefs.edit { putInt("routeMargin", value) }
        _routeMargin.value = value
    }

    private val _alertsWhen = MutableStateFlow(enumOrDefault(prefs.getString("alertsWhen", null), AlertsWhen.OFF))
    /** When every Alert works: the one setting for all of them. */
    val alertsWhen: StateFlow<AlertsWhen> = _alertsWhen

    fun setAlertsWhen(value: AlertsWhen) {
        prefs.edit { putString("alertsWhen", value.name) }
        _alertsWhen.value = value
    }

    private val _alertsOffMaps = MutableStateFlow(prefs.getStringSet("alertsOffMaps", null).orEmpty().toSet())
    /** Maps whose own Alerts are all off, whatever each one's switch says. */
    val alertsOffMaps: StateFlow<Set<String>> = _alertsOffMaps

    fun setMapAlertsOn(id: String, on: Boolean) {
        val off = if (on) _alertsOffMaps.value - id else _alertsOffMaps.value + id
        prefs.edit { putStringSet("alertsOffMaps", off) }
        _alertsOffMaps.value = off
    }

    /** Whether how Alerts use battery has been explained: see AlertBatteryDialog. */
    var alertBatteryShown: Boolean
        get() = prefs.getBoolean("alertBatteryShown", false)
        set(value) = prefs.edit { putBoolean("alertBatteryShown", value) }

    private val buzzSwitches = BuzzSwitch.entries.associateWith { MutableStateFlow(prefs.getBoolean(it.key, it.default)) }

    fun buzzes(switch: BuzzSwitch): StateFlow<Boolean> = buzzSwitches.getValue(switch)

    fun setBuzzes(switch: BuzzSwitch, value: Boolean) {
        prefs.edit { putBoolean(switch.key, value) }
        buzzSwitches.getValue(switch).value = value
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default
}

const val DEFAULT_MARGIN_M = 25

/** The buzz switches in Settings, for navigation and Alerts alike. [key] is what each is stored under. */
enum class BuzzSwitch(val key: String, val label: String, val default: Boolean = true) {
    VIBRATE("buzzVibrate", "Vibrate"),
    SOUND("buzzSound", "Play a sound", default = false),
    ON_SILENT("buzzOnSilent", "Also on silent / Do Not Disturb"),
}

/** [ANY_TIME] can use GPS in the background by itself. [WHILE_ACTIVE]: only while recording or navigating, and not paused. */
enum class AlertsWhen(val label: String) {
    ANY_TIME("Always on"),
    WHILE_ACTIVE("While recording or navigating"),
    OFF("Off"),
}

/** In the "settings" preferences: see [Settings.googleBackup]. */
internal const val GOOGLE_BACKUP = "googleBackup"
