package org.geotrailmaps.ui.map

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.geotrailmaps.geo.PagePoint
import org.geotrailmaps.geo.normalizeDegrees
import org.geotrailmaps.ui.theme.MapStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pan/zoom state: view = page * scale + offset, in PDF points. The map can also be rotated
 * ([rotation], clockwise degrees about [pivot]) for compass mode or by a two-finger twist: drawing happens in the
 * unrotated "view" space inside a rotated canvas, and touches are converted back with
 * [screenToView].
 */
@Stable
class MapViewport(
    val pageWidth: Float,
    val pageHeight: Float,
    /**
     * Georeferenced maps: how far from the page's centre the view can go, in page points. The
     * background map shows beyond the page, so the view goes past its edges freely (to
     * follow you, navigate or draw off the map) and zooms out until it's this far each way.
     * Only the map's georeferencing sets a limit: it's fitted to the map, and far away (at
     * continent scale) it stops making sense. Null for maps without georeferencing: then at
     * least part of the page stays in view, so the map can't get lost.
     */
    val freeReach: Float? = null,
    /** The rotation that puts north up at a point of the page (see GeoReference.northUpTurn). */
    private val northUpTurn: (PagePoint) -> Float = { 0f },
    /** Georeferenced maps: the scale to allow zooming in to, however large an area the map covers. */
    private val closeScale: Float = 0f,
) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var size by mutableStateOf(IntSize.Zero)
        private set

    // Screen covered by the translucent top and bottom bars. Fitting and centring use the
    // visible area between them.
    // State, so drawing that depends on the pivot follows inset changes.
    private var insetTop by mutableFloatStateOf(0f)
    private var insetBottom by mutableFloatStateOf(0f)
    private val visibleHeight get() = (size.height - insetTop - insetBottom).coerceAtLeast(1f)

    /** True until the user moves the map, so the first layout of the bars can re-fit it. */
    private var fitted = true
    private var insetsSettled = false

    private val fitScale get() = min(size.width / pageWidth, visibleHeight / pageHeight)
    // Zooming well out is useful with the background map: it shows where the map sits.
    private val minScale get() = (fitScale * 0.125f).let { bounded ->
        freeReach?.let { min(bounded, size.width / (2 * it)) } ?: bounded
    }

    /** The scale past which the page is enlarged rather than drawn sharper: some PDFs then take minutes, or come out wrong. */
    val sharpScale: Float get() = max(fitScale * 64f, 16f)

    /** The most the map can zoom in with [p] in the middle. */
    private fun maxScaleAt(p: PagePoint): Float {
        // So far out in pixels, positions (floats) get too coarse to draw smoothly.
        val steady = MAX_PIXELS_OUT / maxOf(pageWidth, pageHeight, abs(p.x).toFloat(), abs(p.y).toFloat())
        return maxOf(fitScale * 64f, 16f, min(closeScale, steady))
    }

    /** Page to view coordinates (what the drawing code uses). */
    fun toScreen(p: PagePoint) = Offset(p.x.toFloat() * scale + offset.x, p.y.toFloat() * scale + offset.y)
    fun toPage(o: Offset) = PagePoint(((o.x - offset.x) / scale).toDouble(), ((o.y - offset.y) / scale).toDouble())

    var rotation by mutableFloatStateOf(0f)

    /** The [rotation] at which the map is north up in the middle of the view: 0 except far off the map. */
    var northUp by mutableFloatStateOf(0f)
        private set

    /** After the view moves: turns the map along with north, so it stays as far from north up as it was. */
    private fun keepNorth() {
        val turn = northUpTurn(center)
        if (turn == northUp) return
        // In compass mode it's turned to the heading instead.
        if (!headingUp) rotation = normalizeDegrees(rotation + turn - northUp)
        northUp = turn
    }

    /** Centre of the visible area; the map rotates about it. */
    val pivot: Offset get() = Offset(size.width / 2f, insetTop + visibleHeight / 2f)

    fun screenToView(o: Offset): Offset = rotateBy(o - pivot, -rotation) + pivot
    fun viewToScreen(o: Offset): Offset = rotateBy(o - pivot, rotation) + pivot

    /** The screen's bounding box in view coordinates (larger than the screen while rotated). */
    fun visibleViewBounds(): Rect {
        if (rotation == 0f) return Rect(0f, 0f, size.width.toFloat(), size.height.toFloat())
        val corners = listOf(Offset.Zero, Offset(size.width.toFloat(), 0f), Offset(0f, size.height.toFloat()), Offset(size.width.toFloat(), size.height.toFloat()))
            .map(::screenToView)
        return Rect(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
    }

    val center: PagePoint get() = toPage(pivot)

    /**
     * True while the map can turn by itself at any moment (compass mode). Framing ([fit],
     * [showRect], [reveal]) then leaves room for any angle, fitting the box's diagonal, so
     * what was framed stays in view as you turn.
     */
    var headingUp = false

    /** Turns back to north up, the short way round. */
    suspend fun turnNorthUp() {
        animate(normalizeDegrees(rotation - northUp), 0f) { v, _ -> rotation = normalizeDegrees(northUp + v) }
    }

    /** Turns the map [degrees] clockwise, keeping what's under screen point [focus] where it is. */
    fun turn(degrees: Float, focus: Offset = pivot) {
        val before = screenToView(focus)
        rotation = normalizeDegrees(rotation + degrees)
        // The page point drawn at [before] is now wanted where [focus] maps to.
        offset += screenToView(focus) - before
        fitted = false
    }

    /** Width and height on screen of a [w] x [h] box (page or view units) at the current rotation. */
    private fun turnedSize(w: Float, h: Float): Size {
        if (rotation == 0f) return Size(w, h)
        val r = Math.toRadians(rotation.toDouble())
        val c = abs(cos(r)).toFloat()
        val s = abs(sin(r)).toFloat()
        return Size(w * c + h * s, w * s + h * c)
    }

    /** The largest scale at which a [w] x [h] page-space box fits the visible area, as turned now. */
    private fun scaleToFit(w: Float, h: Float): Float {
        val t = if (headingUp) hypot(w, h).coerceAtLeast(0.01f).let { Size(it, it) }
        else turnedSize(w.coerceAtLeast(0.01f), h.coerceAtLeast(0.01f))
        return min(size.width / t.width, visibleHeight / t.height)
    }

    fun onSizeChanged(newSize: IntSize) {
        if (newSize.width == 0 || newSize.height == 0) return
        val keep = if (fitted || size == IntSize.Zero) null else center
        size = newSize
        if (keep == null) fit() else centerOn(keep)
    }

    /**
     * Called as the bars are measured. Re-fits only during the first layout; later changes
     * (e.g. switching to the Measure panel) leave the map where it is.
     */
    fun setInsets(top: Float = insetTop, bottom: Float = insetBottom, keepCenter: Boolean = false) {
        val keep = if (keepCenter && size != IntSize.Zero) center else null
        val oldPivot = pivot
        insetTop = top
        insetBottom = bottom
        // The map rotates about the pivot, which just moved: shift the offset so nothing on
        // screen moves (screen = R(view - pivot) + pivot).
        if (rotation != 0f) {
            val d = oldPivot - pivot
            offset += rotateBy(d, -rotation) - d
        }
        if (fitted && !insetsSettled && size != IntSize.Zero) fit() else keep?.let { centerOn(it, scale, userMove = false) }
        if (insetTop > 0 && insetBottom > 0) insetsSettled = true
    }

    /** Shows the whole page, as large as fits (turned or not), centred in the visible area. */
    fun fit() {
        val c = PagePoint(pageWidth / 2.0, pageHeight / 2.0)
        centerOn(c, userMove = false) // first, as going there can turn the map
        centerOn(c, scaleToFit(pageWidth, pageHeight), userMove = false)
        fitted = true
    }

    fun zoomBy(factor: Float, focus: Offset) {
        fitted = false
        val newScale = (scale * factor).coerceIn(minScale, max(maxScaleAt(center), scale))
        val f = newScale / scale
        offset = focus - (focus - offset) * f
        scale = newScale
    }

    fun panBy(delta: Offset) {
        fitted = false
        val reach = freeReach
        if (reach != null) {
            val o = offset + delta
            val p = pivot
            // The view's centre stays within reach of the page's centre, unless it was taken
            // further (to where you are): there it moves freely, rather than jump back.
            val c = center
            val slack = max(2 / scale, reach * 1e-6f) // for rounding, when held at the limit
            val further = abs(c.x - pageWidth / 2) > reach + slack || abs(c.y - pageHeight / 2) > reach + slack
            offset = if (further) o else Offset(
                o.x.coerceIn(p.x - (pageWidth / 2 + reach) * scale, p.x - (pageWidth / 2 - reach) * scale),
                o.y.coerceIn(p.y - (pageHeight / 2 + reach) * scale, p.y - (pageHeight / 2 - reach) * scale),
            )
            keepNorth()
            return
        }
        // Keep part of the page in the area between the bars, so the map can't get lost.
        val w = pageWidth * scale
        val h = pageHeight * scale
        val o = offset + delta
        offset = Offset(
            clampPan(o.x, w, 0f, size.width.toFloat()),
            clampPan(o.y, h, insetTop, size.height - insetBottom),
        )
    }

    /** Keeps at least [margin] of a page edge of length [extent] inside [lo]..[hi]. Never inverts. */
    private fun clampPan(pos: Float, extent: Float, lo: Float, hi: Float): Float {
        val margin = minOf(extent, (hi - lo).coerceAtLeast(0f)) * 0.15f + 1f
        val min = lo + margin - extent
        val max = hi - margin
        return if (min <= max) pos.coerceIn(min, max) else (min + max) / 2
    }

    fun centerOn(p: PagePoint, newScale: Float = scale, userMove: Boolean = true) {
        scale = newScale.coerceIn(minScale, maxScaleAt(p))
        offset = Offset(size.width / 2f - p.x.toFloat() * scale, insetTop + visibleHeight / 2f - p.y.toFloat() * scale)
        if (userMove) fitted = false
        keepNorth()
    }

    /** Centres on [p], zooming in to at least twice the whole-map scale. */
    fun showPoint(p: PagePoint) = centerOn(p, max(scale, fitScale * 2))

    /** Fits a page-space rectangle into the visible area, with some room around it. */
    fun showRect(minX: Float, minY: Float, maxX: Float, maxY: Float) {
        val c = PagePoint((minX + maxX) / 2.0, (minY + maxY) / 2.0)
        val w = maxX - minX
        val h = maxY - minY
        if (w < 0.01f && h < 0.01f) return showPoint(c)
        centerOn(c) // first, as going there can turn the map
        centerOn(c, scaleToFit(w, h) * 0.8f)
    }

    /**
     * Brings a page-space rectangle into the visible area, clear of its edges by a tenth of
     * the width and height, changing the view no more than that takes: zooms out if it's too
     * big (never in), then moves just far enough. Nothing happens if it's already there, or
     * if it's too big to show at all. On a turned map, what's kept clear is the rectangle's
     * upright bounding box on screen; with [headingUp], the circle round it, kept close enough
     * to the pivot that it stays clear at any angle.
     */
    fun reveal(minX: Float, minY: Float, maxX: Float, maxY: Float) {
        if (size == IntSize.Zero) return
        val fits = scaleToFit(maxX - minX, maxY - minY) * 0.8f
        // Too far apart to show even zoomed right out (somewhere far off the map): better left alone than centred on neither end.
        if (fits < minScale) return
        if (fits < scale) centerOn(center, fits)
        // The 0.8 above leaves at least this much room on each side.
        val padX = size.width * 0.1f
        val padY = visibleHeight * 0.1f
        if (headingUp) {
            // The map turns about the pivot, so the circle round the rectangle stays clear at
            // any angle only if it lies within the padded circle about the pivot: move it just
            // far enough towards the pivot (on screen, then as a shift of the unturned view).
            val c = viewToScreen(toScreen(PagePoint((minX + maxX) / 2.0, (minY + maxY) / 2.0)))
            val r = hypot(maxX - minX, maxY - minY) / 2 * scale
            val reach = (min(size.width.toFloat(), visibleHeight) * 0.4f - r).coerceAtLeast(0f)
            val away = c - pivot
            val d = away.getDistance()
            if (d > reach) {
                offset += rotateBy(away * ((reach - d) / d), -rotation)
                fitted = false
            }
            return
        }
        val corners = listOf(minX to minY, maxX to minY, minX to maxY, maxX to maxY)
            .map { (x, y) -> viewToScreen(toScreen(PagePoint(x.toDouble(), y.toDouble()))) }
        val dx = shiftInto(corners.minOf { it.x }, corners.maxOf { it.x }, padX, size.width - padX)
        val dy = shiftInto(corners.minOf { it.y }, corners.maxOf { it.y }, insetTop + padY, size.height - insetBottom - padY)
        if (dx != 0f || dy != 0f) {
            // A shift on screen, as a shift of the unturned view.
            offset += rotateBy(Offset(dx, dy), -rotation)
            fitted = false
        }
    }

    /** How far to move [a]..[b] so it lies within [lo]..[hi] (centred, if it's too long). */
    private fun shiftInto(a: Float, b: Float, lo: Float, hi: Float): Float = when {
        b - a > hi - lo -> (lo + hi) / 2 - (a + b) / 2
        a < lo -> lo - a
        b > hi -> hi - b
        else -> 0f
    }
}

