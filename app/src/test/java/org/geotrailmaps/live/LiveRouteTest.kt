package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.straightRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.ceil

/** Routes and walks on a flat grid in metres, east and north of a point. */
class LiveRouteTest {
    private fun at(x: Double, y: Double) = Geodesy.destination(Geodesy.destination(LatLon(45.0, -110.0), 90.0, x), 0.0, y)

    private fun at(xy: Pair<Int, Int>) = at(xy.first.toDouble(), xy.second.toDouble())

    /** Along trails through [xy], with Stops [stopsAt] metres along it (by default, its end). */
    private fun route(vararg xy: Pair<Int, Int>, stopsAt: List<Double>? = null, onTrail: Boolean = true): LiveRoute {
        val r = LiveRoute(listOf(RoutePart(xy.map(::at), onTrail)), emptyList(), emptyList(), Follow.TRAILS)
        val alongs = stopsAt ?: listOf(r.line.length)
        return r.copy(stops = alongs.map(r.line::pointAt), stopsAlong = alongs)
    }

    private fun way(vararg xy: Pair<Int, Int>) = listOf(RoutePart(xy.map(::at), onTrail = true))

    /** Walks through the given places at 1.4 m/s, with a Position every 2 s. */
    private fun walk(vararg xy: Pair<Int, Int>, from: Long = 0, jitter: Double = 0.0, seed: Long = 1): List<CheckedPosition> {
        val random = Random(seed)
        val places = xy.toList().zipWithNext().flatMap { (a, b) ->
            val (ax, ay) = a.first.toDouble() to a.second.toDouble()
            val (bx, by) = b.first.toDouble() to b.second.toDouble()
            val steps = ceil(Math.hypot(bx - ax, by - ay) / 2.8).toInt()
            List(steps) { i -> ax + (bx - ax) * i / steps to ay + (by - ay) * i / steps }
        } + (xy.last().first.toDouble() to xy.last().second.toDouble())
        return places.mapIndexed { i, (x, y) ->
            CheckedPosition(at(x + random.nextGaussian() * jitter, y + random.nextGaussian() * jitter), 8.0, from + (i + 1) * 2_000L)
        }
    }

    private fun follow(route: LiveRoute, positions: List<CheckedPosition>, start: LiveProgress = LiveProgress()) =
        follow(route, start, positions, margin = 25.0)

    private fun List<LiveEventAt>.kinds() = map { it.event }

    private val straight = route(0 to 0, 1000 to 0, stopsAt = listOf(500.0, 1000.0))

    @Test
    fun walksTheWholeRoute() {
        val (end, events) = follow(straight, walk(0 to 0, 1000 to 0))
        assertEquals(listOf(LiveEvent.REACHED_STOP, LiveEvent.ARRIVED), events.kinds())
        assertEquals(listOf(0, 1), events.map { it.stop })
        assertTrue(end.arrived(straight))
        assertFalse(end.off)
    }

    @Test
    fun aLoopStartedAtItsEndArrivesOnlyAtTheEnd() {
        val loop = route(0 to 0, 500 to 0, 500 to 500, 0 to 500, 0 to 0).let { r -> r.copy(stops = listOf(r.stops[0], r.stops[0]), stopsAlong = listOf(0.0, r.line.length)) }
        // Started at the trailhead, the first Stop is reached already.
        val start = LiveProgress(next = 1)
        val (atStart, early) = follow(loop, walk(0 to 0, 30 to 0), start)
        assertTrue(early.isEmpty())
        assertFalse(atStart.arrived(loop))
        val (end, events) = follow(loop, walk(0 to 0, 500 to 0, 500 to 500, 0 to 500, 0 to 0), start)
        assertEquals(listOf(LiveEvent.ARRIVED), events.kinds())
        assertTrue(end.arrived(loop))
    }

    @Test
    fun startsOffUntilItsFollowed() {
        assertTrue(LiveProgress().off)
        val (end, events) = follow(straight, walk(0 to 0, 100 to 0))
        assertFalse(end.off)
        assertTrue(events.isEmpty())
        assertEquals(100.0, end.along, 5.0)
    }

    @Test
    fun jitterCausesNothing() {
        for (seed in 1L..10L) {
            val (_, events) = follow(straight, walk(0 to 0, 1000 to 0, jitter = 5.0, seed = seed))
            assertEquals("seed $seed", listOf(LiveEvent.REACHED_STOP, LiveEvent.ARRIVED), events.kinds())
        }
    }

