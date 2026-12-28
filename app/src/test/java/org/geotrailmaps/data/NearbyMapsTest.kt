package org.geotrailmaps.data

import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.ui.map.DeleteQuestion
import org.geotrailmaps.ui.map.deleteLayerQuestion
import org.geotrailmaps.ui.map.deleteQuestion
import org.geotrailmaps.ui.map.itemsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyMapsTest {
    private val area = LatLonBox(south = 49.0, west = -124.0, north = 49.5, east = -123.0)
    private fun point(id: String, lat: Double = 49.2, lon: Double = -123.5, layer: String = FeatureLayer.DEFAULT_ID) =
        Feature(id = id, type = FeatureType.POINT, name = id, points = listOf(LatLon(lat, lon)), color = 0, layerId = layer)
    private fun trail(id: String, layer: String) =
        Feature(id = id, type = FeatureType.LINE, name = id, points = listOf(LatLon(49.2, -123.5), LatLon(49.3, -123.4)), color = 0, layerId = layer)
    private val hike = FeatureLayer(id = "hike", name = "Hike", color = 0, visible = true)
    private val trails = FeatureLayer(id = "trails", name = "My trails", color = 0, kind = LayerKind.DRAWN_TRAILS, visible = false, trails = true)
    private fun near(f: Feature) = overlaps(f, area)

    /** Another map's features, as the map "b" keeps them. */
    private val other = MapFeatures(
        listOf(hike, trails),
        listOf(point("hut"), point("far", lat = 60.0), point("camp", layer = "hike"), trail("ridge", "trails")),
    ).withDefaultLayer()

    @Test fun layersOfDifferentMapsNeverShareAnId() {
        val a = nearbyPart("a", MapFeatures(features = listOf(point("1"))).withDefaultLayer(), ::near)
        val b = nearbyPart("b", other, ::near)
        val ids = (listOf(FeatureLayer.default()) + a.layers + b.layers).map { it.id }
        assertEquals(ids.distinct(), ids)
        for (l in b.layers) {
            assertEquals("b", nearbyMapOf(l.id))
            assertEquals("b", l.map)
        }
        assertEquals(listOf("default", "hike", "trails"), b.layers.map { storedLayerId(it.id) })
        // This map's own and the global ones are known by their own ids.
        for (id in listOf(FeatureLayer.DEFAULT_ID, FeatureLayer.DEFAULT_GLOBAL_ID, "hike")) {
            assertNull(nearbyMapOf(id))
            assertEquals(id, storedLayerId(id))
        }
    }

    @Test fun onlyWhatsNearIsListedAndOnlyLayersWithSome() {
        val part = nearbyPart("b", other, ::near)
        assertEquals(listOf("hut", "camp", "ridge"), part.features.map { it.id })
        val fewer = nearbyPart("b", other) { it.id == "camp" }
        assertEquals(listOf("Hike"), fewer.layers.map { it.name })
        assertEquals(MapFeatures(), nearbyPart("b", other) { false })
    }

    @Test fun aNeighboursEditGoesBackInItsOwnLayer() {
        val shown = nearbyPart("b", other, ::near).features.first { it.id == "camp" }
        val saved = other.withEdited(shown.copy(name = "Base camp"))
        assertEquals("Base camp" to "hike", saved.features.single { it.id == "camp" }.let { it.name to it.layerId })
        assertEquals(other.features.size, saved.features.size)
    }

    @Test fun drawnFeaturesShowAtFirstAndTheRestOnceTicked() {
        val layers = nearbyPart("b", other, ::near).layers
        fun MapFeatures.shown() = withNearbyShown(layers).filter { it.visible }.map { storedLayerId(it.id) }
        val here = MapFeatures()
        // However they look on their own map.
        assertEquals(listOf("default"), here.shown())
        assertEquals(listOf("default", "hike"), here.withShown(nearbyLayerId("b", "hike"), true).shown())
        assertEquals(emptyList<String>(), here.withShown(nearbyLayerId("b", "default"), false).shown())
        // Another map's layer with the same id isn't affected.
        assertEquals(listOf("default"), here.withShown(nearbyLayerId("c", "default"), false).shown())
    }

    @Test fun aHiddenMapHidesAllOfItAndKeepsWhichLayersWereTicked() {
        val part = nearbyPart("b", other, ::near)
        val own = point("mine")
        val ticked = MapFeatures().withShown(nearbyLayerId("b", "hike"), true)
        fun MapFeatures.shown() = (listOf(FeatureLayer.default()) + withNearbyShown(part.layers)).let { shownOf(it, listOf(own) + part.features) }.map { it.id }
        assertEquals(listOf("mine", "hut", "camp"), ticked.shown())
        val hidden = ticked.withShown("b", false)
        assertEquals(listOf("mine"), hidden.shown())
        assertFalse(hidden.showsNearby("b"))
        assertTrue(hidden.showsNearby("c"))
        assertEquals(listOf("mine", "hut", "camp"), hidden.withShown("b", true).shown())
    }

    @Test fun aHiddenFeatureIsHiddenOnEveryMap() {
        val part = nearbyPart("b", other.withVisible(setOf("hut"), false), ::near)
        assertEquals(emptyList<String>(), MapFeatures().let { it.shownOf(it.withNearbyShown(part.layers), part.features) }.map { it.id })
    }

    @Test fun nearbyTrailsCountHiddenOrNotUnlessTheirMapIsHidden() {
        val part = nearbyPart("b", other, ::near)
        val own = trail("own", FeatureLayer.DEFAULT_ID).copy(trail = true, visible = false)
        fun MapFeatures.trails() = trailsOf(withNearbyShown(part.layers), part.features + own).map { it.id }
        assertEquals(listOf("ridge", "own"), MapFeatures().trails())
        assertEquals(listOf("ridge", "own"), MapFeatures().withShown(nearbyLayerId("b", "trails"), false).trails())
        assertEquals(listOf("own"), MapFeatures().withShown("b", false).trails())
    }

    @Test fun theExtentCoversFeaturesOutsideTheirMap() {
        assertNull(extentOf(emptyList()))
        assertEquals(LatLonBox(49.2, -123.5, 60.0, -123.4), extentOf(other.features))
        assertFalse(mayReach(null, area))
        assertTrue(mayReach(extentOf(other.features), area))
        assertFalse(mayReach(extentOf(listOf(point("far", lat = 60.0))), area))
    }

    /** What isn't read because of its extent must never be something that would show. */
    @Test fun nothingNearIsEverSkippedAcrossTheDateLine() {
        val lons = listOf(-179.9, -179.0, -178.0, 0.0, 178.0, 179.0, 179.9)
        val areas = listOf(
            LatLonBox(-17.0, 179.5, -16.0, 180.5), LatLonBox(-17.0, -180.5, -16.0, -179.5),
            LatLonBox(-17.0, 178.9, -16.0, 179.1), LatLonBox(-17.0, -0.5, -16.0, 0.5),
        )
        for (a in lons) for (b in lons) for (box in areas) {
            val list = listOf(point("a", -16.5, a), point("b", -16.5, b))
            if (list.any { overlaps(it, box) }) assertTrue("$a $b $box", mayReach(extentOf(list), box))
        }
        // Either side of the date line, the box is a narrow one.
        assertEquals(0.2, extentOf(listOf(point("a", -16.5, -179.9), point("b", -16.5, 179.9)))!!.let { it.east - it.west }, 1e-6)
    }

    /** This map with its own default layer and an imported one, each with features. */
    private val own = MapFeatures(listOf(hike), listOf(point("a"), point("b").copy(visible = false), point("c", layer = "hike"))).withDefaultLayer()
    private fun MapFeatures.ownShown() = withOwnShown(layers).let { shownOf(it, features) }.map { it.id }

    @Test fun hidingMyFeaturesHidesThemOnThisMapOnly() {
        assertEquals(listOf("a", "c"), own.ownShown()) // as it was before the layer itself could be hidden
        val hidden = own.withLayerShown(FeatureLayer.DEFAULT_ID, shown = false, global = false)
        assertEquals(listOf("c"), hidden.ownShown())
        // No feature's own flag changed, so the map's neighbours show what they did.
        assertEquals(own.features, hidden.features)
        fun seenNextDoor(d: MapFeatures) = nearbyPart("m", d, ::near).let { part -> MapFeatures().let { it.shownOf(it.withNearbyShown(part.layers), part.features) } }
        assertEquals(seenNextDoor(own), seenNextDoor(hidden))
        // Nor does it hide another map's own on this one, though both are stored as the default layer.
        val part = nearbyPart("b", other, ::near)
        assertEquals(listOf("hut"), hidden.shownOf(hidden.withNearbyShown(part.layers), part.features).map { it.id })
        // Shown again, the one hidden by itself stays so.
        assertEquals(listOf("a", "c"), hidden.withLayerShown(FeatureLayer.DEFAULT_ID, shown = true, global = false).ownShown())
    }

    @Test fun eachKindOfLayerIsShownOrHiddenWhereThatIsKept() {
        // This map's own imported layer keeps it itself, as in older versions.
        val hike = own.withLayerShown("hike", shown = false, global = false)
        assertFalse(hike.layers.single { it.id == "hike" }.visible)
        assertEquals(emptyMap<String, Boolean>(), hike.shownHere)
        assertEquals(mapOf("tracks" to false), own.withLayerShown("tracks", shown = false, global = true).shownHere)
        assertEquals(mapOf("b/hike" to true), own.withLayerShown("b/hike", shown = true, global = false).shownHere)
    }

    @Test fun addingAFeatureShowsItEvenIfMyFeaturesWereHidden() {
        val hidden = own.withLayerShown(FeatureLayer.DEFAULT_ID, shown = false, global = false)
        val added = hidden.withAddedHere(point("new", layer = "elsewhere"))
        assertEquals(listOf("a", "c", "new"), added.ownShown())
        // Nothing to record when it's shown already.
        assertEquals(emptyMap<String, Boolean>(), own.withAddedHere(point("new")).shownHere)
    }

    @Test fun myFeaturesHiddenSurvivesAnOlderVersion() {
        val hidden = own.withLayerShown(FeatureLayer.DEFAULT_ID, shown = false, global = false)
        assertEquals(hidden.shownHere, shownHere(hidden.hiddenGlobal, emptyMap()))
    }

    @Test fun askingForALayerNeverShowsNothing() {
        val some = listOf(point("a"), point("b").copy(visible = false))
        assertEquals(listOf("a"), some.visibleOrAll().map { it.id })
        assertEquals(listOf("a", "b"), some.map { it.copy(visible = false) }.visibleOrAll().map { it.id })
        assertEquals(emptyList<Feature>(), emptyList<Feature>().visibleOrAll())
    }

    @Test fun aGroupCountsWhatItsLayersAndFeaturesLetShow() {
        val part = nearbyPart("b", other.withVisible(setOf("camp"), false), ::near)
        fun MapFeatures.line(ticked: Boolean) = itemsText(ticked, shownOf(withNearbyShown(part.layers), part.features).size, part.features.size)
        val here = MapFeatures()
        assertEquals("1 of 3 shown", here.line(true))
        val trails = here.withShown(nearbyLayerId("b", "trails"), true)
        assertEquals("2 of 3 shown", trails.line(true))
        assertEquals("0 of 3 shown", here.withShown(nearbyLayerId("b", "default"), false).line(true))
        // Unticked, it's called hidden instead.
        assertEquals("3 items", here.withShown("b", false).line(false))
        assertEquals("1 item", itemsText(ticked = true, shown = 1, count = 1))
    }

    @Test fun deletingSaysWhatElseLosesIt() {
        val f = point("Spring")
        assertEquals(DeleteQuestion("Delete \"Spring\"?"), deleteQuestion(f, recording = false, onAllMaps = false))
        assertEquals(DeleteQuestion("Delete \"Spring\"?", "It's kept with \"Old\", and will be gone from there too."), deleteQuestion(f, recording = false, onAllMaps = false, otherMap = "Old"))
        assertEquals(DeleteQuestion("Delete \"Hike\" and its 1 item?", "This can't be undone."), deleteLayerQuestion(hike, 1))
        assertEquals(
            DeleteQuestion("Delete \"Hike\" and its 12 items?", "It's kept with \"Old\", and will be gone from there too. This can't be undone."),
            deleteLayerQuestion(hike, 12, otherMap = "Old"),
        )
        assertEquals("Delete \"Hike\" and its 12 items from every map?", deleteLayerQuestion(hike.copy(global = true), 12).title)
    }

    @Test fun routesUseOnlyTheTrailsOfMapsThatHaveComeIn() {
        val b = nearbyPart("b", other, ::near)
        val trails = listOf(trail("own", "trails"), trail("everywhere", "global")) + b.features.filter { it.id == "ridge" }
        assertEquals(listOf("own", "everywhere"), trailsKeptWith(trails, emptySet()).map { it.id })
        assertEquals(listOf("own", "everywhere", "ridge"), trailsKeptWith(trails, setOf("b", "c")).map { it.id })
    }

    @Test fun aThirdOfMemoryIsLeftFree() {
        val mb = 1L shl 20
        // A 100,000-point track on a phone with 256 MB: some 6 MB of text, read ten or so times but not until there's no room.
        assertTrue(fitsInMemory(6 * mb * READING_BYTES, used = 100 * mb, max = 256 * mb))
        assertFalse(fitsInMemory(6 * mb * READING_BYTES, used = 130 * mb, max = 256 * mb))
    }

    @Test fun mapsNotReadAreNamed() {
        assertEquals("There isn't enough memory to look for nearby features in \"A\", so its features don't show here and routes don't use its trails.", unreadMapsText(listOf("A")))
        assertTrue(unreadMapsText(listOf("A", "B", "C")).contains(" in \"A\", \"B\" and \"C\", so their "))
        assertTrue(unreadMapsText(listOf("A", "B", "C", "D")).contains(" in \"A\", \"B\" and 2 other maps, so their "))
    }

    @Test fun globalLayersStartAsStoredAndEachMapCanChoose() {
        val old = FeatureLayer(id = "old", name = "Old", color = 0) // every one from before imports could go to all maps
        val import = FeatureLayer(id = "import", name = "Big file", color = 0, visible = false)
        fun MapFeatures.shown() = withGlobalShown(listOf(old, import)).filter { it.visible }.map { it.id }
        assertEquals(listOf("old"), MapFeatures().shown())
        assertEquals(listOf("old", "import"), MapFeatures().withShown("import", true).shown())
        assertEquals(emptyList<String>(), MapFeatures().withShown("old", false).shown())
        assertEquals(listOf("old"), MapFeatures().withShown("old", false).withShown("old", true).shown())
        assertTrue(MapFeatures().withGlobalShown(listOf(old)).all { it.global })
        // Kept with one map until now: ticked here as another map's, or half-way through moving from this one.
        val ticked = MapFeatures().withShown(nearbyLayerId("b", "import"), true)
        assertEquals(listOf("old", "import"), ticked.shown())
        assertEquals(listOf("old"), ticked.withShown("b", false).shown())
        assertEquals(listOf("old"), ticked.withShown("import", false).shown())
        assertEquals(listOf("import"), MapFeatures(listOf(old.copy(visible = false), import.copy(visible = true))).shown())
    }

    @Test fun layersHiddenInOlderVersionsStayHiddenAndTheOtherWay() {
        assertEquals(mapOf("a" to false, "b" to false), shownHere(listOf("a", "b"), emptyMap()))
        val d = MapFeatures().withShown("a", false).withShown("b", true).withShown(nearbyLayerId("m", "c"), false)
        assertEquals(listOf("a"), d.hiddenGlobal)
        assertEquals(d.shownHere, shownHere(d.hiddenGlobal, d.shownHere))
    }
}
