package org.geotrailmaps.data

import kotlin.math.abs

/*
 * Features kept with other maps that come near the open one show on it too (see
 * [Settings.showNearby]). They stay where they are: the open map only keeps which of them are
 * shown on it ([MapFeatures.shownHere]).
 */

/** How [layer] of another map, [map], is known on the open one: by both, as every map's default layer has the same id. */
fun nearbyLayerId(map: String, layer: String) = "$map/$layer"

/** The other map a layer is kept with, from its id on the open one; null for that map's own and the global layers. */
fun nearbyMapOf(layerId: String): String? = layerId.substringBefore('/', "").ifEmpty { null }

/** A layer's id where it's kept, from its id on the open map. */
fun storedLayerId(layerId: String) = layerId.substringAfter('/')

/**
 * What [data], kept with another map [map], adds to the open one: the features that are [near]
 * and their layers, with ids of their own there (see [nearbyLayerId]). Whether each layer is
 * shown is the open map's to say: see [withNearbyShown].
 */
fun nearbyPart(map: String, data: MapFeatures, near: (Feature) -> Boolean): MapFeatures {
    val features = data.features.filter(near)
    val used = features.mapTo(HashSet()) { it.layerId }
    return MapFeatures(
        data.layers.filter { it.id in used }.map { l ->
            l.copy(id = nearbyLayerId(map, l.id), map = map, name = if (l.kind == LayerKind.DEFAULT) FeatureLayer.NEARBY_DEFAULT_NAME else l.name)
        },
        features.map { it.copy(layerId = nearbyLayerId(map, it.layerId)) },
    )
}

/** Another map's [layers], each shown or not as this map says: what was drawn on it at first, its imported files and trails not. */
fun MapFeatures.withNearbyShown(layers: List<FeatureLayer>): List<FeatureLayer> =
    layers.map { it.copy(visible = shownHere[it.id] ?: (it.kind == LayerKind.DEFAULT)) }

/** Whether anything from the other map [map] is shown on this one, and its trails used: it can be hidden here as a whole. */
fun MapFeatures.showsNearby(map: String): Boolean = shownHere[map] != false

/**
 * Global [layers], each shown or not as this map says: as it starts, unless that was chosen here.
 * One moved from this map stays as it was while it's still in both places, and one moved from
 * another map stays shown if it was ticked here before.
 */
fun MapFeatures.withGlobalShown(layers: List<FeatureLayer>): List<FeatureLayer> = layers.map { l ->
    l.copy(global = true, visible = shownHere[l.id] ?: this.layers.find { it.id == l.id }?.visible ?: (l.visible || tickedNearby(l.id)))
}

/** Whether layer [id], as kept with another map, was chosen to be shown here. */
private fun MapFeatures.tickedNearby(id: String): Boolean =
    shownHere.any { (key, shown) -> shown && storedLayerId(key) == id && nearbyMapOf(key)?.let(::showsNearby) == true }

/** This map's own [layers]: each keeps whether it's shown, but for the default layer, which isn't stored. That's shown unless it was hidden. */
fun MapFeatures.withOwnShown(layers: List<FeatureLayer>): List<FeatureLayer> =
    layers.map { if (it.kind == LayerKind.DEFAULT) it.copy(visible = shownHere[it.id] != false) else it }

/** Shows or hides a global layer, the default layer, another map ([key]: its id) or a layer of it (its [nearbyLayerId]) on this map only. */
fun MapFeatures.withShown(key: String, shown: Boolean) = copy(shownHere = shownHere + (key to shown))

/** Shows or hides layer [id] on this map only, never its features one by one. [global]: it's kept with all maps. */
fun MapFeatures.withLayerShown(id: String, shown: Boolean, global: Boolean): MapFeatures =
    if (global || id == FeatureLayer.DEFAULT_ID || nearbyMapOf(id) != null) withShown(id, shown) else withLayer(id) { it.copy(visible = shown) }

/** With [feature], just added on this map, in the default layer, which is shown so it can be seen. Others there hidden one by one stay so. */
fun MapFeatures.withAddedHere(feature: Feature): MapFeatures =
    withDrawnHere(feature).let { if (it.shownHere[FeatureLayer.DEFAULT_ID] == false) it.withShown(FeatureLayer.DEFAULT_ID, true) else it }

