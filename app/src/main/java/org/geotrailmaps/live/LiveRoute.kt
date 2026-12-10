package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.geo.TrailRoute
import org.geotrailmaps.geo.route
import org.geotrailmaps.geo.straightRoute
import kotlin.math.abs

/** A Position to check against a Live Route or Alerts. [time] is in milliseconds and never jumps when the clock is set. */
data class CheckedPosition(val at: LatLon, val accuracy: Double?, val time: Long) {
    /** Too rough (or of unknown accuracy) to say where someone is on a trail. */
    val usable: Boolean get() = accuracy != null && accuracy <= MAX_ACCURACY_M
}

/** Part of a route: along a trail, or straight where there's none. Parts that don't meet have a gap between them. */
data class RoutePart(val points: List<LatLon>, val onTrail: Boolean)

/** How a Live Route finds a new way where a leg has no shape of its own (see [LiveRoute.shapes]): along trails, or in straight lines. */
enum class Follow { TRAILS, LINES }

/**
 * A route being navigated: the way from where it was last found, through each Stop still to be
 * reached. Like a satnav's, it's replaced when someone leaves it (see [rerouted]) and when its
 * Stops change. [stops] are all of them, in order, including those reached (see
 * [LiveProgress.next]). [stopsAlong] is how far along [parts] each Stop still ahead is, and null
 * for those reached.
 */
data class LiveRoute(
    val parts: List<RoutePart>,
    val stops: List<RouteStop>,
    val stopsAlong: List<Double?>,
    val follow: Follow,
    /** The legs that keep a Line's or Track's shape, as in [RoutePlan.shapes]. */
    val shapes: Map<LegKey, Shape> = emptyMap(),
    /** How many ids have been given to Stops, as in [RoutePlan.ids]. */
    val ids: Int = stops.size,
) {
    /** Outside the constructor, so they're worked out once and aren't compared. */
    val line: RouteLine
    /** Where each of [parts] starts and ends along [line]. */
    private val ranges: List<ClosedFloatingPointRange<Double>>
    private val offTrail: List<ClosedFloatingPointRange<Double>>

    init {
        val (line, ranges) = wholeLine(parts)
        this.line = line
        this.ranges = ranges
        offTrail = ranges.filterIndexed { i, _ -> !parts[i].onTrail }
    }

    /**
     * How far from [along] still counts as on the route: [reach], or more along a straight
     * part far from its end. That's a heading more than a path, so wandering from it doesn't
     * reroute every few minutes. It narrows towards its end, where the next Stop or trail is.
     */
    fun reachAt(along: Double, reach: Double): Double {
        val part = offTrail.firstOrNull { along in it } ?: return reach
        return maxOf(reach, (part.endInclusive - along) * OFF_TRAIL_SLOPE)
    }

    /** On a straight part, how far someone can go before anything can happen: half the way to its edge. Null elsewhere. */
    fun freeAhead(along: Double): Double? = offTrail.firstOrNull { along in it }?.let { (it.endInclusive - along) * OFF_TRAIL_SLOPE / 2 }

    /** The parts from [from] along the route to [to] (its end, unless given). */
    fun partsFrom(from: Double, to: Double = line.length): List<RoutePart> =
        parts.indices.mapNotNull { i ->
            val range = ranges[i]
            when {
                range.endInclusive <= from || range.start >= to -> null
                range.start >= from && range.endInclusive <= to -> parts[i]
                else -> RouteLine(parts[i].points).let { l ->
                    parts[i].copy(points = l.part(maxOf(0.0, from - range.start), minOf(l.length, to - range.start)))
                }
            }
        }

    /** The Stops not reached yet, from [next], with the shapes of their legs. */
    fun ahead(next: Int) = RoutePlan(stops.drop(next), shapes, ids)
}

fun TrailRoute.parts(): List<RoutePart> = pieces.filter { it.points.size >= 2 }.map { RoutePart(it.points, it.onTrail) }

/** A Live Route along this route through [plan]'s Stops, which it starts at, or (if [fromMe]) goes to from where someone is. */
fun TrailRoute.toLiveRoute(plan: RoutePlan, fromMe: Boolean, follow: Follow) =
    LiveRoute(parts(), plan.stops, if (fromMe) stops.drop(1) else stops, follow, plan.shapes, plan.ids)

/** The way through [points], along [trails] if there are any, or straight. */
fun wayThrough(points: List<LatLon>, trails: TrailNetwork?): TrailRoute = trails?.route(points) ?: straightRoute(points)

