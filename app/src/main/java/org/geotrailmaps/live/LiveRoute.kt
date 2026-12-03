package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailRoute
import kotlin.math.abs
import kotlin.math.sign

/** A Position to check against a Live Route or Alerts. [time] is in milliseconds and never jumps when the clock is set. */
data class CheckedPosition(val at: LatLon, val accuracy: Double?, val time: Long) {
    /** Too rough (or of unknown accuracy) to say where someone is on a trail. */
    val usable: Boolean get() = accuracy != null && accuracy <= MAX_ACCURACY_M
}

/** Part of a route: along a trail, or straight where there's none. Parts that don't meet have a gap between them. */
data class RoutePart(val points: List<LatLon>, val onTrail: Boolean)

/** The route being followed. It's a copy, and never changes. [stops] are how far along it each Stop is, in order. */
data class LiveRoute(val parts: List<RoutePart>, val stops: List<Double>) {
    /** Outside the constructor, so it's worked out once and isn't compared. */
    val line = wholeLine(parts)
}

fun TrailRoute.parts(): List<RoutePart> = pieces.filter { it.points.size >= 2 }.map { RoutePart(it.points, it.onTrail) }

/**
 * A temporary way back to the route, or to it before it's been reached, joining it at [rejoinAt]
 * along it. [auto]: found by rerouting. Nobody chose it, so being on it is still being off the
 * route: see [LiveProgress.on].
 */
data class WayBack(val parts: List<RoutePart>, val rejoinAt: Double, val auto: Boolean = false) {
    val line = wholeLine(parts)
    val offTrail: Double get() = parts.filter { !it.onTrail }.sumOf { Geodesy.pathLength(it.points) }
}

/** [parts] as one line, in a new segment after each gap. */
private fun wholeLine(parts: List<RoutePart>): RouteLine {
    val points = ArrayList<LatLon>()
    val starts = HashSet<Int>()
    for (part in parts) {
        val first = part.points.firstOrNull() ?: continue
        // Parts along trails can be up to a metre apart where they meet.
        if (points.isNotEmpty() && Geodesy.distance(points.last(), first) > GAP_M) starts += points.size
        for (p in part.points) if (points.lastOrNull() != p || points.size in starts) points += p
    }
    return RouteLine(points, starts)
}

/** [BEFORE]: the route hasn't been reached yet. [WAY_BACK]: off the route, but on the way back to it. */
enum class Where { BEFORE, ON, OFF, WAY_BACK }

/** Someone turned back or (if [jumped]) moved to another part of the route: from [from] along it, to [at]. */
data class CourseChange(val from: Double, val at: Double, val since: Long, val jumped: Boolean)

/** Where someone is on a [LiveRoute]. Each Position gives the next one: see [follow]. */
data class LiveProgress(
    val where: Where = Where.BEFORE,
    /** How far along the route (in its own direction, whichever way it's being walked). */
    val along: Double = 0.0,
    /** The expected direction: 1 the way the route was made, -1 the other way. */
    val direction: Int = 1,
    /** Furthest reached in the direction being walked, to tell turning back from GPS jitter. */
    val furthest: Double = 0.0,
    /** How accurate the Position that got to [furthest] was (m): it may not really have been that far. */
    val furthestAccuracy: Double = 0.0,
    /** Since when Positions have been far enough back from [furthest] to have turned round. */
    val turningSince: Long? = null,
    /** Where the route was joined, until it's clear which way it's being walked. */
    val joinedAt: Double? = null,
    /** Not the expected way, and not for long enough yet to become it. */
    val change: CourseChange? = null,
    /** Indices of the Stops reached or skipped. */
    val stopsDone: Set<Int> = emptySet(),
    /** The parts walked, as ranges along the route, in order and not touching. */
    val walked: List<Walked> = emptyList(),
    val arrived: Boolean = false,
    val wayBack: WayBack? = null,
    /** The last usable Position. */
    val last: CheckedPosition? = null,
    /** Since when Positions have said it's time to leave [where], or to join the route or way back. */
    val leavingSince: Long? = null,
    val joiningSince: Long? = null,
    /** Since when Positions have been on another part of the route only. */
    val jumpingSince: Long? = null,
) {
    /** On the route, or a way back that was chosen. Buzzes and events are about this. */
    val on: Boolean get() = where == Where.ON || where == Where.WAY_BACK && wayBack?.auto != true

    /** Something may be about to change: GPS stays on until it's clear. */
    val unsure: Boolean get() = leavingSince != null || joiningSince != null || jumpingSince != null || turningSince != null

    fun remaining(route: LiveRoute) = if (direction > 0) route.line.length - along else along
}

