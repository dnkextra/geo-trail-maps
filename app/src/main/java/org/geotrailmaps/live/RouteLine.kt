package org.geotrailmaps.live

import org.geotrailmaps.geo.EARTH_RADIUS_M
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.closestOnSegment
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/** A place on a line: how far [along] it is, and how far it is from the position it was found for (m). */
data class LinePlace(val along: Double, val distance: Double)

/**
 * A line that can be searched for the places on it near a position. [segmentStarts] are the
 * points that start a new segment: the gap before each isn't on the
 * line, and has next to no length (some, so each end is its own place along it).
 */
class RouteLine(val points: List<LatLon>, val segmentStarts: Set<Int> = emptySet()) {
    /** How far along the line each point is. */
    private val alongs = points.indices.drop(1)
        .map { if (it in segmentStarts) GAP_LENGTH_M else Geodesy.distance(points[it - 1], points[it]) }
        .runningFold(0.0) { sum, d -> sum + d }
    val length: Double get() = alongs.lastOrNull() ?: 0.0

    /** How far along the line point [i] is. */
    fun alongOf(i: Int): Double = alongs.getOrElse(i) { length }

    /**
     * The closest place on each pass of the line within [reach] of [p], in order along it. The
     * line has to go [APART_M] further away in between for two places to count as separate
     * passes, so wiggles in it don't.
     */
    fun passes(p: LatLon, reach: Double): List<LinePlace> {
        val found = ArrayList<LinePlace>()
        var low: LinePlace? = null // the closest place on this pass, while getting closer
        var high = Double.MAX_VALUE // the furthest since the last pass, while getting further away
        fun visit(at: LinePlace) {
            val l = low
            if (l == null) {
                if (at.distance <= high - APART_M) low = at else high = maxOf(high, at.distance)
            } else if (at.distance < l.distance) {
                low = at
            } else if (at.distance >= l.distance + APART_M) {
                found += l
                low = null
                high = at.distance
            }
        }
        visitPlaces(p, ::visit)
        low?.let { found += it }
        return found.filter { it.distance <= reach }
    }

    /** The closest place on the line to [p]; null if the line has no points. */
    fun closest(p: LatLon): LinePlace? {
        var best: LinePlace? = null
        visitPlaces(p) { at -> if (at.distance < (best?.distance ?: Double.MAX_VALUE)) best = at }
        return best
    }

    /** Each point and the closest place on each segment, in order: the distance from [p] only turns at these. */
    private fun visitPlaces(p: LatLon, visit: (LinePlace) -> Unit) {
        // Metres east and north of p: plenty accurate close to it, which is where it matters.
        val perDegree = EARTH_RADIUS_M * PI / 180
        val perLon = perDegree * cos(p.lat * PI / 180)
        fun x(q: LatLon) = (q.lon - p.lon) * perLon
        fun y(q: LatLon) = (q.lat - p.lat) * perDegree
        points.forEachIndexed { i, a ->
            visit(LinePlace(alongs[i], hypot(x(a), y(a))))
            val b = points.getOrNull(i + 1)?.takeIf { i + 1 !in segmentStarts } ?: return@forEachIndexed
            val t = closestOnSegment(0.0, 0.0, x(a), y(a), x(b), y(b))
            if (t > 0 && t < 1) {
                visit(LinePlace(alongs[i] + t * (alongs[i + 1] - alongs[i]), hypot(x(a) + t * (x(b) - x(a)), y(a) + t * (y(b) - y(a)))))
            }
        }
    }

    /** The point [along] the line. */
    fun pointAt(along: Double): LatLon {
        val i = alongs.binarySearch(along).let { if (it >= 0) it else -it - 2 }.coerceIn(0, points.lastIndex)
        val next = points.getOrNull(i + 1) ?: return points[i]
        val span = alongs[i + 1] - alongs[i]
        val t = if (span > 0) ((along - alongs[i]) / span).coerceIn(0.0, 1.0) else 0.0
        return LatLon(points[i].lat + t * (next.lat - points[i].lat), points[i].lon + t * (next.lon - points[i].lon))
    }

    /** The part of the line between [from] and [to] along it. */
    fun part(from: Double, to: Double): List<LatLon> =
        listOf(pointAt(from)) + points.indices.filter { alongs[it] > from && alongs[it] < to }.map { points[it] } + pointAt(to)

    /**
     * [part] from [from] to [to], in a piece for each segment it crosses (the gaps between aren't
     * drawn). Ending or starting right at a gap, it ends or starts on that side of it.
     */
    fun segments(from: Double, to: Double): List<List<LatLon>> {
        val starts = (listOf(0) + segmentStarts.sorted()).distinct()
        return starts.mapIndexedNotNull { k, a ->
            val b = (starts.getOrNull(k + 1) ?: points.size) - 1
            val lo = maxOf(from, alongs[a])
            val hi = minOf(to, alongs[b])
            if (lo > hi || (lo == hi && lo != from && hi != to)) return@mapIndexedNotNull null
            fun at(along: Double) = if (along <= alongs[a]) points[a] else if (along >= alongs[b]) points[b] else pointAt(along)
            listOf(at(lo)) + (a..b).filter { alongs[it] > lo && alongs[it] < hi }.map { points[it] } + at(hi)
        }.ifEmpty { listOf(listOf(pointAt(from), pointAt(to))) }
    }

    private companion object {
        const val APART_M = 10.0
        const val GAP_LENGTH_M = 0.01
    }
}
