package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.geo.TrailRoute

/**
 * A Stop: where it is, its [id], and the name of the Point it was put on, if any. The id is
 * given when it's added (0, 1, 2, …) and stays with it however the Stops are reordered, so it's
 * the same Stop on the map and in the list, with the same colour. Ids aren't used again within a route.
 */
data class RouteStop(val at: LatLon, val id: Int, val name: String? = null)

/** A Line's or Track's own shape, segment by segment (a Track can have gaps). */
typealias Shape = List<List<LatLon>>

/** How the Stop at [i] in its route is called in messages: its Point's name, or "stop" and its number. */
fun stopLabel(s: RouteStop, i: Int): String = s.name?.takeIf { it.isNotBlank() } ?: "stop ${i + 1}"

/**
 * Where a new Stop goes among [stops] so the way through them is shortest: the id of the
 * Stop it goes before, or null for after the last (chosen when that's as short). [length] is how
 * long the way is with it before that Stop.
 */
fun shortestPlace(stops: List<RouteStop>, length: (before: Int?) -> Double): Int? =
    (listOf<Int?>(null) + stops.map { it.id }).minBy(length)

/**
 * The Stops of a route, in order, and the [shape] of the Line or Track it was opened along, if
 * any: each leg that goes on along it, as far as the next Stop, keeps its exact shape (see
 * [lineAlongs]). Every other leg is found along trails (the line among them), or straight.
 * Immutable, so each change can be undone.
 * [ids]: how many have been given (the next one's id). [finding]: opened with Find route, so
 * Stops added go before the last one, where it goes, until that one is moved or removed.
 */
data class RoutePlan(
    val stops: List<RouteStop> = emptyList(),
    val ids: Int = 0,
    val finding: Boolean = false,
    val shape: Shape? = null,
) {
    val size: Int get() = stops.size

    /** A new Stop at the end, or before where Find route goes, or before Stop [before] (by id) if it's there. */
    fun add(at: LatLon, name: String? = null, before: Int? = null): RoutePlan {
        val stop = RouteStop(at, ids, name)
        val i = before?.let { b -> stops.indexOfFirst { it.id == b }.takeIf { it >= 0 } }
            ?: if (finding && stops.isNotEmpty()) stops.lastIndex else stops.size
        return copy(stops = stops.toMutableList().apply { add(i, stop) }, ids = ids + 1)
    }

    fun remove(i: Int): RoutePlan =
        copy(stops = stops.filterIndexed { j, _ -> j != i }, finding = finding && i != stops.lastIndex)

    /** Stop [from] moved to place [to] in the order. */
    fun move(from: Int, to: Int): RoutePlan {
        if (from == to || from !in stops.indices || to !in stops.indices) return this
        val moved = stops.toMutableList().apply { add(to, removeAt(from)) }
        return copy(stops = moved, finding = finding && moved.last() == stops.last())
    }

    /** Stop [i] moved on the map to [at] (onto Point [name], if it's on one). */
    fun moveStopTo(i: Int, at: LatLon, name: String? = null): RoutePlan =
        copy(stops = stops.toMutableList().apply { set(i, stops[i].copy(at = at, name = name)) }, finding = finding && i != stops.lastIndex)

    /** The other way round: the last Stop first, and the line backwards. */
    fun reversed(): RoutePlan = copy(stops = stops.reversed(), finding = false, shape = shape?.let(::reverse))

    companion object {
        /** A route along a Line or Track: a Stop at each end, and the way between in its shape. */
        fun along(shape: Shape, reversed: Boolean = false): RoutePlan {
            // A one-fix segment (a Track resumed then stopped) has no way along it to end at.
            val s = shape.filter { it.size >= 2 }.let { if (reversed) reverse(it) else it }
            if (s.isEmpty()) return RoutePlan()
            return RoutePlan(listOf(RouteStop(s.first().first(), 0), RouteStop(s.last().last(), 1)), ids = 2, shape = s)
        }
    }
}

/** A Stop this close to the line a route was opened along is on it. */
const val ON_LINE_M = 25.0

/** Further along the line than this from the Stop before, for the next one to be further along it (not the same place). */
private const val ON_FROM_M = 1.0

private fun reverse(s: Shape): Shape = s.reversed().map { it.reversed() }

/** [shape] as one line, its segments joined by gaps that aren't on it. */
fun shapeLine(shape: Shape): RouteLine = wholeLine(shape.map { RoutePart(it, onTrail = true) }).first

/**
 * Where each of [stops] is along [line], going along it in order: each on its first pass
 * further along than the one before. The last, by the line's end, is there (unless nearer an earlier pass) (so a loop, or a
 * figure-eight crossing where it starts, is gone round whole). Null for one that isn't within
 * [ON_LINE_M] of it further along, where the way leaves it.
 */
fun lineAlongs(line: RouteLine, stops: List<LatLon>): List<Double?> {
    var from: Double? = null
    return stops.mapIndexed { i, p ->
        val further = { along: Double -> from.let { it == null || along > it + ON_FROM_M } }
        val first = line.passes(p, ON_LINE_M).firstOrNull { further(it.along) }
        // The last at the end, unless it's nearer a pass on the way there.
        val toEnd = Geodesy.distance(p, line.pointAt(line.length))
        val end = line.length.takeIf { i == stops.lastIndex && further(it) && toEnd <= ON_LINE_M && toEnd <= (first?.distance ?: ON_LINE_M) }
        (end ?: first?.along)?.also { from = it }
    }
}

/**
 * The way through [points], leg by leg. A leg from a point at [alongs] on [line] to the next
 * further along it follows it, joined straight to the points either end where they're beside it;
 * the rest go along [trails] if there are any, or straight.
 */
fun plannedWay(
    points: List<LatLon>,
    alongs: List<Double?>,
    line: RouteLine?,
    trails: TrailNetwork?,
    /** How a leg off the line is found, if not with those next to it (to reuse ways already found). */
    leg: ((LatLon, LatLon) -> TrailRoute)? = null,
): TrailRoute {
    val pieces = ArrayList<TrailRoute.Piece>()
    val legEnds = ArrayList<Int>()
    fun onLine(i: Int): Pair<Double, Double>? {
        val a = alongs.getOrNull(i) ?: return null
        val b = alongs.getOrNull(i + 1) ?: return null
        return (a to b).takeIf { line != null && b > a }
    }
    var i = 0
    while (i < points.size - 1) {
        val range = onLine(i)
        if (range == null) {
            if (leg != null) {
                pieces += leg(points[i], points[i + 1]).pieces
                legEnds += pieces.size
                i++
                continue
            }
            // As many legs off the line as follow, found together.
            var j = i + 1
            while (j < points.size - 1 && onLine(j) == null) j++
            val way = wayThrough(points.subList(i, j + 1), trails)
            val before = pieces.size
            pieces += way.pieces
            way.legEnds.forEach { legEnds += before + it }
            i = j
            continue
        }
        val segments = line!!.segments(range.first, range.second)
        val start = segments.first().first()
        val end = segments.last().last()
        if (Geodesy.distance(points[i], start) >= 1) pieces += TrailRoute.Piece(listOf(points[i], start), onTrail = false)
        segments.forEach { pieces += TrailRoute.Piece(it, onTrail = true) }
        if (Geodesy.distance(end, points[i + 1]) >= 1) pieces += TrailRoute.Piece(listOf(end, points[i + 1]), onTrail = false)
        legEnds += pieces.size
        i++
    }
    return TrailRoute(pieces, legEnds)
}
