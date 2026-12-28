package org.geotrailmaps.live

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.geotrailmaps.data.AlertsWhen
import org.geotrailmaps.data.BuzzSwitch
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.MapFeatures
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.Trails
import org.geotrailmaps.data.FolderBackup
import org.geotrailmaps.data.globalBox
import org.geotrailmaps.data.writeTextAtomically
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.TrailRoute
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
    /** Its progress stays as it is, and it doesn't buzz or need GPS. */
    val paused: Boolean = false,
    /** It doesn't buzz at all, even for GPS lost. Alerts still do. */
    val muted: Boolean = false,
) {
    val arrived: Boolean get() = progress.arrived(route)

    /** Where someone is: their last Position, or without one yet, where they were along the route. */
    val at: LatLon get() = progress.last?.at ?: route.line.pointAt(progress.along)
}

/** Something that happened, for the Recent lists; [time] is the clock's, in epoch milliseconds. [route] is the Live Route it's about, if it is. */
data class RecentEvent(val time: Long, val text: String, val at: LatLon?, val route: String? = null)

/**
 * Checks Positions from [GpsService] against the Live Route and Alerts. Lives for the whole process, like
 * [org.geotrailmaps.track.TrackRecorder]. The rules are plain functions ([follow], [rerouted],
 * [slowCheck], [GpsWatch]): this keeps their state, finds new ways, saves it all, and buzzes. Main thread only.
 */
object LiveChecks {
    private val _live = MutableStateFlow<LiveNow?>(null)
    val live: StateFlow<LiveNow?> = _live

    /** The Live Route, unless it's paused or has arrived. */
    private val following: LiveNow? get() = _live.value?.takeIf { !it.paused && !it.arrived }

    /** There's a Live Route still to follow, and it isn't paused. */
    val navigating: Boolean get() = following != null

    private val _recent = MutableStateFlow<List<RecentEvent>>(emptyList())
    /** The last [MAX_RECENT] events on the Live Route, and as many others (Alerts), newest first. */
    val recent: StateFlow<List<RecentEvent>> = _recent

    /** Stop navigating was pressed in the notification: the app asks, as it can't there. */
    val stopAsked = MutableStateFlow(false)

    /** Resume was pressed in a paused notification ([MainActivity.RESUME_TRACK] or [MainActivity.RESUME_ROUTE]): the map resumes it, as GPS can't start from there. */
    val resumeAsked = MutableStateFlow<String?>(null)

    private val _alerts = MutableStateFlow<Map<String, Alert>>(emptyMap())
    /** Alerts by Feature id. One whose Feature has been deleted does nothing. */
    val alerts: StateFlow<Map<String, Alert>> = _alerts

    private lateinit var app: Context
    private lateinit var library: Lazy<MapLibrary>
    private lateinit var settings: Lazy<Settings>
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val routeFile get() = File(app.filesDir, "live-route.json")
    private val progressFile get() = File(app.filesDir, "live-progress.json")
    private val alertsFile get() = File(app.filesDir, "alerts.json")
    private val recentFile get() = File(app.filesDir, "recent-events.json")
    private var progressSavedAt = 0L
    /** When the Live Route started or was last resumed, on the clock Positions use: older ones, held in a batch, aren't for it. */
    var startedAt = 0L
        private set

    private var lastUsable: CheckedPosition? = null
    private var staying: Staying? = null
    private var gps = GpsWatch()

