package org.geotrailmaps.data

import kotlinx.coroutines.Deferred

/**
 * Whether it can move between its map and all maps by itself, as features drawn in the app can.
 * For the others (tracks, trails, imported features) their layer decides.
 */
val Feature.movesAlone: Boolean
    get() = !isTrack && storedLayerId(layerId).let { it == FeatureLayer.DEFAULT_ID || it == FeatureLayer.DEFAULT_GLOBAL_ID }

/**
 * Whether [f] can be kept with all maps from a map with this [globalBox]: one outside it would vanish
 * from the map, and couldn't be changed back. An off-map area grows to take it in.
 */
fun canShowOnAllMaps(f: Feature, globalBox: LatLonBox?, offMap: Boolean): Boolean = offMap || overlaps(f, globalBox)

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
