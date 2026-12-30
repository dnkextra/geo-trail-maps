package org.geotrailmaps.track

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.geotrailmaps.LockScreenActivity
import org.geotrailmaps.MainActivity
import org.geotrailmaps.R
import org.geotrailmaps.data.AlertsWhen
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.Units
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.live.status

/** A new id, as Android keeps a channel's importance once made: "recording" was Low. */
internal const val RECORDING_CHANNEL = "running"

/**
 * The channel of the ongoing and paused notifications. Default importance, so they're with the
 * notifications that matter, not tucked under Silent, and a recording or route left running isn't
 * forgotten. No sound unless the user gives it one, as they're updated as you move.
 */
internal fun Context.gpsChannel() {
    val notifications = getSystemService(NotificationManager::class.java)
    // Only while it's there: each delete also cancels the app's snoozed notifications.
    if (notifications.getNotificationChannel("recording") != null) notifications.deleteNotificationChannel("recording")
    notifications.createNotificationChannel(
        NotificationChannel(RECORDING_CHANNEL, "Recording, navigation and proximity alerts", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { setSound(null, null) },
    )
}

/** Opens the app as it was left; [action] is something for it to do then. */
internal fun Context.openAppIntent(action: String? = null): PendingIntent = PendingIntent.getActivity(
    this, 0,
    Intent(this, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE,
)

/** The same, over the lock screen if the phone is locked. */
private fun Context.openWhileLockedIntent(): PendingIntent =
    PendingIntent.getActivity(this, 0, Intent(this, LockScreenActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

private fun trackText(units: Units) = TrackRecorder.state.value.let { Formats.distance(it.distance, units) + " · " + Formats.duration(it.elapsedMillis()) }

/** What's running (a recording, a Live Route, Alerts), with their buttons. */
internal fun Context.ongoingNotification(): Notification {
    val settings = Settings(this)
    val units = settings.units.value
    val recording = TrackRecorder.state.value.status == TrackRecorder.Status.RECORDING
    val live = LiveChecks.live.value?.takeIf { !it.paused && !it.arrived }?.status()
        ?.let { "${it.label} · ${it.value(units)}" }
    val alerts = LiveChecks.alertsActive
    // The first of these running is the title, and the rest go under it.
    return gpsNotification(
        title = live ?: if (recording || !alerts) "Recording track" else "Proximity alerts on",
        text = listOfNotNull(
            if (recording) (if (live != null) "Recording · " else "") + trackText(units) else null,
            "Proximity alerts on".takeIf { alerts && (live != null || recording) },
        ).joinToString(" · ").ifEmpty { null },
        ongoing = true,
        // Android shows three: each Pause first, then each Stop, then Alerts off.
        actions = listOfNotNull(
            RecordingActionReceiver.PAUSE.takeIf { recording },
            RecordingActionReceiver.PAUSE_ROUTE.takeIf { live != null },
            RecordingActionReceiver.STOP.takeIf { recording },
            MainActivity.STOP_NAVIGATING.takeIf { live != null },
            RecordingActionReceiver.ALERTS_OFF.takeIf { alerts },
        ).take(3),
    )
}

/** Tapping it opens the app; [actions] are its buttons. */
private fun Context.gpsNotification(title: String, text: String?, ongoing: Boolean, actions: List<String>): Notification =
    Notification.Builder(this, RECORDING_CHANNEL)
        .setSmallIcon(R.drawable.ic_notification_track)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(if (Settings(this).useWhileLocked.value) openWhileLockedIntent() else openAppIntent())
        // In full on the lock screen, even where the phone hides what's private there: it's only distances and times.
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setOngoing(ongoing)
        // It's updated every few seconds: if the user gives the channel a sound or vibration, only when first shown.
        .setOnlyAlertOnce(true)
        // The ongoing notification (and its buttons) shows at once, not up to 10 s later.
        .apply { if (ongoing) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
        .apply {
            val bothPause = RecordingActionReceiver.PAUSE in actions && RecordingActionReceiver.PAUSE_ROUTE in actions
            for (action in actions) {
                // Stopping a Live Route asks first, and resuming may need GPS to start, which only the app can do.
                val inApp = action == MainActivity.STOP_NAVIGATING || action == MainActivity.RESUME_TRACK || action == MainActivity.RESUME_ROUTE
                val intent = if (inApp) openAppIntent(action) else PendingIntent.getBroadcast(
                    this@gpsNotification, action.hashCode(),
                    Intent(this@gpsNotification, RecordingActionReceiver::class.java).setAction(action),
                    PendingIntent.FLAG_IMMUTABLE,
                )
                val label = when (action) {
                    RecordingActionReceiver.PAUSE -> if (bothPause) "Pause track" else "Pause"
                    RecordingActionReceiver.PAUSE_ROUTE -> if (bothPause) "Pause route" else "Pause"
                    MainActivity.RESUME_TRACK, MainActivity.RESUME_ROUTE -> "Resume"
                    RecordingActionReceiver.STOP -> "Stop recording"
                    RecordingActionReceiver.ALERTS_OFF -> "Alerts off"
                    else -> "Stop navigating"
                }
                // These can't be taken back, so on the lock screen they need the phone unlocked: it could be a pocket pressing them.
                val unlock = action == RecordingActionReceiver.STOP || action == RecordingActionReceiver.ALERTS_OFF || inApp
                addAction(Notification.Action.Builder(null, label, intent).setAuthenticationRequired(unlock).build())
            }
        }
        .build()

/**
 * Shown while a track is paused, so one left paused isn't forgotten (recording isn't
 * in the ongoing notification while paused). Resume opens the app, which resumes it.
 */
internal object PausedNotification {
    private const val ID = 2

    fun show(context: Context) {
        context.gpsChannel()
        // Without notification permission this does nothing, as for the ongoing notification.
        context.getSystemService(NotificationManager::class.java)
            .notify(ID, context.gpsNotification("Track paused", trackText(Settings(context).units.value), ongoing = false, listOf(MainActivity.RESUME_TRACK, RecordingActionReceiver.STOP)))
    }

    fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

/** The same for a paused Live Route. */
internal object PausedRouteNotification {
    private const val ID = 6

    fun show(context: Context) {
        val status = LiveChecks.live.value?.status() ?: return
        context.gpsChannel()
        context.getSystemService(NotificationManager::class.java).notify(
            ID,
            context.gpsNotification(status.label, status.value(Settings(context).units.value), ongoing = false, listOf(MainActivity.RESUME_ROUTE, MainActivity.STOP_NAVIGATING)),
        )
    }

    fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

/** Pause, Stop and Alerts off from the notification. Stop ends the recording, as in the app. */
class RecordingActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    PAUSE -> TrackRecorder.pause(app)
                    PAUSE_ROUTE -> LiveChecks.pause()
                    ALERTS_OFF -> LiveChecks.setAlertsWhen(AlertsWhen.OFF)
                    STILL_PAUSE -> StillReminder.pause(app)
                    STILL_CONTINUE -> StillReminder.keepGoing(app)
                    STOP -> {
                        val stopped = TrackRecorder.stop(app)
                        val text = if (stopped is TrackRecorder.Stopped.Saved) "${stopped.message} It's in Tracks & features." else stopped?.message
                        if (text != null) Toast.makeText(app, text, Toast.LENGTH_LONG).show()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val PAUSE = "org.geotrailmaps.PAUSE_TRACK"
        const val PAUSE_ROUTE = "org.geotrailmaps.PAUSE_ROUTE"
        const val STOP = "org.geotrailmaps.STOP_TRACK"
        const val ALERTS_OFF = "org.geotrailmaps.ALERTS_OFF"
        const val STILL_PAUSE = "org.geotrailmaps.STILL_PAUSE"
        const val STILL_CONTINUE = "org.geotrailmaps.STILL_CONTINUE"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
