package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Routes and walks on a flat grid in metres, east and north of a point. */
class LiveRouteTest {
    private fun at(x: Double, y: Double) = Geodesy.destination(Geodesy.destination(LatLon(45.0, -110.0), 90.0, x), 0.0, y)

    private fun route(vararg xy: Pair<Int, Int>, stops: List<Double>? = null): LiveRoute {
        val points = xy.map { (x, y) -> at(x.toDouble(), y.toDouble()) }
        val r = LiveRoute(listOf(RoutePart(points, onTrail = true)), emptyList())
        return r.copy(stops = stops ?: listOf(0.0, r.line.length))
    }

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

    private fun stay(x: Int, y: Int, seconds: Int, from: Long) =
        List(seconds / 2) { CheckedPosition(at(x.toDouble(), y.toDouble()), 8.0, from + (it + 1) * 2_000L) }

    private fun follow(route: LiveRoute, positions: List<CheckedPosition>, start: LiveProgress = LiveProgress()) =
        follow(route, start, positions, margin = 25.0)

    private fun List<LiveEventAt>.kinds() = map { it.event }.filter { it != LiveEvent.REACHED_STOP }

    private val straight = route(0 to 0, 1000 to 0, stops = listOf(0.0, 500.0, 1000.0))

    @Test
    fun walksTheWholeRoute() {
        val (end, events) = follow(straight, walk(0 to 0, 1000 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.ARRIVED), events.kinds())
        assertEquals(setOf(0, 1, 2), end.stopsDone)
        assertEquals(1000.0, end.walked.single().to, 2.0)
        assertTrue(end.arrived)
    }

    @Test
    fun jitterCausesNothing() {
        for (seed in 1L..10L) {
            val (_, events) = follow(straight, walk(0 to 0, 1000 to 0, jitter = 5.0, seed = seed))
            assertEquals("seed $seed", listOf(LiveEvent.REACHED_ROUTE, LiveEvent.ARRIVED), events.kinds())
        }
    }

    @Test
    fun nothingHappensBeforeReachingTheRoute() {
        val (end, events) = follow(straight, walk(300 to 900, 300 to 60))
        assertEquals(Where.BEFORE, end.where)
        assertTrue(events.isEmpty())
    }

    @Test
    fun joiningPartWaySkipsTheStopsBefore() {
        val (end, events) = follow(straight, walk(300 to 200, 300 to 0, 400 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE), events.kinds())
        assertEquals(setOf(0), end.stopsDone)
        assertTrue("only what was walked fades", end.walked.single().from > 250)
    }

    @Test
    fun leavesOnceAndComesBackOnce() {
        val (end, events) = follow(straight, walk(0 to 0, 300 to 0, 300 to 150, 300 to 0, 400 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.LEFT_ROUTE, LiveEvent.BACK_ON_ROUTE), events.kinds())
        assertEquals(Where.ON, end.where)
    }

    @Test
    fun oneStrayPositionIsIgnored() {
        val before = walk(0 to 0, 300 to 0)
        val stray = CheckedPosition(at(300.0, 200.0), 8.0, before.last().time + 2_000)
        val after = walk(300 to 0, 400 to 0, from = stray.time)
        assertEquals(listOf(LiveEvent.REACHED_ROUTE), follow(straight, before + stray + after).second.kinds())
    }

    @Test
    fun betweenHalfAndAllOfTheMarginChangesNothing() {
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        assertEquals(Where.ON, follow(straight, stay(300, 20, 60, on.last!!.time), on).first.where)
        val off = follow(straight, walk(300 to 0, 300 to 100, from = on.last!!.time), on).first
        assertEquals(Where.OFF, off.where)
        assertEquals(Where.OFF, follow(straight, stay(300, 20, 60, off.last!!.time), off).first.where)
    }

    @Test
    fun roughPositionsWidenTheMarginOrAreIgnored() {
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        fun rough(accuracy: Double?, y: Int) = stay(300, y, 60, on.last!!.time).map { it.copy(accuracy = accuracy) }
        assertEquals(Where.ON, follow(straight, rough(45.0, 40), on).first.where)
        assertEquals(Where.OFF, follow(straight, rough(45.0, 60), on).first.where)
        assertEquals(on, follow(straight, rough(51.0, 300), on).first)
        assertEquals(on, follow(straight, rough(null, 300), on).first)
    }

    @Test
    fun rejoiningFurtherAlongSkipsToThere() {
        val (end, events) = follow(straight, walk(0 to 0, 300 to 0, 300 to 100, 700 to 100, 700 to 0, 760 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.LEFT_ROUTE, LiveEvent.BACK_ON_ROUTE), events.kinds())
        assertEquals(setOf(0, 1), end.stopsDone)
        assertFalse("a skipped Stop isn't reached", events.any { it.stop == 1 })
        assertEquals("the part skipped isn't faded", 2, end.walked.size)
    }