fun rotateBy(v: Offset, degrees: Float): Offset {
    if (degrees == 0f) return v
    val r = Math.toRadians(degrees.toDouble())
    val c = cos(r).toFloat()
    val s = sin(r).toFloat()
    return Offset(v.x * c - v.y * s, v.x * s + v.y * c)
}

/**
 * A rendered part of the page, at [scale] pixels per point; [keyed] is the same image with
 * the paper removed, made once see-through is used.
 */
class RenderedRegion(val bitmap: Bitmap, val left: Float, val top: Float, val scale: Float, val keyed: Bitmap? = null) {
    fun withKeyed(keyed: Bitmap) = RenderedRegion(bitmap, left, top, scale, keyed)
}

/**
 * How far two fingers twist before the map turns: both this angle (as Mapbox's default) and
 * this many touch slops along the arc the fingers move (for fingers close together). A pinch
 * that passes its one slop first rules turning out, so a pinch with a little twist in it
 * never turns the map.
 */
private const val ROTATE_START_DEGREES = 15f
private const val ROTATE_START_SLOPS = 1.5f

/**
 * Where the pressed fingers are, on average. Unlike [calculateCentroid], it counts a finger that
 * has only just gone down (where a two-finger tap is, when neither finger moved before lifting).
 */
private fun PointerEvent.pressedCentroid(): Offset {
    val pressed = changes.filter { it.pressed }
    return pressed.fold(Offset.Zero) { sum, c -> sum + c.position } / pressed.size.coerceAtLeast(1).toFloat()
}

