package org.geotrailmaps.data

import org.geotrailmaps.geo.LatLon

/**
 * What's in a [file] about to be imported into the open map, to ask what to keep it with and say
 * where it went. [outside]: how many of its features aren't on that map. [far]: how many of those
 * aren't even near it, so kept with all maps they'd be listed in Tracks & features and not here.
 */
data class ImportContents(val file: String, val count: Int, val outside: Int, val far: Int) {
    val summary: String
        get() = "$file: ${features(count)}" + when (outside) {
            0 -> ""
            count -> if (count == 1) ", outside this map" else ", all outside this map"
            else -> ", $outside outside this map"
        }

    /** What to know before keeping it with [allMaps], or with this one; null if there's nothing. */
    fun note(allMaps: Boolean): String? = when {
        !allMaps || far == 0 -> null
        far == count -> "This file is too far from this map to show here. You'll find it in Tracks & features, from My Maps, and in Layers on any map it's on or near."
        far == 1 -> "1 of them is too far from this map to show here. You'll find it in Tracks & features, from My Maps, and in Layers on any map it's on or near."
        else -> "$far of them are too far from this map to show here. You'll find them in Tracks & features, from My Maps, and in Layers on any map they're on or near."
    }

    /** Once it's imported, as [layer]. */
    fun importedMessage(layer: String, allMaps: Boolean): String {
        val what = "Imported ${features(count)} into \"$layer\""
        return when {
            !allMaps -> "$what, hidden. Tick it in Layers to show it."
            far == count -> "$what, kept with all maps. It's too far away to show here: find it in Tracks & features, from My Maps."
            else -> "$what, kept with all maps and hidden. Tick it in Layers on each map you want it on."
        }
    }

    companion object {
        fun of(file: String, features: List<Feature>, onMap: (LatLon) -> Boolean, near: (Feature) -> Boolean) =
            ImportContents(file, features.size, features.count { it.points.none(onMap) }, features.count { !near(it) })

        private fun features(n: Int) = if (n == 1) "1 feature" else "$n features"
    }
}