    @Test
    fun rejoiningAnOverlapUsesTheNextPassAhead() {
        val outAndBack = route(0 to 0, 1000 to 0, 0 to 0)
        // Cuts back from the way out to a place passed again on the way back.
        val (end, _) = follow(outAndBack, walk(0 to 0, 600 to 0, 600 to 100, 300 to 100, 300 to 0, 280 to 0))
        assertEquals(1720.0, end.along, 15.0)
        // But coming back to just behind where you left is only that.
        val (near, _) = follow(outAndBack, walk(0 to 0, 600 to 0, 600 to 100, 550 to 100, 550 to 0, 570 to 0))
        assertEquals(570.0, near.along, 15.0)
    }

    @Test
    fun outAndBackIsNormal() {
        for (seed in 1L..5L) {
            val (end, events) = follow(route(0 to 0, 500 to 0, 0 to 0), walk(0 to 0, 500 to 0, 0 to 0, jitter = 3.0, seed = seed))
            assertEquals("seed $seed", listOf(LiveEvent.REACHED_ROUTE, LiveEvent.ARRIVED), events.kinds())
            assertEquals(1000.0, end.along, 25.0)
        }
    }

    @Test
    fun turningRoundJustShortOfTheFarEndCountsButWellShortDoesNot() {
        val outAndBack = route(0 to 0, 500 to 0, 0 to 0)
        val (near, events) = follow(outAndBack, walk(0 to 0, 482 to 0, 200 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE), events.kinds())
        assertEquals(800.0, near.along, 5.0)
        val (short, more) = follow(outAndBack, walk(0 to 0, 400 to 0, 200 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE), more.kinds())
        assertEquals(200.0, short.along, 5.0)
    }

    @Test
    fun turningBackBecomesTheExpectedDirection() {
        val out = follow(straight, walk(0 to 0, 700 to 0)).first
        val (soon, events) = follow(straight, walk(700 to 0, 620 to 0, from = out.last!!.time), out)
        assertEquals(listOf(LiveEvent.CHANGED_COURSE), events.kinds())
        assertEquals(1, soon.direction)
        val (later, more) = follow(straight, walk(620 to 0, 300 to 0, from = soon.last!!.time), soon)
        assertTrue(more.kinds().isEmpty())
        assertEquals(-1, later.direction)
        assertNull(later.change)
        assertEquals(300.0, later.remaining(straight), 3.0)
        assertEquals("Stops stay done", setOf(0, 1), later.stopsDone)
    }

    @Test
    fun turningBackThenOnAgainIsBackOnCourse() {
        val (end, events) = follow(straight, walk(0 to 0, 700 to 0, 640 to 0, 800 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE, LiveEvent.BACK_ON_COURSE), events.kinds())
        assertEquals(1, end.direction)
    }

    @Test
    fun waitingAfterTurningBackDoesNotChangeTheDirection() {
        val turned = follow(straight, walk(0 to 0, 700 to 0, 662 to 0)).first
        assertEquals(1, follow(straight, stay(662, 0, 300, turned.last!!.time), turned).first.direction)
    }

    @Test
    fun walkingTheRouteBackwards() {
        val (end, events) = follow(straight, walk(1000 to 0, 0 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE, LiveEvent.ARRIVED), events.kinds())
        assertEquals(-1, end.direction)
    }

    @Test
    fun joiningBackwardsSkipsOnlyTheStopsBehind() {
        val (end, _) = follow(straight, walk(700 to 100, 700 to 0, 450 to 0))
        assertEquals(-1, end.direction)
        assertEquals(setOf(1, 2), end.stopsDone)
    }

    // The four walks from the design.

    /** Starts on the left loop, crosses in the middle to the right one, and crosses back. */
    private val figureEight = route(
        -400 to 0, -200 to -200, 0 to 0, 200 to 200, 400 to 0, 200 to -200, 0 to 0, -200 to 200, -400 to 0,
    )

