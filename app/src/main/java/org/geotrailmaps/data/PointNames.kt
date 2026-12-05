package org.geotrailmaps.data

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Features' names, for suggesting them again, and the defaults the app gives. */
object PointNames {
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

    /**
     * Names to offer for [text] as it's typed, from how many features have each ([counts]):
     * before anything's typed, those more than one has (a short list, not every name there is);
     * then any that contains it. The most common first, then A–Z; not the name typed in full.
     */
    fun suggestions(counts: Map<String, Int>, text: String, max: Int = 8): List<String> {
        val t = text.trim()
        return counts.keys
            .filter { if (t.isEmpty()) counts.getValue(it) >= 2 else !it.equals(t, ignoreCase = true) && it.contains(t, ignoreCase = true) }
            .sortedWith(compareByDescending<String> { counts.getValue(it) }.thenBy { it.lowercase() })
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
