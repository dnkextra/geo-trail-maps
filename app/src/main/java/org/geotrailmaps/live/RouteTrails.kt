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
     * The same object if nothing changed.
     */
    fun opened(map: String, network: TrailNetwork, me: LatLon?, ahead: () -> List<LatLon>): RouteTrails {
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

    /** How far [p] is from the trails: exactly inside the box around them, as one long trail makes that huge. */
    private fun TrailNetwork.nearest(p: LatLon) = distanceFrom(p).takeIf { it > 0 } ?: snap(p)?.distance ?: 0.0

    /** Without [map]'s, e.g. once it's deleted. */
    fun without(map: String) = if (maps.none { it.map == map }) this else RouteTrails(maps.filter { it.map != map })

    /**
     * New networks for those that have any of the lines [gone] (no longer trails), without them.
     * One stays where another copy of it is still a trail: in a [global] layer (the same file
     * imported twice, say), or one of the map's [own]. Slow: not for the main thread.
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
     * Each map's way goes to the place on its trails nearest [b]. From there it goes on along
     * another map's rather than straight, if that costs less: a trail often stops at a map's
     * edge, and a straight part is followed as it is, so no new way would be found from there.
     * Straight if no map has trails for it.
     */
    fun way(a: LatLon, b: LatLon, fromMe: Boolean = false): TrailRoute {
        val latest = maps.inReach(a, b).firstOrNull()
        var best: TrailRoute? = null
        var least = Double.MAX_VALUE
        // On from [at], where the trails of [done] end, along those of each map not used yet.
        fun search(done: List<TrailRoute.Piece>, at: LatLon, left: List<Entry>, others: Boolean) {
            for (m in left.inReach(at, b)) {
                val on = m.network.route(listOf(at, b)).pieces
                if (on.none { it.onTrail }) continue
                val pieces = done + on
                val other = others || m !== latest
                val extra = if (other) OTHER_MAP else 0.0
                val cost = cost(pieces, fromMe) + extra
                if (cost < least) { best = TrailRoute(pieces, listOf(pieces.size)); least = cost }
                val end = pieces.last()
                // Not where it can't cost less, even with a trail straight there: most ways end here.
                if (end.onTrail || cost - end.length * OFF_TRAIL + (if (other) 0.0 else OTHER_MAP) >= least) continue
                search(pieces.dropLast(1), end.points.first(), left - m, other)
            }
        }
        search(emptyList(), a, maps, others = false)
        return best ?: straightRoute(listOf(a, b))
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
        /** How much further along trails is worth it for each metre less off them. */
        private const val OFF_TRAIL = 5.0
        /** How much less a way using another map's trails than the latest's has to cost: some 80 m off trail. */
        private const val OTHER_MAP = 500.0
    }
}
