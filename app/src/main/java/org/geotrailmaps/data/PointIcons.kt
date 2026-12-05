package org.geotrailmaps.data

import java.text.BreakIterator

/** Icons for points: any single emoji (or character, from an imported file), drawn in the pin's head. */
object PointIcons {
    /** How many recently used icons are kept (more than fit on one row of the sheet). */
    const val MAX_RECENT = 24

    /**
     * Offered when choosing an icon: things people mark outdoors, with words to find them by
     * beyond their Unicode names (💧 is "droplet").
     */
    private val suggested = linkedMapOf(
        "🐍" to "reptile serpent rattlesnake", "🐻" to "grizzly", "🦌" to "elk moose", "🐺" to "coyote",
        "🦊" to "", "🐗" to "pig hog", "🐿️" to "chipmunk", "🦫" to "", "🦔" to "porcupine",
        "🐇" to "hare bunny", "🦡" to "", "🐾" to "tracks prints animal",
        "🐦" to "", "🦅" to "bird hawk raptor", "🦉" to "bird", "🦆" to "bird waterfowl", "🐸" to "toad",
        "🦎" to "reptile", "🐢" to "tortoise", "🐟" to "fishing", "🦋" to "insect", "🐝" to "bee wasp insect sting",
        "🕷️" to "insect", "🦟" to "insect bug",
        "🌸" to "flower blossom", "🌼" to "flower", "🌿" to "plant", "🍄" to "fungus", "🌲" to "forest pine",
        "🌳" to "forest", "🍂" to "autumn", "🫐" to "berries", "🍓" to "berries", "🌾" to "grass field meadow",
        "🪨" to "boulder", "🪵" to "log firewood",
        "💧" to "water spring drinking", "🌊" to "lake sea river", "🏞️" to "park lake view", "⛰️" to "peak summit",
        "🏔️" to "peak summit snow", "🌋" to "", "🕳️" to "cave", "❄️" to "snow ice cold", "🔥" to "campfire",
        "🌉" to "crossing",
        "⛺" to "camp campsite", "🏕️" to "campsite", "🛖" to "shelter cabin", "🏠" to "cabin",
        "🚻" to "toilet washroom bathroom restroom outhouse", "🅿️" to "parking trailhead", "🚗" to "parking",
        "🚲" to "bike", "🛶" to "boat paddle kayak", "🎣" to "", "📷" to "photo viewpoint", "🔭" to "viewpoint lookout",
        "⚠️" to "danger hazard caution", "⛔" to "closed", "🚧" to "closed", "🩹" to "first aid", "💀" to "danger",
        "❗" to "", "❓" to "", "⭐" to "favourite favorite", "❤️" to "favourite favorite", "🚩" to "marker",
        "📍" to "marker", "🏁" to "finish end",
    )
    val suggestions: List<String> = suggested.keys.toList()

    /**
     * Icons matching every word of [query] (each the start of a word in their name or keywords):
     * the suggestions first, then the rest of [named] (icon to Unicode name). A blank query
     * gives the suggestions.
     */
    fun search(query: String, named: List<Pair<String, String>>): List<String> {
        val words = wordsOf(query)
        if (words.isEmpty()) return suggestions
        val names = named.toMap()
        fun matches(text: String) = wordsOf(text).let { ws -> words.all { q -> ws.any { it.startsWith(q) } } }
        return (suggestions.filter { matches("${names[it].orEmpty()} ${suggested[it]}") } +
            named.filter { matches(it.second) }.map { it.first }).distinct()
    }

    private fun wordsOf(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    /**
     * An emoji typed or pasted into the picker, even after a search: the first character drawn as
     * an emoji, by default ([isEmojiPresentation]) or because it asks to be (an [isEmoji] code
     * point with U+FE0F, as emoji keyboards send ©️ or 1️⃣). Other symbols (°, ©, ™) search.
     */
    fun typed(text: String, isEmoji: (Int) -> Boolean, isEmojiPresentation: (Int) -> Boolean): String? {
        val chars = BreakIterator.getCharacterInstance().apply { setText(text) }
        var start = chars.first()
        var end = chars.next()
        while (end != BreakIterator.DONE) {
            val c = text.substring(start, end)
            val cp = c.codePointAt(0)
            if (isEmojiPresentation(cp) || '\uFE0F' in c && isEmoji(cp)) return c
            start = end
            end = chars.next()
        }
        return null
    }

    /** An icon in use in a layer: how many features have it, and how many of those are shown. */
    data class Usage(val icon: String, val count: Int, val shown: Int) {
        val allShown get() = shown == count
    }

    /** The icons [features] use, most used first, then in order of first appearance. */
    fun usage(features: List<Feature>): List<Usage> =
        features.filter { it.icon != null }
            .groupBy { it.icon!! }
            .map { (icon, list) -> Usage(icon, list.size, list.count { it.visible }) }
            .sortedByDescending { it.count } // stable: ties keep their order

    /**
     * How many of the toggles [widths] (in order, [gap] apart) fit in [room]: all of them, or
     * else as many as fit beside a "+N" toggle [moreWidth] wide, which stands for the rest.
     * Null when they all fit.
     */
    fun fitting(widths: List<Float>, gap: Float, room: Float, moreWidth: Float): Int? {
        fun span(n: Int) = widths.take(n).sum() + gap * (n - 1).coerceAtLeast(0)
        if (span(widths.size) <= room) return null
        var n = widths.size - 1
        while (n > 0 && span(n) + gap + moreWidth > room) n--
        return n
    }

    /** [icon] moved to the front of [recent], which keeps at most [max]. */
    fun used(recent: List<String>, icon: String, max: Int = MAX_RECENT): List<String> =
        (listOf(icon) + recent.filter { it != icon }).take(max)

    /**
     * The first character as you'd see it (an emoji with its skin tone, flag or joined parts
     * counts as one), or null if [text] is blank or starts with a control character (which
     * KML can't hold).
     */
    fun first(text: String): String? {
        val s = text.trim()
        if (s.isEmpty() || Character.isISOControl(s.codePointAt(0))) return null
        val it = BreakIterator.getCharacterInstance().apply { setText(s) }
        return s.substring(0, it.next())
    }
}
