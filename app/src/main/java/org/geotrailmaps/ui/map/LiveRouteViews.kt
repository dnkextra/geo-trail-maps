package org.geotrailmaps.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureLayer
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.data.TrackData
import org.geotrailmaps.data.Units
import org.geotrailmaps.geo.GeoReference
import org.geotrailmaps.live.LiveNow
import org.geotrailmaps.live.LiveRoute
import org.geotrailmaps.live.LiveStatus
import org.geotrailmaps.live.RoutePart
import org.geotrailmaps.live.RoutePlan
import org.geotrailmaps.live.RouteStop
import org.geotrailmaps.track.TrackRecorder
import org.geotrailmaps.ui.theme.MapStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------- making routes

/** Navigate on a line or track: a Stop at each end, and the way between in its own shape. */
fun Feature.toRoutePlan(reversed: Boolean = false): RoutePlan = RoutePlan.along(segments, reversed)

/** What a route is called until it's given a name. */
fun defaultRouteName() = "Route " + SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date())

/**
 * Saves a copy of [route] as a line called [name], before or after Start. Like a Live Route, it
 * isn't kept with one map, so it goes in a global layer, "Saved routes". Completes with whether it was written.
 */
fun saveAsLine(library: MapLibrary, route: LiveRoute, name: String): Pair<Feature, Deferred<Boolean>> {
    val layer = library.global.value.layers.find { it.name == SAVED_ROUTES }
        ?: FeatureLayer(name = SAVED_ROUTES, color = MapStyle.lineColor.toArgb())
    val line = Feature(
        type = FeatureType.LINE,
        name = name,
        points = route.line.points,
        color = layer.color,
        layerId = layer.id,
        // Only for where segments start: without times, it's still a line.
        track = route.line.segmentStarts.takeIf { it.isNotEmpty() }?.let { starts ->
            val none = List(route.line.points.size) { null }
            TrackData(times = none, elevations = none, segmentStarts = starts.sorted())
        },
    )
    return line to library.updateGlobal { d ->
        d.copy(layers = if (d.layers.any { it.id == layer.id }) d.layers else d.layers + layer, features = d.features + line)
    }
}

private const val SAVED_ROUTES = "Saved routes"


// ---------------------------------------------------------------- before Start: the navigation panel


// ---------------------------------------------------------------- while navigating

/**
 * The Live Route's status and, while a track records or is paused, the track's beside it.
 * Each half opens its details. When a half is too narrow for its text, both show only their
 * main number, without an icon.
 */
