package org.geotrailmaps

import android.Manifest
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.geotrailmaps.data.ImportException
import org.geotrailmaps.data.MapEntry
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.data.offMapEntry
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.Units
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.location.LocationTracker
import org.geotrailmaps.render.BasemapTiles
import org.geotrailmaps.render.PdfWorker
import org.geotrailmaps.data.FolderBackup
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.track.GpsService
import org.geotrailmaps.track.RecordingActionReceiver
import org.geotrailmaps.track.StillReminder
import org.geotrailmaps.track.TrackRecorder
import org.geotrailmaps.ui.MapListScreen
import org.geotrailmaps.ui.deleteMapQuestion
import org.geotrailmaps.ui.SettingsScreen
import org.geotrailmaps.ui.TracksScreen
import org.geotrailmaps.ui.map.MapScreen
import org.geotrailmaps.ui.map.StopNavigatingDialog
import org.geotrailmaps.ui.map.saveAsLine
import org.geotrailmaps.ui.map.ActivityBar
import org.geotrailmaps.ui.map.AllAlertsScreen
import org.geotrailmaps.ui.map.LiveRouteDetails
import org.geotrailmaps.ui.map.rememberRecordingControls
import org.geotrailmaps.ui.map.defaultRouteName
import org.geotrailmaps.ui.RenameDialog
import org.geotrailmaps.live.LiveNow
import org.geotrailmaps.ui.map.STALE_FIX_SECONDS
import org.geotrailmaps.ui.theme.AppTheme

class App : Application() {
    // This also runs in PdfRenderService's isolated process, which has no permissions and can't
    // read the app's files or use most system services. Put startup work below the isIsolated
    // return: there it would throw, the worker would die as it starts, and no map would render.
    override fun onCreate() {
        super.onCreate()
        if (Process.isIsolated()) return
        FolderBackup.init(this, lazy { library })
        TrackRecorder.init(this, lazy { library })
        LiveChecks.init(this, lazy { settings }, lazy { library })
    }

    val library by lazy { MapLibrary(this) }
    val settings by lazy { Settings(this) }
    val tracker by lazy { LocationTracker(this) }
    val basemap by lazy { BasemapTiles(this) }
}

class MainActivity : ComponentActivity() {
    /** A file handed to us by another app ("Open with" / "Share"). */
    private val incoming = MutableStateFlow<Uri?>(null)

    private lateinit var lock: ScreenLock
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = lock.check()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        // The root Surface gives every screen the theme's background and text colours.
        lock = ScreenLock(this)
        val app = application as App
        // Paused too, so they can be resumed there.
        fun wanted() = app.settings.useWhileLocked.value &&
            (TrackRecorder.state.value.status != TrackRecorder.Status.IDLE || LiveChecks.live.value?.arrived == false)
        lock.want(wanted()) // before it's first shown, as it may be opened over the lock screen
        if (savedInstanceState == null && intent?.action == OPEN_WHILE_LOCKED) lock.openedFromNotification()
        lifecycleScope.launch {
            combine(app.settings.useWhileLocked, TrackRecorder.state, LiveChecks.live) { _, _, _ -> wanted() }.distinctUntilChanged().collect(lock::want)
        }
        registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        setContent { CompositionLocalProvider(LocalScreenLock provides lock) { AppTheme { Surface { AppRoot(app, incoming) } } } }
    }

    override fun onStart() {
        super.onStart()
        lock.check()
    }

    override fun onResume() {
        super.onResume()
        lock.check()
    }

    override fun onStop() {
        lock.stopped()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(unlockReceiver)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        if (intent.action == OPEN_WHILE_LOCKED) lock.openedFromNotification()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == STOP_NAVIGATING || intent?.action == STOP_ROUTE || intent?.action == STOP_ALL) LiveChecks.stopAsked.value = LiveChecks.live.value != null
        // Stop in the reminder opens the app to ask: it's answered there.
        if (intent?.action == STOP_ROUTE || intent?.action == STOP_ALL) StillReminder.cancel(this)
        // Stop in the reminder while recording and navigating: the recording stops as from its own notification.
        if (intent?.action == STOP_ALL) sendBroadcast(Intent(this, RecordingActionReceiver::class.java).setAction(RecordingActionReceiver.STOP))
        if (intent?.action == RESUME_TRACK || intent?.action == RESUME_ROUTE) LiveChecks.resumeAsked.value = intent.action
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (uri != null) incoming.value = uri
    }

    companion object {
        /** From the ongoing notification, by way of [LockScreenActivity]. */
        const val OPEN_WHILE_LOCKED = "org.geotrailmaps.OPEN_WHILE_LOCKED"
        /** From the notification: opens the app to ask about stopping the Live Route. */
        const val STOP_NAVIGATING = "org.geotrailmaps.STOP_NAVIGATING"
        const val RESUME_TRACK = "org.geotrailmaps.RESUME_TRACK"
        const val RESUME_ROUTE = "org.geotrailmaps.RESUME_ROUTE"
        /** From the still-moving reminder: asks about stopping the Live Route. */
        const val STOP_ROUTE = "org.geotrailmaps.STOP_ROUTE"
        /** The same, and stops the recording. */
        const val STOP_ALL = "org.geotrailmaps.STOP_ALL"
    }
}

