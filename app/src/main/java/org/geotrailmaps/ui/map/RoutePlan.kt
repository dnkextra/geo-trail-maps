package org.geotrailmaps.ui.map

import org.geotrailmaps.geo.LatLon

/** A Stop while a route is planned: where it is, and the name of the Point it was put on, if any. */
data class PlanStop(val at: LatLon, val name: String? = null)

/**
 * The Stops of a route being planned in Navigate, in order. Immutable, so each edit can be undone.
 * [finding]: opened with Find route, so Stops tapped go before the last one, where it goes. Once
 * that one is moved from the end or removed, new Stops go at the end again.
 */
data class RoutePlan(val stops: List<PlanStop> = emptyList(), val finding: Boolean = false) {
    val size get() = stops.size

    /** [stop] at [index], or (for a tap) at the end, before where Find route goes. */
    fun add(stop: PlanStop, index: Int? = null): RoutePlan {
        val at = (index ?: if (finding && stops.isNotEmpty()) stops.lastIndex else stops.size).coerceIn(0, stops.size)
        return copy(stops = stops.toMutableList().apply { add(at, stop) })
    }

    /** Stop [i] moved to [to]: it keeps its place in the order. */
    fun replace(i: Int, to: PlanStop): RoutePlan = copy(stops = stops.toMutableList().apply { set(i, to) })

    fun remove(i: Int): RoutePlan = RoutePlan(stops.toMutableList().apply { removeAt(i) }, finding && i != stops.lastIndex)

    /** Stop [i] one place earlier ([by] -1) or later (1). */
    fun reorder(i: Int, by: Int): RoutePlan {
        val j = i + by
        if (j !in stops.indices) return this
        val moved = stops.toMutableList().apply { add(j, removeAt(i)) }
        return RoutePlan(moved, finding && i != stops.lastIndex && j != stops.lastIndex)
    }

    /** The other way round: the last Stop first. */
    fun reversed(): RoutePlan = RoutePlan(stops.reversed(), finding = false)
}

/**
 * Where a Stop tapped on the route's leg [leg] goes in [RoutePlan.stops], so the route still
 * passes through it between that leg's ends. The legs go from where you are, [fromMe], or else
 * from the first Stop.
 */
fun stopIndexForLeg(leg: Int, fromMe: Boolean): Int = if (fromMe) leg else leg + 1

/** What a Stop is called in the list and to TalkBack: the Point's name it was put on, or its number. */
fun planStopName(plan: RoutePlan, i: Int): String {
    val name = plan.stops[i].name?.takeIf { it.isNotBlank() }
    val number = "Stop ${i + 1}"
    return if (name != null) "$number, $name" else number
}
