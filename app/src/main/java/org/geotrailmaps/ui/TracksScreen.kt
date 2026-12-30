package org.geotrailmaps.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.HiddenWhileLocked
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureLayer
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.MapEntry
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.data.Units
import org.geotrailmaps.track.RawPositions
import org.geotrailmaps.track.TrackRecorder
import org.geotrailmaps.ui.map.ActivityBar
import org.geotrailmaps.ui.map.LiveRouteDetails
import org.geotrailmaps.ui.map.rememberRecordingControls
import org.geotrailmaps.ui.map.AlertEditing
import org.geotrailmaps.ui.map.FeatureEditSheet
import org.geotrailmaps.ui.map.SwitchTrackDialog
import org.geotrailmaps.ui.map.FeatureIcon
import org.geotrailmaps.ui.map.canContinue
import org.geotrailmaps.ui.map.trackSheetFor
import org.geotrailmaps.ui.map.ViewOn
import org.geotrailmaps.ui.map.summary
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.data.Trails
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import org.geotrailmaps.ui.map.featureMaps
import org.geotrailmaps.data.CoordinateFormat
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import org.geotrailmaps.ui.map.countText
import org.geotrailmaps.ui.map.DeleteQuestion
import org.geotrailmaps.ui.map.deleteQuestion
import java.text.DateFormat
import java.util.Date