data class Walked(val from: Double, val to: Double)

enum class LiveEvent { REACHED_ROUTE, LEFT_ROUTE, BACK_ON_ROUTE, CHANGED_COURSE, BACK_ON_COURSE, REACHED_STOP, ARRIVED }

/** An event, and the Position that caused it. [stop] is which Stop, for [LiveEvent.REACHED_STOP]. */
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

/** Time without Positions doesn't count towards anything. After a restart, there's no last one. */
private fun LiveProgress.afterBreak(p: CheckedPosition): LiveProgress {
    if (last != null && p.time - last.time <= UNBROKEN_MS) return this
    return copy(leavingSince = null, joiningSince = null, jumpingSince = null, turningSince = null, change = change?.copy(since = p.time))
}

private fun step(route: LiveRoute, s: LiveProgress, p: CheckedPosition, margin: Double, happened: (LiveEvent, Int?) -> Unit): LiveProgress {
    val reach = maxOf(margin, p.accuracy ?: 0.0)
    val turn = turnDistance(route, margin)
    val passes = route.line.passes(p.at, reach)
    if (s.where == Where.ON) {
        if (passes.isEmpty()) {
            val since = s.leavingSince ?: p.time
            if (p.time - since < SETTLE_MS) return s.copy(leavingSince = since, jumpingSince = null)
            happened(LiveEvent.LEFT_ROUTE, null)
            return s.copy(where = Where.OFF, leavingSince = null, jumpingSince = null)
        }
        val on = s.copy(leavingSince = null)
        val nearest = passes.minBy { abs(it.along - s.along) }.along
        val turned = turnedWithRoute(passes, s, nearest, margin)
        return move(route, on, p, turned ?: nearest, turned != null, margin, happened)
    }

    // Joining needs to be closer than leaving does, so jitter at the edge doesn't go back and forth.
    val close = passes.filter { it.distance <= reach / 2 }
    val pathDistance = s.wayBack?.line?.closest(p.at)?.distance ?: Double.MAX_VALUE
    val joiningPath = s.where == Where.OFF && pathDistance <= reach / 2
    // Joining an automatic one is silent, so it needn't wait, and can't count towards joining the route.
    if (close.isEmpty() && joiningPath && s.wayBack?.auto == true) return s.copy(where = Where.WAY_BACK, joiningSince = null, leavingSince = null)
    if (close.isNotEmpty() || joiningPath) {
        val since = s.joiningSince ?: p.time
        if (p.time - since < SETTLE_MS) return s.copy(joiningSince = since, leavingSince = null)
        if (close.isEmpty()) {
            happened(LiveEvent.BACK_ON_ROUTE, null)
            return s.copy(where = Where.WAY_BACK, joiningSince = null, leavingSince = null)
        }
        val joined = s.copy(where = Where.ON, wayBack = null, joiningSince = null, leavingSince = null, jumpingSince = null, turningSince = null, furthestAccuracy = p.error)
        if (s.where == Where.BEFORE) {
            happened(LiveEvent.REACHED_ROUTE, null)
            // On a loop, its start rather than its end.
            val nearest = close.minOf { it.distance }
            val at = close.first { it.distance <= nearest + SAME_PLACE_M }.along
            return joined.copy(along = at, furthest = at, joinedAt = at).reachStops(route, at, at, margin, happened)
        }
        // A way back they chose counted as on, so joining the route from it isn't news.
        if (!s.on) happened(LiveEvent.BACK_ON_ROUTE, null)
        val at = rejoin(close, s)
        val ahead = (at - s.along) * s.direction > 0
        val skipped = if (ahead && s.joinedAt == null) stopsBetween(route, s.along, at).filterNot { route.close(route.stops[it], at, margin) } else emptySet()
        return joined.copy(
            along = at,
            furthest = at,
            change = null,
            joinedAt = s.joinedAt?.let { at },
            stopsDone = s.stopsDone + skipped,
            arrived = s.arrived && abs(at - s.along) < turn,
        ).reachStops(route, at, at, margin, happened).checkArrived(route, margin, happened)
    }
    // Before reaching the route, it's only for show: forgotten once they've left it, so another can be found.
    if (s.where == Where.BEFORE && s.wayBack != null && pathDistance > reach) {
        val since = s.leavingSince ?: p.time
        if (p.time - since < SETTLE_MS) return s.copy(leavingSince = since, joiningSince = null)
        return s.copy(wayBack = null, leavingSince = null, joiningSince = null)
    }
    // Near the route isn't on an automatic one.
    if (s.where == Where.WAY_BACK && (passes.isEmpty() || !s.on) && pathDistance > reach) {
        val since = s.leavingSince ?: p.time
        if (p.time - since < SETTLE_MS) return s.copy(leavingSince = since, joiningSince = null)
        if (s.on) happened(LiveEvent.LEFT_ROUTE, null)
        return s.copy(where = Where.OFF, leavingSince = null, joiningSince = null)
    }
    return s.copy(leavingSince = null, joiningSince = null)
}

