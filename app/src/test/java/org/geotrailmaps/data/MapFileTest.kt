package org.geotrailmaps.data

import org.geotrailmaps.ui.deleteMapQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapFileTest {
    private val map = MapEntry(id = "m", name = "Dryandra", importedAt = 0, fileSize = 1, pageWidth = 100, pageHeight = 100, geo = null)
    private fun MapEntry.state() = fileMissing to fileRemoved

    @Test fun aMissingFileIsOnlyDeliberateIfItWasRemoved() {
        assertEquals(false to false, map.withFiles(pdf = true, thumbnail = true).state())
        assertEquals(true to false, map.withFiles(pdf = false, thumbnail = true).state())
        assertEquals(true to true, map.copy(fileRemoved = true).withFiles(pdf = false, thumbnail = false).state())
        assertTrue(map.withFiles(pdf = true, thumbnail = true).hasMapFile)
        assertFalse(map.copy(fileRemoved = true).withFiles(pdf = false, thumbnail = false).hasMapFile)
    }

    @Test fun anInterruptedRemovalIsFinishedAndAFilePutBackIsKept() {
        // Killed after saving that it's removed, before deleting it.
        assertEquals(true to true, map.copy(fileRemoved = true).withFiles(pdf = true, thumbnail = true).state())
        // Put back by a version that doesn't know it was removed.
        assertEquals(false to false, map.copy(fileRemoved = true).withFiles(pdf = true, thumbnail = false).state())
    }

    @Test fun offMapAreasHaveNoFileToMiss() =
        assertEquals(false to false, map.copy(offMap = true).withFiles(pdf = false, thumbnail = false).state())

    @Test fun deletingAsksAboutFeaturesOnlyWhenThereAreSome() {
        assertEquals("\"Dryandra\" will be removed from this device.", deleteMapQuestion(map, 0).text)
        assertFalse(deleteMapQuestion(map, 0).canKeep)
        assertEquals("Its 1 feature will be gone from every map unless you keep it. If you keep it, \"Dryandra\" stays in My Maps without its map file.", deleteMapQuestion(map, 1).text)
        assertTrue(deleteMapQuestion(map, 1).one)
        assertEquals("Its 12 features will be gone from every map unless you keep them. If you keep them, \"Dryandra\" stays in My Maps without its map file.", deleteMapQuestion(map, 12).text)
        assertFalse(deleteMapQuestion(map, 12).one)
        assertTrue(deleteMapQuestion(map, 12).canKeep)
        // Not known: still asked, so none are deleted unawares.
        assertTrue(deleteMapQuestion(map, null).canKeep)
    }

    @Test fun deletingMentionsFeaturesThatCouldntBeRead() {
        assertEquals(
            "\"Dryandra\" will be removed from this device. Features that couldn't be read earlier were kept in the app's storage. They'll be deleted too.",
            deleteMapQuestion(map, 0, setAside = true).text,
        )
        val some = deleteMapQuestion(map, 2, setAside = true)
        assertTrue(some.canKeep && some.text.endsWith("They'll be deleted too, unless you keep the others."))
    }

    @Test fun whatIsOnlyItsFeaturesIsDeletedWithThem() {
        for (m in listOf(map.copy(offMap = true), map.copy(fileMissing = true, fileRemoved = true))) {
            val q = deleteMapQuestion(m, 3)
            assertFalse(q.canKeep)
            assertEquals("\"Dryandra\" will be removed from this device, and its 3 features will be gone from every map.", q.text)
        }
        // One missing after a restore can still have its features kept.
        assertTrue(deleteMapQuestion(map.copy(fileMissing = true), 3).canKeep)
    }
}
