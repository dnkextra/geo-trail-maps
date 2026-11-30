package org.geotrailmaps.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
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
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.TrailRoute
import org.geotrailmaps.live.LiveNow
import org.geotrailmaps.live.LiveRoute
import org.geotrailmaps.live.LiveStatus
import org.geotrailmaps.live.RouteLine
import org.geotrailmaps.live.RoutePart
import org.geotrailmaps.live.Where
import org.geotrailmaps.live.LiveProgress
import org.geotrailmaps.live.parts
import org.geotrailmaps.track.TrackRecorder
import org.geotrailmaps.ui.theme.MapStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------- making routes

fun TrailRoute.toLiveRoute() = LiveRoute(parts(), stops)

/** A line or track in its own shape (so with any gaps), in the direction it was made. */
fun Feature.toLiveRoute(): LiveRoute {
    val route = LiveRoute(segments.filter { it.size >= 2 }.map { RoutePart(it, onTrail = true) }, emptyList())
    return route.copy(stops = listOf(0.0, route.line.length))
}

/**
 * Saves a copy of [route] as a line. Like the Live Route, it isn't kept with one map, so it goes
 * in a global layer, "Saved routes". Completes with whether it was written.
 */
fun saveAsLine(library: MapLibrary, route: LiveRoute): Pair<Feature, Deferred<Boolean>> {
    val layer = library.global.value.layers.find { it.name == SAVED_ROUTES }
        ?: FeatureLayer(name = SAVED_ROUTES, color = MapStyle.lineColor.toArgb())
    val line = Feature(
        type = FeatureType.LINE,
        name = "Route " + SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date()),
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

/** The first Stop is where the route starts, so the others are numbered from 1. */
fun stopName(i: Int, count: Int) = when {
    i == 0 -> "Start"
    i == count - 1 -> "Stop $i, the end"
    else -> "Stop $i"
}

// ---------------------------------------------------------------- planning

/** Navigate: the route through the tapped Stops, to start as a Live Route. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanPanel(
    fromMe: Boolean,
    /** Stops tapped, without the start when that's [fromMe]. */
    stops: Int,
    /** Null while it's found, or there's nothing to find. */
    route: TrailRoute?,
    /** The map has no trails to use. */
    noTrails: Boolean,
    /** What a route from you is waiting for, if anything. */
    waitingFor: String?,
    /** Only where to go is chosen: the next tap is where to start. */
    needsStart: Boolean,
    units: Units,
    onFromMe: (Boolean) -> Unit,
    onAddTrails: () -> Unit,
    onUndo: () -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
) {
    // Scrolls if it's too tall, with large text or in landscape.
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                FilterChip(
                    selected = fromMe,
                    onClick = { onFromMe(!fromMe) },
                    label = { Text("From me", maxLines = 1) },
                    leadingIcon = if (fromMe) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
                )
            }
            IconButton(onClick = onUndo, enabled = stops > 0) { Icon(Icons.AutoMirrored.Filled.Undo, "Remove last point") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close navigate") }
        }
        val enough = stops + (if (fromMe) 1 else 0) >= 2
        val (result, isHint) = when {
            needsStart || stops == 0 && !fromMe -> "Tap where to start" to true
            stops == 0 || !fromMe && stops == 1 -> "Tap where to go" to true
            waitingFor != null -> waitingFor to true
            !enough || route == null -> "Finding the route…" to true
            else -> routeText(route, units) to false
        }
        PanelResult(result, isHint) {
            if (noTrails) TextButton(onClick = onAddTrails) { Text("Add trails") }
            Button(onClick = onStart, enabled = !isHint) { Text("Start") }
        }
    }
}

