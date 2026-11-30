package org.geotrailmaps.live

import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsTest {
    private val margin = 25.0

    private fun at(x: Int, y: Int = 0) = Geodesy.destination(Geodesy.destination(LatLon(45.0, -110.0), 90.0, x.toDouble()), 0.0, y.toDouble())

    private fun feature(type: FeatureType, vararg points: LatLon) = Feature(type = type, name = "", points = points.toList(), color = 0)

    private fun edge(f: Feature, alert: Alert = Alert()) = alertEdge(f, alert, margin)!!

    private val spring = edge(feature(FeatureType.POINT, at(0)))

    /** A Position every 2 s at each place east of the spring; returns the sides crossed to. */
    private fun cross(edge: AlertEdge, vararg xs: Int, start: AlertProgress = AlertProgress(), accuracy: Double = 8.0): Pair<AlertProgress, List<Side>> {
        val crossed = ArrayList<Side>()
        val end = xs.foldIndexed(start) { i, s, x ->
            s.next(edge, CheckedPosition(at(x), accuracy, i * 2_000L), margin, unbroken = true).let { (next, side) -> side?.let { crossed += it }; next }
        }
        return end to crossed
    }

    private fun stay(x: Int, times: Int = 6) = IntArray(times) { x }

    @Test
    fun findsWhereARouteFirstGetsInside() {
        val route = LiveRoute(listOf(RoutePart(listOf(at(-1000), at(0), at(1000)), onTrail = true)), emptyList())
        assertEquals(900.0, route.firstInside(spring, 1)!!, 6.0)
        assertEquals("from the other end", 1100.0, route.firstInside(spring, -1)!!, 6.0)
        assertNull(route.firstInside(edge(feature(FeatureType.POINT, at(0, 150))), 1))
        // Its line crosses the route.
        assertEquals(1475.0, route.firstInside(edge(feature(FeatureType.LINE, at(500, -300), at(500, 300))), 1)!!, 6.0)
        val gap = LiveRoute(listOf(RoutePart(listOf(at(-1000), at(-500)), true), RoutePart(listOf(at(500), at(1000)), true)), emptyList())
        assertNull("only in the gap", gap.firstInside(spring, 1))
        assertEquals("after the gap", 600.0, gap.firstInside(edge(feature(FeatureType.POINT, at(700))), 1)!!, 6.0)
    }

    @Test
    fun edgesOfEachKind() {
        assertEquals(50.0, spring.outside(at(150)), 1.0)
        assertEquals(-60.0, spring.outside(at(40)), 1.0)
        assertEquals(400.0, edge(feature(FeatureType.POINT, at(0)), Alert(distance = 500)).outside(at(900)), 1.0)
        val line = edge(feature(FeatureType.LINE, at(0), at(500)))
        assertEquals(75.0, line.outside(at(250, 100)), 1.0)
        assertEquals(-25.0, line.outside(at(250)), 1.0)
        val area = edge(feature(FeatureType.AREA, at(0), at(200), at(200, 200), at(0, 200)))
        assertEquals(-50.0, area.outside(at(50, 100)), 1.0)
        assertEquals(50.0, area.outside(at(-50, 100)), 1.0)
        assertEquals("the closing side counts too", -10.0, area.outside(at(10, 100)), 1.0)
        assertNull(alertEdge(feature(FeatureType.LINE), Alert(), margin))
    }

    @Test
    fun alreadyThereWaitsUntilYouHaveLeftAndComeBack() {
        val (there, none) = cross(spring, *stay(50))
        assertEquals(Side.INSIDE, there.side)
        assertTrue(none.isEmpty())
        assertEquals(listOf(Side.OUTSIDE), cross(spring, *stay(200), start = there).second)
        assertEquals(listOf(Side.OUTSIDE, Side.INSIDE), cross(spring, *stay(200), *stay(50), start = there).second)
    }

    @Test
    fun arrivesAtTheEdgeAndLeavesAMarginBeyondIt() {
        val outside = cross(spring, *stay(200)).first
        assertTrue(cross(spring, *stay(105), start = outside).second.isEmpty())
        assertEquals(listOf(Side.INSIDE), cross(spring, *stay(98), start = outside).second)
        val inside = cross(spring, *stay(50)).first
        assertTrue(cross(spring, *stay(120), start = inside).second.isEmpty())
        assertEquals(listOf(Side.OUTSIDE), cross(spring, *stay(130), start = inside).second)
        assertTrue("within a rough Position's accuracy", cross(spring, *stay(130), start = inside, accuracy = 45.0).second.isEmpty())
    }

    @Test
    fun shortVisitsAndStrayPositionsDoNotCount() {
        val outside = cross(spring, *stay(200)).first
        assertTrue(cross(spring, 50, 50, 50, 200, 200, start = outside).second.isEmpty())
        val inside = cross(spring, *stay(50)).first
        assertTrue(cross(spring, 50, 400, 50, 400, 50, start = inside).second.isEmpty())
    }

    @Test
    fun timeWithoutPositionsDoesNotCount() {
        val outside = cross(spring, *stay(200)).first
        val (entering, _) = outside.next(spring, CheckedPosition(at(50), 8.0, 20_000), margin, unbroken = true)
        val (later, crossed) = entering.next(spring, CheckedPosition(at(50), 8.0, 600_000), margin, unbroken = false)
        assertNull(crossed)
        assertEquals(600_000L, later.since)
    }

    @Test
    fun positionsFromBeforeItStartedDoNotCount() {
        val (end, crossed) = cross(spring, *stay(50), *stay(200), start = AlertProgress(startedAt = 12_000))
        assertTrue(crossed.isEmpty())
        assertEquals(Side.OUTSIDE, end.side)
    }

    @Test
    fun firesForWhatItIsFor() {
        assertTrue(Alert(kind = AlertKind.ARRIVE).firesOn(Side.INSIDE))
        assertFalse(Alert(kind = AlertKind.ARRIVE).firesOn(Side.OUTSIDE))
        assertTrue(Alert(kind = AlertKind.LEAVE).firesOn(Side.OUTSIDE))
        assertFalse(Alert(kind = AlertKind.LEAVE).firesOn(Side.INSIDE))
        assertTrue(Side.entries.all { Alert(kind = AlertKind.BOTH).firesOn(it) })
    }

    @Test
    fun untilTurnsOffWhenItsTimeIsUp() {
        val alert = Alert(repeat = AlertRepeat.UNTIL, until = 1_000)
        assertTrue(alert.canFire(999))
        assertFalse(alert.canFire(1_000))
        assertTrue("only matters for Until", alert.copy(repeat = AlertRepeat.ALWAYS).canFire(1_000))
        assertFalse(Alert(on = false).canFire(0))
    }

    @Test
    fun distanceIsToTheClosestEdgeFromEitherSide() {
        assertNull(distanceToEdge(emptyList(), at(0)))
        assertEquals(100.0, distanceToEdge(listOf(spring), at(0))!!, 1.0)
        val far = edge(feature(FeatureType.POINT, at(5_000)))
        assertEquals(400.0, distanceToEdge(listOf(spring, far), at(500))!!, 1.0)
    }
}
