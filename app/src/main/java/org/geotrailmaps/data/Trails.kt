package org.geotrailmaps.data

import org.geotrailmaps.geo.LatLon

/** Which lines are trails, for routes along them. */
object Trails {
    private val words = listOf("trail", "path", "road", "sendero", "camino")

    /** Whether a group (KML folder) or PDF layer name looks like trails, paths or roads. */
    fun looksLikeTrails(name: String) = words.any { name.contains(it, ignoreCase = true) }

    /** The groups of [layer]'s lines with how many lines each has; "" holds lines in no group. */
    fun groups(layer: FeatureLayer, features: List<Feature>): Map<String, Int> =
        features.filter { it.layerId == layer.id && it.type == FeatureType.LINE }
            .groupingBy { it.group.orEmpty() }.eachCount().toSortedMap()

    /** The groups to tick at first: the ones that look like trails, or all if none look it. */
    fun suggested(groups: Collection<String>): Set<String> =
        groups.filter(::looksLikeTrails).toSet().ifEmpty { groups.toSet() }

    /** Whether [layer] (if any) makes [f] a trail. */
    fun byLayer(f: Feature, layer: FeatureLayer?) =
        layer != null && layer.trails && (layer.trailGroups == null || f.group.orEmpty() in layer.trailGroups)

    /** The lines used for trail distance (hidden or not): marked themselves, or by their layer. */
    fun features(layers: List<FeatureLayer>, features: List<Feature>): List<Feature> {
        val byId = layers.associateBy { it.id }
        return features.filter { f -> f.type == FeatureType.LINE && (f.trail || byLayer(f, byId[f.layerId])) }
    }

    /**
     * The lines that were trails in [before] and aren't in [after], as they were deleted, moved
     * somewhere else, or aren't used any more. A hidden one still is, and so is a track that grew.
     */
    fun gone(before: MapFeatures, after: MapFeatures): List<List<LatLon>> {
        val still = features(after.layers, after.features).mapTo(HashSet()) { it.id }
        return features(before.layers, before.features).filter { it.id !in still }.flatMap { it.segments }
    }

    fun lines(layers: List<FeatureLayer>, features: List<Feature>): List<List<LatLon>> = features(layers, features).map { it.points }
}
