package org.geotrailmaps.data

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.PagePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class OffMapTest {
    private val center = LatLon(49.3, -123.1)
    private val area = offMapEntry(center)
    private val geo = area.geo!!

    @Test fun isAnOffMapAreaWithNoPdf() {
        assertTrue(area.offMap)
        assertEquals(OFF_MAP_SIZE, area.pageWidth)
        assertEquals(OFF_MAP_SIZE, area.pageHeight)
    }

    @Test fun centreIsTheMiddleOfThePage() {
        val p = geo.toPage(center)
        assertEquals(OFF_MAP_SIZE / 2.0, p.x, 0.01)
        assertEquals(OFF_MAP_SIZE / 2.0, p.y, 0.01)
    }

    @Test fun northIsUpAndAPointIsFiveMetres() {
        val north = geo.toPage(Geodesy.destination(center, 0.0, 1000.0))
        assertEquals(OFF_MAP_SIZE / 2.0, north.x, 0.5)
        assertEquals(OFF_MAP_SIZE / 2.0 - 1000 / OFF_MAP_METERS_PER_POINT, north.y, 0.5)
        val east = geo.toPage(Geodesy.destination(center, 90.0, 1000.0))
        assertEquals(OFF_MAP_SIZE / 2.0 + 1000 / OFF_MAP_METERS_PER_POINT, east.x, 0.5)
    }

    @Test fun pagePositionsGoBackToTheSameGround() {
        val ll = geo.toLatLon(PagePoint(1234.0, 3210.0))
        val p = geo.toPage(ll)
        assertEquals(1234.0, p.x, 1e-3)
        assertEquals(3210.0, p.y, 1e-3)
    }

    @Test fun startsSmallAroundWhereItWasMade() {
        assertTrue(geo.contains(Geodesy.destination(center, 45.0, 400.0)))
        assertFalse(geo.contains(Geodesy.destination(center, 0.0, 600.0)))
    }

    @Test fun growsByItsOutline() {
        val far = Geodesy.destination(center, 90.0, 30_000.0)
        val grown = geo.withNeatline(grownOutline(geo, listOf(far))!!)
        assertTrue(grown.contains(far))
        assertTrue(grown.contains(Geodesy.destination(center, 90.0, 15_000.0)))
        assertFalse(grown.contains(Geodesy.destination(far, 90.0, 300.0)))
        // The georeferencing itself doesn't change.
        assertEquals(geo.toPage(far).x, grown.toPage(far).x, 1e-9)
    }

    @Test fun growingWideKeepsWhereItStarted() {
        // Far apart east and west at 50°N: a box in latitude and longitude, drawn straight on
        // the page, would sag past the centre.
        val north = LatLon(50.0, 10.0)
        val g = offMapEntry(north).geo!!
        val wide = listOf(LatLon(50.0, 8.0), LatLon(50.0, 12.0))
        val grown = g.withNeatline(grownOutline(g, wide)!!)
        assertTrue(grown.contains(north))
        assertTrue(wide.all(grown::contains))
    }

    @Test fun grownWideItsNearbyBoxTakesInItsBowedEdges() {
        val start = offMapEntry(LatLon(60.0, 10.0))
        val g = start.geo!!
        val wide = g.withNeatline(grownOutline(g, listOf(LatLon(60.0, 8.5), LatLon(60.0, 11.5), LatLon(60.1, 10.0)))!!)
        val box = start.copy(geo = wide).nearbyBox()!!
        assertTrue(box.north >= 60.1)
        // Grown to one side, the edge still bows most over where it was made.
        val oneSide = g.withNeatline(grownOutline(g, listOf(LatLon(60.0, 9.5), LatLon(60.0, 11.5)))!!)
        assertTrue(start.copy(geo = oneSide).nearbyBox()!!.north >= oneSide.toLatLon(PagePoint(OFF_MAP_SIZE / 2.0, oneSide.neatline.minOf { it.y })).lat)
    }

    @Test fun showsWhatsAroundItHoweverSmallItIs() {
        // A map as small would have only the 2 km minimum around it.
        for (bearing in listOf(0.0, 90.0, 180.0, 270.0)) {
            fun pin(meters: Double) = Feature(type = FeatureType.POINT, name = "p", points = listOf(Geodesy.destination(center, bearing, meters)), color = 0)
            val box = area.nearbyBox()!!
            assertTrue(overlaps(pin(3_000.0), box.withSurroundings(offMap = true)))
            assertTrue(overlaps(pin(25_000.0), box.withSurroundings(offMap = true)))
            assertFalse(overlaps(pin(26_500.0), box.withSurroundings(offMap = true)))
            assertFalse(overlaps(pin(3_000.0), box.withSurroundings(offMap = false)))
        }
    }

    @Test fun eachMapsGlobalBoxHasItsOwnSurroundings() {
        assertEquals(area.nearbyBox()!!.withSurroundings(offMap = true), area.globalBox())
        val map = area.copy(offMap = false)
        assertEquals(map.nearbyBox()!!.withSurroundings(offMap = false), map.globalBox())
        assertEquals(null, area.copy(geo = null).globalBox())
    }

    @Test fun surroundingsFollowItAsItGrows() {
        val near = Feature(type = FeatureType.POINT, name = "p", points = listOf(Geodesy.destination(center, 90.0, 35_000.0)), color = 0)
        assertFalse(overlaps(near, area.nearbyBox()!!.withSurroundings(offMap = true)))
        val grown = area.copy(geo = geo.withNeatline(grownOutline(geo, listOf(Geodesy.destination(center, 90.0, 30_000.0)))!!))
        assertFalse(overlaps(near, grown.nearbyBox()))
        assertTrue(overlaps(near, grown.nearbyBox()!!.withSurroundings(offMap = true)))
    }

    @Test fun alreadyInsideDoesntGrow() = assertEquals(null, grownOutline(geo, listOf(Geodesy.destination(center, 0.0, 100.0))))

    @Test fun nameIsDatedAndNotTaken() {
        val date = Date(0)
        val first = offMapName(date, emptySet())
        assertTrue(first.startsWith("Off-map area, "))
        assertEquals("$first (2)", offMapName(date, setOf(first)))
        assertEquals("$first (3)", offMapName(date, setOf(first, "$first (2)")))
    }

    @Test fun eachAreaIsItsOwn() = assertFalse(offMapEntry(center).id == area.id)
}
