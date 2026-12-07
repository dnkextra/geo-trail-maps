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

    private fun RoutePlan.letters() = stops.joinToString("") { it.letter }

    @Test
    fun lettersStayWithTheirStops() {
        var p = RoutePlan().add(at(0, 0)).add(at(100, 0)).add(at(200, 0))
        assertEquals("ABC", p.letters())
        p = p.move(2, 0)
        assertEquals("CAB", p.letters())
        p = p.remove(1).add(at(300, 0))
        // Never used again, even once removed.
        assertEquals("CBD", p.letters())
        assertEquals(listOf("A", "Z", "AA", "AB", "BA"), listOf(0, 25, 26, 27, 52).map(::stopLetter))
    }

    @Test
    fun aNewStopGoesWhereTheWayAlongTrailsIsShortest() {
        // A U of trail: up from you, across, and down again; the bottom is open.
        val trails = TrailNetwork(listOf(listOf(at(0, 0), at(0, 1000), at(100, 1000), at(100, 0))))
        val you = at(0, 0)
        val plan = RoutePlan().add(at(0, 500))
        fun length(p: RoutePlan, along: TrailNetwork?) = plannedWay(listOf(you) + p.stops.map { it.at }, listOf(null) + p.legShapes, along).length
        val place = at(100, 0)
        // In straight lines it's just beside you, so first; along the trail it's at the far end of the U, so last.
        assertEquals("A", shortestPlace(plan.stops) { before -> length(plan.add(place, before = before), null) })
        assertNull(shortestPlace(plan.stops) { before -> length(plan.add(place, before = before), trails) })
    }

    @Test
    fun aNewStopGoesAtTheEndWhenThatsAsShort() {
        val plan = RoutePlan().add(at(0, 0)).add(at(100, 0))
        assertNull(shortestPlace(plan.stops) { 1.0 })
        assertEquals("B", shortestPlace(plan.stops) { before -> if (before == "B") 0.5 else 1.0 })
    }

    @Test
    fun messagesNameAStopByItsPlaceNotItsLetter() {
        val p = RoutePlan().add(at(0, 0)).add(at(100, 0), "Waterfall").add(at(200, 0)).move(2, 0)
        // C, A, Waterfall (B): numbered as they are now.
        assertEquals(listOf("stop 1", "stop 2", "Waterfall"), p.stops.mapIndexed { i, s -> stopLabel(s, i) })
    }

    @Test
    fun aStopCanGoBeforeAChosenOne() {
        val plan = RoutePlan().add(at(0, 0)).add(at(100, 0)).add(at(200, 0))
        assertEquals("ADBC", plan.add(at(50, 0), before = "B").letters())
        assertEquals("ABCD", plan.add(at(300, 0), before = "Z").letters())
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

    @Test
    fun aLineKeepsItsShapeBetweenItsEnds() {
        val p = RoutePlan.along(line)
        assertEquals("AB", p.letters())
        assertEquals(line, p.shapeAfter(0))
        val r = p.reversed()
        assertEquals("BA", r.letters())
        assertEquals(at(1000, 0), r.stops[0].at)
        assertEquals(line.single().reversed(), r.shapeAfter(0)!!.single())
        assertEquals(at(1000, 0), RoutePlan.along(line, reversed = true).stops[0].at)
    }

    @Test
    fun aTrackEndingInOneFixEndsWhereItsWayDoes() {
        val p = RoutePlan.along(line + listOf(listOf(at(1500, 300))))
        assertEquals(at(1000, 0), p.stops[1].at)
        assertEquals(line, p.shapeAfter(0))
    }

    @Test
    fun aStopOnTheLineSplitsIt() {
        // Added at the end, then put between the line's ends: on it, so it splits it.
        val p = RoutePlan.along(line).add(at(400, 10)).move(2, 1)
        assertEquals("ACB", p.letters())
        val head = p.shapeAfter(0)!!
        val tail = p.shapeAfter(1)!!
        assertEquals(400.0, Geodesy.pathLength(head.single()), 1.0)
        assertEquals(600.0, Geodesy.pathLength(tail.single()), 1.0)
        // Moved away again, the line is whole between its ends.
        val back = p.move(1, 2)
        assertEquals("ABC", back.letters())
        assertEquals(1000.0, Geodesy.pathLength(back.shapeAfter(0)!!.single()), 1.0)
        assertNull(back.shapeAfter(1))
        // Removed, too.
        assertEquals(1000.0, Geodesy.pathLength(p.remove(1).shapeAfter(0)!!.single()), 1.0)
    }

    @Test
    fun aStopOffTheLineDoesNotSplitIt() {
        val p = RoutePlan.along(line).add(at(400, 200)).move(2, 1)
        assertNull(p.shapeAfter(0))
        assertNull(p.shapeAfter(1))
        // Its ends together again: the line is kept again.
        assertEquals(line, p.move(1, 2).shapeAfter(0))
    }

    @Test
    fun reorderingTheEndsLosesTheLine() {
        val p = RoutePlan.along(line).move(1, 0)
        assertEquals("BA", p.letters())
        assertNull(p.shapeAfter(0))
    }

    @Test
    fun movingAStopOnTheMap() {
        val split = RoutePlan.along(line).add(at(400, 0)).move(2, 1)
        // Along the line: splits it there instead.
        val along = split.moveStopTo(1, at(700, 5))
        assertEquals(700.0, Geodesy.pathLength(along.shapeAfter(0)!!.single()), 1.0)
        assertEquals(300.0, Geodesy.pathLength(along.shapeAfter(1)!!.single()), 1.0)
        // Off it: both legs are found like any other.
        val off = split.moveStopTo(1, at(400, 300))
        assertNull(off.shapeAfter(0))
        assertNull(off.shapeAfter(1))
        // An end moved along the line: it ends there.
        val end = RoutePlan.along(line).moveStopTo(1, at(800, 0))
        assertEquals(800.0, Geodesy.pathLength(end.shapeAfter(0)!!.single()), 1.0)
        assertNull(RoutePlan.along(line).moveStopTo(1, at(800, 400)).shapeAfter(0))
    }

    @Test
    fun theWayFollowsTheLineWhereItsKept() {
        // A detour north: straight from the line's end to C, which is off any trail.
        val p = RoutePlan.along(line).add(at(1000, 300))
        val way = plannedWay(p.stops.map { it.at }, p.legShapes, trails = null)
        assertEquals(1300.0, way.length, 2.0)
        assertEquals(listOf(0.0, 1000.0, 1300.0).toString(), way.stops.map { Math.round(it).toDouble() }.toString())
        assertEquals(1000.0, way.length - way.offTrail, 2.0)
    }
}
