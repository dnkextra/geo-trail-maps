package org.geotrailmaps.ui.map

import android.os.SystemClock
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableLongStateOf
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.live.Follow
import org.geotrailmaps.live.LiveRoute
import org.geotrailmaps.live.MAX_ACCURACY_M
import org.geotrailmaps.live.RecentEvent
import org.geotrailmaps.live.RoutePlan
import org.geotrailmaps.live.Shape
import org.geotrailmaps.live.plannedWay
import org.geotrailmaps.live.parts
import org.geotrailmaps.live.status
import org.geotrailmaps.live.toLiveRoute
import org.geotrailmaps.track.RawPositions
import org.geotrailmaps.track.TrackRecorder
import kotlin.math.hypot
import kotlin.math.atan2
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import android.location.Location
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import org.geotrailmaps.data.nearbyBox
import org.geotrailmaps.data.defaultName
import org.geotrailmaps.data.exportedByDefault
import org.geotrailmaps.data.movesAlone
import org.geotrailmaps.data.nearbyMapOf
import org.geotrailmaps.data.unreadMapsText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.geotrailmaps.data.CoordinateFormat
import org.geotrailmaps.LocalScreenLock
import org.geotrailmaps.justAdded
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureImport
import org.geotrailmaps.data.FeatureImportException
import org.geotrailmaps.data.ImportContents
import org.geotrailmaps.data.FeatureLayer
import org.geotrailmaps.data.LayerKind
import org.geotrailmaps.data.Trails
import org.geotrailmaps.data.displayName
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.data.CoordinateParser
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.MapEntry
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.MapFeatures
import org.geotrailmaps.data.Units
import org.geotrailmaps.ui.RouteNoticeDialog
import org.geotrailmaps.ui.ExportDialog
import org.geotrailmaps.ui.exportAndShare
import org.geotrailmaps.ui.exportRawPositionsAndShare
import org.geotrailmaps.data.overlaps
import org.geotrailmaps.geo.GeoReference
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.PagePoint
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.geo.TrailRoute
import org.geotrailmaps.geo.normalizeDegrees
import org.geotrailmaps.location.LocationTracker
import org.geotrailmaps.render.MapLabel
import org.geotrailmaps.render.BasemapSource
import org.geotrailmaps.render.BasemapTiles
import org.geotrailmaps.ui.SettingsScreen
import org.geotrailmaps.ui.theme.MapStyle

