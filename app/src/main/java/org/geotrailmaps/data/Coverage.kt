package org.geotrailmaps.data

import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.PagePoint
import org.geotrailmaps.geo.lonDelta
import kotlin.math.abs

/**
 * A latitude/longitude box, for finding which maps a global feature shows on. One that crosses
 * the date line runs on past 180 (or -180), so the same place can be 360 degrees apart in two.
 */
data class LatLonBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    fun intersects(o: LatLonBox) = south <= o.north && o.south <= north && west <= o.east && o.west <= east
    fun shifted(lon: Double) = if (lon == 0.0) this else copy(west = west + lon, east = east + lon)
    fun union(other: LatLonBox): LatLonBox {
        val o = other.shifted(west + lonDelta(other.west, west) - other.west)
        return LatLonBox(minOf(south, o.south), minOf(west, o.west), maxOf(north, o.north), maxOf(east, o.east))
    }

    companion object {
        /** The points must lie within 180 degrees of the first. */
        fun of(points: List<LatLon>): LatLonBox? {
            val from = points.firstOrNull()?.lon ?: return null
            return LatLonBox(
                points.minOf { it.lat }, from + points.minOf { lonDelta(it.lon, from) },
                points.maxOf { it.lat }, from + points.maxOf { lonDelta(it.lon, from) },
            )
        }
    }
}

/**
 * The box within which features count as near the map: its whole page, margins included, so
 * erring toward showing them (for an off-map area, its area). Wider than its Map area (inside the neatline), which is what
 * being on the map means. Null without georeferencing.
 */
fun MapEntry.nearbyBox(): LatLonBox? {
    val g = geo ?: return null
    // An off-map area has no page beyond its area (a rectangle on its page), which grows to take in what's added.
    val (left, top, right, bottom) = if (offMap) {
        listOf(g.neatline.minOf { it.x }, g.neatline.minOf { it.y }, g.neatline.maxOf { it.x }, g.neatline.maxOf { it.y })
    } else listOf(0.0, 0.0, pageWidth.toDouble(), pageHeight.toDouble())
    val mx = (left + right) / 2
    val my = (top + bottom) / 2
    // Corners and edge midpoints: edges can bow a little once projected. An off-map area's
    // edges bow most where they cross the middle of its page (where it was made), which an
    // area grown to one side doesn't have at its midpoint.
    val bow = if (offMap) (pageWidth / 2.0).coerceIn(left, right) else mx
    val page = listOf(left to top, mx to top, bow to top, right to top, right to my, right to bottom, bow to bottom, mx to bottom, left to bottom, left to my)
    return runCatching { LatLonBox.of(page.map { (x, y) -> g.toLatLon(PagePoint(x, y)) }) }.getOrNull()
        ?.takeIf { listOf(it.south, it.west, it.north, it.east).all(Double::isFinite) }
}

/**
 * Whether [f] reaches into [area]. Lines are checked a step at a time, so a long track (or one
 * with a jump between segments, e.g. a flight) isn't counted on every map within its extent.
 */
fun overlaps(f: Feature, area: LatLonBox?): Boolean {
    if (area == null || f.points.isEmpty()) return false
    val box = LatLonBox.of(f.points) ?: return false
    // Either may run on past the date line.
    val areas = listOf(area, area.shifted(-360.0), area.shifted(360.0))
    if (areas.none(box::intersects)) return false
    if (f.type != FeatureType.LINE || f.points.size == 1) return true
    // Plain comparisons, no allocation per step: tracks can have many thousands of points.
    for (seg in f.segments) for (a in areas) {
        if (seg.size == 1 && seg[0].lat in a.south..a.north && seg[0].lon in a.west..a.east) return true
        for (i in 0 until seg.size - 1) if (crosses(seg[i], seg[i + 1], a)) return true
    }
    return false
}

/**
 * Whether [f] starts ticked when a map's features are downloaded. Tracks shown on every map
 * ([global]) are listed on any map they come near, but only those that reach into [area] (the
 * map) are its own. The map's own features, and everything on a map with no area, are ticked.
 */
fun exportedByDefault(f: Feature, global: Boolean, area: LatLonBox?): Boolean =
    !global || !f.isTrack || area == null || overlaps(f, area)

/** Whether the straight step [a]–[b] touches [area] (Liang–Barsky clipping, in degrees). */
internal fun crosses(a: LatLon, b: LatLon, area: LatLonBox): Boolean {
    // A step over the date line goes the short way.
    if (abs(b.lon - a.lon) > 180) return crosses(a, b.copy(lon = a.lon + lonDelta(b.lon, a.lon)), area)
    // Cheap rejection first: most steps of a long track are nowhere near.
    if (minOf(a.lat, b.lat) > area.north || maxOf(a.lat, b.lat) < area.south ||
        minOf(a.lon, b.lon) > area.east || maxOf(a.lon, b.lon) < area.west
    ) return false
    val dx = b.lon - a.lon
    val dy = b.lat - a.lat
    var t0 = 0.0
    var t1 = 1.0
    // Each edge: p is the direction across it, q the distance inside it at the start.
    for ((p, q) in arrayOf(-dx to a.lon - area.west, dx to area.east - a.lon, -dy to a.lat - area.south, dy to area.north - a.lat)) {
        if (p == 0.0) {
            if (q < 0) return false
        } else {
            val t = q / p
            if (p < 0) t0 = maxOf(t0, t) else t1 = minOf(t1, t)
            if (t0 > t1) return false
        }
    }
    return true
}
