package org.geotrailmaps.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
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
import org.geotrailmaps.live.RecentEvent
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

/** Navigate: the route through the tapped Stops, to start as a Live Route. Find route: the same, to save or navigate. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanPanel(
    /** Opened with Find route. */
    finding: Boolean,
    /** It starts at a place tapped on the map, not where you are. */
    startOnMap: Boolean,
    /** Stops tapped, without the start. */
    stops: Int,
    /** Null while it's found, or there's nothing to find. */
    route: TrailRoute?,
    /** The map has no trails to use. */
    noTrails: Boolean,
    /** What a route from you is waiting for, if anything. */
    waitingFor: String?,
    /** The next tap is where to start. */
    needsStart: Boolean,
    canUndo: Boolean,
    units: Units,
    onStartOnMap: (Boolean) -> Unit,
    onAddTrails: () -> Unit,
    onUndo: () -> Unit,
    onSave: () -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
) {
    // Scrolls if it's too tall, with large text or in landscape.
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Start from", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Their own height, so the panel fits with the label; they're wide enough to tap.
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("My position" to false, "On the map" to true).forEachIndexed { i, (label, onMap) ->
                            SegmentedButton(
                                selected = startOnMap == onMap,
                                onClick = { onStartOnMap(onMap) },
                                shape = SegmentedButtonDefaults.itemShape(i, 2),
                                // The fill shows which is chosen: there's no room for a tick too.
                                icon = {},
                                label = { Text(label, maxLines = 2, textAlign = TextAlign.Center) },
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo last tap") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, if (finding) "Close find route" else "Close navigate") }
        }
        val (result, isHint) = when {
            needsStart -> "Tap where to start" to true
            stops == 0 -> "Tap where to go" to true
            waitingFor != null -> waitingFor to true
            route == null -> "Finding the route…" to true
            else -> routeText(route, units) to false
        }
        PanelResult(result, isHint) {
            val compact = if (finding) PaddingValues(horizontal = 12.dp) else ButtonDefaults.ContentPadding
            // As in Measure, there's nothing worth saving without trails.
            if (noTrails) TextButton(onClick = onAddTrails, contentPadding = compact) { Text("Add trails") }
            else if (finding) OutlinedButton(onClick = onSave, enabled = !isHint, contentPadding = compact) { Text("Save line") }
            Button(onClick = onStart, enabled = !isHint, contentPadding = compact) { Text(if (finding) "Navigate" else "Start") }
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
                !short, "Open navigation", onOpenRoute, Modifier.weight(1f).background(back), front,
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
    /** What has happened on this route, newest first. */
    recent: List<RecentEvent>,
    /** Why a way back can't be found from here; null if it can. */
    noWayBack: String?,
    onPauseResume: () -> Unit,
    onFindWayBack: () -> Unit,
    onRemoveWayBack: () -> Unit,
    onShow: (RecentEvent) -> Unit,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Navigation", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onSave) { Text("Save as line") }
            }
            val (back, front) = liveColors(status)
            Surface(color = back, contentColor = front, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("${status.label} · ${status.value(units)}", style = MaterialTheme.typography.titleMedium)
                    val length = Formats.distance(route.line.length, units)
                    Text(
                        if (live.paused) "It won't buzz, and your progress won't change until you resume." else when (progress.where) {
                            Where.BEFORE -> "$length in all" + if (live.muted) "" else ". It won't buzz until you reach it."
                            Where.ON -> "$length in all"
                            // What's left, above, includes the way back.
                            else -> "The route is $length in all"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            // Each pair shares a line, or with large fonts has one each.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPauseResume, modifier = Modifier.weight(1f)) {
                    ButtonIcon(if (live.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause)
                    Text(if (live.paused) "Resume" else "Pause")
                }
                OutlinedButton(
                    onClick = onStop,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f),
                ) {
                    ButtonIcon(Icons.Filled.Stop)
                    Text("Stop")
                }
            }
            val canFind = !live.paused && (progress.where == Where.OFF || progress.where == Where.WAY_BACK)
            val before = progress.where == Where.BEFORE
            if (canFind || progress.wayBack != null || live.noReroute) Column {
                if (progress.wayBack == null) {
                    if (canFind) Button(onClick = onFindWayBack, enabled = noWayBack == null, modifier = Modifier.fillMaxWidth()) { Text("Find way back") }
                } else {
                    Text(if (before) "Way to the route" else "Way back", style = MaterialTheme.typography.titleSmall)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canFind) OutlinedButton(
                            onClick = onFindWayBack,
                            enabled = noWayBack == null,
                            modifier = Modifier.weight(1f).semantics { contentDescription = "Find different way back" },
                        ) { Text("Find different") }
                        OutlinedButton(
                            onClick = onRemoveWayBack,
                            modifier = Modifier.weight(1f).semantics { contentDescription = if (before) "Remove way to the route" else "Remove way back" },
                        ) { Text("Remove") }
                    }
                }
                val notes = listOfNotNull(
                    noWayBack.takeIf { canFind },
                    (if (before) "You removed the way to the route, so another won't be found."
                    else "You removed the way back, so another won't be found automatically until you've been back on the route.").takeIf { live.noReroute },
                )
                for (note in notes) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                var showAll by remember { mutableStateOf(false) }
                Text("Recent", style = MaterialTheme.typography.titleSmall)
                if (recent.isEmpty()) {
                    Text(
                        "Leaving the route, getting back on it and so on are listed here.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (e in if (showAll) recent else recent.take(RECENT_SHOWN)) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .then(if (e.at != null) Modifier.clickable(onClickLabel = "Show on the map") { onShow(e) } else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(e.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(eventAge(e), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (e.at != null) Icon(Icons.Filled.Place, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!showAll && recent.size > RECENT_SHOWN) TextButton(onClick = { showAll = true }) { Text("Show all ${recent.size}") }
            }
            Column {
                SheetSwitch("Mute this route", "No buzzes or sounds for the route. Proximity alerts still buzz.", live.muted, onMute)
                if (!live.muted) SheetSwitch("Mute GPS lost for this route", "Leaving the route still buzzes.", live.gpsLostMuted, onMuteGpsLost)
            }
        }
    }
}

/** How many events are listed before "Show all". */
private const val RECENT_SHOWN = 3

@Composable
private fun ButtonIcon(icon: ImageVector) {
    Icon(icon, null, Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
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
        text = { Text("The route, your progress along it and its recent events are removed. You can save the route as a line first.") },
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
        title = { Text("Replace the route you're navigating?") },
        text = { Text("Starting this one removes it, your progress along it and its recent events.") },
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
