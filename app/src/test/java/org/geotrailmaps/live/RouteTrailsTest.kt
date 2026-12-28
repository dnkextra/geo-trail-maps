package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Places are metres east and north of a point. */
class RouteTrailsTest {
    private fun at(x: Double, y: Double) = Geodesy.destination(Geodesy.destination(LatLon(45.0, -110.0), 90.0, x), 0.0, y)
    private fun trail(vararg xy: Pair<Int, Int>) = TrailNetwork(listOf(xy.map { (x, y) -> at(x.toDouble(), y.toDouble()) }))

    private val me = at(0.0, 0.0)
    private val stop = at(2000.0, 0.0)
    private val ahead = { listOf(me, stop) }
    private fun RouteTrails.open(map: String, network: TrailNetwork) = opened(map, network, ahead)

    /** From here to the Stop, by a corner: 3 km. */
    private val here = trail(0 to 0, 0 to 500, 2000 to 500, 2000 to 0)
    private val distant = trail(300_000 to 0, 301_000 to 0, 302_000 to 1000)
    private val walking = RouteTrails.NONE.open("here", here)

    @Test
    fun straightWithNoTrails() {
        val way = RouteTrails.NONE.way(me, stop)
        assertEquals(2000.0, way.length, 5.0)
        assertFalse(way.pieces.any { it.onTrail })
        // Nor with only a distant map's: they're no use from here.
        assertEquals(way.points, RouteTrails.NONE.open("distant", distant).way(me, stop).points)
    }

    @Test
    fun aDistantMapDoesntTakeTheTrailsAway() {
        val way = walking.open("distant", distant).way(me, stop)
        assertEquals(3000.0, way.length, 10.0)
        assertEquals(0.0, way.offTrail, 1.0)
        assertEquals(way.points, walking.open("bare", TrailNetwork(emptyList())).way(me, stop).points)
    }

    @Test
    fun evenAShortWayStaysOnTrails() {
        // Straight there would be only 60 m off trail.
        val way = walking.open("distant", distant).way(at(0.0, 470.0), at(30.0, 500.0))
        assertTrue(way.pieces.any { it.onTrail })
    }

    @Test
    fun theLatestMapWithTrailsForItIsFollowed() {
        // Another map of the same place, with a shorter trail that starts and ends 20 m away.
        val both = walking.open("newer", trail(0 to 20, 2000 to 20))
        assertEquals(2040.0, both.way(me, stop).length, 10.0)
        // Back to the first.
        val back = both.open("here", here)
        assertEquals(listOf("here", "newer"), back.from)
        assertEquals(3000.0, back.way(me, stop).length, 10.0)
    }

    @Test
    fun eachLegHasTheMapThatCoversIt() {
        // The next map starts where this one ends, a little of it reaching back towards us.
        val next = trail(1500 to 0, 2000 to 0, 2000 to -500, 4000 to -500, 4000 to 0)
        val both = walking.open("next", next)
        assertEquals(3000.0, both.way(me, stop).length, 10.0) // not 1.5 km off trail to reach the latest
        assertEquals(3000.0, both.way(stop, at(4000.0, 0.0)).length, 10.0)
        assertEquals(0.0, both.way(stop, at(4000.0, 0.0)).offTrail, 1.0)
    }

    @Test
    fun trailsChangedOnAMapReplaceItsOwn() {
        val edited = walking.open("here", trail(0 to 0, 2000 to 0))
        assertEquals(listOf("here"), edited.from)
        assertEquals(2000.0, edited.way(me, stop).length, 5.0)
        // All of them removed, or the map deleted.
        assertTrue(edited.open("here", TrailNetwork(emptyList())).from.isEmpty())
        assertTrue(edited.without("here").from.isEmpty())
    }

    @Test
    fun theSameObjectWhenNothingChanged() {
        assertSame(walking, walking.open("here", here))
        assertSame(walking, walking.without("other"))
        assertSame(walking, walking.open("bare", TrailNetwork(emptyList())))
    }

    @Test
    fun onlyAFewAreKeptAndThoseOnTheWay() {
        var trails = walking.open("next", trail(2000 to 0, 4000 to 0))
        for (i in 1..5) trails = trails.open("distant $i", trail(i * 100_000 to 0, i * 100_000 + 1000 to 0))
        assertEquals(listOf("distant 5", "next", "here"), trails.from)
        assertEquals(RouteTrails.MAX_MAPS, trails.from.size)
        // Of those equally near, the latest stay.
        val near = listOf("a", "b", "c", "d").fold(RouteTrails.NONE) { t, m -> t.open(m, trail(0 to 0, 2000 to 0)) }
        assertEquals(listOf("d", "c", "b"), near.from)
    }

    @Test
    fun distanceFromTheTrails() {
        assertEquals(0.0, here.distanceFrom(at(1000.0, 200.0)), 0.0) // inside the box around them
        assertEquals(500.0, here.distanceFrom(at(2300.0, 900.0)), 2.0)
    }
}