/** [parts] as one line, in a new segment after each gap, and where each part is along it. */
private fun wholeLine(parts: List<RoutePart>): Pair<RouteLine, List<ClosedFloatingPointRange<Double>>> {
    val points = ArrayList<LatLon>()
    val starts = HashSet<Int>()
    val indices = ArrayList<IntRange>()
    for (part in parts) {
        val first = part.points.firstOrNull()
        if (first == null) {
            indices += points.lastIndex.coerceAtLeast(0).let { it..it }
            continue
        }
        // Parts along trails can be up to a metre apart where they meet.
        if (points.isNotEmpty() && Geodesy.distance(points.last(), first) > GAP_M) starts += points.size
        val from = if (points.lastOrNull() == first && points.size !in starts) points.lastIndex else points.size
        for (p in part.points) if (points.lastOrNull() != p || points.size in starts) points += p
        indices += from..points.lastIndex
    }
    val line = RouteLine(points, starts)
    return line to indices.map { line.alongOf(it.first)..line.alongOf(it.last) }
}

/** Where someone is on a [LiveRoute]. Each Position gives the next one: see [follow]. */
data class LiveProgress(
    /** How far along the route: it only goes forward, as going back is leaving it. */
    val along: Double = 0.0,
    /** Which Stop is next: those before it have been reached. All of them, once arrived. */
    val next: Int = 0,
    /** Off the route, so it needs a new way from here. A new Live Route starts off, until it's clear it's being followed. */
    val off: Boolean = true,
    /** Off because it was left, not because it's new: the new way from here is a reroute. */
    val left: Boolean = false,
    /** Since when Positions have been off the route, while on it. */
    val leavingSince: Long? = null,
    /** The last usable Position. */
    val last: CheckedPosition? = null,
) {
    fun arrived(route: LiveRoute) = next >= route.stops.size

    /** What's left: along the route, or while off it, straight to the next Stop and on from there. [estimated] if that's straight. */
    fun left(route: LiveRoute): Pair<Double, Boolean> {
        val to = route.stops.getOrNull(next) ?: return 0.0 to false
        val me = last
        if (!off || me == null) return route.line.length - along to false
        return Geodesy.distance(me.at, to.at) + route.line.length - (route.stopsAlong[next] ?: route.line.length) to true
    }
}

enum class LiveEvent { LEFT_ROUTE, REACHED_STOP, ARRIVED }

/** An event, and the Position that caused it. [stop] is which Stop, for [LiveEvent.REACHED_STOP] and [LiveEvent.ARRIVED]. */
data class LiveEventAt(val event: LiveEvent, val position: CheckedPosition, val stop: Int? = null)

/** Follows [route] through [positions] (oldest first) from [start]; returns where that leads and what happened. */
fun follow(route: LiveRoute, start: LiveProgress, positions: List<CheckedPosition>, margin: Double): Pair<LiveProgress, List<LiveEventAt>> {
    val events = ArrayList<LiveEventAt>()
    val end = positions.fold(start) { progress, p ->
        if (!p.usable || p.time <= (progress.last?.time ?: Long.MIN_VALUE)) progress
        else step(route, progress.afterBreak(p), p, margin) { event, stop -> events += LiveEventAt(event, p, stop) }.copy(last = p)
    }
    return end to events
}

/** Time without Positions doesn't count towards leaving. */
private fun LiveProgress.afterBreak(p: CheckedPosition): LiveProgress =
    if (last != null && p.time - last.time <= UNBROKEN_MS) this else copy(leavingSince = null)

private fun step(route: LiveRoute, s: LiveProgress, p: CheckedPosition, margin: Double, happened: (LiveEvent, Int) -> Unit): LiveProgress {
    val stop = route.stops.getOrNull(s.next) ?: return s
    val error = p.accuracy ?: 0.0
    val reach = maxOf(margin, error)
    val stopAlong = route.stopsAlong[s.next] ?: route.line.length
    // Up to the next Stop, as getting past it without reaching it would skip it. Back a little,
    // as GPS can drift that far while someone stands still: further is turning back.
    val from = s.along - margin - DRIFT * error
    val here = route.line.passes(p.at, Double.MAX_VALUE)
        .filter { it.along in from..stopAlong + reach && it.distance <= route.reachAt(it.along, reach) }
        .minByOrNull { abs(it.along - s.along) }
    // The Stop itself first: reaching it is what the route is for. Not where the route passes
    // it long before getting there, such as the start of a loop that ends where it starts.
    val atStop = Geodesy.distance(p.at, stop.at) <= maxOf(minOf(margin, NEAR_M), error)
    if (atStop && (here == null || stopAlong - here.along <= reach + NEAR_M)) {
        happened(if (s.next == route.stops.lastIndex) LiveEvent.ARRIVED else LiveEvent.REACHED_STOP, s.next)
        return s.copy(along = maxOf(s.along, route.stopsAlong[s.next] ?: s.along), next = s.next + 1, off = false, left = false, leavingSince = null)
    }
    // No further than the Stop, so the way back to it still shows until it's reached.
    if (here != null) return s.copy(along = maxOf(s.along, minOf(here.along, stopAlong)), off = false, left = false, leavingSince = null)
    if (s.off) return s
    val since = s.leavingSince ?: p.time
    if (p.time - since < SETTLE_MS) return s.copy(leavingSince = since)
    happened(LiveEvent.LEFT_ROUTE, s.next)
    return s.copy(off = true, left = true, leavingSince = null)
}