/** [MapFeatures.shownHere] from a map's file: [hiddenGlobal] is all that older versions wrote. */
fun shownHere(hiddenGlobal: Collection<String>, shown: Map<String, Boolean>): Map<String, Boolean> = hiddenGlobal.associateWith { false } + shown

/** What older versions read to hide global layers on a map. They skip any other map's id in it, and the default layer's. */
val MapFeatures.hiddenGlobal: List<String> get() = shownHere.filter { (id, shown) -> !shown && nearbyMapOf(id) == null }.keys.sorted()

/** Whether [layer] is drawn on this map: shown, and if it's another map's, that map too. */
fun MapFeatures.shows(layer: FeatureLayer): Boolean = layer.visible && (layer.map == null || showsNearby(layer.map))

/** What's drawn and can be tapped on this map, of all the [features] on it, in [layers]. */
fun MapFeatures.shownOf(layers: List<FeatureLayer>, features: List<Feature>): List<Feature> {
    val hidden = layers.filterNot(::shows).mapTo(HashSet()) { it.id }
    return if (hidden.isEmpty() && features.all { it.visible }) features else features.filter { it.visible && it.layerId !in hidden }
}

/** What to show when asked for these: those not hidden one by one, or all of them if they all are, so it's never nothing. */
fun List<Feature>.visibleOrAll(): List<Feature> = filter { it.visible }.ifEmpty { this }

/** The lines routes on this map can follow: hidden or not, unless the other map they're kept with is hidden here. */
fun MapFeatures.trailsOf(layers: List<FeatureLayer>, features: List<Feature>): List<Feature> =
    Trails.features(layers, features.filter { f -> nearbyMapOf(f.layerId)?.let(::showsNearby) != false })

/** Those of [trails] kept with this map, with all maps, or with one of the other [maps]. */
fun trailsKeptWith(trails: List<Feature>, maps: Set<String>): List<Feature> = trails.filter { f -> nearbyMapOf(f.layerId)?.let { it in maps } != false }

/** Whether [bytes] more fit in memory with [used] of [max] in use: a third is left free, for the map itself and everything else. */
fun fitsInMemory(bytes: Long, used: Long, max: Long): Boolean = used + bytes <= max / 3 * 2

/** Memory for reading a features file, per byte of its text; what's kept of it is a fifth of that or so. */
const val READING_BYTES = 8L

/** Memory for joining trails into a network, per point. */
const val JOINING_BYTES = 300L

/** Said when there wasn't the memory to read the [maps] with these names; they may have nothing near. */
fun unreadMapsText(maps: List<String>): String {
    val named = if (maps.size <= 3) maps else maps.take(2)
    val all = named.map { "\"$it\"" } + listOfNotNull("${maps.size - named.size} other maps".takeIf { named.size < maps.size })
    val list = if (all.size == 1) all[0] else all.dropLast(1).joinToString(", ") + " and " + all.last()
    val their = if (maps.size == 1) "its" else "their"
    return "There isn't enough memory to look for nearby features in $list, so $their features don't show here and routes don't use $their trails."
}

/**
 * A box around everything in [features], kept so a map with nothing near needn't be read to know
 * it: they can lie far outside the map itself. Null if there are none.
 */
fun extentOf(features: List<Feature>): LatLonBox? = features.mapNotNull { LatLonBox.of(it.points) }.reduceOrNull { all, box ->
    // The same place can be 360 degrees apart in two: kept on the nearer side, so it's no wider than it has to be.
    val b = box.shifted(listOf(0.0, -360.0, 360.0).minBy { abs(box.west + it - all.west) })
    LatLonBox(minOf(all.south, b.south), minOf(all.west, b.west), maxOf(all.north, b.north), maxOf(all.east, b.east))
}

/** False only if nothing within [extent] (see [extentOf]) can overlap [area] (see [overlaps]). */
fun mayReach(extent: LatLonBox?, area: LatLonBox): Boolean =
    extent != null && listOf(0.0, -360.0, 360.0, -720.0, 720.0).any { extent.intersects(area.shifted(it)) }
