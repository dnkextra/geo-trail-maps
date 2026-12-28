package org.geotrailmaps.data

import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportContentsTest {
    private val map = LatLonBox(south = 49.0, west = -124.0, north = 49.5, east = -123.0)
    private val on = LatLon(49.2, -123.5)
    private val near = LatLon(49.7, -123.5)
    private val far = LatLon(55.0, -123.5)
    private fun feature(vararg p: LatLon) =
        Feature(type = if (p.size == 1) FeatureType.POINT else FeatureType.LINE, name = "f", points = p.toList(), color = 0)
    private fun contents(vararg f: Feature) = ImportContents.of(
        "Trails.kml", f.toList(),
        onMap = { it.lat in map.south..map.north && it.lon in map.west..map.east },
        near = { overlaps(it, map.withSurroundings()) },
    )

    @Test fun countsWhatsOutsideAndWhatsTooFar() {
        val c = contents(feature(on), feature(on, far), feature(near), feature(far))
        assertEquals(ImportContents("Trails.kml", count = 4, outside = 2, far = 1), c)
    }

    @Test fun saysWhatsInTheFile() {
        assertEquals("Trails.kml: 1 feature", contents(feature(on)).summary)
        assertEquals("Trails.kml: 1 feature, outside this map", contents(feature(near)).summary)
        assertEquals("Trails.kml: 42 features, 3 outside this map", ImportContents("Trails.kml", 42, 3, 0).summary)
        assertEquals("Trails.kml: 2 features, all outside this map", contents(feature(near), feature(far)).summary)
    }

    @Test fun warnsOnlyWhenSomeWouldntShowHere() {
        assertNull(contents(feature(on), feature(near)).note(allMaps = true))
        for (c in listOf(contents(feature(far)), contents(feature(on), feature(far)), contents(feature(on), feature(far), feature(far)))) {
            assertNull(c.note(allMaps = false)) // it's in this map's Layers, however far
            assertTrue(c.note(allMaps = true)!!.contains("in Tracks & features"))
        }
    }

    @Test fun afterwardsSaysWhereItIs() {
        assertEquals("Imported 1 feature into \"Hike\", hidden. Tick it in Layers to show it.", contents(feature(far)).importedMessage("Hike", allMaps = false))
        assertTrue(contents(feature(on), feature(far)).importedMessage("Hike", allMaps = true).contains("Tick it in Layers on each map"))
        assertTrue(contents(feature(far)).importedMessage("Hike", allMaps = true).contains("find it in Tracks & features"))
    }
}
