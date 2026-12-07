package org.geotrailmaps.ui.map

import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import org.geotrailmaps.data.CoordinateFormat
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.Units
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.live.LiveNow
import org.geotrailmaps.live.LiveStatus
import org.geotrailmaps.live.RecentEvent
import org.geotrailmaps.live.RouteStop
import org.geotrailmaps.ui.theme.MapStyle
import kotlin.math.roundToInt

// ---------------------------------------------------------------- a Stop's look

/**
 * Each Stop's colour, by its letter (which never changes), on the map and in lists alike; they go
 * round again after the last. Its number is its place in the order, so when the order changes the
 * colours show which Stop went where. None is the blue of where you are and the route, or the
 * pink of a track being recorded.
 */
private val stopColors = listOf(
    Color(0xFF8E24AA), Color(0xFFF4511E), Color(0xFF00897B), Color(0xFF6D4C41),
    Color(0xFF3949AB), Color(0xFF2E7D32), Color(0xFF827717),
)

/** Which letter [letter] is, from 0 for A (see [org.geotrailmaps.live.stopLetter]). */
private fun letterIndex(letter: String) = letter.fold(0) { n, c -> n * 26 + (c - 'A' + 1) } - 1

fun stopColor(letter: String): Color = stopColors[Math.floorMod(letterIndex(letter), stopColors.size)]

/** What a Stop is called in a list: its Point's name, or where it is. */
fun stopTitle(s: RouteStop, format: CoordinateFormat) = s.name?.takeIf { it.isNotBlank() } ?: Formats.coordinate(s.at, format)

/** A Stop's [number] (its place in the order, from 1) on the colour of its [letter]: grey once [done]. */
@Composable
fun StopBadge(letter: String, number: Int, done: Boolean = false, size: Dp = 24.dp) {
    Box(
        Modifier.size(size).background(Color.White, CircleShape).padding(2.dp)
            .background(if (done) MapStyle.stopDone else stopColor(letter), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // Sized to the circle, not the font scale, so large text doesn't clip it (as on the map's pins).
        val fontSize = with(LocalDensity.current) { (size * (if (number < 10) 0.46f else 0.38f)).toSp() }
        Text("$number", color = Color.White, fontWeight = FontWeight.Bold, fontSize = fontSize, maxLines = 1)
    }
}

/** Where you are, as on the map. */
@Composable
fun YouDot(size: Dp = 24.dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size * 0.8f).background(MapStyle.locationAccuracy, CircleShape))
        Box(Modifier.size(size * 0.5f).background(Color.White, CircleShape).padding(2.dp).background(MapStyle.locationDot, CircleShape))
    }
}

/**
 * The order of [stops] at a glance: where you are first (if [fromMe]), then each by its number.
 * As many as fit; the rest are "+N".
 */
