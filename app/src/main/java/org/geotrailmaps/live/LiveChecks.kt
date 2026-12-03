package org.geotrailmaps.live

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.geotrailmaps.data.BuzzSwitch
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.MapFeatures
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.writeTextAtomically
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.track.GpsService
import org.geotrailmaps.track.PausedRouteNotification
import org.geotrailmaps.track.TrackRecorder
import java.io.File
import java.util.UUID

/** The Live Route being navigated, and where someone is on it. */
data class LiveNow(
    val id: String,
    val route: LiveRoute,
    val progress: LiveProgress = LiveProgress(),
    val gpsLostMuted: Boolean = false,
    /** Its progress stays as it is, and it doesn't buzz or need GPS. */
    val paused: Boolean = false,
    /** It doesn't buzz at all. Alerts still do. */
    val muted: Boolean = false,
    /** A way back (or to the route) was removed, so no other is found automatically until they've been on the route. */
    val noReroute: Boolean = false,
) {
    /** Off the route, or yet to reach it, so rerouting should find a way there. */
    val needsReroute: Boolean get() = !paused && !noReroute &&
        (progress.where == Where.OFF || progress.where == Where.BEFORE && progress.wayBack == null)
}

/** Something that happened, for the Recent lists; [time] is the clock's, in epoch milliseconds. [route] is the Live Route it's about, if it is. */
data class RecentEvent(val time: Long, val text: String, val at: LatLon?, val route: String? = null)

/**
 * Checks Positions from [GpsService] against the Live Route and Alerts. Lives for the whole process, like
 * [org.geotrailmaps.track.TrackRecorder]. The rules are plain functions ([follow], [liveBuzz],
 * [slowCheck], [GpsWatch]): this keeps their state, saves it, and buzzes. Main thread only.
 */
object LiveChecks {
    private val _live = MutableStateFlow<LiveNow?>(null)
    val live: StateFlow<LiveNow?> = _live

    /** The Live Route, unless it's paused. */
    private val following: LiveNow? get() = _live.value?.takeIf { !it.paused }

    /** There's a Live Route, and it isn't paused. */
    val navigating: Boolean get() = following != null

    private val _recent = MutableStateFlow<List<RecentEvent>>(emptyList())
    /** The last [MAX_RECENT] events on the Live Route, and as many others (Alerts), newest first. */
    val recent: StateFlow<List<RecentEvent>> = _recent

    /** Stop navigating was pressed in the notification: the app asks, as it can't there. */
    val stopAsked = MutableStateFlow(false)

    private val _alerts = MutableStateFlow<Map<String, Alert>>(emptyMap())
    /** Alerts by Feature id. One whose Feature has been deleted does nothing. */
    val alerts: StateFlow<Map<String, Alert>> = _alerts

    private lateinit var app: Context
    private lateinit var library: Lazy<MapLibrary>
    private lateinit var settings: Lazy<Settings>
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val routeFile get() = File(app.filesDir, "live-route.json")
    private val progressFile get() = File(app.filesDir, "live-progress.json")
    private val alertsFile get() = File(app.filesDir, "alerts.json")
    private val recentFile get() = File(app.filesDir, "recent-events.json")
    private var progressSavedAt = 0L
    /** When the Live Route started or was last resumed, on the clock Positions use: older ones, held in a batch, aren't for it. */
    private var startedAt = 0L

    private var lastUsable: CheckedPosition? = null
    private var staying: Staying? = null
    private var gps = GpsWatch()