@Composable
fun MapScreen(
    entry: MapEntry,
    library: MapLibrary,
    settings: Settings,
    tracker: LocationTracker,
    basemap: BasemapTiles,
    /** All imported maps, to suggest the one you're standing on. */
    allMaps: List<MapEntry>,
    onOpenMap: (String) -> Unit,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    onBack: () -> Unit,
    /** Opens map (first) zoomed to feature (second), from its list of maps. */
    onShowOn: (String, String) -> Unit = { m, _ -> onOpenMap(m) },
    /** A feature to zoom to once the map is open; [onFocused] when done. */
    focusFeatureId: String? = null,
    onFocused: () -> Unit = {},
    /** The open map sets it to how it saves itself before something is added (see saveArea). */
    saveOpenArea: MutableState<() -> Boolean>,
) {
    val context = LocalContext.current
    // Opening a large PDF can take a while, so do it off the main thread.
    val opened by produceState<Result<MapSession>?>(null, entry.id) {
        var result: Result<MapSession>? = null
        try {
            // Assigned inside the IO block so `finally` can close it even if we're cancelled on return.
            withContext(Dispatchers.IO) { result = runCatching { MapSession(entry, library) } }
            value = result
            awaitCancellation()
        } finally {
            result?.getOrNull()?.close()
        }
    }
    val result = opened
    val session = result?.getOrNull()
    when {
        result == null -> {
            BackHandler(onBack = onBack)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        session == null -> LaunchedEffect(Unit) {
            Toast.makeText(context, "Couldn't open this map file.", Toast.LENGTH_LONG).show()
            onBack()
        }
        // Its own state for each map: nothing picked, measured or drawn carries over to the next.
        else -> key(session) { MapContent(session, settings, tracker, basemap, allMaps, onOpenMap, hasLocationPermission, onRequestLocationPermission, onBack, onShowOn, focusFeatureId, onFocused, saveOpenArea) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MapContent(
    session: MapSession,
    settings: Settings,
    tracker: LocationTracker,
    basemap: BasemapTiles,
    allMaps: List<MapEntry>,
    onOpenMap: (String) -> Unit,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    onBack: () -> Unit,
    onShowOn: (String, String) -> Unit,
    focusFeatureId: String?,
    onFocused: () -> Unit,
    saveOpenArea: MutableState<() -> Boolean>,
) {
    val context = LocalContext.current
    // A local, so DrawScope.density inside the map can't shadow it.
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val lock = LocalScreenLock.current
    val snackbar = remember { SnackbarHostState() }
    val keyboard = LocalSoftwareKeyboardController.current
    val haptics = LocalHapticFeedback.current
    val imeVisible = WindowInsets.isImeVisible
    val entry = session.entry
    val viewport = session.viewport
    val geo = entry.geo
    val proj = remember(geo, viewport) { geo?.let { MapProjection(it, viewport) } }

    val location by tracker.location.collectAsState()
    // Read only in effects and drawing, so the screen doesn't recompose with every turn.
    val heading by tracker.heading.collectAsState()
    val locationOn by tracker.enabled.collectAsState()
    val openLocationSettings = { lock.unlocked { context.startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } }
    val format by settings.coordinateFormat.collectAsState()
    val units by settings.units.collectAsState()
    // Each map keeps its own background; one opened before it had a choice gets the default from Settings.
    val defaultBasemap by settings.defaultBasemap.collectAsState()
    val basemaps by settings.basemaps.collectAsState()
    // A map whose custom source was since removed shows no background.
    val basemapSource = if (session.basemapChoice == null) defaultBasemap else basemaps.firstOrNull { it.id == session.basemapChoice }
    /** The tile credit shows on the map for a few seconds whenever the background map appears. */
    var showCredit by remember { mutableStateOf(false) }
    val myLatLon = location?.let { LatLon(it.latitude, it.longitude) }
    /** The library's copy: renamed, or an off-map area saved or grown since it opened. */
    val current = allMaps.find { it.id == entry.id } ?: entry
    val title = current.name
    val onMap = myLatLon != null && current.geo?.contains(myLatLon) == true
    val fixAgeSeconds = rememberFixAge(location)
    val stale = fixAgeSeconds != null && fixAgeSeconds > STALE_FIX_SECONDS
    /** As for buzzing, and recent. */
    val usableFix = !stale && location?.let { it.hasAccuracy() && it.accuracy <= MAX_ACCURACY_M } == true

    var following by remember { mutableStateOf(false) }
    /**
     * Heading-up: the map turns so the direction you face is at the top. Panning or turning
     * by hand ends it, leaving the map as turned. Searching, zooming to things and the tools
     * only stop [following]: the map keeps turning, about the middle of the screen. It holds
     * still, without leaving compass mode, while something is being placed or tapped out on
     * the map (see the heading effect).
     */
    var compass by remember { mutableStateOf(false) }
    /** The turn back to north up, cancelled if anything else turns the map meanwhile. */
    val northUp = remember { arrayOfNulls<Job>(1) }
    /** The bottom panel shows the search box (results float above it). */
    var searching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    /** Marked on the map: the coordinate gone to, or everywhere the text found is printed. */
    var searchPoints by remember { mutableStateOf(emptyList<LatLon>()) }
    /** Text on the map matching the search; null while looking, which starts once typing pauses. */
    val searchLabels by produceState<List<MapLabel>?>(null, session, searching, searchQuery) {
        value = null
        if (!searching || searchQuery.trim().length < 2) return@produceState
        delay(250)
        value = session.findLabels(searchQuery)
    }
    /** After search closes, the panel keeps riding the keyboard until it has slid away. */
    var holdForKeyboard by remember { mutableStateOf(false) }
    var keyboardShownWhileSearching by remember { mutableStateOf(false) }

    val recording by TrackRecorder.state.collectAsState()
    /** The global layers, where the track being recorded is saved. */
    val global by session.library.global.collectAsState()
    /** Track or Continue pressed while another track is recording or paused: confirmed, as that one stops. */
    var switchingTo by remember { mutableStateOf<TrackSwitch?>(null) }
    // The points so far, to tell whether a paused track is on this map.
    val liveLine = remember(recording.points, recording.segmentStarts) {
        Feature(
            type = FeatureType.LINE, name = "", points = recording.points, color = 0,
            track = recording.trackData(),
        )
    }

    /**
     * Recording shows on every map while it runs, but a paused track only on maps it's on:
     * elsewhere it's just a saved track, drawn where it overlaps.
     */
    val recordingHere = recording.status == TrackRecorder.Status.RECORDING ||
        recording.status == TrackRecorder.Status.PAUSED && (entry.id in TrackRecorder.recordedOn || remember(liveLine) {
            // By segment, so a map between two (e.g. under a flight) doesn't count.
            overlaps(liveLine, session.nearbyBox)
        })
    // The track being recorded is listed and drawn here with its points so far (see [MapSession.liveTrack]).
    val liveTrack = recording.trackId?.takeIf { recordingHere }?.let { id ->
        // Keyed on the whole state, so its time is current once paused too (the sheet saves it).
        remember(id, recording) {
            LiveTrack(id, recording.points, recording.trackData())
        }
    }
    SideEffect { session.liveTrack = liveTrack }

    /** A global layer about to come back to this map only: confirmed first, as other maps lose it. */
    var localizing by remember { mutableStateOf<FeatureLayer?>(null) }
    /** The notice about what routes can get wrong shows once, the first time any kind of route is used. */
    var routeNoticeShown by remember { mutableStateOf(settings.routeNoticeShown) }
    /** Bars hidden so the map fills the screen; a tap on empty map toggles it. */
    var chromeHidden by remember { mutableStateOf(false) }
    // Last measured bar heights, restored explicitly when the bars come back.
    val barHeights = remember { floatArrayOf(0f, 0f) }
    /** The + tool: a point aimed with the centre crosshair, or a line or area tapped out. */
    var adding by remember { mutableStateOf<AddMode?>(null) }
    val placing = adding == AddMode.POINT
    /** Navigate: tapping the Stops of a route, to save as a line or start as a Live Route. */
    var navigationPanelOpen by remember { mutableStateOf(false) }
    /** The Stops tapped (or Find route's, or a line's ends), and which legs keep a line's shape. */
    var plan by remember { mutableStateOf(RoutePlan()) }
    /** The plans before each change, to undo them. */
    val planHistory = remember { mutableStateListOf<RoutePlan>() }
    /** While a Stop is dragged (in the list or on the map): the plan as it would be. */
    var planPreview by remember { mutableStateOf<RoutePlan?>(null) }
    /** The list of Stops is open above the panel. */
    var planListOpen by remember { mutableStateOf(false) }
    /** The id of the Stop being dragged, in the plan, drawn bigger. */
    var draggedStop by remember { mutableStateOf<Int?>(null) }
    var pinGrab by remember { mutableStateOf(Offset.Zero) }
    /** That route starts where you are, rather than at its first Stop. Once Navigate is open, only the user changes it. */
    var fromMe by remember { mutableStateOf(false) }
    /** Along trails where there are any, or in straight lines. */
    var panelTrails by remember { mutableStateOf(true) }
    val live by LiveChecks.live.collectAsState()
    /** Features with an Alert get a bell. */
    val alertIds = LiveChecks.alerts.collectAsState().value.keys
    val radius by editingRadius.collectAsState()
    /** The Live Route's Stops and controls are open above the panel. */
    var showLive by remember { mutableStateOf(false) }
    /** Adding a Stop to the Live Route: a tap on the map adds it, then the Stops open again. */
    var addingLiveStop by remember { mutableStateOf(false) }
    /** The id of the Stop just added, marked in the list and on the map until the list closes. */
    var newStop by remember { mutableStateOf<Int?>(null) }
    /** The last Stop added while navigating (its id), and when. */
    var addedStop by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    /** When the Live Route's Stop [i] was added, if it was the last. */
    fun stopAdded(i: Int) = addedStop?.takeIf { (id, _) -> LiveChecks.live.value?.route?.stops?.getOrNull(i)?.id == id }?.second
    /** While one of the Live Route's Stops is dragged in its list: where it would go. */
    var livePreview by remember { mutableStateOf<RoutePlan?>(null) }
    /** The id of that Stop. */
    var liveDragged by remember { mutableStateOf<Int?>(null) }
    /** Waiting for a yes to replace the Live Route with this one. */
    var replacingWith by remember { mutableStateOf<LiveRoute?>(null) }
    /** Finding a route, to save or to navigate. */
    val routing = navigationPanelOpen
    /** Taps on the map add points: finding a route, adding a Stop to the Live Route, or drawing a line or area. */
    val tapping = routing || addingLiveStop || adding == AddMode.LINE || adding == AddMode.AREA
    val tapPoints = remember { mutableStateListOf<LatLon>() }
    val alongTrails = routing && panelTrails
    /** A spot long-pressed on the map, marked with a crosshair; its actions replace the toolbar. */
    var pressed by remember { mutableStateOf<LatLon?>(null) }
    /** Where a route from you starts: follows you, but not every bit of GPS jitter. */
    var routeStart by remember { mutableStateOf<LatLon?>(null) }
    /** "Find route" was just used: its route is brought into view once it's found. */
    var revealRoute by remember { mutableStateOf(false) }
    /** Adding trails (over Measure or Navigate, if it was open: it's back after). */
    var addingTrails by remember { mutableStateOf(false) }
    var trailMode by remember { mutableStateOf(TrailMode.DRAW) }
    // Nothing drawn or picked is saved until it's confirmed.
    var draft by remember { mutableStateOf(TrailDraft()) }
    val pendingCount = draft.count
    var confirmingClose by remember { mutableStateOf(false) }
    val mapLines by produceState<MapLines?>(null, session, addingTrails) { if (addingTrails) value = session.mapLines() }
    /** Lines of [mapLines] already picked, which can't be picked again. */
    val usedLines = remember(mapLines, session.pickedLineEnds) { mapLines?.indicesOf(session.pickedLineEnds).orEmpty() }
    /** Built the first time it's needed, again when the trail layers change; null until then. */
    val builtTrails by produceState<Pair<List<List<LatLon>>, TrailNetwork>?>(null, session, routing || live != null, session.trailLines) {
        if (routing || live != null) {
            // What it's built from, as the last one is kept while the next is built.
            val lines = session.trailLines
            value = lines to session.trailNetwork()
        }
    }
    val trailNetwork = builtTrails?.second
    /** While drawing: the trails plus those drawn but not yet confirmed, to snap onto. */
    val drawNetwork by produceState<TrailNetwork?>(null, session, addingTrails, session.trailLines, draft.finished) {
        if (addingTrails) value = session.trailNetwork(draft.finished.map { t -> t.map { it.at } })
    }
    /** What's shown: the plan, or while a Stop is dragged, how it would be. */
    val shownPlan = planPreview ?: plan
    val routePoints = if (navigationPanelOpen) listOfNotNull(routeStart.takeIf { fromMe }) + shownPlan.stops.map { it.at } else emptyList()
    // From where you are to the first Stop is found like any other leg.
    val routeShapes = if (navigationPanelOpen) (if (fromMe && routeStart != null) listOf<Shape?>(null) else emptyList()) + shownPlan.legShapes else emptyList()
    /** The route along trails or straight (and lines kept), with what it was found for: the points it goes through and their legs' shapes, whether along trails, and which trails. */
    val measureRoute by produceState<Pair<Triple<Pair<List<LatLon>, List<Shape?>>, Boolean, TrailNetwork?>, TrailRoute>?>(null, navigationPanelOpen, panelTrails, trailNetwork, routePoints, routeShapes) {
        val net = trailNetwork
        val key = Triple(routePoints to routeShapes, panelTrails, net)
        value = when {
            !navigationPanelOpen || routePoints.size < 2 -> null
            !panelTrails -> key to plannedWay(routePoints, routeShapes, null)
            net != null -> key to withContext(Dispatchers.Default) { plannedWay(routePoints, routeShapes, net) }
            else -> null
        }
    }
    /**
     * Only once it's found for the Stops and trails as they are now: until then, Save and Start wait.
     * When only where you are has moved, the way found from where you were stands in until the new
     * one is found, so the distance and buttons don't flicker with each fix.
     */
    val currentRoute = measureRoute?.takeIf { (key, _) ->
        val (way, trails, net) = key
        val (points, shapes) = way
        val onlyYouMoved = fromMe && routeStart != null && points.size == routePoints.size && points.drop(1) == routePoints.drop(1)
        (points == routePoints || onlyYouMoved) && shapes == routeShapes && trails == panelTrails && net === trailNetwork
    }?.takeIf { !panelTrails || builtTrails?.first == session.trailLines }?.second
    /** The Live Route as it would be with a Stop dragged in its list: from where you are, through the Stops ahead. */
    val livePreviewRoute by produceState<TrailRoute?>(null, livePreview, trailNetwork) {
        val ahead = livePreview
        val l = live
        value = if (ahead == null || l == null) null else {
            val legs = LiveChecks.trailsFor(l.route).legsFrom(l.at) // as it will be found once let go
            withContext(Dispatchers.Default) { plannedWay(listOf(l.at) + ahead.stops.map { it.at }, listOf(null) + ahead.legShapes, null, legs) }
        }
    }
    /** Highlighted on the map. */
    var selectedId by remember { mutableStateOf<String?>(null) }
    /** Open in the editor sheet. */
    var editingId by remember { mutableStateOf<String?>(null) }
    /** The one of those that can be changed even while the phone is locked: [justAdded], when it was opened. */
    var editableId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lock.locked, editingId) { if (!lock.locked || editingId != editableId) editableId = null }
    /** A feature whose Download was pressed, in its sheet or its row in Layers. */
    var exportingFeature by remember { mutableStateOf<String?>(null) }
    var showList by remember { mutableStateOf(false) }
    /** The Alerts screen is open, over the map. */
    var showAlerts by remember { mutableStateOf(false) }
    /** Settings is open at its Alerts section, over the Alerts screen. */
    var showAlertSettings by remember { mutableStateOf(false) }
    val alertsOffMaps by settings.alertsOffMaps.collectAsState()
    /** Whose Alert is being edited. */
    var alertFor by remember { mutableStateOf<String?>(null) }
    // Left open when the phone locks, they'd still change things over the lock screen.
    LaunchedEffect(lock.locked) { if (lock.locked) { localizing = null; alertFor = null } }
    /** Which groups are open in the Features list, kept while the map is open. */
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }
    var showInfo by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val tilePaint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
    // System bars and cutouts, but not the keyboard: the map's controls must not jump when a
    // sheet's text field opens the keyboard.
    val barsAndCutout = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val horizontalSafeArea = barsAndCutout.only(WindowInsetsSides.Horizontal)
    // Standing on another imported map? Offer it once per visit.
    val suggestedMaps = remember { mutableSetOf<String>() }
    // A map is offered before an off-map area; in an off-map area, only a map is (the area is
    // for where there's none).
    val otherMapHere = if (myLatLon != null && (!onMap || entry.offMap) && !stale) {
        allMaps.filter { it.id != entry.id && !it.archived && !it.fileRemoved && it.geo?.contains(myLatLon) == true && !(onMap && it.offMap) }
            .minByOrNull { it.offMap }
    } else null
    // Once per map opened: without a connection, only background areas viewed before can show.
    val basemapOffline = basemapSource != null && basemap.offline
    var toldOffline by remember { mutableStateOf(false) }
    // Only with no tool open: the tools use taps for themselves.
    val canPress = proj != null && adding == null && !navigationPanelOpen && !addingTrails && !searching && !addingLiveStop

    /** Shows [text], replacing the current message rather than queueing behind it; true if [action] was tapped. */
    suspend fun replaceMessage(text: String, action: String? = null, duration: SnackbarDuration = SnackbarDuration.Short): Boolean {
        snackbar.currentSnackbarData?.dismiss()
        return snackbar.showSnackbar(text, action, duration = duration) == SnackbarResult.ActionPerformed
    }

    fun showMessage(text: String, duration: SnackbarDuration = SnackbarDuration.Short) = scope.launch { replaceMessage(text, duration = duration) }

    val recordingControls = rememberRecordingControls(showMessage = { text, duration -> showMessage(text, duration) }, onRequestLocationPermission = onRequestLocationPermission)

    /** Leaves compass mode, if on, and turns the map back to north up (from a twist too). */
    fun exitCompass() {
        compass = false
        northUp[0]?.cancel()
        if (viewport.rotation != viewport.northUp) northUp[0] = scope.launch { viewport.turnNorthUp() }
    }

    /** Panning or turning by hand: leaves compass mode, if on, with the map left as turned. */
    fun leaveCompassByHand() {
        // Also stops a turn back to north up that's under way.
        northUp[0]?.cancel()
        if (!compass) return
        compass = false
        showMessage("Compass mode off")
    }

    fun enterCompass() {
        northUp[0]?.cancel()
        compass = true
    }

    /**
     * Something is being added: an off-map area not saved yet is saved to My Maps first (named
     * for today, renamed there like any map), so there's somewhere to come back to it. False
     * if it couldn't be saved (the user is told), and then nothing should be added.
     */
    fun saveArea(): Boolean {
        if (!entry.offMap || session.library.get(entry.id) != null) return true
        // The background map chosen before it was saved (only kept in memory until now) is
        // written with it, so a failed second write can't leave it on another one.
        val name = session.library.saveOffMap(entry.copy(basemap = session.basemapChoice ?: entry.basemap)) ?: return false
        showMessage("Saved to My Maps as \"$name\". Rename it there.", SnackbarDuration.Long)
        return true
    }

    /**
     * The map stops moving to follow you. Compass mode stays on: it pauses by itself while
     * placing or tapping out points (see the heading effect).
     */
    fun stopFollowing() {
        following = false
    }

    /** Highlights feature [id], if it's drawn here, and opens it in the editor sheet. */
    fun openEditor(id: String) {
        selectedId = id.takeIf { session.shownFeatures.any { it.id == id } }
        if (session.features.any { it.id == id && justAdded(it.createdAt) }) editableId = id
        editingId = id
    }

    /** Starts recording as [RecordingControls.begin] does; once it has started, a track continued [from] is shown here and an unsaved off-map area is saved. */
    fun beginHere(from: Feature? = null, started: String = "Recording a track.", duration: SnackbarDuration = SnackbarDuration.Short) {
        if (!recordingControls.begin(from, started, duration)) return
        from?.let(session::reveal)
        saveArea()
    }

    /** Records more onto [f]. Its layer becomes global if it isn't, since recordings are saved there. */
    fun continueTrack(f: Feature) {
        // The library's copy: a track just moved there may be too far away for this map to list its layer.
        if (session.library.global.value.layers.any { it.id == f.layerId }) return run { beginHere(from = f, started = "Continuing \"${f.name}\".") }
        val layer = session.layers.find { it.id == f.layerId } ?: return
        if (!recordingControls.hasPreciseLocation()) return recordingControls.askForPreciseLocation()
        // The layer moves first, so the track is recorded into where it will stay. If it can't
        // move (the library says why), nothing starts.
        scope.launch {
            // Shown on the other maps too, so the track being recorded is.
            if (!session.setLayerGlobal(layer.id, true, shownElsewhere = true)) return@launch
            val moved = session.library.global.value.features.find { it.id == f.id } ?: return@launch
            // Another track started while the layer moved: ask before stopping it.
            if (TrackRecorder.state.value.status != TrackRecorder.Status.IDLE) return@launch run { switchingTo = TrackSwitch(moved) }
            beginHere(
                from = moved,
                started = "Continuing \"${f.name}\". \"${layer.name}\" is now kept with all maps, so the track can keep growing.",
                duration = SnackbarDuration.Long,
            )
        }
    }

    /** Starts a new track, or continues [from]; while another is recording or paused, asks first. */
    fun requestRecording(from: Feature? = null) {
        when {
            recording.status != TrackRecorder.Status.IDLE -> switchingTo = TrackSwitch(from)
            from == null -> beginHere()
            else -> continueTrack(from)
        }
    }

    /** Stops the current track (it's kept), then starts or continues as [to] says. */
    fun switchTrack(to: TrackSwitch) = recordingControls.stopThen {
        val from = to.continuing?.let { f ->
            // Its layer may have just become global, and it be too far away to show here.
            session.features.find { it.id == f.id } ?: session.library.global.value.features.find { it.id == f.id }
        }
        if (from == null) beginHere() else continueTrack(from)
    }

    /** Numbered after those on this map, other maps' near it included, and all those on all maps. */
    fun newName(type: FeatureType) = defaultName(type, session.features + global.features)

    /** Keeps [f] with this map, and opens it in the editor, where that can be changed. */
    fun addDrawn(f: Feature) {
        session.addDrawn(f)
        editableId = f.id
        openEditor(f.id)
    }

    /** Keeps drawn feature [f] with [map], or all maps if null. [back]: it's where it was. */
    fun keepWith(f: Feature, map: String?, back: Boolean) {
        // Kept with this map from now on, so an off-map area not saved yet is saved first.
        if (map != entry.id || saveArea()) scope.launch { session.keepFeatureWith(f.id, map, back) }
    }

    fun addPoint(at: LatLon) {
        if (!saveArea()) return
        // Placed where you are (within the fix's accuracy, at least 10 m and at most 50 m so a
        // poor fix doesn't claim taps well away from you): note how good the fix was.
        // Elsewhere it says nothing about the point, so the notes start empty.
        val accuracy = location?.accuracy?.takeIf { it > 0 && !stale }
        val notes = if (accuracy != null && myLatLon != null && Geodesy.distance(myLatLon, at) <= accuracy.toDouble().coerceIn(10.0, 50.0)) {
            "GPS accuracy ±${Formats.distance(accuracy.toDouble(), units)}"
        } else ""
        val f = Feature(type = FeatureType.POINT, name = newName(FeatureType.POINT), notes = notes, points = listOf(at), color = MapStyle.pointColor.toArgb())
        addDrawn(f)
    }

    /** The Live Route's Stop ahead whose pin is at [pos] (its place in the whole route), if any. */
    fun liveStopAt(pos: Offset): Int? {
        val l = live ?: return null
        val p = proj ?: return null
        return stopAt(l.route.stops.drop(l.progress.next), pos, p, density.density, viewport.rotation)?.plus(l.progress.next)
    }

    /** The same, if it can be dragged: while the phone is locked, only one just added. */
    fun movableStopAt(pos: Offset): Int? = liveStopAt(pos)?.takeIf { i -> !lock.locked || stopAdded(i)?.let { justAdded(it) } == true }

    /**
     * Where a Stop tapped at [pos] goes, and its name: on a Point's pin, that Point; close to a
     * trail (when the route goes along trails), on it; otherwise right there.
     */
    fun stopPlace(pos: Offset): Pair<LatLon, String?> {
        val p = proj!!.toLatLon(pos)
        val pinHeight = with(density) { MapStyle.pinHeight.toPx() }
        val hit = hitTest(session.shownFeatures, pos, session.geometry!!, viewport, density.density, pinHeight)
        if (hit != null && hit.type == FeatureType.POINT) return hit.points.first() to hit.name
        // Adding to the Live Route, or moving one of its Stops: along trails if it goes along them.
        val trails = if (addingLiveStop || (showLive && !routing)) live?.route?.follow == Follow.TRAILS else alongTrails
        val snap = if (trails) trailNetwork?.snap(p) else null
        val near = snap != null && (proj.toScreen(snap.point) - pos).getDistance() <= with(density) { 24.dp.toPx() }
        return (if (near) snap.point else p) to null
    }

    fun closeTools() {
        adding = null
        navigationPanelOpen = false
        plan = RoutePlan()
        planHistory.clear()
        planPreview = null
        draggedStop = null
        planListOpen = false
        addingLiveStop = false
        // A tool opened puts the Live Route's sheet away (opening the sheet closes tools first).
        showLive = false
        fromMe = false
        routeStart = null
        tapPoints.clear()
        revealRoute = false
        pressed = null
    }

    /** Opening + or Navigate: the map stops following you, and nothing else stays open. */
    fun startTool() {
        closeTools()
        selectedId = null
        stopFollowing()
    }

    /** Saves the tapped points as a line or area and opens it in the editor. */
    fun saveShape(area: Boolean, points: List<LatLon>) {
        if (!saveArea()) return
        val type = if (area) FeatureType.AREA else FeatureType.LINE
        val f = Feature(type = type, name = newName(type), points = points, color = MapStyle.lineColor.toArgb())
        closeTools()
        addDrawn(f)
    }

    /** Brings the whole of [path] into view with some room around it: zooms out if it has to (never in), and moves no further than needed. */
    fun revealPath(path: List<LatLon>) {
        val g = geo ?: return
        if (path.isEmpty()) return
        val pts = path.map { g.toPage(it) }
        viewport.reveal(pts.minOf { it.x }.toFloat(), pts.minOf { it.y }.toFloat(), pts.maxOf { it.x }.toFloat(), pts.maxOf { it.y }.toFloat())
    }

    /**
     * Opens Navigate, from where you are if GPS says you're on this map. With [to] (Find route),
     * that's where to go (called [name], if it's a Point), from where you are even off the map.
     */
    fun openNavigationPanel(to: LatLon? = null, name: String? = null) {
        startTool()
        navigationPanelOpen = true
        routeStart = myLatLon
        fromMe = (onMap || to != null) && myLatLon != null && !stale && hasLocationPermission && locationOn
        if (to == null) return
        plan = RoutePlan(finding = true).add(to, name)
        revealRoute = true
    }

    /**
     * Opens Navigate along [line], from whichever end is nearer: as if its ends had been tapped,
     * with the way between them keeping its shape. Stops can be added and moved like any others.
     */
    fun openNavigationPanel(line: Feature) {
        openNavigationPanel()
        val me = myLatLon
        // By the ends it's navigated between (a Track's one-fix segment isn't one).
        val ends = line.toRoutePlan(false).stops
        val reversed = me != null && ends.size == 2 && Geodesy.distance(me, ends[1].at) < Geodesy.distance(me, ends[0].at)
        plan = line.toRoutePlan(reversed)
        revealPath(line.points)
    }

    /** Leaves adding a Stop while navigating, without one: back to the Stops. */
    fun cancelAddingStops() {
        addingLiveStop = false
        showLive = live != null
    }

    /** Changes the plan, so it can be undone; the view is the user's own from now on. */
    fun changePlan(to: RoutePlan) {
        if (to == plan) return
        planHistory += plan
        plan = to
        revealRoute = false
    }

    /** Starts navigating [route]. Any Live Route there is should already have been asked about. */
    fun startLiveRoute(route: LiveRoute) {
        // Asked before anything closes, so it can be pressed again.
        if (!recordingControls.hasPreciseLocation()) return recordingControls.askForPreciseLocation("Navigating")
        recordingControls.askToNotify()
        closeTools()
        LiveChecks.start(route, myLatLon.takeIf { usableFix })
        if (!locationOn) showMessage("Navigating. Device location is off: turn it on to follow the route.", SnackbarDuration.Long)
        // The buzzes only for the first few starts, or until Got it: after that it's in the way of starting off.
        else if (settings.buzzLegendShown < BUZZ_LEGEND_TIMES) scope.launch {
            settings.buzzLegendShown += 1
            val gotIt = replaceMessage(
                "Navigating. One buzz: keep going. Two short: look at your phone. Three long: check the map. Two short, one long: arrived.",
                "Got it",
                SnackbarDuration.Long,
            )
            if (gotIt) settings.buzzLegendShown = BUZZ_LEGEND_TIMES
        }
    }

    /** Starts navigating [route]; asks first if there's a Live Route already. */
    fun requestLiveRoute(route: LiveRoute) {
        if (LiveChecks.live.value != null) replacingWith = route else startLiveRoute(route)
    }

    val recent by LiveChecks.recent.collectAsState()
    val liveCanUndo by LiveChecks.canUndo.collectAsState()
    /** A route from the navigation panel being named, to save in Saved routes. */
    var savingRoute by remember { mutableStateOf<LiveRoute?>(null) }

    /** Zooms to fit [list] (or centres on a single point). */
    fun showFeatures(features: List<Feature>) {
        val g = session.geometry ?: return
        // A track that has just started has no points to show yet.
        val list = features.filter { it.points.isNotEmpty() }
        if (list.isEmpty()) return
        stopFollowing()
        val shapes = list.map { g.shape(it) }
        viewport.showRect(shapes.minOf { it.minX }, shapes.minOf { it.minY }, shapes.maxOf { it.maxX }, shapes.maxOf { it.maxY })
    }

    /** Unhides [f] (it can't be shown hidden), zooms to it and highlights it. */
    fun showFeature(f: Feature) {
        session.reveal(f)
        showFeatures(listOf(f))
        selectedId = f.id
    }

    fun startAddingTrails() {
        selectedId = null
        showLive = false
        adding = null
        pressed = null
        searching = false
        stopFollowing()
        trailMode = TrailMode.DRAW
        draft = TrailDraft()
        addingTrails = true
    }

    /** Saves everything drawn or picked, and says where it went. */
    fun confirmTrails() {
        if (draft.count > 0 && !saveArea()) return
        val done = draft.next()
        draft = TrailDraft()
        val drawn = done.finished.size
        val picked = done.picked.size
        done.finished.forEach { t -> session.addTrail(t.map { it.at }) }
        mapLines?.let { m -> session.addMapLines(done.picked.map { m.lines[it] }) }
        val n = drawn + picked
        if (n == 0) return
        val kinds = setOfNotNull(LayerKind.DRAWN_TRAILS.takeIf { drawn > 0 }, LayerKind.MAP_LINES.takeIf { picked > 0 })
        val hidden = session.layers.filter { it.map == null && it.kind in kinds && !it.visible }
        val text = "Added " + if (n == 1) "1 trail" else "$n trails"
        if (hidden.isEmpty()) return run { showMessage(text) }
        scope.launch {
            if (replaceMessage("$text (not shown on the map)", "Show", SnackbarDuration.Long)) hidden.forEach { session.setLayerVisible(it.id, true) }
        }
    }

    fun closeSearch() {
        if (imeVisible) holdForKeyboard = true
        keyboard?.hide()
        searching = false
    }

    /**
     * Opening the Live Route's sheet or the track recording from the status row: the tool open
     * (adding, planning, searching) closes, as it couldn't be used from there. Trails drawn and not
     * added are asked about first, and false is returned.
     */
    fun leaveTools(): Boolean {
        if (addingTrails) {
            if (pendingCount > 0) return false.also { confirmingClose = true }
            addingTrails = false
        }
        if (searching) closeSearch()
        closeTools()
        return true
    }

    fun goTo(p: LatLon) {
        closeSearch()
        stopFollowing()
        searchPoints = listOf(p)
        viewport.showPoint(geo!!.toPage(p))
        if (!entry.offMap && !geo.contains(p)) showMessage("That point is outside this map.")
    }

    /** Marks everywhere [l] is printed, and goes to the nearest. */
    fun goTo(l: MapLabel) {
        closeSearch()
        stopFollowing()
        val c = viewport.center
        searchPoints = l.places.map { geo!!.toLatLon(it) }
        viewport.showPoint(l.places.minBy { hypot(it.x - c.x, it.y - c.y) })
    }

    fun showEvent(e: RecentEvent) {
        if (geo != null && e.at != null) goTo(e.at) else showMessage("This PDF has no location information.")
    }

    fun locate() {
        when {
            !hasLocationPermission -> onRequestLocationPermission()
            geo == null -> showMessage("This PDF has no location information.")
            !locationOn -> {
                showMessage("Device location is off.")
                openLocationSettings()
            }
            myLatLon == null -> showMessage("Waiting for GPS…")
            // Following would pull the crosshair or the points being tapped away on every fix.
            adding != null || routing || addingTrails || addingLiveStop -> viewport.centerOn(geo.toPage(myLatLon))
            // Taps cycle: follow (north up) -> compass (heading up) -> follow (north up). In
            // compass mode after panning away, a tap follows you again.
            !following -> {
                following = true
                viewport.centerOn(geo.toPage(myLatLon))
            }
            !compass -> {
                if (heading == null) {
                    showMessage("This phone has no compass, so the map can't turn with you.")
                } else {
                    enterCompass()
                    showMessage("Compass mode: the map turns as you turn. Tap the compass for north up.")
                }
                viewport.centerOn(geo.toPage(myLatLon))
            }
            else -> exitCompass()
        }
    }

    fun press(p: LatLon) {
        pressed = p
        selectedId = null
        // Its panel is a tool like any other: the Live Route's sheet goes away.
        showLive = false
        // Following would pull the spot away on the next fix (compass mode pauses while it's shown).
        stopFollowing()
        // The controls come back for its actions; keep the spot from ending up under them.
        if (chromeHidden) {
            chromeHidden = false
            viewport.centerOn(geo!!.toPage(p))
        }
    }

    fun export(name: String, features: List<Feature>, layers: List<FeatureLayer>, kml: Boolean, failed: String) = scope.launch {
        val written = exportAndShare(context, name, features, layers, kml) { replaceMessage(it, "Share", SnackbarDuration.Long) }
        if (!written) showMessage(failed)
    }

    fun exportRaw(name: String, trackId: String, failed: String) = scope.launch {
        val written = exportRawPositionsAndShare(context, name, trackId) { replaceMessage(it, "Share", SnackbarDuration.Long) }
        if (!written) showMessage(failed)
    }

    /** Files read and asked about, one at a time; nothing in them is kept until Import. */
    var importsRead by remember { mutableStateOf(emptyList<ReadFile>()) }

    fun readFile(uri: Uri?) {
        if (uri == null || geo == null) return
        scope.launch {
            // Layers would cover the message.
            fun failed(message: String) { showList = false; showMessage(message, SnackbarDuration.Long) }
            try {
                importsRead += readImport(context, uri, session)
            } catch (e: CancellationException) {
                throw e
            } catch (e: FeatureImportException) {
                failed(e.message ?: "Import failed")
            } catch (e: Exception) {
                failed("Import failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun import(file: ReadFile, allMaps: Boolean) {
        // Kept with this map, so an off-map area not saved yet is saved first.
        if (!allMaps && !saveArea()) return
        session.addLayer(file.data, allMaps)
        settings.importToAllMaps = allMaps
        val layer = file.data.layers.first()
        showList = false
        expandedGroups[layer.id] = true
        showMessage(file.contents.importedMessage(layer.name, allMaps), SnackbarDuration.Long)
    }

    fun savePdf(uri: Uri?) {
        if (uri != null) scope.launch {
            showMessage(if (session.library.exportPdf(entry.id, uri)) "Exported the map's PDF." else "Couldn't export the PDF.")
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { readFile(it) }
    val savePdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { savePdf(it) }

    DisposableEffect(tracker) {
        tracker.compassWanted = true
        onDispose { tracker.compassWanted = false }
    }
    LaunchedEffect(session) {
        // The setting is kept even for an off-map area, which then shows nothing: the background
        // map loads online, and that's the user's choice to make (privacy, data use).
        val chosen = session.basemapChoice != null
        if (!chosen) session.setBasemap(defaultBasemap)
        if (basemapSource == null) {
            // Each time, for a map whose file was deleted: None may have been chosen when there was a page to see.
            if (entry.fileRemoved) showMessage("Only this map's features are kept, and it has no background map. Choose one in Layers.", SnackbarDuration.Long)
            else if (entry.offMap && !chosen) showMessage("No background map: it's off in Settings. Choose one in Layers to see one here.", SnackbarDuration.Long)
        }
        if (entry.fileMissing && !entry.fileRemoved) {
            showMessage("Map file missing: only your features and the background map show. Put it back from My Maps.", SnackbarDuration.Long)
        }
    }
    // An off-map area (or a map whose file is missing) opens on its area, not the blank page around it.
    LaunchedEffect(session) {
        val area = current.geo?.neatline?.takeIf { !entry.hasMapFile && focusFeatureId == null } ?: return@LaunchedEffect
        snapshotFlow { viewport.size }.first { it != IntSize.Zero }
        viewport.showRect(area.minOf { it.x }.toFloat(), area.minOf { it.y }.toFloat(), area.maxOf { it.x }.toFloat(), area.maxOf { it.y }.toFloat())
    }
    LaunchedEffect(session) { session.growArea() }
    DisposableEffect(session) {
        saveOpenArea.value = ::saveArea
        onDispose { saveOpenArea.value = { true } }
    }
    LaunchedEffect(recording.status) {
        when (recording.status) {
            // A paused track keeps its controls on maps it recorded on, even with no points there.
            TrackRecorder.Status.RECORDING -> TrackRecorder.recordedOn += entry.id
            TrackRecorder.Status.IDLE -> {
                switchingTo = null // stopped from the notification
            }
            TrackRecorder.Status.PAUSED -> {}
        }
    }
    LaunchedEffect(chromeHidden) {
        if (chromeHidden) viewport.setInsets(0f, 0f) else viewport.setInsets(barHeights[0], barHeights[1])
    }
    // Shown once each time the background map comes on screen (map opened or switched on);
    // if it's switched on from the Features sheet, wait until the sheet closes.
    LaunchedEffect(basemapSource) {
        showCredit = false
        if (basemapSource == null) return@LaunchedEffect
        snapshotFlow { showList }.first { !it }
        showCredit = true
        delay(6_000)
        showCredit = false
    }
    LaunchedEffect(session) { session.renderBase() }
    LaunchedEffect(session) { session.followGlobal() }
    LaunchedEffect(session) { session.followFeatures() }
    LaunchedEffect(session) { session.followNearby(settings.showNearby) }
    /** What there wasn't the memory for: said once, then in Layers. */
    val nearbyNotes = remember(session.unread, session.nearbyTrailsLeftOut) {
        listOfNotNull(
            session.unread.takeIf { it.isNotEmpty() }?.let { u -> unreadMapsText(u.map { it.name }) },
            "There isn't enough memory to use nearby maps' trails, so routes only use this map's and those on all maps.".takeIf { session.nearbyTrailsLeftOut },
        )
    }
    val latestNearbyNotes by rememberUpdatedState(nearbyNotes)
    LaunchedEffect(session) { showMessage(snapshotFlow { latestNearbyNotes }.first { it.isNotEmpty() }.first(), SnackbarDuration.Long) }
    LaunchedEffect(session) { session.pruneGeometry() }
    LaunchedEffect(session) { session.renderTiles() }
    // Built ahead once the map shows, so finding routes along trails is ready when it's first used.
    LaunchedEffect(session, session.trailLines) {
        if (entry.hasMapFile) snapshotFlow { session.base }.first { it != null }
        session.trailNetwork()
    }
    LaunchedEffect(session) {
        // While moving too, not just once it stops: tiles render nearest the centre first.
        snapshotFlow { listOf(viewport.scale, viewport.offset, viewport.size, viewport.rotation, session.base, session.seeThrough > 0f) }
            .collect { session.requestTiles() }
    }
    if (basemapSource != null && proj != null) BasemapRequests(basemap, basemapSource, proj, viewport)
    LaunchedEffect(myLatLon, following) {
        if (following && geo != null && myLatLon != null) viewport.centerOn(geo.toPage(myLatLon))
    }
    // The heading is read here rather than as a key: it changes many times a second, and as a
    // key every change would recompose the whole screen.
    SideEffect { viewport.headingUp = compass }
    LaunchedEffect(compass, myLatLon) {
        if (!compass || proj == null || myLatLon == null) return@LaunchedEffect
        // Holds still while something is aimed at, tapped out or placed clear of a panel on the
        // map, so it doesn't turn away under the finger, crosshair or panel. Read in the flow
        // rather than as keys, for the same reason as the heading; and in the flow, not just
        // in collect, so the map turns to the heading as soon as a pause ends, without waiting
        // for the heading to change.
        snapshotFlow {
            // (Routing is read from its state here: the local [routing] would be the value
            // when this effect started.)
            heading.takeUnless {
                !compass || adding != null || navigationPanelOpen || addingTrails || addingLiveStop || pressed != null || radius != null
            }
        }.collect { h ->
            if (h == null) return@collect
            // Turn the map so the heading points up, whatever the map's own north.
            val a = proj.toScreen(myLatLon)
            val b = proj.toScreen(Geodesy.destination(myLatLon, h.toDouble(), 50.0))
            val theta = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
            viewport.rotation = normalizeDegrees(-(theta + 90f))
        }
    }
    LaunchedEffect(otherMapHere?.id, addingTrails) {
        // Not while adding trails: opening the other map would drop them. It's offered after.
        if (addingTrails) return@LaunchedEffect
        val other = otherMapHere ?: return@LaunchedEffect
        if (!suggestedMaps.add(other.id)) return@LaunchedEffect
        if (replaceMessage("You're on \"${other.name}\"", "Open", SnackbarDuration.Long)) onOpenMap(other.id)
    }

    LaunchedEffect(basemapOffline) {
        if (basemapOffline && !toldOffline) {
            // After any message already showing (e.g. a recovered track), not instead of it.
            snapshotFlow { snackbar.currentSnackbarData }.first { it == null }
            toldOffline = true
            showMessage("Can't reach the map server. The background map shows only areas viewed before.")
        }
    }

    LaunchedEffect(navigationPanelOpen, myLatLon) {
        val me = myLatLon ?: return@LaunchedEffect
        if (!navigationPanelOpen) return@LaunchedEffect
        if (routeStart?.let { Geodesy.distance(it, me) < ROUTE_START_M } != true) routeStart = me
    }
    // A point whose Alert is being edited is brought into view, so its radius shows above the editor.
    LaunchedEffect(radius?.first) {
        val at = radius?.first ?: return@LaunchedEffect
        // Not from the Alerts list: it covers the map, and the point may not be on this one.
        if (showAlerts) return@LaunchedEffect
        val g = geo ?: return@LaunchedEffect
        stopFollowing()
        viewport.centerOn(g.toPage(at))
        // In portrait the editor covers about the lower half: the point goes in the upper part.
        if (viewport.size.height > viewport.size.width) viewport.panBy(rotateBy(Offset(0f, -viewport.size.height * 0.2f), -viewport.rotation))
    }
    // Once navigating stops, there's nothing to add Stops to or show.
    LaunchedEffect(live == null) {
        if (live != null) return@LaunchedEffect
        addingLiveStop = false
        showLive = false
        livePreview = null
        liveDragged = null
        newStop = null
    }
    // The Stop just added is marked only until the list closes (or another is added).
    // Opening them any other way (the status row) leaves adding a Stop.
    LaunchedEffect(showLive) { if (!showLive) newStop = null else addingLiveStop = false }
    // Once arrived, there's nowhere left to add Stops.
    LaunchedEffect(live?.arrived) { if (live?.arrived == true) addingLiveStop = false }
    // With no Stops left (undone), the list isn't opened again by the next one.
    LaunchedEffect(plan.stops.isEmpty()) { if (plan.stops.isEmpty()) planListOpen = false }
    // While navigating, new ways can be found along this map's trails, even with the screen off.
    val wholeNetwork = session.trailsWhole && remember(builtTrails, session.trailLines) { builtTrails?.first == session.trailLines }
    LaunchedEffect(live?.id, trailNetwork, wholeNetwork) {
        val network = trailNetwork
        if (live != null && network != null) LiveChecks.useTrails(entry.id, network, wholeNetwork)
    }
    // Once that route is found, the map zooms out (never in) if that's needed to see all of it.
    LaunchedEffect(revealRoute, currentRoute) {
        val route = currentRoute ?: return@LaunchedEffect
        if (!revealRoute || route.pieces.isEmpty()) return@LaunchedEffect
        revealRoute = false
        revealPath(route.points)
    }

    // Opened to show a feature (a track, from its list of maps): once the view has its size.
    LaunchedEffect(focusFeatureId) {
        val id = focusFeatureId ?: return@LaunchedEffect
        snapshotFlow { viewport.size }.first { it != IntSize.Zero }
        withFrameNanos {}
        fun find() = session.features.find { it.id == id }
        // One kept with another map shows a moment after this one opens.
        session.awaitNearby { find() != null }
        find()?.let { showFeature(it) }
        onFocused()
    }

    LaunchedEffect(imeVisible, editingId, showList) {
        if (!imeVisible || editingId != null || showList) holdForKeyboard = false
    }
    LaunchedEffect(imeVisible, searching) {
        if (!searching) keyboardShownWhileSearching = false
        else if (imeVisible) keyboardShownWhileSearching = true
        else if (keyboardShownWhileSearching && searchQuery.isBlank()) {
            keyboardShownWhileSearching = false
            searching = false
        }
    }

    BackHandler {
        when {
            chromeHidden -> chromeHidden = false
            searching -> closeSearch()
            addingTrails -> if (pendingCount > 0) confirmingClose = true else addingTrails = false
            pressed != null -> pressed = null
            addingLiveStop -> cancelAddingStops()
            showLive -> showLive = false
            navigationPanelOpen && planListOpen -> planListOpen = false
            navigationPanelOpen || adding != null -> closeTools()
            else -> onBack()
        }
    }

    // Projected ahead, so drawing only has to apply the pan and zoom.
    // Again as progress is made, but not for every Position: only every few metres.
    val liveAlong = live?.progress?.along?.let { (it / 5).toInt() }
    val liveDrawn = remember(live?.route, liveAlong, live?.arrived, geo) { live?.let { l -> geo?.let { drawnRoute(l, it) } } }
    val routeDrawn = remember(measureRoute, geo) { measureRoute?.second?.parts()?.let { parts -> geo?.let { drawnParts(parts, it) } } }
    // While a Stop is dragged, the route as it was stays, faded, under the one it would be.
    val planDrawnHolder = remember { arrayOfNulls<List<DrawnPart>>(1) }
    if (planPreview == null && routeDrawn != null) planDrawnHolder[0] = routeDrawn
    val planDrawn = planDrawnHolder[0]
    val livePreviewDrawn = remember(livePreviewRoute, geo) { livePreviewRoute?.parts()?.let { parts -> geo?.let { drawnParts(parts, it) } } }

    Box(Modifier.fillMaxSize()) {
        MapView(
            viewport = viewport,
            base = session.base ?: session.preview,
            tiles = {
                session.imagesVersion // redraw when tiles arrive
                session.base?.let { session.tiles.drawable(viewport, it.scale) }.orEmpty()
            },
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    onClick(label = if (chromeHidden) "Show controls" else "Hide controls") { chromeHidden = !chromeHidden; true }
                    if (canPress) onLongClick(label = "Mark the centre of the map") { press(geo!!.toLatLon(viewport.center)); true }
                },
            doubleTapZoom = !tapping && !addingTrails,
            // Panning or turning by hand ends compass mode; the map stays as turned (the
            // compass button turns it back to north up).
            onUserMove = {
                following = false
                leaveCompassByHand()
            },
            rotateGestures = proj != null,
            following = following,
            onUserRotate = { leaveCompassByHand() },
            onTap = { pos ->
                if (searching) return@MapView closeSearch()
                if (placing) return@MapView
                // A tap away from a long-pressed spot just lets it go.
                if (pressed != null) return@MapView run { pressed = null }
                if (proj == null) {
                    chromeHidden = !chromeHidden // no features without georeferencing
                } else if (addingTrails && trailMode == TrailMode.DRAW) {
                    // Onto a trail when close: its ends and junctions first, then anywhere along it.
                    val p = proj.toLatLon(pos)
                    val net = drawNetwork
                    fun within(q: LatLon, reach: Dp) = (proj.toScreen(q) - pos).getDistance() <= with(density) { reach.toPx() }
                    val onTrail = net?.nearestEnd(p)?.takeIf { within(it, 24.dp) } ?: net?.snap(p)?.point?.takeIf { within(it, 16.dp) }
                    draft = draft.add(TrailPoint(onTrail ?: p, joined = onTrail != null))
                } else if (addingTrails) {
                    val lines = mapLines ?: return@MapView
                    lines.hitTest(pos, viewport, with(density) { 16.dp.toPx() }) { it in usedLines }?.let { draft = draft.togglePick(it) }
                } else if (routing || addingLiveStop) {
                    val (at, name) = stopPlace(pos)
                    if (routing) {
                        changePlan(plan.add(at, name))
                    } else {
                        // Back to the Stops, with the new one marked, to move it if it's not where it should be.
                        addingLiveStop = false
                        LiveChecks.addStop(at, name) {
                            addedStop = it to System.currentTimeMillis()
                            if (showLive) newStop = it
                        }
                        showLive = true
                    }
                } else if (tapping) {
                    val p = proj.toLatLon(pos)
                    tapPoints += p
                } else if (showLive) {
                    // A tap on the map puts the Live Route's Stops away.
                    showLive = false
                } else {
                    val pinHeight = with(density) { MapStyle.pinHeight.toPx() }
                    val hit = hitTest(session.shownFeatures, pos, session.geometry!!, viewport, density.density, pinHeight)
                    if (hit != null) {
                        openEditor(hit.id)
                    } else {
                        // The highlight outlives the feature's sheet, so you can look at it
                        // on the map; this tap only clears it, the next hides the controls.
                        val highlighted = selectedId != null
                        selectedId = null
                        searchPoints = emptyList()
                        if (highlighted) return@MapView
                        chromeHidden = !chromeHidden
                        if (chromeHidden && !settings.fullscreenHintShown) {
                            settings.fullscreenHintShown = true
                            showMessage("Tap the map to show the controls again")
                        }
                    }
                }
            },
            pinDrag = if (routing && !addingTrails && proj != null && plan.stops.isNotEmpty()) PinDrag(
                hit = { pos -> stopAt(plan.stops, pos, proj, density.density, viewport.rotation) },
                onStart = { i, pos ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    draggedStop = plan.stops.getOrNull(i)?.id
                    // The pin's head was grabbed: keep its point where it was relative to the finger.
                    pinGrab = plan.stops.getOrNull(i)?.let { proj.toScreen(it.at) - pos } ?: Offset.Zero
                },
                onMove = { i, pos -> planPreview = plan.moveStopTo(i, stopPlace(pos + pinGrab).first) },
                onDrop = { i, pos ->
                    planPreview = null
                    draggedStop = null
                    val (at, name) = stopPlace(pos + pinGrab)
                    changePlan(plan.moveStopTo(i, at, name))
                },
                onCancel = { planPreview = null; draggedStop = null },
            ) else if (showLive && !addingTrails && proj != null && live?.arrived == false) PinDrag(
                // With the Live Route's Stops open, those ahead can be moved on the map, as when planning.
                hit = ::movableStopAt,
                onStart = { i, pos ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val stop = live?.route?.stops?.getOrNull(i)
                    liveDragged = stop?.id
                    pinGrab = stop?.let { proj.toScreen(it.at) - pos } ?: Offset.Zero
                },
                // By id, as the route can change under the finger (a Stop reached, a change found).
                onMove = { _, pos ->
                    live?.let { l ->
                        val next = l.progress.next
                        val i = l.route.stops.indexOfFirst { it.id == liveDragged }
                        livePreview = if (i >= next) l.route.ahead(next).moveStopTo(i - next, stopPlace(pos + pinGrab).first) else null
                    }
                },
                onDrop = { _, pos ->
                    val i = live?.route?.stops?.indexOfFirst { it.id == liveDragged } ?: -1
                    livePreview = null
                    liveDragged = null
                    val (at, name) = stopPlace(pos + pinGrab)
                    if (i >= 0) LiveChecks.moveStopTo(i, at, name)
                },
                onCancel = { livePreview = null; liveDragged = null },
            ) else null,
            onLongPress = if (canPress) { pos ->
                // That's a pin being picked up to drag.
                if (showLive && movableStopAt(pos) != null) return@MapView
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                press(proj.toLatLon(pos))
            } else null,
            underlay = {
                if (basemapSource != null && proj != null) drawBasemap(basemap, basemapSource, visibleTiles(proj, viewport, density.density, basemapSource.maxZoom), proj, tilePaint)
            },
            // Only over a background map: over the plain background it would just look faded.
            seeThrough = if (basemapSource != null && proj != null) session.seeThrough else 0f,
        ) {
            if (proj != null) {
                val shown = session.shownFeatures
                val mid = viewport.toScreen(viewport.center)
                val metersPerDp = Geodesy.distance(proj.toLatLon(mid), proj.toLatLon(mid + Offset(100f, 0f))) / 100 * this.density
                drawShapes(shown, selectedId, session.geometry!!, viewport, quietLineWidthDp(metersPerDp))
                if (livePreviewDrawn != null) {
                    liveDrawn?.let { drawRouteParts(it, MapStyle.navigationLine.copy(alpha = 0.3f), casing = false, viewport) }
                    drawRouteParts(livePreviewDrawn, MapStyle.navigationLine, casing = true, viewport, dashed = true)
                } else {
                    liveDrawn?.let { drawRouteParts(it, MapStyle.navigationLine, casing = true, viewport) }
                }
                if (addingTrails) {
                    if (trailMode == TrailMode.PICK) mapLines?.let { drawPickableLines(it, usedLines, draft.picked.toSet(), viewport) }
                    drawTrails(session.trailFeatures, session.geometry, viewport)
                    draft.finished.forEach { drawTrailInProgress(it, proj) }
                    drawTrailInProgress(draft.drawing, proj)
                }
                // Points over every line, including the live track, so they're never hidden.
                drawPins(shown, selectedId, session.geometry, viewport)
                drawAlertBells(shown, alertIds, session.geometry, viewport)
                radius?.let { (at, meters) -> drawAlertRadius(at, meters, proj) }
                // The last route until the new one is found (a few ms), rather than flashing straight lines.
                if (navigationPanelOpen && !addingTrails) {
                    if (planPreview != null) {
                        planDrawn?.let { drawRouteParts(it, MapStyle.navigationLine.copy(alpha = 0.3f), casing = false, viewport) }
                        routeDrawn?.takeIf { it !== planDrawn }?.let { drawRouteParts(it, MapStyle.navigationLine, casing = true, viewport, dashed = true) }
                    } else {
                        routeDrawn?.let { drawRouteParts(it, MapStyle.navigationLine, casing = true, viewport) }
                    }
                } else if (tapping && !addingTrails && adding != null) {
                    drawMeasurement(tapPoints, adding == AddMode.AREA, proj)
                }
                live?.let { l ->
                    val preview = livePreview
                    val stops = if (preview != null) l.route.stops.take(l.progress.next) + preview.stops else l.route.stops
                    drawStops(stops, l.progress.next, proj, viewport, highlight = liveDragged ?: newStop)
                }
                if (navigationPanelOpen && !addingTrails) drawStops(shownPlan.stops, 0, proj, viewport, highlight = draggedStop)
                searchPoints.forEach { drawSearchMarker(it, proj) }
                if (myLatLon != null) drawLocation(myLatLon, location?.accuracy, heading, proj, stale)
                // Upright on a turned map, like the pins.
                if (placing) viewport.toScreen(viewport.center).let { c -> rotate(-viewport.rotation, c) { drawCrosshair(c) } }
                pressed?.let { proj.toScreen(it).let { c -> rotate(-viewport.rotation, c) { drawCrosshair(c) } } }
            }
        }

        Box(Modifier.fillMaxSize()) {
            // Overlaid just below the top bar so they never move anything else.
            if (geo != null) {
                val overlayTop = if (chromeHidden) {
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                } else {
                    with(density) { barHeights[0].toDp() }
                }
                MapTopOverlay(
                    basemap = basemapSource,
                    showCredit = showCredit,
                    // Whenever the map isn't north up (in compass mode, or turned by hand).
                    northAngle = if ((compass || viewport.rotation != viewport.northUp) && proj != null) {
                        val c = geo.toLatLon(viewport.center)
                        screenAngle(proj, viewport, c, Geodesy.destination(c, 0.0, 100.0))
                    } else null,
                    onNorthUp = { exitCompass() },
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = overlayTop + 4.dp, start = 8.dp, end = 8.dp)
                        .windowInsetsPadding(horizontalSafeArea),
                )
            }

            AnimatedVisibility(
                visible = !chromeHidden,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
            ) {
            MapTopBar(
                title = title,
                // Trails drawn or picked but not added yet: ask first, as when closing them.
                onBack = { if (addingTrails && pendingCount > 0) confirmingClose = true else onBack() },
                // Hidden while adding or finding a route, so opening search can't discard that work.
                onSearch = if (geo != null && adding == null && !routing && !addingTrails) ({
                    closeTools()
                    searchQuery = ""
                    searching = true
                }) else null,
                onInfo = { showInfo = true },
                menu = {
                    MapMenu(
                        hasPdf = entry.hasMapFile,
                        canZoomToFeatures = session.shownFeatures.any { it.points.isNotEmpty() },
                        onZoomToFeatures = {
                            following = false
                            // Not out to other maps' too, unless there's nothing else.
                            showFeatures(session.shownFeatures.filter { nearbyMapOf(it.layerId) == null && it.points.isNotEmpty() }.ifEmpty { session.shownFeatures })
                        },
                        canExport = session.features.isNotEmpty(),
                        canImport = geo != null,
                        onImport = { lock.unlocked { importLauncher.launch(IMPORT_TYPES) } },
                        onSavePdf = { lock.unlocked { savePdfLauncher.launch(title.replace('/', '_') + ".pdf") } },
                        onZoomToMap = { following = false; viewport.fit() },
                        onExport = { lock.unlocked { exporting = true } },
                        onAlerts = { lock.unlocked { showAlerts = true } },
                    )
                },
                modifier = Modifier.onSizeChanged {
                    barHeights[0] = it.height.toFloat()
                    if (!chromeHidden) viewport.setInsets(top = barHeights[0])
                },
            )
            }

        }

        val planList = navigationPanelOpen && planListOpen && plan.stops.isNotEmpty() && !addingTrails
        // The Live Route's sheet takes the place of the status row and the panel, and their room.
        // No tool is open with it: opening one puts it away (closeTools, startAddingTrails, press),
        // and opening it from the status row closes them (leaveTools).
        val liveSheet = !planList && live != null && showLive
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                // Only the search box should ride up on the keyboard; nothing else moves for it.
                // The full ime inset: padding consumes it, so the panel's own navigation-bar padding
                // then adds nothing and the panel sits right on top of the keyboard.
                .then(if (searching || holdForKeyboard) Modifier.windowInsetsPadding(WindowInsets.ime) else Modifier),
        ) {
            SnackbarHost(snackbar, Modifier.windowInsetsPadding(horizontalSafeArea)) { SwipeableSnackbar(it) }
            if (searching && geo != null) {
                SearchResults(
                    query = searchQuery,
                    features = session.features,
                    layers = session.layers,
                    nearbyMaps = session.nearbyMaps,
                    labels = searchLabels,
                    myLocation = myLatLon,
                    format = format,
                    units = units,
                    onGoTo = { goTo(it) },
                    onAddPoint = { p ->
                        closeSearch()
                        following = false
                        viewport.showPoint(geo.toPage(p))
                        addPoint(p)
                    },
                    onShow = { f ->
                        closeSearch()
                        showFeature(f)
                    },
                    onShowLabel = { goTo(it) },
                    // Gets only the space left after the panel, so many results can't squeeze it.
                    modifier = Modifier.weight(1f, fill = false).windowInsetsPadding(horizontalSafeArea).padding(horizontal = 8.dp, vertical = 6.dp),
                )
            } else {
            // Scale bar and locate button stay in both modes; with the bars hidden they sit
            // just above the navigation bar.
            val controlInsets = if (chromeHidden) barsAndCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) else horizontalSafeArea
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(controlInsets).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // With the bars hidden, or the Live Route's sheet in place of the recording bar, a small chip keeps recording visible.
                    if ((chromeHidden || liveSheet) && recordingHere) RecordingChip(recording, units)
                    if (chromeHidden) live?.let { LiveChip(it.status(), units) }
                    if (geo != null) ScaleBar(geo, viewport, units)
                }
                Spacer(Modifier.weight(1f))
                LocateButton(compass, following, onClick = { locate() })
            }
            }
            AnimatedVisibility(
                visible = !chromeHidden,
                // Expanding/shrinking too, so the locate button glides rather than jumps.
                enter = slideInVertically { it } + expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = slideOutVertically { it } + shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
            ) {
            Column {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp,
                // While placing, keep the crosshair on its target as the panel changes height.
                modifier = Modifier.onSizeChanged {
                    barHeights[1] = it.height.toFloat()
                    if (!chromeHidden) viewport.setInsets(bottom = barHeights[1], keepCenter = placing)
                },
            ) {
                Column(Modifier.windowInsetsPadding(barsAndCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                    // Lists open above the panel, which stays where it is: the map makes room for them.
                    val paneHeight = (LocalConfiguration.current.screenHeightDp * 0.3f).dp
                    // Every mode fits the same fixed height, so the panel never resizes.
                    // Scales with the font size so larger text isn't clipped (still equal across modes),
                    // but never more than 40% of the screen height, so landscape keeps some map.
                    val panelHeight = maxOf(
                        PANEL_HEIGHT,
                        minOf(PANEL_HEIGHT * LocalDensity.current.fontScale.coerceIn(1f, 2f), with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.4f),
                    )
                    val l = live
                    // What's running is on top in every mode, above the panel or stop list. Measured first too, so they
                    // can't squeeze it out. Not over the sheet, a track's bar included (the chip shows it then): closing it brings the row back.
                    if (!liveSheet) ActivityBar(
                        controls = recordingControls,
                        units = units,
                        onOpenRoute = { if (leaveTools()) showLive = true },
                        onOpenTrack = { if (leaveTools()) recording.trackId?.let { openEditor(it) } },
                        showTrack = recordingHere,
                    )
                    if (planList) {
                        PlanStopsPane(
                            stops = plan.stops,
                            fromMe = fromMe && routeStart != null,
                            format = format,
                            maxHeight = paneHeight,
                            onMove = { from, to -> changePlan(plan.move(from, to)) },
                            onRemove = { changePlan(plan.remove(it)) },
                            onReverse = { changePlan(plan.reversed()) },
                            onPreview = { from, to ->
                                planPreview = if (from != null && to != null && from != to) plan.move(from, to) else null
                                draggedStop = from?.let { plan.stops.getOrNull(it)?.id }
                            },
                            onClose = { planListOpen = false },
                            // Gets only the space left after the panel, so many stops can't squeeze it.
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    } else if (l != null && showLive) {
                        LiveRoutePane(
                            live = l,
                            status = l.status(),
                            units = units,
                            format = format,
                            recent = recent.filter { it.route == l.id },
                            canUndo = liveCanUndo,
                            // Into the panel's room, as nothing goes under it.
                            maxHeight = paneHeight + panelHeight,
                            onPauseResume = recordingControls::pauseOrResumeRoute,
                            onMute = LiveChecks::setMuted,
                            onStop = { LiveChecks.stopAsked.value = true },
                            onMove = { from, to -> lock.changeStops(stopAdded(from)) { LiveChecks.moveStop(from, to) } },
                            onRemove = { i -> lock.changeStops(stopAdded(i)) { LiveChecks.removeStop(i) } },
                            // While locked, adding that Stop is what this undoes: any other change needed it unlocked.
                            onUndo = { lock.changeStops(addedStop?.second) { LiveChecks.undo() } },
                            // Not while planning another route: taps on the map add to that one.
                            // Nor while drawing trails or a line, which keep what's drawn. Anything else open closes, so taps add the Stop.
                            onAddStop = if (geo != null && !routing && !addingTrails && tapPoints.isEmpty()) ({
                                startTool()
                                if (searching) closeSearch()
                                showLive = false
                                addingLiveStop = true
                            }) else null,
                            onSave = { savingRoute = l.route },
                            onShow = { showEvent(it) },
                            onPreview = { from, to ->
                                val next = l.progress.next
                                livePreview = if (from != null && to != null && from != to) l.route.ahead(next).move(from - next, to - next) else null
                                liveDragged = from?.let { l.route.stops.getOrNull(it)?.id }
                            },
                            onClose = { showLive = false },
                            fresh = newStop,
                        )
                    }
                    if (!liveSheet) Box(Modifier.fillMaxWidth().height(panelHeight)) {
                        val l = live
                        if (l != null && addingLiveStop) {
                            AddStopPanel(onCancel = ::cancelAddingStops)
                        } else if (searching && geo != null) {
                            SearchPanel(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                onGo = {
                                    val matches = searchMatches(searchQuery, session.features)
                                    val coordinate = CoordinateParser.parse(searchQuery)
                                    when {
                                        coordinate != null -> goTo(coordinate)
                                        matches.isEmpty() && searchLabels?.size == 1 -> goTo(searchLabels!!.single())
                                        matches.size == 1 && searchLabels.isNullOrEmpty() -> {
                                            val f = matches.single()
                                            closeSearch()
                                            showFeature(f)
                                        }
                                        // Several matches: drop the keyboard so the list is easy to pick from.
                                        else -> keyboard?.hide()
                                    }
                                },
                                onClose = { closeSearch() },
                            )
                        } else if (adding != null && geo != null) {
                            val mode = adding!!
                            AddPanel(
                                mode = mode,
                                target = geo.toLatLon(viewport.center),
                                points = tapPoints,
                                format = format,
                                units = units,
                                onModeChange = { adding = it },
                                onUndo = { tapPoints.removeLastOrNull() },
                                onPlace = {
                                    val at = geo.toLatLon(viewport.center)
                                    closeTools()
                                    addPoint(at)
                                },
                                onSave = { saveShape(mode == AddMode.AREA, tapPoints.toList()) },
                                onClose = { closeTools() },
                            )
                        } else if (addingTrails) {
                            TrailPanel(
                                canPick = entry.hasMapFile,
                                mode = trailMode,
                                points = draft.drawing.size,
                                trailNumber = draft.finished.size + 1,
                                pending = pendingCount,
                                drawing = drawNetwork,
                                canUndo = draft.canUndo(drawMode = trailMode == TrailMode.DRAW),
                                lines = mapLines,
                                selected = draft.picked.size,
                                likeLast = mapLines?.let { draft.likeLast(it, usedLines) },
                                likeAllSelected = mapLines?.let { draft.likeLastAllPicked(it, usedLines) } ?: true,
                                onModeChange = { trailMode = it },
                                onUndo = { draft = draft.undo(drawMode = trailMode == TrailMode.DRAW) },
                                onNextTrail = { draft = draft.next() },
                                onSelectLike = { draft = draft.pickAll(it) },
                                onConfirm = { confirmTrails() },
                                onClose = { if (pendingCount > 0) confirmingClose = true else addingTrails = false },
                            )
                        } else if (navigationPanelOpen) {
                            val stops = plan.stops
                            PlanPanel(
                                fromMe = fromMe,
                                alongTrails = panelTrails,
                                stops = stops,
                                distance = currentRoute?.takeIf { it.pieces.isNotEmpty() }?.let { Formats.distance(it.length, units) },
                                hint = when {
                                    stops.isEmpty() -> if (fromMe) "Tap where to go" else "Tap where to start"
                                    !fromMe && stops.size == 1 -> if (plan.finding) "Tap where to start" else "Tap where to go"
                                    !fromMe || routeStart != null -> null
                                    !hasLocationPermission -> "Location isn't allowed"
                                    !locationOn -> "Device location is off"
                                    else -> "Waiting for GPS…"
                                },
                                noTrails = trailNetwork?.isEmpty == true,
                                canUndo = planHistory.isNotEmpty(),
                                listOpen = planListOpen,
                                // Choosing these or undoing makes the route the user's own: the view is theirs too.
                                onFromMe = {
                                    if (it && !hasLocationPermission) onRequestLocationPermission()
                                    fromMe = it
                                    revealRoute = false
                                },
                                onAlongTrails = { panelTrails = it },
                                onAddTrails = { startAddingTrails() },
                                onUndo = {
                                    revealRoute = false
                                    // Ids given since aren't given again.
                                    planHistory.removeLastOrNull()?.let { plan = it.copy(ids = maxOf(it.ids, plan.ids)) }
                                },
                                onToggleList = { planListOpen = !planListOpen },
                                onSave = {
                                    val follow = if (panelTrails) Follow.TRAILS else Follow.LINES
                                    savingRoute = currentRoute?.toLiveRoute(plan, fromMe && routeStart != null, follow)
                                },
                                onStart = {
                                    val follow = if (panelTrails) Follow.TRAILS else Follow.LINES
                                    currentRoute?.let { requestLiveRoute(it.toLiveRoute(plan, fromMe && routeStart != null, follow)) }
                                },
                                onClose = { closeTools() },
                            )
                        } else if (pressed != null && geo != null) {
                            val at = pressed!!
                            PressedPanel(
                                at = at,
                                me = myLatLon,
                                format = format,
                                units = units,
                                onCopy = {
                                    copyCoordinates(context, at)
                                    pressed = null
                                },
                                onRoute = { openNavigationPanel(at) },
                                onAdd = {
                                    pressed = null
                                    addPoint(at)
                                },
                                onClose = { pressed = null },
                            )
                        } else {
                            Column {
                            StatusLine(geo, location, fixAgeSeconds, hasLocationPermission, locationOn, format, units, onRequestLocationPermission, openLocationSettings, onCopy = { copyCoordinates(context, it) })
                            MainToolbar(
                                georeferenced = geo != null,
                                shownCount = session.shownFeatures.size,
                                onAdd = {
                                    // Aim with the crosshair, starting at your position.
                                    startTool()
                                    if (geo != null && myLatLon != null) viewport.centerOn(geo.toPage(myLatLon))
                                    adding = AddMode.POINT
                                },
                                // While there's a Live Route, its details (on any map).
                                navigating = live != null,
                                navigation = live?.let { if (it.arrived) Running.ARRIVED else if (it.paused) Running.PAUSED else Running.ON },
                                // As Track's tap does: a track paused elsewhere isn't this map's.
                                recording = when {
                                    !recordingHere -> null
                                    recording.status == TrackRecorder.Status.RECORDING -> Running.ON
                                    else -> Running.PAUSED
                                },
                                onNavigate = { if (live != null) showLive = true else openNavigationPanel() },
                                onTrack = { if (recordingHere) recording.trackId?.let { openEditor(it) } else requestRecording() },
                                onLayers = { showList = true },
                            )
                            }
                    }

                    }
                }
            }
            }
            }
        }
    }

    session.features.find { it.id == editingId }?.let { f ->
        // Drawn features (in the default layers) show what they're kept with, which is their own, not a layer name.
        val itsLayer = session.layers.find { it.id == f.layerId }
        val layer = itsLayer?.takeUnless { it.kind == LayerKind.DEFAULT }
        val otherMap = session.otherMap(f.layerId)
        val keptWith = if (global.features.any { it.id == f.id }) null else otherMap ?: current
        // Where it was when the sheet opened, so trying All maps and changing back returns it there; null if that was all maps.
        val home = remember(f.id) { keptWith }
        val nearbyShown by settings.showNearby.collectAsState()
        val onNavigate: (() -> Unit)? = when {
            geo == null -> null
            f.type == FeatureType.POINT -> ({ openNavigationPanel(f.points.first(), f.name) })
            // Not a track being recorded, as it's still growing.
            f.type == FeatureType.LINE && f.segments.any { it.size >= 2 } && f.id != recording.trackId -> ({ openNavigationPanel(f) })
            else -> null
        }
        val track = trackSheetFor(
            f, layer, recording,
            onPauseResume = recordingControls::pauseOrResume,
            onStop = recordingControls::requestStop,
            onVisible = { visible ->
                if (!visible && f.id == selectedId) selectedId = null
                session.setFeatureVisible(f.id, visible)
            },
            onDownload = { lock.unlocked { exportingFeature = f.id } },
            layerHiddenHere = itsLayer?.let(session::shows) == false,
        )
        if (lock.locked && editableId != f.id) LockedFeatureSheet(
            feature = f,
            units = units,
            format = format,
            track = track,
            onNavigate = onNavigate,
            onEdit = { if (justAdded(f.createdAt)) editableId = f.id else lock.unlock() },
            onDismiss = { editingId = null },
        ) else FeatureEditSheet(
            featureNames = session.library::featureNames,
            feature = f,
            units = units,
            format = format,
            layerName = layer?.takeUnless { it.kind.drawn }?.name,
            otherMap = otherMap?.name,
            onAllMaps = itsLayer?.global == true,
            keepWith = if (f.movesAlone) KeepWith(
                map = (home ?: current).name,
                allMaps = keptWith == null,
                canBeOnAllMaps = session.canShowOnAllMaps(f),
                otherMap = home?.takeIf { it.id != entry.id }?.name,
                onChange = { allMaps -> keepWith(f, if (allMaps) null else (home ?: current).id, back = allMaps == (home == null)) },
            ) else null,
            // Tracks (recorded, or imported with times) can be extended by recording more.
            onContinueTrack = if (canContinue(f, recording.trackId)) ({ requestRecording(f) }) else null,
            trailByLayer = Trails.byLayer(f, layer),
            onTrail = if (f.type == FeatureType.LINE) ({ on -> session.setFeatureTrail(f.id, on) }) else null,
            settings = settings,
            onNavigate = onNavigate,
            // Not for a track being recorded: it's always where you are.
            onAlert = if (f.id != recording.trackId || recording.status == TrackRecorder.Status.PAUSED) ({ alertFor = f.id }) else null,
            alertsOffFor = keptWith?.takeIf { it.id in alertsOffMaps }?.name,
            onSave = session::edit,
            onDelete = {
                if (f.id == selectedId) selectedId = null
                session.delete(f.id)
            },
            onDismiss = { editingId = null }, // stays highlighted until the next tap on the map
            track = track,
            viewOn = if (f.isTrack) ViewOn(
                // One kept with a map shows on others only if they show what's nearby.
                maps = remember(f.points, allMaps, layer?.global, keptWith?.id, nearbyShown) {
                    featureMaps(f, if (layer?.global == true || nearbyShown) allMaps else allMaps.filter { it.id == keptWith?.id }, entry.id)
                },
                onOpen = { m -> if (m.here) showFeature(f) else onShowOn(m.id, f.id) },
            ) else null,
        )
    }

    if (showList) {
        FeatureListSheet(
            features = session.features,
            layers = session.layers,
            nearbyNotes = nearbyNotes,
            shownIds = remember(session.shownFeatures) { session.shownFeatures.mapTo(HashSet()) { it.id } },
            nearbyMaps = session.nearbyMaps,
            nearbyShown = { session.showsNearby(it.id) },
            basemap = basemapSource,
            basemaps = basemaps,
            seeThrough = session.seeThrough,
            // Needs the background drawn under the page, which needs georeferencing.
            canSeeThrough = geo != null && entry.hasMapFile,
            myLocation = myLatLon,
            units = units,
            format = format,
            expanded = expandedGroups,
            actions = FeatureListActions(
                onImport = {
                    if (geo == null) showMessage("This PDF has no location information, so files can't be placed on it.")
                    else lock.unlocked { importLauncher.launch(IMPORT_TYPES) }
                },
                onAddTrails = {
                    if (geo == null) showMessage("This PDF has no location information, so trails can't be added to it.")
                    else {
                        showList = false
                        startAddingTrails()
                    }
                },
                onShow = { f ->
                    showList = false
                    showFeature(f)
                },
                onEdit = { f ->
                    showList = false
                    openEditor(f.id)
                },
                onDownload = { f -> lock.unlocked { exportingFeature = f.id } },
                onContinue = { f ->
                    showList = false
                    requestRecording(f)
                },
                onDelete = { f ->
                    lock.unlockedUnlessNew(f.createdAt) {
                        if (f.id == editingId) editingId = null
                        if (f.id == selectedId) selectedId = null
                        session.delete(f.id)
                    }
                },
                onShowLayer = { layer ->
                    showList = false
                    showFeatures(session.showLayer(layer.id))
                },
                onRenameLayer = { layer, name -> lock.unlocked { session.renameLayer(layer.id, name) } },
                onDeleteLayer = { layer ->
                    lock.unlocked {
                        if (session.features.any { it.layerId == layer.id && it.id == editingId }) editingId = null
                        if (session.features.any { it.layerId == layer.id && it.id == selectedId }) selectedId = null
                        session.deleteLayer(layer.id)
                    }
                },
                onLayerTrails = { layer, on, folders -> lock.unlocked { session.setLayerTrails(layer.id, on, folders) } },
                onLayerGlobal = { layer, on -> lock.unlocked {
                    val recordingInto = global.features.find { it.id == recording.trackId }?.layerId == layer.id
                    when {
                        // It would vanish from this map's list, so it couldn't be changed back here.
                        on && session.features.none { it.layerId == layer.id && session.isNear(it) } ->
                            showMessage("Nothing in \"${layer.name}\" is on or near this map, so it can't be kept with all maps from here.")
                        on -> scope.launch {
                            if (session.setLayerGlobal(layer.id, true)) showMessage("\"${layer.name}\" is now kept with all maps. Tick it in Layers on any other map to show it there.")
                        }
                        recordingInto -> showMessage("A track in \"${layer.name}\" is being recorded. Stop it first.")
                        // Other maps may show it too, so this always asks.
                        else -> localizing = layer
                    }
                } },
                onLayerVisible = { layer, visible ->
                    if (!visible && session.features.any { it.layerId == layer.id && it.id == selectedId }) selectedId = null
                    // Never to nothing: another map's layer needs that map shown too.
                    if (visible) session.showLayer(layer.id) else session.setLayerVisible(layer.id, false)
                },
                onNearbyMapVisible = { map, visible ->
                    if (!visible && session.features.any { it.id == selectedId && nearbyMapOf(it.layerId) == map.id }) selectedId = null
                    session.setNearbyShown(map.id, visible)
                },
                onBasemap = { session.setBasemap(it) },
                onSeeThrough = { session.seeThrough = it },
                onSeeThroughDone = session::saveSeeThrough,
                onFeaturesVisible = { list, visible ->
                    if (!visible && list.any { it.id == selectedId }) selectedId = null
                    session.setFeaturesVisible(list, visible)
                },
                onFeatureVisible = { f, visible ->
                    if (!visible && f.id == selectedId) selectedId = null
                    session.setFeatureVisible(f.id, visible)
                },
            ),
            layerSize = { session.layerSize(it.id) },
            onDismiss = { showList = false },
            recordingId = recording.trackId,
            recordingNow = recording.status == TrackRecorder.Status.RECORDING,
            iconHint = !settings.iconTogglesHintShown,
            onIconHintShown = { settings.iconTogglesHintShown = true },
        )
    }

    recordingControls.Dialogs()

    switchingTo?.let { to ->
        SwitchTrackDialog(
            current = global.features.find { it.id == recording.trackId }?.name ?: "The current track",
            continuing = to.continuing?.name,
            onConfirm = { switchingTo = null; switchTrack(to) },
            onDismiss = { switchingTo = null },
        )
    }

    savingRoute?.let { route -> SaveRouteDialog(route, session.library, recordingControls, ::saveArea, session::isNear) { savingRoute = null } }
    if ((navigationPanelOpen || live != null) && !routeNoticeShown) {
        RouteNoticeDialog(onOk = { settings.routeNoticeShown = true; routeNoticeShown = true })
    }

    if (showAlerts) {
        val alerts by LiveChecks.alerts.collectAsState()
        val alertsWhen by settings.alertsWhen.collectAsState()
        fun withAlerts(features: List<Feature>, everywhere: Boolean = false) = features.mapNotNull { f -> alerts[f.id]?.let { FeatureAlert(f, it, everywhere) } }
        val byMap = session.features.filter { f -> global.features.none { it.id == f.id } }.groupBy { nearbyMapOf(it.layerId) }
        AlertsScreen(
            map = title,
            mapOn = entry.id !in alertsOffMaps,
            alertsWhen = alertsWhen,
            here = withAlerts(byMap[null].orEmpty()),
            // All the global ones, not only those on this map.
            everywhere = withAlerts(global.features, everywhere = true),
            nearby = session.nearbyMaps.map { m -> MapAlerts(m, on = m.id !in alertsOffMaps, withAlerts(byMap[m.id].orEmpty())) }.filter { it.alerts.isNotEmpty() },
            recent = recent.filter { it.route == null },
            units = units,
            onTurnMap = { map, on -> LiveChecks.setMapAlertsOn(map ?: entry.id, on) },
            onSettings = { showAlertSettings = true },
            onTurnAlert = { a, on ->
                // One whose time is up needs a new time first.
                if (on && a.alert.expired(System.currentTimeMillis())) alertFor = a.feature.id
                else LiveChecks.setAlert(a.feature.id, a.alert.copy(on = on))
            },
            onEdit = { alertFor = it.feature.id },
            onShow = { showAlerts = false; showEvent(it) },
            onClear = LiveChecks::clearAlertEvents,
            onBack = { showAlerts = false },
        )
    }
    if (showAlertSettings) SettingsScreen(settings, onRequestLocationPermission, atAlerts = true, onBack = { showAlertSettings = false })
    val alertFeature = session.features.find { it.id == alertFor } ?: global.features.find { it.id == alertFor }
    val alertMap = alertFeature?.takeIf { f -> global.features.none { it.id == f.id } }?.let { session.otherMap(it.layerId) ?: current }
    AlertEditing(alertFeature, alertMap, settings, recordingControls) { alertFor = null }

    replacingWith?.let { route ->
        ReplaceLiveRouteDialog(
            onReplace = { replacingWith = null; startLiveRoute(route) },
            onDismiss = { replacingWith = null },
        )
    }

    importsRead.firstOrNull()?.let { file ->
        key(file) {
            ImportDialog(
                file.contents,
                map = title,
                allMapsAtFirst = settings.importToAllMaps,
                onImport = { allMaps -> importsRead -= file; import(file, allMaps) },
                onDismiss = { importsRead -= file },
            )
        }
    }

    localizing?.let { layer ->
        val nearbyShown by settings.showNearby.collectAsState()
        LocalizeLayerDialog(
            layer = layer,
            nearbyShown = nearbyShown,
            onConfirm = {
                localizing = null
                scope.launch {
                    // Kept with this map from now on, so an off-map area not saved yet is saved first.
                    if (saveArea() && session.setLayerGlobal(layer.id, false)) showMessage("\"${layer.name}\" is now kept with this map.")
                }
            },
            onDismiss = { localizing = null },
        )
    }

    if (confirmingClose) {
        UnaddedTrailsDialog(
            count = pendingCount,
            onKeepEditing = { confirmingClose = false },
            onDiscard = { confirmingClose = false; draft = TrailDraft(); addingTrails = false },
            onAdd = { confirmingClose = false; confirmTrails(); addingTrails = false },
        )
    }

    if (showInfo) MapInfoDialog(current, myLatLon, format, units, basemapSource) { showInfo = false }

    // Looked up each time, so a track that changes while the dialog is open is exported as it is then.
    exportingFeature?.let { id ->
        val track = session.features.firstOrNull { it.id == id } ?: return@let
        val layers = session.layers.filter { it.id == track.layerId }
        val isTrack = track.isTrack
        val hasRaw = remember(id) { RawPositions.exists(id) }
        ExportDialog(
            defaultName = track.name,
            features = listOf(track),
            layers = layers,
            title = if (isTrack) "Download track" else "Download feature",
            // GPX suits a track; KML keeps a point's icon and an area's shape.
            defaultKml = !isTrack,
            onDownload = { name, kml, chosen ->
                exportingFeature = null
                export(name, chosen, layers, kml, "Couldn't export \"${track.name}\". Storage may be full.")
            },
            onDismiss = { exportingFeature = null },
            onDownloadRaw = if (hasRaw) ({ name ->
                exportingFeature = null
                exportRaw(name, id, "Couldn't export the raw GPS positions of \"${track.name}\". Storage may be full.")
            }) else null,
        )
    }

    if (exporting) ExportDialog(
        defaultName = title,
        features = session.features,
        layers = session.layers,
        nearbyMaps = session.nearbyMaps,
        onDownload = { name, kml, chosen ->
            exporting = false
            // A folder from another map says which, as this one may have one of the same name.
            val layers = session.layers.filter { l -> chosen.any { it.layerId == l.id } }
                .map { l -> session.otherMap(l.id)?.let { l.copy(name = "${l.name} (${it.name})") } ?: l }
            export(name, chosen, layers, kml, "Couldn't export the features. Storage may be full.")
        },
        onDismiss = { exporting = false },
        tickedAtFirst = { f -> exportedByDefault(f, session.layers.find { it.id == f.layerId }, session.nearbyBox) },
    )
}

@Composable
private fun MapMenu(
    /** False for an off-map area: no PDF to export, and no whole map to zoom to (it zooms to its features). */
    hasPdf: Boolean,
    canZoomToFeatures: Boolean,
    onZoomToFeatures: () -> Unit,
    canExport: Boolean,
    canImport: Boolean,
    onImport: () -> Unit,
    onSavePdf: () -> Unit,
    onZoomToMap: () -> Unit,
    onExport: () -> Unit,
    onAlerts: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "More") }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Proximity alerts") }, onClick = { open = false; onAlerts() })
            if (hasPdf) DropdownMenuItem(text = { Text("Zoom to whole map") }, onClick = { open = false; onZoomToMap() })
            else DropdownMenuItem(text = { Text("Zoom to features") }, enabled = canZoomToFeatures, onClick = { open = false; onZoomToFeatures() })
            DropdownMenuItem(text = { Text("Import GPX / KML…") }, enabled = canImport, onClick = { open = false; onImport() })
            DropdownMenuItem(text = { Text("Download features…") }, enabled = canExport, onClick = { open = false; onExport() })
            if (hasPdf) DropdownMenuItem(text = { Text("Export PDF…") }, onClick = { open = false; onSavePdf() })
        }
    }
}

