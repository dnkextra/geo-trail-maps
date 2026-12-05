package org.geotrailmaps.data

import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class PointNamesTest {

    @Test
    fun defaults() {
        assertTrue(PointNames.isDefault("Placemark 3"))
        assertTrue(PointNames.isDefault("Point 3"))
        assertTrue(PointNames.isDefault("Area 12"))
        assertFalse(PointNames.isDefault("Placemark"))
        assertFalse(PointNames.isDefault("Placemark 3 by the creek"))
    }

    @Test
    fun counting() {
        var c = emptyMap<String, Int>()
        for (n in listOf("Rattlesnake", " Rattlesnake ", "Bear", "Placemark 4", "  ")) c = PointNames.used(c, n)
        // Trimmed; defaults and blanks aren't counted.
        assertEquals(mapOf("Rattlesnake" to 2, "Bear" to 1), c)
        // Full: the least used goes, never the one just counted.
        val full = PointNames.used(mapOf("A" to 3, "B" to 1, "C" to 2), "D", max = 3)
        assertEquals(mapOf("A" to 3, "C" to 2, "D" to 1), full)
    }

    @Test
    fun suggestions() {
        val typed = mapOf("Rattlesnake" to 5, "Garter snake" to 2, "Bear" to 3, "Bear den" to 2, "Elk" to 1)
        val existing = mapOf("Elk" to 1, "Spring" to 4, "Elk meadow" to 2)
        // Before anything's typed: only names typed more than once, most used first, then A–Z.
        assertEquals(listOf("Rattlesnake", "Bear", "Bear den", "Garter snake"), PointNames.suggestions(typed, existing, ""))
        // Narrowed by what's typed, anywhere in the name, any case.
        assertEquals(listOf("Rattlesnake", "Garter snake"), PointNames.suggestions(typed, existing, "SNAKE"))
        // Not the name already typed in full.
        assertEquals(listOf("Bear den"), PointNames.suggestions(typed, existing, "bear"))
        // Typed names first, then features' names, most common first.
        assertEquals(listOf("Elk", "Elk meadow"), PointNames.suggestions(typed, existing, "el"))
        assertEquals(listOf("Spring"), PointNames.suggestions(emptyMap(), existing, "spr"))
    }

    @Test
    fun countsFeatureNamesLeavingOutMadeUpOnes() {
        val names = sequenceOf(
            "Spring", "Spring ", "Lookout", "", "Point 3", "Line 2", "Track 4", "Route 3", "Track 4 Dec 10:30", "Route 12 Nov 09:05",
            "Track 5 déc. 10:30", "Track 5 thg 12 10:30", "Track ٥ ديسمبر ١٠:٣٠", "Track to the lake",
        )
        assertEquals(mapOf("Spring" to 2, "Lookout" to 1, "Track to the lake" to 1), PointNames.count(names))
        // A feature's own name isn't offered back to it.
        assertEquals(mapOf("Spring" to 1), PointNames.without(mapOf("Spring" to 2, "Lookout" to 1), "Lookout").let { PointNames.without(it, "Spring") })
        assertEquals(mapOf("Spring" to 2), PointNames.without(mapOf("Spring" to 2), "Elk"))
    }

    @Test
    fun pickerTimes() {
        val zone = ZoneId.of("America/Vancouver")
        val t = ZonedDateTime.of(2026, 11, 25, 23, 40, 0, 0, zone).toInstant().toEpochMilli()
        // Late evening locally is already the next day in UTC; the picker must get the local day.
        val day = PointNames.pickerDate(t, zone)
        assertEquals(ZonedDateTime.of(2026, 11, 25, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli(), day)
        assertEquals(t, PointNames.combine(day, 23, 40, zone))
    }

    @Test
    fun pointTimeSurvivesExport() {
        // With milliseconds, which the export keeps.
        val added = 1_790_000_000_123L
        val seen = added - 3_600_000L + 456
        val f = Feature(type = FeatureType.POINT, name = "Rattlesnake", points = listOf(LatLon(49.0, -120.0)), color = 0, createdAt = added, time = seen)
        val kml = FeatureImport.parse("a.kml", FeatureExport.kml("Trip", listOf(f)).toByteArray(), 0).features.single()
        assertEquals(seen, kml.time)
        assertEquals(added, kml.createdAt) // kept, not the import time
        // GPX has a place for the point's time only.
        assertEquals(seen, FeatureImport.parse("a.gpx", FeatureExport.gpx("Trip", listOf(f)).toByteArray(), 0).features.single().time)
        // A new point's time starts as when it was added; lines have none.
        assertEquals(added, Feature(type = FeatureType.POINT, name = "", points = f.points, color = 0, createdAt = added).time)
        assertEquals(null, Feature(type = FeatureType.LINE, name = "", points = f.points, color = 0).time)
    }
}
