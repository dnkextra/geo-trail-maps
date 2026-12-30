package org.geotrailmaps.track

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.edit
import org.geotrailmaps.MainActivity
import org.geotrailmaps.R
import org.geotrailmaps.live.CheckedPosition
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.live.STILL_CONTINUE_MS
import org.geotrailmaps.live.STILL_REMIND_M
import org.geotrailmaps.live.StillItem
import org.geotrailmaps.live.Staying
import org.geotrailmaps.live.next
import org.geotrailmaps.live.nextStillCheck
import org.geotrailmaps.live.stillDue

/**
 * Asks whether a recording or Live Route left running is still wanted, after an hour without
 * moving, so one forgotten doesn't run the battery down. Once each time someone stops somewhere;
 * after Continue, not for that one again for 12 hours. Pause, Stop and Continue are its buttons.
 * A Live Route that has arrived isn't asked about: it no longer uses GPS. [GpsService] feeds it
 * Positions and checks it. Main thread only.
 */
internal object StillReminder {
    private const val ID = 7
    private const val CHANNEL = "still"
    private const val PREFS = "still-reminder"

    private var staying: Staying? = null
    /** Nothing from before this process counts: a Live Route restored after a restart has no start time. */
    private val processStart = SystemClock.elapsedRealtime()
    /** Those asked about, by key, with the [StillItem.stillSince] they were asked about for. */
    private val asked = mutableMapOf<String, Long>()
    /** Those in the notification now. */
    private var showing: List<String> = emptyList()

    fun onPositions(positions: List<CheckedPosition>) {
        for (p in positions) if (p.usable) staying = staying.next(p, STILL_REMIND_M)
    }

    private fun items(): List<StillItem> {
        val since = maxOf(staying?.since ?: 0, processStart)
        val track = TrackRecorder.state.value.takeIf { it.status == TrackRecorder.Status.RECORDING }
        val live = LiveChecks.live.value?.takeIf { LiveChecks.navigating }
        return listOfNotNull(
            track?.let { StillItem(TRACK + (it.trackId ?: ""), maxOf(since, TrackRecorder.recordingSince)) },
            live?.let { StillItem(ROUTE + it.id, maxOf(since, LiveChecks.startedAt)) },
        )
    }

    /** Elapsed-realtime until when [key] isn't to be asked about, or 0. */
    private fun Context.until(key: String): Long {
        val at = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(key, 0)
        return if (at == 0L) 0 else SystemClock.elapsedRealtime() + (at - System.currentTimeMillis())
    }

    /** Shows, changes or takes away the notification; returns when to check again (elapsed realtime), or null. */
    fun check(context: Context): Long? {
        val now = SystemClock.elapsedRealtime()
        val items = items()
        val due = stillDue(items, { context.until(it) }, now)
        // Moved, paused or stopped: out of date.
        asked.keys.retainAll { key -> due.any { it.key == key } }
        val new = due.filter { asked[it.key] != it.stillSince }
        val keys = due.map { it.key }
        val notifications = context.getSystemService(NotificationManager::class.java)
        val visible by lazy { notifications.activeNotifications.any { it.id == ID } }
        // Those still due of the ones shown: none come back once swiped away.
        val left = showing.filter { it in keys }
        when {
            new.isNotEmpty() -> {
                notifications.cancel(ID) // so it alerts again, if something new joins one still shown
                show(context, (if (visible) left else emptyList()) + new.map { it.key })
                for (i in new) asked[i.key] = i.stillSince
            }
            left.isEmpty() -> cancel(context)
            // One of them paused or stopped.
            left != showing -> if (visible) show(context, left) else showing = left
        }
        return nextStillCheck(items, { context.until(it) }, now)
    }

    fun cancel(context: Context) {
        showing = emptyList()
        context.getSystemService(NotificationManager::class.java).cancel(ID)
    }

    /** Pause and Continue are for those in the notification; after a restart, for what's running. */
    private fun shown(): List<String> = showing.ifEmpty { items().map { it.key } }

    suspend fun pause(context: Context) {
        val keys = shown()
        cancel(context)
        if (keys.any { it.startsWith(ROUTE) }) LiveChecks.pause()
        if (keys.any { it.startsWith(TRACK) }) TrackRecorder.pause(context)
    }

    fun keepGoing(context: Context) {
        val keys = shown()
        val until = System.currentTimeMillis() + STILL_CONTINUE_MS
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            // Those long over aren't needed.
            for ((key, at) in context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all) {
                if ((at as? Long ?: 0L) < System.currentTimeMillis()) remove(key)
            }
            for (key in keys) putLong(key, until)
        }
        cancel(context)
        GpsService.stillChanged()
    }

    private fun show(context: Context, keys: List<String>) {
        showing = keys
        val track = keys.any { it.startsWith(TRACK) }
        val route = keys.any { it.startsWith(ROUTE) }
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Still recording or navigating", NotificationManager.IMPORTANCE_HIGH),
        )
        fun broadcast(action: String) = PendingIntent.getBroadcast(
            context, action.hashCode(),
            Intent(context, RecordingActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE,
        )
        // Stopping a Live Route asks first, which only the app can do.
        val stop = when {
            route && track -> context.openAppIntent(MainActivity.STOP_ALL)
            route -> context.openAppIntent(MainActivity.STOP_ROUTE)
            else -> broadcast(RecordingActionReceiver.STOP)
        }
        val doing = when {
            track && route -> "recording and navigating"
            track -> "recording"
            else -> "navigating"
        }
        notifications.notify(
            ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_track)
                .setContentTitle("Still $doing?")
                .setContentText("You haven't moved in an hour.")
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(context.openAppIntent())
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, "Pause", broadcast(RecordingActionReceiver.STILL_PAUSE)).build())
                .addAction(Notification.Action.Builder(null, if (route && track) "Stop" else if (track) "Stop recording" else "Stop navigating", stop).setAuthenticationRequired(true).build())
                .addAction(Notification.Action.Builder(null, "Continue", broadcast(RecordingActionReceiver.STILL_CONTINUE)).build())
                .build(),
        )
    }

    private const val TRACK = "track:"
    private const val ROUTE = "route:"
}