/**
 * A new way from where someone is: [way] goes to the next Stop, but is only used as far as
 * where it first comes back to this route before that Stop (as close as being on it takes).
 * The rest is this route's, so a Line or Track keeps its shape. Where the route passes there
 * more than once, it's the next pass ahead.
 */
fun LiveRoute.rerouted(way: List<RoutePart>, progress: LiveProgress, margin: Double): Pair<LiveRoute, LiveProgress> {
    val limit = stopsAlong.getOrNull(progress.next) ?: line.length
    val head = ArrayList<RoutePart>()
    var rejoin: Double? = null
    search@ for (part in way) {
        val path = RouteLine(part.points)
        var at = 0.0
        while (true) {
            val p = path.pointAt(at)
            val joins = line.passes(p, margin / 2).filter { it.along <= limit }
            if (joins.isNotEmpty()) {
                val ahead = joins.filter { it.along - progress.along >= -REJOIN_SLACK_M }
                rejoin = (ahead.minByOrNull { it.along } ?: joins.minBy { abs(it.along - progress.along) }).along
                head += part.copy(points = path.part(0.0, at) + line.pointAt(rejoin))
                break@search
            }
            if (at >= path.length) break
            // The route can't be any closer than that along the way.
            val away = line.closest(p)?.distance ?: break
            at = minOf(at + maxOf(away - margin / 2, WAY_STEP_M), path.length)
        }
        head += part
    }
    val from = rejoin ?: limit
    val route = copy(parts = head.filter { it.points.size >= 2 } + partsFrom(from))
    val shift = route.line.length - (line.length - from)
    val ahead = stopsAlong.mapIndexed { i, a -> a?.takeIf { i >= progress.next }?.let { maxOf(0.0, it - from + shift) } }
    return route.copy(stopsAlong = ahead) to
        LiveProgress(next = progress.next, off = false, last = progress.last)
}

/** [ahead]'s Stops in place of those after the last one reached, along [way] (from where someone is, through them). */
fun LiveRoute.withStops(ahead: RoutePlan, way: TrailRoute, progress: LiveProgress): Pair<LiveRoute, LiveProgress> {
    val done = stops.take(progress.next)
    return copy(
        parts = way.parts(),
        stops = done + ahead.stops,
        stopsAlong = done.map { null } + way.stops.drop(1),
        shapes = ahead.shapes,
        ids = ahead.ids,
    ) to LiveProgress(next = progress.next, off = false, last = progress.last)
}

/**
 * The buzzes, by what to do when you feel one: [NOTE] needs nothing, [ALERT] says to look at the
 * phone, [CHECK] says to check the map. [ARRIVED] has its own rhythm, as it comes once a route.
 */
enum class Buzz(val label: String, val meaning: String) {
    NOTE("One buzz", "Just so you know: you reached a stop, or GPS is back. Keep going."),
    ALERT("Two short buzzes", "A proximity alert went off. Look at your phone to see which."),
    CHECK("Three long buzzes", "Something's off: check the map. You left the route and there's a new way, or GPS was lost."),
    ARRIVED("Two short, one long", "You reached the end of the route."),
}

/** The buzz for what happened in a batch of Positions, if any. Leaving the route buzzes once the new way is found. */
fun liveBuzz(events: List<LiveEventAt>): Buzz? =
    when {
        events.any { it.event == LiveEvent.ARRIVED } -> Buzz.ARRIVED
        events.any { it.event == LiveEvent.REACHED_STOP } -> Buzz.NOTE
        else -> null
    }

private const val WAY_STEP_M = 2.0

/** Positions less accurate than this aren't used for buzzing. */
const val MAX_ACCURACY_M = 50.0
/** How long Positions have to agree before anything changes. */
const val SETTLE_MS = 10_000L
/** Positions further apart in time than this don't say how someone got from one to the other. */
const val UNBROKEN_MS = 60_000L
/** Rejoining this far behind where someone was is still rejoining there, not a later pass. */
private const val REJOIN_SLACK_M = 100.0
/** Parts further apart than this have a gap between them. */
private const val GAP_M = 2.0
/** Close enough to a Stop, however wide the margin is. */
private const val NEAR_M = 25.0
/** How many times its accuracy GPS can drift between its extremes while someone stands still. */
private const val DRIFT = 4
/** A straight part counts as followed within this much of the distance to its end, either side: about 11°. */
private const val OFF_TRAIL_SLOPE = 0.2
