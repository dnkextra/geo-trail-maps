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
import org.geotrailmaps.MainActivity
import org.geotrailmaps.R
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.Units
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.live.status

internal const val RECORDING_CHANNEL = "recording"

/** The channel of the ongoing and paused notifications; quiet, since they're updated as you move. */
internal fun Context.gpsChannel() {
    getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(RECORDING_CHANNEL, "Recording, navigating and alerts", NotificationManager.IMPORTANCE_LOW),
    )
}

/** Opens the app as it was left; [action] is something for it to do then. */
internal fun Context.openAppIntent(action: String? = null): PendingIntent = PendingIntent.getActivity(
    this, 0,
    Intent(this, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE,
)

private fun trackText(units: Units) = TrackRecorder.state.value.let { Formats.distance(it.distance, units) + " · " + Formats.duration(it.elapsedMillis()) }

/** What's running (a recording, a Live Route, Alerts), with their buttons. */
internal fun Context.ongoingNotification(): Notification {
    val settings = Settings(this)
    val units = settings.units.value
    val recording = TrackRecorder.state.value.status == TrackRecorder.Status.RECORDING
    val live = LiveChecks.live.value?.takeIf { !it.paused }?.status(LiveChecks.lastUsablePosition, usable = true, settings.includeWayBack.value)
        ?.let { "${it.label} · ${it.value(units)}" }
    val alerts = LiveChecks.alertsActive
    // The first of these running is the title, and the rest go under it.
    return gpsNotification(
        title = live ?: if (recording || !alerts) "Recording track" else "Alerts on",
        text = listOfNotNull(
            if (recording) (if (live != null) "Recording · " else "") + trackText(units) else null,
            "Alerts on".takeIf { alerts && (live != null || recording) },
        ).joinToString(" · ").ifEmpty { null },
        ongoing = true,
        actions = listOfNotNull(
            RecordingActionReceiver.PAUSE.takeIf { recording },
            RecordingActionReceiver.STOP.takeIf { recording },
            // While recording, Pause pauses that, and there is no room for both.
            RecordingActionReceiver.PAUSE_ROUTE.takeIf { live != null && !recording },
            MainActivity.STOP_NAVIGATING.takeIf { live != null },
            RecordingActionReceiver.ALERTS_OFF.takeIf { alerts },
            // Android shows three.
        ).take(3),
    )
}

/** Tapping it opens the app; [actions] are its buttons. */
private fun Context.gpsNotification(title: String, text: String?, ongoing: Boolean, actions: List<String>): Notification =
    Notification.Builder(this, RECORDING_CHANNEL)
        .setSmallIcon(R.drawable.ic_notification_track)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(openAppIntent())
        .setOngoing(ongoing)
        // The ongoing notification (and its buttons) shows at once, not up to 10 s later.
        .apply { if (ongoing) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
        .apply {
            for (action in actions) {
                // Stopping a Live Route asks first, which only the app can do.
                val intent = if (action == MainActivity.STOP_NAVIGATING) openAppIntent(action) else PendingIntent.getBroadcast(
                    this@gpsNotification, action.hashCode(),
                    Intent(this@gpsNotification, RecordingActionReceiver::class.java).setAction(action),
                    PendingIntent.FLAG_IMMUTABLE,
                )
                val label = when (action) {
                    RecordingActionReceiver.PAUSE, RecordingActionReceiver.PAUSE_ROUTE -> "Pause"
                    RecordingActionReceiver.STOP -> "Stop recording"
                    RecordingActionReceiver.ALERTS_OFF -> "Alerts off"
                    else -> "Stop navigating"
                }
                addAction(Notification.Action.Builder(null, label, intent).build())
            }
        }
        .build()

/**
 * Shown while a track is paused, so one left paused isn't forgotten (recording isn't
 * in the ongoing notification while paused). Resuming is done in the app.
 */
internal object PausedNotification {
    private const val ID = 2

    fun show(context: Context) {
        context.gpsChannel()
        // Without notification permission this does nothing, as for the ongoing notification.
        context.getSystemService(NotificationManager::class.java)
            .notify(ID, context.gpsNotification("Track paused", trackText(Settings(context).units.value), ongoing = false, listOf(RecordingActionReceiver.STOP)))
    }

    fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

/** The same for a paused Live Route. */
internal object PausedRouteNotification {
    private const val ID = 6

    fun show(context: Context) {
        val status = LiveChecks.live.value?.status(null, usable = false, includeWayBack = false) ?: return
        context.gpsChannel()
        context.getSystemService(NotificationManager::class.java).notify(
            ID,
            context.gpsNotification(status.label, status.value(Settings(context).units.value), ongoing = false, listOf(MainActivity.STOP_NAVIGATING)),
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
                    ALERTS_OFF -> LiveChecks.setAlertsOn(false)
                    STOP -> {
                        val stopped = TrackRecorder.stop(app)
                        val text = if (stopped is TrackRecorder.Stopped.Saved) "${stopped.message} It's in Tracks." else stopped?.message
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
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
