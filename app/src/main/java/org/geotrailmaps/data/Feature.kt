package org.geotrailmaps.data

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import java.util.UUID

enum class FeatureType { POINT, LINE, AREA }

/** A point, line or area drawn, recorded or imported onto maps. Stored as lat/lon so it is independent of the PDF. */
data class Feature(
    val id: String = UUID.randomUUID().toString(),
    val type: FeatureType,
    val name: String,
    val notes: String = "",
    val points: List<LatLon>,
    /** ARGB colour. */
    val color: Int,
    /** When it was added. Never changed, not shown, but exported (KML) so it travels with it. */
    val createdAt: Long = System.currentTimeMillis(),
    /** The layer this belongs to: unless given, its map's default layer, where features drawn there go. */
    val layerId: String = FeatureLayer.DEFAULT_ID,
    /** Per-point times and elevations, and where segments start; times make it a track ([isTrack]). */
    val track: TrackData? = null,
    /** Hidden features aren't drawn or tappable (their layer can also be hidden). */
    val visible: Boolean = true,
    /**
     * The group it's in within its layer, if any: the KML folder it was imported from ("Trails /
     * Recorded" when nested), or for lines picked from the map, how they're drawn there. Shown
     * as folders when choosing which of a layer's lines are trails.
     */
    val group: String? = null,
    /** A line used for trail distance by itself (its layer can also make it one). */
    val trail: Boolean = false,
    /** For points: an emoji drawn in the pin's head instead of its dot; null for none. */
    val icon: String? = null,
    /** For points: the time it marks (e.g. when something was seen), changeable like its name; starts as when it was added. Null for lines and areas. */
    val time: Long? = if (type == FeatureType.POINT) createdAt else null,
    /** For lines and areas: how solid the line is drawn, 0..1; null for the default ([DEFAULT_OPACITY]). */
    val opacity: Float? = null,
) {
    /** [opacity], or the default. */
    val lineOpacity: Float get() = opacity?.coerceIn(MIN_OPACITY, 1f) ?: DEFAULT_OPACITY

    /** The points split where a track was paused or continued from elsewhere; one list for anything else. */
    val segments: List<List<LatLon>>
        get() {
            val starts = track?.segmentStarts(points.size).orEmpty()
            if (type != FeatureType.LINE || starts.isEmpty()) return listOf(points)
            return (listOf(0) + starts + points.size).zipWithNext { a, b -> points.subList(a, b) }
        }

    /** Gaps between track segments don't count. */
    val length: Double
        get() = when (type) {
            FeatureType.POINT -> 0.0
            FeatureType.LINE -> segments.sumOf { Geodesy.pathLength(it) }
            FeatureType.AREA -> Geodesy.pathLength(points + points.first())
        }

    val area: Double get() = if (type == FeatureType.AREA) Geodesy.area(points) else 0.0

    /**
     * A record of where someone went and when: a line with times, recorded here or imported (or a
     * recording that hasn't got its first point yet). A line with only elevations isn't one.
     */
    val isTrack: Boolean
        get() = type == FeatureType.LINE && track != null && (track.times.isEmpty() || track.times.any { it != null })

    companion object {
        /** Lines are half see-through unless set otherwise, so the map under them stays readable. */
        const val DEFAULT_OPACITY = 0.5f
        /** Fainter than this, a line is hard to find again to make it more solid: hide it instead. */
        const val MIN_OPACITY = 0.1f
    }
}

/**
 * Extra data for a track, parallel to [Feature.points]: each point's time (epoch millis) and
 * elevation (metres), null where unknown, plus the moving time and ascent if recorded here.
 */
data class TrackData(
    val times: List<Long?>,
    val elevations: List<Double?>,
    val durationMillis: Long? = null,
    val ascent: Double? = null,
    /** Indices of points that begin a new segment (after a pause with movement); empty for one segment. */
    val segmentStarts: List<Int> = emptyList(),
) {
    /** [segmentStarts] that are valid for [size] points: in range, ascending, no repeats. */
    fun segmentStarts(size: Int): List<Int> = segmentStarts.filter { it in 1 until size }.distinct().sorted()

    /** Recording time to resume from: the stored moving time, else the span of the timestamps in each segment. */
    val resumeMillis: Long
        get() = durationMillis ?: (listOf(0) + segmentStarts(times.size) + times.size)
            .zipWithNext { a, b -> times.subList(a, b).filterNotNull().let { if (it.size >= 2) it.last() - it.first() else 0L } }
            .sum()
}

enum class LayerKind {
    /** Each map's own layer of the features drawn on it ("My features on this map"); never global. */
    DEFAULT,

    /** The one global layer of drawn features moved to all maps ("My features on all maps"). */
    DEFAULT_GLOBAL,

    /** From a GPX/KML/KMZ file. */
    IMPORTED,

    /** Tracks recorded in the app. */
    TRACKS,

    /** Trails drawn in the app. */
    DRAWN_TRAILS,

    /** Lines picked from the PDF to use as trails. */
    MAP_LINES,
    ;

    /** Whether it holds features drawn in the app, each of which can move between its map and all maps. */
    val drawn: Boolean get() = this == DEFAULT || this == DEFAULT_GLOBAL

