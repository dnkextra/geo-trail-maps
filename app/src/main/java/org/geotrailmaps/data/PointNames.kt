package org.geotrailmaps.data

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Names given to points, for suggesting them again, and the defaults the app gives. */
object PointNames {
    /** How many names are counted; the least used go first when there are more. */
    const val MAX_COUNTED = 300

    /** A name the app gave ("Point 3", "Line 2", "Area 1"; "Placemark 3" from before points were called points), not one someone typed. */
    fun isDefault(name: String) = DEFAULT.matches(name)

    /**
     * A name the app made up, not worth suggesting: a default ([isDefault]), a numbered track or
     * route ("Track 3", as GPX files without names get) or a recorded track's or saved route's
     * ("Track 4 Dec 10:30", in the phone's language: its month can have spaces or dots, and its
     * digits needn't be 0–9).
     */
    fun isGenerated(name: String) = isDefault(name) || NUMBERED.matches(name) || DATED.matches(name)

    private val DEFAULT = Regex("^(Point|Placemark|Line|Area) \\d+$")
    private val NUMBERED = Regex("^(Track|Route) \\p{Nd}+$")
    private val DATED = Regex("^(Track|Route) \\p{Nd}{1,2} .+? \\p{Nd}{1,2}:\\p{Nd}{2}$")

    /** How many of [names] there are of each, leaving out blanks and [isGenerated] ones. */
    fun count(names: Sequence<String>): Map<String, Int> =
        names.map { it.trim() }.filter { it.isNotEmpty() && !isGenerated(it) }.groupingBy { it }.eachCount()

    /** [counts] without one [name]: a feature's own, so it isn't suggested back to it. */
    fun without(counts: Map<String, Int>, name: String): Map<String, Int> {
        val n = name.trim()
        val c = counts[n] ?: return counts
        return if (c <= 1) counts - n else counts + (n to c - 1)
    }

    /** [counts] with [name] counted once more; null names, blanks and made-up names aren't counted. */
    fun used(counts: Map<String, Int>, name: String, max: Int = MAX_COUNTED): Map<String, Int> {
        val n = name.trim()
        if (n.isEmpty() || isGenerated(n)) return counts
        val next = counts + (n to (counts[n] ?: 0) + 1)
        if (next.size <= max) return next
        // Drop the least used, keeping the one just counted.
        val drop = next.entries.filter { it.key != n }.minBy { it.value }.key
        return next - drop
    }

    /**
     * Names to offer for [text] as it's typed: those you've [typed] into a name more than once,
     * before anything's typed (a short list of favourites, not every name there is); then, any
     * name you've typed or a feature [existing] has that contains it, those you've typed most
     * first, then the most common, then A–Z. The name already typed in full isn't offered.
     */
    fun suggestions(typed: Map<String, Int>, existing: Map<String, Int>, text: String, max: Int = 8): List<String> {
        val t = text.trim()
        val names = if (t.isEmpty()) typed.filterValues { it >= 2 }.keys else typed.keys + existing.keys
        return names
            .filter { !it.equals(t, ignoreCase = true) && it.contains(t, ignoreCase = true) }
            .sortedWith(compareByDescending<String> { typed[it] ?: 0 }.thenByDescending { existing[it] ?: 0 }.thenBy { it.lowercase() })
            .take(max)
    }

    // LocalDate.ofInstant needs API 34; atZone().toLocalDate() works on minSdk 33.
    /**
     * [date] (as the Material date picker gives it: midnight UTC of the chosen day) at
     * [hour]:[minute] local time in [zone], as epoch millis.
     */
    fun combine(date: Long, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(date).atZone(ZoneOffset.UTC).toLocalDate().atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    /** Midnight UTC of [time]'s local day in [zone], for the date picker. */
    fun pickerDate(time: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(time).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
}
