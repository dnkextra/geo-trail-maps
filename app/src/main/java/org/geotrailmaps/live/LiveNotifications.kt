package org.geotrailmaps.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import org.geotrailmaps.R
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.Units
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.track.openAppIntent

/** A Live Route's state, and its distance: what's left, including getting (back) to the route. [estimated]: part of it is a straight line. */
data class LiveStatus(val label: String, val distance: Double?, val distanceLabel: String, val estimated: Boolean = false) {
    val off get() = label == OFF_ROUTE || label == REROUTED
    val paused get() = label == PAUSED

    /** Just the distance; null if it isn't known. */
    fun number(units: Units) = distance?.let { (if (estimated) "~" else "") + Formats.distance(it, units) }

    fun value(units: Units) = number(units)?.let { "$it $distanceLabel" } ?: "Waiting for GPS"

    companion object {
        const val OFF_ROUTE = "Off route"
        /** On an automatic way back, which is still off the route. */
        const val REROUTED = "Rerouted"
        const val PAUSED = "Route paused"
    }
}

/** [me] is the latest Position, if there is one. Unless it's [usable], the last one checked is used: see [totalLeft]. */
fun LiveNow.status(me: LatLon?, usable: Boolean): LiveStatus {
    if (paused) {
        return if (progress.where == Where.BEFORE) LiveStatus(LiveStatus.PAUSED, route.line.length, "in all")
        else LiveStatus(LiveStatus.PAUSED, progress.remaining(route), "left")
    }
    val at = if (usable) me else progress.last?.at
    val total = if (at == null && progress.where == Where.ON) progress.remaining(route) to false else at?.let(::totalLeft)
    val estimated = total?.second == true
    val label = when {
        progress.where == Where.BEFORE -> "Navigating"
        progress.where == Where.OFF || estimated -> LiveStatus.OFF_ROUTE
        progress.where == Where.WAY_BACK -> if (progress.on) "On the way back" else LiveStatus.REROUTED
        else -> if (progress.arrived) "Arrived" else "Navigating"
    }
    return LiveStatus(label, total?.first, "left", estimated)
}

/**
 * From [me] to the end of the route, and whether that's estimated: getting (back) to the route,
 * then the rest of it. Off any way back there is, it's straight to that first. Without one it's
 * straight to where the route was left or, before reaching it, its start (as rerouting heads
 * there), unless they're about to join it somewhere else. [me] can be newer than [LiveProgress],
 * so being clearly off is judged from it too.
 */
private fun LiveNow.totalLeft(me: LatLon): Pair<Double, Boolean>? {
    val way = progress.wayBack
    val place = (if (way != null) way.line.closest(me) else route.joinPlace(me)) ?: return null
    val off = progress.where == Where.OFF || place.distance > CLEARLY_OFF_M
    return when {
        way != null -> (if (off) place.distance else 0.0) + way.line.length - place.along + progress.copy(along = way.rejoinAt).remaining(route) to off
        progress.where == Where.BEFORE ->
            (if (off) Geodesy.distance(me, route.line.pointAt(0.0)) + route.line.length else place.distance + route.line.length - place.along) to true
        else -> (if (off) Geodesy.distance(me, route.line.pointAt(progress.along)) else 0.0) + progress.remaining(route) to off
    }
}

private const val CLEARLY_OFF_M = 50.0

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