    companion object {
        /**
         * The kind of layer [id], stored as [name]; one this version doesn't know (or none, from old
         * versions) is treated as an imported file's. The global default layer is known by its id,
         * as a version from before it would have saved it as another kind.
         */
        fun of(id: String, name: String?): LayerKind =
            if (id == FeatureLayer.DEFAULT_GLOBAL_ID) DEFAULT_GLOBAL else entries.firstOrNull { it.name == name } ?: IMPORTED
    }
}

/** A group of features: one imported file, the recorded tracks, or trails added in the app. */
data class FeatureLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val color: Int,
    val createdAt: Long = System.currentTimeMillis(),
    val kind: LayerKind = LayerKind.IMPORTED,
    /** Hidden layers aren't drawn or tappable. For a global layer, whether it is at first: each map can choose (see [withGlobalShown]). */
    val visible: Boolean = true,
    /** Whether its lines are trails, for routes along trails. */
    val trails: Boolean = false,
    /** With [trails]: only lines in these [Feature.group]s count; null = all its lines. */
    val trailGroups: Set<String>? = null,
    /**
     * Shown on every map its features reach or come near, not kept with one map (see [MapLibrary.global]). Not
     * stored: it's set from where the layer is kept when a map's layers are put together.
     */
    val global: Boolean = false,
    /** The other map it's kept with, when it shows on the open one because it's near (see [nearbyPart]). Not stored, like [global]. */
    val map: String? = null,
) {
    companion object {
        /** The id of every map's default layer (ids only need to be unique within a map and the global layers). */
        const val DEFAULT_ID = "default"

        /** The id of the global default layer: fixed, so there's only ever one, and hiding it on a map outlasts deleting it. */
        const val DEFAULT_GLOBAL_ID = "default-global"
        const val DEFAULT_GLOBAL_NAME = "My features on all maps"

        /** What another map's default layer is called on the open one, always beside that map's name. */
        const val NEARBY_DEFAULT_NAME = "My features"

        fun default() = FeatureLayer(id = DEFAULT_ID, name = "My features on this map", color = 0, createdAt = 0, kind = LayerKind.DEFAULT)
        fun defaultGlobal(color: Int) = FeatureLayer(id = DEFAULT_GLOBAL_ID, name = DEFAULT_GLOBAL_NAME, color = color, kind = LayerKind.DEFAULT_GLOBAL)
    }
}

/**
 * Everything drawn on one map, or the global layers (see [MapLibrary.global]).
 * [shownHere]: on a map, what was chosen to be shown (true) or hidden there and doesn't keep that itself:
 * global layers and its own default layer by id, everything from another map by that map's id, and one
 * layer of it by [nearbyLayerId].
 */
data class MapFeatures(
    val layers: List<FeatureLayer> = emptyList(),
    val features: List<Feature> = emptyList(),
    val shownHere: Map<String, Boolean> = emptyMap(),
) {
    fun withFeature(id: String, edit: (Feature) -> Feature) = copy(features = features.map { if (it.id == id) edit(it) else it })
    /** The features with these [ids] shown or hidden; every other one kept as it is. */
    fun withVisible(ids: Set<String>, visible: Boolean) = copy(features = features.map { if (it.id in ids) it.copy(visible = visible) else it })
    fun withLayer(id: String, edit: (FeatureLayer) -> FeatureLayer) = copy(layers = layers.map { if (it.id == id) edit(it) else it })

    /** Replaces the feature with [feature]'s id, or adds it. */
    fun upsert(feature: Feature) =
        if (features.any { it.id == feature.id }) withFeature(feature.id) { feature } else copy(features = features + feature)

    fun removeFeature(id: String) = copy(features = features.filter { it.id != id })

    /** With the default layer first, once. It isn't saved, so it's added on load. */
    fun withDefaultLayer() =
        copy(layers = listOf(FeatureLayer.default()) + layers.filter { it.kind != LayerKind.DEFAULT })

    /** With [feature] in the global default layer, made (in [color]) if this is the first. For the global layers. */
    fun withDrawnGlobal(feature: Feature, color: Int): MapFeatures {
        val made = layers.any { it.id == FeatureLayer.DEFAULT_GLOBAL_ID }
        return (if (made) this else copy(layers = layers + FeatureLayer.defaultGlobal(color)))
            .upsert(feature.copy(layerId = FeatureLayer.DEFAULT_GLOBAL_ID))
    }

    /** With [feature] in the default layer. For a map's own. */
    fun withDrawnHere(feature: Feature) = upsert(feature.copy(layerId = FeatureLayer.DEFAULT_ID))

    /** With [edited]'s changes, in the layer it's in here: it may have moved since [edited] was read. Nothing if it isn't here. */
    fun withEdited(edited: Feature) = withFeature(edited.id) { edited.copy(layerId = it.layerId) }

    /**
     * Without drawn features that are also in the global default layer, as [global] ids: left
     * behind when the app was killed while one moved between the two (see [moveFeature]). For a map's own.
     */
    fun withoutLeftovers(global: Set<String>): MapFeatures {
        fun leftover(f: Feature) = f.layerId == FeatureLayer.DEFAULT_ID && f.id in global
        return if (features.none(::leftover)) this else copy(features = features.filterNot(::leftover))
    }

    /** Removes a layer and its features. */
    fun removeLayer(id: String) = copy(layers = layers.filter { it.id != id }, features = features.filter { it.layerId != id })
}
