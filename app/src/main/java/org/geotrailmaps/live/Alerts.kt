package org.geotrailmaps.live

import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.pointInPolygon
import kotlin.math.abs

enum class AlertKind(val label: String) { ARRIVE("Arrive"), LEAVE("Leave"), BOTH("Both") }

enum class AlertRepeat(val label: String) { ONCE("Once"), ALWAYS("Always"), UNTIL("Until…") }

/** A Feature's Alert. They're kept apart from Features, by Feature id, and aren't exported. */
data class Alert(
    val on: Boolean = true,
    val kind: AlertKind = AlertKind.ARRIVE,
    val repeat: AlertRepeat = AlertRepeat.ONCE,
    /** With [AlertRepeat.UNTIL]: when it turns off (epoch milliseconds). */
    val until: Long? = null,
    /** For points: how close counts as there (m). */
    val distance: Int = DEFAULT_ALERT_M,
) {
    fun expired(now: Long) = repeat == AlertRepeat.UNTIL && until != null && now >= until

    fun canFire(now: Long) = on && !expired(now)
}

/** Which side of its edge an Alert's Feature someone is on. */
enum class Side { INSIDE, OUTSIDE }

/**
 * Where someone is for one Alert. [side] is null until it's known, and finding it out doesn't
 * fire. Positions from before [startedAt], held in a batch, aren't for it.
 */
data class AlertProgress(val side: Side? = null, val changingTo: Side? = null, val since: Long = 0, val startedAt: Long = 0)

/** The edge of an Alert's Feature. */
class AlertEdge(private val feature: Feature, private val within: Double) {
    private val lines = if (feature.type == FeatureType.AREA) listOf(RouteLine(feature.points + feature.points.first())) else feature.segments.map { RouteLine(it) }

    /** How far outside the edge [p] is, or inside it if negative (m). */
    fun outside(p: LatLon): Double {
        val away = lines.minOf { it.closest(p)?.distance ?: Double.MAX_VALUE }
        if (feature.type != FeatureType.AREA) return away - within
        val ring = feature.points
        return if (pointInPolygon(p.lon, p.lat, ring.size, { ring[it].lon }, { ring[it].lat })) -away else away
    }
}

/** Null for a Feature with nothing to be near. [margin] is how close counts as on a line. */
fun alertEdge(feature: Feature, alert: Alert, margin: Double): AlertEdge? = when {
    feature.points.isEmpty() || feature.type == FeatureType.AREA && feature.points.size < 3 -> null
    feature.type == FeatureType.POINT -> AlertEdge(feature, alert.distance.toDouble())
    else -> AlertEdge(feature, margin)
}

/**
 * One usable Position further on ([unbroken]: without a long break since the last). Returns where that leaves someone, and the side they crossed
 * to if they just did. Crossing inwards is at the edge, and outwards a margin beyond it, so
 * jitter at the edge doesn't go back and forth; both have to last [SETTLE_MS].
 */
fun AlertProgress.next(edge: AlertEdge, p: CheckedPosition, margin: Double, unbroken: Boolean): Pair<AlertProgress, Side?> {
    if (p.time < startedAt) return this to null
    val outside = edge.outside(p.at)
    val now = when {
        outside <= 0 -> Side.INSIDE
        side != Side.INSIDE || outside > maxOf(margin, p.accuracy ?: 0.0) -> Side.OUTSIDE
        else -> side
    }
    if (now == side) return copy(changingTo = null) to null
    if (now != changingTo || !unbroken) return copy(changingTo = now, since = p.time) to null
    if (p.time - since < SETTLE_MS) return this to null
    return AlertProgress(now) to now.takeIf { side != null }
}

/** Whether crossing to [side] is what it's for. */
fun Alert.firesOn(side: Side) = kind == AlertKind.BOTH || (kind == AlertKind.ARRIVE) == (side == Side.INSIDE)

/** How far [p] is from crossing the closest of [edges], either way; null if there are none. */
fun distanceToEdge(edges: Collection<AlertEdge>, p: LatLon): Double? = edges.minOfOrNull { abs(it.outside(p)) }

/** How far along the route someone walking it in [direction] first gets inside [edge]; null if they never do. */
fun LiveRoute.firstInside(edge: AlertEdge, direction: Int): Double? {
    // Each part separately, so a gap isn't checked.
    val ordered = if (direction > 0) parts else parts.reversed().map { it.copy(points = it.points.reversed()) }
    var start = 0.0
    for (line in ordered.map { RouteLine(it.points) }) {
        if (line.points.isEmpty()) continue
        var at = 0.0
        while (true) {
            val outside = edge.outside(line.pointAt(at))
            if (outside <= 0) return if (direction > 0) start + at else this.line.length - start - at
            if (at >= line.length) break
            // The edge can't be any closer than that along the route.
            at = minOf(at + maxOf(outside, ALONG_STEP_M), line.length)
        }
        start += line.length
    }
    return null
}

private const val ALONG_STEP_M = 5.0

const val DEFAULT_ALERT_M = 100