@Composable
private fun StatusLine(
    geo: GeoReference?,
    location: Location?,
    fixAgeSeconds: Double?,
    hasPermission: Boolean,
    locationOn: Boolean,
    format: CoordinateFormat,
    units: Units,
    onRequestPermission: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onCopy: (LatLon) -> Unit,
) {
    val myLatLon = location?.let { LatLon(it.latitude, it.longitude) }
    val stale = fixAgeSeconds != null && fixAgeSeconds > STALE_FIX_SECONDS
    val text: String
    var action: (() -> Unit)? = null
    var actionLabel = "Allow"
    // Only while your coordinates show: once GPS is lost, an old position could pass for where you are.
    var copy: (() -> Unit)? = null
    when {
        geo == null -> text = "This PDF has no location information, so GPS is unavailable."
        !hasPermission -> { text = "Location permission is off."; action = onRequestPermission }
        !locationOn -> { text = "Device location is off."; action = onOpenLocationSettings; actionLabel = "Turn on" }
        myLatLon == null -> text = "Waiting for GPS…"
        stale -> {
            val minutes = ((fixAgeSeconds ?: 0.0) / 60).toInt()
            text = "GPS signal lost · last fix " + if (minutes < 1) "${(fixAgeSeconds ?: 0.0).toInt()} s ago" else "$minutes min ago"
        }
        // The same off the map: what matters is where you are, not how far the map's edge is.
        else -> {
            val acc = location?.accuracy?.let { " ±" + Formats.distance(it.toDouble(), units) } ?: ""
            text = Formats.coordinate(myLatLon, format) + acc
            copy = { onCopy(myLatLon) }
        }
    }
    Row(
        Modifier.fillMaxWidth().height(44.dp * LocalDensity.current.fontScale.coerceIn(1f, 2f))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(copy?.let { Modifier.clickable(onClickLabel = "Copy your coordinates", role = Role.Button, onClick = it) } ?: Modifier)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = copy == null))
        if (copy != null) Icon(Icons.Filled.ContentCopy, null, Modifier.padding(start = 8.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) TextButton(onClick = action) { Text(actionLabel) }
    }
}