    /** Call once at startup; brings back the Live Route and recent events. GPS starts once the app is open. */
    fun init(context: Context, settings: Lazy<Settings>, library: Lazy<MapLibrary>) {
        app = context.applicationContext
        this.library = library
        this.settings = settings
        runCatching { if (recentFile.isFile) _recent.value = recentFromJson(recentFile.readText()) }
        runCatching {
            if (alertsFile.isFile) alertsFromJson(alertsFile.readText()).let { saved ->
                _alerts.value = saved.mapValues { it.value.first }
                alertProgress = saved.mapNotNull { (id, a) -> a.second?.let { id to AlertProgress(it) } }.toMap()
            }
        }
        val (id, route) = runCatching { routeFromJson(routeFile.readText()) }.getOrNull() ?: return
        _live.value = runCatching { liveFromJson(id, route, progressFile.readText()) }.getOrDefault(LiveNow(id, route))
        if (!navigating) PausedRouteNotification.show(app)
    }

    /** Starts navigating [route], in place of any Live Route there is. */
    fun start(route: LiveRoute) {
        val live = LiveNow(UUID.randomUUID().toString(), route)
        forgetRouteEvents()
        _live.value = live
        stopAsked.value = false
        startFollowing()
        // First, so if this one can't be saved, the last one doesn't come back instead.
        writeScope.launch { routeFile.delete() }
        save(routeFile) { routeToJson(live.id, route) }
        saveProgress(live)
        GpsService.update(app)
    }

    /** From now on: what Positions said before doesn't count, including having been still. */
    private fun startFollowing() {
        gps = GpsWatch(waitingSince = gps.waitingSince)
        LiveNotifications.cancelGpsLost(app)
        PausedRouteNotification.cancel(app)
        startedAt = SystemClock.elapsedRealtime()
        staying = null
    }

    fun pause() {
        if (!navigating) return
        gps = GpsWatch(waitingSince = gps.waitingSince)
        LiveNotifications.cancelRoute(app)
        // With no last Position, resuming is like after a restart, however short the pause.
        change { it.copy(paused = true, progress = it.progress.copy(last = null)) }
        PausedRouteNotification.show(app)
    }

    /** Only while the app is open, as GPS may need to start. */
    fun resume() {
        if (_live.value?.paused != true) return
        startFollowing()
        change { it.copy(paused = false) }
    }

    /** They're only listed with their route, so they go with it. */
    private fun forgetRouteEvents() = setRecent(_recent.value.filter { it.route == null })

    fun stop() {
        forgetRouteEvents()
        _live.value = null
        stopAsked.value = false
        gps = GpsWatch(waitingSince = gps.waitingSince)
        LiveNotifications.cancelRoute(app)
        PausedRouteNotification.cancel(app)
        writeScope.launch {
            routeFile.delete()
            progressFile.delete()
        }
        GpsService.update(app)
    }

    /** Uses [wayBack] to get back to the route, or (null) removes the one there is. It counts as on straight away. */
    fun setWayBack(wayBack: WayBack?) = change { live ->
        val p = live.progress
        when {
            wayBack != null && p.where != Where.ON ->
                live.copy(progress = p.using(wayBack), noReroute = false)
            wayBack == null && p.wayBack != null ->
                live.copy(progress = p.copy(where = if (p.where == Where.WAY_BACK) Where.OFF else p.where, wayBack = null, leavingSince = null, joiningSince = null), noReroute = true)
            else -> live // back on the route meanwhile
        }
    }

    fun setMuted(muted: Boolean) = change { it.copy(muted = muted) }

    fun setGpsLostMuted(muted: Boolean) = change { it.copy(gpsLostMuted = muted) }

    private fun change(edit: (LiveNow) -> LiveNow) {
        val live = edit(_live.value ?: return)
        _live.value = live
        saveProgress(live)
        GpsService.update(app)
    }

    // ---------------------------------------------------------------- alerts

    /** Something that can fire now, where it's checked. */
    private class Target(val feature: Feature, val edge: AlertEdge)

    /** What [targets] were worked out from: compared by identity, as any change makes new ones. */
    private class TargetsFrom(val alerts: Map<String, Alert>, val global: MapFeatures, val local: MapFeatures?, val margin: Int) {
        fun same(o: TargetsFrom?) = o != null && alerts === o.alerts && global === o.global && local === o.local && margin == o.margin
    }