/**
 * Where on the route someone is back on it: where their way back joins it, if they're there.
 * Otherwise the next pass ahead of where they left (or just behind it), or failing that the closest to it.
 */
private fun rejoin(passes: List<LinePlace>, s: LiveProgress): Double {
    s.wayBack?.let { way -> passes.filter { abs(it.along - way.rejoinAt) <= REJOIN_SLACK_M }.minByOrNull { abs(it.along - way.rejoinAt) }?.let { return it.along } }
    return nextPass(passes, s)
}

/** The next of [passes] ahead of where they left (or just behind it), or failing that the closest to it. */
private fun nextPass(passes: List<LinePlace>, s: LiveProgress): Double {
    val ahead = passes.filter { (it.along - s.along) * s.direction >= -REJOIN_SLACK_M }
    return (ahead.minByOrNull { (it.along - s.along) * s.direction } ?: passes.minBy { abs(it.along - s.along) }).along
}

/**
 * Where an out-and-back route turns round, the way out is still the [nearest] pass to someone
 * starting back. If the route turned within [margin] of the furthest they got, so did they:
 * returns where they are on the way back.
 */
private fun turnedWithRoute(passes: List<LinePlace>, s: LiveProgress, nearest: Double, margin: Double): Double? {
    val back = (s.furthest - nearest) * s.direction
    if (s.change != null || back < TURNED_M) return null
    return passes.map { it.along }.filter { (it - s.furthest) * s.direction in 0.0..back + 2 * margin }.minByOrNull { abs(it - s.furthest) }
}

/** On [way] from now on, though before reaching the route that's still all that counts. */
fun LiveProgress.using(way: WayBack) = copy(
    where = if (where == Where.BEFORE) Where.BEFORE else Where.WAY_BACK,
    wayBack = way,
    leavingSince = null,
    // Someone may be about to be back on the route, which an automatic way doesn't change. Off a chosen way, it could be about that.
    joiningSince = joiningSince.takeIf { way.auto && wayBack?.auto != false },
)

/**
 * Where along the route rerouting heads for: the next Stop in the expected direction, or the end
 * if there isn't one. Before reaching the route, it's the start.
 */
fun LiveRoute.nextStop(progress: LiveProgress): Double =
    if (progress.where == Where.BEFORE) 0.0
    else stops.filterIndexed { i, at -> i !in progress.stopsDone && (at - progress.along) * progress.direction > 0 }
        .minByOrNull { abs(it - progress.along) } ?: if (progress.direction > 0) line.length else 0.0

/**
 * An automatic way back: [parts], a way to [to] along the route, only as far as where it first
 * gets within [reach] of the route. The rest is the route's. Getting to it past [to] doesn't
 * count, as that would skip a Stop. Before reaching the route it does, as it can be joined anywhere.
 */
