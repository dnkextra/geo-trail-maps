package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.geo.TrailRoute

/**
 * A Stop: where it is, its [letter], and the name of the Point it was put on, if any. The letter
 * is given when it's added and stays with it however the Stops are reordered, so it's the same
 * Stop on the map and in the list. Letters aren't used again within a route.
 */
data class RouteStop(val at: LatLon, val letter: String, val name: String? = null)

/** A Line's or Track's own shape, segment by segment (a Track can have gaps). */
typealias Shape = List<List<LatLon>>

/** The leg from Stop [from] to Stop [to], by their letters. */
data class LegKey(val from: String, val to: String)

/** How the Stop at [i] in its route is called in messages: its Point's name, or "stop" and its number. */
fun stopLabel(s: RouteStop, i: Int): String = s.name?.takeIf { it.isNotBlank() } ?: "stop ${i + 1}"

/**
 * Where a new Stop goes among [stops] so the way through them is shortest: the letter of the
 * Stop it goes before, or null for after the last (chosen when that's as short). [length] is how
 * long the way is with it before that Stop.
 */
fun shortestPlace(stops: List<RouteStop>, length: (before: String?) -> Double): String? =
    (listOf<String?>(null) + stops.map { it.letter }).minBy(length)

/** The letter of the [n]th Stop added: A to Z, then AA, AB and so on. */
fun stopLetter(n: Int): String = if (n < 26) ('A' + n).toString() else stopLetter(n / 26 - 1) + ('A' + n % 26)

/**
 * The Stops of a route, in order, and the legs that keep a Line's or Track's exact shape
 * ([shapes]). Every other leg is found along trails, or straight. Immutable, so each change can
 * be undone. A shape stays with its two Stops: it's used while they're next to each other in
 * that order, so reordering them away and back brings it back.
 * [letters]: how many have been given. [finding]: opened with Find route, so Stops added go
 * before the last one, where it goes, until that one is moved or removed.
 */
data class RoutePlan(
    val stops: List<RouteStop> = emptyList(),
    val shapes: Map<LegKey, Shape> = emptyMap(),
    val letters: Int = 0,
    val finding: Boolean = false,
) {
    val size: Int get() = stops.size

    /** The shape of the leg from Stop [i] to the next, if it keeps one. */
    fun shapeAfter(i: Int): Shape? = stops.getOrNull(i + 1)?.let { shapes[LegKey(stops[i].letter, it.letter)] }

    /** Each leg's shape, or null where it's found along trails or straight. */
    val legShapes: List<Shape?> get() = (0 until stops.size - 1).map(::shapeAfter)

    /** A new Stop at the end, or before where Find route goes, or before Stop [before] (by letter) if it's there. */
    fun add(at: LatLon, name: String? = null, before: String? = null): RoutePlan {
        val stop = RouteStop(at, stopLetter(letters), name)
        val i = before?.let { b -> stops.indexOfFirst { it.letter == b }.takeIf { it >= 0 } }
            ?: if (finding && stops.isNotEmpty()) stops.lastIndex else stops.size
        return copy(stops = stops.toMutableList().apply { add(i, stop) }, letters = letters + 1).attach(i)
    }

    fun remove(i: Int): RoutePlan =
        detach(i).let { it.copy(stops = it.stops.filterIndexed { j, _ -> j != i }, finding = finding && i != stops.lastIndex) }

    /** Stop [from] moved to place [to] in the order. */
    fun move(from: Int, to: Int): RoutePlan {
        if (from == to || from !in stops.indices || to !in stops.indices) return this
        val out = detach(from)
        val moved = out.stops.toMutableList().apply { add(to, removeAt(from)) }
        return out.copy(stops = moved, finding = finding && moved.last() == stops.last()).attach(to)
    }

    /**
     * Stop [i] moved on the map to [at] (onto Point [name], if it's on one). On the line it splits, it splits it there instead; at
     * the end of a line, moved along it, the line ends there. Moved off it, those legs are
     * found like any other.
     */
    fun moveStopTo(i: Int, at: LatLon, name: String? = null): RoutePlan {
        val out = detach(i)
        val stop = stops[i].copy(at = at, name = name)
        var shapes = out.shapes
        // A line that ends at it: cut where it now is, or no longer kept.
        stops.getOrNull(i - 1)?.let { before ->
            val key = LegKey(before.letter, stop.letter)
            shapes[key]?.let { s -> shapes = shapes - key + (cut(s, at)?.let { (head, _) -> mapOf(key to head) } ?: emptyMap()) }
        }
        stops.getOrNull(i + 1)?.let { after ->
            val key = LegKey(stop.letter, after.letter)
            shapes[key]?.let { s -> shapes = shapes - key + (cut(s, at)?.let { (_, tail) -> mapOf(key to tail) } ?: emptyMap()) }
        }
        return out.copy(stops = stops.toMutableList().apply { set(i, stop) }, shapes = shapes, finding = finding && i != stops.lastIndex).attach(i)
    }

    /** The other way round: the last Stop first, along each line backwards. */
    fun reversed(): RoutePlan = copy(
        stops = stops.reversed(),
        shapes = shapes.entries.associate { (k, s) -> LegKey(k.to, k.from) to reverse(s) },
        finding = false,
    )

    /**
     * Stop [i] about to leave its place: if the legs either side of it keep the same line (it
     * split it), they're joined again, so the line goes on past where it was.
     */
    private fun detach(i: Int): RoutePlan {
        val before = stops.getOrNull(i - 1) ?: return this
        val after = stops.getOrNull(i + 1) ?: return this
        val a = shapes[LegKey(before.letter, stops[i].letter)] ?: return this
        val b = shapes[LegKey(stops[i].letter, after.letter)] ?: return this
        return copy(shapes = shapes + (LegKey(before.letter, after.letter) to join(a, b)))
    }

    /** Stop [i] has just come to its place: if it's on the line kept between the Stops either side, it splits it. */
    private fun attach(i: Int): RoutePlan {
        val before = stops.getOrNull(i - 1) ?: return this
        val after = stops.getOrNull(i + 1) ?: return this
        val key = LegKey(before.letter, after.letter)
        val (head, tail) = shapes[key]?.let { cut(it, stops[i].at) } ?: return this
        return copy(shapes = shapes - key + (LegKey(before.letter, stops[i].letter) to head) + (LegKey(stops[i].letter, after.letter) to tail))
    }

    companion object {
        /** A route along a Line or Track: a Stop at each end, and the leg between keeps its shape. */
        fun along(shape: Shape, reversed: Boolean = false): RoutePlan {
            // A one-fix segment (a Track resumed then stopped) has no way along it to end at.
            val s = shape.filter { it.size >= 2 }.let { if (reversed) reverse(it) else it }
            if (s.isEmpty()) return RoutePlan()
            val a = RouteStop(s.first().first(), stopLetter(0))
            val b = RouteStop(s.last().last(), stopLetter(1))
            return RoutePlan(listOf(a, b), mapOf(LegKey(a.letter, b.letter) to s), letters = 2)
        }
    }
}

