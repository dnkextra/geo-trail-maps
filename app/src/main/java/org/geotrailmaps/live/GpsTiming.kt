package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon

/** Where someone has been staying, give or take GPS jitter, and since when. */
data class Staying(val at: LatLon, val since: Long)

/** [radius]: how far, or the accuracy if worse, counts as having moved. */
fun Staying?.next(p: CheckedPosition, radius: Double = STAYING_M): Staying = when {
    this == null -> Staying(p.at, p.time)
    Geodesy.distance(at, p.at) > maxOf(radius, p.accuracy ?: 0.0) -> Staying(p.at, p.time)
    else -> this
}

/** A recording or Live Route that's running: [key] tells it from others, and [stillSince] is when it last moved, or started if later. */
data class StillItem(val key: String, val stillSince: Long)

/** Those to remind about: still for [STILL_REMIND_MS], and not put off ([until] says until when, or 0). */
fun stillDue(items: List<StillItem>, until: (String) -> Long, now: Long): List<StillItem> =
    items.filter { now - it.stillSince >= STILL_REMIND_MS && until(it.key) <= now }

/** When one could next be due, if none moves, or null if none can. */
fun nextStillCheck(items: List<StillItem>, until: (String) -> Long, now: Long): Long? =
    items.map { maxOf(it.stillSince + STILL_REMIND_MS, until(it.key)) }.filter { it > now }.minOrNull()

/** Further than GPS drifts while still, even indoors. */
const val STILL_REMIND_M = 150.0
const val STILL_REMIND_MS = 60 * 60_000L
/** Continue was pressed: not again for the same recording or route for this long. */
const val STILL_CONTINUE_MS = 12 * 60 * 60_000L

/**
 * How long GPS can be off before the next check, or null to keep it on.
 * [distance] is how far away the closest thing to check for is: the edge of an Alert, or of a
 * Live Route's straight part (see [LiveRoute.freeAhead]). It's null if that isn't known.
 */
fun slowCheck(recording: Boolean, onLiveRoute: Boolean, unsure: Boolean, distance: Double?, stillMs: Long): Long? {
    if (recording || unsure) return null
    if (onLiveRoute) return if (stillMs >= STILL_ON_ROUTE_MS) STILL_ON_ROUTE_CHECK_MS else null
    if (distance == null) return null
    // Android can be a minute or more late for a check, so a short wait isn't worth the risk.
    val longest = if (distance >= VERY_FAR_M) VERY_FAR_CHECK_MS else MAX_CHECK_MS
    val far = (distance / FASTEST_M_PER_S * 1000).toLong().coerceAtMost(longest).takeIf { it >= MIN_CHECK_MS }
    val still = if (stillMs >= STILL_MS) STILL_CHECK_MS else null
    return listOfNotNull(far, still).maxOrNull()
}

/**
 * With Alerts alone, how long until the next check after one found nothing. The last usable
 * Position was [sinceMs] ago, [distance] from the closest edge: they could have come closer since.
 */
fun failedCheckWait(distance: Double?, sinceMs: Long): Long {
    val atLeast = (distance ?: 0.0) - sinceMs / 1000.0 * FASTEST_M_PER_S
    return if (atLeast >= VERY_FAR_M) VERY_FAR_CHECK_MS else NO_GPS_CHECK_MS
}

/** Whether GPS is giving usable Positions. The times it's off on purpose, between slow checks, don't count. */
data class GpsWatch(
    /** Since when it's been on without a usable Position; null while it's off on purpose. */
    val waitingSince: Long? = null,
    /** Reported lost, and no usable Position since. */
    val lost: Boolean = false,
    /** When losing it last buzzed. */
    val buzzedAt: Long? = null,
    /** Losing it buzzed, so getting it back should too. */
    val owesBuzz: Boolean = false,
    /** When it came back, while [owesBuzz]. */
    val backAt: Long? = null,
) {
    fun turnedOn(now: Long) = if (waitingSince == null) copy(waitingSince = now) else this

    fun turnedOff() = copy(waitingSince = null)

    fun usable(time: Long) = copy(waitingSince = time, lost = false, backAt = if (owesBuzz && backAt == null) time else backAt)

    fun overdue(now: Long, limit: Long) = waitingSince != null && now - waitingSince >= limit

    /** Reported lost at [now]. It buzzes ([buzzedAt] is [now]) if [canBuzz] and it hasn't lately. */
    fun reported(now: Long, canBuzz: Boolean): GpsWatch {
        val buzz = canBuzz && (buzzedAt == null || now - buzzedAt >= LOST_BUZZ_EVERY_MS)
        return copy(lost = true, backAt = null, buzzedAt = if (buzz) now else buzzedAt, owesBuzz = owesBuzz || buzz)
    }

    /** Whether to buzz now that GPS is back: once it has been for a while, so a moment's fix doesn't. */
    fun buzzDue(time: Long) = owesBuzz && !lost && backAt != null && time - backAt >= SETTLE_MS

    fun buzzedBack() = copy(owesBuzz = false, backAt = null)
}

/** How long without a usable Position before GPS counts as lost. */
const val LOST_MS = 5 * 60_000L
/** With Alerts alone, how long a check tries for, and (unless very far away) how long until the next if it finds nothing. */
const val CHECK_TRY_MS = 60_000L
const val NO_GPS_CHECK_MS = 10 * 60_000L
private const val STILL_CHECK_MS = 10 * 60_000L
private const val LOST_BUZZ_EVERY_MS = 30 * 60_000L
private const val STAYING_M = 30.0
private const val STILL_MS = 5 * 60_000L
private const val STILL_ON_ROUTE_MS = 60 * 60_000L
private const val STILL_ON_ROUTE_CHECK_MS = 5 * 60_000L
/** About 4 km away. */
private const val MIN_CHECK_MS = 2 * 60_000L
/** 120 km/h. */
private const val FASTEST_M_PER_S = 120 / 3.6
private const val MAX_CHECK_MS = 30 * 60_000L
/** About 190 miles: over 2 hours away by road, though not by plane. */
private const val VERY_FAR_M = 300_000.0
private const val VERY_FAR_CHECK_MS = 2 * 60 * 60_000L
