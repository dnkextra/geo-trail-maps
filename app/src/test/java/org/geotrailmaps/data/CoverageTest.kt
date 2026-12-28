package org.geotrailmaps.data

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverageTest {
    private val map = LatLonBox(south = 49.0, west = -124.0, north = 49.5, east = -123.0)
    private fun line(vararg p: Pair<Double, Double>) =
        Feature(type = FeatureType.LINE, name = "t", points = p.map { LatLon(it.first, it.second) }, color = 0)

    @Test fun boxOfPoints() {
        assertEquals(LatLonBox(1.0, -3.0, 2.0, 4.0), LatLonBox.of(listOf(LatLon(2.0, -3.0), LatLon(1.0, 4.0))))
        assertNull(LatLonBox.of(emptyList()))
    }

    private fun track(vararg p: Pair<Double, Double>) =
        line(*p).copy(track = TrackData(times = List(p.size) { 1L }, elevations = List(p.size) { null }))

    @Test fun onlyGlobalFeaturesReachingTheMapAreTickedForExport() {
        val allMaps = FeatureLayer(name = "All", color = 0, global = true)
        val far = track(51.0 to -120.0, 51.1 to -120.1)
        assertTrue(exportedByDefault(track(49.2 to -123.5, 49.3 to -123.4), allMaps, map))
        assertFalse(exportedByDefault(far, allMaps, map))
        // Drawn features too: listed from the map's surroundings, but off the map itself.
        fun point(lat: Double, lon: Double) = Feature(type = FeatureType.POINT, name = "p", points = listOf(LatLon(lat, lon)), color = 0)
        assertTrue(exportedByDefault(point(49.2, -123.5), allMaps, map))
        assertFalse(exportedByDefault(point(49.51, -123.5), allMaps, map))
        assertFalse(exportedByDefault(line(51.0 to -120.0, 51.1 to -120.1), allMaps, map))
        // The map's own features, and maps with no area: all ticked.
        assertTrue(exportedByDefault(far, FeatureLayer.default(), map))
        assertTrue(exportedByDefault(point(49.51, -123.5), FeatureLayer.default(), map))
        assertTrue(exportedByDefault(far, allMaps, null))
        // Another map's are only listed, on this map or not.
        val theirs = FeatureLayer.default().copy(map = "other")
        assertFalse(exportedByDefault(point(49.2, -123.5), theirs, map))
        assertFalse(exportedByDefault(point(49.2, -123.5), theirs, null))
    }

    @Test fun trackInsideOverlaps() = assertTrue(overlaps(line(49.2 to -123.5, 49.3 to -123.4), map))

    @Test fun trackLeavingTheMapStillOverlaps() = assertTrue(overlaps(line(49.2 to -123.5, 50.5 to -121.0), map))

    @Test fun trackCrossingWithoutAPointOnTheMapOverlaps() = assertTrue(overlaps(line(48.0 to -123.5, 50.0 to -123.5), map))

    @Test fun trackElsewhereDoesNot() = assertFalse(overlaps(line(51.0 to -120.0, 51.1 to -120.1), map))

    @Test fun noMapAreaNeverOverlaps() = assertFalse(overlaps(line(49.2 to -123.5, 49.3 to -123.4), null))

    @Test fun diagonalTrackPassingBesideTheMapDoesNot() =
        // Its bounding box covers the map, but no step comes near it.
        assertFalse(overlaps(line(48.0 to -125.0, 48.0 to -122.0, 50.0 to -122.0), map))

    @Test fun jumpBetweenSegmentsIsNotCounted() {
        val flight = line(45.0 to -130.0, 45.1 to -130.1, 53.0 to -118.0, 53.1 to -118.1)
        assertFalse(overlaps(flight.copy(track = TrackData(List(4) { null }, List(4) { null }, segmentStarts = listOf(2))), map))
        assertTrue(overlaps(flight, map)) // joined, the straight line crosses it
    }

    @Test fun sparseLineMissingTheCornerDoesNot() {
        // The step's box covers the map's corner, but the line passes beside it.
        val corner = LatLonBox(south = 0.0, west = 1.8, north = 0.2, east = 2.0)
        assertFalse(overlaps(line(0.0 to 0.0, 2.0 to 2.0), corner))
        assertTrue(overlaps(line(0.0 to 0.0, 0.1 to 2.0), corner))
    }

    @Test fun stepThroughTheMapWithEndsOutside() = assertTrue(crosses(LatLon(48.0, -123.5), LatLon(50.0, -123.4), map))

    /** Maps on, and either side of, the date line, with tracks either side and across. */
    @Test fun dateLine() {
        val across = LatLonBox.of(listOf(LatLon(-18.0, 179.0), LatLon(-16.0, -179.0)))!!
        assertEquals(LatLonBox(-18.0, 179.0, -16.0, 181.0), across)
        assertEquals(LatLonBox(-18.0, -181.0, -16.0, -179.0), LatLonBox.of(listOf(LatLon(-18.0, -179.0), LatLon(-16.0, 179.0))))
        val westOfIt = LatLonBox(-18.0, 178.0, -16.0, 179.5)
        val eastOfIt = LatLonBox(-18.0, -179.5, -16.0, -178.0)
        val west = line(-17.0 to 179.2, -17.1 to 179.3)
        val east = line(-17.0 to -179.3, -17.1 to -179.2)
        val crossing = line(-17.0 to 179.9, -17.1 to -179.9)
        for (area in listOf(across, across.shifted(-360.0))) for (f in listOf(west, east, crossing)) assertTrue(overlaps(f, area))
        assertTrue(overlaps(west, westOfIt))
        assertFalse(overlaps(east, westOfIt))
        assertTrue(overlaps(east, eastOfIt))
        assertFalse(overlaps(west, eastOfIt))
        // A step across the line doesn't go the long way round the world.
        assertFalse(overlaps(crossing, LatLonBox(-18.0, 20.0, -16.0, 21.0)))
    }

    /** The margins added to a box this many metres high and wide, around [at]: north, then east along the middle. */
    private fun margins(at: LatLon, height: Double, width: Double): Pair<Double, Double> {
        val box = LatLonBox(
            Geodesy.destination(at, 180.0, height / 2).lat, Geodesy.destination(at, 270.0, width / 2).lon,
            Geodesy.destination(at, 0.0, height / 2).lat, Geodesy.destination(at, 90.0, width / 2).lon,
        )
        val around = box.withSurroundings()
        assertEquals(box.south - around.south, around.north - box.north, 1e-9)
        assertEquals(box.west - around.west, around.east - box.east, 1e-9)
        return Geodesy.distance(LatLon(box.north, at.lon), LatLon(around.north, at.lon)) to
            Geodesy.distance(LatLon(at.lat, box.east), LatLon(at.lat, around.east))
    }

    @Test fun surroundingsAreTheSameWhateverTheMapsSizeAndLatitude() {
        for (lat in listOf(0.0, 49.0, -49.0, 70.0)) for ((h, w) in listOf(0.0 to 0.0, 500.0 to 800.0, 14_000.0 to 10_000.0, 200_000.0 to 300_000.0)) {
            val (north, east) = margins(LatLon(lat, -123.0), h, w)
            assertEquals(50_000.0, north, 10.0)
            // No less anywhere, so a little more here than at the edge nearest the pole.
            assertTrue("$east at $lat, $h by $w", east in 49_990.0..54_000.0)
        }
    }

    @Test fun surroundingsOfAWorldMap() {
        val world = LatLonBox(-85.0, -180.0, 85.0, 180.0).withSurroundings()
        assertEquals(85.45, world.north, 0.01)
        assertTrue(world.west < -180.0 && world.east > 180.0)
    }

    @Test fun surroundingsAtThePoleGoAllTheWayRound() {
        val around = LatLonBox(89.0, 10.0, 89.95, 20.0).withSurroundings()
        assertEquals(LatLonBox(around.south, -170.0, 90.0, 200.0), around)
        assertTrue(overlaps(line(89.9 to -90.0, 89.9 to -91.0), around))
    }

    @Test fun surroundingsAcrossTheDateLine() {
        // Its edge is about 11 km short of the line, so they end some 39 km past it: at about 179.63 west.
        val around = LatLonBox(-17.5, 179.5, -17.0, 179.9).withSurroundings()
        assertTrue(around.east > 180.0)
        assertTrue(overlaps(line(-17.2 to -179.7, -17.2 to -179.65), around))
        assertFalse(overlaps(line(-17.2 to -179.6, -17.2 to -179.5), around))
    }

    @Test fun gapBetweenMaps() {
        assertEquals(0.0, map.gapTo(map), 0.0)
        val north = LatLonBox(map.north + 1, map.west, map.north + 2, map.east)
        assertEquals(111_000.0, map.gapTo(north), 1_000.0)
        assertEquals(map.gapTo(north), north.gapTo(map), 1.0)
        // Either side of the date line, whichever way each is written.
        val fiji = LatLonBox(-17.0, 179.0, -16.0, 179.5)
        assertEquals(53_000.0, fiji.gapTo(LatLonBox(-17.0, -180.0, -16.0, -179.0)), 1_000.0)
        assertEquals(0.0, fiji.gapTo(LatLonBox(-17.0, -181.5, -16.0, -180.8)), 0.0)
    }

    /** What shows on a map: tracks on it, near it, or leaving it for far away; not those farther off. */
    @Test fun onlyFeaturesReachingTheSurroundingsShow() {
        val around = map.withSurroundings() // 50 km: about 0.45 degrees north
        assertTrue(overlaps(line(49.9 to -123.5, 50.1 to -123.5), around))
        assertTrue(overlaps(line(49.2 to -123.5, 55.0 to -110.0), around))
        assertFalse(overlaps(line(50.0 to -123.5, 50.1 to -123.5), around))
    }
}