@Composable
private fun AppRoot(app: App, incoming: MutableStateFlow<Uri?>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val lock = LocalScreenLock.current

    val basemaps by app.settings.basemaps.collectAsState()
    LaunchedEffect(basemaps) { app.basemap.pruneCaches(basemaps) }

    val activity = LocalActivity.current
    val locationPermissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    fun permissionGranted() = locationPermissions.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    var hasLocationPermission by remember { mutableStateOf(permissionGranted()) }
    // After repeated denials Android stops showing the dialog; then we send the user to app settings.
    // Precise location counts too: recording asks for it when only approximate was allowed.
    var dialogBlocked by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasLocationPermission = it.values.any { granted -> granted }
        if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) GpsService.update(app)
        dialogBlocked = it[Manifest.permission.ACCESS_FINE_LOCATION] != true &&
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == false
    }
    val requestLocationPermission = {
        // Android's own screens for this don't show over the lock screen.
        lock.unlocked {
            if (dialogBlocked) {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            } else {
                permissionLauncher.launch(locationPermissions)
            }
        }
    }
    LaunchedEffect(Unit) { if (!hasLocationPermission) requestLocationPermission() }
    // Failed saves and import notes, from any screen; a repeat within a few seconds isn't shown again.
    LaunchedEffect(Unit) {
        var last = "" to 0L
        app.library.messages.collect { message ->
            val now = SystemClock.elapsedRealtime()
            if (message != last.first || now - last.second > 5_000) {
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                last = message to now
            }
        }
    }
    LaunchedEffect(Unit) { FolderBackup.problems.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    // Leaving the app backs up what's changed now, rather than after the usual wait.
    LifecycleStartEffect(Unit) { onStopOrDispose { FolderBackup.soon(0) } }
    LifecycleStartEffect(hasLocationPermission) {
        hasLocationPermission = permissionGranted() // may have been granted in system settings
        if (hasLocationPermission) app.tracker.start()
        // A Live Route left from before a restart starts getting Positions again.
        GpsService.update(app)
        onStopOrDispose { app.tracker.stop() }
    }

    // The PDF renderer is ready while the app is on screen, so maps open without waiting for it.
    LifecycleStartEffect(Unit) {
        val worker = PdfWorker.hold(app)
        onStopOrDispose { worker.close() }
    }

    var openMapId by rememberSaveable { mutableStateOf<String?>(null) }
    /** A map and a feature to zoom to once that map opens (a track opened from its list of maps). */
    var focus by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showTracks by rememberSaveable { mutableStateOf(false) }
    /**
     * An off-map area opened from My Maps and not named yet: open while [openMapId] is its id.
     * It's in the library once something is added to it.
     */
    var offMap by remember { mutableStateOf<MapEntry?>(null) }
    LaunchedEffect(Unit) {
        app.library.takeStartupNotice()?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        if (TrackRecorder.takeRecoveredFlag()) {
            Toast.makeText(context, "An unfinished track was recovered and paused. It's in Tracks & features.", Toast.LENGTH_LONG).show()
        }
    }
    var importing by remember { mutableStateOf(false) }

    // Start on the map left open last time, if you're on or near it. Read before the effect
    // below records the current (empty) screen.
    val lastMapId = remember { app.settings.lastOpenMap }
    var reopenChecked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (reopenChecked) return@LaunchedEffect
        reopenChecked = true
        if (!app.settings.reopenLastMap.value || incoming.value != null) return@LaunchedEffect
        val geo = lastMapId?.let(app.library::get)?.geo ?: return@LaunchedEffect
        // Wait briefly for a fix, but give up as soon as you go somewhere yourself.
        val fix = withTimeoutOrNull(REOPEN_WAIT_MS) {
            merge(
                app.tracker.location.filterNotNull(),
                snapshotFlow { openMapId != null || showSettings || showTracks || importing }.filter { it }.map { null },
            ).first()
        } ?: return@LaunchedEffect
        if (geo.distanceFromMap(LatLon(fix.latitude, fix.longitude)) <= REOPEN_NEAR_METERS) openMapId = lastMapId
    }
    LaunchedEffect(openMapId) {
        app.settings.lastOpenMap = openMapId
        openMapId?.let(LiveChecks::mapOpened)
    }

    /** Imports [uris] one by one. A single map opens; several stay in the list, with a summary. */
    fun import(uris: List<Uri>) = scope.launch {
        importing = true
        val imported = mutableListOf<String>()
        val errors = mutableListOf<String>()
        try {
            for (uri in uris) {
                try {
                    imported += app.library.import(uri).id
                } catch (e: ImportException) {
                    errors += e.message ?: "Import failed"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += "Import failed: ${e.message ?: e.javaClass.simpleName}"
                }
            }
        } finally {
            importing = false
        }
        when {
            uris.size == 1 && imported.size == 1 -> openMapId = imported.single()
            errors.isEmpty() -> snackbar.showSnackbar("Imported ${imported.size} maps")
            imported.isEmpty() && errors.size == 1 -> snackbar.showSnackbar(errors.single())
            // The first problem, and how many more, so one bad file doesn't hide the rest.
            else -> snackbar.showSnackbar(
                "Imported ${imported.size} of ${uris.size} maps. ${errors.first()}" +
                    if (errors.size > 1) " (and ${errors.size - 1} more)" else "",
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) import(uris) }

    /** The map whose PDF is being saved, while the system's save dialog is open. */
    var savingPdfOf by rememberSaveable { mutableStateOf<String?>(null) }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val id = savingPdfOf
        savingPdfOf = null
        if (uri != null && id != null) scope.launch {
            snackbar.showSnackbar(if (app.library.exportPdf(id, uri)) "Exported the PDF." else "Couldn't export the PDF.")
        }
    }

    /** The map whose missing file is being put back, while the system's file picker is open. */
    var reattachingTo by rememberSaveable { mutableStateOf<String?>(null) }
    val reattach = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = reattachingTo
        reattachingTo = null
        if (uri != null && id != null) scope.launch {
            val error = try {
                app.library.reattach(id, uri)
                null
            } catch (e: ImportException) {
                e.message
            }
            snackbar.showSnackbar(error ?: "The map file is back.", withDismissAction = error != null, duration = if (error != null) SnackbarDuration.Long else SnackbarDuration.Short)
        }
    }

    val pending by incoming.collectAsState()
    LaunchedEffect(pending) {
        val uri = pending ?: return@LaunchedEffect
        incoming.value = null
        openMapId = null
        focus = null
        showSettings = false
        showTracks = false
        import(listOf(uri))
    }

    val maps by app.library.maps.collectAsState()
    val location by app.tracker.location.collectAsState()
    val units by app.settings.units.collectAsState()
    val mapSort by app.settings.mapSort.collectAsState()
    val openEntry = maps.find { it.id == openMapId } ?: offMap?.takeIf { it.id == openMapId }
    // Left without being named: nothing was added, so there's nothing to keep.
    LaunchedEffect(openMapId) { if (offMap?.id != openMapId) offMap = null }

    /** Set by the open map: saves it first if it's an off-map area not saved yet; false if it couldn't be. */
    val saveOpenArea = remember { mutableStateOf({ true }) }

    val stopAsked by LiveChecks.stopAsked.collectAsState()
    val live by LiveChecks.live.collectAsState()
    /** Save and stop was pressed: the route is being named. */
    var namingToStop by remember { mutableStateOf<LiveNow?>(null) }
    namingToStop?.let { l ->
        RenameDialog(
            title = "Save route",
            initial = remember(l.id) { defaultRouteName() },
            confirm = "Save and stop",
            onRename = { name ->
                namingToStop = null
                if (!saveOpenArea.value()) return@RenameDialog
                // Kept if it couldn't be saved (the library says why), or another has started since.
                scope.launch { if (saveAsLine(app.library, l.route, name).second.await() && LiveChecks.live.value?.id == l.id) LiveChecks.stop() }
            },
            onDismiss = { namingToStop = null },
        )
    }
    live?.takeIf { stopAsked }?.let { l ->
        StopNavigatingDialog(
            onSaveAndStop = {
                LiveChecks.stopAsked.value = false
                namingToStop = l
            },
            onStop = { LiveChecks.stop() },
            onDismiss = { LiveChecks.stopAsked.value = false },
        )
    }

    when {
        showSettings -> SettingsScreen(app.settings, requestLocationPermission, onBack = { showSettings = false })
        showTracks -> TracksScreen(
            library = app.library,
            settings = app.settings,
            maps = maps,
            onRequestLocationPermission = requestLocationPermission,
            onShowOn = { map, track -> showTracks = false; focus = map to track; openMapId = map },
            onBack = { showTracks = false },
        )
        // Keyed, so the map being left isn't shown while the next one opens.
        openEntry != null -> key(openEntry.id) { MapScreen(
            entry = openEntry,
            saveOpenArea = saveOpenArea,
            library = app.library,
            settings = app.settings,
            tracker = app.tracker,
            basemap = app.basemap,
            allMaps = maps,
            onOpenMap = { openMapId = it },
            hasLocationPermission = hasLocationPermission,
            onRequestLocationPermission = requestLocationPermission,
            // A track to show that never got there is dropped with the map.
            onBack = { focus = null; openMapId = null },
            onShowOn = { map, track -> focus = map to track; openMapId = map },
            // Only for the map it was meant for, should another open first (e.g. a shared PDF).
            focusFeatureId = focus?.takeIf { it.first == openEntry.id }?.second,
            onFocused = { focus = null },
        ) }
        else -> MapListWithActivity(app, maps, snackbar, requestLocationPermission, units, onTracks = { lock.unlocked { showTracks = true } }) { activity, onAlerts -> MapListScreen(
            maps = maps,
            thumbnail = app.library::thumbnailFile,
            myLocation = location?.let { LatLon(it.latitude, it.longitude) },
            units = units,
            importing = importing,
            snackbar = snackbar,
            onImport = { lock.unlocked { picker.launch(arrayOf("application/pdf", "application/octet-stream")) } },
            onOffMap = {
                // An old fix would put the area somewhere you were, not where you are.
                val fix = location?.takeIf { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1e9 <= STALE_FIX_SECONDS }
                when {
                    !hasLocationPermission -> requestLocationPermission()
                    fix == null -> scope.launch { snackbar.showSnackbar("Waiting for GPS… An off-map area starts where you are.") }
                    else -> offMapEntry(LatLon(fix.latitude, fix.longitude)).let { offMap = it; openMapId = it.id }
                }
            },
            onOpen = { openMapId = it },
            onTracks = { lock.unlocked { showTracks = true } },
            deleteQuestion = { m -> withContext(Dispatchers.IO) { deleteMapQuestion(m, app.library.countFeatures(m.id), app.library.hasSetAside(m.id)) } },
            onRename = app.library::rename,
            onDelete = { id, keepFeatures ->
                if (keepFeatures) {
                    app.library.removeMapFile(id)
                } else {
                    LiveChecks.mapDeleted(id)
                    app.library.delete(id)
                }
            },
            onSavePdf = { map ->
                savingPdfOf = map.id
                savePdf.launch(map.name.replace('/', '_') + ".pdf")
            },
            onReattach = { map ->
                reattachingTo = map.id
                reattach.launch(arrayOf("application/pdf", "application/octet-stream"))
            },
            onMoveToFolder = app.library::setFolder,
            onSetArchived = app.library::setArchived,
            sort = mapSort,
            onSortChange = app.settings::setMapSort,
            onSettings = { lock.unlocked { showSettings = true } },
            activity = activity,
            onAlerts = onAlerts,
        ) }
    }
}

