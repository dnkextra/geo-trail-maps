package org.geotrailmaps.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import org.geotrailmaps.R
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.Units
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.track.openAppIntent

/** A Live Route's state, and its distance: what's left, or how far away the route is. */
data class LiveStatus(val label: String, val distance: Double?, val distanceLabel: String) {
    val off get() = label == OFF_ROUTE

    fun value(units: Units) = if (distance == null) "Waiting for GPS" else "${Formats.distance(distance, units)} $distanceLabel"

    companion object {
        const val OFF_ROUTE = "Off route"
    }
}

/** [me] is the latest Position, if there is one. */
fun LiveNow.status(me: LatLon?): LiveStatus {
    fun away() = me?.let { route.line.closest(it)?.distance }
    return when (progress.where) {
        Where.BEFORE -> LiveStatus("Navigating", away(), "to the route")
        Where.OFF -> LiveStatus(LiveStatus.OFF_ROUTE, away(), "away")
        Where.WAY_BACK -> LiveStatus(
            "On the way back",
            progress.wayBack?.line?.let { line -> me?.let { line.closest(it) }?.let { line.length - it.along } },
            "to the route",
        )
        Where.ON -> LiveStatus(if (progress.arrived) "Arrived" else "Navigating", progress.remaining(route), "left")
    }
}

/** Notifications for things that happened. They make no sound, as buzzing is separate, and go after 10 minutes. */
internal object LiveNotifications {
    private const val CHANNEL = "events"
    private const val ROUTE_ID = 3

    /** Something happened on the Live Route; replaces the last one, as it's out of date. */
    fun route(context: Context, text: String) = notify(context, ROUTE_ID, text)

    fun cancelRoute(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ROUTE_ID)

    private fun notify(context: Context, id: Int, text: String) {
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Live routes", NotificationManager.IMPORTANCE_LOW),
        )
        notifications.notify(
            id,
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
