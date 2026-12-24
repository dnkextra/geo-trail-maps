package org.geotrailmaps.render

import org.geotrailmaps.geo.PagePoint
import kotlin.math.hypot

/** Text printed on the map, and everywhere it's printed (page points). */
data class MapLabel(val text: String, val places: List<PagePoint>)

/** Turns matches in a PDF's text into labels to list. */
object MapLabels {
    /** A page can hold this text any number of times; this many are plenty to pick from. */
    const val MAX_MATCHES = 500
    private const val MAX_LENGTH = 80

    /** Ways maps shorten the words people type in full. */
    private val SHORT = mapOf(
        "road" to "rd", "street" to "st", "avenue" to "ave", "drive" to "dr", "lane" to "ln", "highway" to "hwy",
        "track" to "trk", "trail" to "tr", "mount" to "mt", "mountain" to "mtn", "creek" to "ck", "river" to "r",
    )
    private val LONG = SHORT.entries.associate { (long, short) -> short to long }

    /** What to look for, in order, until something is found: as typed, then with words shortened or spelled out. */
    fun queries(typed: String): List<String> {
        val words = typed.trim().split(Regex("\\s+"))
        fun swap(by: Map<String, String>) = words.joinToString(" ") { by[it.lowercase().removeSuffix(".")] ?: it }
        return listOf(words.joinToString(" "), swap(SHORT), swap(LONG)).filter { it.length >= 2 }.distinct()
    }

    /** The line of [text] (a page's) that the match for [query] at [start] is in; just [query] if it isn't there. */
    fun lineAt(text: String, start: Int, query: String): String {
        fun tidy(s: String) = s.replace(Regex("[\\s\\u00A0]+"), " ").trim()
        if (start !in text.indices) return query
        val from = text.lastIndexOfAny(charArrayOf('\n', '\r'), start) + 1
        val to = text.indexOfAny(charArrayOf('\n', '\r'), start).let { if (it < 0) text.length else it }
        val line = if (from <= to) tidy(text.substring(from, to)) else ""
        return if (line.contains(query, ignoreCase = true) && line.length <= MAX_LENGTH) line else query
    }

    /** One entry per text, in reading order. Text drawn twice for an outline or shadow counts once. */
    fun group(matches: List<Pair<String, PagePoint>>): List<MapLabel> =
        matches.groupBy({ it.first }, { it.second }).map { (text, places) ->
            MapLabel(text, places.fold(emptyList()) { kept, p -> if (kept.any { hypot(it.x - p.x, it.y - p.y) < 3 }) kept else kept + p })
        }
}