/** A map turned by hand to within this of north goes the rest of the way when the fingers lift. */
private const val SNAP_TO_NORTH_DEGREES = 7f

/** Floats hold positions this far out to within a pixel. */
private const val MAX_PIXELS_OUT = 8_000_000f

/** How near (dp) the second tap of a double tap is to the first (Android's double-tap slop). */
private const val DOUBLE_TAP_SLOP = 100

/** Double tap and drag: how far (dp) to drag to zoom in or out twofold. */
private const val QUICK_ZOOM_DOUBLING = 120

/**
 * Draws the PDF page (a low-res base image plus a sharp image of the visible area)
 * and handles pan, pinch zoom, two-finger turning, fling, tap, double tap (and drag) and two-finger tap.
 */
@Composable
fun MapView(
    viewport: MapViewport,
    base: RenderedRegion?,
    /** Sharper parts of the page over [base], in drawing order; read while drawing. */
    tiles: () -> List<RenderedRegion>,
    modifier: Modifier = Modifier,
    /** Off while tapping out points, so quick taps add them instead of zooming (and aren't delayed); double tap and drag too. */
    doubleTapZoom: Boolean = true,
    onTap: (Offset) -> Unit = {},
    /** Null turns long press off (while a tool takes taps). */
    onLongPress: ((Offset) -> Unit)? = null,
    onUserMove: () -> Unit = {},
    /** Two fingers twisting turn the map (see [ROTATE_START_DEGREES] for how that's told from a pinch). */
    rotateGestures: Boolean = false,
    /**
     * The map is following you (centred on you). Zooms (double tap, two-finger tap, double
     * tap and drag) are then about the middle of the screen, so you stay centred. A pinch or
     * twist that starts with no deliberate pan pins the middle until the fingers lift:
     * turning and zooming about it, no panning. With a deliberate pan first, following stops
     * (by [onUserMove]) and the gesture pans, turns and zooms freely.
     */
    following: Boolean = false,
    /** A twist started turning the map. */
    onUserRotate: () -> Unit = {},
    /** Pins that can be long-pressed and dragged; null if none can. */
    pinDrag: PinDrag? = null,
    /** Drawn under the PDF page (the background map). */
    underlay: DrawScope.() -> Unit = {},
    /** How much the underlay shows through the page's paper, 0..1 (see [RenderedRegion.keyed]). */
    seeThrough: Float = 0f,
    overlay: DrawScope.() -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    // Paper-free tiles replace what's under them, so the blurrier base doesn't show through.
    val replace = remember { Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.SRC } }
    val fade = remember { Paint() }
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val longPress = onLongPress != null
    val currentOnUserMove by rememberUpdatedState(onUserMove)
    val currentRotateGestures by rememberUpdatedState(rotateGestures)
    val currentFollowing by rememberUpdatedState(following)
    val currentOnUserRotate by rememberUpdatedState(onUserRotate)
    val currentDoubleTapZoom by rememberUpdatedState(doubleTapZoom)
    /** Zooms happen about [at], or about the middle of the screen while following, so you stay centred. */
    fun zoomFocus(at: Offset) = if (currentFollowing) viewport.pivot else at
    /**
     * A double tap and drag is zooming. Its drag cancels the second tap, which the tap detector
     * then reports as a tap at the first one: ignored, so the zoom doesn't also tap the map.
     */
    var quickZooming by remember { mutableStateOf(false) }
    val currentPinDrag by rememberUpdatedState(pinDrag)

    Canvas(
        modifier
            .onSizeChanged { viewport.onSizeChanged(it) }
            .pointerInput(viewport, doubleTapZoom, longPress) {
                // Callers get positions in view coordinates, whatever the rotation.
                detectTapGestures(
                    onTap = { if (!quickZooming) currentOnTap(viewport.screenToView(it)) },
                    onDoubleTap = if (doubleTapZoom) { pos -> viewport.zoomBy(2f, viewport.screenToView(zoomFocus(pos))) } else null,
                    onLongPress = if (longPress) { pos -> currentOnLongPress?.invoke(viewport.screenToView(pos)) } else null,
                )
            }
            .pointerInput(viewport) {
                val velocity = VelocityTracker()
                // A fling, or the snap back to north: stopped by the next touch.
                var settle: Job? = null
                // When and where the last quick one-finger tap ended, for double-tap-and-drag.
                var lastTapTime = -1L
                var lastTapAt = Offset.Zero
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // The event in which a second finger turned a would-be quick zoom into a
                    // two-finger gesture, carried into the loop below.
                    var handoff: PointerEvent? = null
                    // How far a would-be quick zoom moved, mostly sideways, before it became a pan.
                    var sideways: Offset? = null
                    quickZooming = false
                    settle?.cancel()
                    velocity.resetTracking()

                    // Double tap and drag: one finger zooms, down to zoom in, up to zoom out.
                    // Without a drag it's left to the double tap above (zoom in).
                    if (currentDoubleTapZoom && lastTapTime >= 0 && down.uptimeMillis - lastTapTime < viewConfiguration.doubleTapTimeoutMillis &&
                        (down.position - lastTapAt).getDistance() < DOUBLE_TAP_SLOP.dp.toPx()
                    ) {
                        lastTapTime = -1L
                        val focus = zoomFocus(down.position)
                        var dragging = false
                        var lastY = down.position.y
                        val perDoubling = QUICK_ZOOM_DOUBLING.dp.toPx()
                        do {
                            val event = awaitPointerEvent()
                            // Taken by something else (a pin being dragged), as below.
                            if (event.changes.any { it.isConsumed }) break
                            if (event.changes.count { it.pressed } > 1) {
                                // A second finger before the drag: a pinch, twist or two-finger
                                // tap after all, handled below (its down consumed, as there, so
                                // it isn't a tap). After the drag, the rest is ignored.
                                if (!dragging) {
                                    handoff = event
                                    event.changes.forEach { if (it.changedToDown()) it.consume() }
                                }
                                break
                            }
                            val c = event.changes.firstOrNull { it.id == down.id } ?: break
                            val moved = c.position - down.position
                            if (!dragging && moved.getDistance() > viewConfiguration.touchSlop) {
                                // Mostly sideways: a pan after all (as a tap then a quick swipe),
                                // handled below.
                                if (abs(moved.x) > abs(moved.y)) {
                                    sideways = moved
                                    break
                                }
                                dragging = true
                                quickZooming = true
                                lastY = c.position.y
                            }
                            if (dragging) {
                                viewport.zoomBy(2f.pow((c.position.y - lastY) / perDoubling), viewport.screenToView(focus))
                                lastY = c.position.y
                                // Consumed, so the double tap doesn't zoom in as well when it lifts.
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (handoff == null && sideways == null) return@awaitEachGesture
                    }

                    var moving = false
                    var reportedMove = false
                    var multiTouch = false
                    var maxFingers = handoff?.changes?.count { it.pressed } ?: 1
                    // Where each finger went down, and whether any has since moved past the touch
                    // slop (then it isn't a two-finger tap, even if the map didn't move).
                    val startAt = mutableMapOf(down.id to down.position)
                    handoff?.changes?.forEach { startAt.getOrPut(it.id) { it.position } }
                    var fingerMoved = false
                    var lastCentroid = handoff?.pressedCentroid() ?: down.position
                    var upTime = down.uptimeMillis
                    var totalPan = sideways ?: Offset.Zero
                    // Of [totalPan], what has moved the map.
                    var appliedPan = Offset.Zero
                    var totalZoom = 1f
                    var zooming = false
                    // Turning: decided once per gesture. A twist past both the angle and the slop
                    // before the pinch passes its own starts it (and zooming carries on alongside);
                    // a pinch first rules it out until every finger is up, so zooming never turns
                    // the map.
                    var rotating = false
                    var noRotating = !currentRotateGestures
                    var twistZoom = 1f
                    var twist = 0f
                    // While following, a pinch or twist that starts with no deliberate pan pins the
                    // middle of the screen (see [following]).
                    var pinned = false
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > maxFingers) {
                            maxFingers = fingers
                            // Consumed, so a two-finger tap (or any two-finger touch) isn't also a
                            // tap or long press on the map.
                            event.changes.forEach { if (it.changedToDown()) it.consume() }
                        }
                        if (fingers > 1) lastCentroid = event.pressedCentroid()
                        event.changes.forEach {
                            // Lifting counts too: a finger can pass the slop on its way up.
                            if ((it.position - startAt.getOrPut(it.id) { it.position }).getDistance() > viewConfiguration.touchSlop) fingerMoved = true
                        }
                        upTime = event.changes.maxOf { it.uptimeMillis }
                        val zoom = event.calculateZoom()
                        var pan = if (pinned) Offset.Zero else event.calculatePan()
                        val rotationChange = if (noRotating) 0f else event.calculateRotation()
                        if (event.changes.size > 1) multiTouch = true
                        totalPan += pan
                        // Under the pan that stops following (below), so not a deliberate one.
                        fun pinIfFollowing() {
                            if (currentFollowing && totalPan.getDistance() <= viewConfiguration.touchSlop * 3) {
                                pinned = true
                                pan = Offset.Zero
                                // Following had you in the middle when the gesture began: undo the
                                // drift panned so far, so you're there for the pinch or twist.
                                viewport.panBy(rotateBy(-appliedPan, -viewport.rotation))
                                appliedPan = Offset.Zero
                            }
                        }
                        if (!rotating && !noRotating && fingers > 1) {
                            twistZoom *= zoom
                            twist += rotationChange
                            val radius = event.calculateCentroidSize(useCurrent = false)
                            when {
                                abs(twist) > ROTATE_START_DEGREES &&
                                    Math.toRadians(abs(twist).toDouble()) * radius > viewConfiguration.touchSlop * ROTATE_START_SLOPS -> {
                                    rotating = true
                                    pinIfFollowing()
                                    moving = true
                                    currentOnUserRotate()
                                }
                                abs(1 - twistZoom) * radius > viewConfiguration.touchSlop -> noRotating = true
                            }
                        }
                        // A pinch pins the middle while following even if a small drift has already
                        // started the map moving.
                        if (!zooming) {
                            totalZoom *= zoom
                            if (abs(1 - totalZoom) * event.calculateCentroidSize(useCurrent = false) > viewConfiguration.touchSlop) {
                                zooming = true
                                moving = true
                                pinIfFollowing()
                            }
                        }
                        if (!moving && totalPan.getDistance() > viewConfiguration.touchSlop) moving = true
                        // Only a real pan counts as moving away (zooming or turning keeps following on).
                        if (moving && !reportedMove && totalPan.getDistance() > viewConfiguration.touchSlop * 3) {
                            reportedMove = true
                            currentOnUserMove()
                        }
                        if (moving) {
                            // The twist so far is slop, as with panning: turning starts from here.
                            val focus = if (pinned) viewport.pivot else event.calculateCentroid(useCurrent = false)
                            if (rotating && rotationChange != 0f) viewport.turn(rotationChange, focus)
                            if (zoom != 1f) viewport.zoomBy(zoom, viewport.screenToView(focus))
                            viewport.panBy(rotateBy(pan, -viewport.rotation))
                            appliedPan += pan
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                        event.changes.singleOrNull()?.let { velocity.addPosition(it.uptimeMillis, it.position) }
                    } while (event.changes.any { it.pressed })

                    val quick = upTime - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
                    if (!moving && maxFingers == 1 && quick) {
                        lastTapTime = upTime
                        lastTapAt = down.position
                    } else {
                        lastTapTime = -1L
                    }
                    when {
                        // Two-finger tap: zoom out.
                        !moving && !fingerMoved && maxFingers == 2 && quick ->
                            viewport.zoomBy(0.5f, viewport.screenToView(zoomFocus(lastCentroid)))
                        // Turned by hand to near north: the rest of the way (never in compass
                        // mode, which a twist has ended).
                        rotating && viewport.rotation != viewport.northUp && abs(normalizeDegrees(viewport.rotation - viewport.northUp)) < SNAP_TO_NORTH_DEGREES ->
                            settle = scope.launch { viewport.turnNorthUp() }
                        moving && !multiTouch -> {
                            val v = velocity.calculateVelocity()
                            settle = scope.launch {
                                var last = Offset.Zero
                                AnimationState(Offset.VectorConverter, Offset.Zero, Offset(v.x, v.y))
                                    .animateDecay(exponentialDecay(frictionMultiplier = 1.5f)) {
                                        viewport.panBy(rotateBy(value - last, -viewport.rotation))
                                        last = value
                                    }
                            }
                        }
                    }
                }
            }
            // Last, so it sees each event first: once a pin is lifted, it takes the gesture
            // from panning and tapping.
            .pointerInput(viewport, pinDrag != null) {
                if (currentPinDrag == null) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val drag = currentPinDrag ?: return@awaitEachGesture
                    val pin = drag.hit(viewport.screenToView(down.position)) ?: return@awaitEachGesture
                    // Held still for a long press, with one finger: anything else is the map's.
                    val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed || event.changes.size > 1 || change.isConsumed) return@withTimeoutOrNull false
                            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull false
                        }
                        @Suppress("UNREACHABLE_CODE")
                        false
                    }
                    if (held != null) return@awaitEachGesture
                    val from = viewport.screenToView(down.position)
                    drag.onStart(pin, from)
                    var moved = false
                    // Ended without a drop (the tool closed under the finger, say): nothing moves.
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            event.changes.forEach { it.consume() }
                            if (change == null) {
                                drag.onCancel()
                                break
                            }
                            val at = viewport.screenToView(change.position)
                            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                            if (!change.pressed) {
                                // Let go where it was picked up: nothing moved.
                                if (moved) drag.onDrop(pin, at) else drag.onCancel()
                                break
                            }
                            drag.onMove(pin, at)
                        }
                    } catch (e: CancellationException) {
                        drag.onCancel()
                        throw e
                    }
                }
            },
    ) {
        drawRect(MapStyle.background)
        rotate(viewport.rotation, viewport.pivot) {
        underlay()
        drawIntoCanvas { canvas ->
            val c = canvas.nativeCanvas
            val regions = listOfNotNull(base) + tiles()
            fun draw(region: RenderedRegion, bitmap: Bitmap, p: Paint) {
                val topLeft = viewport.toScreen(PagePoint(region.left.toDouble(), region.top.toDouble()))
                val k = viewport.scale / region.scale
                c.drawBitmap(bitmap, null, RectF(topLeft.x, topLeft.y, topLeft.x + bitmap.width * k, topLeft.y + bitmap.height * k), p)
            }
            if (seeThrough <= 0f) {
                for (r in regions) draw(r, r.bitmap, paint)
            } else {
                // The paper-free page, then the plain page faded on top: together that's the
                // mix [seeThrough] asks for. Each is composited as one layer, because the base
                // and tiles overlap and would otherwise show through each other.
                val topLeft = viewport.toScreen(PagePoint(0.0, 0.0))
                val page = RectF(topLeft.x, topLeft.y, topLeft.x + viewport.pageWidth * viewport.scale, topLeft.y + viewport.pageHeight * viewport.scale)
                c.saveLayer(page, null)
                // Until its paper-free copy is ready, the base shows as it is: better than no map.
                for (r in regions) (r.keyed ?: r.bitmap.takeIf { r === base })?.let { draw(r, it, if (r === base) paint else replace) }
                c.restore()
                if (seeThrough < 1f) {
                    fade.alpha = ((1f - seeThrough) * 255).roundToInt()
                    c.saveLayer(page, fade)
                    for (r in regions) draw(r, r.bitmap, paint)
                    c.restore()
                }
            }
        }
        if (base != null) {
            // Thin edge so the page stands out from the background map.
            drawRect(
                MapStyle.pageOutline,
                topLeft = viewport.toScreen(PagePoint(0.0, 0.0)),
                size = Size(viewport.pageWidth * viewport.scale, viewport.pageHeight * viewport.scale),
                style = Stroke(1f * density),
            )
        }
        overlay()
        }
    }
}

/**
 * Pins that can be moved: long-press one and drag it. [hit] says which pin is at a place (in view
 * coordinates, like taps), if any. Then [onStart], [onMove] as it's dragged, and [onDrop] where
 * it's let go (or [onCancel]).
 */
class PinDrag(
    val hit: (Offset) -> Int?,
    /** The pin lifted, and where the finger is (view coordinates). */
    val onStart: (Int, Offset) -> Unit,
    val onMove: (Int, Offset) -> Unit,
    val onDrop: (Int, Offset) -> Unit,
    val onCancel: () -> Unit,
)