    @Test
    fun standingStillIsStillOn() {
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        val random = Random(7)
        // Half an hour.
        val stay = List(900) { CheckedPosition(at(300 + random.nextGaussian() * 8, random.nextGaussian() * 8), 8.0, on.last!!.time + (it + 1) * 2_000L) }
        val (end, events) = follow(straight, stay, on)
        assertTrue(events.isEmpty())
        assertFalse(end.off)
    }

    @Test
    fun leavingTakesTenSeconds() {
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        val (end, events) = follow(straight, walk(300 to 0, 300 to 150, from = on.last!!.time), on)
        assertEquals(listOf(LiveEvent.LEFT_ROUTE), events.kinds())
        assertTrue(end.off)
        val stray = CheckedPosition(at(300.0, 200.0), 8.0, on.last!!.time + 2_000)
        val after = walk(300 to 0, 400 to 0, from = stray.time)
        assertTrue("one stray Position", follow(straight, listOf(stray) + after, on).second.isEmpty())
    }

    @Test
    fun leavingRightAtTheStartIsARerouteNotAStart() {
        assertFalse("a new route is off, but not left", LiveProgress().left)
        val (end, events) = follow(straight, walk(0 to 0, 0 to 150))
        assertEquals(listOf(LiveEvent.LEFT_ROUTE), events.kinds())
        assertTrue(end.off && end.left)
        assertFalse("back on, it's no longer left", follow(straight, walk(0 to 150, 0 to 0, 100 to 0, from = end.last!!.time), end).first.left)
    }

    @Test
    fun comingBackIsOnAgainWithoutNews() {
        val (end, events) = follow(straight, walk(0 to 0, 300 to 0, 300 to 150, 300 to 0, 400 to 0))
        assertEquals(listOf(LiveEvent.LEFT_ROUTE), events.kinds())
        assertFalse(end.off)
    }

    @Test
    fun turningBackIsLeaving() {
        val (end, events) = follow(straight, walk(0 to 0, 400 to 0, 200 to 0))
        assertEquals(listOf(LiveEvent.LEFT_ROUTE), events.kinds())
        assertTrue(end.off)
    }

    @Test
    fun roughPositionsWidenTheMarginOrAreIgnored() {
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        fun rough(accuracy: Double?, y: Int) = walk(300 to y, 330 to y, from = on.last!!.time).map { it.copy(accuracy = accuracy) }
        assertFalse(follow(straight, rough(45.0, 40), on).first.off)
        assertTrue(follow(straight, rough(45.0, 60), on).first.off)
        assertEquals(on, follow(straight, rough(51.0, 300), on).first)
        assertEquals(on, follow(straight, rough(null, 300), on).first)
    }

    @Test
    fun skippingAStopIsLeavingTheRoute() {
        // Out to a Stop and back, then on: walking straight past the turn skips it.
        val spur = route(0 to 0, 500 to 0, 500 to 200, 500 to 0, 1000 to 0, stopsAt = listOf(700.0, 1400.0))
        val (end, events) = follow(spur, walk(0 to 0, 1000 to 0))
        assertEquals(listOf(LiveEvent.LEFT_ROUTE), events.kinds())
        assertTrue(end.off)
        assertEquals("the Stop is still next", 0, end.next)
    }

    @Test
    fun rerouteRejoinsTheRouteWhereItFirstGetsBack() {
        val on = follow(straight, walk(0 to 0, 300 to 0, 300 to 100)).first
        assertTrue(on.off)
        val (route, progress) = straight.rerouted(way(300 to 100, 400 to 100, 400 to 0, 1000 to 0), on, margin = 25.0)
        assertFalse(progress.off)
        assertEquals(0.0, progress.along, 0.0)
        // About 200 m back to the route at 400 m along it, then the 100 m from there to the first Stop.
        assertEquals(300.0, route.stopsAlong[0]!!, 5.0)
        assertEquals(800.0, route.line.length, 5.0)
        val (end, events) = follow(route, walk(300 to 100, 400 to 100, 400 to 0, 1000 to 0, from = on.last!!.time), progress)
        assertEquals(listOf(LiveEvent.REACHED_STOP, LiveEvent.ARRIVED), events.kinds())
        assertTrue(end.arrived(route))
    }

    @Test
    fun rerouteNeverRejoinsPastTheNextStop() {
        val off = LiveProgress(along = 450.0, off = true, last = CheckedPosition(at(700.0, 100.0), 8.0, 0))
        val (route, _) = straight.rerouted(way(700 to 100, 700 to 0, 500 to 0), off, margin = 25.0)
        // All the way back to the first Stop: rejoining at 700 m would skip it.
        assertEquals(300.0, route.stopsAlong[0]!!, 5.0)
        assertEquals(800.0, route.stopsAlong[1]!!, 5.0)
    }

