package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.geo.TrailRoute
import org.geotrailmaps.geo.route
import org.geotrailmaps.geo.straightRoute
import kotlin.math.abs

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
            val nearest = others.sortedWith(
                compareBy({ o -> me?.let(o.network::distanceFrom) ?: 0.0 }, { o -> points.minOfOrNull(o.network::distanceFrom) ?: 0.0 }),
            ).take(MAX_MAPS - 1)
            others.filter { it in nearest }
        }
        return RouteTrails(listOf(Entry(map, network)) + kept)
    }

    /** Without [map]'s, e.g. once it's deleted. */
    fun without(map: String) = if (maps.none { it.map == map }) this else RouteTrails(maps.filter { it.map != map })

    /**
     * New networks for those that have any of the lines [gone] (no longer trails), without them;
     * a map keeps any that are still its [own] trails. Slow: not for the main thread.
     */
    fun rebuiltWithout(gone: Set<List<LatLon>>, own: Map<String, Set<List<LatLon>>>): Map<TrailNetwork, TrailNetwork> =
        maps.mapNotNull { m ->
            val left = m.network.lines.filter { it !in gone || it in own[m.map].orEmpty() }
            if (left.size == m.network.lines.size) null else m.network to TrailNetwork(left)
        }.toMap()

    /** With each network in [by] replaced by its new one; any replaced meanwhile by its map stays as it is. */
    fun replaced(by: Map<TrailNetwork, TrailNetwork>) =
        RouteTrails(maps.map { Entry(it.map, by[it.network] ?: it.network) }.filter { !it.network.isEmpty })

    /** The maps that could have trails for a way from [a] to [b]: the rest are so far off that it would be straight, and slow to search from there. */
    private fun inReach(a: LatLon, b: LatLon) = Geodesy.distance(a, b).let { d -> maps.filter { it.network.distanceFrom(a) + it.network.distanceFrom(b) < d } }
    internal fun searched(a: LatLon, b: LatLon): List<String> = inReach(a, b).map { it.map }

    /** The way of each leg of a plan for someone at [me]. */
    fun legsFrom(me: LatLon): (LatLon, LatLon) -> TrailRoute = { a, b -> way(a, b, fromMe = a == me) }

    /**
     * The way from [a] to [b]: along the latest map's trails, unless they're no use for it or
     * another map's are [better]. Straight if none has any for it. [fromMe]: someone is at [a] now.
     */
    fun way(a: LatLon, b: LatLon, fromMe: Boolean = false): TrailRoute = inReach(a, b).map { it.network.route(listOf(a, b)) }
        .filter { way -> way.pieces.any { it.onTrail } }
        .reduceOrNull { latest, older -> if (better(older, latest, fromMe)) older else latest }
        ?: straightRoute(listOf(a, b))

    /**
     * Whether [older] is worth taking over the [latest] map's way. For someone standing at the
     * start, the one that's on a trail sooner, however much of the far end is off trail: that can
     * still be found from there, and being sent off the trail they're on, again and again, is
     * worse. But only if that trail is worth more than it saves: not a stub, or a long way round.
     * Otherwise by [cost], and only if it's clearly less, as maps draw the same trail a little apart.
     */
    private fun better(older: TrailRoute, latest: TrailRoute, fromMe: Boolean): Boolean {
        val saved = if (fromMe) abs(older.toTrail - latest.toTrail) else 0.0
        if (saved > CLOSE_M) {
            val sooner = if (older.toTrail < latest.toTrail) older else latest
            val later = if (sooner === older) latest else older
            if (sooner.length - sooner.offTrail >= saved && sooner.length - later.length <= saved * WORTH) return sooner === older
        }
        return older.cost + CLOSE_M * WORTH < latest.cost * CLEARLY
    }

    /** How far it is to its first trail. */
    private val TrailRoute.toTrail: Double get() = pieces.takeWhile { !it.onTrail }.sumOf { it.length }

    /** Its length, with each metre off trail worth going [WORTH] m further to avoid. */
    private val TrailRoute.cost: Double get() = length + offTrail * WORTH

    companion object {
        /** Every way is straight. */
        val NONE = RouteTrails(emptyList())
        /** Enough for a route over two maps and a look at another; each one more is another to search for every way. */
        internal const val MAX_MAPS = 3
        /** Off trail, less than this much more or less doesn't matter. */
        private const val CLOSE_M = 100.0
        /** How much further along trails is worth it for each metre less off them. */
        private const val WORTH = 5.0
        /** An older map's way has to cost less than this much of the latest's. */
        private const val CLEARLY = 0.9
    }
}
