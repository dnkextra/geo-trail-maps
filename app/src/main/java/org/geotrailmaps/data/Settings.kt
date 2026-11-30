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

    private val _nameCounts = MutableStateFlow(
        prefs.getString("nameCounts", null)?.let { s ->
            runCatching { JSONObject(s).let { o -> o.keys().asSequence().associateWith { o.getInt(it) } } }.getOrNull()
        }.orEmpty(),
    )
    /** How often each name has been given to a point, on any map: see [PointNames]. */
    val nameCounts: StateFlow<Map<String, Int>> = _nameCounts

    fun nameUsed(name: String) {
        val counts = PointNames.used(_nameCounts.value, name)
        if (counts == _nameCounts.value) return
        prefs.edit { putString("nameCounts", JSONObject(counts).toString()) }
        _nameCounts.value = counts
    }

    /** Whether the "tap to show controls" hint has been shown once. */
    var fullscreenHintShown: Boolean
        get() = prefs.getBoolean("fullscreenHintShown", false)
        set(value) = prefs.edit { putBoolean("fullscreenHintShown", value) }

    /** Whether the notice about what routes can get wrong has been acknowledged. */
    var routeNoticeShown: Boolean
        get() = prefs.getBoolean("routeNoticeShown", false)
        set(value) = prefs.edit { putBoolean("routeNoticeShown", value) }

    private val _reopenLastMap = MutableStateFlow(prefs.getBoolean("reopenLastMap", true))
    /** Whether the app starts on the map left open last time, when you're on or near it. */
    val reopenLastMap: StateFlow<Boolean> = _reopenLastMap

    fun setReopenLastMap(value: Boolean) {
        prefs.edit { putBoolean("reopenLastMap", value) }
        _reopenLastMap.value = value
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

    private val _includeWayBack = MutableStateFlow(prefs.getBoolean("includeWayBack", false))
    /** A Live Route's distance left always includes getting (back) to it. */
    val includeWayBack: StateFlow<Boolean> = _includeWayBack

    fun setIncludeWayBack(value: Boolean) {
        prefs.edit { putBoolean("includeWayBack", value) }
        _includeWayBack.value = value
    }

    private val _autoReroute = MutableStateFlow(prefs.getBoolean("autoReroute", false))
    /** Looking at the map while off a Live Route finds a way to its next Stop. */
    val autoReroute: StateFlow<Boolean> = _autoReroute

    fun setAutoReroute(value: Boolean) {
        prefs.edit { putBoolean("autoReroute", value) }
        _autoReroute.value = value
    }

    private val _alertsOn = MutableStateFlow(prefs.getBoolean("alertsOn", false))
    /** The main switch for every Alert. */
    val alertsOn: StateFlow<Boolean> = _alertsOn

    fun setAlertsOn(value: Boolean) {
        prefs.edit { putBoolean("alertsOn", value) }
        _alertsOn.value = value
    }

    private val _alertsOnlyDuring = MutableStateFlow(prefs.getBoolean("alertsOnlyDuring", false))
    /** Alerts only work while recording or navigating (not paused), so they never use GPS by themselves. */
    val alertsOnlyDuring: StateFlow<Boolean> = _alertsOnlyDuring

    fun setAlertsOnlyDuring(value: Boolean) {
        prefs.edit { putBoolean("alertsOnlyDuring", value) }
        _alertsOnlyDuring.value = value
    }

    /** Whether how Alerts use battery has been explained: see AlertBatteryDialog. */
    var alertBatteryShown: Boolean
        get() = prefs.getBoolean("alertBatteryShown", false)
        set(value) = prefs.edit { putBoolean("alertBatteryShown", value) }

    /** The last map opened, whose own Alerts work; unlike [lastOpenMap], kept when it's closed. */
    var alertMap: String?
        get() = prefs.getString("alertMap", null)
        set(value) = prefs.edit { putString("alertMap", value) }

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

/** What buzzes, in Settings. [key] is what it's stored under. */
enum class BuzzSwitch(val key: String, val label: String, val default: Boolean = true) {
    LIVE_ROUTE("buzzLiveRoute", "Live route"),
    ALERTS("buzzAlerts", "Alerts"),
    GPS_LOST("buzzGpsLost", "GPS lost"),
    SOUND("buzzSound", "Play a sound with each buzz", default = false),
    ON_SILENT("buzzOnSilent", "Buzz on silent / Do Not Disturb"),
}