@Composable
fun StopStrip(stops: List<RouteStop>, fromMe: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val each = 34.dp // a badge and the arrow before it
        val room = maxWidth - (if (fromMe) 24.dp else 0.dp)
        val fit = (room / each).toInt().coerceAtLeast(1)
        val shown = if (stops.size <= fit) stops else stops.take((fit - 1).coerceAtLeast(0))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = (if (fromMe) listOf("You") else emptyList<String>()).plus(stops.mapIndexed { i, s -> listOfNotNull("${i + 1}", s.name?.takeIf(String::isNotBlank)).joinToString(" ") }).joinToString(", then ")
            },
        ) {
            if (fromMe) YouDot()
            shown.forEachIndexed { i, s ->
                if (i > 0 || fromMe) Text("›", color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(10.dp), fontSize = 12.sp)
                StopBadge(s.letter, i + 1)
            }
            if (shown.size < stops.size) {
                Text(" +${stops.size - shown.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** An on/off chip that says which it is: a ✓ and an outline when on, plain grey when off. */
@Composable
fun ToggleChip(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    FilterChip(
        selected = on,
        onClick = { onChange(!on) },
        label = { Text(label) },
        leadingIcon = if (on) ({ Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = on,
            selectedBorderColor = MaterialTheme.colorScheme.primary,
            selectedBorderWidth = 1.5.dp,
        ),
    )
}

/** The handle at the top of a panel that opens or closes its list. */
@Composable
private fun Grabber(open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(width = 48.dp, height = 12.dp)
            .clickable(role = Role.Button, onClickLabel = if (open) "Hide the stops" else "Show the stops", onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 32.dp, height = 4.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)))
    }
}

// ---------------------------------------------------------------- planning

/**
 * Navigate (and Find route): the route through the Stops, to save as a line or start as a Live
 * Route. Fits the bottom panel's fixed height; the list opens above it.
 */
@Composable
fun PlanPanel(
    fromMe: Boolean,
    alongTrails: Boolean,
    stops: List<RouteStop>,
    /** How long the route is; null until it's found. */
    distance: String?,
    /** Instead of the distance, what it's waiting for, if anything. */
    hint: String?,
    noTrails: Boolean,
    canUndo: Boolean,
    listOpen: Boolean,
    onFromMe: (Boolean) -> Unit,
    onAlongTrails: (Boolean) -> Unit,
    onAddTrails: () -> Unit,
    onUndo: () -> Unit,
    onToggleList: () -> Unit,
    onSave: () -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Scrolls rather than squashes the chips when Add trails is there too on a narrow screen.
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleChip("From me", fromMe, onFromMe)
                    ToggleChip("Trails", alongTrails, onAlongTrails)
                    if (alongTrails && noTrails) AssistChip(onClick = onAddTrails, label = { Text("Add trails") })
                }
                IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close navigation panel") }
            }
            Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hint != null) {
                    ResultText(hint, isHint = true, modifier = Modifier.weight(1f))
                } else {
                    // What to do next stays in view, small, above what's been done (as when adding a line).
                    Column(
                        Modifier.weight(1f)
                            .clickable(role = Role.Button, onClickLabel = if (listOpen) "Hide the stops" else "Show the stops", onClick = onToggleList),
                    ) {
                        Text(
                            "Tap the map to add stops",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(distance ?: "…", style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.padding(end = 8.dp))
                            StopStrip(stops, fromMe, Modifier.weight(1f))
                        }
                    }
                }
                val compact = PaddingValues(horizontal = 12.dp)
                OutlinedButton(onClick = onSave, enabled = distance != null && hint == null, contentPadding = compact) { Text("Save") }
                Button(onClick = onStart, enabled = distance != null && hint == null, contentPadding = compact) { Text("Start") }
            }
        }
        if (stops.isNotEmpty()) Grabber(listOpen, onToggleList, Modifier.align(Alignment.TopCenter))
    }
}

/** The Stops being planned, above the panel: drag to reorder, ✕ to remove, and Reverse. */
@Composable
fun PlanStopsPane(
    stops: List<RouteStop>,
    fromMe: Boolean,
    format: CoordinateFormat,
    maxHeight: Dp,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onReverse: () -> Unit,
    /** While a Stop is dragged: where it would go (null when let go). */
    onPreview: (Int?, Int?) -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (stops.size == 1) "1 stop" else "${stops.size} stops", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (stops.size >= 2) IconButton(onClick = onReverse) { Icon(Icons.Filled.SwapVert, "Reverse the stops") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.ExpandMore, "Hide the stops") }
        }
        Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
            if (fromMe) YouRow("Your location")
            StopRows(stops, format, firstEditable = 0, onMove = onMove, onRemove = onRemove, onPreview = onPreview)
        }
    }
}

// ---------------------------------------------------------------- the list of Stops

private val ROW_HEIGHT = 48.dp

@Composable
private fun YouRow(text: String) {
    Row(Modifier.fillMaxWidth().height(ROW_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(40.dp))
        YouDot()
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
    }
}

