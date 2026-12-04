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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import org.geotrailmaps.live.Follow
import org.geotrailmaps.live.LiveNow
import org.geotrailmaps.live.LiveRoute
import org.geotrailmaps.live.LiveStatus
import org.geotrailmaps.live.RecentEvent
import org.geotrailmaps.live.RoutePart
import org.geotrailmaps.track.TrackRecorder
import org.geotrailmaps.ui.theme.MapStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------- making routes

/** A line or track in its own shape (so with any gaps), in the direction it was made, with its ends as Stops. */
fun Feature.toLiveRoute(reversed: Boolean = false): LiveRoute {
    val parts = segments.filter { it.size >= 2 }.map { RoutePart(it, onTrail = true) }
    val way = if (reversed) parts.reversed().map { it.copy(points = it.points.reversed()) } else parts
    val route = LiveRoute(way, emptyList(), emptyList(), Follow.SHAPE)
    return route.copy(stops = listOf(route.line.pointAt(0.0), route.line.pointAt(route.line.length)), stopsAlong = listOf(0.0, route.line.length))
}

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

/** Stops are numbered from 1, as on the map. */
fun stopName(i: Int, count: Int) = if (i == count - 1 && count > 1) "Stop ${i + 1}, the end" else "Stop ${i + 1}"

// ---------------------------------------------------------------- before Start: the navigation panel

/**
 * Navigate (and Find route): the route through the tapped Stops, to save as a line or start as
 * a Live Route. It goes from where you are, or from the first Stop; along trails, or straight.
 */
@Composable
fun NavigationPanel(
    /** It starts where you are, not at the first Stop. */
    fromMe: Boolean,
    alongTrails: Boolean,
    /** Stops tapped, and where Find route goes. */
    stops: Int,
    /** Opened with Find route: Stops tapped go before where it goes. */
    finding: Boolean,
    /** There's an edit to the Stops to undo. */
    canUndo: Boolean,
    /** What the next tap does while a Stop is picked to be moved, if one is. */
    moving: String?,
    /** Null while it's found, or there's nothing to find. */
    route: TrailRoute?,
    /** Along trails, but the map has none to use. */
    noTrails: Boolean,
    /** What a route from you is waiting for, if anything. */
    waitingFor: String?,
    units: Units,
    onFromMe: (Boolean) -> Unit,
    onAlongTrails: (Boolean) -> Unit,
    onAddTrails: () -> Unit,
    onUndo: () -> Unit,
    onSave: () -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
) {
    // Scrolls if it's too tall, with large text or in landscape.
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = fromMe,
                    onClick = { onFromMe(!fromMe) },
                    label = { Text("From me") },
                    leadingIcon = { Icon(Icons.Filled.MyLocation, null, Modifier.size(FilterChipDefaults.IconSize)) },
                )
                FilterChip(selected = alongTrails, onClick = { onAlongTrails(!alongTrails) }, label = { Text("Trails") })
                if (alongTrails && noTrails) AssistChip(onClick = onAddTrails, label = { Text("Add trails") })
            }
            IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close navigation panel") }
        }
        val (result, isHint) = when {
            moving != null -> moving to true
            stops == 0 -> (if (fromMe) "Tap where to go" else "Tap where to start") to true
            !fromMe && stops == 1 -> (if (finding) "Tap where to start" else "Tap where to go") to true
            waitingFor != null -> waitingFor to true
            route == null -> "Finding the route…" to true
            !alongTrails -> Formats.distance(route.length, units) + " in straight lines" to false
            else -> routeText(route, units) to false
        }
        PanelResult(result, isHint) {
            val compact = PaddingValues(horizontal = 12.dp)
            OutlinedButton(onClick = onSave, enabled = !isHint, contentPadding = compact) { Text("Save") }
            Button(onClick = onStart, enabled = !isHint, contentPadding = compact) { Text("Start") }
        }
    }
}

