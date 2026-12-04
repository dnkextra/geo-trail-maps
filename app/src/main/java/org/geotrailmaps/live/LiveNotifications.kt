package org.geotrailmaps.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import org.geotrailmaps.R
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.Units
import org.geotrailmaps.track.openAppIntent

/** A Live Route's state, and its distance: what's left. [estimated]: part of it is a straight line. */
data class LiveStatus(val label: String, val distance: Double?, val distanceLabel: String, val estimated: Boolean = false) {
    val off get() = label == OFF_ROUTE
    val paused get() = label == PAUSED

    /** Just the distance; null if it isn't known. */
    fun number(units: Units) = distance?.let { (if (estimated) "~" else "") + Formats.distance(it, units) }

    fun value(units: Units) = number(units)?.let { "$it $distanceLabel" } ?: if (label == ARRIVED) "All stops reached" else "Waiting for GPS"

    companion object {
        const val ARRIVED = "Arrived"
        const val OFF_ROUTE = "Off route"
        const val PAUSED = "Route paused"
    }
}

fun LiveNow.status(): LiveStatus {
    val (left, estimated) = progress.left(route)
    return when {
        arrived -> LiveStatus(LiveStatus.ARRIVED, null, "")
        paused -> LiveStatus(LiveStatus.PAUSED, left, "left", estimated)
        // Before a first Position, there's no telling how far it is to the route.
        progress.off && progress.last == null -> LiveStatus("Navigating", null, "left")
        progress.off -> LiveStatus(LiveStatus.OFF_ROUTE, left, "left", estimated)
        else -> LiveStatus("Navigating", left, "left")
    }
}

/** Notifications for things that happened. They make no sound, as buzzing is separate, and go after 10 minutes. */
internal object LiveNotifications {
    private const val CHANNEL = "events"
    private const val ROUTE_ID = 3
    private const val ALERT_ID = 4
    private const val GPS_LOST_ID = 5

    /** Something happened on the Live Route; replaces the last one, as it's out of date. */
    fun route(context: Context, text: String) = notify(context, ROUTE_ID, text)

    fun cancelRoute(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ROUTE_ID)

    /** An Alert fired: one for arriving at each Feature, and one for leaving it ([tag]). */
    fun alert(context: Context, tag: String, text: String) = notify(context, ALERT_ID, text, tag)

    /** With Alerts alone, GPS isn't working. */
    fun gpsLost(context: Context) = notify(context, GPS_LOST_ID, "Proximity alerts can't tell where you are")

    fun cancelGpsLost(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(GPS_LOST_ID)

    private fun notify(context: Context, id: Int, text: String, tag: String? = null) {
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Navigation and proximity alerts", NotificationManager.IMPORTANCE_LOW),
        )
        notifications.notify(
            tag, id,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_track)
                .setContentTitle(text)
                .setContentIntent(context.openAppIntent())
                .setAutoCancel(true)
                .setTimeoutAfter(10 * 60_000L)
                .build(),
        )
    }
}
