package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.geo.route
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
    private fun RouteTrails.open(map: String, network: TrailNetwork) = opened(map, network, me) { listOf(me, stop) }
    /** Opened in this order, and the other way round. */
    private fun bothOrders(a: TrailNetwork, b: TrailNetwork) =
        listOf(RouteTrails.NONE.open("a", a).open("b", b), RouteTrails.NONE.open("b", b).open("a", a))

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
    fun someoneOnATrailIsntSentOffIt() {
        // One goes 7 of the 10 km from here; the other starts 2 km away, and reaches the Stop.
        val goal = at(10_000.0, 0.0)
        val underfoot = trail(0 to 0, 7000 to 0)
        val away = trail(0 to 2000, 10_000 to 0)
        for (trails in bothOrders(underfoot, away)) {
            for (x in 0..6000 step 1000) {
                val way = trails.way(at(x.toDouble(), 0.0), goal, fromMe = true)
                assertTrue("on a trail from $x m", way.pieces.first().onTrail)
                assertEquals(3000.0, way.offTrail, 5.0)
            }
            // Between two Stops nobody's on it yet, so less off trail is better.
            assertEquals(1961.0, trails.way(me, goal).offTrail, 5.0)
        }
    }

    @Test
    fun aStubUnderfootIsNoReasonToTakeIt() {
        val goal = at(10_000.0, 0.0)
        for (trails in bothOrders(trail(0 to 0, 100 to 0), trail(0 to 300, 10_000 to 300, 10_000 to 0))) {
            assertEquals(300.0, trails.way(me, goal, fromMe = true).offTrail, 5.0)
        }
    }

    @Test
    fun noLongWayRoundToSaveALittleOffTrail() {
        val loop = trail(0 to 0, 0 to 6000, 2000 to 6000, 2000 to 0)
        // 60 m away at each end, then 250 m, which is more than a little.
        for (y in listOf(60, 250)) for (trails in bothOrders(loop, trail(0 to y, 2000 to y))) for (fromMe in listOf(true, false)) {
            assertEquals("$y m, $fromMe", 2000.0 + 2 * y, trails.way(me, stop, fromMe).length, 10.0)
        }
    }

    @Test
    fun onlyMapsInReachAreSearched() {
        val both = walking.open("distant", distant)
        assertEquals(listOf("here"), both.searched(me, stop))
        // Between them, both could be of use.
        assertEquals(listOf("distant", "here"), both.searched(me, at(301_000.0, 0.0)))
        // One left out would only have given a straight way.
        for (d in listOf(990, 1010)) {
            val beside = RouteTrails.NONE.open("beside", trail(0 to d, 2000 to d))
            assertEquals(d < 1000, beside.searched(me, stop).isNotEmpty())
            assertEquals(d < 1000, trail(0 to d, 2000 to d).route(listOf(me, stop)).pieces.any { it.onTrail })
        }
    }

    @Test
    fun theMapUnderfootIsKeptOnARouteOverMany() {
        // Each is on the way ahead, so only where someone is tells them apart.
        val way = (100..20_000 step 100).map { at(it.toDouble(), 0.0) }
        val trails = (0..3).fold(RouteTrails.NONE) { t, i ->
            t.opened("sheet $i", trail(i * 5000 to 0, (i + 1) * 5000 to 0), way.first()) { way }
        }
        assertEquals(listOf("sheet 3", "sheet 1", "sheet 0"), trails.from)
    }

    @Test
    fun aTrailGoneIsTakenOutOfEveryMap() {
        val shared = listOf(at(0.0, 0.0), at(2000.0, 0.0))
        val a = TrailNetwork(here.lines + listOf(shared))
        val b = TrailNetwork(listOf(shared))
        val trails = walking.open("a", a).open("b", b)
        assertEquals(2000.0, trails.way(me, stop).length, 5.0)
        val gone = setOf(shared.toList()) // equal, not the same list
        val rebuilt = trails.rebuiltWithout(gone, emptyMap())
        assertEquals(setOf(a, b), rebuilt.keys) // not the one that never had it
        val after = trails.replaced(rebuilt)
        assertEquals(listOf("a", "here"), after.from) // nothing's left of the other
        assertEquals(3000.0, after.way(me, stop).length, 10.0)
        // Still the map's own, as when it's moved there from all maps.
        assertEquals(setOf(b), trails.rebuiltWithout(gone, mapOf("a" to gone)).keys)
        // One its map has replaced meanwhile isn't overwritten.
        val newer = trails.open("a", here).replaced(rebuilt)
        assertSame(newer, newer.open("a", here))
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