/**
 * [stops] as rows, from [from]: those before [firstEditable] are done (grey, and stay where they
 * are). The others can be dragged by their handle (or long-pressed anywhere on the row), and
 * removed. While one is dragged, the others make room, and [onPreview] says where it would go.
 * [youAt]: a "You" row goes before that Stop.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StopRows(
    stops: List<RouteStop>,
    format: CoordinateFormat,
    firstEditable: Int,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onPreview: (Int?, Int?) -> Unit,
    youAt: Int? = null,
    /** The letter of a Stop just added: tinted and marked New, and scrolled into view. */
    fresh: String? = null,
) {
    val rowPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    // By letter, so it's still the same Stop if the route changes meanwhile (one reached, or a change found).
    var dragLetter by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    // Read when the gesture ends, which outlives the composition it started in.
    val currentStops by rememberUpdatedState(stops)
    val currentFirst by rememberUpdatedState(firstEditable)
    val currentMove by rememberUpdatedState(onMove)
    /** Where the Stop with [letter] is, while it can still be moved. */
    fun fromOf(letter: String?) = letter?.let { l -> currentStops.indexOfFirst { it.letter == l }.takeIf { it >= currentFirst } }
    val dragFrom = fromOf(dragLetter)
    fun targetOf(from: Int) = (from + (dragDy / rowPx).roundToInt()).coerceIn(currentFirst, currentStops.lastIndex)
    val target = dragFrom?.let(::targetOf)
    val currentPreview by rememberUpdatedState(onPreview)
    // A drag cut short by the list closing mustn't leave its preview on the map.
    DisposableEffect(Unit) { onDispose { currentPreview(null, null) } }
    LaunchedEffect(dragFrom, target) { currentPreview(dragFrom, target) }
    fun start(letter: String) {
        dragLetter = letter.takeIf { fromOf(it) != null }
        dragDy = 0f
    }
    fun drop() {
        val f = fromOf(dragLetter)
        val t = f?.let(::targetOf)
        dragLetter = null
        dragDy = 0f
        if (f != null && t != null && f != t) currentMove(f, t)
    }
    fun cancel() {
        dragLetter = null
        dragDy = 0f
    }
    val order = stops.indices.toMutableList().apply { val f = dragFrom; if (f != null && target != null) add(target, removeAt(f)) }
    val last = stops.lastIndex
    order.forEachIndexed { place, i ->
        // By place, so it stays put while a Stop is dragged past it.
        if (place == youAt) YouRow("You")
        key(stops[i].letter) {
            val s = stops[i]
            val done = i < firstEditable
            val dragged = i == dragFrom
            val isNew = s.letter == fresh
            val name = stopTitle(s, format)
            val tint = if (isNew) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
            val bring = remember { BringIntoViewRequester() }
            // After a frame, once the row has been placed.
            LaunchedEffect(isNew) { if (isNew) { withFrameNanos {}; bring.bringIntoView() } }
            val dragging = Modifier.pointerInput(s.letter) {
                detectDragGestures(
                    onDragStart = { start(s.letter) },
                    onDrag = { change, amount -> change.consume(); dragDy += amount.y },
                    onDragEnd = { drop() },
                    onDragCancel = { cancel() },
                )
            }
            Row(
                Modifier.fillMaxWidth().height(ROW_HEIGHT)
                    .bringIntoViewRequester(bring)
                    .then(
                        if (dragged) Modifier.zIndex(1f).graphicsLayer { translationY = dragDy - ((target ?: i) - i) * rowPx }
                            .shadow(6.dp, RoundedCornerShape(8.dp)).background(tint, RoundedCornerShape(8.dp))
                        else if (isNew) Modifier.background(tint, RoundedCornerShape(8.dp))
                        else Modifier,
                    )
                    .then(
                        if (done) Modifier else Modifier.pointerInput(s.letter) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { start(s.letter) },
                                onDrag = { change, amount -> change.consume(); dragDy += amount.y },
                                onDragEnd = { drop() },
                                onDragCancel = { cancel() },
                            )
                        }.semantics {
                            customActions = listOfNotNull(
                                CustomAccessibilityAction("Move earlier") { onMove(i, i - 1); true }.takeIf { i > firstEditable },
                                CustomAccessibilityAction("Move later") { onMove(i, i + 1); true }.takeIf { i < last },
                            )
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp, ROW_HEIGHT).then(if (done) Modifier else dragging), contentAlignment = Alignment.Center) {
                    if (!done) Icon(Icons.Filled.DragHandle, "Drag to reorder $name", tint = MaterialTheme.colorScheme.outline)
                }
                // Numbered by where it is now, as it's dragged too.
                StopBadge(s.letter, place + 1, done)
                Spacer(Modifier.width(12.dp))
                // The name takes all the room the New tag and flag leave (a lone weighted Spacer would halve it).
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (done) MaterialTheme.colorScheme.outline else if (isNew) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isNew) {
                        Text(
                            "New",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(start = 8.dp)
                                .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                    if (place == last) Icon(Icons.Filled.Flag, "The end", Modifier.padding(start = 6.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!done) IconButton(onClick = { onRemove(i) }) { Icon(Icons.Filled.Close, "Remove $name", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
    if (youAt != null && youAt > stops.lastIndex) YouRow("You")
}

// ---------------------------------------------------------------- navigating

/** How far it is to the next Stop: along the route, or straight from the last Position while off it. */
fun LiveNow.toNext(): Pair<Double, Boolean>? {
    val stop = route.stops.getOrNull(progress.next) ?: return null
    val last = progress.last
    if (progress.off) return last?.let { Geodesy.distance(it.at, stop.at) to true }
    return ((route.stopsAlong[progress.next] ?: route.line.length) - progress.along).coerceAtLeast(0.0) to false
}

/**
 * The Live Route's Stops and controls: where it goes next and how far, Pause, sound and Stop,
 * and the Stops (reached ones grey, then where you are, then those ahead, which can be dragged
 * and removed). [onAddStop] is null where there's no map to add one on. Save and recent events
 * are at the bottom.
 */
@Composable
fun LiveRoutePane(
    live: LiveNow,
    status: LiveStatus,
    units: Units,
    format: CoordinateFormat,
    recent: List<RecentEvent>,
    canUndo: Boolean,
    maxHeight: Dp,
    onPauseResume: () -> Unit,
    onMute: (Boolean) -> Unit,
    onStop: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onUndo: () -> Unit,
    onAddStop: (() -> Unit)?,
    onSave: () -> Unit,
    onShow: ((RecentEvent) -> Unit)?,
    onPreview: (Int?, Int?) -> Unit,
    onClose: (() -> Unit)?,
    /** The letter of a Stop just added, marked until the list closes. */
    fresh: String? = null,
) {
    val next = live.route.stops.getOrNull(live.progress.next)
    // Announced when it opens in place of the status row.
    Column(Modifier.fillMaxWidth().semantics { paneTitle = "Navigation" }.padding(start = 16.dp, end = 4.dp, top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (next != null) StopBadge(next.letter, live.progress.next + 1) else Icon(Icons.Filled.Flag, null)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (next == null) "Arrived" else "To " + stopTitle(next, format),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val toNext = live.toNext()?.let { (d, estimated) -> (if (estimated) "~" else "") + Formats.distance(d, units) }
                val left = status.number(units)?.let { "$it left" }
                val state = status.label.takeIf { status.off || status.paused }
                Text(
                    listOfNotNull(state, toNext, left).joinToString(" · ").ifEmpty { status.value(units) },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
            if (!live.arrived) FilledTonalIconButton(onClick = onPauseResume) {
                Icon(if (live.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (live.paused) "Resume route" else "Pause route")
            }
            FilledTonalIconButton(onClick = { onMute(!live.muted) }) {
                Icon(
                    if (live.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    if (live.muted) "Turn the route's buzzes back on" else "Mute the route's buzzes",
                )
            }
            FilledTonalIconButton(
                onClick = onStop,
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.error),
            ) { Icon(Icons.Filled.Stop, "Stop navigating") }
            if (onClose != null) IconButton(onClick = onClose) { Icon(Icons.Filled.ExpandMore, "Hide") }
        }
        Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
            StopRows(live.route.stops, format, firstEditable = live.progress.next, onMove = onMove, onRemove = onRemove, onPreview = onPreview, youAt = live.progress.next, fresh = fresh)
            if (onAddStop != null && !live.arrived) {
                Row(
                    Modifier.fillMaxWidth().height(ROW_HEIGHT).clickable(role = Role.Button, onClick = onAddStop),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.width(40.dp))
                    Box(
                        Modifier.size(24.dp).border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Add, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) }
                    Spacer(Modifier.width(12.dp))
                    Text("Add stop", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Recent", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onSave) { Text("Save route") }
            }
            var showAll by remember { mutableStateOf(false) }
            for (e in if (showAll) recent else recent.take(RECENT_SHOWN)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp)
                        .then(if (e.at != null && onShow != null) Modifier.clickable(onClickLabel = "Show on the map") { onShow(e) } else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(e.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(eventAge(e), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (e.at != null) Icon(Icons.Filled.Place, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!showAll && recent.size > RECENT_SHOWN) TextButton(onClick = { showAll = true }) { Text("Show all ${recent.size}") }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** How many events are listed before "Show all". */
private const val RECENT_SHOWN = 3

/**
 * Adding a Stop while navigating, in the bottom panel: a tap on the map (or a pin) adds it where
 * it adds the least distance, and the Stops open again with it marked, to move it if need be.
 */
@Composable
fun AddStopPanel(onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tap the map or a pin", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, "Cancel adding a stop") }
        }
        Text(
            "It goes where it adds the least distance. You can move it after.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 8.dp, bottom = 8.dp),
        )
    }
}