    /**
     * The trails new ways are found along: those of the maps opened while navigating. Until
     * a map is opened after a restart, new ways are straight.
     */
    private var trails = RouteTrails.NONE
    /** Keeps [trails] to those that still are, while there are any: see [watchTrails]. */
    private var watchingTrails: Job? = null
    /** Held while gone trails are taken out of [trails], so each time starts from what the last one left. */
    private val droppingTrails = Mutex()
    /** Finding a new way, or one through changed Stops. */
    private var finding: Job? = null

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
        if (_live.value?.paused == true) PausedRouteNotification.show(app)
    }

    /** The trails new ways for [route] are found along. */
    fun trailsFor(route: LiveRoute): RouteTrails = if (route.follow == Follow.TRAILS) trails else RouteTrails.NONE

    /**
     * New ways can be found along [network], open map [map]'s trails: see [RouteTrails], also for
     * [whole]. A route being followed stays as it is, so having the rest of them later finds no other way.
     */
    fun useTrails(map: String, network: TrailNetwork, whole: Boolean) {
        // One arrived where it started can have no line left to be on.
        val live = _live.value?.takeIf { it.route.line.points.isNotEmpty() }
        val now = trails.opened(map, network, live?.at, whole) { live?.route?.partsFrom(live.progress.along).orEmpty().flatMap { it.points } }
        if (watchingTrails == null) watchTrails()
        if (now === trails) return
        trails = now
        findWay()
    }

    /**
     * A trail in a global layer, or kept with a map near others, can be in several maps' networks,
     * but only the open map's is built again when it's deleted or no longer a trail: it's taken out
     * of the others here. The rest of their trails stay, as someone may be on them. What isn't
     * shown on a map, or can't be for want of memory, isn't gone.
     */
    private fun watchTrails() {
        val library = library.value
        library.onTrailsGone = { gone -> mainScope.launch { dropTrails(gone) } }
        watchingTrails = mainScope.launch {
            var before = library.global.value
            library.global.collect { now ->
                val gone = Trails.gone(before, now)
                before = now
                if (gone.isNotEmpty()) dropTrails(gone)
            }
        }
    }

    private suspend fun dropTrails(gone: List<List<LatLon>>) = droppingTrails.withLock {
        val kept = trails
        val lines = gone.toHashSet()
        val rebuilt = withContext(Dispatchers.IO) {
            // All of them stay where that can't be told.
            val still = kept.having(lines).associateWith { trailsOn(it) ?: gone }
            kept.rebuiltWithout(lines, trailsIn(library.value.global.value), still)
        }
        if (rebuilt.isNotEmpty()) trails = trails.replaced(rebuilt)
    }

    private fun trailsIn(d: MapFeatures) = Trails.features(d.layers, d.features).flatMap { it.segments }

    /**
     * The trails kept with map [id] and with those near it, shown there or not, and its PDF's own (a
     * line picked from it is the same line). Null if they can't all be read. Off the main thread.
     */
    private fun trailsOn(id: String): List<List<LatLon>>? {
        val library = library.value
        val area = library.get(id)?.globalBox()
        val nearby = if (area == null) emptyList() else library.maps.value.filter { it.id != id }.flatMap { m ->
            val read = library.nearbyFeatures(m.id, area)
            if (read.noRoom) return null
            read.data?.let(::trailsIn).orEmpty()
        }
        return trailsIn(library.loadFeatures(id)) + library.trailCache(id).pdfTrails.orEmpty() + nearby
    }

    /** Starts navigating [route], in place of any Live Route there is. Any Stops already reached from [me] are skipped. */
    fun start(route: LiveRoute, me: LatLon?) {
        val first = route.stops.firstOrNull()
        val there = me != null && first != null && route.stops.size > 1 && Geodesy.distance(me, first.at) <= NEAR_START_M
        val live = LiveNow(UUID.randomUUID().toString(), route, LiveProgress(next = if (there) 1 else 0))
        forgetRouteEvents()
        finding?.cancel()
        pending = null
        lastEdit.value = null
        _live.value = live
        stopAsked.value = false
        startFollowing()
        saveRoute(live)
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
        // A change to the Stops still being found is kept; only a new way from where someone is stops.
        if (pending == null) finding?.cancel()
        // With no last Position, resuming is like after a restart, however short the pause.
        change { it.copy(paused = true, progress = it.progress.copy(last = null, leavingSince = null)) }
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
        finding?.cancel()
        pending = null
        lastEdit.value = null
        _live.value = null
        trails = RouteTrails.NONE // the open map's are given again for the next one
        watchingTrails?.cancel()
        watchingTrails = null
        library.value.onTrailsGone = null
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

    fun setMuted(muted: Boolean) = change { it.copy(muted = muted) }

    private fun change(edit: (LiveNow) -> LiveNow) {
        val live = edit(_live.value ?: return)
        _live.value = live
        saveProgress(live)
        GpsService.update(app)
    }

    // ---------------------------------------------------------------- Stops and new ways

    /** The Stops ahead as they were before the last change, when Stop [next] was the next. */
    private class Edit(val before: RoutePlan, val next: Int)

    /**
     * The Stops ahead of the last change while its way is still being found, so a change made
     * meanwhile builds on it instead of losing it. Only while the route and next Stop are as they were.
     */
    private class Pending(val route: LiveRoute, val next: Int, val ahead: RoutePlan)
    private var pending: Pending? = null

    private fun aheadOf(live: LiveNow): RoutePlan =
        pending?.takeIf { it.route === live.route && it.next == live.progress.next }?.ahead ?: live.route.ahead(live.progress.next)

    /**
     * [change] made to [ahead] with the last Stop reached in front of it (indices one further on),
     * so a Stop put on, or taken off, the line kept from that one splits or joins it as when planning.
     */
    private fun anchored(live: LiveNow, ahead: RoutePlan, change: RoutePlan.(Int) -> RoutePlan): RoutePlan {
        val reached = live.route.stops.getOrNull(live.progress.next - 1) ?: return ahead.change(0)
        // On the line kept to the next Stop, only what's still ahead of you: a Stop put where it passes
        // twice splits it at the pass ahead, as the way to it goes (see [headTo]), not one already behind.
        val route = live.route
        val next = route.stops.getOrNull(live.progress.next)
        val key = next?.let { LegKey(reached.id, it.id) }
        val left = if (key == null || live.progress.off || ahead.stops.firstOrNull() != next || ahead.shapes[key] == null || ahead.shapes[key] != route.shapes[key]) null
        else route.partsFrom(live.progress.along, route.stopsAlong[live.progress.next] ?: route.line.length).filter { it.onTrail }.map { it.points }.filter { it.size >= 2 }
        val shapes = if (key != null && !left.isNullOrEmpty()) ahead.shapes + (key to left) else ahead.shapes
        val changed = ahead.copy(stops = listOf(reached) + ahead.stops, shapes = shapes).change(1)
        return changed.copy(stops = changed.stops.drop(1))
    }

    /** Where the Stop at [i] in the shown route is in [ahead], by its id. */
    private fun indexIn(ahead: RoutePlan, live: LiveNow, i: Int): Int? =
        live.route.stops.getOrNull(i)?.id?.let { l -> ahead.stops.indexOfFirst { it.id == l } }?.takeIf { it >= 0 }
    private val lastEdit = MutableStateFlow<Edit?>(null)
    /** Whether the last change to the Stops can be undone: nothing has been reached since. */
    val canUndo: StateFlow<Boolean> = combine(lastEdit, _live) { e, live -> e != null && live != null && live.progress.next == e.next }
        .stateIn(mainScope, SharingStarted.Eagerly, false)

    /** Takes Stop [i] off the route: it goes on to the next one instead. The last one left can't be: that asks to stop navigating. */
    fun removeStop(i: Int) {
        val live = _live.value ?: return
        val next = live.progress.next
        if (i < next || i > live.route.stops.lastIndex) return
        val ahead = aheadOf(live)
        val at = indexIn(ahead, live, i) ?: return
        if (ahead.size == 1) {
            stopAsked.value = true
            return
        }
        edit(live, ahead, anchored(live, ahead) { remove(at + it) })
    }

    /** Moves Stop [from] to [to] in the order, among those not reached yet. */
    fun moveStop(from: Int, to: Int) {
        val live = _live.value ?: return
        val next = live.progress.next
        if (from < next || to < next || from > live.route.stops.lastIndex || to > live.route.stops.lastIndex || from == to) return
        val ahead = aheadOf(live)
        val a = indexIn(ahead, live, from) ?: return
        val b = indexIn(ahead, live, to) ?: return
        edit(live, ahead, anchored(live, ahead) { move(a + it, b + it) })
    }

    /** Moves Stop [i], not reached yet, to [at] (dragged on the map), called [name] if that's a Point. */
    fun moveStopTo(i: Int, at: LatLon, name: String?) {
        val live = _live.value ?: return
        if (i < live.progress.next || i > live.route.stops.lastIndex) return
        val ahead = aheadOf(live)
        val a = indexIn(ahead, live, i) ?: return
        // Let go where it was: nothing to change (or to undo).
        if (ahead.stops[a].at == at && ahead.stops[a].name == name) return
        edit(live, ahead, anchored(live, ahead) { moveStopTo(a + it, at, name) })
    }

    /**
     * A new Stop [at], called [name] if it's a Point, where the way through the Stops ahead is
     * then shortest, as it would really go (along trails, keeping lines and the way followed); it
     * can be moved after. [onAdded] is told its id once it's been added.
     */
    fun addStop(at: LatLon, name: String?, onAdded: (Int) -> Unit) {
        val first = _live.value?.takeIf { !it.arrived } ?: return
        mainScope.launch {
            // Worked out again if the Stops or trails change meanwhile (one reached, say), a few times at most.
            for (attempt in 1..3) {
                val live = _live.value?.takeIf { it.id == first.id && !it.arrived } ?: return@launch
                val ahead = aheadOf(live)
                val trails = trailsFor(live.route)
                // Each place it could go is the way found again through all of them, so not on the main thread;
                // most legs are the same for each, so each is found once.
                val chosen = withContext(Dispatchers.Default) {
                    val found = HashMap<Pair<LatLon, LatLon>, TrailRoute>()
                    val find = trails.legsFrom(live.at)
                    val leg = { a: LatLon, b: LatLon -> found.getOrPut(a to b) { find(a, b) } }
                    shortestPlace(ahead.stops) { before -> wayFor(live, anchored(live, ahead) { add(at, name, before) }, leg).length }
                }
                val now = _live.value?.takeIf { it.id == live.id && !it.arrived } ?: return@launch
                val current = aheadOf(now)
                // A new way found (rerouted) or going off or back on it counts too; only moving along it doesn't.
                val same = now.route === live.route && now.progress.off == live.progress.off && now.progress.next == live.progress.next && current == ahead && trailsFor(now.route) === trails
                if (!same && attempt < 3) continue
                // Still changing after that: before the same Stop if it's still ahead.
                val before = chosen?.takeIf { l -> current.stops.any { it.id == l } }
                edit(now, current, anchored(now, current) { add(at, name, before) })
                onAdded(current.ids)
                return@launch
            }
        }
    }

    /** Puts the Stops back as they were before the last change. */
    fun undo() {
        val live = _live.value ?: return
        val e = lastEdit.value?.takeIf { it.next == live.progress.next } ?: return
        lastEdit.value = null
        // Ids given since aren't given again.
        replan(live, e.before.copy(ids = maxOf(e.before.ids, aheadOf(live).ids)))
    }

    private fun edit(live: LiveNow, before: RoutePlan, ahead: RoutePlan) {
        lastEdit.value = Edit(before, live.progress.next)
        replan(live, ahead)
    }

    /**
     * A new way through [ahead], the Stops to go to now. If the next one is still the same, or is on
     * the line kept from the last Stop reached, and the way is being followed, the way to it stays as
     * it is; otherwise it's found from where someone is.
     */
    private fun replan(live: LiveNow, ahead: RoutePlan) {
        val trails = trailsFor(live.route)
        val next = live.progress.next
        finding?.cancel()
        val mine = Pending(live.route, next, ahead)
        pending = mine
        finding = mainScope.launch {
            val way = withContext(Dispatchers.Default) { wayFor(live, ahead, trails.legsFrom(live.at)) }
            if (pending === mine) pending = null
            val now = _live.value?.takeIf { it.id == live.id && it.route === live.route && !it.arrived } ?: return@launch
            // Stops reached meanwhile come off what's ahead, and the way is found again.
            if (now.progress.next != next) {
                val reached = now.route.stops.subList(next, now.progress.next).map { it.id }.toSet()
                val left = ahead.stops.indices.reversed().filter { ahead.stops[it].id in reached }.fold(ahead) { p, i -> p.remove(i) }
                if (left.stops.isNotEmpty()) return@launch replan(now, left)
                // Every Stop left has been reached: arrived, along the way found to them.
                val done = now.route.stops.take(now.progress.next)
                val arrived = now.route.copy(parts = way.parts(), stops = done, stopsAlong = done.map { null })
                setRoute(now.copy(route = arrived, progress = LiveProgress(next = done.size, off = false, last = now.progress.last)))
                // It was told as a Stop reached, against the old route.
                addRecent(listOf(RecentEvent(System.currentTimeMillis(), "Arrived", now.progress.last?.at, now.id)))
                return@launch LiveNotifications.route(app, "Arrived")
            }
            val (route, progress) = now.route.withStops(ahead, way, now.progress)
            setRoute(now.copy(route = route, progress = progress))
        }
    }

    /**
     * The way through [ahead], the Stops to go to now: if the next one is still the same, or is on
     * the line kept from the last Stop reached, and the way is being followed, the way to it as it
     * is; otherwise found from where someone is, each [leg] without a shape by itself.
     */
    private fun wayFor(live: LiveNow, ahead: RoutePlan, leg: (LatLon, LatLon) -> TrailRoute): TrailRoute {
        val head = headTo(live, ahead.stops.firstOrNull(), ahead)?.let { live.route.partsFrom(live.progress.along, it) }
        if (head != null && head.isNotEmpty()) {
            val rest = plannedWay(ahead.stops.map { it.at }, ahead.legShapes, null, leg)
            // Straight on to the Stop where it's beside the line rather than on it.
            val end = head.last().points.last()
            val to = ahead.stops.first().at
            val pieces = head.map { TrailRoute.Piece(it.points, it.onTrail) } +
                listOfNotNull(TrailRoute.Piece(listOf(end, to), onTrail = false).takeIf { Geodesy.distance(end, to) >= 1 })
            return TrailRoute(pieces + rest.pieces, listOf(pieces.size) + rest.legEnds.map { it + pieces.size })
        }
        return plannedWay(listOf(live.at) + ahead.stops.map { it.at }, listOf(null) + ahead.legShapes, null, leg)
    }

    /** How far along the way followed now [first] is, if the way to it can stay as it is. */
    private fun headTo(live: LiveNow, first: RouteStop?, ahead: RoutePlan): Double? {
        if (live.progress.off || first == null) return null
        val route = live.route
        val next = live.progress.next
        // A Stop moved (dragged on the map) is somewhere else now: the way to where it was won't do,
        // unless it was moved along the line kept to it (found below, as for one put on it).
        val moved = route.stops.any { it.id == first.id && it.at != first.at }
        if (!moved && first.id == route.stops.getOrNull(next)?.id) return route.stopsAlong[next] ?: route.line.length
        val reached = route.stops.getOrNull(next - 1) ?: return null
        if (LegKey(reached.id, first.id) !in ahead.shapes) return null
        // On the line kept from the last Stop reached: along it, as the way goes now.
        val i = route.stops.indexOfFirst { it.id == first.id }
        if (!moved && i >= next) {
            // Only if the way there now is that line too, through the Stops taken off it.
            val legs = (listOf(reached) + route.stops.subList(next, i + 1)).zipWithNext()
            return route.stopsAlong[i]?.takeIf { legs.all { (a, b) -> LegKey(a.id, b.id) in route.shapes } }
        }
        // A Stop moved along it can be anywhere on the line kept from there on, past where it was.
        var end = maxOf(i, next)
        if (moved) while (end + 1 < route.stops.size && LegKey(route.stops[end].id, route.stops[end + 1].id) in route.shapes) end++
        val limit = route.stopsAlong.getOrNull(end) ?: route.line.length
        return route.line.passes(first.at, ON_LINE_M).filter { it.along >= live.progress.along && it.along <= limit }.minByOrNull { it.distance }?.along
    }

    /**
     * Off the route: finds a new way to the next Stop from the last Position, unless one is
     * being found. Before a first Position, after a start or resume, there's nowhere to find it from.
     */
    private fun findWay() {
        val live = following ?: return
        val me = live.progress.last ?: return
        if (!live.progress.off || finding?.isActive == true) return
        val to = live.route.stops[live.progress.next].at
        val trails = trailsFor(live.route)
        val margin = settings.value.routeMargin.value.toDouble()
        finding = mainScope.launch {
            // Joining it to the route can take a while on a long one, as finding it can.
            val (route, progress) = withContext(Dispatchers.Default) {
                live.route.rerouted(trails.way(me.at, to, fromMe = true).parts(), live.progress, margin)
            }
            val now = following?.takeIf { it.id == live.id && it.route === live.route && it.progress.off && it.progress.next == live.progress.next }
                ?: return@launch
            // Starting away from the route isn't leaving it: there's nothing to buzz about.
            val starting = !now.progress.left
            val text = if (starting) "Route to ${stopLabel(now.route.stops[now.progress.next], now.progress.next)}" else "Rerouted"
            setRoute(now.copy(route = route, progress = progress.copy(last = now.progress.last)))
            addRecent(listOf(RecentEvent(clockTime(me), text, me.at, live.id)))
            LiveNotifications.route(app, text)
            if (!now.muted && !starting) buzz(listOf(Buzz.CHECK))
        }
    }

    private fun setRoute(live: LiveNow) {
        _live.value = live
        saveRoute(live)
        saveProgress(live)
        GpsService.update(app)
    }

    // ---------------------------------------------------------------- alerts

    /** Something that can fire now, where it's checked. */
    private class Target(val feature: Feature, val edge: AlertEdge)

    /** What [targets] were worked out from: compared by identity, as any change makes new ones. */
    private class TargetsFrom(val alerts: Map<String, Alert>, val global: MapFeatures, val local: List<MapFeatures>, val margin: Int) {
        fun same(o: TargetsFrom?) = o != null && alerts === o.alerts && global === o.global && margin == o.margin &&
            local.size == o.local.size && local.indices.all { local[it] === o.local[it] }
    }

    private var targetsFrom: TargetsFrom? = null
    private var allTargets: Map<String, Target> = emptyMap()
    private var alertProgress: Map<String, AlertProgress> = emptyMap()
    /** Alerts only work while recording or navigating, and neither is happening. */
    private var alertsWaiting = false

    /** The Alerts that can fire at [time] (by the clock): those on global layers, and every map's own, unless its Alerts are off. */
    private fun targets(time: Long = System.currentTimeMillis()): Map<String, Target> {
        val alerts = _alerts.value
        // Nothing is loaded for Alerts unless they're used.
        val whenOn = settings.value.alertsWhen.value
        if (whenOn == AlertsWhen.OFF || alerts.isEmpty()) return emptyMap()
        val track = TrackRecorder.state.value.takeIf { it.status == TrackRecorder.Status.RECORDING }
        val waiting = whenOn == AlertsWhen.WHILE_ACTIVE && track == null && !navigating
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
        // Only maps with Alerts are loaded.
        val maps = alerts.values.mapNotNullTo(sortedSetOf()) { it.map }
            .filter { library.get(it) != null && it !in settings.value.alertsOffMaps.value }
        val from = TargetsFrom(alerts, library.global.value, maps.map(library::loadFeatures), margin)
        if (!from.same(targetsFrom)) {
            val old = allTargets
            allTargets = (from.local.flatMap { it.features } + from.global.features).mapNotNull { f ->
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
        trails = trails.without(id)
        // Read now; by the time they're taken out of the others, the map isn't there to have them still.
        if (trails.from.isNotEmpty()) trailsIn(library.value.loadFeatures(id)).takeIf { it.isNotEmpty() }?.let { gone -> mainScope.launch { dropTrails(gone) } }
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
        // Backed up once written.
        writeScope.launch {
            runCatching { alertsFile.writeTextAtomically(alertsToJson(alerts, sides)) }
            FolderBackup.soon()
        }
    }

    /** Changes when all Alerts work. Turned on (from off), they all start again. */
    fun setAlertsWhen(whenOn: AlertsWhen) {
        val wasOff = settings.value.alertsWhen.value == AlertsWhen.OFF
        settings.value.setAlertsWhen(whenOn)
        if (wasOff || whenOn == AlertsWhen.OFF) {
            alertProgress = emptyMap()
            targetsFrom = null
            saveAlerts()
        }
        if (!navigating) gps = GpsWatch(waitingSince = gps.waitingSince)
        LiveNotifications.cancelGpsLost(app)
        GpsService.update(app)
    }

    /** Turns map [id]'s own Alerts on or off together. Each one's switch stays as it is. They start again when turned on. */
    fun setMapAlertsOn(id: String, on: Boolean) {
        settings.value.setMapAlertsOn(id, on)
        GpsService.update(app)
    }

    /** Features moved into map [map]'s own layers, or (null) into a global layer: their Alerts go with them. */
    fun featuresMoved(ids: Set<String>, map: String?) {
        val alerts = _alerts.value
        if (ids.none { it in alerts }) return
        changeAlerts(alerts.mapValues { (f, a) -> if (f in ids) a.copy(map = map) else a })
        GpsService.update(app)
    }

    /** Map [id] was opened: Alerts saved before they knew their map learn it, so they work from any map. */
    fun mapOpened(id: String) {
        val alerts = _alerts.value
        if (alerts.values.none { it.map == null }) return
        val library = library.value
        val own = library.loadFeatures(id).features.mapTo(HashSet()) { it.id } - library.global.value.features.map { it.id }.toSet()
        if (alerts.none { (f, a) -> a.map == null && f in own }) return
        changeAlerts(alerts.mapValues { (f, a) -> if (a.map == null && f in own) a.copy(map = id) else a })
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

    /** How long GPS can be off for, or null to keep it on: see [org.geotrailmaps.live.slowCheck]. */
    fun slowCheck(recording: Boolean): Long? {
        if (recording) return null
        val last = lastUsable
        val live = following
        val progress = live?.progress
        // Far from the end of a straight part, it's like being far from an Alert.
        val free = if (progress == null || progress.off) null else live.route.freeAhead(progress.along)
        val onRoute = progress != null && free == null
        val targets = targets()
        return slowCheck(
            recording = false,
            onLiveRoute = onRoute,
            unsure = progress?.off == true || progress?.leavingSince != null || gps.owesBuzz || targets.keys.any { alertProgress[it]?.changingTo != null },
            distance = if (last == null || onRoute) null else listOfNotNull(
                free,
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
        gps = gps.reported(now, canBuzz = live != null && !live.muted)
        addRecent(listOf(RecentEvent(System.currentTimeMillis(), "GPS lost", lastUsable?.at, live?.id)))
        if (live != null) LiveNotifications.route(app, "Can't tell if you're on the route") else LiveNotifications.gpsLost(app)
        if (gps.buzzedAt == now) buzz(listOf(Buzz.CHECK))
        return true
    }

    /** [positions] are oldest first. */
    fun onPositions(positions: List<CheckedPosition>) {
        val usable = positions.filter { it.usable }
        val last = usable.lastOrNull() ?: return
        val wasNavigating = navigating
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
        // The route's first. However many Alerts fired, one buzz: arriving and leaving alike, as the notification says which.
        val alertBuzz = Buzz.ALERT.takeIf { fired.isNotEmpty() }
        buzz(listOfNotNull(routeBuzz.takeIf { _live.value?.muted != true }, alertBuzz))
        // Arrived: GPS isn't needed for it any more. After the buzz, so its sound isn't cut off.
        if (wasNavigating && !navigating) GpsService.update(app)
        findWay()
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
        val live = before.copy(progress = progress)
        _live.value = live
        if (events.isNotEmpty() || last.time - progressSavedAt >= SAVE_EVERY_MS) saveProgress(live)

        val news = liveBuzz(events)
        events.lastOrNull { it.event != LiveEvent.LEFT_ROUTE }?.let { LiveNotifications.route(app, it.text(live.route)) }
        if (progress.off && !before.progress.off) LiveNotifications.route(app, "Off route")
        val back = gps.buzzDue(last.time)
        if (back) {
            gps = gps.buzzedBack()
            if (news == null) LiveNotifications.route(app, "GPS is back")
        }
        // Leaving the route buzzes once the new way is found.
        return (news ?: Buzz.NOTE.takeIf { back }) to events.filter { it.event != LiveEvent.LEFT_ROUTE }.map { it.toRecent(live) }
    }

    private fun LiveEventAt.text(route: LiveRoute) = when (event) {
        LiveEvent.LEFT_ROUTE -> "Off route"
        LiveEvent.REACHED_STOP -> "Reached " + (stop?.let { i -> route.stops.getOrNull(i)?.let { stopLabel(it, i) } } ?: "a stop")
        LiveEvent.ARRIVED -> "Arrived"
    }

    private fun LiveEventAt.toRecent(live: LiveNow) = RecentEvent(clockTime(position), text(live.route), position.at, live.id)

    /** Positions use a clock that isn't the time of day. */
    private fun clockTime(p: CheckedPosition) = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - p.time)

    private fun buzz(buzzes: List<Buzz>) = app.buzz(
        buzzes,
        vibrate = settings.value.buzzes(BuzzSwitch.VIBRATE).value,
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

    /** First, so if a new one can't be saved, the last one doesn't come back instead. */
    private fun saveRoute(live: LiveNow) {
        writeScope.launch { routeFile.delete() }
        save(routeFile) { routeToJson(live.id, live.route) }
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
    /** Starting this close to the first Stop, it's been reached already. */
    private const val NEAR_START_M = 25.0
}
