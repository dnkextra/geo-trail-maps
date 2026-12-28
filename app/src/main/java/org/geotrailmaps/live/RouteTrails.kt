package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.geo.TrailRoute
import org.geotrailmaps.geo.route
import org.geotrailmaps.geo.straightRoute

/**
 * The trails new ways are found along while navigating: those of the last few maps opened, the
 * latest first. Which map's are followed is chosen for each leg when its way is found, as only
 * then is it known where from: a map looked at on the way, far off or of a later part of the
 * route, doesn't take the trails around you away. They aren't joined into one network: that's
 * slow, and the same trail drawn a little apart on two maps would become a tangle.
 */
class RouteTrails private constructor(private val maps: List<Entry>) {
    private class Entry(val map: String, val network: TrailNetwork)

    /** The ids of the maps whose trails these are, the latest first. */
    internal val from: List<String> get() = maps.map { it.map }

    /**
     * With [map] opened, or its trails changed to [network]. If that's more than [MAX_MAPS], the
     * one farthest from [me] goes, or of those equally near, from the way [ahead]: looking at
     * several other maps, even of the same route, doesn't push out the one being walked on.
     * The same object if nothing changed. If it isn't [whole], as trails kept with maps near [map]
     * are still being read or there isn't the memory for them, what there is of it already stays:
     * they aren't gone.
     */
    fun opened(map: String, latest: TrailNetwork, me: LatLon?, whole: Boolean = true, ahead: () -> List<LatLon>): RouteTrails {
        val network = if (whole) latest else maps.find { it.map == map }?.network ?: latest
        if (maps.firstOrNull()?.let { it.map == map && it.network === network } == true) return this
        if (network.isEmpty) return without(map)
        val others = maps.filter { it.map != map }
        val kept = if (others.size < MAX_MAPS) others else {
            val points = ahead()
            val toMe = others.associateWith { o -> me?.let { o.network.nearest(it) } ?: 0.0 }
            val toWay = others.associateWith { o -> points.minOfOrNull(o.network::distanceFrom) ?: 0.0 }
            val nearest = others.sortedWith(compareBy({ toMe[it] }, { toWay[it] })).take(MAX_MAPS - 1)
            others.filter { it in nearest }
        }
        return RouteTrails(listOf(Entry(map, network)) + kept)
    }

    /** How far [p] is from the trails: inside the box around them (one long trail makes that huge) from the trails themselves, as far as matters. */
    private fun TrailNetwork.nearest(p: LatLon) = distanceFrom(p).takeIf { it > 0 } ?: snap(p, NEAR_M)?.distance ?: NEAR_M

    /** Without [map]'s, e.g. once it's deleted. */
    fun without(map: String) = if (maps.none { it.map == map }) this else RouteTrails(maps.filter { it.map != map })

    /** The maps with any of these [lines]. Slow: not for the main thread. */
    fun having(lines: Set<List<LatLon>>): List<String> = maps.filter { m -> m.network.lines.any { it in lines } }.map { it.map }

    /**
     * New networks for those that have any of the lines [gone] (no longer trails), without them.
     * One stays where another copy of it is still a trail: in a [global] layer (the same file
     * imported twice, say), or one of the map's [own], those of maps near it included. Slow: not for the main thread.
     */
    fun rebuiltWithout(gone: Set<List<LatLon>>, global: List<List<LatLon>>, own: Map<String, List<List<LatLon>>>): Map<TrailNetwork, TrailNetwork> {
        val lines = gone - global.toHashSet()
        return maps.mapNotNull { m ->
            val drop = lines - own[m.map].orEmpty().toHashSet()
            val left = m.network.lines.filter { it !in drop }
            if (left.size == m.network.lines.size) null else m.network to TrailNetwork(left)
        }.toMap()
    }

    /** With each network in [by] replaced by its new one; any replaced meanwhile by its map stays as it is. */
    fun replaced(by: Map<TrailNetwork, TrailNetwork>) =
        RouteTrails(maps.map { Entry(it.map, by[it.network] ?: it.network) }.filter { !it.network.isEmpty })

    /** The maps that could have trails for a way from [a] to [b]: the rest are so far off that it would be straight, and slow to search from there. */
    private fun List<Entry>.inReach(a: LatLon, b: LatLon) = Geodesy.distance(a, b).let { d -> filter { it.network.distanceFrom(a) + it.network.distanceFrom(b) < d } }
    internal fun searched(a: LatLon, b: LatLon): List<String> = maps.inReach(a, b).map { it.map }

    /** The way of each leg of a plan for someone at [me]. */
    fun legsFrom(me: LatLon): (LatLon, LatLon) -> TrailRoute = { a, b -> way(a, b, fromMe = a == me) }