    private var targetsFrom: TargetsFrom? = null
    private var allTargets: Map<String, Target> = emptyMap()
    private var alertProgress: Map<String, AlertProgress> = emptyMap()
    /** Alerts only work while recording or navigating, and neither is happening. */
    private var alertsWaiting = false

    /** The Alerts that can fire at [time] (by the clock): those on global layers, and the last opened map's own. */
    private fun targets(time: Long = System.currentTimeMillis()): Map<String, Target> {
        val alerts = _alerts.value
        // Nothing is loaded for Alerts unless they're used.
        if (!settings.value.alertsOn.value || alerts.isEmpty()) return emptyMap()
        val track = TrackRecorder.state.value.takeIf { it.status == TrackRecorder.Status.RECORDING }
        val waiting = settings.value.alertsOnlyDuring.value && track == null && !navigating
        if (waiting && !alertsWaiting) {
            // They all start again next time: where someone was before doesn't count.
            alertProgress = emptyMap()
            targetsFrom = null
            saveAlerts()
        }
        alertsWaiting = waiting
        if (waiting) return emptyMap()
        val library = library.value
        val margin = settings.value.routeMargin.value
        val map = settings.value.alertMap?.takeIf { library.get(it) != null && it !in settings.value.alertsOffMaps.value }
        val from = TargetsFrom(alerts, library.global.value, map?.let(library::loadFeatures), margin)
        if (!from.same(targetsFrom)) {
            val old = allTargets
            allTargets = (from.local?.features.orEmpty() + from.global.features).mapNotNull { f ->
                val edge = alerts[f.id]?.let { alertEdge(f, it, margin.toDouble()) }
                if (edge == null) null else f.id to Target(f, edge)
            }.toMap()
            // A new place starts again: being there already doesn't fire.
            val now = SystemClock.elapsedRealtime()
            val before = alertProgress
            alertProgress = allTargets.mapValues { (id, t) ->
                val moved = old[id]?.let { it.feature.points != t.feature.points } == true
                before[id]?.takeIf { !moved } ?: AlertProgress(startedAt = now)
            }
            targetsFrom = from
            // So a side that's out of date doesn't come back after a restart.
            if (before.any { (id, p) -> p.side != null && alertProgress[id]?.side != p.side }) saveAlerts()
        }
        // A track being recorded is always where you are.
        return allTargets.filterKeys { id -> id != track?.trackId && alerts[id]?.canFire(time) == true }
    }

    /** Adds or changes a Feature's Alert, or (null) removes it. It starts again, so being there already doesn't fire. */
    fun setAlert(featureId: String, alert: Alert?) {
        alertProgress = alertProgress - featureId
        changeAlerts(if (alert == null) _alerts.value - featureId else _alerts.value + (featureId to alert))
        GpsService.update(app)
    }

    /** These Features are being deleted, so their Alerts are too. */
    fun featuresDeleted(ids: Collection<String>) {
        val left = _alerts.value - ids.toSet()
        if (left.size == _alerts.value.size) return
        alertProgress = alertProgress - ids.toSet()
        changeAlerts(left)
        GpsService.update(app)
    }

    /** Call before map [id] is deleted: its own Features go with it. */
    fun mapDeleted(id: String) {
        settings.value.setMapAlertsOn(id, true) // forgets it
        if (_alerts.value.isNotEmpty()) featuresDeleted(
            library.value.loadFeatures(id).features.map { it.id } - library.value.global.value.features.map { it.id }.toSet(),
        )
    }

    private fun changeAlerts(alerts: Map<String, Alert>) {
        _alerts.value = alerts
        saveAlerts()
    }

    private fun saveAlerts() {
        val alerts = _alerts.value
        val sides = alertProgress.mapNotNull { (id, p) -> p.side?.let { id to it } }.toMap()
        save(alertsFile) { alertsToJson(alerts, sides) }
    }

