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
    val paused get() = label == PAUSED

    fun value(units: Units) = if (distance == null) "Waiting for GPS" else "${Formats.distance(distance, units)} $distanceLabel"

    companion object {
        const val OFF_ROUTE = "Off route"
        const val PAUSED = "Route paused"
    }
}

/** [me] is the latest Position, if there is one. */
fun LiveNow.status(me: LatLon?): LiveStatus {
    if (paused) {
        return if (progress.where == Where.BEFORE) LiveStatus(LiveStatus.PAUSED, route.line.length, "in all")
        else LiveStatus(LiveStatus.PAUSED, progress.remaining(route), "left")
    }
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
    private const val ALERT_ID = 4
    private const val GPS_LOST_ID = 5

    /** Something happened on the Live Route; replaces the last one, as it's out of date. */
    fun route(context: Context, text: String) = notify(context, ROUTE_ID, text)

    fun cancelRoute(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ROUTE_ID)

    /** An Alert fired: one for arriving at each Feature, and one for leaving it ([tag]). */
    fun alert(context: Context, tag: String, text: String) = notify(context, ALERT_ID, text, tag)

    /** With Alerts alone, GPS isn't working. */
    fun gpsLost(context: Context) = notify(context, GPS_LOST_ID, "Alerts can't tell where you are")

    fun cancelGpsLost(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(GPS_LOST_ID)

    private fun notify(context: Context, id: Int, text: String, tag: String? = null) {
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Live routes and alerts", NotificationManager.IMPORTANCE_LOW),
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
