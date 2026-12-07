package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** On a flat grid in metres, east and north of a point. */
class RoutePlanTest {
    private fun at(x: Double, y: Double) = Geodesy.destination(Geodesy.destination(LatLon(45.0, -110.0), 90.0, x), 0.0, y)
    private fun at(x: Int, y: Int) = at(x.toDouble(), y.toDouble())

    /** A line east along y = 0 from 0 to 1000 m. */
    private val line: Shape = listOf((0..10).map { at(it * 100, 0) })

    /** The Stops' ids in order, as letters (0 is A) to read easily. */
    private fun RoutePlan.letters() = stops.joinToString("") { ('A' + it.id).toString() }

    @Test
    fun idsStayWithTheirStops() {
        var p = RoutePlan().add(at(0, 0)).add(at(100, 0)).add(at(200, 0))
        assertEquals("ABC", p.letters())
        p = p.move(2, 0)
        assertEquals("CAB", p.letters())
        p = p.remove(1).add(at(300, 0))
        // Never used again, even once removed.
        assertEquals("CBD", p.letters())
    }

    @Test
    fun aNewStopGoesWhereTheWayAlongTrailsIsShortest() {
        // A U of trail: up from you, across, and down again; the bottom is open.
        val trails = TrailNetwork(listOf(listOf(at(0, 0), at(0, 1000), at(100, 1000), at(100, 0))))
        val you = at(0, 0)
        val plan = RoutePlan().add(at(0, 500))
        fun length(p: RoutePlan, along: TrailNetwork?) = plannedWay(listOf(you) + p.stops.map { it.at }, List(p.size + 1) { null }, null, along).length
        val place = at(100, 0)
        // In straight lines it's just beside you, so first; along the trail it's at the far end of the U, so last.
        assertEquals(0, shortestPlace(plan.stops) { before -> length(plan.add(place, before = before), null) })
        assertNull(shortestPlace(plan.stops) { before -> length(plan.add(place, before = before), trails) })
    }

    @Test
    fun aNewStopGoesAtTheEndWhenThatsAsShort() {
        val plan = RoutePlan().add(at(0, 0)).add(at(100, 0))
        assertNull(shortestPlace(plan.stops) { 1.0 })
        assertEquals(1, shortestPlace(plan.stops) { before -> if (before == 1) 0.5 else 1.0 })
    }

    @Test
    fun messagesNameAStopByItsPlaceNotItsId() {
        val p = RoutePlan().add(at(0, 0)).add(at(100, 0), "Waterfall").add(at(200, 0)).move(2, 0)
        // C, A, Waterfall (B): numbered as they are now.
        assertEquals(listOf("stop 1", "stop 2", "Waterfall"), p.stops.mapIndexed { i, s -> stopLabel(s, i) })
    }

    @Test
    fun aStopCanGoBeforeAChosenOne() {
        val plan = RoutePlan().add(at(0, 0)).add(at(100, 0)).add(at(200, 0))
        assertEquals("ADBC", plan.add(at(50, 0), before = 1).letters())
        assertEquals("ABCD", plan.add(at(300, 0), before = 25).letters())
    }

    @Test
    fun newStopsGoAtTheEndOrBeforeWhereFindRouteGoes() {
        val found = RoutePlan(finding = true).add(at(500, 0)).add(at(100, 0)).add(at(200, 0))
        assertEquals("BCA", found.letters())
        // Once where it goes is moved from the end, they go at the end again.
        val moved = found.move(2, 0)
        assertFalse(moved.finding)
        assertEquals("ABCD", moved.add(at(0, 0)).letters())
        assertFalse(found.remove(2).finding)
        assertTrue(found.remove(0).finding)
        // Dragged on the map, it no longer holds its place at the end.
        assertFalse(found.moveStopTo(2, at(600, 0)).finding)
        assertTrue(found.moveStopTo(0, at(150, 0)).finding)
    }

    /** An L: east to (1000, 0), then north to (1000, 1000). */
    private val bend: Shape = listOf((0..10).map { at(it * 100, 0) } + (1..10).map { at(1000, it * 100) })

    /** The way through [p]'s Stops, along its line where it goes on along it, else along [trails] or straight. */
    private fun way(p: RoutePlan, trails: TrailNetwork? = null): org.geotrailmaps.geo.TrailRoute {
        val line = p.shape?.let(::shapeLine)
        val points = p.stops.map { it.at }
        return plannedWay(points, line?.let { lineAlongs(it, points) } ?: points.map { null }, line, trails)
    }

    @Test
    fun aLineKeepsItsShapeBetweenItsEnds() {
        val p = RoutePlan.along(bend)
        assertEquals("AB", p.letters())
        assertEquals(2000.0, way(p).length, 2.0)
        val r = p.reversed()
        assertEquals("BA", r.letters())
        assertEquals(at(1000, 1000), r.stops[0].at)
        assertEquals(2000.0, way(r).length, 2.0)
        assertEquals(at(1000, 1000), RoutePlan.along(bend, reversed = true).stops[0].at)
    }

    @Test
    fun aTrackEndingInOneFixEndsWhereItsWayDoes() {
        val p = RoutePlan.along(line + listOf(listOf(at(1500, 300))))
        assertEquals(at(1000, 0), p.stops[1].at)
        assertEquals(line, p.shape)
    }

