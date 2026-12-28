package org.geotrailmaps.data

import java.time.Instant

/** Writes features as KML or GPX, the formats Avenza and most GIS tools exchange. */
object FeatureExport {

    /**
     * Features drawn in the app (in the default layers) go at the top level; each other layer becomes a Folder.
     * [data]: the document's own ExtendedData (what the folder backup keeps about the layers).
     */
    fun kml(documentName: String, features: List<Feature>, layers: List<FeatureLayer> = emptyList(), data: List<Pair<String, String>> = emptyList()): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2">""")
        appendLine("<Document>")
        appendLine("<name>${esc(documentName)}</name>")
        if (data.isNotEmpty()) appendLine(extendedData(data))
        val folders = layers.filterNot { it.kind.drawn }
        val known = folders.map { it.id }.toSet()
        placemarks(features.filter { it.layerId !in known })
        for (layer in folders) {
            appendLine("<Folder><name>${esc(layer.name)}</name>")
            placemarks(features.filter { it.layerId == layer.id })
            appendLine("</Folder>")
        }
        appendLine("</Document>")
        appendLine("</kml>")
    }

    private fun StringBuilder.placemarks(features: List<Feature>) {
        // A track that has only just started has no points yet: nothing to write.
        for (f in features.filter { it.points.isNotEmpty() }) {
            val color = kmlColor(f.color)
            appendLine("<Placemark>")
            appendLine("<name>${esc(f.name)}</name>")
            if (!f.visible) appendLine("<visibility>0</visibility>")
            if (f.notes.isNotBlank()) appendLine("<description>${esc(f.notes)}</description>")
            // A point's time (set in its sheet); read back on import.
            if (f.time != null) appendLine("<TimeStamp><when>${isoTime(f.time)}</when></TimeStamp>")
            appendLine("<Style><IconStyle><color>$color</color></IconStyle>")
            appendLine("<LineStyle><color>$color</color><width>3</width></LineStyle>")
            appendLine("<PolyStyle><color>${"55" + color.substring(2)}</color></PolyStyle></Style>")
            // What only this app uses (KML orders ExtendedData before the geometry).
            appendLine(extendedData(appData(f)))
            // Include elevations when known (KML's default altitude mode keeps them on the ground).
            fun coords(indices: IntRange) = indices.joinToString(" ") { i ->
                val p = f.points[i]
                f.track?.elevations?.getOrNull(i)?.let { "${p.lon},${p.lat},$it" } ?: "${p.lon},${p.lat}"
            }
            when (f.type) {
                FeatureType.POINT -> appendLine("<Point><coordinates>${coords(f.points.indices)}</coordinates></Point>")
                FeatureType.LINE -> {
                    // A track paused and resumed elsewhere: one part per segment, so no line joins the gap.
                    // A segment with a time and an elevation at every point is a gx:Track (whose
                    // coordinates must have an altitude), so the times, and so its being a track,
                    // survive a round trip. A LineString needs two points: a lone point after a
                    // resume becomes a Point.
                    val times = f.track?.times.takeIf { f.isTrack }
                    val parts = segmentRanges(f).map { r ->
                        val whens = r.map { times?.getOrNull(it) }
                        val elevations = r.map { f.track?.elevations?.getOrNull(it) }
                        when {
                            r.count() >= 2 && whens.all { it != null } && elevations.all { it != null } -> buildString {
                                append("<gx:Track>")
                                whens.forEach { append("<when>${isoTime(it!!)}</when>") }
                                r.forEachIndexed { k, i ->
                                    val p = f.points[i]
                                    append("<gx:coord>${p.lon} ${p.lat} ${elevations[k]}</gx:coord>")
                                }
                                append("</gx:Track>")
                            }
                            r.count() >= 2 -> "<LineString><tessellate>1</tessellate><coordinates>${coords(r)}</coordinates></LineString>"
                            else -> "<Point><coordinates>${coords(r)}</coordinates></Point>"
                        }
                    }
                    // Readers want several gx:Tracks in a gx:MultiTrack rather than a MultiGeometry.
                    val multi = if (parts.all { it.startsWith("<gx:Track>") }) "gx:MultiTrack" else "MultiGeometry"
                    appendLine(if (parts.size == 1) parts[0] else parts.joinToString("", "<$multi>", "</$multi>"))
                }
                FeatureType.AREA -> {
                    // KML wants the outer ring counterclockwise (positive shoelace area in lon/lat).
                    val signedArea = (f.points + f.points.first()).zipWithNext().sumOf { (a, b) -> a.lon * b.lat - b.lon * a.lat }
                    val ccw = if (signedArea < 0) f.points.reversed() else f.points
                    val ring = (ccw + ccw.first()).joinToString(" ") { "${it.lon},${it.lat}" }
                    appendLine("<Polygon><outerBoundaryIs><LinearRing><coordinates>$ring</coordinates></LinearRing></outerBoundaryIs></Polygon>")
                }
            }
            appendLine("</Placemark>")
        }
    }

    private fun extendedData(data: List<Pair<String, String>>) =
        data.joinToString("", "<ExtendedData>", "</ExtendedData>") { (key, value) -> "<Data name=\"$key\"><value>${esc(value)}</value></Data>" }

    /**
     * What a feature has that KML or GPX can't say, as both write it, so the folder backup loses
     * nothing. Import reads back createdAt and icon. Values left out are the defaults.
     */
    private fun appData(f: Feature): List<Pair<String, String>> = listOfNotNull(
        "id" to f.id,
        "layerId" to storedLayerId(f.layerId),
        "createdAt" to isoTime(f.createdAt),
        f.icon?.let { "icon" to it },
        f.group?.let { "group" to it },
        if (f.trail) "trail" to "true" else null,
        f.opacity?.let { "opacity" to it.toString() },
        f.track?.durationMillis?.let { "durationMillis" to it.toString() },
        f.track?.ascent?.let { "ascent" to it.toString() },
    )

    /**
     * GPX has no polygons, so areas are written as closed tracks. What only this app uses (see
     * [appData]) is in each waypoint's and track's extensions, which other apps skip.
     */
    fun gpx(documentName: String, features: List<Feature>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<gpx version="1.1" creator="Geo Trail Maps" xmlns="http://www.topografix.com/GPX/1/1" xmlns:gtm="urn:geotrailmaps:gpx:1">""")
        appendLine("<metadata><name>${esc(documentName)}</name></metadata>")
        fun extensions(f: Feature) = (listOf("type" to f.type.name, "color" to kmlColor(f.color), "visible" to f.visible.toString()) + appData(f))
            .joinToString(" ", "<extensions><gtm:feature ", "/></extensions>") { (key, value) -> "$key=\"${esc(value)}\"" }
        for (f in features.filter { it.type == FeatureType.POINT }) {
            val p = f.points.first()
            appendLine("""<wpt lat="${p.lat}" lon="${p.lon}">""")
            f.time?.let { appendLine("<time>${isoTime(it)}</time>") }
            appendLine("<name>${esc(f.name)}</name>")
            if (f.notes.isNotBlank()) appendLine("<desc>${esc(f.notes)}</desc>")
            appendLine(extensions(f))
            appendLine("</wpt>")
        }
        for (f in features.filter { it.type != FeatureType.POINT && it.points.isNotEmpty() }) {
            val pts = if (f.type == FeatureType.AREA) f.points + f.points.first() else f.points
            appendLine("<trk><name>${esc(f.name)}</name>")
            if (f.notes.isNotBlank()) appendLine("<desc>${esc(f.notes)}</desc>")
            appendLine(extensions(f))
            val segments = if (f.type == FeatureType.AREA) listOf(pts.indices) else segmentRanges(f)
            for (segment in segments) {
                appendLine("<trkseg>")
                for (i in segment) {
                    val p = pts[i]
                    // Areas repeat the first point to close the ring; it has the first point's data.
                    val k = if (i < f.points.size) i else 0
                    val ele = f.track?.elevations?.getOrNull(k)
                    val time = f.track?.times?.getOrNull(k)
                    if (ele == null && time == null) {
                        appendLine("""<trkpt lat="${p.lat}" lon="${p.lon}"/>""")
                    } else {
                        append("""<trkpt lat="${p.lat}" lon="${p.lon}">""")
                        ele?.let { append("<ele>$it</ele>") }
                        time?.let { append("<time>${isoTime(it)}</time>") }
                        appendLine("</trkpt>")
                    }
                }
                appendLine("</trkseg>")
            }
            appendLine("</trk>")
        }
        appendLine("</gpx>")
    }

    /** Index ranges of a line's segments (see [Feature.segments]). */
    private fun segmentRanges(f: Feature): List<IntRange> {
        var start = 0
        return f.segments.map { seg -> (start until start + seg.size).also { start += seg.size } }
    }

    /** KML colours are aabbggrr. */
    private fun kmlColor(argb: Int): String {
        val a = (argb ushr 24) and 0xFF
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return "%02x%02x%02x%02x".format(a, b, g, r)
    }

    /** ISO 8601 in UTC, with milliseconds only when there are some, so times survive a round trip. */
    private fun isoTime(millis: Long): String = Instant.ofEpochMilli(millis).toString()

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