/** Navigate on a Line or Track: which way to go along it, then Start. It goes from where you are, like any Live Route. */
@Composable
fun LineNavigationPanel(name: String, length: Double, reversed: Boolean, units: Units, onReverse: () -> Unit, onStart: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f)) {
                FilterChip(selected = reversed, onClick = onReverse, label = { Text("Reverse") })
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close navigation panel") }
        }
        val from = if (reversed) "from its end" else "from its start"
        PanelResult("${Formats.distance(length, units)} along ${name.ifBlank { "the line" }}, $from", isHint = false) {
            Button(onClick = onStart, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Start") }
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

/** The Live Route's details and controls. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LiveRouteSheet(
    live: LiveNow,
    status: LiveStatus,
    units: Units,
    /** What has happened on this route, newest first. */
    recent: List<RecentEvent>,
    onPauseResume: () -> Unit,
    /** Removing the last Stop left asks to stop navigating instead. */
    onRemoveStop: (Int) -> Unit,
    /** Puts back the last Stop removed; null if it can't be. */
    onUndoRemove: (() -> Unit)?,
    onMoveStop: (Int, Int) -> Unit,
    /** Null where there's no map to show it on. */
    onShow: ((RecentEvent) -> Unit)?,
    onMute: (Boolean) -> Unit,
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
                TextButton(onClick = onSave) { Text("Save") }
            }
            val (back, front) = liveColors(status)
            Surface(color = back, contentColor = front, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("${status.label} · ${status.value(units)}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            live.arrived -> "Stop navigating, or add stops by starting a new route."
                            live.paused -> "It won't buzz, and your progress won't change until you resume."
                            status.off -> "Finding a new way from where you are."
                            else -> "If you leave the route, a new way to the next stop is found, with three buzzes. Reaching a stop gives two, and arriving gives one long one."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            // Each pair shares a line, or with large fonts has one each.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!live.arrived) OutlinedButton(onClick = onPauseResume, modifier = Modifier.weight(1f)) {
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
            Column {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Stops", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (onUndoRemove != null) TextButton(onClick = onUndoRemove) {
                        ButtonIcon(Icons.AutoMirrored.Filled.Undo)
                        Text("Undo remove")
                    }
                }
                // A Line or Track keeps its shape, so its Stops can only be removed.
                val reorder = route.follow != Follow.SHAPE
                val count = route.stops.size
                for (i in route.stops.indices) {
                    val done = i < progress.next
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(stopColor(i, count, progress.next, endsAtLast = true), CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stopName(i, count), style = MaterialTheme.typography.bodyLarge)
                            val note = when {
                                done -> "Reached"
                                i == progress.next -> "Next"
                                else -> null
                            }
                            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!done) {
                            if (reorder) {
                                IconButton(onClick = { onMoveStop(i, -1) }, enabled = i > progress.next) { Icon(Icons.Filled.KeyboardArrowUp, "Move ${stopName(i, count)} earlier") }
                                IconButton(onClick = { onMoveStop(i, 1) }, enabled = i < count - 1) { Icon(Icons.Filled.KeyboardArrowDown, "Move ${stopName(i, count)} later") }
                            }
                            IconButton(onClick = { onRemoveStop(i) }) { Icon(Icons.Filled.Close, "Remove ${stopName(i, count)}") }
                        }
                    }
                }
                Text(
                    "Skipped a stop? It's still the next one until you remove it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column {
                var showAll by remember { mutableStateOf(false) }
                Text("Recent", style = MaterialTheme.typography.titleSmall)
                if (recent.isEmpty()) {
                    Text(
                        "New ways, stops reached and so on are listed here.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (e in if (showAll) recent else recent.take(RECENT_SHOWN)) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .then(if (e.at != null && onShow != null) Modifier.clickable(onClickLabel = "Show on the map") { onShow(e) } else Modifier),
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
            SheetSwitch("Mute this route", "No buzzes or sounds for it, including GPS lost. Proximity alerts still buzz.", live.muted, onMute)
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

/**
 * A route's Stops, numbered as [stopName] does. Those before [next] are grey: they've been
 * reached. The last is red, so the end stands out. [selected] has a ring: it's being moved.
 */
fun DrawScope.drawStops(stops: List<LatLon>, next: Int, proj: MapProjection, viewport: MapViewport, selected: Int? = null, endsAtLast: Boolean = false) {
    stops.forEachIndexed { i, p ->
        val c = proj.toScreen(p)
        if (i == selected) drawCircle(MapStyle.stopSelected, 17f * density, c)
        drawCircle(Color.White, 12f * density, c)
        drawCircle(stopColor(i, stops.size, next, endsAtLast), 10f * density, c)
        rotate(-viewport.rotation, c) { drawStopNumber("${i + 1}", c) }
    }
}

/**
 * As [drawStops] draws Stop [i] of [count]. The last is the end when there's more than one, or
 * [endsAtLast]: the route starts somewhere else, such as where you are.
 */
fun stopColor(i: Int, count: Int, next: Int = 0, endsAtLast: Boolean = false): Color = when {
    i < next -> MapStyle.stopDone
    i == count - 1 && (count > 1 || endsAtLast) -> MapStyle.stopEnd
    else -> MapStyle.stopAhead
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
