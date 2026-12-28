package org.geotrailmaps.data

import kotlinx.coroutines.Deferred

/** Where a Feature drawn on a Map shows. New ones get the last one chosen: see [Settings.newFeatureScope]. */
enum class FeatureScope {
    /** On every Map it's on or near: kept in the global default layer. */
    ALL_MAPS,

    /** Kept in the default layer of the Map it was drawn on. */
    THIS_MAP,
}

/** Null if it isn't the Feature's own: for Tracks, and Features in a layer that has its own (imported files, Trails, saved Routes). */
val Feature.scope: FeatureScope?
    get() = when {
        isTrack -> null
        layerId == FeatureLayer.DEFAULT_ID -> FeatureScope.THIS_MAP
        layerId == FeatureLayer.DEFAULT_GLOBAL_ID -> FeatureScope.ALL_MAPS
        else -> null
    }

/**
 * Whether [f] can show on all maps from a map with this [nearbyBox]: one too far for the map to
 * show global features there ([withSurroundings]) would vanish from it, and couldn't be changed
 * back. An off-map area grows to take it in.
 */
fun canShowOnAllMaps(f: Feature, nearbyBox: LatLonBox?, offMap: Boolean): Boolean = offMap || overlaps(f, nearbyBox?.withSurroundings(offMap))

/** The name a new [type] starts with: numbered after those in [features], which can have some twice. */
fun defaultName(type: FeatureType, features: List<Feature>): String {
    val word = when (type) {
        FeatureType.POINT -> "Point"
        FeatureType.LINE -> "Line"
        FeatureType.AREA -> "Area"
    }
    return "$word ${features.filter { it.type == type }.distinctBy { it.id }.size + 1}"
}

/** Somewhere Features are kept: a Map, or the global layers. */
interface FeatureStore {
    val data: MapFeatures

    /** Changes them at once, and completes with whether that was written. [notify]: tell the user if not. */
    fun change(notify: Boolean = true, change: (MapFeatures) -> MapFeatures): Deferred<Boolean>
}

/**
 * Moves Feature [id] between stores, [put] adding it to the one it's going to. It's removed from
 * where it was only once it's written where it's going, so a failed write leaves it where it was,
 * and dying in between leaves it in both, never lost. While it's in both, changes to it must go to
 * both, so none are lost either way. False if it didn't move.
 */
suspend fun moveFeature(id: String, from: FeatureStore, to: FeatureStore, put: MapFeatures.(Feature) -> MapFeatures): Boolean {
    val f = from.data.features.find { it.id == id } ?: return false
    if (!to.change { it.put(f) }.await()) {
        to.change(notify = false) { it.removeFeature(id) }
        return false
    }
    from.change { it.removeFeature(id) }
    return true
}
