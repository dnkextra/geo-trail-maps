package org.geotrailmaps.ui.map

import androidx.compose.ui.geometry.Offset
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.data.TrackData
import org.geotrailmaps.geo.GeoReference
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.PagePoint
import org.junit.Assert.assertEquals
import org.junit.Test

class HitTestTest {
    private val corners = listOf(PagePoint(0.0, 0.0), PagePoint(1000.0, 0.0), PagePoint(1000.0, 1000.0), PagePoint(0.0, 1000.0))
    private val geo = GeoReference(
        listOf(LatLon(10.1, -84.0), LatLon(10.1, -83.9), LatLon(10.0, -83.9), LatLon(10.0, -84.0)).zip(corners), corners, null,
    )
    private val viewport = MapViewport(1000f, 1000f) // scale 1, no offset: page points are pixels

    private fun feature(id: String, type: FeatureType, vararg at: Pair<Int, Int>, segmentStarts: List<Int>? = null) = Feature(
        id = id, type = type, name = id, points = at.map { (x, y) -> geo.toLatLon(PagePoint(x.toDouble(), y.toDouble())) }, color = 0,
        track = segmentStarts?.let { s -> TrackData(at.map { null }, at.map { null }, segmentStarts = s) },
    )
    private fun square(id: String, from: Int, to: Int) = feature(id, FeatureType.AREA, from to from, to to from, to to to, from to to)

    /** What a tap at ([x], [y]) finds, whatever order [features] are in. Lines are within reach at 18, pins at 24. */
    private fun assertHit(expected: String?, x: Int, y: Int, vararg features: Feature) {
        for (list in listOf(features.toList(), features.reversed())) {
            assertEquals(expected, hitTest(list, Offset(x.toFloat(), y.toFloat()), FeatureGeometry(geo), viewport, density = 1f, pinHeightPx = 30f)?.id)
        }
    }

    private val big = square("big", 100, 900)
    private val small = square("small", 400, 600)
    private val line = feature("line", FeatureType.LINE, 200 to 300, 800 to 300)

    @Test fun aLineInsideAnAreaCanBeTapped() {
        assertHit("line", 500, 310, big, line)
        assertHit("big", 500, 330, big, line)
    }

    @Test fun theSmallestAreaAroundTheTap() {
        assertHit("small", 500, 500, big, small)
        assertHit("small", 500, 410, big, small) // by its outline
        assertHit("big", 300, 500, big, small)
        assertHit(null, 50, 50, big, small)
    }

    @Test fun theNearestLineOrOutline() {
        val near = feature("near", FeatureType.LINE, 200 to 312, 800 to 312)
        assertHit("line", 500, 302, line, near)
        assertHit("near", 500, 311, line, near)
        assertHit("line", 105, 300, big, line.copy(points = feature("", FeatureType.LINE, 107 to 200, 107 to 400).points))
    }

    @Test fun ofTwoTheSameTheLater() {
        for (f in listOf(line, small)) {
            val hit = hitTest(listOf(f.copy(id = "under"), f), Offset(500f, if (f === line) 300f else 500f), FeatureGeometry(geo), viewport, 1f, 30f)
            assertEquals(f.id, hit?.id)
        }
    }

    @Test fun pinsFirst() {
        val pin = feature("pin", FeatureType.POINT, 500 to 320)
        assertHit("pin", 500, 301, big, line, pin)
    }

    @Test fun gapsInATrackAreNotPartOfIt() {
        val track = feature("track", FeatureType.LINE, 100 to 700, 300 to 700, 700 to 700, 900 to 700, segmentStarts = listOf(2))
        assertHit("track", 200, 705, track)
        assertHit(null, 500, 705, track)
        assertHit("big", 500, 705, track, big)
        // One with a single point so far has no line to tap.
        assertHit(null, 200, 700, feature("one", FeatureType.LINE, 200 to 700))
    }
}