/**
 * "Tracks & features": the recording, and every global layer (recorded tracks, layers shown on all maps, and last,
 * as there can be many, features drawn to show on all maps), whether
 * or not a map shows them: the one place to find a track whose map was deleted. Each track can be
 * shown or hidden, renamed, downloaded or deleted from its row; tapping it opens the same sheet as
 * on a map, with the maps it can be viewed on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TracksScreen(
    library: MapLibrary,
    settings: Settings,
    maps: List<MapEntry>,
    onRequestLocationPermission: () -> Unit,
    /** Opens map (first) zoomed to feature (second). */
    onShowOn: (String, String) -> Unit,
    onBack: () -> Unit,
) {
    HiddenWhileLocked(onBack)
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val global by library.global.collectAsState()
    val recording by TrackRecorder.state.collectAsState()
    val units by settings.units.collectAsState()
    val format by settings.coordinateFormat.collectAsState()
    /** Continue pressed while another track is recording or paused: confirmed, as that one stops. */
    var switchingTo by remember { mutableStateOf<Feature?>(null) }
    // Stopped from the notification.
    LaunchedEffect(recording.status) {
        if (recording.status == TrackRecorder.Status.IDLE) switchingTo = null
    }
    var editingId by remember { mutableStateOf<String?>(null) }
    /** Whose Alert is being edited. */
    var alertFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Feature?>(null) }
    var exportingTrack by remember { mutableStateOf<String?>(null) }
    /** The sections closed by tapping their headings, so what's under a long one is easy to get to. */
    val closed = remember { mutableStateMapOf<String, Boolean>() }
    var deleting by remember { mutableStateOf<Pair<DeleteQuestion, () -> Unit>?>(null) }

    // The track being recorded with its points so far (the stored copy is brought up to date every so often).
    val features = remember(global, recording) {
        global.features.map { f ->
            if (f.id != recording.trackId) f
            else f.copy(points = recording.points, track = recording.trackData())
        }
    }
    val layers = global.layers.filter { l -> !l.kind.drawn || features.any { it.layerId == l.id } }.sortedBy { it.kind.drawn }
    val byLayer = remember(features) { features.groupBy { it.layerId }.mapValues { (_, v) -> v.sortedByDescending { it.createdAt } } }

    fun show(text: String, duration: SnackbarDuration = SnackbarDuration.Short) = scope.launch {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(text, duration = duration)
    }

    fun setVisible(f: Feature, visible: Boolean) = library.updateGlobal { d -> d.withFeature(f.id) { it.copy(visible = visible) } }

    val controls = rememberRecordingControls(showMessage = { text, duration -> show(text, duration) }, onRequestLocationPermission = onRequestLocationPermission)
    val liveOn = LiveChecks.live.collectAsState().value != null
    var showLive by remember { mutableStateOf(false) }

    /** Records more onto [f], as from its sheet on a map. Tracks here are all on every map already. */
    fun continueTrack(f: Feature) {
        controls.begin(from = f, started = "Continuing \"${f.name}\".")
    }

    fun requestContinue(f: Feature) {
        if (recording.status != TrackRecorder.Status.IDLE) switchingTo = f else continueTrack(f)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tracks & features") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            // Navigating shows here too, beside the recording.
            if (recording.status != TrackRecorder.Status.IDLE || liveOn) {
                item(key = "activity") {
                    ActivityBar(controls, units, onOpenRoute = { showLive = true }, onOpenTrack = { editingId = recording.trackId })
                    HorizontalDivider()
                }
            }
            item(key = "about") {
                Text(
                    "Tracks you record, and what you keep with all maps. Everything else is in its map's Layers.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            if (layers.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nothing here yet.",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
            }
            for (layer in layers) {
                val inLayer = byLayer[layer.id].orEmpty()
                val open = closed[layer.id] != true
                item(key = "layer-${layer.id}") {
                    LayerHeader(layer, inLayer.size, open, onOpen = { closed[layer.id] = open }) {
                        deleting = DeleteQuestion(
                            "Delete \"${layer.name}\" and its ${countText(inLayer.size)} from every map?",
                            "This can't be undone. Export anything you want to keep first.",
                        ) to {
                            LiveChecks.featuresDeleted(inLayer.map { it.id })
                            library.updateGlobal { it.removeLayer(layer.id) }
                        }
                    }
                }
                if (open) items(inLayer, key = { it.id }) { f ->
                    val count = remember(f.points, maps) { featureMaps(f, maps, null).size }
                    TrackRow(
                        f = f,
                        isTrack = f.isTrack,
                        units = units,
                        format = format,
                        mapCount = count,
                        recording = if (f.id == recording.trackId) recording.status == TrackRecorder.Status.RECORDING else null,
                        onOpen = { editingId = f.id },
                        onVisible = { setVisible(f, it) },
                        onContinue = if (canContinue(f, recording.trackId)) ({ requestContinue(f) }) else null,
                        onRename = { renaming = f },
                        onExport = { exportingTrack = f.id },
                        onDelete = {
                            deleting = deleteQuestion(f, f.id == recording.trackId, onAllMaps = true) to {
                                LiveChecks.featuresDeleted(listOf(f.id))
                                library.updateGlobal { it.removeFeature(f.id) }
                            }
                        },
                    )
                }
                item(key = "divider-${layer.id}") { HorizontalDivider() }
            }
        }
    }

    AlertEditing(features.find { it.id == alertFor }, map = null, settings, controls) { alertFor = null }
    features.find { it.id == editingId }?.let { f ->
        val layer = global.layers.find { it.id == f.layerId }
        FeatureEditSheet(
            featureNames = library::featureNames,
            feature = f,
            onAllMaps = true,
            units = units,
            format = format,
            layerName = layer?.name,
            // Navigating needs a map to navigate on.
            onNavigate = null,
            // Not for a track being recorded: it's always where you are.
            onAlert = if (f.id != recording.trackId || recording.status == TrackRecorder.Status.PAUSED) ({ alertFor = f.id }) else null,
            onContinueTrack = if (canContinue(f, recording.trackId)) ({ requestContinue(f) }) else null,
            trailByLayer = Trails.byLayer(f, layer),
            onTrail = if (f.type == FeatureType.LINE) ({ on -> library.updateGlobal { d -> d.withFeature(f.id) { it.copy(trail = on) } } }) else null,
            settings = settings,
            // Only what the sheet changes: a track's points are the recorder's while it records.
            onSave = { e ->
                library.updateGlobal { d ->
                    d.withFeature(f.id) {
                        it.copy(name = e.name, notes = e.notes, color = e.color, opacity = e.opacity, visible = e.visible, icon = e.icon, time = e.time)
                    }
                }
            },
            onDelete = {
                LiveChecks.featuresDeleted(listOf(f.id))
                library.updateGlobal { it.removeFeature(f.id) }
            },
            onDismiss = { editingId = null },
            track = trackSheetFor(
                f, layer, recording,
                onPauseResume = controls::pauseOrResume,
                onStop = controls::requestStop,
                onVisible = { setVisible(f, it) },
                onDownload = { exportingTrack = f.id },
            ),
            // For everything here, not only tracks: this may be the one place it's listed.
            viewOn = ViewOn(remember(f.points, maps) { featureMaps(f, maps, null) }) { m -> onShowOn(m.id, f.id) },
        )
    }

    switchingTo?.let { to ->
        SwitchTrackDialog(
            current = global.features.find { it.id == recording.trackId }?.name ?: "The current track",
            continuing = to.name,
            onConfirm = {
                switchingTo = null
                controls.stopThen { library.global.value.features.find { it.id == to.id }?.let(::continueTrack) }
            },
            onDismiss = { switchingTo = null },
        )
    }

    controls.Dialogs()
    LiveRouteDetails(showLive, library, controls, units, format, onShow = null, onDismiss = { showLive = false })

    renaming?.let { f ->
        RenameDialog(
            if (f.isTrack) "Rename track" else "Rename feature", f.name,
            onRename = { name ->
                library.updateGlobal { d -> d.withFeature(f.id) { it.copy(name = name) } }
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }

    // Looked up each time, so a track that changes while the dialog is open is exported as it is then.
    exportingTrack?.let { id ->
        val track = features.firstOrNull { it.id == id }
        val layer = global.layers.firstOrNull { it.id == track?.layerId }
        // Deleted meanwhile: nothing to show.
        if (track == null || layer == null) return@let
        val hasRaw = remember(id) { RawPositions.exists(id) }
        ExportDialog(
            defaultName = track.name,
            features = listOf(track),
            layers = listOf(layer),
            // This screen lists every global layer, so this can be a point or area too.
            title = if (track.isTrack) "Download track" else "Download feature",
            // GPX suits a track; KML keeps a point's icon and an area's shape.
            defaultKml = !track.isTrack,
            onDownload = { name, kml, chosen ->
                exportingTrack = null
                scope.launch {
                    val written = exportAndShare(context, name, chosen, listOf(layer), kml) { text ->
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(text, "Share", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed
                    }
                    if (!written) show("Couldn't export \"${track.name}\". Storage may be full.")
                }
            },
            onDismiss = { exportingTrack = null },
            onDownloadRaw = if (hasRaw) ({ name ->
                exportingTrack = null
                scope.launch {
                    val written = exportRawPositionsAndShare(context, name, id) { text ->
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(text, "Share", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed
                    }
                    if (!written) show("Couldn't export the raw GPS positions of \"${track.name}\". Storage may be full.")
                }
            }) else null,
        )
    }

    deleting?.let { (question, apply) ->
        ConfirmDeleteDialog(question.title, question.text, onDelete = { apply(); deleting = null }, onDismiss = { deleting = null })
    }
}

@Composable
private fun LayerHeader(layer: FeatureLayer, count: Int, open: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    ListItem(
        headlineContent = { Text(layer.name, style = MaterialTheme.typography.titleSmall) },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(countText(count))
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(18.dp))
            }
        },
        trailingContent = { IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete ${layer.name}") } },
        modifier = Modifier
            .clickable(onClickLabel = if (open) "Collapse" else "Expand", onClick = onOpen)
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
    )
}

@Composable
private fun TrackRow(
    f: Feature,
    /** A track: dated, with its length; anything else (from a layer shown on all maps) shows its summary. */
    isTrack: Boolean,
    units: Units,
    format: CoordinateFormat,
    /** How many maps it's on or near. */
    mapCount: Int,
    /** For the track being recorded: true while recording, false while paused; null otherwise. */
    recording: Boolean?,
    onOpen: () -> Unit,
    onVisible: (Boolean) -> Unit,
    /** Records more onto it; null where it can't be continued. */
    onContinue: (() -> Unit)?,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    // A sum over every point: not redone each time the screen recomposes (every GPS fix while recording).
    val length = remember(f.points, f.track) { f.length }
    var menu by remember { mutableStateOf(false) }
    val started = f.track?.times?.firstOrNull { it != null } ?: f.time ?: f.createdAt
    // Hidden tracks: the text dims, the controls stay at full strength.
    val textAlpha = if (f.visible) 1f else 0.6f
    ListItem(
        modifier = Modifier.clickable(onClickLabel = "Open", onClick = onOpen).padding(start = 4.dp),
        leadingContent = {
            Checkbox(
                checked = f.visible,
                onCheckedChange = onVisible,
                colors = Color(f.color).let { c -> CheckboxDefaults.colors(checkedColor = c, uncheckedColor = MaterialTheme.colorScheme.outline) },
                modifier = Modifier.semantics { contentDescription = "Show ${f.name}" },
            )
        },
        headlineContent = {
            Row(Modifier.alpha(textAlpha), verticalAlignment = Alignment.CenterVertically) {
                // Points and areas from layers shown on all maps are listed here too: say which is which.
                // A track shows its icon, if it has one.
                if (!isTrack || f.icon != null) {
                    FeatureIcon(f.type, f.icon, Color(f.color), 16.dp)
                    Spacer(Modifier.size(6.dp))
                }
                Text(f.name)
            }
        },
        supportingContent = {
            Column(Modifier.alpha(textAlpha)) {
                Text(
                    if (!isTrack) f.summary(units, format)
                    else listOfNotNull(
                        when (recording) { true -> "Recording"; false -> "Paused"; null -> null },
                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(started)),
                        Formats.distance(length, units),
                    ).joinToString(" · "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when (mapCount) {
                        // Where it is, not where it's shown: its layer may be hidden there.
                        0 -> "Not on or near any map"
                        1 -> "On or near 1 map"
                        else -> "On or near $mapCount maps"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Options for ${f.name}") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (onContinue != null) DropdownMenuItem(text = { Text("Continue recording") }, onClick = { menu = false; onContinue() })
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Download…") }, enabled = f.points.isNotEmpty(), onClick = { menu = false; onExport() })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                }
            }
        },
    )
}
