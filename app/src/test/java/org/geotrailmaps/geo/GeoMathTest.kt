package org.geotrailmaps.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathTest {

    @Test
    fun utmKnownValue() {
        // On the central meridian of zone 18 at 45N.
        val c = Utm.fromLatLon(LatLon(45.0, -75.0))
        assertEquals(18, c.zone)
        assertEquals(500000.0, c.easting, 0.01)
        assertEquals(4982950.4, c.northing, 0.1)
    }

    @Test
    fun utmRoundTrip() {
        for (p in listOf(LatLon(34.05, -117.6), LatLon(-33.9, 151.2), LatLon(60.1, 5.3), LatLon(5.9, 116.1))) {
            val back = Utm.toLatLon(Utm.fromLatLon(p))
            assertEquals(p.lat, back.lat, 1e-6)
            assertEquals(p.lon, back.lon, 1e-6)
        }
    }

    @Test
    fun localProjectionRoundTrip() {
        val proj = LocalProjection(LatLon(44.0, -110.0))
        val p = LatLon(44.6, -109.2)
        val back = proj.inverse(proj.forward(p))
        assertEquals(p.lat, back.lat, 1e-10)
        assertEquals(p.lon, back.lon, 1e-10)
    }

    @Test
    fun homographyFitsAndInverts() {
        val from = listOf(PagePoint(0.0, 0.0), PagePoint(10.0, 0.0), PagePoint(10.0, 10.0), PagePoint(0.0, 10.0))
        val to = listOf(PagePoint(100.0, 200.0), PagePoint(300.0, 210.0), PagePoint(320.0, 400.0), PagePoint(90.0, 390.0))
        val h = Homography.fit(from, to)
        for (i in from.indices) {
            val m = h.map(from[i].x, from[i].y)
            assertEquals(to[i].x, m.x, 1e-9)
            assertEquals(to[i].y, m.y, 1e-9)
        }
        val back = h.inverse().map(to[2].x, to[2].y)
        assertEquals(10.0, back.x, 1e-9)
        assertEquals(10.0, back.y, 1e-9)
    }

    /** A UTM-projected map 60 km across, georeferenced only by its four corners. */
    @Test
    fun cornerFitIsAccurateOnLargeUtmMap() {
        val zone = 11
        val e0 = 400000.0
        val n0 = 3700000.0
        val size = 60000.0
        val pagePerMetre = 1000.0 / size
        fun page(e: Double, n: Double) = PagePoint((e - e0) * pagePerMetre, (n0 + size - n) * pagePerMetre)
        fun ground(e: Double, n: Double) = Utm.toLatLon(Utm.Coord(zone, true, e, n))
        val corners = listOf(e0 to n0 + size, e0 to n0, e0 + size to n0, e0 + size to n0 + size)
        val geo = GeoReference(corners.map { (e, n) -> ground(e, n) to page(e, n) }, corners.map { (e, n) -> page(e, n) }, null)

        val e = e0 + 21000.0
        val n = n0 + 37000.0
        val err = Geodesy.distance(geo.toLatLon(page(e, n)), ground(e, n))
        assert(err < 5.0) { "error $err m" }
    }

    /** A 40 km page ruled in [toXy]'s plane, georeferenced only by its corners. */
    private fun cornerMap(crs: String?, sw: LatLon, ne: LatLon, toXy: (LatLon) -> Pair<Double, Double>): Pair<GeoReference, (LatLon) -> PagePoint> {
        val (x0, y0) = toXy(sw)
        val (x1, y1) = toXy(ne)
        val page = { p: LatLon -> toXy(p).let { (x, y) -> PagePoint((x - x0) / (x1 - x0) * 6705, (y1 - y) / (y1 - y0) * 4230) } }
        val corners = listOf(sw, LatLon(ne.lat, sw.lon), ne, LatLon(sw.lat, ne.lon)).map { it to page(it) }
        return GeoReference(corners, corners.map { it.second }, crs) to page
    }

    private val sw = LatLon(-32.925, 116.755)
    private val ne = LatLon(-32.697, 117.185)
    private val webMercator = { p: LatLon -> p.lon to Math.toDegrees(kotlin.math.asinh(kotlin.math.tan(Math.toRadians(p.lat)))) }
    private val plain = { p: LatLon -> p.lon to p.lat }

    /** Worst ground distance between where the page draws a place and where we'd put it. */
    private fun worst(map: Pair<GeoReference, (LatLon) -> PagePoint>): Double = (0..10).flatMap { i -> (0..10).map { j -> i to j } }.maxOf { (i, j) ->
        val p = LatLon(sw.lat + (ne.lat - sw.lat) * i / 10, sw.lon + (ne.lon - sw.lon) * j / 10)
        val at = map.second(p)
        val back = map.first.toPage(map.first.toLatLon(at))
        assertEquals(at.x, back.x, 1e-6)
        assertEquals(at.y, back.y, 1e-6)
        Geodesy.distance(p, map.first.toLatLon(at))
    }

    @Test
    fun mercatorAndLatLonMapsUseTheirOwnProjection() {
        for (name in listOf("WGS_1984_Web_Mercator", "WGS_1984_Web_Mercator_Auxiliary_Sphere (EPSG:3857)", "WGS 84 / Pseudo-Mercator", "EPSG:3857", "EPSG:102100")) {
            val e = worst(cornerMap(name, sw, ne, webMercator))
            assertTrue("$name: $e m", e < 0.01)
        }
        for (name in listOf("GCS_WGS_1984", "WGS 84", "WGS 84 (EPSG:4326)", "EPSG:4326", "NAD83(2011) (EPSG:6318)", "NZGD2000")) {
            val e = worst(cornerMap(name, sw, ne, plain))
            assertTrue("$name: $e m", e < 0.01)
        }
        // Without a name there's nothing to go by: this is the error the name saves.
        assertTrue(worst(cornerMap(null, sw, ne, webMercator)) > 20)
    }

    /** A UTM page that wrongly names lat/lon or Mercator, and one that names transverse Mercator. */
    @Test
    fun wrongCoordinateSystemNameIsNotBelieved() {
        val size = 40000.0
        fun page(e: Double, n: Double) = PagePoint((e - 480000) / 6, (6380000 - n) / 6)
        fun ground(e: Double, n: Double) = Utm.toLatLon(Utm.Coord(50, false, e, n))
        val corners = listOf(480000.0 to 6380000.0, 480000.0 to 6380000 - size, 480000 + size to 6380000 - size, 480000 + size to 6380000.0)
        for (name in listOf("GCS_WGS_1984", "WGS_1984_Web_Mercator", "WGS_1984_Transverse_Mercator", "WGS_1984_UTM_Zone_50S")) {
            val geo = GeoReference(corners.map { (e, n) -> ground(e, n) to page(e, n) }, corners.map { (e, n) -> page(e, n) }, name)
            val err = Geodesy.distance(geo.toLatLon(page(497000.0, 6363000.0)), ground(497000.0, 6363000.0))
            assertTrue("$name: $err m", err < 1)
        }
    }

    /** Corners either side of the date line, written as 180.1 or -179.9. */
    @Test
    fun mapsAcrossTheDateLine() {
        val east = { p: LatLon -> LatLon(p.lat, p.lon.mod(360.0)) }
        for ((name, toXy) in listOf("EPSG:3857" to webMercator, "EPSG:4326" to plain)) for (right in listOf(180.1, -179.9)) {
            val (geo, page) = cornerMap(name, LatLon(-17.0, 179.9), LatLon(-16.8, right)) { toXy(east(it)) }
            for (lon in listOf(179.95, -179.95)) {
                val p = LatLon(-16.93, lon)
                assertEquals(page(p).x, geo.toPage(p).x, 1e-6)
                assertEquals(page(p).y, geo.toPage(p).y, 1e-6)
                assertEquals(0.0, Geodesy.distance(p, geo.toLatLon(page(p))), 1e-3)
            }
        }
    }

    /** Longitudes run on past 180, so the box of what's in view near the date line stays whole. */
    @Test
    fun longitudesDoNotWrapOffTheMap() {
        for ((name, toXy) in listOf("EPSG:3857" to webMercator, "EPSG:4326" to plain)) {
            val (geo, page) = cornerMap(name, LatLon(-41.4, 174.8), LatLon(-41.2, 175.2), toXy)
            val farEast = page(LatLon(-41.3, 190.0))
            assertEquals(190.0, geo.toLatLon(farEast).lon, 1e-6)
            assertEquals(farEast.x, geo.toPage(LatLon(-41.3, -170.0)).x, 1e-3)
        }
    }

    /** The row crossings decide inside/outside the same way [GeoReference.contains] does. */
    @Test
    fun neatlineCrossingsMatchContains() {
        // A U with a slanted side, so rows cross it four times, and rows and columns at vertex heights.
        val frame = listOf(
            PagePoint(10.0, 10.0), PagePoint(40.0, 10.0), PagePoint(40.0, 60.0), PagePoint(60.0, 60.0),
            PagePoint(60.0, 10.0), PagePoint(90.0, 10.0), PagePoint(95.0, 90.0), PagePoint(10.0, 90.0),
        )
        val cps = listOf(LatLon(10.0, -84.0) to PagePoint(0.0, 100.0), LatLon(10.0, -83.9) to PagePoint(100.0, 100.0), LatLon(10.1, -83.9) to PagePoint(100.0, 0.0), LatLon(10.1, -84.0) to PagePoint(0.0, 0.0))
        val geo = GeoReference(cps, frame, null)
        var fourCrossings = false
        for (y in 0..200) for (x in 0..200) {
            val py = y / 2.0
            val px = x / 2.0
            val crossings = geo.neatlineCrossings(py)
            if (crossings.size == 4) fourCrossings = true
            assertEquals("($px, $py)", geo.contains(PagePoint(px, py)), crossings.count { it > px } % 2 == 1)
        }
        assertTrue(fourCrossings)
    }

    @Test
    fun distanceAndArea() {
        // One degree of latitude.
        assertEquals(111195.0, Geodesy.distance(LatLon(0.0, 0.0), LatLon(1.0, 0.0)), 1.0)
        // ~1 km square near the equator.
        val d = 1000.0 / 111195.0
        val area = Geodesy.area(listOf(LatLon(0.0, 0.0), LatLon(0.0, d), LatLon(d, d), LatLon(d, 0.0)))
        assertEquals(1_000_000.0, area, 1000.0)
    }
}
