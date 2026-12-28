package org.geotrailmaps.ui.map

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import org.geotrailmaps.data.CoordinateFormat
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.data.Units
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.live.LiveRoute
import org.geotrailmaps.live.RecentEvent
import org.geotrailmaps.live.status
import org.geotrailmaps.track.TrackRecorder
import org.geotrailmaps.ui.RenameDialog

/**
 * What's running, with Pause and Stop: the status row of a Live Route (beside the track, while
 * there's one), or the recording bar. The same on My Maps and Tracks as on a map. [showTrack]:
 * whether a recording here belongs in it. [showRoute]: false while the navigation sheet shows it instead.
 */
@Composable
fun ActivityBar(
    controls: RecordingControls,
    units: Units,
    onOpenRoute: () -> Unit,
    onOpenTrack: () -> Unit,
    showTrack: Boolean = true,
    showRoute: Boolean = true,
) {
    val live by LiveChecks.live.collectAsState()
    val recording by TrackRecorder.state.collectAsState()
    val track = recording.takeIf { showTrack && it.status != TrackRecorder.Status.IDLE }
    val l = live.takeIf { showRoute }
    when {
        l != null -> LiveStatusRow(
            status = l.status(),
            track = track,
            units = units,
            onOpenRoute = onOpenRoute,
            onPauseResume = controls::pauseOrResumeRoute,
            onStop = { LiveChecks.stopAsked.value = true },
            onOpenTrack = onOpenTrack,
        )
        track != null -> RecordingBar(
            state = track,
            units = units,
            onPauseResume = controls::pauseOrResume,
            onStop = controls::requestStop,
            onOpen = onOpenTrack,
        )
    }
}

/**
 * The Live Route's details, while [open], wherever they're opened from. [onShow] shows a recent
 * event on the map; null where there's no map. [beforeSave]: as for [SaveRouteDialog].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveRouteDetails(
    open: Boolean,
    library: MapLibrary,
    controls: RecordingControls,
    units: Units,
    format: CoordinateFormat,
    onShow: ((RecentEvent) -> Unit)?,
    onDismiss: () -> Unit,
    beforeSave: () -> Boolean = { true },
) {
    val live by LiveChecks.live.collectAsState()
    val recent by LiveChecks.recent.collectAsState()
    val canUndo by LiveChecks.canUndo.collectAsState()
    var saving by remember { mutableStateOf<LiveRoute?>(null) }
    val details = live
    if (open && details != null) {
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LiveRoutePane(
                live = details,
                status = details.status(),
                units = units,
                format = format,
                recent = recent.filter { it.route == details.id },
                canUndo = canUndo,
                maxHeight = (LocalConfiguration.current.screenHeightDp * 0.6f).dp,
                // Closed first, as it would cover the message.
                onPauseResume = { onDismiss(); controls.pauseOrResumeRoute() },
                onMute = LiveChecks::setMuted,
                onStop = { onDismiss(); LiveChecks.stopAsked.value = true },
                onMove = LiveChecks::moveStop,
                onRemove = { i ->
                    // The last one left asks to stop navigating: closed first, so the question isn't behind it.
                    if (details.route.stops.size - details.progress.next == 1) onDismiss()
                    LiveChecks.removeStop(i)
                },
                onUndo = LiveChecks::undo,
                // There's no map here to add one on.
                onAddStop = null,
                onSave = { onDismiss(); saving = details.route },
                onShow = onShow,
                onPreview = { _, _ -> },
                onClose = null,
            )
        }
    }
    saving?.let { route -> SaveRouteDialog(route, library, controls, beforeSave) { saving = null } }
}

/** Names [route], then saves it in Saved routes: before Start or after. Nothing is saved if [beforeSave] is false. [showsHere]: whether the open map will show it; if not, the user is told where it is. */
@Composable
fun SaveRouteDialog(
    route: LiveRoute,
    library: MapLibrary,
    controls: RecordingControls,
    beforeSave: () -> Boolean = { true },
    showsHere: (Feature) -> Boolean = { true },
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    RenameDialog(
        title = "Save route",
        initial = remember(route) { defaultRouteName() },
        confirm = "Save",
        onRename = { name ->
            onDone()
            if (!beforeSave()) return@RenameDialog
            val (line, saved) = saveAsLine(library, route, name)
            scope.launch {
                if (!saved.await()) return@launch
                val text = "Saved \"${line.name}\" in Saved routes."
                if (showsHere(line)) controls.show(text)
                else controls.show("$text It isn't near this map: find it in Tracks.", SnackbarDuration.Long)
            }
        },
        onDismiss = onDone,
    )
}
