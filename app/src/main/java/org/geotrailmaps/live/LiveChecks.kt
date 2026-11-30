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
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.writeTextAtomically
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.track.GpsService
import java.io.File
import java.util.UUID

/** The Live Route being navigated, and where someone is on it. */
data class LiveNow(val id: String, val route: LiveRoute, val progress: LiveProgress = LiveProgress(), val gpsLostMuted: Boolean = false)

/** Something that happened, for the Recent list; [time] is the clock's, in epoch milliseconds. */
data class RecentEvent(val time: Long, val text: String, val at: LatLon?)

/**
 * Checks Positions from [GpsService] against the Live Route. Lives for the whole process, like
 * [org.geotrailmaps.track.TrackRecorder]. The rules are plain functions ([follow], [liveBuzz],
 * [slowCheck], [GpsWatch]): this keeps their state, saves it, and buzzes. Main thread only.
 */
object LiveChecks {
    private val _live = MutableStateFlow<LiveNow?>(null)
    val live: StateFlow<LiveNow?> = _live

    private val _recent = MutableStateFlow<List<RecentEvent>>(emptyList())
    /** The last [MAX_RECENT] events, newest first. */
    val recent: StateFlow<List<RecentEvent>> = _recent

    /** Stop navigating was pressed in the notification: the app asks, as it can't there. */
    val stopAsked = MutableStateFlow(false)

    private lateinit var app: Context
    private lateinit var settings: Lazy<Settings>
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val routeFile get() = File(app.filesDir, "live-route.json")
    private val progressFile get() = File(app.filesDir, "live-progress.json")
    private val recentFile get() = File(app.filesDir, "recent-events.json")
    private var progressSavedAt = 0L
    /** When the Live Route started, on the clock Positions use: older ones, held in a batch, aren't for it. */
    private var startedAt = 0L

    private var lastUsable: CheckedPosition? = null
    private var staying: Staying? = null
    private var gps = GpsWatch()

    /** Call once at startup; brings back the Live Route and recent events. GPS starts once the app is open. */
    fun init(context: Context, settings: Lazy<Settings>) {
        app = context.applicationContext
        this.settings = settings
        runCatching { if (recentFile.isFile) _recent.value = recentFromJson(recentFile.readText()) }
        val (id, route) = runCatching { routeFromJson(routeFile.readText()) }.getOrNull() ?: return
        _live.value = runCatching { liveFromJson(id, route, progressFile.readText()) }.getOrDefault(LiveNow(id, route))
    }

    /** Starts navigating [route], in place of any Live Route there is. */
    fun start(route: LiveRoute) {
        val live = LiveNow(UUID.randomUUID().toString(), route)
        _live.value = live
        stopAsked.value = false
        gps = GpsWatch(waitingSince = gps.waitingSince)
        startedAt = SystemClock.elapsedRealtime()
        // First, so if this one can't be saved, the last one doesn't come back instead.
        writeScope.launch { routeFile.delete() }
        save(routeFile) { routeToJson(live.id, route) }
        saveProgress(live)
        GpsService.update(app)
    }