/** A Stop this close to a line kept on a leg splits it. */
const val ON_LINE_M = 25.0

private fun reverse(s: Shape): Shape = s.reversed().map { it.reversed() }

/** [a] then [b], as one segment where they meet. */
private fun join(a: Shape, b: Shape): Shape {
    if (a.isEmpty()) return b
    if (b.isEmpty()) return a
    val last = a.last()
    val first = b.first()
    return if (Geodesy.distance(last.last(), first.first()) < 1) a.dropLast(1) + listOf(last + first.drop(1)) + b.drop(1) else a + b
}

/** [s] cut where it's closest to [p]: what's before and after. Null if it isn't within [ON_LINE_M]. */
internal fun cut(s: Shape, p: LatLon): Pair<Shape, Shape>? {
    var best: Triple<Int, RouteLine, LinePlace>? = null
    s.forEachIndexed { i, seg ->
        if (seg.size < 2) return@forEachIndexed
        val line = RouteLine(seg)
        val place = line.closest(p) ?: return@forEachIndexed
        if (place.distance < (best?.third?.distance ?: Double.MAX_VALUE)) best = Triple(i, line, place)
    }
    val (i, line, place) = best ?: return null
    if (place.distance > ON_LINE_M) return null
    val head = s.take(i) + listOf(line.part(0.0, place.along))
    val tail = listOf(line.part(place.along, line.length)) + s.drop(i + 1)
    return head to tail
}

/**
 * The way through [points], leg by leg: those with a shape ([shapes], one per leg) along it,
 * joined straight to the Stops either end when they aren't on it; the rest along [trails] if
 * there are any, or straight.
 */
fun plannedWay(
    points: List<LatLon>,
    shapes: List<Shape?>,
    trails: TrailNetwork?,
    /** How a leg without a shape is found, if not with those next to it (to reuse ways already found). */
    leg: ((LatLon, LatLon) -> TrailRoute)? = null,
): TrailRoute {
    val pieces = ArrayList<TrailRoute.Piece>()
    val legEnds = ArrayList<Int>()
    var i = 0
    while (i < points.size - 1) {
        val shape = shapes.getOrNull(i)
        if (shape == null && leg != null) {
            pieces += leg(points[i], points[i + 1]).pieces
            legEnds += pieces.size
            i++
            continue
        }
        if (shape == null) {
            // As many legs without a shape as follow, found together.
            var j = i + 1
            while (j < points.size - 1 && shapes.getOrNull(j) == null) j++
            val way = wayThrough(points.subList(i, j + 1), trails)
            val before = pieces.size
            pieces += way.pieces
            way.legEnds.forEach { legEnds += before + it }
            i = j
            continue
        }
        val segments = shape.filter { it.size >= 2 }
        if (segments.isEmpty()) {
            pieces += TrailRoute.Piece(listOf(points[i], points[i + 1]), onTrail = false)
            legEnds += pieces.size
            i++
            continue
        }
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