    /**
     * The way from [a] to [b] that costs least: its length, with each metre off trail counted as
     * [OFF_TRAIL] m more, and as much again before its first trail if someone is at [a] now
     * ([fromMe]), so they aren't sent off the trail they're on for one a little better. Using any
     * but the latest map's trails costs [OTHER_MAP] m, as maps draw the same trail a little apart.
     *
     * Each map's way goes to the place on its trails nearest [b]. It can change to another map's
     * on the way there, where they meet, or from that place, where a trail often stops at a map's
     * edge: a straight part is followed as it is, so no new way would be found from there.
     * Straight if no map has trails for it.
     */
    fun way(a: LatLon, b: LatLon, fromMe: Boolean = false): TrailRoute {
        val usable = maps.inReach(a, b)
        val onwards = HashMap<Entry, Onward?>()
        var best: TrailRoute? = null
        var least = Double.MAX_VALUE
        // On from [at], where [done] ends, along [m]'s trails, and from those along others'.
        fun search(done: List<TrailRoute.Piece>, at: LatLon, m: Entry, changes: Int) {
            val on = m.network.route(listOf(at, b)).pieces
            val trail = on.firstOrNull { it.onTrail } ?: return
            val pieces = done + on
            val cost = cost(pieces, fromMe) + if (changes > 0 || m !== usable.first()) OTHER_MAP else 0.0
            if (cost < least) { best = TrailRoute(pieces, listOf(pieces.size)); least = cost }
            if (changes == MAX_CHANGES) return
            val before = done + on.takeWhile { !it.onTrail }
            val line = RouteLine(trail.points)
            for (n in maps) if (n !== m) {
                val change = changeTo(n, line, b, least - cost(before, fromMe) - OTHER_MAP) { onwards.getOrPut(n) { onward(n, b) } } ?: continue
                search(before + TrailRoute.Piece(line.part(0.0, change), onTrail = true), line.pointAt(change), n, changes + 1)
            }
        }
        for (m in usable) search(emptyList(), a, m, 0)
        return best ?: straightRoute(listOf(a, b))
    }

    /** What's left to [b] along a map's trails: [end], the nearest place on them to it, and how far it is to there. */
    private class Onward(val end: TrailNetwork.Snap, val toEnd: (TrailNetwork.Snap) -> Double)

    private fun onward(m: Entry, b: LatLon) = m.network.snap(b)?.let { Onward(it, m.network.distancesTo(it)) }

    /**
     * How far along [line] to change to [n]'s trails: of everywhere they come within [MEET_M],
     * and its end, where the way on to [b] costs least. Not simply where they first meet, which
     * may be with a trail that goes nowhere. Null if none can cost less than [most].
     */
    private fun changeTo(n: Entry, line: RouteLine, b: LatLon, most: Double, onward: () -> Onward?): Double? {
        var best: Double? = null
        var least = Double.MAX_VALUE
        fun consider(along: Double, p: LatLon, s: TrailNetwork.Snap) {
            // Not at its start: that's the way along the other map's by itself.
            if (along < 1 || along + s.distance * (1 + OFF_TRAIL) + Geodesy.distance(s.point, b) >= most) return
            val on = onward() ?: return
            if (Geodesy.distance(p, b) <= s.distance + on.end.distance) return // straight there, as in [route]
            // What's off trail after its end costs the same from everywhere.
            val cost = along + s.distance * (1 + OFF_TRAIL) + on.toEnd(s)
            if (cost < least) { best = along; least = cost }
        }
        fun consider(along: Double, p: LatLon) = n.network.snap(p, MEET_M)?.let { consider(along, p, it) }
        var along = 0.0
        while (along < line.length) {
            val p = line.pointAt(along)
            if (along + Geodesy.distance(p, b) >= most) break // nor any further on
            consider(along, p)
            // Often enough not to miss one crossing it, and as far as there can't be any.
            along += maxOf(MEET_M, n.network.distanceFrom(p) - MEET_M)
        }
        // Closer to where they do meet.
        best?.let { near ->
            for (i in -4..4) (near + i * MEET_M / 5).let { if (it in 0.0..line.length) consider(it, line.pointAt(it)) }
        }
        val end = line.points.last()
        if (listOf(n).inReach(end, b).isNotEmpty()) n.network.snap(end)?.let { consider(line.length, end, it) }
        return best
    }

    private fun cost(pieces: List<TrailRoute.Piece>, fromMe: Boolean): Double {
        val toTrail = if (fromMe) pieces.takeWhile { !it.onTrail }.sumOf { it.length } else 0.0
        return pieces.sumOf { if (it.onTrail) it.length else it.length * (1 + OFF_TRAIL) } + toTrail * OFF_TRAIL
    }

    companion object {
        /** Every way is straight. */
        val NONE = RouteTrails(emptyList())
        /** Enough for a route over two maps and a look at another; each one more is another to search for every way. */
        internal const val MAX_MAPS = 3
        /** How often a way can change maps: enough to go over all of them, or along another's between two trails of one. */
        private const val MAX_CHANGES = 2
        /** Trails this close meet: maps draw the same place a little apart. */
        private const val MEET_M = 25.0
        /** Trails further than this from someone aren't around them: which map's are nearer doesn't matter. */
        private const val NEAR_M = 2000.0
        /** How much further along trails is worth it for each metre less off them. */
        private const val OFF_TRAIL = 5.0
        /** How much less a way using another map's trails than the latest's has to cost: some 80 m off trail. */
        private const val OTHER_MAP = 500.0
    }
}