/** What a toolbar button runs (a Track, Navigation), while there is one. */
private enum class Running { ON, PAUSED, ARRIVED }

/**
 * [running]: while what it runs is on, the icon sits on a filled pill (Material's active
 * indicator) and [activeLabel] replaces [label]; while it's paused, the pill is only outlined
 * and the label says Paused (or Arrived, once navigation has).
 */
private class ToolbarItem(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val badge: Int = 0,
    val running: Running? = null,
    val activeLabel: String = label,
    val onClick: () -> Unit,
) {
    val shownLabel get() = when (running) {
        Running.ON -> activeLabel
        Running.PAUSED -> "Paused"
        Running.ARRIVED -> "Arrived"
        null -> label
    }
}

/**
 * The main toolbar's buttons, all equally wide. With large text, the labels stop growing (all
 * together) once their longest word fills its button; a label of two words can use two lines.
 */
@Composable
private fun Toolbar(items: List<ToolbarItem>) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        // A little less than there is, so rounding can't break a word onto a second line.
        val room = with(density) { (maxWidth / items.size - 6.dp).toPx() }
        // Every label a button can show, so the size doesn't change when one starts or stops.
        // Measured bold, as a running one's label is drawn.
        val bold = style.copy(fontWeight = FontWeight.Bold)
        val widest = items.flatMap { listOf(it.label, it.activeLabel) + (if (it.activeLabel != it.label) listOf("Paused", "Arrived") else emptyList()) }
            .flatMap { it.split(' ') }.maxOf { measurer.measure(it, bold).size.width }
        val scale = (room / widest).coerceAtMost(1f)
        // Scaled in pixels: from Android 14, large text isn't in proportion to its size in sp.
        fun TextUnit.scaled() = with(density) { (toPx() * scale).toSp() }
        val labelStyle = style.copy(fontSize = style.fontSize.scaled(), lineHeight = style.lineHeight.scaled(), letterSpacing = style.letterSpacing.scaled())
        Row(Modifier.fillMaxWidth()) {
            for (item in items) {
                val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (item.enabled) 1f else 0.38f)
                TextButton(
                    onClick = item.onClick,
                    enabled = item.enabled,
                    // The usual rounded ends would cut off a label that fills the width.
                    shape = RectangleShape,
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val pill = when (item.running) {
                            Running.ON -> Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                            Running.PAUSED, Running.ARRIVED -> Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            null -> Modifier
                        }
                        BadgedBox(badge = { if (item.badge > 0) Badge { Text("${item.badge}") } }) {
                            Box(Modifier.size(width = 56.dp, height = 30.dp).then(pill), contentAlignment = Alignment.Center) {
                                Icon(item.icon, null, tint = if (item.running == Running.ON) MaterialTheme.colorScheme.onPrimaryContainer else tint)
                            }
                        }
                        Text(
                            item.shownLabel,
                            style = if (item.running != null) labelStyle.copy(fontWeight = FontWeight.Bold) else labelStyle,
                            color = tint,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            // Read as the button's name and its state ("Navigate, Paused"), so two Paused buttons differ.
                            modifier = Modifier.semantics {
                                if (item.running != null) {
                                    contentDescription = item.label
                                    stateDescription = item.shownLabel
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** The background map's credit, linking to its source's page. */
@Composable
private fun BasemapAttribution(source: BasemapSource, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    // Deliberately faint: it's on screen only briefly and shouldn't compete with the map.
    Text(
        source.shortCredit,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.4f), MaterialTheme.shapes.extraSmall)
            .then(
                source.creditUrl?.let { url -> Modifier.clickable(onClickLabel = "Open the ${source.label} credits page") { uriHandler.openUri(url) } }
                    ?: Modifier,
            )
            .padding(horizontal = 6.dp, vertical = 3.dp),
    )
}

/** Seconds since [location] was fixed, re-checked every few seconds; null without one. */
@Composable
private fun rememberFixAge(location: Location?): Double? {
    var clockNanos by remember { mutableLongStateOf(SystemClock.elapsedRealtimeNanos()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            clockNanos = SystemClock.elapsedRealtimeNanos()
        }
    }
    return location?.let { ((clockNanos - it.elapsedRealtimeNanos) / 1e9).coerceAtLeast(0.0) }
}

/** Fetches the background tiles in view, only while the map is on screen. */
@Composable
private fun BasemapRequests(basemap: BasemapTiles, source: BasemapSource, proj: MapProjection, viewport: MapViewport) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    LaunchedEffect(proj, lifecycleOwner, source) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                // Throttled, not debounced: compass turns or a long pan never pause long enough
                // for a debounce, and a pinch mustn't queue every zoom level in between.
                snapshotFlow { visibleTiles(proj, viewport, density.density, source.maxZoom).toSet() }.conflate().collect {
                    basemap.request(source, it.toList())
                    delay(80)
                }
            } finally {
                basemap.cancelAll()
            }
        }
    }
}

