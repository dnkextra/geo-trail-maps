package org.geotrailmaps.ui.map

import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureLayer
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.data.LayerKind
import org.geotrailmaps.data.TrackData
import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSheetRulesTest {
    private val pts = listOf(LatLon(44.0, -64.0), LatLon(44.001, -64.0))
    private val tracks = FeatureLayer(name = "Recorded tracks", color = 0, kind = LayerKind.TRACKS)
    private val imported = FeatureLayer(name = "File", color = 0)
    private fun f(type: FeatureType, layer: FeatureLayer?, timed: Boolean = false) = Feature(
        type = type, name = "f", points = if (type == FeatureType.POINT) pts.take(1) else pts, color = 0, layerId = layer?.id ?: FeatureLayer.DEFAULT_ID,
        track = if (timed) TrackData(listOf(1L, 2L), listOf(null, null)) else null,
    )

    @Test
    fun onlyLinesWithTimesAreTracks() {
        assertTrue(f(FeatureType.LINE, tracks, timed = true).isTrack)
        assertTrue(f(FeatureType.LINE, imported, timed = true).isTrack)
        // Being in Recorded tracks doesn't make a line a track: its times do.
        assertFalse(f(FeatureType.LINE, tracks).isTrack)
        // From a layer shown on all maps, so listed in Tracks & features: not tracks.
        assertFalse(f(FeatureType.LINE, imported).isTrack)
        assertFalse(f(FeatureType.POINT, tracks).isTrack)
        assertFalse(f(FeatureType.AREA, imported).isTrack)
    }

    @Test
    fun theTrackBeingRecordedCantBeContinued() {
        val t = f(FeatureType.LINE, tracks, timed = true)
        assertTrue(canContinue(t, null))
        assertFalse(canContinue(t, t.id))
        // Another track is active: offered, and confirmed before that one stops.
        assertTrue(canContinue(t, "other"))
        assertFalse(canContinue(f(FeatureType.POINT, tracks), null))
    }
}