fun LiveRoute.wayBack(parts: List<RoutePart>, to: Double, progress: LiveProgress, reach: Double): WayBack {
    val before = ArrayList<RoutePart>()
    for (part in parts) {
        val way = RouteLine(part.points)
        var at = 0.0
        while (true) {
            val p = way.pointAt(at)
            val joins = line.passes(p, reach).filter { progress.where == Where.BEFORE || (to - it.along) * progress.direction >= 0 }
            if (joins.isNotEmpty()) {
                val rejoinAt = nextPass(joins, progress)
                return WayBack(before + part.copy(points = way.part(0.0, at) + line.pointAt(rejoinAt)), rejoinAt, auto = true)
            }
            if (at >= way.length) break
            // The route can't be any closer than that along the way.
            val away = line.closest(p)?.distance ?: break
            at = minOf(at + maxOf(away - reach, WAY_STEP_M), way.length)
        }
        before += part
    }
    return WayBack(parts, to, auto = true)
}

private const val WAY_STEP_M = 2.0

/**
 * The way to use from [me], out of [parts] (a way to [nextStop]), or null if it's not good enough.
 * Off the route, some of it has to be along trails. Before reaching the route, at most
 * [MAX_OFF_TRAIL_M] of it can be off them, and it's not needed where the route is about to be joined.
 */
fun LiveRoute.autoWayBack(me: LatLon, parts: List<RoutePart>, progress: LiveProgress, margin: Double): WayBack? {
    val before = progress.where == Where.BEFORE
    if (before && line.passes(me, margin).isNotEmpty()) return null
    if (!before && parts.none { it.onTrail }) return null
    // As close as being back on the route takes.
    return wayBack(parts, nextStop(progress), progress, margin / 2).takeIf { !before || it.offTrail <= MAX_OFF_TRAIL_M }
}

/** About 200 ft. */
private const val MAX_OFF_TRAIL_M = 60.0

/** Where someone at [me] joins the route for the first time: the closest place, or on a loop its start rather than its end. */
fun LiveRoute.joinPlace(me: LatLon): LinePlace? {
    val closest = line.closest(me) ?: return null
    return line.passes(me, closest.distance + SAME_PLACE_M).firstOrNull() ?: closest
}

/** Where [tap] is along the route, on the pass closest to where it was left if there are several; null for a route with no points. */
fun LiveRoute.rejoinPlace(tap: LatLon, progress: LiveProgress): Double? {
    val closest = line.closest(tap) ?: return null
    return line.passes(tap, closest.distance + SAME_PLACE_M).minByOrNull { abs(it.along - progress.along) }?.along
}

