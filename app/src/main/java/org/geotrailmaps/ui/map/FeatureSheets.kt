package org.geotrailmaps.ui.map

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.produceState
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Public
import org.geotrailmaps.data.PointIcons
import org.geotrailmaps.data.LayerKind
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.outlined.Pentagon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.geotrailmaps.LocalScreenLock
import org.geotrailmaps.data.CoordinateFormat
import org.geotrailmaps.render.BasemapSource
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.data.FeatureLayer
import org.geotrailmaps.data.MapEntry
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.PointNames
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.Trails
import org.geotrailmaps.data.Units
import org.geotrailmaps.data.nearbyMapOf
import org.geotrailmaps.data.storedLayerId
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.ui.ConfirmDeleteDialog
import org.geotrailmaps.ui.RenameDialog
import org.geotrailmaps.ui.theme.MapStyle
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.track.TrackRecorder
import java.util.Locale
import kotlin.math.roundToInt

fun FeatureType.icon(): ImageVector = when (this) {
    FeatureType.POINT -> Icons.Filled.Place
    FeatureType.LINE -> Icons.Filled.Timeline
    FeatureType.AREA -> Icons.Outlined.Pentagon
}

fun Feature.summary(units: Units, format: CoordinateFormat): String = when (type) {
    FeatureType.POINT -> Formats.coordinate(points.first(), format)
    FeatureType.LINE -> "Length ${Formats.distance(length, units)}" +
        (track?.durationMillis?.let { " · " + Formats.duration(it) } ?: "") +
        (track?.ascent?.takeIf { it >= 1 }?.let { " · ↑" + Formats.distance(it, units) } ?: "")
    FeatureType.AREA -> "Area ${Formats.area(area, units)} · Perimeter ${Formats.distance(length, units)}"
}

/** A point's emoji if it has one, else the symbol for its kind of feature in its colour. */
@Composable
fun FeatureIcon(type: FeatureType, icon: String?, color: Color, size: androidx.compose.ui.unit.Dp) {
    // Any feature's icon: a point's is in its pin too, a line's, area's or track's only in lists.
    if (icon != null) {
        // No semantics, like the vector icon, so lists read the same with or without one.
        Box(Modifier.size(size).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            Text(icon, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.8f).toSp() }, maxLines = 1)
        }
    } else {
        Icon(type.icon(), null, Modifier.size(size), tint = color)
    }
}

/** Always decimal "lat, lon" so it pastes into other map apps. Android shows its own "Copied" confirmation. */
fun copyCoordinates(context: Context, p: LatLon) {
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Coordinates", String.format(Locale.US, "%.6f, %.6f", p.lat, p.lon)))
}

/**
 * What the feature sheet adds for a track: a saved one (recorded or imported), or the one being
 * recorded, so every track is looked at and changed in the same place.
 */
class TrackSheet(
    val distance: Double,
    /** Moving time at `now` (ticks while [recording]); null if unknown. */
    val elapsed: (now: Long) -> Long?,
    val ascent: Double?,
    val startedAt: Long?,
    /** For the track being recorded: true while recording, false while paused. Null for a saved track. */
    val recording: Boolean?,
    val onPauseResume: () -> Unit,
    val onStop: () -> Unit,
    /** Draw it on the map or not. */
    val onVisible: (Boolean) -> Unit,
    /** Save it as a file. */
    val onDownload: () -> Unit,
    /** Its layer, or everything from the map it's kept with, is hidden on the map this was opened from: it isn't drawn there. */
    val layerHiddenHere: Boolean,
)

/** Whether more can be recorded onto [f]: a track in a layer, and not the one being recorded. */
fun canContinue(f: Feature, recordingId: String?) =
    f.isTrack && storedLayerId(f.layerId) != FeatureLayer.DEFAULT_ID && f.id != recordingId

/**
 * The track part of [f]'s sheet, or null if it isn't a track. Built here for the map and the
 * Tracks & features screen alike, so a track's sheet is the same wherever it's opened; only what depends
 * on being on a map ([layerHiddenHere]) differs.
 */
fun trackSheetFor(
    f: Feature,
    layer: FeatureLayer?,
    recording: TrackRecorder.State,
    onPauseResume: () -> Unit,
    onStop: () -> Unit,
    onVisible: (Boolean) -> Unit,
    onDownload: () -> Unit,
    layerHiddenHere: Boolean = false,
): TrackSheet? {
    if (!f.isTrack) return null
    val live = f.id == recording.trackId && recording.status != TrackRecorder.Status.IDLE
    return TrackSheet(
        distance = if (live) recording.distance else f.length,
        elapsed = if (live) recording::elapsedMillis else ({ f.track?.resumeMillis }),
        ascent = if (live) recording.ascent else f.track?.ascent,
        startedAt = if (live) recording.startedAt
        else f.track?.times?.firstOrNull { it != null } ?: f.createdAt.takeIf { layer?.kind == LayerKind.TRACKS },
        recording = if (live) recording.status == TrackRecorder.Status.RECORDING else null,
        onPauseResume = onPauseResume,
        onStop = onStop,
        onVisible = onVisible,
        onDownload = onDownload,
        layerHiddenHere = layerHiddenHere,
    )
}

/** The [maps] a feature can be viewed on; [onOpen] opens one zoomed to it, with its layer shown there. */
class ViewOn(val maps: List<FeatureMap>, val onOpen: (FeatureMap) -> Unit)

/** A map a feature is on or near. [here]: the map the sheet was opened from. */
data class FeatureMap(val id: String, val name: String, val here: Boolean = false, val archived: Boolean = false)

