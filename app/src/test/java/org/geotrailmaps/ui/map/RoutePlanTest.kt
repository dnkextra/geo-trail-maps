package org.geotrailmaps.ui.map

import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutePlanTest {
    private fun stop(n: Int) = PlanStop(LatLon(n.toDouble(), 0.0), "S$n")
    private fun RoutePlan.names() = stops.map { it.name }

    @Test
    fun tapsGoAtTheEnd() {
        val plan = RoutePlan().add(stop(1)).add(stop(2)).add(stop(3))
        assertEquals(listOf("S1", "S2", "S3"), plan.names())
    }

    @Test
    fun findingKeepsTheDestinationLast() {
        val plan = RoutePlan(listOf(stop(9)), finding = true).add(stop(1)).add(stop(2))
        assertEquals(listOf("S1", "S2", "S9"), plan.names())
    }

    @Test
    fun removingTheDestinationEndsFinding() {
        val plan = RoutePlan(listOf(stop(1), stop(9)), finding = true).remove(1).add(stop(2))
        assertEquals(listOf("S1", "S2"), plan.names())
        assertFalse(plan.finding)
    }

    @Test
    fun removingAnotherStopKeepsFinding() {
        val plan = RoutePlan(listOf(stop(1), stop(9)), finding = true).remove(0)
        assertTrue(plan.finding)
    }

    @Test
    fun insertsAtAnIndex() {
        val plan = RoutePlan(listOf(stop(1), stop(3))).add(stop(2), index = 1)
        assertEquals(listOf("S1", "S2", "S3"), plan.names())
    }

    @Test
    fun reorderMovesOnePlaceAndStopsAtTheEnds() {
        val plan = RoutePlan(listOf(stop(1), stop(2), stop(3)))
        assertEquals(listOf("S2", "S1", "S3"), plan.reorder(1, -1).names())
        assertEquals(listOf("S1", "S3", "S2"), plan.reorder(1, 1).names())
        assertEquals(plan, plan.reorder(0, -1))
        assertEquals(plan, plan.reorder(2, 1))
    }

    @Test
    fun movingTheDestinationFromTheEndEndsFinding() {
        val plan = RoutePlan(listOf(stop(1), stop(9)), finding = true)
        assertFalse(plan.reorder(1, -1).finding)
        assertTrue(RoutePlan(listOf(stop(1), stop(2), stop(9)), finding = true).reorder(0, 1).finding)
    }

    @Test
    fun replaceKeepsTheOrder() {
        val plan = RoutePlan(listOf(stop(1), stop(2))).replace(0, stop(5))
        assertEquals(listOf("S5", "S2"), plan.names())
    }

    @Test
    fun reversed() {
        val plan = RoutePlan(listOf(stop(1), stop(2), stop(9)), finding = true).reversed()
        assertEquals(listOf("S9", "S2", "S1"), plan.names())
        assertFalse(plan.finding)
    }

    @Test
    fun legIndex() {
        // From me: leg 0 is from you to Stop 1, so a Stop on it goes first.
        assertEquals(0, stopIndexForLeg(0, fromMe = true))
        // From Stop 1: leg 0 is from Stop 1 to Stop 2.
        assertEquals(1, stopIndexForLeg(0, fromMe = false))
    }

    @Test
    fun legsSplitTheRouteAtEachPoint() {
        val pts = listOf(LatLon(0.0, 0.0), LatLon(0.0, 0.001), LatLon(0.0, 0.002), LatLon(0.0, 0.003))
        val legs = org.geotrailmaps.geo.straightRoute(pts).legs
        assertEquals(3, legs.size)
        legs.forEachIndexed { k, pieces -> assertEquals(listOf(pts[k], pts[k + 1]), pieces.flatMap { it.points }) }
    }

    @Test
    fun names() {
        val plan = RoutePlan(listOf(stop(1), PlanStop(LatLon(0.0, 0.0))))
        assertEquals("Stop 1, S1", planStopName(plan, 0))
        assertEquals("Stop 2", planStopName(plan, 1))
    }
}