/** On the route, and now at [at] along it: along the expected course, or not. [turned]: see [turnedWithRoute]. */
private fun move(route: LiveRoute, s: LiveProgress, p: CheckedPosition, at: Double, turned: Boolean, margin: Double, happened: (LiveEvent, Int?) -> Unit): LiveProgress {
    val turn = turnDistance(route, margin)
    val last = s.last
    // After a break between Positions, there's no telling how someone got here.
    val unbroken = last != null && p.time - last.time <= UNBROKEN_MS
    val jumped = !turned && unbroken && abs(at - s.along) > 3 * Geodesy.distance(last.at, p.at) + 2 * maxOf(margin, p.accuracy ?: 0.0, last.accuracy ?: 0.0)
    // Already jumping: judged from where it started, so walking on along the other part still counts.
    val away = jumped || !turned && s.jumpingSince != null && abs(at - s.along) > 2 * margin + turn
    if (away) {
        val since = s.jumpingSince ?: p.time
        if (p.time - since < SETTLE_MS) return s.copy(jumpingSince = since)
        val change = s.change
        val landed = s.copy(along = at, furthest = at, furthestAccuracy = p.error, jumpingSince = null, turningSince = null, joinedAt = s.joinedAt?.let { at }, arrived = false)
        if (change != null && change.jumped && abs(at - change.from) <= REJOIN_SLACK_M) {
            happened(LiveEvent.BACK_ON_COURSE, null)
            return landed.copy(change = null).reachStops(route, at, at, margin, happened)
        }
        happened(LiveEvent.CHANGED_COURSE, null)
        return landed.copy(change = CourseChange(change?.from ?: s.along, at, p.time, jumped = true)).reachStops(route, at, at, margin, happened)
    }

    val moved = s.copy(
        along = at,
        jumpingSince = null,
        walked = if (unbroken) s.walked.plusRange(minOf(s.along, at), maxOf(s.along, at)) else s.walked,
    ).reachStops(route, s.along, at, margin, happened)
    // What GPS says can drift this far without anyone moving.
    val clear = maxOf(turn, DRIFT * maxOf(p.error, s.furthestAccuracy))
    /** [back] is how far back from the furthest they are. Null if they haven't turned round, or not for long enough. */
    fun turned(back: Double, at: LiveProgress): LiveProgress? = when {
        back < clear -> null
        p.time - (s.turningSince ?: p.time) < SETTLE_MS -> at.copy(turningSince = s.turningSince ?: p.time)
        else -> at.copy(turningSince = null, furthest = at.along, furthestAccuracy = p.error)
    }
    val change = s.change ?: run {
        val further = (at - s.furthest) * s.direction > 0
        val furthest = if (further) at else s.furthest
        turned((furthest - at) * s.direction, moved)?.let { t ->
            if (t.turningSince != null) return t
            happened(LiveEvent.CHANGED_COURSE, null)
            return t.copy(change = CourseChange(furthest, at, p.time, jumped = false), arrived = false)
        }
        val joined = s.joinedAt
        // Joining close to the end, there's less far to go.
        val ahead = moved.copy(along = joined ?: at).remaining(route)
        val sure = joined != null && (at - joined) * s.direction >= maxOf(minOf(turn, maxOf(TURNED_M, ahead / 2)), SURE_DRIFT * p.error)
        return moved.copy(
            furthest = furthest,
            furthestAccuracy = if (further) p.error else s.furthestAccuracy,
            turningSince = null,
            joinedAt = if (sure) null else joined,
            stopsDone = if (sure) moved.stopsDone + stopsBehind(route, joined, s.direction) else moved.stopsDone,
        ).checkArrived(route, margin, happened)
    }

    // Walking back: the furthest that way, to tell when they turn round again.
    val further = change.jumped || (s.furthest - at) * s.direction > 0
    val furthest = if (further) at else s.furthest
    val walking = moved.copy(furthest = furthest, furthestAccuracy = if (further) p.error else s.furthestAccuracy, turningSince = null)
    if (!change.jumped) turned((at - furthest) * s.direction, moved)?.let { t ->
        if (t.turningSince != null) return t
        happened(LiveEvent.BACK_ON_COURSE, null)
        return t.copy(change = null)
    }
    // Back at the end they came from, there may be no further to go.
    val atEnd = !change.jumped && moved.copy(direction = -s.direction).atEnd(route, margin)
    if (p.time - change.since < NEW_COURSE_MS || abs(at - change.at) < clear && !atEnd) return walking
    // Long enough: this is the expected way now.
    val direction = if (atEnd) -s.direction else sign(at - change.at).toInt()
    val joined = s.joinedAt
    val skipped = when {
        joined != null -> stopsBehind(route, joined, direction)
        change.jumped && direction == s.direction && (change.at - change.from) * direction > 0 -> stopsBetween(route, change.from, change.at)
        else -> emptySet()
    }
    return walking.copy(direction = direction, furthest = at, furthestAccuracy = p.error, joinedAt = null, change = null, stopsDone = moved.stopsDone + skipped)
        .checkArrived(route, margin, happened)
}

/** Ticks off the Stops between [from] and [to], and any as good as at [to]. */
private fun LiveProgress.reachStops(route: LiveRoute, from: Double, to: Double, margin: Double, happened: (LiveEvent, Int?) -> Unit): LiveProgress {
    val reached = route.stops.indices.filter {
        it !in stopsDone && (route.close(route.stops[it], to, margin) || route.stops[it] in minOf(from, to)..maxOf(from, to))
    }
    reached.forEach { happened(LiveEvent.REACHED_STOP, it) }
    return if (reached.isEmpty()) this else copy(stopsDone = stopsDone + reached)
}

/** Arriving needs the direction to be clear: starting at the far end, to walk the route backwards, isn't arriving. */
private fun LiveProgress.checkArrived(route: LiveRoute, margin: Double, happened: (LiveEvent, Int?) -> Unit): LiveProgress {
    if (arrived || joinedAt != null || change != null || !atEnd(route, margin)) return this
    happened(LiveEvent.ARRIVED, null)
    return copy(arrived = true)
}

