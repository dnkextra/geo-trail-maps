package org.geotrailmaps.live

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
 * slow and big, and the same trail drawn a little apart on two maps would become a tangle.
 */
class RouteTrails private constructor(private val maps: List<Entry>) {
    private class Entry(val map: String, val network: TrailNetwork)

    /** The ids of the maps whose trails these are, the latest first. */
    internal val from: List<String> get() = maps.map { it.map }

    /**
     * With [map] opened, or its trails changed to [network]. If that's more than [MAX_MAPS], the
     * one farthest from the way [ahead] goes, so looking at several distant maps doesn't push out
     * the one being walked on. The same object if nothing changed.
     */
    fun opened(map: String, network: TrailNetwork, ahead: () -> List<LatLon>): RouteTrails {
        if (maps.firstOrNull()?.let { it.map == map && it.network === network } == true) return this
        if (network.isEmpty) return without(map)
        val others = maps.filter { it.map != map }
        val kept = if (others.size < MAX_MAPS) others else {
            val points = ahead()
            val nearest = others.sortedBy { o -> points.minOfOrNull(o.network::distanceFrom) ?: 0.0 }.take(MAX_MAPS - 1)
            others.filter { it in nearest }
        }
        return RouteTrails(listOf(Entry(map, network)) + kept)
    }

    /** Without [map]'s, e.g. once it's deleted. */
    fun without(map: String) = if (maps.none { it.map == map }) this else RouteTrails(maps.filter { it.map != map })

    /**
     * The way from [a] to [b]: along the latest map's trails, unless they're no use for it or
     * another's leave much less of it off trail. Straight if none has any for it.
     */
    fun way(a: LatLon, b: LatLon): TrailRoute = maps.map { it.network.route(listOf(a, b)) }
        .filter { way -> way.pieces.any { it.onTrail } }
        .reduceOrNull { best, older -> if (older.offTrail < best.offTrail - MUCH_LESS_M) older else best }
        ?: straightRoute(listOf(a, b))

    companion object {
        /** Every way is straight. */
        val NONE = RouteTrails(emptyList())
        /** Enough for a route over two maps and a look at another, without keeping many large networks. */
        internal const val MAX_MAPS = 3
        /** Maps draw the same trail a little apart, which is no reason to prefer an older one. */
        private const val MUCH_LESS_M = 100.0
    }
}