    fun setAlertsOn(on: Boolean) {
        settings.value.setAlertsOn(on)
        alertProgress = emptyMap()
        targetsFrom = null // they all start again
        if (!navigating) gps = GpsWatch(waitingSince = gps.waitingSince)
        LiveNotifications.cancelGpsLost(app)
        saveAlerts()
        GpsService.update(app)
    }

    fun setAlertsOnlyDuring(only: Boolean) {
        settings.value.setAlertsOnlyDuring(only)
        if (!navigating) gps = GpsWatch(waitingSince = gps.waitingSince)
        LiveNotifications.cancelGpsLost(app)
        GpsService.update(app)
    }

    /** Turns map [id]'s own Alerts on or off together. Each one's switch stays as it is. They start again when turned on. */
    fun setMapAlertsOn(id: String, on: Boolean) {
        settings.value.setMapAlertsOn(id, on)
        GpsService.update(app)
    }

    /** Map [id] was opened, so its own Alerts work now, in place of the last map's. */
    fun mapOpened(id: String) {
        if (settings.value.alertMap == id) return
        settings.value.alertMap = id
        GpsService.update(app)
    }

    /** Whether any Alert can fire. */
    val alertsActive: Boolean get() = targets().isNotEmpty()

    /** Checks [p]; returns the Alerts that fired, with the side they crossed to. */
    private fun checkAlerts(p: CheckedPosition, unbroken: Boolean): List<Pair<Target, Side>> {
        val margin = settings.value.routeMargin.value.toDouble()
        val before = alertProgress
        val fired = ArrayList<Pair<Target, Side>>()
        for ((id, target) in targets(clockTime(p))) {
            val alert = _alerts.value[id] ?: continue
            val (next, side) = (alertProgress[id] ?: AlertProgress()).next(target.edge, p, margin, unbroken)
            alertProgress = alertProgress + (id to next)
            if (side == null || !alert.firesOn(side)) continue
            fired += target to side
            if (alert.repeat == AlertRepeat.ONCE) _alerts.value = _alerts.value + (id to alert.copy(on = false))
        }
        if (alertProgress.any { (id, a) -> a.side != before[id]?.side }) saveAlerts()
        return fired
    }

    /** Clears the events that aren't the Live Route's. */
    fun clearAlertEvents() = setRecent(_recent.value.filter { it.route != null })

    /** Whether Positions are needed for anything here. */
    val active: Boolean get() = navigating || alertsActive

    /** When the last usable Position was, on the same clock as [CheckedPosition.time]. */
    val lastUsableAt: Long? get() = lastUsable?.time

    val lastUsablePosition: LatLon? get() = lastUsable?.at

    /** How long GPS can be off for, or null to keep it on: see [org.geotrailmaps.live.slowCheck]. */
    fun slowCheck(recording: Boolean): Long? {
        if (recording) return null
        val last = lastUsable
        val progress = following?.progress
        val onRoute = progress != null && progress.where != Where.BEFORE
        val targets = targets()
        return slowCheck(
            recording = false,
            onLiveRoute = onRoute,
            unsure = progress?.unsure == true || gps.owesBuzz || targets.keys.any { alertProgress[it]?.changingTo != null },
            distance = if (last == null || onRoute) null else listOfNotNull(
                following?.route?.line?.closest(last.at)?.distance,
                distanceToEdge(targets.values.map { it.edge }, last.at),
            ).minOrNull(),
            stillMs = last?.let { l -> staying?.let { l.time - it.since } } ?: 0,
        )
    }

    /** With Alerts alone, how long until the next check after one found nothing: see [org.geotrailmaps.live.failedCheckWait]. */
    fun failedCheckWait(): Long = failedCheckWait(
        distance = lastUsable?.let { last -> distanceToEdge(targets().values.map { it.edge }, last.at) },
        sinceMs = lastUsable?.let { SystemClock.elapsedRealtime() - it.time } ?: 0,
    )

    /** The motion sensor noticed movement. */
    fun moved() {
        staying = staying?.copy(since = SystemClock.elapsedRealtime())
    }