/** A file read but not imported yet: [data] is its layer. */
private class ReadFile(val data: MapFeatures, val contents: ImportContents)

/** Reads a GPX, KML or KMZ file as a new layer, projected ready to draw. */
private suspend fun readImport(context: Context, uri: Uri, session: MapSession): ReadFile = withContext(Dispatchers.IO) {
    val name = context.displayName(uri) ?: "Imported"
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(MAX_IMPORT_BYTES + 1) }
        ?: throw FeatureImportException("Couldn't open the file.")
    if (bytes.size > MAX_IMPORT_BYTES) throw FeatureImportException("The file is too large to import.")
    val palette = MapStyle.featureColors.filterKeys { it != "Black" }.values.toList()
    val color = palette[(session.layers.count { !it.kind.drawn } + 3) % palette.size].toArgb()
    // Projected off the main thread, so the first frame doesn't stall on long tracks.
    val data = FeatureImport.parse(name, bytes, color)
    data.features.forEach { session.geometry?.shape(it) }
    // An off-map area grows to take in what's kept with it, so nothing is outside it.
    val geo = session.entry.geo.takeUnless { session.entry.offMap }
    ReadFile(data, ImportContents.of(name, data.features, onMap = { p -> geo == null || geo.contains(p) }, near = session::isNear))
}