    @Test
    fun aStopBesideTheLineIsOnTheWayAlongIt() {
        // Put between the ends, 10 m beside the bend: along it either side, with a step to it and back.
        val p = RoutePlan.along(bend).add(at(400, 10)).move(2, 1)
        assertEquals("ACB", p.letters())
        val w = way(p)
        assertEquals(2020.0, w.length, 2.0)
        assertEquals(2000.0, w.length - w.offTrail, 2.0)
    }

    @Test
    fun aStopOffTheLineTakesTheWayOffIt() {
        // 300 m off the bend: straight there and on to the end (no trails).
        val p = RoutePlan.along(bend).add(at(400, 300)).move(2, 1)
        val w = way(p)
        assertEquals(Geodesy.distance(at(0, 0), at(400, 300)) + Geodesy.distance(at(400, 300), at(1000, 1000)), w.length, 2.0)
        // Its ends together again: the line again.
        assertEquals(2000.0 + Geodesy.distance(at(1000, 1000), at(400, 300)), way(p.move(1, 2)).length, 2.0)
        assertEquals(2000.0, way(p.remove(1)).length, 2.0)
    }

    @Test
    fun backwardsAlongTheLineItIsWalkedLikeATrail() {
        // The ends swapped: no longer on along it, so straight without trails, or along it as one.
        val p = RoutePlan.along(bend).move(1, 0)
        assertEquals("BA", p.letters())
        assertEquals(Geodesy.distance(at(1000, 1000), at(0, 0)), way(p).length, 2.0)
        assertEquals(2000.0, way(p, TrailNetwork(bend)).length, 2.0)
    }

    @Test
    fun aLoopEndsWhereItStartsAfterGoingRound() {
        val loop: Shape = listOf(listOf(at(0, 0), at(1000, 0), at(1000, 1000), at(0, 1000), at(0, 0)))
        val p = RoutePlan.along(loop)
        assertEquals(4000.0, way(p).length, 2.0)
        // A Stop part way round splits it, still once round.
        assertEquals(4000.0, way(p.add(at(1000, 500)).move(2, 1)).length, 2.0)
    }

    @Test
    fun aFigureEightStartingWhereItCrossesIsGoneRoundWhole() {
        // Round the east loop, then the west one, both through (0, 0).
        val eight: Shape = listOf(listOf(at(0, 0), at(500, 500), at(500, -500), at(0, 0), at(-500, 500), at(-500, -500), at(0, 0)))
        val length = Geodesy.pathLength(eight.single())
        assertEquals(length, way(RoutePlan.along(eight)).length, 2.0)
        // Or one that goes a little past its end and comes back to it.
        val back: Shape = listOf(listOf(at(0, 0), at(1000, 0), at(1008, 0), at(1000, 0)))
        assertEquals(1016.0, way(RoutePlan.along(back)).length, 2.0)
        // But a last Stop moved onto the way there, near the end, ends there.
        val there: Shape = listOf(listOf(at(0, 0), at(1000, 0), at(1000, 15), at(0, 15)))
        assertEquals(10.0, way(RoutePlan.along(there).moveStopTo(1, at(10, 0))).length, 2.0)
    }

    @Test
    fun aStopAtAGapInATrackKeepsToItsSideOfIt() {
        // Paused at (500, 0), went on from (500, 300).
        val gapped: Shape = listOf(listOf(at(0, 0), at(500, 0)), listOf(at(500, 300), at(1000, 300)))
        val p = RoutePlan.along(gapped).add(at(500, 0)).move(2, 1)
        val w = way(p)
        assertEquals(1000.0, w.length - w.offTrail, 2.0)
        // Not drawn across the gap, as off-trail either.
        assertEquals(0.0, w.offTrail, 2.0)
        // The stop after the gap: the gap isn't drawn as trail.
        val after = RoutePlan.along(gapped).add(at(500, 300)).move(2, 1)
        val a = way(after)
        assertEquals(1000.0, a.length - a.offTrail, 2.0)
    }

    @Test
    fun outAndBackAStopOnTheTrailIsPassedOnce() {
        // Out east and back 10 m to the north: a Stop on the trail between is on the first pass.
        val there = listOf(listOf(at(0, 0), at(1000, 0), at(1000, 10), at(0, 10)))
        val p = RoutePlan.along(there).add(at(500, 5)).move(2, 1)
        assertEquals(2010.0, way(p).length, 12.0)
    }

    @Test
    fun movingAStopOnTheMap() {
        // An end moved along the line: it ends there.
        assertEquals(1500.0, way(RoutePlan.along(bend).moveStopTo(1, at(1000, 500))).length, 2.0)
        // Off it: straight there.
        assertEquals(Geodesy.distance(at(0, 0), at(600, 600)), way(RoutePlan.along(bend).moveStopTo(1, at(600, 600))).length, 2.0)
    }

    @Test
    fun theWayFollowsTheLineWhereItGoesOnAlongIt() {
        // A detour north: straight from the line's end to C, which is off any trail.
        val p = RoutePlan.along(line).add(at(1000, 300))
        val w = way(p)
        assertEquals(1300.0, w.length, 2.0)
        assertEquals(listOf(0.0, 1000.0, 1300.0).toString(), w.stops.map { Math.round(it).toDouble() }.toString())
        assertEquals(1000.0, w.length - w.offTrail, 2.0)
    }
}
