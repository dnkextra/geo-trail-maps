package org.geotrailmaps.data

import org.junit.Assert.assertEquals
import org.junit.Test
import org.geotrailmaps.geo.LatLon

class TrailsTest {
    private val pts = listOf(LatLon(10.0, -84.0), LatLon(10.001, -84.0))
    private fun line(name: String, layer: FeatureLayer? = null, folder: String? = null, trail: Boolean = false) =
        Feature(type = FeatureType.LINE, name = name, points = pts, color = 0, layerId = layer?.id ?: FeatureLayer.DEFAULT_ID, group = folder, trail = trail)

    @Test
    fun linesCountByTheirLayerOrByThemselves() {
        val trails = FeatureLayer(name = "Trails", color = 0, trails = true, trailGroups = setOf("Trails"))
        val other = FeatureLayer(name = "Other", color = 0)
        val features = listOf(
            line("in folder", trails, "Trails"),
            line("other folder", trails, "Streams"),
            line("marked", other, trail = true),
            line("unmarked", other),
            line("mine", trail = true),
            Feature(type = FeatureType.POINT, name = "point", points = pts.take(1), color = 0, trail = true),
        )
        assertEquals(listOf("in folder", "marked", "mine"), Trails.features(listOf(trails, other), features).map { it.name })
    }

    /** A line wrongly taken for gone is lost to someone following it. */
    @Test
    fun onlyTrailsDeletedMovedOrNoLongerUsedAreGone() {
        fun at(lat: Double) = listOf(LatLon(lat, -84.0), LatLon(lat + 0.001, -84.0))
        val trails = FeatureLayer(id = "t", name = "Trails", color = 0, trails = true)
        val a = line("a", trails).copy(id = "a", points = at(1.0))
        val b = line("b", trail = true).copy(id = "b", points = at(2.0))
        val other = line("other").copy(id = "other", points = at(3.0))
        val before = MapFeatures(listOf(trails), listOf(a, b, other)).withDefaultLayer()
        fun gone(change: (MapFeatures) -> MapFeatures) = Trails.gone(before, change(before))
        assertEquals(listOf(a.points), gone { it.removeFeature("a") })
        assertEquals(listOf(a.points), gone { it.removeLayer("t") })
        assertEquals(listOf(a.points), gone { d -> d.withLayer("t") { it.copy(trails = false) } })
        assertEquals(listOf(b.points), gone { d -> d.withFeature("b") { it.copy(trail = false) } })
        val stay = listOf<(MapFeatures) -> MapFeatures>(
            { it.removeFeature("other") },
            { it.withVisible(setOf("a", "b"), false) },
            { d -> d.withLayer("t") { it.copy(visible = false, name = "Paths") } },
            { it.withShown("another map", false) },
            { d -> d.withFeature("a") { it.copy(points = it.points + LatLon(1.002, -84.0)) } }, // still being recorded
        )
        for (change in stay) assertEquals(emptyList<List<LatLon>>(), gone(change))
    }
}