/** Under the top bar: the background map's credit and the compass. */
@Composable
private fun MapTopOverlay(
    basemap: BasemapSource?,
    showCredit: Boolean,
    /** Null hides the compass. */
    northAngle: Float?,
    onNorthUp: () -> Unit,
    modifier: Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        AnimatedVisibility(visible = basemap != null && showCredit, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.weight(1f, fill = false)) {
            BasemapAttribution(basemap ?: BasemapSource.OSM)
        }
        Spacer(Modifier.weight(1f))
        if (northAngle != null) CompassButton(northAngle = northAngle, onClick = onNorthUp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapTopBar(title: String, onBack: () -> Unit, onSearch: (() -> Unit)?, onInfo: () -> Unit, menu: @Composable () -> Unit, modifier: Modifier) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        actions = {
            if (onSearch != null) IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "Search or go to coordinates") }
            IconButton(onClick = onInfo) { Icon(Icons.Filled.Info, "Map info") }
            menu()
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
        modifier = modifier,
    )
}

@Composable
private fun LocateButton(compass: Boolean, following: Boolean, onClick: () -> Unit) {
    FloatingActionButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.semantics {
            stateDescription = when {
                compass && following -> "Compass mode"
                compass -> "Compass mode, not following"
                following -> "Following"
                else -> "Not following"
            }
        },
    ) {
        Icon(
            when {
                compass -> Icons.Filled.Explore
                following -> Icons.Filled.GpsFixed
                else -> Icons.Filled.GpsNotFixed
            },
            when {
                compass && following -> "Compass mode. Tap for north up."
                // While a tool is open a tap only centres on you, so not "follow".
                compass -> "Compass mode. Tap for your location."
                following -> "Following you. Tap for compass mode."
                else -> "My location"
            },
            // Coloured while it follows you; in compass mode after panning away, the compass
            // icon shows uncoloured, like the plain one.
            tint = if (following) MapStyle.locationDot else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun MainToolbar(
    georeferenced: Boolean,
    shownCount: Int,
    onAdd: () -> Unit,
    navigating: Boolean,
    navigation: Running?,
    recording: Running?,
    onNavigate: () -> Unit,
    onTrack: () -> Unit,
    onLayers: () -> Unit,
) {
    Toolbar(
        listOf(
            ToolbarItem(Icons.Filled.Add, "Add", enabled = georeferenced, onClick = onAdd),
            ToolbarItem(
                Icons.Filled.Navigation, "Navigate", enabled = georeferenced || navigating,
                running = navigation, activeLabel = "Navigating", onClick = onNavigate,
            ),
            // Works on maps without location information too: the track is kept in Tracks & features. Like Navigate, it opens the details while active.
            ToolbarItem(Icons.Filled.FiberManualRecord, "Track", running = recording, activeLabel = "Recording", onClick = onTrack),
            ToolbarItem(Icons.Filled.Layers, "Layers", badge = shownCount, onClick = onLayers),
        ),
    )
}

@Composable
private fun LocalizeLayerDialog(layer: FeatureLayer, nearbyShown: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Keep with this map?") },
        text = {
            Text(
                "All of \"${layer.name}\" will move to this map, and no longer be in Tracks & features. " +
                    if (nearbyShown) "On other maps near it, it will be listed with this map's features, hidden at first." else "It will stop showing on other maps.",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Move here") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Closing with trails drawn or picked but not added. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnaddedTrailsDialog(count: Int, onKeepEditing: () -> Unit, onDiscard: () -> Unit, onAdd: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text("Add ${if (count == 1) "this trail" else "these $count trails"}?") },
        text = { Text("You've drawn or selected trails that haven't been added yet.") },
        // Wraps onto more lines with large fonts.
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onKeepEditing) { Text("Keep editing") }
                TextButton(onClick = onDiscard) { Text("Discard") }
                TextButton(onClick = onAdd) { Text("Add") }
            }
        },
    )
}