    fun gpsTurnedOn() {
        gps = gps.turnedOn(SystemClock.elapsedRealtime())
    }

    fun gpsTurnedOff() {
        gps = gps.turnedOff()
    }

    /**
     * When to check whether GPS is lost, after [limit] without a usable Position; null if
     * there's no need to. With [alertsAlone] that's each time, as GPS is then turned off for a while.
     */
    fun gpsLostCheckAt(limit: Long, alertsAlone: Boolean): Long? =
        if (!active || gps.lost && !alertsAlone) null else gps.waitingSince?.plus(limit)

    /** Reports GPS as lost if it has been for [limit] (once, until it's back); returns whether it has. */
    fun checkGpsLost(limit: Long): Boolean {
        val now = SystemClock.elapsedRealtime()
        // Its alarm can outlast what it was for, e.g. a route paused while recording.
        if (!active || !gps.overdue(now, limit)) return false
        if (gps.lost) return true
        val live = following
        val s = settings.value
        gps = gps.reported(now, canBuzz = live != null && s.buzzes(BuzzSwitch.LIVE_ROUTE).value && s.buzzes(BuzzSwitch.GPS_LOST).value && !live.muted && !live.gpsLostMuted)
        addRecent(listOf(RecentEvent(System.currentTimeMillis(), "GPS lost", lastUsable?.at, live?.id)))
        if (live != null) LiveNotifications.route(app, "Can't tell if you're on the route") else LiveNotifications.gpsLost(app)
        if (gps.buzzedAt == now) buzz(listOf(Buzz.OFF))
        return true
    }

    /** [positions] are oldest first. */
    fun onPositions(positions: List<CheckedPosition>) {
        val usable = positions.filter { it.usable }
        val last = usable.lastOrNull() ?: return
        if (gps.lost) {
            // Out of date now.
            if (navigating) LiveNotifications.cancelRoute(app)
            LiveNotifications.cancelGpsLost(app)
            addRecent(listOf(RecentEvent(clockTime(usable.first()), "GPS is back", usable.first().at, following?.id)))
        }
        val fired = ArrayList<Triple<CheckedPosition, Feature, Side>>()
        for (p in usable) {
            val unbroken = lastUsable?.let { p.time - it.time <= UNBROKEN_MS } == true
            staying = staying.next(p)
            gps = gps.usable(p.time)
            lastUsable = p
            checkAlerts(p, unbroken).forEach { (target, side) -> fired += Triple(p, target.feature, side) }
        }
        val (routeBuzz, routeEvents) = followRoute(usable)
        val alertEvents = fired.map { (p, f, side) -> RecentEvent(clockTime(p), side.text(f), p.at) }
        if (routeEvents.isNotEmpty() || alertEvents.isNotEmpty()) addRecent((routeEvents + alertEvents).sortedByDescending { it.time })
        for ((_, f, side) in fired) LiveNotifications.alert(app, f.id + side, side.text(f))
        // The route's first. However many Alerts fired, one buzz, for the last.
        val s = settings.value
        val alertBuzz = fired.lastOrNull()?.let { (_, _, side) -> if (side == Side.INSIDE) Buzz.ON else Buzz.OFF }
        buzz(listOfNotNull(
            routeBuzz.takeIf { s.buzzes(BuzzSwitch.LIVE_ROUTE).value && _live.value?.muted != true },
            alertBuzz.takeIf { s.buzzes(BuzzSwitch.ALERTS).value },
        ))
    }

    private fun Side.text(f: Feature) = (if (this == Side.INSIDE) "Arrived at " else "Left ") + f.name