@Composable
fun LiveStatusRow(
    status: LiveStatus,
    /** Null when there's no track. */
    track: TrackRecorder.State?,
    units: Units,
    onOpenRoute: () -> Unit,
    onPauseResume: () -> Unit,
    onStop: () -> Unit,
    onOpenTrack: () -> Unit,
) {
    val arrived = status.label == LiveStatus.ARRIVED
    val recording = track?.status == TrackRecorder.Status.RECORDING
    val now by produceState(System.currentTimeMillis(), recording) {
        while (recording) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val trackLabel = if (recording) "Recording" else "Paused"
    val trackValue = track?.let { Formats.distance(it.distance, units) + " · " + Formats.duration(it.elapsedMillis(now)) }
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium
    val valueStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Without the padding, icon and the gap after it, and the other half or the buttons.
        val buttons = if (arrived) 52.dp else 100.dp
        val room = with(LocalDensity.current) { ((if (track != null) maxWidth / 2 else maxWidth - buttons) - 52.dp).toPx() }
        val short = listOfNotNull(status.label, trackLabel.takeIf { track != null }).any { measurer.measure(it, labelStyle).size.width > room } ||
            listOfNotNull(status.value(units), trackValue).any { measurer.measure(it, valueStyle).size.width > room }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            val (back, front) = liveColors(status)
            StatusHalf(
                Icons.Filled.Navigation, front, status.label,
                status.number(units)?.takeIf { short } ?: status.value(units),
                !short, "Open navigation", onOpenRoute, Modifier.weight(1f).background(back), front,
            )
            if (track == null) {
                // As in the recording bar. With both, there's only room for them in the details.
                Row(Modifier.fillMaxHeight().background(back).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Arrived: nothing to pause.
                    if (!arrived) IconButton(onClick = onPauseResume) {
                        Icon(
                            if (status.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            if (status.paused) "Resume route" else "Pause route",
                            tint = front,
                        )
                    }
                    IconButton(onClick = onStop) { Icon(Icons.Filled.Stop, "Stop navigating", tint = front) }
                }
            } else {
                StatusHalf(
                    Icons.Filled.FiberManualRecord, if (recording) MapStyle.recordingTrack else MaterialTheme.colorScheme.outline, trackLabel,
                    if (short) Formats.distance(track.distance, units) else trackValue.orEmpty(),
                    !short, "Open track", onOpenTrack, Modifier.weight(1f), MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun StatusHalf(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    showIcon: Boolean,
    onClickLabel: String,
    onClick: () -> Unit,
    modifier: Modifier,
    color: Color,
) {
    Row(
        modifier.fillMaxHeight().heightIn(min = 56.dp)
            .clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showIcon) Icon(icon, null, Modifier.size(20.dp), tint = iconTint)
        Column {
            // Not a live region: that would announce the distance and time too, as they change.
            Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** With the bars hidden, a small chip keeps the Live Route's status visible. */
@Composable
fun LiveChip(status: LiveStatus, units: Units) {
    val (back, front) = liveColors(status)
    Surface(shape = MaterialTheme.shapes.small, color = back) {
        Text(
            "${status.label} · ${status.value(units)}",
            style = MaterialTheme.typography.labelMedium,
            color = front,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** Background and text: orange when off the route, and grey when paused. */
@Composable
private fun liveColors(status: LiveStatus): Pair<Color, Color> = when {
    status.paused -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurface
    !status.off -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    isSystemInDarkTheme() -> MapStyle.offRouteDark to MapStyle.offRouteLight
    else -> MapStyle.offRouteLight to MapStyle.offRouteText
}

/** Always asked, before or after arriving. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StopNavigatingDialog(onSaveAndStop: () -> Unit, onStop: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stop navigating?") },
        text = { Text("The route, your progress along it and its recent events are removed. You can save the route as a line first.") },
        // Wraps onto more lines with large fonts.
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = onSaveAndStop) { Text("Save and stop") }
                TextButton(onClick = onStop) { Text("Stop") }
            }
        },
    )
}

/** Starting a route while there's a Live Route. */
@Composable
fun ReplaceLiveRouteDialog(onReplace: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Replace the route you're navigating?") },
        text = { Text("Starting this one removes it, your progress along it and its recent events.") },
        confirmButton = { TextButton(onClick = onReplace) { Text("Replace") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------- drawing

/** Part of a route in page units, for fast drawing. */
class DrawnPart(val shape: FeatureGeometry.Shape, val onTrail: Boolean)

fun drawnParts(parts: List<RoutePart>, geo: GeoReference) = parts.filter { it.points.size >= 2 }.map { DrawnPart(MapLines.shape(it.points.map(geo::toPage)), it.onTrail) }

/** What's left of [live]'s route: like a satnav, it's only drawn ahead. */
fun drawnRoute(live: LiveNow, geo: GeoReference): List<DrawnPart> =
    if (live.arrived) emptyList() else drawnParts(live.route.partsFrom(live.progress.along), geo)

/** Off-trail parts are dashed; all of it if [dashed] (a route as it would be). */
fun DrawScope.drawRouteParts(parts: List<DrawnPart>, color: Color, casing: Boolean, viewport: MapViewport, dashed: Boolean = false) {
    val bounds = viewport.visibleViewBounds()
    val paths = parts.mapNotNull { part -> screenPath(part.shape, viewport, bounds, close = false)?.let { it to part.onTrail } }
    if (casing) for ((path, _) in paths) {
        drawPath(path, casingFor(color), style = Stroke(MapStyle.lineWidth.toPx() * 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    for ((path, onTrail) in paths) {
        val dashes = if (onTrail && !dashed) null else PathEffect.dashPathEffect(floatArrayOf(10 * density, 8 * density))
        drawPath(path, color, style = Stroke(MapStyle.lineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashes))
    }
}

/**
 * A route's Stops, each a pin like a Point's (a teardrop) in its colour, with its number (its
 * place in the order) where a Point has its dot. Those before [next] have been reached: smaller
 * and grey. The last has a flag. [highlight]: a Stop being moved (by letter), drawn bigger.
 */
fun DrawScope.drawStops(stops: List<RouteStop>, next: Int, proj: MapProjection, viewport: MapViewport, highlight: String? = null) {
    stops.forEachIndexed { i, s ->
        val tip = proj.toScreen(s.at)
        val done = i < next
        val big = s.letter == highlight
        val r = (if (done) 8f else if (big) 14f else 11.5f) * density
        val height = (if (done) 22f else if (big) 36f else 30f) * density
        val head = tip - Offset(0f, height - r)
        val color = if (done) MapStyle.stopDone else stopColor(s.letter)
        rotate(-viewport.rotation, tip) {
            if (big) drawCircle(color.copy(alpha = 0.25f), r * 1.9f, head)
            val path = teardrop(tip, head, r)
            drawCircle(Color.Black.copy(alpha = 0.35f), 2f * density, tip)
            // White casing with a thin dark rim, as on a Point's pin.
            drawPath(path, Color.Black.copy(alpha = 0.3f), style = Stroke(5f * density, join = StrokeJoin.Round))
            drawPath(path, Color.White, style = Stroke(4f * density, join = StrokeJoin.Round))
            drawPath(path, color)
            drawCircle(Color.White, r * 0.7f, head)
            val number = "${i + 1}"
            drawStopNumber(number, head, color, (if (done) 8.5f else if (big) 12.5f else 11f) * (if (number.length > 1) 0.85f else 1f))
            if (i == stops.lastIndex && !done) drawFlag(head + Offset(r * 0.6f, -r * 0.6f))
        }
    }
}

/** The end's small flag. */
private fun DrawScope.drawFlag(at: Offset) {
    val h = 12f * density
    drawLine(Color.Black, at, at - Offset(0f, h), 2f * density)
    val flag = androidx.compose.ui.graphics.Path().apply {
        moveTo(at.x, at.y - h)
        lineTo(at.x + h * 0.7f, at.y - h * 0.75f)
        lineTo(at.x, at.y - h * 0.5f)
        close()
    }
    drawPath(flag, Color.Black)
}

/** The Stop whose pin is at [pos] on screen, if any (the nearest, within a finger's reach). */
fun stopAt(stops: List<RouteStop>, pos: Offset, proj: MapProjection, density: Float, rotation: Float): Int? =
    // Pins are drawn upright on screen, so in view space their head turns with the map.
    stops.indices.map { it to (proj.toScreen(stops[it].at) + rotateBy(Offset(0f, -18f * density), -rotation) - pos).getDistance() }
        .filter { it.second <= 28f * density }.minByOrNull { it.second }?.first

private val numberPaint by lazy {
    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    }
}

private fun DrawScope.drawStopNumber(text: String, center: Offset, color: Color, size: Float = 12f) {
    numberPaint.textSize = size * density
    numberPaint.color = color.toArgb()
    val fm = numberPaint.fontMetrics
    drawContext.canvas.nativeCanvas.drawText(text, center.x, center.y - (fm.ascent + fm.descent) / 2, numberPaint)
}