    @Test
    fun rerouteRejoinsAnOverlapOnTheNextPassAhead() {
        val outAndBack = route(0 to 0, 1000 to 0, 0 to 0)
        val off = LiveProgress(along = 600.0, off = true, last = CheckedPosition(at(600.0, 100.0), 8.0, 0))
        val (route, _) = outAndBack.rerouted(way(600 to 100, 300 to 100, 300 to 0, 0 to 0), off, margin = 25.0)
        // The way back passes 300 m along it, on the way out: that's behind, so it's the way back's 1700 m.
        assertEquals(700.0, route.stopsAlong[0]!!, 5.0)
    }

    @Test
    fun reachedStopsStayReached() {
        val on = follow(straight, walk(0 to 0, 600 to 0, 600 to 100)).first
        assertEquals(1, on.next)
        val (route, progress) = straight.rerouted(way(600 to 100, 700 to 100, 700 to 0, 1000 to 0), on, margin = 25.0)
        assertNull(route.stopsAlong[0])
        assertEquals(1, progress.next)
    }

    @Test
    fun aStraightPartIsAHeadingUntilNearItsEnd() {
        val line = route(0 to 0, 3000 to 0, onTrail = false)
        val (far, _) = follow(line, walk(0 to 0, 1000 to 300))
        assertFalse("300 m off, 2 km from its end", far.off)
        val (near, events) = follow(line, walk(0 to 0, 2900 to 100))
        assertEquals(listOf(LiveEvent.LEFT_ROUTE), events.kinds())
        assertTrue("100 m off, 100 m from its end", near.off)
    }

    @Test
    fun whatsLeft() {
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        assertEquals(700.0, on.left(straight).first, 2.0)
        assertFalse(on.left(straight).second)
        val off = on.copy(off = true, last = CheckedPosition(at(300.0, 400.0), 8.0, 0))
        val (distance, estimated) = off.left(straight)
        // Straight to the next Stop, then the rest.
        assertEquals(Geodesy.distance(at(300.0, 400.0), at(500.0, 0.0)) + 500, distance, 2.0)
        assertTrue(estimated)
    }

    @Test
    fun newStopsReplaceThoseAhead() {
        val on = follow(straight, walk(0 to 0, 600 to 0)).first
        val ahead = listOf(at(600.0, 300.0), at(1000.0, 0.0))
        val (route, progress) = straight.withStops(ahead, straightRoute(listOf(at(600.0, 0.0)) + ahead), on)
        assertEquals(listOf(straight.stops[0]) + ahead, route.stops)
        assertNull(route.stopsAlong[0])
        assertEquals(300.0, route.stopsAlong[1]!!, 2.0)
        assertEquals(800.0, route.stopsAlong[2]!!, 2.0)
        assertEquals(1, progress.next)
        assertFalse(progress.off)
    }

    @Test
    fun aLineOrTrackLosesAStopWithoutChangingShape() {
        val shape = straight.copy(follow = Follow.SHAPE).withoutStop(0)
        assertEquals(straight.parts, shape.parts)
        assertEquals(listOf(1000.0), shape.stopsAlong)
    }

    @Test
    fun partsFromKeepsWhereTheyAre() {
        val r = LiveRoute(
            listOf(RoutePart(listOf(at(0.0, 0.0), at(100.0, 0.0)), false), RoutePart(listOf(at(100.0, 0.0), at(300.0, 0.0)), true)),
            emptyList(), emptyList(), Follow.TRAILS,
        )
        val from = r.partsFrom(150.0)
        assertEquals(1, from.size)
        assertTrue(from.single().onTrail)
        assertEquals(150.0, Geodesy.pathLength(from.single().points), 1.0)
        assertEquals(25.0, r.reachAt(250.0, 25.0), 0.0)
        assertEquals(20.0 * 0.2 + 0, r.reachAt(80.0, 0.0), 0.5)
    }

    @Test
    fun buzzes() {
        val p = CheckedPosition(at(0.0, 0.0), 8.0, 0)
        assertEquals(Buzz.ON, liveBuzz(listOf(LiveEventAt(LiveEvent.REACHED_STOP, p, 0))))
        assertEquals("arriving at the last Stop", Buzz.ARRIVED, liveBuzz(listOf(LiveEventAt(LiveEvent.ARRIVED, p, 1))))
        assertEquals(Buzz.ARRIVED, liveBuzz(listOf(LiveEventAt(LiveEvent.REACHED_STOP, p, 0), LiveEventAt(LiveEvent.ARRIVED, p, 1))))
        assertNull("leaving buzzes once there's a new way", liveBuzz(listOf(LiveEventAt(LiveEvent.LEFT_ROUTE, p, 0))))
    }
}