/** Distance, time and ascent, and the day it started; the time ticks while it records. */
@Composable
private fun TrackStatsHeader(track: TrackSheet, units: Units, modifier: Modifier = Modifier) {
    val ticking = track.recording == true
    val now by produceState(System.currentTimeMillis(), ticking) {
        while (ticking) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Column(modifier) {
        Text(
            listOfNotNull(
                Formats.distance(track.distance, units),
                track.elapsed(now)?.takeIf { it > 0 }?.let(Formats::duration),
                track.ascent?.takeIf { it >= 1 }?.let { "↑" + Formats.distance(it, units) },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
        )
        val status = when (track.recording) {
            true -> "Recording"
            false -> "Paused"
            null -> null
        }
        val day = track.startedAt?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
        listOfNotNull(status, day?.let { "Started $it" }).takeIf { it.isNotEmpty() }?.let {
            Text(
                it.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Announced when it changes between recording and paused.
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** The maps a feature is on or near; tapping one shows it there. */
@Composable
private fun ViewOnList(maps: List<FeatureMap>, onOpen: (FeatureMap) -> Unit) {
    Column {
        Text("View on", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (maps.isEmpty()) {
            Text(
                "Not on any of your maps yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        for (m in maps) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Show it on ${m.name}") { onOpen(m) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Map, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(12.dp))
                Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val label = when {
                    m.here -> "This map"
                    m.archived -> "Archived"
                    else -> null
                }
                if (label != null) Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.padding(start = 4.dp))
            }
        }
    }
}

/** What's asked before something is deleted. */
data class DeleteQuestion(val title: String, val text: String? = null)

/**
 * Asked before deleting [f]; deleting the track being recorded ([recording]) stops it. [onAllMaps]: it's
 * kept with them. [otherMap]: the name of the map it's kept with, if that's not the open one.
 */
fun deleteQuestion(f: Feature, recording: Boolean, onAllMaps: Boolean, otherMap: String? = null) = when {
    recording -> DeleteQuestion("Delete \"${f.name}\" and stop recording it?")
    onAllMaps -> DeleteQuestion("Delete \"${f.name}\" from every map?")
    else -> DeleteQuestion("Delete \"${f.name}\"?", otherMap?.let(::goneFrom))
}

/** Asked before deleting [layer] and the [count] features in it. [otherMap]: as for a feature. */
fun deleteLayerQuestion(layer: FeatureLayer, count: Int, otherMap: String? = null) = DeleteQuestion(
    "Delete \"${layer.name}\" and its ${countText(count)}" + if (layer.global) " from every map?" else "?",
    listOfNotNull(otherMap?.let(::goneFrom), "This can't be undone.").joinToString(" "),
)

private fun goneFrom(map: String) = "It's kept with \"$map\", and will be gone from there too."

/** What a drawn feature is kept with, to see and change in its sheet: its map, or all maps. */
class KeepWith(
    /** Its map; for one on all maps, the one it would go to. */
    val map: String,
    val allMaps: Boolean,
    /** False if it's too far from this map: see [org.geotrailmaps.data.canShowOnAllMaps]. */
    val canBeOnAllMaps: Boolean,
    /** [map] again, if that's not the open one: said in full, as two versions of a map can be cut to the same text in the button. */
    val otherMap: String? = null,
    /** Gets whether it's all maps. */
    val onChange: (Boolean) -> Unit,
)

/** One tap either way, with no confirmation: it's as easily changed back. */
@Composable
internal fun KeepWithRow(choice: KeepWith) {
    Column {
        choice.otherMap?.let {
            Text(
                if (choice.allMaps) "Was kept with \"$it\"" else "From \"$it\"",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        Text("Keep with", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val options = listOf(false to choice.map, true to "All maps")
            options.forEachIndexed { i, (allMaps, label) ->
                SegmentedButton(
                    selected = choice.allMaps == allMaps,
                    onClick = { if (choice.allMaps != allMaps) choice.onChange(allMaps) },
                    enabled = choice.allMaps == allMaps || !allMaps || choice.canBeOnAllMaps,
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    // No check mark: the fill shows the choice, and the labels need the room.
                    icon = {},
                ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (!choice.allMaps && !choice.canBeOnAllMaps) {
            Text("It's too far from this map to keep with all maps.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Pause or Resume, and Stop, for the track being recorded. Stop saves or discards (it asks), so [onStop] closes the sheet first. */
@Composable
private fun RecordingButtons(recording: Boolean, onPauseResume: () -> Unit, onStop: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onPauseResume, modifier = Modifier.weight(1f)) {
            Icon(if (recording) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(if (recording) "Pause" else "Resume")
        }
        FilledTonalButton(onClick = onStop, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Stop, null, Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Stop")
        }
    }
}

/** A feature's sheet while the phone is locked: it can be looked at and navigated to, but not changed until it's unlocked, which [onEdit] asks for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockedFeatureSheet(
    feature: Feature,
    units: Units,
    format: CoordinateFormat,
    track: TrackSheet?,
    onNavigate: (() -> Unit)?,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FeatureIcon(feature.type, feature.icon, Color(feature.color), 24.dp)
                Spacer(Modifier.size(8.dp))
                Text(feature.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
            if (track != null) TrackStatsHeader(track, units)
            else Text(feature.summary(units, format), style = MaterialTheme.typography.bodyMedium)
            if (track?.recording != null) RecordingButtons(track.recording, track.onPauseResume) { onDismiss(); track.onStop() }
            if (feature.notes.isNotBlank()) Text(feature.notes, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onEdit) { Text("Edit") }
                Spacer(Modifier.weight(1f))
                if (onNavigate != null) OutlinedButton(onClick = { onDismiss(); onNavigate() }) {
                    Text(if (feature.type == FeatureType.POINT) "Find route" else "Navigate")
                }
            }
        }
    }
}

/** Edit a feature's name, notes and colour. Changes are saved when the sheet closes. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FeatureEditSheet(
    feature: Feature,
    units: Units,
    format: CoordinateFormat,
    /** Name of the layer the feature belongs to, if it's worth showing. */
    layerName: String?,
    /** Finds a route to a point, or navigates along a line or track; null hides the button. */
    onNavigate: (() -> Unit)?,
    /** Record more onto this track; null hides the button. */
    onContinueTrack: (() -> Unit)?,
    /** For lines: whether its layer already makes it a trail. */
    trailByLayer: Boolean,
    /** For lines: use it for trail distance by itself, or stop; null hides the switch. */
    onTrail: ((Boolean) -> Unit)?,
    settings: Settings,
    onSave: (Feature) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    /** For tracks: their stats, controls and actions; null for anything else. */
    track: TrackSheet? = null,
    /** The maps it can be viewed on; null hides them. */
    viewOn: ViewOn? = null,
    /** Opens its Alert's editor; null hides it. */
    onAlert: (() -> Unit)? = null,
    /** The name of the map it's kept with, if that map's Alerts are off. */
    alertsOffFor: String? = null,
    /** Every feature's name, counted (see [org.geotrailmaps.data.MapLibrary.featureNames]), to suggest as names. */
    featureNames: suspend () -> Map<String, Int> = { emptyMap() },
    /** For a drawn feature; null hides the choice. */
    keepWith: KeepWith? = null,
    /** The name of the map it's kept with, if that's not the open one. */
    otherMap: String? = null,
    /** Kept with all maps. */
    onAllMaps: Boolean = false,
) {
    val lock = LocalScreenLock.current
    val recentIcons by settings.recentIcons.collectAsState()
    // The names of every feature, imported ones too, less this one's own.
    val existingNames by produceState(emptyMap<String, Int>()) { value = PointNames.without(featureNames(), feature.name) }
    // A default name ("Point 3") is shown as the field's placeholder, so typing starts fresh.
    val defaultName = feature.name.takeIf(PointNames::isDefault)
    var name by remember(feature.id) { mutableStateOf(if (defaultName != null) "" else feature.name) }
    var time by remember(feature.id) { mutableLongStateOf(feature.time ?: feature.createdAt) }
    var notes by remember(feature.id) { mutableStateOf(feature.notes) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var color by remember(feature.id) { mutableIntStateOf(feature.color) }
    var icon by remember(feature.id) { mutableStateOf(feature.icon) }
    var opacity by remember(feature.id) { mutableFloatStateOf(feature.lineOpacity) }

    val current by rememberUpdatedState(feature)
    val currentOnSave by rememberUpdatedState(onSave)

    fun save() {
        val feature = current
        // Untouched, the stored name stays as it is (not trimmed, so not counted as a rename).
        val newName = if (name == feature.name) feature.name else name.trim().ifBlank { feature.name }
        val edited = feature.copy(name = newName, notes = notes, color = color, icon = icon,
            time = if (feature.type == FeatureType.POINT) time else feature.time,
            // Left unset while untouched, so it follows the default.
            opacity = if (opacity == feature.lineOpacity) feature.opacity else opacity)
        if (edited != feature) currentOnSave(edited)
        // Counted only when saved, so the recent row doesn't reorder under your finger.
        icon?.takeIf { it != feature.icon }?.let(settings::iconUsed)
    }

    fun close() {
        save()
        onDismiss()
    }

    // The phone locking takes this sheet away (see LockedFeatureSheet): what's been typed is kept.
    DisposableEffect(feature.id) { onDispose { if (lock.locked) save() } }

    ModalBottomSheet(onDismissRequest = ::close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // Scrolls so the buttons stay reachable with long notes or the keyboard open in landscape.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FeatureIcon(feature.type, icon, Color(color), 24.dp)
                Spacer(Modifier.size(8.dp))
                if (track != null) TrackStatsHeader(track, units, Modifier.weight(1f))
                else Text(feature.summary(units, format), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (feature.type == FeatureType.POINT) {
                    val context = LocalContext.current
                    IconButton(onClick = { copyCoordinates(context, feature.points.first()) }) { Icon(Icons.Filled.ContentCopy, "Copy coordinates") }
                }
            }
            if (track?.recording != null) RecordingButtons(track.recording, track.onPauseResume) { close(); track.onStop() }
            if (track != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // A track that has only just started has nothing to write yet.
                    OutlinedButton(onClick = { close(); track.onDownload() }, enabled = feature.points.isNotEmpty()) {
                        Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Download")
                    }
                    if (onContinueTrack != null) {
                        OutlinedButton(onClick = { close(); onContinueTrack() }) {
                            Icon(Icons.Filled.FiberManualRecord, null, Modifier.size(18.dp), tint = MapStyle.recordingTrack)
                            Spacer(Modifier.size(6.dp))
                            Text("Continue recording")
                        }
                    }
                }
            }
            if (layerName != null) {
                Text("In layer \"$layerName\"" + otherMap?.let { ", kept with \"$it\"" }.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (keepWith != null) KeepWithRow(keepWith)
            NameField(name, defaultName, existingNames) { name = it }
            OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            if (feature.type == FeatureType.POINT) TimeRow(time) { time = it }
            // Keyed so a different feature gets its own row state, like the fields above.
            key(feature.id) {
                if (feature.type != FeatureType.POINT) {
                    Text("Icon · shown in Layers, not on the map", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconRow(icon, recentIcons) { icon = it }
            }
            Row(Modifier.fillMaxWidth()) {
                for ((colorName, c) in MapStyle.featureColors) {
                    val argb = c.toArgb()
                    val selected = argb == color
                    Box(
                        Modifier
                            .weight(1f)
                            .height(48.dp)
                            .selectable(selected, role = Role.RadioButton) { color = argb }
                            .semantics { contentDescription = colorName },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .background(c, CircleShape)
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                        )
                        if (selected) Icon(Icons.Filled.Check, null, tint = contentColorOn(c))
                    }
                }
            }
            if (feature.type != FeatureType.POINT) {
                val percent = "${(opacity * 100).roundToInt()}%"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Opacity", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    // A stroke of the line as it will look, over the sheet.
                    Box(Modifier.size(width = 32.dp, height = 4.dp).background(Color(color).copy(alpha = opacity), CircleShape))
                    Spacer(Modifier.size(8.dp))
                    Text(percent, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(min = 40.dp), textAlign = TextAlign.End)
                }
                Slider(
                    value = opacity,
                    onValueChange = { opacity = (it * 10).roundToInt() / 10f },
                    valueRange = Feature.MIN_OPACITY..1f,
                    // 10% steps, without the tick dots they'd draw.
                    steps = 8,
                    colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                    modifier = Modifier.semantics {
                        contentDescription = "Opacity"
                        stateDescription = percent
                    },
                )
            }
            if (track != null) {
                Row(
                    Modifier.fillMaxWidth().toggleable(feature.visible, role = Role.Switch, onValueChange = track.onVisible),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (feature.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, null,
                        tint = if (feature.visible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Shown on maps")
                        val note = when {
                            feature.visible && track.layerHiddenHere -> "It's hidden on this map, so it isn't drawn here."
                            track.recording != null && !feature.visible -> "It keeps recording while it's hidden."
                            else -> null
                        }
                        if (note != null) {
                            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Switch(checked = feature.visible, onCheckedChange = null)
                }
            }
            if (viewOn != null) ViewOnList(viewOn.maps) { close(); viewOn.onOpen(it) }
            if (onTrail != null) {
                val on = trailByLayer || feature.trail
                Row(
                    Modifier.fillMaxWidth().toggleable(on, enabled = !trailByLayer, role = Role.Switch, onValueChange = onTrail),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Hiking, null, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Use as trail")
                        Text(
                            when {
                                trailByLayer -> "Its layer is used for trail distance."
                                on -> "Counts when you find a route, even while it's hidden."
                                else -> "Count it when you find a route."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = on, onCheckedChange = null, enabled = !trailByLayer)
                }
            }
            if (onAlert != null) {
                val alerts by LiveChecks.alerts.collectAsState()
                val alertsWhen by settings.alertsWhen.collectAsState()
                AlertRow(alerts[feature.id], alertsWhen, alertsOffFor) { close(); onAlert() }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { lock.unlockedUnlessNew(feature.createdAt) { confirmingDelete = true } },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Filled.Delete, null)
                    Spacer(Modifier.size(4.dp))
                    Text("Delete")
                }
                Spacer(Modifier.weight(1f))
                if (onNavigate != null) {
                    val point = feature.type == FeatureType.POINT
                    OutlinedButton(onClick = { close(); onNavigate() }) {
                        Icon(if (point) Icons.Filled.Route else Icons.Filled.Navigation, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(if (point) "Find route" else "Navigate")
                    }
                    Spacer(Modifier.size(8.dp))
                }
                TextButton(onClick = ::close) { Text("Done") }
            }
        }
    }
    if (confirmingDelete) {
        val question = deleteQuestion(feature, recording = track?.recording != null, onAllMaps, otherMap)
        ConfirmDeleteDialog(
            question.title, question.text,
            onDelete = { confirmingDelete = false; onDelete(); onDismiss() },
            onDismiss = { confirmingDelete = false },
        )
    }
}

/** Actions offered by the Layers & features list. */
class FeatureListActions(
    val onImport: () -> Unit,
    val onAddTrails: () -> Unit,
    val onShow: (Feature) -> Unit,
    val onEdit: (Feature) -> Unit,
    /** Save one feature as a file. */
    val onDownload: (Feature) -> Unit,
    val onDelete: (Feature) -> Unit,
    /** Records more onto a track. */
    val onContinue: (Feature) -> Unit,
    val onShowLayer: (FeatureLayer) -> Unit,
    val onRenameLayer: (FeatureLayer, String) -> Unit,
    val onDeleteLayer: (FeatureLayer) -> Unit,
    val onLayerVisible: (FeatureLayer, Boolean) -> Unit,
    /** Shows or hides everything from another map, here only. */
    val onNearbyMapVisible: (MapEntry, Boolean) -> Unit,
    /** Turns trail distance on for a layer (for the lines in the given folders, or all) or off. */
    val onLayerTrails: (FeatureLayer, Boolean, Set<String>?) -> Unit,
    /** Keeps a layer with all maps, showing on every one it reaches or comes near, or with this one. */
    val onLayerGlobal: (FeatureLayer, Boolean) -> Unit,
    val onBasemap: (BasemapSource?) -> Unit,
    /** Called while the slider moves; [onSeeThroughDone] when it's let go. */
    val onSeeThrough: (Float) -> Unit,
    val onSeeThroughDone: () -> Unit,
    val onFeatureVisible: (Feature, Boolean) -> Unit,
    /** Shows or hides all of these at once, on every map: a layer's features with one icon. */
    val onFeaturesVisible: (List<Feature>, Boolean) -> Unit,
)

/**
 * The Layers sheet, like QField's layer list: the background map, the features drawn in the app
 * and one collapsible group per imported file, each with its actions as icons. What's kept with this
 * map comes first, then with all maps, then a group for each other map with something near this one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeatureListSheet(
    features: List<Feature>,
    layers: List<FeatureLayer>,
    /** Which of [features] are drawn. */
    shownIds: Set<String>,
    /** Said under them: what of nearby maps couldn't be shown or used. */
    nearbyNotes: List<String>,
    basemap: BasemapSource?,
    /** Every background map that can be chosen. */
    basemaps: List<BasemapSource>,
    /** This map's PDF over the background: see [org.geotrailmaps.data.MapEntry.seeThrough]. */
    seeThrough: Float,
    canSeeThrough: Boolean,
    myLocation: LatLon?,
    units: Units,
    format: CoordinateFormat,
    /** The other maps some of [layers] are kept with. */
    nearbyMaps: List<MapEntry>,
    /** Whether that map's features show here: they can be hidden as a whole. */
    nearbyShown: (MapEntry) -> Boolean,
    /** Expanded groups by layer id ("mine" for this map's own drawn features; for another map, "from-" and its id), kept by the caller across openings. */
    expanded: SnapshotStateMap<String, Boolean>,
    actions: FeatureListActions,
    /** How many features a layer has in all, as a global one can have more than are listed here. */
    layerSize: (FeatureLayer) -> Int,
    onDismiss: () -> Unit,
    /** The track being recorded (labelled so in its layer), and whether it's recording (else paused). */
    recordingId: String? = null,
    recordingNow: Boolean = false,
    /** Explain the icon toggles once, the first time there are any; [onIconHintShown] when it's been shown. */
    iconHint: Boolean = false,
    onIconHintShown: () -> Unit = {},
) {
    val lock = LocalScreenLock.current
    var renaming by remember { mutableStateOf<FeatureLayer?>(null) }
    var choosingTrails by remember { mutableStateOf<FeatureLayer?>(null) }
    var deleting by remember { mutableStateOf<Pair<DeleteQuestion, () -> Unit>?>(null) }
    var choosingBasemap by remember { mutableStateOf(false) }
    // The default layer is shown first, with no menu.
    val mine = features.filter { it.layerId == FeatureLayer.DEFAULT_ID }.sortedByDescending { it.createdAt }
    val byLayer = features.filter { it.layerId != FeatureLayer.DEFAULT_ID }.groupBy { it.layerId }
    val uriHandler = LocalUriHandler.current
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)

    @Composable
    fun FeatureRow(f: Feature, layerVisible: Boolean = true, indent: Dp = 0.dp) {
        val recording = if (f.id == recordingId) recordingNow else null
        val distance = when {
            recording != null -> (if (recording) "Recording · " else "Paused · ") + Formats.distance(f.length, units)
            f.type == FeatureType.POINT && myLocation != null -> Formats.distance(Geodesy.distance(myLocation, f.points.first()), units) + " away"
            else -> null
        }
        // Hidden features: the text dims, the controls stay at full strength.
        // Dimmed when the feature or its whole layer is hidden.
        val textAlpha = if (f.visible && layerVisible) 1f else 0.6f
        ListItem(
            headlineContent = {
                Row(Modifier.alpha(textAlpha), verticalAlignment = Alignment.CenterVertically) {
                    FeatureIcon(f.type, f.icon, Color(f.color), 16.dp)
                    Spacer(Modifier.size(6.dp))
                    Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            },
            supportingContent = {
                Text(
                    distance ?: f.summary(units, format),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alpha(textAlpha),
                )
            },
            leadingContent = {
                Checkbox(
                    checked = f.visible,
                    onCheckedChange = { actions.onFeatureVisible(f, it) },
                    colors = Color(f.color).let { c ->
                        CheckboxDefaults.colors(
                            checkedColor = c,
                            uncheckedColor = MaterialTheme.colorScheme.outline,
                            checkmarkColor = contentColorOn(c),
                        )
                    },
                    modifier = Modifier.semantics { contentDescription = "Show ${f.name}" },
                )
            },
            colors = transparent,
            trailingContent = {
                Row {
                    SmallIconButton(Icons.Filled.CenterFocusStrong, "Show ${f.name} on map") { actions.onShow(f) }
                    SmallIconButton(Icons.Filled.Edit, "Edit ${f.name}") { actions.onEdit(f) }
                    // The rest in a menu, as for layers, so the name keeps its room.
                    Box {
                        var menu by remember { mutableStateOf(false) }
                        SmallIconButton(Icons.Filled.MoreVert, "More for ${f.name}") { menu = true }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            if (canContinue(f, recordingId)) DropdownMenuItem(
                                text = { Text("Continue recording") },
                                leadingIcon = { Icon(Icons.Filled.FiberManualRecord, null, tint = MapStyle.recordingTrack) },
                                onClick = { menu = false; actions.onContinue(f) },
                            )
                            DropdownMenuItem(
                                text = { Text("Download…") },
                                leadingIcon = { Icon(Icons.Filled.Download, null) },
                                enabled = f.points.isNotEmpty(),
                                onClick = { menu = false; actions.onDownload(f) },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                onClick = { menu = false; deleting = deleteQuestion(f, f.id == recordingId, onAllMaps = layers.any { it.id == f.layerId && it.global }, nearbyMaps.find { it.id == nearbyMapOf(f.layerId) }?.name) to { actions.onDelete(f) } },
                            )
                        }
                    }
                }
            },
            modifier = Modifier
                .clickable(onClickLabel = "Edit") { actions.onEdit(f) }
                // One step in from its layer, whose checkbox lines up with every other layer's.
                .padding(start = 24.dp + indent),
        )
    }

    // No dimming while the background map is being changed, so the see-through can be judged.
    ModalBottomSheet(onDismissRequest = onDismiss, scrimColor = if (choosingBasemap) Color.Transparent else BottomSheetDefaults.ScrimColor) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Layers", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            // No icons: both fit beside the title on a narrow phone.
            TextButton(onClick = actions.onAddTrails) { Text("Add trails") }
            TextButton(onClick = actions.onImport) { Text("Import") }
        }
        // The icon toggles on each layer's line, and those that don't fit there.
        val widths = rememberToggleWidths()
        val density = LocalDensity.current
        // Enough to keep every layer's name measured while the sheet is open.
        val nameMeasurer = rememberTextMeasurer(cacheSize = 64)
        val nameStyle = MaterialTheme.typography.titleSmall
        // Kept while the sheet is open, though it's only shown this once.
        val showHint = remember { iconHint }
        var hintClosed by remember { mutableStateOf(false) }
        // Under the first layer with icons: its toggles (or "+N") are always on its line or just under it.
        val hintFor = if (mine.any { it.icon != null }) "mine" else layers.firstOrNull { l -> l.map == null && byLayer[l.id].orEmpty().any { it.icon != null } }?.id
        val hinting = showHint && !hintClosed && hintFor != null
        BoxWithConstraints {
        val sheetWidth = maxWidth.px(density)

        /**
         * How a layer's icons are laid out: how many go on its line (all, or as many as fit there
         * beside a "+N", when closed), and whether they're all on their own row just under it
         * (when open, and they don't all fit). [buttons]: the layer's own, on the line.
         */
        fun toggleLayout(name: String, usages: List<PointIcons.Usage>, buttons: Int, open: Boolean, indent: Dp = 0.dp): Pair<Int, Boolean> {
            if (usages.isEmpty()) return 0 to false
            // The list item's padding, the checkbox and the gaps either side of the text.
            val fixed = (16.dp + 48.dp + 16.dp + 16.dp + 16.dp + 40.dp * buttons + indent).px(density)
            // The name keeps its room, up to 40% of the line.
            val nameRoom = minOf(nameMeasurer.measure(name, nameStyle).size.width.toFloat(), sheetWidth * 0.4f)
            // Each at its widest ("5/5"), so showing or hiding some doesn't move them on or off the line.
            val fits = PointIcons.fitting(usages.map(widths::widest), TOGGLE_GAP.px(density), sheetWidth - fixed - nameRoom, widths.more(usages.size))
            return when {
                fits == null -> usages.size to false
                open -> 0 to true
                else -> fits to false
            }
        }

        @Composable
        fun Toggles(name: String, items: List<Feature>, usages: List<PointIcons.Usage>, count: Int, onOpen: () -> Unit) {
            Row(horizontalArrangement = Arrangement.spacedBy(TOGGLE_GAP), verticalAlignment = Alignment.CenterVertically) {
                for (u in usages.take(count)) IconToggle(u, name) { actions.onFeaturesVisible(items.filter { it.icon == u.icon }, !u.allShown) }
                if (count < usages.size) MoreIconsToggle(usages.size - count, name, onOpen)
            }
        }

        @Composable
        fun TogglesRow(name: String, items: List<Feature>, usages: List<PointIcons.Usage>, indent: Dp = 0.dp) {
            // Under the layer's name, all of them, wrapping.
            FlowRow(Modifier.fillMaxWidth().padding(start = 80.dp + indent, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(TOGGLE_GAP)) {
                for (u in usages) IconToggle(u, name) { actions.onFeaturesVisible(items.filter { it.icon == u.icon }, !u.allShown) }
            }
        }

        @Composable
        fun Hint() {
            // Counted as shown once it's actually on screen.
            LaunchedEffect(Unit) { onIconHintShown() }
            Text(
                "Tap an icon to show or hide everything with it in this layer",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.padding(start = 80.dp, end = 16.dp, bottom = 6.dp)
                    .background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(6.dp))
                    .clickable(onClickLabel = "Close", role = Role.Button) { hintClosed = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }

        /** [layer] and what's in it. [from]: the other map it's kept with; [mapShown] is false if that's hidden here as a whole. */
        fun LazyListScope.layerItems(layer: FeatureLayer, from: MapEntry? = null, mapShown: Boolean = true) {
            val shown = layer.visible && mapShown
            // Read out with its map, as several have a "My features".
            val spoken = if (from == null) layer.name else "${layer.name} from ${from.name}"
            // Another map's are one step in from that map.
            val indent = if (layer.map == null) 0.dp else 16.dp
            // Like this map's own, another map's drawn features have no menu.
            val hasMenu = layer.kind != LayerKind.DEFAULT
            // Newest first for drawn features, and for tracks, so the one being recorded is at the top.
            val items = byLayer[layer.id].orEmpty().let { list -> if (layer.kind == LayerKind.TRACKS || layer.kind.drawn) list.sortedByDescending { it.createdAt } else list }
            // Open by default if it holds drawn features, as this map's own are, or the track being recorded, so that's easy to find.
            val open = expanded[layer.id] ?: (layer.kind.drawn || items.any { it.id == recordingId })
            val lineFolders = if (hasMenu) Trails.groups(layer, items) else emptyMap()
            val icons = PointIcons.usage(items)
            val (inline, iconRow) = toggleLayout(layer.name, icons, buttons = listOf(lineFolders.isNotEmpty(), true, hasMenu).count { it }, open = open, indent = indent)
            item(key = "layer-${layer.id}") {
                ListItem(
                    // Only the text dims for a hidden layer; its controls stay at full strength.
                    headlineContent = {
                        Text(
                            layer.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.alpha(if (shown) 1f else 0.6f),
                        )
                    },
                    supportingContent = {
                        Row(Modifier.alpha(if (shown) 1f else 0.6f), verticalAlignment = Alignment.CenterVertically) {
                            Text((if (shown) "" else "Hidden · ") + (if (layer.global && layer.name != FeatureLayer.DEFAULT_GLOBAL_NAME) "On all maps · " else "") + (if (layer.trails) "Trails · " else "") + itemsText(shown, items.count { it.id in shownIds }, items.size))
                            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(18.dp))
                        }
                    },
                    leadingContent = {
                        // Unticked while its map's group is, as it doesn't show: ticking it shows both.
                        Checkbox(
                            checked = shown,
                            onCheckedChange = { actions.onLayerVisible(layer, it) },
                            // A default layer has no colour of its own.
                            colors = if (layer.kind == LayerKind.DEFAULT) CheckboxDefaults.colors() else Color(layer.color).let { c ->
                                CheckboxDefaults.colors(
                                    checkedColor = c,
                                    uncheckedColor = c,
                                    checkmarkColor = contentColorOn(c),
                                )
                            },
                            modifier = Modifier.semantics { contentDescription = "Show $spoken" },
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (icons.isNotEmpty() && !iconRow) Toggles(spoken, items, icons, inline) { expanded[layer.id] = true }
                            if (lineFolders.isNotEmpty()) {
                                SmallIconButton(
                                    Icons.Filled.Hiking, "Trail distance with $spoken",
                                    tint = if (layer.trails) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    state = if (layer.trails) "On" else "Off",
                                ) {
                                    // Lines in folders: choose which; otherwise it's all of them.
                                    if (lineFolders.keys == setOf("")) actions.onLayerTrails(layer, !layer.trails, null) else lock.unlocked { choosingTrails = layer }
                                }
                            }
                            SmallIconButton(Icons.Filled.CenterFocusStrong, "Show $spoken on map") { actions.onShowLayer(layer) }
                            // The rest in a menu, so the name keeps its room on narrow screens.
                            if (hasMenu) Box {
                                var menu by remember { mutableStateOf(false) }
                                SmallIconButton(Icons.Filled.MoreVert, "More for $spoken") { menu = true }
                                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                    // Only imported files: recorded tracks always stay on all maps (new recordings
                                    // are saved there), trail layers stay with their map, and drawn features each have their own choice.
                                    if (layer.kind == LayerKind.IMPORTED) DropdownMenuItem(
                                        text = { Text("Keep with all maps") },
                                        leadingIcon = { Icon(Icons.Filled.Public, null) },
                                        trailingIcon = { if (layer.global) Icon(Icons.Filled.Check, null) },
                                        modifier = Modifier.semantics { stateDescription = if (layer.global) "On" else "Off" },
                                        onClick = { menu = false; actions.onLayerGlobal(layer, !layer.global) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Rename") },
                                        leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                                        onClick = { menu = false; lock.unlocked { renaming = layer } },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete") },
                                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                        onClick = {
                                            menu = false
                                            deleting = deleteLayerQuestion(layer, layerSize(layer), from?.name) to { actions.onDeleteLayer(layer) }
                                        },
                                    )
                                }
                            }
                        }
                    },
                    colors = transparent,
                    modifier = Modifier
                        .clickable(onClickLabel = if (open) "Collapse" else "Expand") { expanded[layer.id] = !open }
                        .padding(start = indent)
                        .semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
                )
            }
            if (iconRow) item(key = "icons-${layer.id}") { TogglesRow(spoken, items, icons, indent) }
            if (hinting && hintFor == layer.id) item(key = "hint-${layer.id}") { Hint() }
            if (open) items(items, key = { it.id }) { FeatureRow(it, layerVisible = shown, indent = indent) }
        }

        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            // One line: the choice, credits and see-through are in a dialog, so they don't crowd the layers.
            item(key = "basemap") {
                val percent = (seeThrough * 100).roundToInt()
                ListItem(
                    headlineContent = { Text("Background map", style = MaterialTheme.typography.titleSmall) },
                    supportingContent = {
                        Text(
                            when {
                                basemap == null -> "None"
                                canSeeThrough && percent > 0 -> "${basemap.label} · $percent% through the map"
                                else -> basemap.label
                            },
                        )
                    },
                    leadingContent = { Icon(Icons.Filled.Map, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    colors = transparent,
                    modifier = Modifier.clickable(onClickLabel = "Change", role = Role.Button) { choosingBasemap = true },
                )
            }
            val mineOpen = expanded["mine"] != false
            val mineIcons = PointIcons.usage(mine)
            val mineLayer = layers.find { it.kind == LayerKind.DEFAULT } ?: FeatureLayer.default()
            val mineAlpha = if (mineLayer.visible || mine.isEmpty()) 1f else 0.6f
            // While there are no drawn features here at all, one line says how to add some.
            val mineName = if (mine.isEmpty()) "My features" else mineLayer.name
            val (mineInline, mineRow) = toggleLayout(mineName, mineIcons, buttons = 0, open = mineOpen)
            if (mine.isNotEmpty() || layers.none { it.kind == LayerKind.DEFAULT_GLOBAL }) item(key = "mine") {
                ListItem(
                    headlineContent = { Text(mineName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.alpha(mineAlpha)) },
                    supportingContent = {
                        if (mine.isEmpty()) {
                            Text("Add points, lines and areas with the + button")
                        } else {
                            // The open/closed arrow beside the count, as for the imported layers.
                            Row(Modifier.alpha(mineAlpha), verticalAlignment = Alignment.CenterVertically) {
                                Text((if (mineLayer.visible) "" else "Hidden · ") + itemsText(mineLayer.visible, mine.count { it.id in shownIds }, mine.size))
                                Icon(if (mineOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(18.dp))
                            }
                        }
                    },
                    leadingContent = {
                        if (mine.isEmpty()) {
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Layers, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        } else {
                            Checkbox(
                                checked = mineLayer.visible,
                                onCheckedChange = { actions.onLayerVisible(mineLayer, it) },
                                modifier = Modifier.semantics { contentDescription = "Show $mineName" },
                            )
                        }
                    },
                    trailingContent = if (mineIcons.isNotEmpty() && !mineRow) ({ Toggles(mineName, mine, mineIcons, mineInline) { expanded["mine"] = true } }) else null,
                    colors = transparent,
                    modifier = if (mine.isEmpty()) Modifier else Modifier
                        .clickable(onClickLabel = if (mineOpen) "Collapse" else "Expand") { expanded["mine"] = !mineOpen }
                        .semantics { stateDescription = if (mineOpen) "Expanded" else "Collapsed" },
                )
            }
            if (mineRow) item(key = "mine-icons") { TogglesRow(mineName, mine, mineIcons) }
            if (hinting && hintFor == "mine") item(key = "mine-hint") { Hint() }
            if (mineOpen) items(mine, key = { it.id }) { FeatureRow(it, layerVisible = mineLayer.visible) }
            for (layer in layers.filter { it.kind != LayerKind.DEFAULT && it.map == null }) layerItems(layer)
            for (map in nearbyMaps) {
                val theirs = layers.filter { it.map == map.id }
                val all = theirs.flatMap { byLayer[it.id].orEmpty() }
                val key = "from-${map.id}"
                val open = expanded[key] == true
                val shown = nearbyShown(map)
                item(key = key) {
                    ListItem(
                        headlineContent = {
                            Text("From ${map.name}", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.alpha(if (shown) 1f else 0.6f))
                        },
                        supportingContent = {
                            Row(Modifier.alpha(if (shown) 1f else 0.6f), verticalAlignment = Alignment.CenterVertically) {
                                // Unlike a hidden layer's, its trails aren't used either.
                                val hidden = if (shown) "" else if (Trails.features(theirs, all).isEmpty()) "Hidden · " else "Hidden, trails not used · "
                                Text(hidden + (if (map.archived) "Archived · " else "") + itemsText(shown, all.count { it.id in shownIds }, all.size))
                                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(18.dp))
                            }
                        },
                        leadingContent = {
                            Checkbox(
                                checked = shown,
                                onCheckedChange = { actions.onNearbyMapVisible(map, it) },
                                modifier = Modifier.semantics { contentDescription = "Show what's from ${map.name} on this map" },
                            )
                        },
                        colors = transparent,
                        modifier = Modifier
                            .clickable(onClickLabel = if (open) "Collapse" else "Expand") { expanded[key] = !open }
                            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
                    )
                }
                if (open) theirs.forEach { layerItems(it, from = map, mapShown = shown) }
            }
            for (note in nearbyNotes) item {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        }
    }

    if (choosingBasemap) {
        AlertDialog(
            onDismissRequest = { choosingBasemap = false },
            title = { Text("Background map") },
            text = {
                (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> SideEffect { w.setDimAmount(0f) } }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    // "OpenStreetMap" doesn't fit a segmented button; the list has room for full names.
                    val segmented = basemaps.size <= 2
                    val choices = listOf(null to "None") + basemaps.map { it to if (segmented && it == BasemapSource.OSM) "OSM" else it.label }
                    if (segmented) {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            choices.forEachIndexed { i, (source, label) ->
                                SegmentedButton(
                                    selected = basemap == source,
                                    onClick = { actions.onBasemap(source) },
                                    shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                                    // No check mark: the fill shows the choice, and "Satellite" needs the room.
                                    icon = {},
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    } else {
                        // With sources added in Settings there are too many for one row of buttons.
                        Column(Modifier.selectableGroup()) {
                            for ((source, label) in choices) {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .selectable(selected = basemap == source, role = Role.RadioButton) { actions.onBasemap(source) }
                                        .heightIn(min = 48.dp)
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = basemap == source, onClick = null)
                                    Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
                                }
                            }
                        }
                    }
                    if (basemap != null) {
                        Text(
                            "Online. Areas you've viewed are kept for a while and may show offline; others won't.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                basemap.credit,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            basemap.creditUrl?.let { url ->
                                IconButton(onClick = { uriHandler.openUri(url) }) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, "${basemap.label} credits and licence")
                                }
                            }
                        }
                    }
                    if (basemap != null && canSeeThrough) {
                        // How much of the background shows through this PDF's paper colour.
                        val percent = "${(seeThrough * 100).roundToInt()}%"
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Show background through map", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(percent, style = MaterialTheme.typography.bodyMedium)
                        }
                        Slider(
                            value = seeThrough,
                            onValueChange = actions.onSeeThrough,
                            onValueChangeFinished = actions.onSeeThroughDone,
                            // 5% steps, without the 19 tick dots they'd draw.
                            steps = 19,
                            colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                            modifier = Modifier.semantics {
                                contentDescription = "Show background through map"
                                stateDescription = percent
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingBasemap = false }) { Text("Done") } },
        )
    }

    renaming?.let { layer ->
        RenameDialog("Rename layer", layer.name, onRename = { actions.onRenameLayer(layer, it); renaming = null }, onDismiss = { renaming = null })
    }

    choosingTrails?.let { layer ->
        val folders = Trails.groups(layer, features)
        var ticked by remember(layer.id) {
            mutableStateOf(layer.trailGroups?.intersect(folders.keys) ?: if (layer.trails) folders.keys else Trails.suggested(folders.keys))
        }
        AlertDialog(
            onDismissRequest = { choosingTrails = null },
            title = { Text("Trail distance") },
            text = {
                Column {
                    Text("Lines in the ticked folders count as trails when you find a route.")
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                        for ((folder, count) in folders) {
                            val on = folder in ticked
                            Row(
                                Modifier.fillMaxWidth()
                                    .toggleable(on, role = Role.Checkbox) { ticked = if (it) ticked + folder else ticked - folder }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(on, onCheckedChange = null)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(folder.ifEmpty { "Not in a folder" })
                                    Text(
                                        if (count == 1) "1 line" else "$count lines",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = ticked.isNotEmpty(), onClick = {
                    actions.onLayerTrails(layer, true, ticked.takeIf { it != folders.keys })
                    choosingTrails = null
                }) { Text("Use") }
            },
            dismissButton = {
                Row {
                    if (layer.trails) TextButton(onClick = { actions.onLayerTrails(layer, false, null); choosingTrails = null }) { Text("Turn off") }
                    TextButton(onClick = { choosingTrails = null }) { Text("Cancel") }
                }
            },
        )
    }

    deleting?.let { (question, apply) ->
        ConfirmDeleteDialog(question.title, question.text, onDelete = { apply(); deleting = null }, onDismiss = { deleting = null })
    }
}

/** Black or white, whichever reads better on [c]. */
private fun contentColorOn(c: Color) = if (c.luminance() > 0.5f) Color.Black else Color.White

internal fun countText(n: Int) = if (n == 1) "1 item" else "$n items"

/** How many are in a layer or a map's group, and how many of them are drawn if it's [ticked] and yet not all are. */
internal fun itemsText(ticked: Boolean, shown: Int, count: Int) = if (!ticked || shown == count) countText(count) else "$shown of $count shown"

/** Compact icon button so a row of actions leaves room for the name. */
@Composable
private fun SmallIconButton(
    icon: ImageVector,
    description: String,
    tint: Color = LocalContentColor.current,
    /** For a button that shows a setting: read out after its description. */
    state: String? = null,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp).then(if (state != null) Modifier.semantics { stateDescription = state } else Modifier),
    ) { Icon(icon, description, Modifier.size(20.dp), tint = tint) }
}
