package org.geotrailmaps.ui.map

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.GeoReference
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.PagePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapViewportTest {
    /** A 1000 x 1000 page on a 1000 x 1000 screen: scale 1 shows all of it. */
    private fun viewport() = MapViewport(1000f, 1000f).apply { onSizeChanged(IntSize(1000, 1000)) }

    /** On screen, the map's rotation included. */
    private fun MapViewport.shows(x: Float, y: Float): Boolean {
        val s = viewToScreen(toScreen(PagePoint(x.toDouble(), y.toDouble())))
        return s.x in 0f..size.width.toFloat() && s.y in 0f..size.height.toFloat()
    }

    @Test
    fun revealLeavesTheViewAloneWhenTheRectIsAlreadyVisible() {
        val v = viewport()
        v.centerOn(PagePoint(500.0, 500.0), 2f)
        val offset = v.offset
        v.reveal(400f, 400f, 600f, 600f)
        assertEquals(2f, v.scale, 0f)
        assertEquals(offset, v.offset)
    }

    @Test
    fun revealNeverZoomsIn() {
        val v = viewport()
        v.reveal(490f, 490f, 510f, 510f) // tiny, and already in view
        assertEquals(1f, v.scale, 0f)
        assertEquals(Offset.Zero, v.offset)
    }

    @Test
    fun revealMovesWithoutZoomingWhenTheRectFitsAtThisScale() {
        val v = viewport()
        v.centerOn(PagePoint(200.0, 200.0), 4f) // shows 75..325
        v.reveal(350f, 150f, 450f, 250f)
        assertEquals(4f, v.scale, 0f)
        assertTrue(v.shows(350f, 150f) && v.shows(450f, 250f))
    }

    @Test
    fun revealLeavesTheViewAloneWhenTheRectCannotFitAtTheSmallestScale() {
        val v = viewport()
        v.reveal(0f, 400f, 10000f, 600f) // needs 0.08; the smallest scale is 0.125
        assertEquals(1f, v.scale, 0f)
        assertEquals(Offset.Zero, v.offset)
    }

    @Test
    fun revealZoomsOutJustEnoughForARectThatDoesNotFit() {
        val v = viewport()
        v.centerOn(PagePoint(200.0, 200.0), 4f)
        v.reveal(100f, 100f, 600f, 900f)
        assertEquals(1f, v.scale, 1e-4f) // 800 high in 1000, with the 0.8 margin
        assertTrue(v.shows(100f, 100f) && v.shows(600f, 900f))
    }

    @Test
    fun aBoundedViewKeepsPartOfThePageInView() {
        val v = viewport()
        v.panBy(Offset(-5000f, 0f))
        assertTrue(v.toScreen(PagePoint(1000.0, 500.0)).x > 0f)
    }

    @Test
    fun aFreeViewGoesAsFarAsItsReach() {
        val v = MapViewport(1000f, 1000f, freeReach = 50_000f).apply { onSizeChanged(IntSize(1000, 1000)) }
        v.panBy(Offset(-5000f, 0f))
        assertEquals(5500.0, v.center.x, 0.5)
        v.panBy(Offset(-1_000_000f, 0f))
        assertEquals(50_500.0, v.center.x, 0.5)
    }

    /** Beyond its reach (where the locate button can take it), dragging moves the view by the drag, not back to the map. */
    @Test
    fun beyondItsReachAFreeViewStillPansFreely() {
        val v = MapViewport(1000f, 1000f, freeReach = 50_000f).apply { onSizeChanged(IntSize(1000, 1000)) }
        v.centerOn(PagePoint(200_000.0, 100_000.0))
        v.panBy(Offset(-100f, 50f))
        assertEquals(200_100.0, v.center.x, 0.5)
        assertEquals(99_950.0, v.center.y, 0.5)
    }

    @Test
    fun aFreeViewZoomsOutToShowItsReach() {
        val v = MapViewport(1000f, 1000f, freeReach = 50_000f).apply { onSizeChanged(IntSize(1000, 1000)) }
        v.zoomBy(0.0001f, Offset(500f, 500f))
        assertEquals(0.01f, v.scale, 1e-6f) // 100,000 points across 1000 pixels
    }

    /** However large its area, a map zooms in to the same ground distance, unless too far out to draw steadily. */
    @Test
    fun largeMapsZoomInAsFarAsSmallOnes() {
        val v = MapViewport(6700f, 4200f, freeReach = 250_000f, closeScale = 300f).apply { onSizeChanged(IntSize(1080, 2200)) }
        v.centerOn(PagePoint(3000.0, 2000.0))
        v.zoomBy(1e6f, v.pivot)
        assertEquals(300f, v.scale, 0f)
        assertEquals(3000.0, v.center.x, 0.01)
        // The page's own tiles stop short of that: the PDF renderer can take minutes over them.
        assertEquals(6, PageTiles(6700f, 4200f).level(v, 0.4f))
        v.centerOn(PagePoint(-1_000_000.0, 0.0))
        assertEquals(16f, v.scale, 0f)
        // Small maps already went closer.
        val small = MapViewport(100f, 100f, closeScale = 2f).apply { onSizeChanged(IntSize(1000, 1000)) }
        small.zoomBy(1e6f, small.pivot)
        assertEquals(640f, small.scale, 0f)
    }

    @Test
    fun turningKeepsWhatIsUnderTheFocusInPlace() {
        val v = viewport()
        v.centerOn(PagePoint(500.0, 500.0), 2f)
        val focus = Offset(700f, 300f)
        val under = v.toPage(v.screenToView(focus))
        v.turn(30f, focus)
        assertEquals(30f, v.rotation, 1e-4f)
        val after = v.toPage(v.screenToView(focus))
        assertEquals(under.x, after.x, 1e-3)
        assertEquals(under.y, after.y, 1e-3)
    }

    @Test
    fun turningWrapsAroundToMinus180To180() {
        val v = viewport()
        v.turn(170f)
        v.turn(20f)
        assertEquals(-170f, v.rotation, 1e-4f)
    }

    @Test
    fun fitShowsTheWholeTurnedPage() {
        val v = viewport()
        v.turn(45f)
        v.fit()
        // The corners touch the screen's edges: just inside them shows.
        assertTrue(v.shows(1f, 1f) && v.shows(999f, 1f) && v.shows(1f, 999f) && v.shows(999f, 999f))
        assertEquals(1f / Math.sqrt(2.0).toFloat(), v.scale, 1e-3f) // the diagonal fits across
    }

    @Test
    fun showRectFitsTheTurnedRect() {
        val v = viewport()
        v.turn(90f)
        v.showRect(100f, 450f, 900f, 550f) // wide, so tall once turned a quarter
        assertTrue(v.shows(100f, 450f) && v.shows(900f, 550f))
        assertEquals(1f, v.scale, 1e-3f) // 800 tall in 1000, with the 0.8 margin
    }

    @Test
    fun revealMovesAlongTheScreenOnATurnedMap() {
        val v = viewport()
        v.centerOn(PagePoint(200.0, 200.0), 4f)
        v.turn(60f)
        v.reveal(350f, 150f, 450f, 250f)
        assertEquals(4f, v.scale, 0f)
        assertTrue(v.shows(350f, 150f) && v.shows(450f, 250f) && v.shows(350f, 250f) && v.shows(450f, 150f))
    }

    @Test
    fun revealLeavesATurnedViewAloneWhenTheRectIsAlreadyVisible() {
        val v = viewport()
        v.centerOn(PagePoint(500.0, 500.0), 2f)
        v.turn(-30f)
        val offset = v.offset
        v.reveal(450f, 450f, 550f, 550f)
        assertEquals(offset, v.offset)
    }

    @Test
    fun headingUpFramingStaysInViewAtAnyAngle() {
        val v = viewport()
        v.headingUp = true
        v.showRect(100f, 450f, 900f, 550f)
        for (angle in listOf(0f, 30f, 45f, 90f, 135f)) {
            v.turn(angle - v.rotation)
            assertTrue("at $angle", v.shows(100f, 450f) && v.shows(900f, 550f) && v.shows(100f, 550f) && v.shows(900f, 450f))
        }
    }

    @Test
    fun headingUpRevealLeavesRoomToTurn() {
        val v = viewport()
        v.centerOn(PagePoint(200.0, 200.0), 4f)
        v.headingUp = true
        v.reveal(350f, 150f, 450f, 250f)
        for (angle in listOf(0f, 45f, 90f, 180f)) {
            v.turn(angle - v.rotation)
            assertTrue("at $angle", v.shows(350f, 150f) && v.shows(450f, 250f) && v.shows(350f, 250f) && v.shows(450f, 150f))
        }
    }

    @Test
    fun headingUpRevealNearTheLongEdgeStaysInViewWhenTurned() {
        // Wider than tall: a box clear of the right edge would swing off the bottom on a quarter turn.
        val v = MapViewport(1000f, 1000f).apply { onSizeChanged(IntSize(1000, 600)) }
        v.centerOn(PagePoint(500.0, 500.0), 1f)
        v.headingUp = true
        v.reveal(820f, 480f, 870f, 530f)
        for (angle in listOf(0f, 90f, 180f, 270f)) {
            v.turn(angle - v.rotation)
            assertTrue("at $angle", v.shows(820f, 480f) && v.shows(870f, 530f) && v.shows(820f, 530f) && v.shows(870f, 480f))
        }
    }

    /** Far away a map's projection leans; the view turns so north is up there, and back again on the map. */
    @Test
    fun northStaysUpFarFromTheMap() {
        // Costa Rica.
        val corners = listOf(LatLon(10.4, -84.1) to PagePoint(0.0, 0.0), LatLon(10.4, -84.0) to PagePoint(1000.0, 0.0), LatLon(10.3, -84.0) to PagePoint(1000.0, 1000.0), LatLon(10.3, -84.1) to PagePoint(0.0, 1000.0))
        val geo = GeoReference(corners, corners.map { it.second }, null)
        val v = MapViewport(1000f, 1000f, freeReach = 150_000f, northUpTurn = geo::northUpTurn).apply { onSizeChanged(IntSize(1000, 1500)) }
        val fitted = v.scale
        fun north(at: LatLon) = screenAngle(MapProjection(geo, v), v, at, Geodesy.destination(at, 0.0, 50.0))

        v.centerOn(geo.toPage(LatLon(10.0, -83.5)))
        assertEquals(0f, v.rotation, 0f)
        for (at in listOf(LatLon(-32.8, 117.0), LatLon(-33.9, 151.2), LatLon(47.0, 8.0))) {
            v.centerOn(geo.toPage(at))
            assertEquals("$at", -90f, north(at), 1.5f)
        }
        // Turned by hand, it keeps that angle to north.
        v.turn(30f)
        v.fit()
        assertEquals(30f, v.rotation, 0.01f)
        v.turn(-30f)
        v.centerOn(geo.toPage(LatLon(-32.8, 117.0)))
        v.fit()
        assertEquals(0f, v.rotation, 0.01f)
        assertEquals(fitted, v.scale, 0.001f)
    }

    /** A map of a whole country leans on the page itself, by more towards its sides: it's left as printed. */
    @Test
    fun aWideMapDoesNotTurnOnItsOwnPage() {
        // A cone's fan, as Albers and Lambert maps are: north leans up to 18 degrees either way.
        fun at(lat: Double, lon: Double): PagePoint {
            val r = (100 - lat) * 20
            val a = Math.toRadians((lon + 96) * 0.6)
            return PagePoint(1000 + r * kotlin.math.sin(a), r * kotlin.math.cos(a) - 900)
        }
        val points = listOf(50.0 to -126.0, 50.0 to -96.0, 50.0 to -66.0, 25.0 to -66.0, 25.0 to -96.0, 25.0 to -126.0).map { (lat, lon) -> LatLon(lat, lon) to at(lat, lon) }
        val page = listOf(PagePoint(300.0, 100.0), PagePoint(1700.0, 100.0), PagePoint(1700.0, 600.0), PagePoint(300.0, 600.0))
        val geo = GeoReference(points, page, null)
        for (x in 300..1700 step 100) for (y in 100..600 step 100) assertEquals("$x $y", 0f, geo.northUpTurn(PagePoint(x.toDouble(), y.toDouble())), 0f)
    }

    /** A view across the date line gets the tiles on both sides, nearest the centre first. */
    @Test
    fun tilesAcrossTheDateLine() {
        val corners = listOf(LatLon(-16.5, 179.5) to PagePoint(0.0, 0.0), LatLon(-16.5, -179.5) to PagePoint(1000.0, 0.0),
            LatLon(-17.5, -179.5) to PagePoint(1000.0, 1000.0), LatLon(-17.5, 179.5) to PagePoint(0.0, 1000.0))
        val tiles = visibleTiles(MapProjection(GeoReference(corners, corners.map { it.second }, null), viewport()), viewport(), 1f)
        val n = 1 shl tiles.first().z
        val columns = tiles.map { it.x }.toSet()
        assertTrue("$columns of $n", 0 in columns && n - 1 in columns && columns.size < n / 2)
        assertTrue(tiles.take(2).all { it.x == 0 || it.x == n - 1 })
    }
}