private enum class AddMode(val label: String) { POINT("Point"), LINE("Line"), AREA("Area") }

/** The + tool: a point aimed with the crosshair, or a line or area tapped out on the map. */
@Composable
private fun AddPanel(
    mode: AddMode,
    /** Under the crosshair, for a point. */
    target: LatLon,
    /** Tapped so far, for a line or area. */
    points: List<LatLon>,
    format: CoordinateFormat,
    units: Units,
    onModeChange: (AddMode) -> Unit,
    onUndo: () -> Unit,
    onPlace: () -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeChips(AddMode.entries, mode, { it.label }, onModeChange, Modifier.weight(1f))
            if (mode != AddMode.POINT) IconButton(onClick = onUndo, enabled = points.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, "Remove last point") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Cancel adding") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (mode == AddMode.POINT) {
                Column(Modifier.weight(1f)) {
                    Text("Move the map to aim the crosshair", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Two lines if need be: DMS and UTM are wide beside the button.
                    Text(Formats.coordinate(target, format), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onPlace) { Text("Save point") }
            } else {
                val area = mode == AddMode.AREA
                val (result, isHint) = when {
                    points.size < 2 -> "Tap the map to add points" to true
                    area && points.size == 2 -> "Add one more point" to true
                    area -> "${Formats.area(Geodesy.area(points), units)} · perimeter ${Formats.distance(Geodesy.pathLength(points + points.first()), units)}" to false
                    else -> Formats.distance(Geodesy.pathLength(points), units) to false
                }
                ResultText(result, isHint, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = onSave, enabled = !isHint) { Text(if (area) "Save area" else "Save line") }
            }
        }
    }
}