private fun LiveProgress.atEnd(route: LiveRoute, margin: Double) =
    route.close(along, if (direction > 0) route.line.length else 0.0, margin)

/** Whether [a] and [b] along the route are as good as the same place. Across a gap, they could be far apart. */
private fun LiveRoute.close(a: Double, b: Double, margin: Double) = abs(a - b) <= minOf(margin, NEAR_M) && !line.gapBetween(a, b)

private fun stopsBetween(route: LiveRoute, a: Double, b: Double) =
    route.stops.indices.filter { route.stops[it] in minOf(a, b)..maxOf(a, b) }.toSet()

private fun stopsBehind(route: LiveRoute, at: Double, direction: Int) =
    route.stops.indices.filter { (route.stops[it] - at) * direction < 0 }.toSet()

/** Adds a range, joined with any it touches. */
internal fun List<Walked>.plusRange(from: Double, to: Double): List<Walked> {
    val (touching, apart) = partition { it.from <= to && it.to >= from }
    val joined = Walked(minOf(from, touching.minOfOrNull { it.from } ?: from), maxOf(to, touching.maxOfOrNull { it.to } ?: to))
    return (apart + joined).sortedBy { it.from }
}

private val CheckedPosition.error get() = accuracy ?: 0.0

/** How many times its accuracy GPS can drift between its extremes while someone stands still. */
private const val DRIFT = 4
/** The same, for drifting one way from where they joined. */
private const val SURE_DRIFT = 3

/** How far someone has to go for it to be clear which way; less on a route too short for that. */
private fun turnDistance(route: LiveRoute, margin: Double) = minOf(margin + 10, route.line.length / 2)

/** [label] and [meaning] are for trying them in Settings. Proximity alerts use the first two as well. */
enum class Buzz(val label: String, val meaning: String) {
    OFF("Off route, or left a place", "You left the route, GPS was lost while navigating, or you left a place with a proximity alert"),
    ON("Back on route, or at a place", "You're back on the route, or you reached a place with a proximity alert"),
    CHANGED_COURSE("Changed course", "You turned back, or moved to another part of the route"),
    ARRIVED("Arrived", "You reached the route for the first time, or the end of it"),
}

/**
 * The buzz for a batch of Positions that led from [before] to [after], if any: only for
 * what has changed by the end of it, so news that's already out of date doesn't buzz.
 */
fun liveBuzz(before: LiveProgress, after: LiveProgress, events: List<LiveEventAt>): Buzz? {
    fun happened(e: LiveEvent) = events.any { it.event == e }
    return when {
        !after.on -> if (after.where != Where.BEFORE && (before.on || before.where == Where.BEFORE)) Buzz.OFF else null
        happened(LiveEvent.ARRIVED) && after.arrived -> Buzz.ARRIVED
        before.where == Where.BEFORE -> Buzz.ARRIVED
        happened(LiveEvent.CHANGED_COURSE) && (after.change != null || after.direction != before.direction) -> Buzz.CHANGED_COURSE
        !before.on -> Buzz.ON
        before.change != null && after.change == null && happened(LiveEvent.BACK_ON_COURSE) -> Buzz.ON
        else -> null
    }
}

/** Positions less accurate than this aren't used for buzzing. */
const val MAX_ACCURACY_M = 50.0
/** How long Positions have to agree before anything changes. */
const val SETTLE_MS = 10_000L
/** How long on a changed course before it's the expected one. */
const val NEW_COURSE_MS = 120_000L
/** Positions further apart in time than this don't say how someone got from one to the other. */
const val UNBROKEN_MS = 60_000L
/** Rejoining this far behind where someone left is still rejoining there, not a later pass. */
private const val REJOIN_SLACK_M = 100.0
/** Parts further apart than this have a gap between them. */
private const val GAP_M = 2.0
/** Going back this far could be turning round where the route does. */
private const val TURNED_M = 10.0
/** Close enough to a Stop or the end, however wide the margin is. */
private const val NEAR_M = 25.0
/** Passes this close in distance are as good as each other. */
private const val SAME_PLACE_M = 5.0