    /** Follows the Live Route, if there is one; returns its buzz, if any, and what happened. */
    private fun followRoute(usable: List<CheckedPosition>): Pair<Buzz?, List<RecentEvent>> {
        val before = following
        if (before == null) {
            gps = gps.buzzedBack()
            return null to emptyList()
        }
        val last = usable.last()
        val (progress, events) = follow(before.route, before.progress, usable.filter { it.time >= startedAt }, settings.value.routeMargin.value.toDouble())
        val beenBack = progress.where == Where.ON || events.any { it.event == LiveEvent.REACHED_ROUTE } || events.any { it.event == LiveEvent.BACK_ON_ROUTE }
        val live = before.copy(progress = progress, noReroute = before.noReroute && !beenBack)
        _live.value = live
        if (events.isNotEmpty() || last.time - progressSavedAt >= SAVE_EVERY_MS) saveProgress(live)

        val news = liveBuzz(before.progress, progress, events)
        if (news != null) LiveNotifications.route(app, news.text(before.progress))
        // After GPS came back, what's new may have said where you are already; otherwise this does.
        val back = if (gps.buzzDue(last.time, progress)) backBuzz(progress) else null
        if (news == null && back != null) LiveNotifications.route(app, if (back == Buzz.ON) "GPS is back: on route" else "GPS is back: off route")
        val buzz = news ?: back
        // Other buzzes don't say whether you're on the route, so it still comes after them.
        if (buzz == Buzz.ON || buzz == Buzz.OFF || progress.where == Where.BEFORE) gps = gps.buzzedBack()
        return buzz to events.map { it.toRecent(live.id) }
    }

    private fun backBuzz(progress: LiveProgress) = when {
        progress.where == Where.BEFORE -> null
        progress.on -> Buzz.ON
        else -> Buzz.OFF
    }

    private fun Buzz.text(before: LiveProgress) = when (this) {
        Buzz.OFF -> "Off route"
        Buzz.ON -> if (before.change != null) "Back on course" else "Back on route"
        Buzz.CHANGED_COURSE -> "Changed course"
        Buzz.ARRIVED -> if (before.where == Where.BEFORE) "Reached the route" else "Arrived"
    }

    private fun LiveEventAt.toRecent(route: String) = RecentEvent(
        time = clockTime(position),
        text = when (event) {
            LiveEvent.REACHED_ROUTE -> "Reached the route"
            LiveEvent.LEFT_ROUTE -> "Left the route"
            LiveEvent.BACK_ON_ROUTE -> "Back on route"
            LiveEvent.CHANGED_COURSE -> "Changed course"
            LiveEvent.BACK_ON_COURSE -> "Back on course"
            // As on the map: the first Stop is the start.
            LiveEvent.REACHED_STOP -> if (stop == 0) "Reached the start" else "Reached stop $stop"
            LiveEvent.ARRIVED -> "Arrived"
        },
        at = position.at,
        route = route,
    )

    /** Positions use a clock that isn't the time of day. */
    private fun clockTime(p: CheckedPosition) = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - p.time)

    private fun buzz(buzzes: List<Buzz>) = app.buzz(
        buzzes,
        onSilent = settings.value.buzzes(BuzzSwitch.ON_SILENT).value,
        sound = settings.value.buzzes(BuzzSwitch.SOUND).value,
    )

    /** [events] are newest first. */
    private fun addRecent(events: List<RecentEvent>) {
        // Each kind has its own list, so neither pushes the other out.
        val (route, others) = (events + _recent.value).partition { it.route != null }
        setRecent((route.take(MAX_RECENT) + others.take(MAX_RECENT)).sortedByDescending { it.time })
    }

    private fun setRecent(list: List<RecentEvent>) {
        _recent.value = list
        save(recentFile) { recentToJson(list) }
    }

    private fun saveProgress(live: LiveNow) {
        progressSavedAt = SystemClock.elapsedRealtime()
        save(progressFile) { progressToJson(live) }
    }

    /** In order, off the main thread. If it fails (e.g. storage full), the next save has it all. */
    private fun save(file: File, text: () -> String) {
        writeScope.launch { runCatching { file.writeTextAtomically(text()) } }
    }

    private const val MAX_RECENT = 50
    private const val SAVE_EVERY_MS = 30_000L
}