/** What can be done at a long-pressed spot. */
@Composable
private fun PressedPanel(
    at: LatLon,
    me: LatLon?,
    format: CoordinateFormat,
    units: Units,
    onCopy: () -> Unit,
    onRoute: () -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    Formats.coordinate(at, format),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // Announced, since it replaces the toolbar without anything being tapped there.
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (me != null) {
                    val dir = Geodesy.compassPoint(Geodesy.bearing(me, at))
                    Text(
                        "${Formats.distance(Geodesy.distance(me, at), units)} $dir of you",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
        }
        // Scrolls rather than squeezing the buttons at large font sizes.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            val compact = PaddingValues(horizontal = 12.dp)
            OutlinedButton(onClick = onCopy, contentPadding = compact) {
                Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy")
            }
            OutlinedButton(onClick = onRoute, contentPadding = compact) {
                Icon(Icons.Filled.Route, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Find route")
            }
            Button(onClick = onAdd, contentPadding = compact) {
                Icon(Icons.Filled.AddLocationAlt, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add point")
            }
        }
    }
}

/** One choice of several, as chips that scroll rather than squeeze at large font sizes. */
@Composable
private fun <T> ModeChips(modes: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in modes) FilterChip(selected = selected == m, onClick = { onSelect(m) }, label = { Text(label(m)) })
    }
}

/** A measurement, or a hint (smaller) while there isn't one yet. */
@Composable
internal fun ResultText(text: String, isHint: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        style = if (isHint) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

private enum class TrailMode(val label: String) { DRAW("Draw"), PICK("Pick from map") }

/**
 * Adding trails: drawing them point by point, or picking lines printed in the PDF. Nothing is
 * saved until it's confirmed; closing with anything pending asks first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrailPanel(
    /** False for an off-map area, which has no lines of its own to pick. */
    canPick: Boolean,
    mode: TrailMode,
    /** Points of the trail being drawn. */
    points: Int,
    trailNumber: Int,
    /** Trails drawn or picked, waiting to be confirmed. */
    pending: Int,
    /** The trails to snap to while drawing; null while they're found. */
    drawing: TrailNetwork?,
    canUndo: Boolean,
    /** The PDF's lines; null while they're read. */
    lines: MapLines?,
    selected: Int,
    /** The unused lines drawn like the last one tapped, if any. */
    likeLast: List<Int>?,
    likeAllSelected: Boolean,
    onModeChange: (TrailMode) -> Unit,
    onUndo: () -> Unit,
    onNextTrail: () -> Unit,
    onSelectLike: (List<Int>) -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!canPick) Text("Draw trails", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            else SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                TrailMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = mode == m,
                        onClick = { onModeChange(m) },
                        shape = SegmentedButtonDefaults.itemShape(i, TrailMode.entries.size),
                        icon = {},
                    ) { Text(m.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Done adding trails") }
        }
        // The buttons go under the text when they don't fit beside it (large fonts).
        FlowRow(horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically) {
            val compact = PaddingValues(horizontal = 12.dp)
            val like = likeLast.orEmpty()
            Text(
                if (mode == TrailMode.DRAW) {
                    when {
                        drawing == null -> "Finding the trails…"
                        points > 0 -> "Trail $trailNumber · $points ${if (points == 1) "point" else "points"}"
                        trailNumber > 1 -> "Tap to start the next trail"
                        else -> "Tap points along a trail"
                    }
                } else {
                    when {
                        lines == null -> "Reading the map's lines…"
                        lines.lines.isEmpty() -> "This map is an image, so there are no lines to pick. Draw the trails or import them."
                        // A style drawn this often is more likely contours or a grid than trails.
                        like.size > MANY_LIKE && likeAllSelected -> "That many lines drawn alike may not be trails."
                        selected == 0 -> "Tap lines on the map to select them"
                        else -> "$selected selected"
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).heightIn(max = 48.dp).verticalScroll(rememberScrollState()),
            )
            if (mode == TrailMode.DRAW && points > 0) {
                TextButton(onClick = onNextTrail, enabled = points >= 2, contentPadding = compact) { Text("Next trail") }
            }
            if (mode == TrailMode.PICK && like.size > 1 && !likeAllSelected) {
                TextButton(onClick = { onSelectLike(like) }, contentPadding = compact) { Text("All ${like.size} like it") }
            }
            if (pending > 0) {
                Button(onClick = onConfirm, contentPadding = compact) { Text("Confirm $pending ${if (pending == 1) "trail" else "trails"}") }
            }
        }
    }
}

private const val MANY_LIKE = 300

/** A scale bar for the centre of the screen, at a round length no wider than ~100dp. */
@Composable
private fun ScaleBar(geo: GeoReference, viewport: MapViewport, units: Units) {
    val density = LocalDensity.current
    val maxPx = with(density) { 100.dp.toPx() }
    val c = viewport.center
    val metersPerPx = Geodesy.distance(
        geo.toLatLon(c),
        geo.toLatLon(PagePoint(c.x + maxPx / viewport.scale, c.y)),
    ) / maxPx
    if (metersPerPx <= 0 || metersPerPx.isNaN()) return
    val (meters, label) = niceScaleLength(metersPerPx * maxPx, units)
    val widthDp = with(density) { (meters / metersPerPx).toFloat().toDp() }
    Column(
        Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.small).padding(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
        Box(Modifier.width(widthDp).height(4.dp).background(MaterialTheme.colorScheme.onSurface))
    }
}

private fun niceScaleLength(maxMeters: Double, units: Units): Pair<Double, String> {
    val unit = when {
        units == Units.METRIC -> 1.0
        maxMeters < Formats.METERS_PER_MILE / 4 -> Formats.METERS_PER_FOOT
        else -> Formats.METERS_PER_MILE
    }
    val maxUnits = maxMeters / unit
    var nice = 1e-3
    for (exp in -3..6) for (m in listOf(1.0, 2.0, 5.0)) {
        val v = m * Math.pow(10.0, exp.toDouble())
        if (v <= maxUnits) nice = v
    }
    val label = when {
        units == Units.METRIC && nice >= 1000 -> "${fmt(nice / 1000)} km"
        units == Units.METRIC -> "${fmt(nice)} m"
        unit == Formats.METERS_PER_FOOT -> "${fmt(nice)} ft"
        else -> "${fmt(nice)} mi"
    }
    return nice * unit to label
}

private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else v.toString()

@Composable
private fun MapInfoDialog(entry: MapEntry, me: LatLon?, format: CoordinateFormat, units: Units, basemap: BasemapSource?, onDismiss: () -> Unit) {
    val geo = entry.geo
    val context = LocalContext.current
    val rows = buildList {
        if (entry.offMap) add("Off-map area" to "No map file: only the background map, around where it was made.")
        else if (!entry.fileRemoved) add("File size" to android.text.format.Formatter.formatShortFileSize(context, entry.fileSize))
        if (entry.fileRemoved) add("Map file" to "Deleted, with its features kept. You can put it back from the map's menu in My Maps.")
        else if (entry.fileMissing) add("Map file" to "Missing, for example after restoring a backup. Put it back from the map's menu in My Maps.")
        if (basemap != null) add("Background map" to "${basemap.label} · ${basemap.credit}")
        if (!entry.offMap) add("Page size" to "${entry.pageWidth} × ${entry.pageHeight} pt")
        if (entry.pageCount > 1) add("Pages" to "${entry.pageCount}; only the first is shown")
        if (geo == null) {
            add("Georeferenced" to "No")
        } else {
            if (!entry.offMap) add("Coordinate system" to (geo.crsName ?: "Unknown"))
            if (geo.oldDatum) add("Accuracy" to "This datum's shift from GPS (WGS84) isn't applied, so positions may be off by tens to hundreds of metres.")
            add((if (entry.offMap) "Centre" else "Map centre") to Formats.coordinate(geo.center, format))
            if (me != null) {
                val d = if (entry.offMap) Geodesy.distance(me, geo.center) else geo.distanceFromMap(me)
                add("You are" to if (entry.offMap) "${Formats.distance(d, units)} from its centre" else if (d == 0.0) "On this map" else "${Formats.distance(d, units)} away")
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text(entry.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, v) in rows) {
                    Column {
                        Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(v, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
    )
}

private const val MAX_IMPORT_BYTES = 50 * 1024 * 1024

/** Listed first in the picker; any file is accepted because providers often mislabel GPX/KML. */
private val IMPORT_TYPES = arrayOf(
    "application/gpx+xml",
    "application/vnd.google-earth.kml+xml",
    "application/vnd.google-earth.kmz",
    "application/xml",
    "text/xml",
    "application/octet-stream",
    "*/*",
)

/** What to record once the current track is stopped: a new track, or more of [continuing]. */
private class TrackSwitch(val continuing: Feature?)

/** The maps [f] is on or near, [hereId] first, then the rest by name with archived ones last. */
internal fun featureMaps(f: Feature, maps: List<MapEntry>, hereId: String?): List<FeatureMap> =
    maps.filter { m -> m.nearbyBox()?.let { overlaps(f, it) } == true }
        .sortedWith(compareBy<MapEntry>({ it.id != hereId }, { it.archived }, { it.name.lowercase() }))
        .map { FeatureMap(it.id, it.name, here = it.id == hereId, archived = it.archived) }
internal const val STALE_FIX_SECONDS = 30
/** A route from you starts again from where you are once you've moved this far (m). */
private const val ROUTE_START_M = 10.0

/** Height of the bottom panel's content in every mode (toolbar, adding, navigate, search). */
private val PANEL_HEIGHT = 112.dp

/** How many times starting navigation lists the buzzes, unless Got it is tapped sooner. */
private const val BUZZ_LEGEND_TIMES = 3

/** A message that a swipe either way dismisses, so it needn't be waited out. */
@Composable
private fun SwipeableSnackbar(data: SnackbarData) =
    SwipeToDismissBox(rememberSwipeToDismissBoxState(), backgroundContent = {}, onDismiss = { data.dismiss() }) { Snackbar(data) }
