package org.geotrailmaps.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureMovesTest {
    private val map = LatLonBox(south = 49.0, west = -124.0, north = 49.5, east = -123.0)
    private fun point(name: String = "Point 1", lat: Double = 49.2, lon: Double = -123.5) =
        Feature(id = name, type = FeatureType.POINT, name = name, points = listOf(LatLon(lat, lon)), color = 0, icon = "⛺", visible = false)

    @Test fun onlyDrawnFeaturesMoveByThemselves() {
        val f = point()
        assertTrue(f.movesAlone)
        assertTrue(f.copy(layerId = FeatureLayer.DEFAULT_GLOBAL_ID).movesAlone)
        assertTrue(f.copy(layerId = nearbyLayerId("other", FeatureLayer.DEFAULT_ID)).movesAlone) // from another map
        assertFalse(f.copy(layerId = "imported").movesAlone)
        assertFalse(f.copy(layerId = nearbyLayerId("other", "imported")).movesAlone)
        val times = TrackData(times = listOf(1L, 2L), elevations = listOf(null, null))
        assertFalse(f.copy(type = FeatureType.LINE, points = f.points + f.points, track = times).movesAlone)
    }

    @Test fun onlyFeaturesTheMapWouldShowCanGoOnAllMaps() {
        val box = map.withSurroundings()
        assertTrue(canShowOnAllMaps(point(), box, offMap = false))
        assertTrue(canShowOnAllMaps(point(lat = 49.9), box, offMap = false)) // some 45 km past the edge
        assertFalse(canShowOnAllMaps(point(lat = 50.0), box, offMap = false))
        assertFalse(canShowOnAllMaps(point(), null, offMap = false))
        assertTrue(canShowOnAllMaps(point(lat = 50.0), box, offMap = true)) // it grows to take it in
    }

    @Test fun namesCountThoseOnThisMapAndOnAllMapsOnce() {
        val here = listOf(point("a"), point("b"))
        assertEquals("Point 4", defaultName(FeatureType.POINT, here + listOf(point("b"), point("c"))))
        assertEquals("Line 1", defaultName(FeatureType.LINE, here))
        assertTrue(PointNames.isDefault(defaultName(FeatureType.AREA, here)))
    }

    @Test fun theGlobalLayerIsMadeOnceHoweverManyAreAdded() {
        val d = MapFeatures().withDrawnGlobal(point("a"), 7).withDrawnGlobal(point("b"), 8)
        assertEquals(listOf(FeatureLayer.DEFAULT_GLOBAL_ID to 7), d.layers.map { it.id to it.color })
        assertEquals(LayerKind.DEFAULT_GLOBAL, d.layers.single().kind)
        assertEquals(listOf("a", "b"), d.features.map { it.id })
        // Renamed, it's still the one; deleted, it's made again.
        val renamed = d.withLayer(FeatureLayer.DEFAULT_GLOBAL_ID) { it.copy(name = "Huts") }.withDrawnGlobal(point("c"), 9)
        assertEquals(listOf("Huts"), renamed.layers.map { it.name })
        assertEquals(1, renamed.removeLayer(FeatureLayer.DEFAULT_GLOBAL_ID).withDrawnGlobal(point("d"), 9).features.size)
    }

    @Test fun layerKindsFromOtherVersions() {
        for (kind in LayerKind.entries) assertEquals(kind, LayerKind.of("id", kind.name))
        assertEquals(LayerKind.IMPORTED, LayerKind.of("id", "FROM_THE_FUTURE"))
        assertEquals(LayerKind.IMPORTED, LayerKind.of("id", ""))
        assertEquals(LayerKind.IMPORTED, LayerKind.of("id", null))
        // Saved by a version from before it as the only kind that version had for it.
        assertEquals(LayerKind.DEFAULT_GLOBAL, LayerKind.of(FeatureLayer.DEFAULT_GLOBAL_ID, "IMPORTED"))
    }

    @Test fun kmlPutsAllDrawnFeaturesAtTheTopLevel() {
        val d = MapFeatures().withDrawnGlobal(point("Hut"), 0)
        assertFalse(FeatureExport.kml("Map", d.features, d.layers).contains("<Folder>"))
    }

    // ------------------------------------------------ moving between stores

    /** Changes at once, like the real ones; [write] says how writing it goes. */
    private class Store(override var data: MapFeatures = MapFeatures(), var write: () -> Deferred<Boolean> = { CompletableDeferred(true) }) : FeatureStore {
        override fun change(notify: Boolean, change: (MapFeatures) -> MapFeatures): Deferred<Boolean> {
            data = change(data)
            return write()
        }
        fun ids() = data.features.map { it.id }
    }

    private fun toAll(id: String, here: Store, everywhere: Store) = runBlocking { moveFeature(id, here, everywhere) { withDrawnGlobal(it, 0) } }
    private fun toHere(id: String, here: Store, everywhere: Store) = runBlocking { moveFeature(id, everywhere, here) { withDrawnHere(it) } }

    @Test fun movingThereAndBackChangesOnlyTheLayer() {
        val f = point()
        val here = Store(MapFeatures(features = listOf(f, point("other"))))
        val everywhere = Store()
        assertTrue(toAll(f.id, here, everywhere))
        assertEquals(listOf("other"), here.ids())
        assertEquals(listOf(f.copy(layerId = FeatureLayer.DEFAULT_GLOBAL_ID)), everywhere.data.features)
        assertTrue(toHere(f.id, here, everywhere))
        assertEquals(emptyList<String>(), everywhere.ids())
        assertEquals(f, here.data.features.last())
        assertFalse(toHere("gone", here, everywhere))
    }

    @Test fun aFailedWriteLeavesItWhereItWas() {
        val here = Store(MapFeatures(features = listOf(point())))
        val everywhere = Store(write = { CompletableDeferred(false) })
        assertFalse(toAll("Point 1", here, everywhere))
        assertEquals(listOf("Point 1"), here.ids())
        assertEquals(emptyList<String>(), everywhere.ids())
    }

    @Test fun itStaysWhereItWasUntilWrittenAndEditsMeanwhileAreKept() = runBlocking {
        for (written in listOf(true, false)) {
            val writing = CompletableDeferred<Boolean>()
            val here = Store(MapFeatures(features = listOf(point())))
            val everywhere = Store(write = { writing })
            val sheet = here.data.features.single()
            val move = async(start = CoroutineStart.UNDISPATCHED) { moveFeature(sheet.id, here, everywhere) { withDrawnGlobal(it, 0) } }
            assertEquals(1, here.ids().size)
            assertEquals(1, everywhere.ids().size)
            // The sheet, opened before the move, saves its copy: to both, each in its own layer.
            for (s in listOf(here, everywhere)) s.change { it.withEdited(sheet.copy(name = "Hut")) }
            writing.complete(written)
            assertEquals(written, move.await())
            val (kept, left) = if (written) everywhere to here else here to everywhere
            assertEquals("Hut", kept.data.features.single().name)
            assertEquals(if (written) FeatureLayer.DEFAULT_GLOBAL_ID else FeatureLayer.DEFAULT_ID, kept.data.features.single().layerId)
            assertEquals(emptyList<String>(), left.ids())
        }
    }

    @Test fun aSaveAfterAMoveDoesntBringBackACopy() {
        val here = Store(MapFeatures(features = listOf(point())))
        val everywhere = Store()
        val sheet = here.data.features.single()
        toAll(sheet.id, here, everywhere)
        for (s in listOf(here, everywhere)) s.change { it.withEdited(sheet.copy(name = "Hut")) }
        assertEquals(emptyList<String>(), here.ids())
        assertEquals(listOf("Hut" to FeatureLayer.DEFAULT_GLOBAL_ID), everywhere.data.features.map { it.name to it.layerId })
    }

    @Test fun anInterruptedMoveIsFinishedByTheNext() {
        val f = point()
        // Killed after it was written to all maps and before it was removed here.
        val here = Store(MapFeatures(features = listOf(f)))
        val everywhere = Store(MapFeatures().withDrawnGlobal(f, 0))
        assertTrue(toHere(f.id, here, everywhere))
        assertEquals(listOf(f), here.data.features)
        assertEquals(emptyList<String>(), everywhere.ids())
    }

    @Test fun aLayerMovesWithItsFeaturesOrStaysWhereItWas() {
        val layer = FeatureLayer(id = "hike", name = "Hike", color = 0, visible = false)
        val f = point().copy(layerId = "hike")
        val start = MapFeatures(listOf(layer), listOf(f, point("other")))
        for (written in listOf(true, false)) {
            val here = Store(start)
            // Left there by a move that was interrupted: replaced, or tidied away.
            val everywhere = Store(MapFeatures(listOf(layer.copy(name = "Old")), listOf(f.copy(name = "old"))), write = { CompletableDeferred(written) })
            val moved = runBlocking { moveLayer("hike", here, everywhere, visible = true, left = { withShown("hike", false) }) }
            assertEquals(written, moved)
            assertEquals(if (written) listOf("other") else listOf("Point 1", "other"), here.ids())
            assertEquals(if (written) mapOf("hike" to false) else emptyMap(), here.data.shownHere)
            assertEquals(if (written) MapFeatures(listOf(layer.copy(visible = true)), listOf(f)) else MapFeatures(), everywhere.data)
        }
        assertFalse(runBlocking { moveLayer("gone", Store(start), Store(), visible = true) })
    }

    @Test fun onlyDrawnFeaturesAlsoOnAllMapsAreLeftovers() {
        val d = MapFeatures(features = listOf(point("a"), point("b"), point("c").copy(layerId = "imported")))
        assertEquals(listOf("b", "c"), d.withoutLeftovers(setOf("a", "c", "elsewhere")).features.map { it.id })
        // Nothing to drop (as when the global layers couldn't be read): not even a new copy, so nothing is written.
        assertTrue(d.withoutLeftovers(emptySet()) === d)
    }
}