    fun stop() {
        _live.value = null
        stopAsked.value = false
        gps = GpsWatch(waitingSince = gps.waitingSince)
        LiveNotifications.cancelRoute(app)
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
            wayBack != null && (p.where == Where.OFF || p.where == Where.WAY_BACK) ->
                live.copy(progress = p.copy(where = Where.WAY_BACK, wayBack = wayBack, leavingSince = null, joiningSince = null))
            wayBack == null && p.wayBack != null ->
                live.copy(progress = p.copy(where = if (p.where == Where.WAY_BACK) Where.OFF else p.where, wayBack = null, leavingSince = null, joiningSince = null))
            else -> live // back on the route meanwhile
        }
    }

    fun setGpsLostMuted(muted: Boolean) = change { it.copy(gpsLostMuted = muted) }

    private fun change(edit: (LiveNow) -> LiveNow) {
        val live = edit(_live.value ?: return)
        _live.value = live
        saveProgress(live)
        GpsService.update(app)
    }

    fun clearRecent() {
        _recent.value = emptyList()
        save(recentFile) { recentToJson(emptyList()) }
    }

    /** Whether Positions are needed for anything here. */
    val active: Boolean get() = _live.value != null

    /** When the last usable Position was, on the same clock as [CheckedPosition.time]. */
    val lastUsableAt: Long? get() = lastUsable?.time

    val lastUsablePosition: LatLon? get() = lastUsable?.at

    /** How long GPS can be off for, or null to keep it on: see [org.geotrailmaps.live.slowCheck]. */
    fun slowCheck(recording: Boolean): Long? {
        val last = lastUsable
        val progress = _live.value?.progress
        val onRoute = progress != null && progress.where != Where.BEFORE
        return slowCheck(
            recording = recording,
            onLiveRoute = onRoute,
            unsure = progress?.unsure == true || gps.owesBuzz,
            distance = if (last == null || onRoute) null else _live.value?.route?.line?.closest(last.at)?.distance,
            stillMs = last?.let { l -> staying?.let { l.time - it.since } } ?: 0,
        )
    }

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

    /** When to check whether GPS is lost; null if there's no need to. */
    val gpsLostCheckAt: Long? get() = if (!active || gps.lost) null else gps.waitingSince?.plus(LOST_MS)

    fun checkGpsLost() {
        val live = _live.value ?: return
        val now = SystemClock.elapsedRealtime()
        if (!gps.overdue(now, LOST_MS)) return
        val s = settings.value
        gps = gps.reported(now, canBuzz = s.buzzes(BuzzSwitch.LIVE_ROUTE).value && s.buzzes(BuzzSwitch.GPS_LOST).value && !live.gpsLostMuted)
        val text = "Can't tell if you're on the route"
        addRecent(listOf(RecentEvent(System.currentTimeMillis(), "GPS lost", lastUsable?.at)))
        LiveNotifications.route(app, text)
        if (gps.buzzedAt == now) buzz(Buzz.OFF)
    }

    /** [positions] are oldest first. */
    fun onPositions(positions: List<CheckedPosition>) {
        val usable = positions.filter { it.usable }
        val last = usable.lastOrNull() ?: return
        if (gps.lost) {
            LiveNotifications.cancelRoute(app) // out of date now
            val back = usable.first()
            addRecent(listOf(RecentEvent(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - back.time), "GPS is back", back.at)))
        }
        for (p in usable) {
            staying = staying.next(p)
            gps = gps.usable(p.time)
        }
        lastUsable = last
        val before = _live.value ?: return
        val s = settings.value
        val (progress, events) = follow(before.route, before.progress, usable.filter { it.time >= startedAt }, s.routeMargin.value.toDouble())
        val live = before.copy(progress = progress)
        _live.value = live
        if (events.isNotEmpty()) addRecent(events.map { it.toRecent() }.reversed())
        if (events.isNotEmpty() || last.time - progressSavedAt >= SAVE_EVERY_MS) saveProgress(live)

        val news = liveBuzz(before.progress, progress, events)
        if (news != null) LiveNotifications.route(app, news.text(before.progress))
        // After GPS came back, what's new may have said where you are already; otherwise this does.
        val back = if (gps.buzzDue(last.time, progress)) backBuzz(progress) else null
        if (news == null && back != null) LiveNotifications.route(app, if (back == Buzz.ON) "GPS is back: on route" else "GPS is back: off route")
        val buzz = news ?: back
        // Other buzzes don't say whether you're on the route, so it still comes after them.
        if (buzz == Buzz.ON || buzz == Buzz.OFF || progress.where == Where.BEFORE) gps = gps.buzzedBack()
        if (buzz != null && s.buzzes(BuzzSwitch.LIVE_ROUTE).value) buzz(buzz)
    }

    private fun backBuzz(progress: LiveProgress) = when (progress.where) {
        Where.ON, Where.WAY_BACK -> Buzz.ON
        Where.OFF -> Buzz.OFF
        Where.BEFORE -> null
    }

    private fun Buzz.text(before: LiveProgress) = when (this) {
        Buzz.OFF -> "Off route"
        Buzz.ON -> if (before.change != null) "Back on course" else "Back on route"
        Buzz.CHANGED_COURSE -> "Changed course"
        Buzz.ARRIVED -> if (before.where == Where.BEFORE) "Reached the route" else "Arrived"
    }

    private fun LiveEventAt.toRecent() = RecentEvent(
        // Positions use a clock that isn't the time of day.
        time = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - position.time),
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
    )

    private fun buzz(buzz: Buzz) = app.buzz(buzz, settings.value.buzzes(BuzzSwitch.ON_SILENT).value)

    /** [events] are newest first. */
    private fun addRecent(events: List<RecentEvent>) {
        val list = (events + _recent.value).take(MAX_RECENT)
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