/** Find way back: a path to the Live Route, seen before it's used. */
@Composable
fun WayBackPanel(
    stops: Int,
    /** A place to rejoin was chosen, rather than where the route was left. */
    rejoinChosen: Boolean,
    route: TrailRoute?,
    units: Units,
    onUndo: () -> Unit,
    onUse: () -> Unit,
    onClose: () -> Unit,
) {
    // Scrolls if it's too tall, with large text or in landscape.
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Find way back", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "Tap the route to rejoin there, or tap elsewhere to add a stop",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = onUndo, enabled = stops > 0 || rejoinChosen) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close without using this path") }
        }
        PanelResult(if (route == null) "Finding the way…" else routeText(route, units), isHint = route == null) {
            Button(onClick = onUse, enabled = route != null) { Text("Use path") }
        }
    }
}

@Composable
private fun PanelResult(text: String, isHint: Boolean, buttons: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ResultText(text, isHint, Modifier.weight(1f))
        buttons()
    }
}

/** How long [route] is, and how much of it isn't on a trail, if any. */
fun routeText(route: TrailRoute, units: Units): String = Formats.distance(route.length, units) + when {
    route.offTrail < 1 -> " along trails"
    route.length - route.offTrail < 1 -> ", all off trail"
    else -> " · " + Formats.distance(route.offTrail, units) + " off trail"
}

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
    onOpenTrack: () -> Unit,
) {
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
        // Without the padding, icon and the gap after it, and the other half or Pause.
        val room = with(LocalDensity.current) { ((if (track != null) maxWidth / 2 else maxWidth - 52.dp) - 52.dp).toPx() }
        val short = listOfNotNull(status.label, trackLabel.takeIf { track != null }).any { measurer.measure(it, labelStyle).size.width > room } ||
            listOfNotNull(status.value(units), trackValue).any { measurer.measure(it, valueStyle).size.width > room }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            val (back, front) = liveColors(status)
            StatusHalf(
                Icons.Filled.Navigation, front, status.label,
                status.number(units)?.takeIf { short } ?: status.value(units),
                !short, "Open live route", onOpenRoute, Modifier.weight(1f).background(back), front,
            )
            if (track == null) {
                // As in the recording bar. With both, there's only room for it in the details.
                Box(Modifier.fillMaxHeight().background(back).padding(end = 4.dp), contentAlignment = Alignment.Center) {
                    IconButton(onClick = onPauseResume) {
                        Icon(
                            if (status.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            if (status.paused) "Resume route" else "Pause route",
                            tint = front,
                        )
                    }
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

/** The Live Route's details and controls. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LiveRouteSheet(
    live: LiveNow,
    status: LiveStatus,
    units: Units,
    /** The Alerts along the route, with how far along it each is; null until they're worked out. */
    alerts: List<Pair<FeatureAlert, Double>>?,
    alertsOn: Boolean,
    includeWayBack: Boolean,
    autoReroute: Boolean,
    /** Why a way back can't be found from here; null if it can. */
    noWayBack: String?,
    onPauseResume: () -> Unit,
    onFindWayBack: () -> Unit,
    onRemoveWayBack: () -> Unit,
    onTurnAlert: (FeatureAlert, Boolean) -> Unit,
    onEditAlert: (FeatureAlert) -> Unit,
    onAllAlerts: () -> Unit,
    onIncludeWayBack: (Boolean) -> Unit,
    onAutoReroute: (Boolean) -> Unit,
    onMute: (Boolean) -> Unit,
    onMuteGpsLost: (Boolean) -> Unit,
    onSave: () -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    val progress = live.progress
    val route = live.route
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Live Route", style = MaterialTheme.typography.titleLarge)
            val (back, front) = liveColors(status)
            Surface(color = back, contentColor = front, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("${status.label} · ${status.value(units)}", style = MaterialTheme.typography.titleMedium)
                    val length = Formats.distance(route.line.length, units)
                    Text(
                        if (live.paused) "It won't buzz, and your progress won't change until you resume." else when (progress.where) {
                            Where.BEFORE -> "$length in all" + if (live.muted) "" else ". It won't buzz until you reach it."
                            Where.ON -> "$length in all"
                            // With the way back included, what's left is above.
                            else -> if (includeWayBack) "The route is $length in all"
                            else "${Formats.distance(progress.remaining(route), units)} of $length left from where you left it"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            OutlinedButton(onClick = onPauseResume, modifier = Modifier.fillMaxWidth()) { Text(if (live.paused) "Resume" else "Pause") }
            if (!live.paused && (progress.where == Where.OFF || progress.where == Where.WAY_BACK)) {
                Button(onClick = onFindWayBack, enabled = noWayBack == null, modifier = Modifier.fillMaxWidth()) {
                    Text(if (progress.wayBack == null) "Find way back" else "Find different way back")
                }
                if (noWayBack != null) Text(noWayBack, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (progress.wayBack != null) {
                OutlinedButton(onClick = onRemoveWayBack, modifier = Modifier.fillMaxWidth()) { Text("Remove way back") }
            }
            Column {
                val order = if (progress.direction > 0) route.stops.indices else route.stops.indices.reversed()
                for (i in order) {
                    val done = i in progress.stopsDone
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(12.dp).background(if (done) MapStyle.stopDone else MapStyle.stopAhead, CircleShape))
                        Text(stopName(i, route.stops.size), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        val note = if (done) "Passed" else placeNote(route.stops[i], progress, units)
                        Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Alerts along the route", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = onAllAlerts) { Text("All alerts") }
                }
                val hint = when {
                    alerts == null -> null
                    alerts.isEmpty() -> "None. To add one, tap a feature on the map."
                    !alertsOn -> "All alerts are off. To turn them on, open All alerts."
                    else -> null
                }
                if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for ((a, along) in alerts.orEmpty()) key(a.feature.id) {
                    AlertItem(a, units, onTurnAlert, onEditAlert, ListItemDefaults.colors(containerColor = Color.Transparent), placeNote(along, progress, units))
                }
            }
            SheetSwitch("Include the way back in distance left", "Also the way to the route, before you reach it. ~ means it's a guess, as there's no path for part of it.", includeWayBack, onIncludeWayBack)
            SheetSwitch(
                "Reroute automatically",
                if (autoReroute && live.noReroute) "Waiting, as you removed a way back. It starts again once you're back on the route, or choose a way back."
                else "If you leave the route, finds a way to your next stop along trails while you're looking at the map.",
                autoReroute, onAutoReroute,
            )
            SheetSwitch("Mute this route", "No buzzes or sounds for the route. Alerts for places still work.", live.muted, onMute)
            if (!live.muted) SheetSwitch("Mute GPS lost for this route", "Leaving the route still buzzes.", live.gpsLostMuted, onMuteGpsLost)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSave) { Text("Save as line") }
                OutlinedButton(onClick = onStop, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text("Stop navigating")
                }
            }
        }
    }
}

/** How far it is to a place [along] the route, if it's still ahead. */
private fun placeNote(along: Double, progress: LiveProgress, units: Units): String {
    val ahead = (along - progress.along) * progress.direction
    return when {
        progress.where == Where.BEFORE -> Formats.distance(along, units) + " along"
        // Getting back to the route comes first.
        ahead > 0 -> Formats.distance(ahead, units) + if (progress.where == Where.ON) " to go" else " further along"
        else -> ""
    }
}

@Composable
private fun SheetSwitch(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Always asked, before or after arriving. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StopNavigatingDialog(onSaveAndStop: () -> Unit, onStop: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stop navigating?") },
        text = { Text("The route and your progress along it are removed. You can save the route as a line first.") },
        // Wraps onto more lines with large fonts.
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = onSaveAndStop) { Text("Save as line and stop") }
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
        title = { Text("Replace the live route?") },
        text = { Text("You already have a live route. Starting this one removes it and your progress along it.") },
        confirmButton = { TextButton(onClick = onReplace) { Text("Replace") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------- drawing

/** Part of a route in page units, for fast drawing. */
class DrawnPart(val shape: FeatureGeometry.Shape, val onTrail: Boolean)

/** A Live Route to draw: the parts walked, and those that aren't. */
class DrawnRoute(val walked: List<DrawnPart>, val ahead: List<DrawnPart>)

private fun drawnPart(points: List<LatLon>, onTrail: Boolean, geo: GeoReference) = DrawnPart(MapLines.shape(points.map(geo::toPage)), onTrail)

fun drawnParts(parts: List<RoutePart>, geo: GeoReference) = parts.filter { it.points.size >= 2 }.map { drawnPart(it.points, it.onTrail, geo) }

/** [live]'s route, split where walked and unwalked parts meet. */
fun drawnRoute(live: LiveNow, geo: GeoReference): DrawnRoute {
    val walked = ArrayList<DrawnPart>()
    val ahead = ArrayList<DrawnPart>()
    val lines = live.route.parts.map { RouteLine(it.points) }
    val starts = lines.runningFold(0.0) { sum, line -> sum + line.length }
    live.route.parts.forEachIndexed { i, part ->
        val line = lines[i]
        val start = starts[i]
        // Where walking starts and stops within this part; whether it's walked alternates between them.
        val cuts = (listOf(0.0, line.length) + live.progress.walked.flatMap { listOf(it.from - start, it.to - start) })
            .filter { it in 0.0..line.length }.distinct().sorted()
        for ((from, to) in cuts.zipWithNext()) {
            if (to - from < 0.5) continue
            val middle = start + (from + to) / 2
            val into = if (live.progress.walked.any { middle in it.from..it.to }) walked else ahead
            into += drawnPart(line.part(from, to), part.onTrail, geo)
        }
    }
    return DrawnRoute(walked, ahead)
}

/** The part of a route already walked, drawn under the track being recorded. */
fun DrawScope.drawWalked(parts: List<DrawnPart>, viewport: MapViewport) =
    drawRouteParts(parts, MapStyle.navigationLine.copy(alpha = 0.35f), casing = false, viewport)

/** Off-trail parts are dashed. */
fun DrawScope.drawRouteParts(parts: List<DrawnPart>, color: Color, casing: Boolean, viewport: MapViewport) {
    val bounds = viewport.visibleViewBounds()
    val paths = parts.mapNotNull { part -> screenPath(part.shape, viewport, bounds, close = false)?.let { it to part.onTrail } }
    if (casing) for ((path, _) in paths) {
        drawPath(path, casingFor(color), style = Stroke(MapStyle.lineWidth.toPx() * 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    for ((path, onTrail) in paths) {
        val dashes = if (onTrail) null else PathEffect.dashPathEffect(floatArrayOf(10 * density, 8 * density))
        drawPath(path, color, style = Stroke(MapStyle.lineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashes))
    }
}

/** A route's Stops, numbered as [stopName] does; its start is a ring (null if it isn't known yet). [done] ones are grey. */
fun DrawScope.drawStops(stops: List<LatLon?>, done: Set<Int>, proj: MapProjection, viewport: MapViewport) {
    stops.forEachIndexed { i, p ->
        val c = proj.toScreen(p ?: return@forEachIndexed)
        val color = if (i in done) MapStyle.stopDone else MapStyle.stopAhead
        if (i == 0) {
            drawCircle(Color.White, 8f * density, c)
            drawCircle(color, 6f * density, c, style = Stroke(3f * density))
        } else {
            drawCircle(Color.White, 12f * density, c)
            drawCircle(color, 10f * density, c)
            rotate(-viewport.rotation, c) { drawStopNumber("$i", c) }
        }
    }
}

private val numberPaint by lazy {
    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        color = android.graphics.Color.WHITE
        isFakeBoldText = true
    }
}

private fun DrawScope.drawStopNumber(text: String, center: Offset) {
    numberPaint.textSize = 12f * density
    val fm = numberPaint.fontMetrics
    drawContext.canvas.nativeCanvas.drawText(text, center.x, center.y - (fm.ascent + fm.descent) / 2, numberPaint)
}

/** The end of a way back, where it joins the route. */
fun DrawScope.drawRejoin(p: LatLon, proj: MapProjection) {
    val c = proj.toScreen(p)
    drawCircle(Color.White, 10f * density, c)
    drawCircle(MapStyle.wayBack, 7f * density, c, style = Stroke(4f * density))
}