    @Test
    fun stayingOnOneSideOfAFigureEight() {
        val (end, events) = follow(figureEight, walk(-400 to 0, -200 to -200, 0 to 0, -200 to 200))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE), events.kinds())
        assertTrue("on the last part of the left loop", end.along > figureEight.line.length * 0.75)
        assertEquals(1, end.direction)
        assertNull(end.change)
        // Going the whole way round both loops is fine, straight through the crossing each time.
        val whole = walk(-400 to 0, -200 to -200, 0 to 0, 200 to 200, 400 to 0, 200 to -200, 0 to 0, -200 to 200, -400 to 0)
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.ARRIVED), follow(figureEight, whole).second.kinds())
    }

    private val square = route(0 to 0, 500 to 0, 500 to 500, 0 to 500, 0 to 0)

    @Test
    fun turningBackOnALargeLoop() {
        val (end, events) = follow(square, walk(0 to 0, 500 to 0, 500 to 300, 500 to 0, 100 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE), events.kinds())
        assertEquals(-1, end.direction)
        assertEquals(100.0, end.remaining(square), 3.0)
    }

    @Test
    fun turningBackPartWayThroughADoubleCircuit() {
        val twice = route(0 to 0, 500 to 0, 500 to 500, 0 to 500, 0 to 0, 500 to 0, 500 to 500, 0 to 500, 0 to 0)
        val (end, events) = follow(twice, walk(0 to 0, 500 to 0, 500 to 500, 0 to 500, 0 to 0, 500 to 0, 100 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE), events.kinds())
        assertEquals("still on the second time round", 2100.0, end.along, 5.0)
        assertEquals(-1, end.direction)
    }

    @Test
    fun walkingALoopTheOtherWay() {
        val (end, events) = follow(square, walk(0 to 0, 0 to 500, 500 to 500, 500 to 0, 0 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE, LiveEvent.ARRIVED), events.kinds())
        assertEquals(-1, end.direction)
        assertTrue(end.arrived)
    }

    @Test
    fun theUsualWayRoundALoopOnlyArrivesAtTheEnd() {
        for (seed in 1L..5L) {
            val (_, events) = follow(square, walk(0 to 0, 500 to 0, 500 to 500, 0 to 500, 0 to 0, jitter = 4.0, seed = seed))
            assertEquals("seed $seed", listOf(LiveEvent.REACHED_ROUTE, LiveEvent.ARRIVED), events.kinds())
        }
    }

    @Test
    fun aRoundLoopWithManyPoints() {
        val circle = (0..120).map { i -> (300 * cos(i * PI / 60)).toInt() to (300 * sin(i * PI / 60)).toInt() }.toTypedArray()
        val (_, events) = follow(route(*circle), walk(*circle, jitter = 4.0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.ARRIVED), events.kinds())
    }

    @Test
    fun theWayBackCountsAsOnUntilTheRouteIsReached() {
        val off = follow(straight, walk(0 to 0, 300 to 0, 300 to 200)).first
        val points = listOf(at(300.0, 200.0), at(600.0, 200.0), at(600.0, 0.0))
        val way = WayBack(listOf(RoutePart(points, onTrail = true)), rejoinAt = 600.0)
        val started = off.copy(wayBack = way, where = Where.WAY_BACK)
        val (end, events) = follow(straight, walk(300 to 200, 600 to 200, 600 to 0, 640 to 0, from = off.last!!.time), started)
        assertTrue(events.kinds().isEmpty())
        assertEquals(Where.ON, end.where)
        assertNull(end.wayBack)

        val left = follow(straight, walk(300 to 200, 400 to 200, 400 to 400, 400 to 200, 500 to 200, from = off.last!!.time), started)
        assertEquals(listOf(LiveEvent.LEFT_ROUTE, LiveEvent.BACK_ON_ROUTE), left.second.kinds())
        assertEquals(Where.WAY_BACK, left.first.where)
        assertEquals(way, left.first.wayBack)
    }

    @Test
    fun reachingTheRouteAfterReroutingBuzzes() {
        val off = follow(straight, walk(0 to 0, 300 to 0, 300 to 200)).first
        val way = WayBack(listOf(RoutePart(listOf(at(300.0, 200.0), at(500.0, 200.0), at(500.0, 0.0)), onTrail = true)), rejoinAt = 500.0, auto = true)
        val started = off.copy(wayBack = way, where = Where.WAY_BACK)
        val (end, events) = follow(straight, walk(300 to 200, 500 to 200, 500 to 0, 540 to 0, from = off.last!!.time), started)
        assertEquals(listOf(LiveEvent.BACK_ON_ROUTE), events.kinds())
        assertEquals(Where.ON, end.where)
        assertEquals(Buzz.ON, liveBuzz(started, end, events))
        assertNull("unless it was chosen", liveBuzz(started.copy(wayBack = way.copy(auto = false)), end, emptyList()))
    }

    @Test
    fun walkingAwayFromAnAutomaticWayBackIsSilent() {
        val off = follow(straight, walk(0 to 0, 300 to 0, 300 to 200)).first
        val way = WayBack(listOf(RoutePart(listOf(at(300.0, 200.0), at(300.0, 0.0)), onTrail = true)), rejoinAt = 300.0, auto = true)
        val started = off.copy(wayBack = way, where = Where.WAY_BACK)
        val (left, events) = follow(straight, walk(300 to 200, 300 to 400, from = off.last!!.time), started)
        assertEquals(Where.OFF, left.where)
        assertTrue(events.isEmpty())
        assertNull(liveBuzz(started, left, events))
        assertEquals("from the way back", 200.0 + 200 + 700, LiveNow("", straight, left).status(at(300.0, 400.0), usable = true).distance!!, 2.0)
        val (joined, more) = follow(straight, walk(300 to 400, 300 to 150, from = left.last!!.time), left)
        assertEquals(Where.WAY_BACK, joined.where)
        assertTrue(more.isEmpty())
        assertNull(liveBuzz(left, joined, more))
        val (back, last) = follow(straight, walk(300 to 150, 300 to 0, 340 to 0, from = joined.last!!.time), joined)
        assertEquals(Buzz.ON, liveBuzz(joined, back, last))
    }

    @Test
    fun anAutomaticWayBackIsLeftAndJoinedOnItsOwnTerms() {
        val off = follow(straight, walk(0 to 0, 300 to 0, 300 to 100)).first
        val way = WayBack(listOf(RoutePart(listOf(at(300.0, 100.0), at(300.0, 0.0)), onTrail = true)), rejoinAt = 300.0, auto = true)
        val t = off.last!!.time
        // Beside the route: not close enough to join it, nor too far to have left it.
        val beside = follow(straight, walk(400 to 20, 450 to 20, from = t), off.copy(wayBack = way, where = Where.WAY_BACK)).first
        assertEquals(Where.OFF, beside.where)
        // Close to the way back for a while, then to the route for a moment.
        val (joining, events) = follow(straight, stay(300, 60, 8, t) + stay(300, 5, 2, t + 8_000), off.copy(wayBack = way))
        assertEquals(Where.WAY_BACK, joining.where)
        assertTrue(events.isEmpty())
        // Found while about to be back on the route, which still takes 10 s in all.
        val nearly = follow(straight, stay(300, 5, 10, t), off).first
        assertEquals(Where.OFF, nearly.where)
        val (back, news) = follow(straight, stay(300, 5, 4, t + 10_000), nearly.using(way))
        assertEquals(Where.ON, back.where)
        assertEquals(listOf(LiveEvent.BACK_ON_ROUTE), news.kinds())
        assertNull("it could be about the chosen one", nearly.copy(wayBack = way.copy(auto = false)).using(way).joiningSince)
    }

    @Test
    fun reachingAStopFromTheWayBackIsReached() {
        val off = follow(straight, walk(0 to 0, 300 to 0, 300 to 200)).first
        val way = WayBack(listOf(RoutePart(listOf(at(300.0, 200.0), at(505.0, 200.0), at(505.0, 0.0)), onTrail = true)), rejoinAt = 505.0, auto = true)
        val (end, events) = follow(straight, walk(300 to 200, 505 to 200, 505 to 0, from = off.last!!.time) + stay(505, 0, 12, off.last!!.time + 600_000), off.copy(wayBack = way, where = Where.WAY_BACK))
        assertEquals(Where.ON, end.where)
        assertTrue(events.any { it.event == LiveEvent.REACHED_STOP && it.stop == 1 })
    }

    private fun way(vararg xy: Pair<Int, Int>) = listOf(RoutePart(xy.map { (x, y) -> at(x.toDouble(), y.toDouble()) }, onTrail = true))

    @Test
    fun anAutomaticWayBackEndsWhereItReachesTheRoute() {
        val off = LiveProgress(where = Where.OFF, along = 300.0, stopsDone = setOf(0))
        // 100 m to the route, then along it to the Stop.
        val back = straight.wayBack(way(350 to 100, 350 to 0, 500 to 0), 500.0, off, 12.5)
        assertEquals(350.0, back.rejoinAt, 1.0)
        assertEquals(100.0, back.line.length, 1.0)
        assertTrue(back.auto)
        val status = LiveNow("", straight, off.using(back)).status(at(350.0, 100.0), usable = true)
        assertEquals(100.0 + 650, status.distance!!, 2.0)

        val parts = way(350 to 200, 350 to 100) + way(350 to 100, 350 to 0) + way(350 to 0, 500 to 0)
        assertEquals("in a later part", 200.0, straight.wayBack(parts, 500.0, off, 12.5).line.length, 1.0)
        assertEquals("behind where it was left", 200.0, straight.wayBack(way(200 to 100, 200 to 0, 500 to 0), 500.0, off, 12.5).rejoinAt, 1.0)
        val reverse = straight.wayBack(way(450 to 100, 450 to 0, 0 to 0), 0.0, off.copy(along = 600.0, direction = -1), 12.5)
        assertEquals("the other way", 450.0, reverse.rejoinAt, 1.0)
    }

    @Test
    fun anAutomaticWayBackDoesNotSkipAStopOrAnOverlap() {
        val off = LiveProgress(where = Where.OFF, along = 300.0, stopsDone = setOf(0))
        val past = straight.wayBack(way(700 to 100, 700 to -100, 500 to -100, 500 to 0), 500.0, off, 12.5)
        assertEquals(500.0, past.rejoinAt, 15.0)
        assertEquals("crosses the route past the Stop", 500.0, past.line.length, 2.0)

        val outAndBack = route(0 to 0, 1000 to 0, 0 to 0)
        val over = outAndBack.wayBack(way(400 to 100, 400 to 0, 0 to 0), outAndBack.line.length, off, 12.5)
        assertEquals("on the way out", 400.0, over.rejoinAt, 2.0)
    }

    @Test
    fun reroutingGoesToTheNextStopInTheExpectedDirection() {
        val on = LiveProgress(where = Where.OFF, along = 300.0, stopsDone = setOf(0))
        assertEquals(500.0, straight.nextStop(on), 0.1)
        assertEquals("already passed", 1000.0, straight.nextStop(on.copy(stopsDone = setOf(0, 1))), 0.1)
        assertEquals("backwards", 0.0, straight.nextStop(on.copy(direction = -1, stopsDone = setOf(1, 2))), 0.1)
        assertEquals("none left", straight.line.length, straight.nextStop(on.copy(stopsDone = setOf(0, 1, 2))), 0.1)
    }

    @Test
    fun aWayToTheRouteIsNotNewsUntilItIsReached() {
        val before = follow(straight, walk(-300 to 300, -300 to 290)).first
        val way = straight.autoWayBack(before.last!!.at, way(-300 to 290, -300 to 0, 0 to 0), before, 25.0)!!
        assertEquals(0.0, way.rejoinAt, 1.0)
        val started = before.using(way)
        assertEquals(Where.BEFORE, started.where)
        val status = LiveNow("", straight, started).status(before.last!!.at, usable = true)
        assertEquals("Navigating", status.label)
        assertEquals(590.0 + 1000, status.distance!!, 20.0)
        assertFalse(status.estimated)
        val (along, events) = follow(straight, walk(-300 to 290, -300 to 0, -100 to 0, from = before.last!!.time), started)
        assertEquals(Where.BEFORE, along.where)
        assertTrue(along.wayBack != null && events.isEmpty())
        assertFalse(LiveNow("", straight, along).needsReroute)

        val (left, nothing) = follow(straight, walk(-100 to 0, -100 to 200, from = along.last!!.time), along)
        assertEquals(Where.BEFORE, left.where)
        assertTrue(left.wayBack == null && nothing.isEmpty())
        assertNull(liveBuzz(along, left, nothing))
        assertTrue("so another is found", LiveNow("", straight, left).needsReroute)

        val (on, reached) = follow(straight, walk(-100 to 0, 100 to 0, from = along.last!!.time), along)
        assertEquals(Where.ON, on.where)
        assertNull(on.wayBack)
        assertEquals(listOf(LiveEvent.REACHED_ROUTE), reached.kinds())
    }

    @Test
    fun aWayToTheRouteIsMostlyAlongTrails() {
        fun off(vararg xy: Pair<Int, Int>) = way(*xy).map { it.copy(onTrail = false) }
        val before = LiveProgress()
        fun found(metres: Int, progress: LiveProgress = before) =
            straight.autoWayBack(at(-300.0, 100.0 + metres), off(-300 to 100 + metres, -300 to 100) + way(-300 to 100, -300 to 0, 0 to 0), progress, 25.0)
        assertTrue(found(55) != null)
        assertNull("too far off trail", found(70))
        assertTrue("the limit is only before reaching it", found(70, before.copy(where = Where.OFF)) != null)
        assertNull("straight across country", straight.autoWayBack(at(-300.0, 0.0), off(-300 to 0, 0 to 0), before.copy(where = Where.OFF), 25.0))
        assertNull("about to join it", straight.autoWayBack(at(300.0, 20.0), off(300 to 20, 0 to 0), before, 25.0))
        // Wherever it first gets to the route, as it can be joined anywhere. Only that far counts.
        val middle = straight.autoWayBack(at(400.0, 100.0), way(400 to 100, 400 to -20) + off(400 to -20, 0 to -20, 0 to 0), before, 25.0)!!
        assertEquals(400.0, middle.rejoinAt, 2.0)
        assertEquals(100.0, middle.line.length, 2.0)
    }

    @Test
    fun distanceLeftIncludesTheWayBack() {
        fun left(progress: LiveProgress, x: Double, y: Double, usable: Boolean = true) =
            LiveNow("", straight, progress).status(at(x, y), usable)
        val off = LiveProgress(where = Where.OFF, along = 300.0)
        // To where it was left, then the rest.
        assertEquals(Math.hypot(300.0, 100.0) + 700, left(off, 600.0, 100.0).distance!!, 2.0)
        assertTrue(left(off, 600.0, 100.0).estimated)
        val way = WayBack(listOf(RoutePart(listOf(at(300.0, 200.0), at(500.0, 200.0), at(500.0, 0.0)), onTrail = true)), rejoinAt = 500.0)
        val back = off.copy(where = Where.WAY_BACK, wayBack = way)
        assertEquals(300.0 + 500, left(back, 400.0, 200.0).distance!!, 2.0)
        assertFalse(left(back, 400.0, 200.0).estimated)
        assertEquals("the other way", 300.0 + 500, left(back.copy(direction = -1), 400.0, 200.0).distance!!, 2.0)
        assertEquals("to its start", Math.hypot(200.0, 100.0) + 1000, left(LiveProgress(), 200.0, 100.0).distance!!, 2.0)
        assertEquals("about to join it", 40.0 + 800, left(LiveProgress(), 200.0, 40.0).distance!!, 2.0)
        val loop = route(0 to 0, 500 to 0, 500 to 500, 0 to 500, 0 to 0)
        assertEquals("at the start of a loop, not its end", 2000.0, LiveNow("", loop).status(at(0.0, 1.0), usable = true).distance!!, 5.0)
        assertEquals(700.0, left(off.copy(where = Where.ON), 300.0, 0.0).distance!!, 2.0)
        // Already clearly off, though the last batch said otherwise.
        val arrived = LiveProgress(where = Where.ON, along = straight.line.length, arrived = true)
        assertEquals(500.0, left(arrived, 1000.0, 500.0).distance!!, 2.0)
        assertTrue(left(arrived, 1000.0, 500.0).estimated)
        assertTrue("not Arrived", left(arrived, 1000.0, 500.0).off)
        assertEquals("too rough to say", "Arrived", left(arrived, 1000.0, 500.0, usable = false).label)
        assertEquals(0.0, left(arrived, 1000.0, 500.0, usable = false).distance!!, 2.0)
        assertEquals(0.0, left(arrived, 1000.0, 20.0).distance!!, 2.0)
        assertEquals(100.0 + 300 + 500, left(back, 400.0, 300.0).distance!!, 2.0)
        // At the end of the way back, but too rough to say: from the last one checked, if any.
        val checked = back.copy(last = CheckedPosition(at(400.0, 200.0), 8.0, 0))
        assertEquals(300.0 + 500, left(checked, 500.0, 0.0, usable = false).distance!!, 2.0)
        assertNull(left(back, 500.0, 0.0, usable = false).distance)
        assertNull("waiting for GPS", LiveNow("", straight, off).status(null, usable = false).distance)
    }

    @Test
    fun aBatchGivesTheSameResultAsOneAtATime() {
        val positions = walk(0 to 0, 700 to 0, 640 to 0, 800 to 0, 800 to 100, 900 to 0, 1000 to 0, jitter = 3.0)
        val whole = follow(straight, positions)
        val events = ArrayList<LiveEventAt>()
        val stepped = positions.chunked(15).fold(LiveProgress()) { s, batch -> follow(straight, batch, s).let { (next, e) -> events += e; next } }
        assertEquals(whole.first, stepped)
        assertEquals(whole.second, events)
    }

    @Test
    fun onlyBuzzesForWhatStillApplies() {
        fun buzz(start: LiveProgress, vararg xy: Pair<Int, Int>): Buzz? {
            val (end, events) = follow(straight, walk(*xy, from = start.last?.time ?: 0), start)
            return liveBuzz(start, end, events)
        }
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        assertEquals(Buzz.ARRIVED, buzz(LiveProgress(), 0 to 0, 300 to 0))
        assertEquals(Buzz.OFF, buzz(on, 300 to 0, 300 to 100))
        assertNull("left and came back", buzz(on, 300 to 0, 300 to 100, 300 to 0, 340 to 0))
        assertNull("turned back and on again", buzz(on, 300 to 0, 250 to 0, 400 to 0))
        assertEquals(Buzz.CHANGED_COURSE, buzz(on, 300 to 0, 240 to 0))
        assertEquals("even if it's already the new course", Buzz.CHANGED_COURSE, buzz(on, 300 to 0, 50 to 0))
        assertEquals(Buzz.ARRIVED, buzz(on, 300 to 0, 1000 to 0))
        assertEquals("only leaving matters by the end", Buzz.OFF, buzz(LiveProgress(), 0 to 0, 300 to 0, 300 to 100))
        val off = follow(straight, walk(300 to 0, 300 to 100, from = on.last!!.time), on).first
        assertEquals(Buzz.ON, buzz(off, 300 to 100, 300 to 0, 340 to 0))
    }

    /**
     * 30 minutes standing still. GPS drifts slowly from where they are, rather than jumping
     * about it: [accuracy] is the 68% radius, and the drift changes over about a minute.
     */
    private fun parked(x: Double, accuracy: Double, seed: Long): List<CheckedPosition> {
        val random = Random(seed)
        val spread = accuracy / 1.51
        val keep = exp(-2.0 / 60)
        val change = spread * sqrt(1 - keep * keep)
        var dx = random.nextGaussian() * spread
        var dy = random.nextGaussian() * spread
        return List(900) { i ->
            dx = dx * keep + random.nextGaussian() * change
            dy = dy * keep + random.nextGaussian() * change
            CheckedPosition(at(x + dx, dy), accuracy, (i + 1) * 2_000L)
        }
    }

    @Test
    fun oneWrongPositionAheadIsNotTurningBack() {
        val start = stay(0, 0, 14, 0).map { it.copy(accuracy = 20.0) }
        val ahead = CheckedPosition(at(36.0, 0.0), 20.0, 16_000)
        val (_, events) = follow(straight, start + ahead + stay(0, 0, 60, 16_000).map { it.copy(accuracy = 20.0) })
        assertEquals(listOf(LiveEvent.REACHED_ROUTE), events.kinds())
        val poor = ahead.copy(accuracy = 45.0)
        val (_, then) = follow(straight, stay(0, 0, 14, 0) + poor.copy(at = at(45.0, 0.0)) + stay(0, 0, 60, 16_000))
        assertEquals("even once GPS is good again", listOf(LiveEvent.REACHED_ROUTE), then.kinds())
    }

    @Test
    fun standingStillGoesNowhere() {
        val wrong = setOf(LiveEvent.CHANGED_COURSE, LiveEvent.BACK_ON_COURSE, LiveEvent.ARRIVED)
        for (length in listOf(40, 3_000)) for (x in listOf(0.0, length / 2.0)) for (accuracy in listOf(10.0, 20.0, 45.0)) for (seed in 1L..10L) {
            // Part way along a tiny route, it's too close to the end to tell.
            if (length == 40 && x > 0) continue
            val (_, events) = follow(route(0 to 0, length to 0), parked(x, accuracy, seed))
            assertEquals("$length m route at $x, accuracy $accuracy, seed $seed", emptyList<LiveEvent>(), events.map { it.event }.filter { it in wrong })
        }
    }

    @Test
    fun turningBackIsStillNoticedWithWorseGps() {
        for ((accuracy, within) in listOf(5.0 to 60, 20.0 to 120)) {
            val there = walk(0 to 0, 400 to 0).map { it.copy(accuracy = accuracy) }
            val back = walk(400 to 0, 400 - within to 0, from = there.last().time).map { it.copy(accuracy = accuracy) }
            assertEquals("accuracy $accuracy", listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE), follow(straight, there + back).second.kinds())
        }
    }

    @Test
    fun turningBackNearTheStartStillArrivesThere() {
        val out = follow(straight, walk(0 to 0, 60 to 0, 0 to 0)).first
        val (end, events) = follow(straight, stay(0, 0, 130, out.last!!.time), out)
        assertEquals(listOf(LiveEvent.ARRIVED), events.kinds())
        assertEquals(-1, end.direction)
    }

    @Test
    fun aShortRouteCanBeFinished() {
        val (_, events) = follow(route(0 to 0, 34 to 0), walk(-60 to 0, 34 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.ARRIVED), events.kinds())
    }

    @Test
    fun joiningCloseToTheEndStillArrivesButStartingThereDoesNot() {
        val (_, events) = follow(straight, walk(971 to -40, 971 to 0, 1000 to 0) + stay(1000, 0, 20, 100_000))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.ARRIVED), events.kinds())
        assertEquals(listOf(LiveEvent.REACHED_ROUTE), follow(straight, stay(1000, 0, 60, 0)).second.kinds())
    }

    @Test
    fun theOtherSideOfAGapIsNotTheEnd() {
        fun part(a: Int, b: Int) = RoutePart(listOf(at(a.toDouble(), 0.0), at(b.toDouble(), 0.0)), onTrail = true)
        val gap = LiveRoute(listOf(part(0, 500), part(5_000, 5_010)), listOf(0.0, 510.0))
        val (end, events) = follow(gap, walk(0 to 0, 500 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE), events.kinds())
        assertEquals(setOf(0), end.stopsDone)
    }

    @Test
    fun aShortRouteCanBeFinishedBackwards() {
        val short = route(0 to 0, 34 to 0)
        val (there, events) = follow(short, stay(34, 0, 20, 0) + walk(34 to 0, 0 to 0, from = 20_000) + stay(0, 0, 14, 46_000))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.CHANGED_COURSE), events.kinds())
        assertEquals(listOf(LiveEvent.ARRIVED), follow(short, stay(0, 0, 130, there.last!!.time), there).second.kinds())
    }

    @Test
    fun leavingTheWayBackCloseToTheRouteIsStillOn() {
        val off = follow(straight, walk(0 to 0, 300 to 0, 300 to 200)).first
        val points = listOf(at(300.0, 200.0), at(300.0, 60.0))
        val started = off.copy(wayBack = WayBack(listOf(RoutePart(points, onTrail = true)), rejoinAt = 300.0), where = Where.WAY_BACK)
        val (end, events) = follow(straight, stay(400, 20, 60, off.last!!.time), started)
        assertTrue(events.isEmpty())
        assertEquals(Where.WAY_BACK, end.where)
    }

    @Test
    fun timeWithoutPositionsDoesNotCount() {
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        val t = on.last!!.time
        val apart = listOf(2_000L, 182_000L).map { CheckedPosition(at(300.0, 100.0), 8.0, t + it) }
        assertEquals(Where.ON, follow(straight, apart, on).first.where)

        val turned = follow(straight, walk(0 to 0, 700 to 0, 640 to 0)).first
        assertEquals(1, follow(straight, walk(600 to 0, 590 to 0, from = turned.last!!.time + 600_000), turned).first.direction)
        // As it's restored after a restart.
        val restored = turned.copy(last = null, change = turned.change!!.copy(since = 0))
        val (next, _) = follow(straight, walk(600 to 0, 590 to 0, from = 9_000_000), restored)
        assertEquals(1, next.direction)
    }

    @Test
    fun resumingFurtherAlongIsNotAChangedCourse() {
        val on = follow(straight, walk(0 to 0, 300 to 0)).first
        // As it is after a pause, even one too short to be a break between Positions.
        val (resumed, events) = follow(straight, walk(700 to 0, 750 to 0, from = on.last!!.time + 20_000), on.copy(last = null))
        assertEquals(emptyList<LiveEvent>(), events.kinds() - LiveEvent.REACHED_STOP)
        assertEquals(1, resumed.direction)
        assertEquals(750.0, resumed.along, 2.0)
        assertTrue("not walked while paused", resumed.walked.none { 500.0 in it.from..it.to })
    }

    @Test
    fun gapsHaveNoLengthAndAreNotOnTheRoute() {
        fun part(a: Int, b: Int) = RoutePart(listOf(at(a.toDouble(), 0.0), at(b.toDouble(), 0.0)), onTrail = true)
        val gap = LiveRoute(listOf(part(0, 500), part(5_000, 5_500)), listOf(0.0, 1_000.0))
        assertEquals(1_000.0, gap.line.length, 2.0)
        assertEquals(setOf(2), gap.line.segmentStarts)
        for (x in listOf(500.0, 5_000.0)) {
            val place = gap.rejoinPlace(at(x, 0.0), LiveProgress())!!
            assertEquals("each end is its own place", 0.0, Geodesy.distance(at(x, 0.0), gap.line.pointAt(place)), 1.0)
        }
        val (off, left) = follow(gap, walk(0 to 0, 600 to 0))
        assertEquals(listOf(LiveEvent.REACHED_ROUTE, LiveEvent.LEFT_ROUTE), left.kinds())
        val (_, rest) = follow(gap, walk(4_990 to 0, 5_500 to 0, from = off.last!!.time + 600_000), off)
        assertEquals(listOf(LiveEvent.BACK_ON_ROUTE, LiveEvent.ARRIVED), rest.kinds())
        assertTrue("parts that meet have no gap", LiveRoute(listOf(part(0, 500), part(500, 900)), emptyList()).line.segmentStarts.isEmpty())
    }

    @Test
    fun passesOfALine() {
        val passes = route(0 to 0, 500 to 0, 500 to 10, 0 to 10).line.passes(at(250.0, 5.0), 25.0)
        assertEquals(2, passes.size)
        assertEquals(250.0, passes[0].along, 1.0)
        assertEquals(760.0, passes[1].along, 1.0)
        assertTrue(straight.line.passes(at(500.0, 30.0), 25.0).isEmpty())
        assertEquals(500.0, straight.line.part(250.0, 750.0).let { Geodesy.pathLength(it) }, 1.0)
    }
}
