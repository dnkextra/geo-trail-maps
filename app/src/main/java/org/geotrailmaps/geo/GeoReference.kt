package org.geotrailmaps.geo

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Links positions on the map page to positions on the earth.
 *
 * Built from control points (lat/lon <-> page position). Lat/lon is first flattened (see
 * [flattening]), then a projective transform is fitted to the page.
 */
class GeoReference(
    val controlPoints: List<Pair<LatLon, PagePoint>>,
    /** Outline of the map area on the page (the "neatline"). */
    val neatline: List<PagePoint>,
    /** Human readable coordinate system name, if the file declares one. */
    val crsName: String?,
) {
    /**
     * True when the coordinate system names a datum that differs from WGS84 by more than GPS
     * accuracy (e.g. NAD27). Datum shifts aren't applied, so positions on such maps are off.
     */
    val oldDatum: Boolean
        get() = crsName?.replace('_', ' ')?.let { n -> OLD_DATUMS.any { n.contains(it, ignoreCase = true) } } == true

    private val projection = flattening(controlPoints, crsName)
    private val toPageTransform = Homography.fit(
        controlPoints.map { projection.forward(it.first) },
        controlPoints.map { it.second },
    )
    private val toGroundTransform = toPageTransform.inverse()

    /** The same georeferencing with another map area (an off-map area's grows). */
    fun withNeatline(outline: List<PagePoint>) = GeoReference(controlPoints, outline, crsName)

    fun toPage(p: LatLon): PagePoint = projection.forward(p).let { toPageTransform.map(it.x, it.y) }

    /** Longitude in -180..180, also for maps that cross the date line: positions get saved, shown and shared. */
    fun toLatLon(p: PagePoint): LatLon = toGroundTransform.map(p.x, p.y).let { projection.inverse(it) }.let { it.copy(lon = lonDelta(it.lon, 0.0)) }

    fun contains(p: PagePoint): Boolean = pointInPolygon(p.x, p.y, neatline.size, { neatline[it].x }, { neatline[it].y })

    fun contains(p: LatLon): Boolean = contains(toPage(p))

    /**
     * Where the page row at height [y] crosses the neatline, ascending: a point on the row is
     * on the map when an odd number of crossings lie to its right (as [contains] decides).
     */
    fun neatlineCrossings(y: Double): DoubleArray {
        val xs = ArrayList<Double>(4)
        var j = neatline.size - 1
        for (i in neatline.indices) {
            val a = neatline[i]
            val b = neatline[j]
            if ((a.y > y) != (b.y > y)) xs += (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x
            j = i
        }
        return xs.toDoubleArray().apply { sort() }
    }

    /** The point of the map area nearest to [p] (p itself when it lies on the map). */
    fun nearestPointOnMap(p: LatLon): LatLon {
        val page = toPage(p)
        if (contains(page)) return p
        var best = neatline.first()
        var bestDist = Double.MAX_VALUE
        for (i in neatline.indices) {
            val a = neatline[i]
            val b = neatline[(i + 1) % neatline.size]
            val t = closestOnSegment(page.x, page.y, a.x, a.y, b.x, b.y)
            val q = PagePoint(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y))
            val d = hypot(q.x - page.x, q.y - page.y)
            if (d < bestDist) { bestDist = d; best = q }
        }
        return toLatLon(best)
    }

    /** Ground distance from [p] to the map area, 0 when on the map. */
    fun distanceFromMap(p: LatLon): Double = Geodesy.distance(p, nearestPointOnMap(p))

    /**
     * Degrees to turn the page for north to be up at [p]; 0 where the map's own layout is north
     * up, give or take what's usual on a map. Far away (another continent) its projection
     * leans, and can even be upside down.
     */
    fun northUpTurn(p: PagePoint): Float {
        val north = northAngle(p)
        val lean = normalizeDegrees(north - northAtCenter)
        return if (lean.isFinite() && abs(lean) > usualLean) normalizeDegrees(-north) else 0f
    }

    private val northAtCenter by lazy { northAngle(toPage(center)) }

    /** How far north leans on the map itself: across a country it can be tens of degrees. */
    private val usualLean by lazy {
        neatline.map { abs(normalizeDegrees(northAngle(it) - northAtCenter)) }.filter { it.isFinite() }.maxOrNull().let { max(it ?: 0f, MIN_LEAN_DEGREES) }
    }

    /** Which way north is at [p], degrees clockwise from the top of the page. */
    private fun northAngle(p: PagePoint): Float {
        val at = toLatLon(p)
        val from = toPage(at)
        val to = toPage(Geodesy.destination(at, 0.0, 50.0))
        return Math.toDegrees(atan2(to.x - from.x, from.y - to.y)).toFloat()
    }

    val center: LatLon
        get() = toLatLon(PagePoint(neatline.map { it.x }.average(), neatline.map { it.y }.average()))
}

/** Lean that's let be anywhere: less than anyone would notice. */
private const val MIN_LEAN_DEGREES = 5f

private val OLD_DATUMS = listOf("NAD27", "NAD 27", "NAD 1927", "North American 1927", "ED50", "European 1950", "OSGB", "Tokyo", "Pulkovo")

/**
 * How to flatten lat/lon before fitting the page.
 *
 * Normally a transverse Mercator centred on the map: for UTM, state plane and Lambert maps it
 * is accurate to well under the precision of a phone GPS. Mercator (web maps) and plain
 * lat/lon pages stretch differently from top to bottom, which would put the middle of a 40 km
 * map tens of metres off, so those use the projection the file names. That's only believed
 * when it puts the control points where the page has them better than the usual one does.
 */
private fun flattening(controlPoints: List<Pair<LatLon, PagePoint>>, crsName: String?): Projection {
    // Measured from the first point: across the date line, 179.9 and -179.9 don't average to 0.
    val lon0 = controlPoints.first().first.lon
    val center = LatLon(controlPoints.map { it.first.lat }.average(), lon0 + controlPoints.map { lonDelta(it.first.lon, lon0) }.average())
    val local = LocalProjection(center)
    val name = crsName?.replace('_', ' ') ?: return local
    val named = when {
        MERCATOR.containsMatchIn(name) && !OTHER_MERCATOR.containsMatchIn(name) -> MercatorProjection(center)
        GEOGRAPHIC.containsMatchIn(name) -> GeographicProjection(center)
        else -> return local
    }
    // Three points fit any projection exactly, so they can't tell.
    if (controlPoints.size < 4) return named
    fun misfit(p: Projection): Double {
        val flat = controlPoints.map { p.forward(it.first) }
        val fit = Homography.fitAffine(flat, controlPoints.map { it.second })
        return flat.indices.sumOf { i ->
            val q = fit.map(flat[i].x, flat[i].y)
            val at = controlPoints[i].second
            (q.x - at.x) * (q.x - at.x) + (q.y - at.y) * (q.y - at.y)
        }
    }
    return if (misfit(named) <= misfit(local)) named else local
}

private val MERCATOR = Regex("""mercator|EPSG:(3857|900913|102100|3395)\b""", RegexOption.IGNORE_CASE)
private val OTHER_MERCATOR = Regex("transverse|oblique|UTM", RegexOption.IGNORE_CASE)

/** Names of plain lat/lon systems: ArcGIS's "GCS_...", and the usual ones by name or number. */
private val GEOGRAPHIC = Regex("""^(GCS |(WGS ?84|NAD ?83|GDA ?94|GDA ?2020|ETRS ?89|NZGD ?2000|SIRGAS ?2000)( ?\([^)]*\))*$)|EPSG:(4326|4269|4283|7844|4258)\b""", RegexOption.IGNORE_CASE)