/** My Maps, with recording and navigation and their controls, as on a map, and every map's alerts. */
@Composable
private fun MapListWithActivity(
    app: App,
    maps: List<MapEntry>,
    snackbar: SnackbarHostState,
    requestLocationPermission: () -> Unit,
    units: Units,
    onTracks: () -> Unit,
    content: @Composable (activity: @Composable () -> Unit, onAlerts: () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val controls = rememberRecordingControls(
        showMessage = { text, duration -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text, duration = duration) } },
        onRequestLocationPermission = requestLocationPermission,
    )
    val lock = LocalScreenLock.current
    var showLive by remember { mutableStateOf(false) }
    var showAlerts by rememberSaveable { mutableStateOf(false) }
    if (showAlerts) AllAlertsScreen(app.library, maps, app.settings, controls, onBack = { showAlerts = false })
    else content({ ActivityBar(controls, units, onOpenRoute = { showLive = true }, onOpenTrack = onTracks) }, { lock.unlocked { showAlerts = true } })
    controls.Dialogs()
    val format by app.settings.coordinateFormat.collectAsState()
    LiveRouteDetails(showLive, app.library, controls, units, format, onShow = null, onDismiss = { showLive = false })
}

/** How long to wait at startup for a location fix before staying on My Maps. */
private const val REOPEN_WAIT_MS = 8_000L

/** How close to the last map's area you must be for the app to start on it. */
private const val REOPEN_NEAR_METERS = 2_000.0
