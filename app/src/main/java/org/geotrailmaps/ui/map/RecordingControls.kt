package org.geotrailmaps.ui.map

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.geotrailmaps.App
import org.geotrailmaps.MainActivity
import androidx.compose.runtime.collectAsState
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.AlertsWhen
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.live.LiveRoute
import org.geotrailmaps.track.TrackRecorder

/** Recording controls shared by the map and Tracks & features screens, with the dialogs they open. */
@Stable
class RecordingControls(
    private val context: Context,
    private val lifecycle: Lifecycle,
    private val scope: CoroutineScope,
    private val notificationPermission: ActivityResultLauncher<String>,
    private val showMessage: State<(String, SnackbarDuration) -> Unit>,
    private val requestLocationPermission: State<() -> Unit>,
) {
    private val app get() = context.applicationContext

    private var saving by mutableStateOf(false)
    private var showStop by mutableStateOf(false)
    /** Resume pressed this far (m) from where the track was paused. */
    private var resumingFar by mutableStateOf<Double?>(null)

    // Approximate location is too coarse for a track.
    fun hasPreciseLocation() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun show(text: String, duration: SnackbarDuration = SnackbarDuration.Short) = showMessage.value(text, duration)

    private fun locationOn() = context.getSystemService(LocationManager::class.java).isLocationEnabled

    /** The latest fix, for resuming far from where a track was paused. */
    private fun lastFix(): Location? = (app as App).tracker.location.value

    /**
     * Saves [route] in Saved routes as [name] and says so once it's written, and where to find
     * it if the open map won't show it ([showsHere]). Here, as the dialog that named it is gone
     * by then, and its scope with it.
     */
    fun saveRoute(library: MapLibrary, route: LiveRoute, name: String, showsHere: (Feature) -> Boolean) {
        val (line, saved) = saveAsLine(library, route, name)
        scope.launch {
            if (!saved.await()) return@launch // the library says why
            val text = "Saved \"${line.name}\" in Saved routes."
            if (showsHere(line)) show(text) else show("$text It isn't near this map: find it in Tracks & features.", SnackbarDuration.Long)
        }
    }

    /** Pauses the Live Route, or resumes it (asking for precise location first if it's missing). */
    fun pauseOrResumeRoute() {
        val live = LiveChecks.live.value ?: return
        when {
            !live.paused -> {
                LiveChecks.pause()
                show("Route paused. It won't buzz until you resume.")
            }
            !hasPreciseLocation() -> askForPreciseLocation("Navigating")
            else -> {
                askToNotify()
                LiveChecks.resume()
                if (locationOn()) show("Route resumed.")
                else show("Route resumed. Device location is off: turn it on to follow the route.", SnackbarDuration.Long)
            }
        }
    }

    /** Resume pressed in a paused notification: done at once, on whichever screen is open. */
    fun resumeAsked(action: String) {
        when (action) {
            MainActivity.RESUME_TRACK -> if (TrackRecorder.state.value.status == TrackRecorder.Status.PAUSED) pauseOrResume()
            MainActivity.RESUME_ROUTE -> if (LiveChecks.live.value?.paused == true) pauseOrResumeRoute()
        }
    }

    fun askForPreciseLocation(what: String = "Recording a track") {
        show("$what need${if (what == "Proximity alerts") "" else "s"} precise location. Allow it, then try again.")
        requestLocationPermission.value()
    }

    /** Chosen while precise location wasn't allowed: it's set once it is. */
    var pendingAlertsWhen by mutableStateOf<AlertsWhen?>(null)
        private set

    /** Sets when every Alert works, asking for precise location first if they need it. */
    fun setAlertsWhen(whenOn: AlertsWhen) {
        val on = whenOn != AlertsWhen.OFF
        if (on && !hasPreciseLocation()) {
            pendingAlertsWhen = whenOn
            return askForPreciseLocation("Proximity alerts")
        }
        pendingAlertsWhen = null
        if (on) askToNotify()
        LiveChecks.setAlertsWhen(whenOn)
        if (on && !locationOn()) {
            show("Proximity alerts are on. Device location is off: turn it on for them to work.", SnackbarDuration.Long)
        }
    }

    /** The notifications need this; recording, Live Routes and Alerts work without it, just without them. */
    fun askToNotify() {
        // Android's question would be behind the lock screen, and the app with it: it's asked another time.
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * Starts recording (onto [from], if given) and tells the user [started], warning if device
     * location is off; false if it couldn't start, and the user is told why.
     */
    fun begin(from: Feature? = null, started: String = "Recording a track.", duration: SnackbarDuration = SnackbarDuration.Short): Boolean {
        // Android refuses the location service from the background.
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return false
        if (!hasPreciseLocation()) {
            askForPreciseLocation()
            return false
        }
        askToNotify()
        if (!TrackRecorder.start(app, from)) {
            show("Still saving the last track. Try again in a moment.")
            return false
        }
        if (context.getSystemService(LocationManager::class.java).isLocationEnabled) show(started, duration)
        else show("$started Device location is off: turn it on to record points.", SnackbarDuration.Long)
        return true
    }

    /** Pauses the recording, or resumes it from the latest fix (asking first if that's far from where it was paused). */
    fun pauseOrResume() {
        val recording = TrackRecorder.state.value
        when {
            recording.status == TrackRecorder.Status.RECORDING -> scope.launch { TrackRecorder.pause(app) }
            !hasPreciseLocation() -> askForPreciseLocation()
            else -> resumeGap(recording, lastFix())?.let { resumingFar = it } ?: TrackRecorder.resume(app)
        }
    }

    /** Asks for the track's name, then stops it. */
    fun requestStop() {
        if (!saving) showStop = true
    }

    fun stop(name: String? = null) = whileSaving { TrackRecorder.stop(app, name)?.message?.let { show(it) } }

    /**
     * Stops the current track to record another with [next], unless the stop failed (the track is
     * then back, paused). Without precise location it asks first, so the track isn't stopped for nothing.
     */
    fun stopThen(next: () -> Unit) {
        if (!hasPreciseLocation()) return askForPreciseLocation()
        whileSaving {
            if (TrackRecorder.stop(app) !is TrackRecorder.Stopped.SaveFailed) next()
        }
    }

    private fun whileSaving(block: suspend () -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                block()
            } finally {
                saving = false
            }
        }
    }

    /** The stop dialog, and the one for resuming far from where the track was paused. Every screen with these controls shows them. */
    @Composable
    fun Dialogs() {
        val recording by TrackRecorder.state.collectAsState()
        val units by (app as App).settings.units.collectAsState()
        val global by (app as App).library.global.collectAsState()
        val trackName = global.features.find { it.id == recording.trackId }?.name.orEmpty()
        // Stopped from elsewhere, e.g. the notification: nothing is left to ask about.
        LaunchedEffect(recording.status) {
            if (recording.status == TrackRecorder.Status.IDLE) {
                showStop = false
                resumingFar = null
            }
        }
        if (showStop) {
            StopTrackDialog(
                state = recording,
                units = units,
                name = trackName,
                onStop = { name ->
                    showStop = false
                    stop(name)
                },
                onDismiss = { showStop = false },
            )
        }
        resumingFar?.let { distance ->
            ResumeGapDialog(
                distance = distance,
                units = units,
                onResume = { resumingFar = null; TrackRecorder.resume(app) },
                onStartNew = { resumingFar = null; stopThen { begin() } },
                onDismiss = { resumingFar = null },
            )
        }
    }
}

@Composable
fun rememberRecordingControls(showMessage: (String, SnackbarDuration) -> Unit, onRequestLocationPermission: () -> Unit): RecordingControls {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val currentShowMessage = rememberUpdatedState(showMessage)
    val currentRequestLocation = rememberUpdatedState(onRequestLocationPermission)
    return remember(context, lifecycle, scope) {
        RecordingControls(context, lifecycle, scope, notificationPermission, currentShowMessage, currentRequestLocation)
    }.also { controls ->
        // Every screen has these controls, so Resume in a paused notification works on any of them.
        val resume by LiveChecks.resumeAsked.collectAsState()
        LaunchedEffect(resume) {
            // Taken first, so with two screens' controls (Settings over a map) only one acts on it.
            val action = LiveChecks.resumeAsked.value ?: return@LaunchedEffect
            LiveChecks.resumeAsked.value = null
            controls.resumeAsked(action)
        }
        // Back from the permission dialog or app settings.
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            controls.pendingAlertsWhen?.let { if (controls.hasPreciseLocation()) controls.setAlertsWhen(it) }
        }
    }
}
