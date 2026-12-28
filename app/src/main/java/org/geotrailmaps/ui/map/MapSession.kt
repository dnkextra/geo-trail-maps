package org.geotrailmaps.ui.map

import android.os.SystemClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureLayer
import org.geotrailmaps.data.FeatureStore
import org.geotrailmaps.data.LayerKind
import org.geotrailmaps.data.MapFeatures
import org.geotrailmaps.data.MapEntry
import org.geotrailmaps.data.MapLibrary
import org.geotrailmaps.data.NO_BASEMAP
import org.geotrailmaps.data.Trails
import org.geotrailmaps.data.canShowOnAllMaps
import org.geotrailmaps.data.gapTo
import org.geotrailmaps.data.JOINING_BYTES
import org.geotrailmaps.data.moveFeature
import org.geotrailmaps.data.moveLayer
import org.geotrailmaps.data.trailsKeptWith
import org.geotrailmaps.data.nearbyBox
import org.geotrailmaps.data.nearbyMapOf
import org.geotrailmaps.data.nearbyPart
import org.geotrailmaps.data.shownOf
import org.geotrailmaps.data.shows
import org.geotrailmaps.data.showsNearby
import org.geotrailmaps.data.storedLayerId
import org.geotrailmaps.data.trailsOf
import org.geotrailmaps.data.visibleOrAll
import org.geotrailmaps.data.withAddedHere
import org.geotrailmaps.data.withGlobalShown
import org.geotrailmaps.data.withLayerShown
import org.geotrailmaps.data.withOwnShown
import org.geotrailmaps.data.withShown
import org.geotrailmaps.data.withNearbyShown
import org.geotrailmaps.data.LatLonBox
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.data.overlaps
import org.geotrailmaps.data.withSurroundings
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.render.MapLabel
import org.geotrailmaps.render.BasemapSource
import org.geotrailmaps.ui.theme.MapStyle
import androidx.compose.ui.graphics.toArgb
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.PagePoint
import org.geotrailmaps.geo.PdfLayerLines
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.pdf.PdfFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.geotrailmaps.render.dominantColor
import org.geotrailmaps.render.removePaper
import org.geotrailmaps.render.samplePixels
import java.io.Closeable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Everything that lives while one map is open: renderer, view state and features. */
class MapSession(val entry: MapEntry, val library: MapLibrary) : Closeable {
    /** Null without a PDF (an off-map area, or its file missing): only the background map is drawn. */
    private val renderer = if (entry.hasMapFile) library.pdfRenderer(entry.id) else null
    private val pageWidth = renderer?.width?.toFloat() ?: entry.pageWidth.toFloat()
    private val pageHeight = renderer?.height?.toFloat() ?: entry.pageHeight.toFloat()
    /** At the middle of the page; null without georeferencing. */
    private val metersPerPoint: Double? = entry.geo?.let { g ->
        val c = PagePoint(pageWidth / 2.0, pageHeight / 2.0)
        val metersPer100 = runCatching { Geodesy.distance(g.toLatLon(c), g.toLatLon(PagePoint(c.x + 100, c.y))) }.getOrNull()
        metersPer100?.takeIf { it.isFinite() && it > 0 }?.let { it / 100 }
    }
    /** How far the view can go from the page's centre (see [MapViewport.freeReach]); null without georeferencing. */
    private val reachPoints: Float? = metersPerPoint?.let { (FREE_REACH_METERS / it).toFloat() }
    val viewport = MapViewport(
        pageWidth, pageHeight,
        freeReach = reachPoints,
        northUpTurn = { entry.geo?.northUpTurn(it) ?: 0f },
        closeScale = metersPerPoint?.let { (it / CLOSEST_METERS_PER_PIXEL).toFloat() } ?: 0f,
    )

    var base by mutableStateOf<RenderedRegion?>(null)
        private set
    /**
     * A small stored image of the page, shown until [base] is rendered (which can take a
     * moment for a large map); null once it is, or when the map has none yet.
     */
    var preview by mutableStateOf(
        renderer?.let { library.loadPreview(entry.id) }?.let { RenderedRegion(it, 0f, 0f, it.width / pageWidth) },
    )
        private set
    val tiles = PageTiles(pageWidth, pageHeight)
    /** Changes whenever a tile or paper-free image arrives, so the map redraws. */
    var imagesVersion by mutableIntStateOf(0)
        private set

    /** See [MapEntry.seeThrough]; changes live while the slider moves, [saveSeeThrough] when it's let go. */
    var seeThrough by mutableFloatStateOf(entry.seeThrough)
    fun saveSeeThrough() {
        if (!library.setSeeThrough(entry.id, seeThrough)) seeThrough = library.get(entry.id)?.seeThrough ?: entry.seeThrough
    }

    /** This map's background, see [MapEntry.basemap]: null until one is chosen for it. */
    var basemapChoice by mutableStateOf(entry.basemap)
        private set
    /** False (and nothing changes) if it couldn't be saved. */
    fun setBasemap(source: BasemapSource?): Boolean {
        val choice = source?.id ?: NO_BASEMAP
        // An off-map area not named yet isn't in the library: kept here until it's saved.
        val unsaved = entry.offMap && library.get(entry.id) == null
        return (unsaved || library.setBasemap(entry.id, choice)).also { if (it) basemapChoice = choice }
    }

    /**
     * The paper colour inside the map frame, and outside it (margins and legend, often a
     * different colour), each removed by [seeThrough]. Found once the base image renders;
     * null for maps without georeferencing, which can't be seen through.
     */
    @Volatile private var paperColors: Pair<Int, Int>? = null

    /** This map's own layers and features; kept current by [followFeatures], as are [neighbours]. */
    private var local by mutableStateOf(library.loadFeatures(entry.id))
    /** All the global layers; kept current by [followGlobal] while the map is open. */
    private var global by mutableStateOf(library.global.value)
    /** See [nearbyBox]; an off-map area's grows as things are added to it. */
    var nearbyBox by mutableStateOf(entry.nearbyBox())
        private set

    /** Global features and other maps' reaching in here show, whole; it follows an off-map area as that grows. */
    private val globalBox by derivedStateOf { nearbyBox?.withSurroundings() }

    suspend fun followGlobal(): Nothing = library.global.collect { global = it }

    /** Another map with something near this one, and all that's kept with it. */
    private class Neighbour(val map: MapEntry, val data: MapFeatures)
    /** By name, archived ones last. They come in one by one after the map has opened: see [followNearby]. */
    private var neighbours by mutableStateOf(emptyList<Neighbour>())
    /** Whether [neighbours] is all of them by now, but for [unread]. */
    private var nearbyReady by mutableStateOf(false)
    /** Waits until [found], or for every map near this one. */
    suspend fun awaitNearby(found: () -> Boolean) { snapshotFlow { nearbyReady || found() }.first { it } }

    /** Other maps there wasn't the memory to read: something of theirs may be near. */
    var unread by mutableStateOf(emptyList<MapEntry>())
        private set
    /** There wasn't the memory to use nearby maps' trails (see [trailNetwork]). */
    var nearbyTrailsLeftOut by mutableStateOf(false)
        private set
    /**
     * The other maps whose trails are used for routes, null until those are ready: only what has
     * come in after [NEARBY_WAIT_MS] at first, then all at once, so the network isn't built for each.
     */
    private var joinedMaps by mutableStateOf<Set<String>?>(null)

    /** This map and those near it may also be changed by a move that was under way when the last map closed. */
    suspend fun followFeatures(): Nothing = library.features.collect { takeChanges() }

    private fun takeChanges() {
        val latest = library.features.value
        latest[entry.id]?.let { local = it }
        if (neighbours.any { n -> latest[n.map.id].let { it != null && it !== n.data } }) {
            neighbours = neighbours.map { n -> latest[n.map.id]?.let { Neighbour(n.map, it) } ?: n }
        }
    }

    /**
     * Finds the features kept with other maps near this one, while [on], archived maps' too. Each
     * map is read in the background, one at a time, and shows as soon as it's ready: the nearest
     * first, as there may not be the memory for all of them.
     */
    suspend fun followNearby(on: Flow<Boolean>) {
        val deadline = SystemClock.elapsedRealtime() + NEARBY_WAIT_MS
        combine(on, library.maps.map { all -> all.filter { it.id != entry.id } }, snapshotFlow { globalBox }) { show, maps, box ->
            box to if (show && box != null) maps.sortedWith(compareBy({ it.archived }, { it.name.lowercase() })) else emptyList()
        }.distinctUntilChanged().collectLatest { (box, maps) ->
            nearbyReady = false
            val order = maps.withIndex().associate { (i, m) -> m.id to i }
            neighbours = neighbours.filter { it.map.id in order }
            lastParts.keys.retainAll(order.keys)
            val noRoom = ArrayList<MapEntry>()
            coroutineScope {
                val early = launch {
                    delay(deadline - SystemClock.elapsedRealtime())
                    if (joinedMaps == null) joinedMaps = neighbourIds()
                }
                val here = nearbyBox
                val nearestFirst = withContext(Dispatchers.IO) {
                    maps.map { m -> m to (if (here == null) null else m.nearbyBox()?.gapTo(here)) }.sortedBy { it.second ?: Double.MAX_VALUE }.map { it.first }
                }
                for (m in nearestFirst) {
                    if (neighbours.any { it.map.id == m.id }) continue
                    val (data, part) = withContext(Dispatchers.IO) {
                        val read = library.nearbyFeatures(m.id, box!!)
                        if (read.noRoom) noRoom += m
                        read.data?.let { d -> d to nearbyPart(m.id, d) { overlaps(it, box) } }?.takeIf { it.second.features.isNotEmpty() }
                            // Projected here too, so a frame doesn't stall on long tracks.
                            ?.also { (_, near) -> geometry?.let { g -> near.features.forEach { g.shape(it) } } }
                    } ?: continue
                    lastParts[m.id] = Triple(data, box, part)
                    neighbours = (neighbours + Neighbour(m, library.features.value[m.id] ?: data)).sortedBy { order[it.map.id] }
                }
                early.cancel()
            }
            unread = noRoom
            nearbyTrailsLeftOut = false
            joinedMaps = neighbourIds()
            nearbyReady = true
            withContext(Dispatchers.IO) { library.saveExtents() }
        }
    }

    private fun neighbourIds() = neighbours.mapTo(HashSet()) { it.map.id }

    /** What each of [neighbours] had near this map, to only look through one again when it changes. */
    private val lastParts = HashMap<String, Triple<MapFeatures, LatLonBox?, MapFeatures>>()
    private val nearbyParts by derivedStateOf {
        val box = globalBox
        neighbours.map { n ->
            val last = lastParts[n.map.id]?.takeIf { it.first === n.data && it.second == box }
            last?.third ?: nearbyPart(n.map.id, n.data, ::isNear).also { lastParts[n.map.id] = Triple(n.data, box, it) }
        }
    }

    /** The other maps with something listed here. */
    val nearbyMaps: List<MapEntry> by derivedStateOf { neighbours.zip(nearbyParts).filter { (_, part) -> part.features.isNotEmpty() }.map { it.first.map } }

    /** The other map [layerId] is kept with, or null if it's this one's or global. */
    fun otherMap(layerId: String): MapEntry? = nearbyMapOf(layerId)?.let { id -> neighbours.find { it.map.id == id }?.map }

    /** Whether anything from the other map [id] shows here: see [org.geotrailmaps.data.showsNearby]. */
    fun showsNearby(id: String) = local.showsNearby(id)
    fun setNearbyShown(id: String, shown: Boolean) { changeLocal { it.withShown(id, shown) } }

    /**
     * An off-map area grows to take in its own features, and the track being recorded while
     * it's open, with some room around them. Runs while it's open; a no-op for maps.
     */
    suspend fun growArea() {
        if (!entry.offMap) return
        // Only the points recorded while it's open (by their fix times): a track already going
        // when it opened, or one continued here, would stretch it over everywhere it went before.
        val openedAt = System.currentTimeMillis()
        fun recordedHere(t: LiveTrack) = t.points.filterIndexed { i, _ -> (t.track.times.getOrNull(i) ?: 0) >= openedAt }
        snapshotFlow { local.features.flatMap { it.points } + liveTrack?.let(::recordedHere).orEmpty() }
            .collect { points ->
                if (points.isEmpty()) return@collect
                // Only once it's saved: until then it has nothing of its own.
                growTo(points)
            }
    }

    /** Grows an off-map area to take in [points]; false if it couldn't be saved, or isn't yet. */
    private fun growTo(points: List<LatLon>): Boolean =
        library.growOffMap(entry.id, points).also { if (it) nearbyBox = library.get(entry.id)?.nearbyBox() ?: nearbyBox }

    /** Keeps [geometry] to the features on this map, however they leave it. Runs while the map is open. */
    suspend fun pruneGeometry() {
        val g = geometry ?: return
        snapshotFlow { features }.collect { list -> g.retain(list.mapTo(HashSet()) { it.id }) }
    }

    /**
     * The track being recorded, while it shows on this map: its points so far stand in for the
     * stored ones (written every so often), and it's listed here even before it reaches the map.
     */
    var liveTrack: LiveTrack?
        get() = currentLiveTrack
        set(value) {
            currentLiveTrack = value
            if (value != null && value.id !in changedHere) changedHere += value.id
        }
    private var currentLiveTrack by mutableStateOf<LiveTrack?>(null)

    /**
     * Global features recorded, added, edited or switched to all maps here while the map is
     * open: they stay on it until it's closed, however far away, so none vanishes (and its
     * sheet with it) because of what was just done to it.
     */
    private var changedHere by mutableStateOf(emptySet<String>())

    /** Whether [f], global, is near enough to show on this map. */
    fun isNear(f: Feature) = overlaps(f, globalBox)

    private val globalOverlapping by derivedStateOf { global.features.filter { it.id in changedHere || isNear(it) } }

    /** The global layers and features near this map, and the track being recorded. */
    private val globalHere by derivedStateOf {
        val live = liveTrack?.let { l -> global.features.find { it.id == l.id }?.copy(points = l.points, track = l.track) }
        val shown = when {
            live == null -> globalOverlapping
            globalOverlapping.any { it.id == live.id } -> globalOverlapping.map { if (it.id == live.id) live else it }
            else -> globalOverlapping + live
        }
        val ids = shown.mapNotNull { it.layerId }.toSet()
        MapFeatures(global.layers.filter { it.id in ids }, shown)
    }

    /**
     * The layers on this map: its own first, then those on all maps, then other maps' near it. Their
     * ids are how they're told apart here: another map's is a [org.geotrailmaps.data.nearbyLayerId].
     */
    val layers: List<FeatureLayer> by derivedStateOf {
        // A layer half-way through moving between two places (the app was killed) is shown once.
        val ids = global.layers.mapTo(HashSet()) { it.id }
        // Drawn features first.
        val g = local.withGlobalShown(globalHere.layers).sortedBy { !it.kind.drawn }
        val others = local.withNearbyShown(nearbyParts.flatMap { it.layers }.filter { storedLayerId(it.id) !in ids })
        local.withOwnShown(local.layers.filter { it.id !in ids }) + g + others
    }
    /** In [layers], drawn in this order: this map's own go over the rest. */
    val features: List<Feature> by derivedStateOf {
        // One moving between two places is in both for a moment: shown once.
        val ids = global.features.mapTo(HashSet()) { it.id }
        val own = local.features.filter { ids.add(it.id) }
        nearbyParts.flatMap { it.features }.filter { ids.add(it.id) } + globalHere.features + own
    }

    // The library's copy, not [global]: that catches up a frame later (e.g. a track just saved).
    private fun isGlobal(layerId: String?) = layerId != null && library.global.value.layers.any { it.id == layerId }
    private fun isGlobalFeature(id: String) = library.global.value.features.any { it.id == id }

    /** Changes what's kept with map [id]: this one, or one near it. Always from the library's copy, which has every change made. */
    private fun changeMap(id: String, notify: Boolean = true, change: (MapFeatures) -> MapFeatures): Deferred<Boolean> =
        library.updateFeatures(id, notify, change).also { takeChanges() }

    private fun changeLocal(notify: Boolean = true, change: (MapFeatures) -> MapFeatures) = changeMap(entry.id, notify, change)

    private fun changeGlobal(notify: Boolean = true, change: (MapFeatures) -> MapFeatures): Deferred<Boolean> =
        library.updateGlobal(notify, change = change).also { global = library.global.value }

    /** Changes layer [id] where it's kept; [change] gets its id there. */
    private fun changeLayer(id: String, change: MapFeatures.(String) -> MapFeatures) {
        if (isGlobal(id)) changeGlobal { it.change(id) } else changeMap(nearbyMapOf(id) ?: entry.id) { it.change(storedLayerId(id)) }
    }

    /** Page positions of features, for fast drawing; null for maps without georeferencing. */
    val geometry = entry.geo?.let { g ->
        // Projected here, while the map opens in the background, rather than on the first frame.
        FeatureGeometry(g).also { cache -> features.forEach { cache.shape(it) } }
    }

    /** Whole page at a resolution that fits comfortably in memory (about 24 MB). */
    suspend fun renderBase() {
        val renderer = renderer ?: return
        val w = pageWidth
        val h = pageHeight
        val scale = min(3000f / max(w, h), sqrt(6_000_000f / (w * h)))
        val bitmap = renderer.render(0f, 0f, scale, (w * scale).roundToInt(), (h * scale).roundToInt()) ?: return
        base = RenderedRegion(bitmap, 0f, 0f, scale)
        preview = null
        val geo = entry.geo
        if (geo != null) {
            paperColors = withContext(Dispatchers.Default) {
                val (inner, outer) = samplePixels(bitmap) { x, y -> geo.contains(PagePoint(x / scale.toDouble(), y / scale.toDouble())) }
                val paper = dominantColor(inner)
                paper to if (outer.isEmpty()) paper else dominantColor(outer)
            }
            requestTiles()
        }
        // For next time this map is opened; after the tiles are queued, so it doesn't hold them up.
        library.savePreview(entry.id, bitmap)
    }

    // Main thread only, like the tile cache.
    private var wanted: List<PageTile> = emptyList()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Queues the tiles for the current view. Cheap: call whenever the view moves. */
    fun requestTiles() {
        val b = base
        val list = if (b == null) emptyList() else tiles.wanted(viewport, b.scale)
        wanted = list
        wantedSet = list.toHashSet()
        tiles.touch(list)
        wake.trySend(Unit)
    }

    private var wantedSet: Set<PageTile> = emptySet()

    /**
     * Renders the queued tiles one at a time, in queue order (on screen first, nearest the
     * centre first). While see-through is on, the base gets its paper removed first, and
     * then each tile right after it's rendered, so what's on screen is finished first.
     * Runs on the main thread while the map is open.
     */
    suspend fun renderTiles() {
        for (signal in wake) {
            while (true) {
                val colors = paperColors?.takeIf { seeThrough > 0f }
                val b = base
                if (colors != null && b != null && b.keyed == null) {
                    base = b.withKeyed(withContext(Dispatchers.Default) { paperFree(b, colors) })
                    continue
                }
                val tile = wanted.firstOrNull { t -> tiles[t].let { it == null || (colors != null && it.keyed == null) } } ?: break
                val region = tiles[tile] ?: run {
                    val (w, h) = tiles.pixelSize(tile)
                    val bitmap = renderer?.render(tile.left, tile.top, tile.scale, w, h) ?: return // closed, or no PDF
                    RenderedRegion(bitmap, tile.left, tile.top, tile.scale)
                }
                val done = if (colors != null && region.keyed == null) {
                    region.withKeyed(withContext(Dispatchers.Default) { paperFree(region, colors) })
                } else {
                    region
                }
                tiles.put(tile, done, wantedSet)
                imagesVersion++
            }
        }
    }

    private fun paperFree(region: RenderedRegion, colors: Pair<Int, Int>): android.graphics.Bitmap {
        val geo = entry.geo!!
        val (paper, margin) = colors
        return removePaper(region.bitmap) { y, row ->
            if (paper == margin) return@removePaper row.fill(paper)
            // Paper where an odd number of frame crossings lie to the right, margin elsewhere:
            // one walk along the row rather than a point-in-polygon test per pixel.
            val crossings = geo.neatlineCrossings(region.top + (y + 0.5) / region.scale)
            var passed = 0
            for (x in row.indices) {
                val px = region.left + (x + 0.5) / region.scale
                while (passed < crossings.size && crossings[passed] <= px) passed++
                row[x] = if ((crossings.size - passed) % 2 == 1) paper else margin
            }
        }
    }

    /** Whether [f], on this map, can be kept with all maps: see [org.geotrailmaps.data.canShowOnAllMaps]. */
    fun canShowOnAllMaps(f: Feature) = canShowOnAllMaps(f, globalBox, entry.offMap)

    /** Keeps [f], just drawn on this map, with it, and makes sure it shows. */
    fun addDrawn(f: Feature) { changeLocal { it.withAddedHere(f) } }

    /**
     * An off-map area grows from its own features (see [growArea]), so before one far away goes to
     * all maps, the area is grown to take it in. False if that couldn't be saved.
     */
    private fun makeRoom(f: Feature) = isNear(f) || growTo(f.points)

    /** Saves changes made to [feature], wherever it's kept by now. */
    fun edit(feature: Feature) {
        if (isGlobalFeature(feature.id)) changedHere += feature.id
        changeFeatures(setOf(feature.id)) { it.withEdited(feature) }
    }

    fun delete(id: String) {
        LiveChecks.featuresDeleted(listOf(id))
        changeFeatures(setOf(id)) { it.removeFeature(id) }
    }

    /** Changes features [ids] where they're kept: in both places, for one that's moving between them (see [moveFeature]). */
    private fun changeFeatures(ids: Set<String>, change: (MapFeatures) -> MapFeatures) {
        for ((map, data) in listOf(entry.id to local) + neighbours.map { it.map.id to it.data }) {
            if (data.features.any { it.id in ids }) changeMap(map, change = change)
        }
        if (library.global.value.features.any { it.id in ids }) changeGlobal(change = change)
    }

    private inner class MapStore(private val map: String) : FeatureStore {
        // The library's copy: a move can finish after this map is closed, and opened again.
        override val data get() = library.loadFeatures(map)
        override fun change(notify: Boolean, change: (MapFeatures) -> MapFeatures) = changeMap(map, notify, change)
    }
    private val everywhere = object : FeatureStore {
        override val data get() = library.global.value
        override fun change(notify: Boolean, change: (MapFeatures) -> MapFeatures) = changeGlobal(notify, change)
    }
    /**
     * Moves drawn feature [id], from whichever map it's kept with, to all maps, or from there to [map]
     * (see [moveFeature]). One that was drawn here still is, so the layer it goes to is shown, unless
     * it's going [back] to where it was. False if it didn't move.
     */
    suspend fun keepFeatureWith(id: String, map: String?, back: Boolean): Boolean = withContext(NonCancellable) {
        featureMoves.withLock {
            if ((map == null) == isGlobalFeature(id)) return@withLock true
            val f = features.find { it.id == id } ?: return@withLock false
            val shown = shownFeatures.any { it.id == id }
            if (map == null) {
                if (!canShowOnAllMaps(f) || !makeRoom(f)) return@withLock false
                changedHere += id
                if (!moveFeature(id, MapStore(nearbyMapOf(f.layerId) ?: entry.id), everywhere) { withDrawnGlobal(it, MapStyle.pointColor.toArgb()) }) return@withLock false
            } else if (!moveFeature(id, everywhere, MapStore(map)) { withDrawnHere(it) }) {
                return@withLock false
            }
            if (shown && !back) features.find { it.id == id }?.let { revealLayer(it.layerId) }
            LiveChecks.featuresMoved(setOf(id), map)
            true
        }
    }

    /** Adds an imported layer and its features, to this map or to [allMaps]. */
    fun addLayer(imported: MapFeatures, allMaps: Boolean) {
        val add = { d: MapFeatures -> d.copy(layers = d.layers + imported.layers, features = d.features + imported.features) }
        if (allMaps) changeGlobal(change = add) else changeLocal(change = add)
    }

    fun renameLayer(id: String, name: String) {
        changeLayer(id) { stored -> withLayer(stored) { it.copy(name = name) } }
    }

    /** On this map only, wherever the layer is kept. */
    fun setLayerVisible(id: String, visible: Boolean) {
        if (layers.find { it.id == id }?.visible == visible) return
        changeLocal { it.withLayerShown(id, visible, isGlobal(id)) }
    }

    /** Whether [layer] is drawn here: it's shown, and so is the other map it's kept with, if it is. */
    fun shows(layer: FeatureLayer) = local.shows(layer)

    /** Makes sure layer [id] is drawn here. */
    fun revealLayer(id: String) {
        nearbyMapOf(id)?.takeIf { !showsNearby(it) }?.let { setNearbyShown(it, true) }
        setLayerVisible(id, true)
    }

    /**
     * Draws layer [id] here and returns what of it shows. If all its features here were hidden one
     * by one, they're shown again (everywhere, as that's kept with each), rather than nothing.
     */
    fun showLayer(id: String): List<Feature> {
        revealLayer(id)
        return features.filter { it.layerId == id }.visibleOrAll().also { setFeaturesVisible(it, true) }
    }

    fun setFeatureVisible(id: String, visible: Boolean) = updateFeature(id, { it.visible == visible }) { it.copy(visible = visible) }

    /** Shows or hides all of [toChange] at once, through each one's own flag so its checkbox agrees. */
    fun setFeaturesVisible(toChange: List<Feature>, visible: Boolean) {
        val ids = toChange.filter { it.visible != visible }.map { it.id }.toSet()
        if (ids.isEmpty()) return
        changeFeatures(ids) { it.withVisible(ids, visible) }
    }

    /** Uses the layer's lines (only those in [folders], if given) for trail distance, or stops. */
    fun setLayerTrails(id: String, trails: Boolean, folders: Set<String>?) {
        changeLayer(id) { stored -> withLayer(stored) { it.copy(trails = trails, trailGroups = folders.takeIf { trails }) } }
    }

    /** Uses line [id] for trail distance by itself, or stops. */
    fun setFeatureTrail(id: String, trail: Boolean) = updateFeature(id, { it.trail == trail }) { it.copy(trail = trail) }

    private fun updateFeature(id: String, unchanged: (Feature) -> Boolean, update: (Feature) -> Feature) {
        if (features.find { it.id == id }?.let(unchanged) == true) return
        changeFeatures(setOf(id)) { d -> d.withFeature(id, update) }
    }

    /**
     * Moves a layer and everything in it, from this map or one near it, to the global layers, so it
     * shows on every map it reaches or comes near, or from there to this map (taking its features beyond this map with it).
     * It's removed from where it was only once it's written where it's going, so a failed write
     * (e.g. storage full; the user is told) leaves it where it was, and dying in between leaves
     * it in both (shown once, and tidied by the next move), never lost. False if it didn't move.
     * It stays shown or hidden as it was here and on its own map. [shownElsewhere]: whether a layer
     * going to the global ones starts shown on the other maps, or hidden as an imported file does.
     */
    suspend fun setLayerGlobal(id: String, toGlobal: Boolean, shownElsewhere: Boolean = false): Boolean {
        // One move of a layer at a time: a second, the other way, would delete both copies.
        if (!movingLayers.add(storedLayerId(id))) return false
        try {
            // To the end, even if the map is closed meanwhile.
            return withContext(NonCancellable) { moveLayerHere(id, toGlobal, shownElsewhere) }
        } finally {
            movingLayers.remove(storedLayerId(id))
        }
    }

    private suspend fun moveLayerHere(id: String, toGlobal: Boolean, shownElsewhere: Boolean): Boolean {
        if (toGlobal == isGlobal(id)) return true
        // Global layers and this map's own have the same id here as where they're kept.
        val stored = storedLayerId(id)
        val owner = nearbyMapOf(id) ?: entry.id
        val shownHere = layers.find { it.id == id }?.let(::shows) ?: return false
        val listedHere = features.filter { it.layerId == id }.map { it.id }
        val map = MapStore(owner)
        val from = (if (toGlobal) map else everywhere).data
        val layer = from.layers.find { it.id == stored } ?: return false
        val ids = from.features.filter { it.layerId == stored }.map { it.id }.toSet()
        if (toGlobal) {
            changedHere += listedHere // first, so its far parts don't vanish from this map meanwhile
            // It stays as it was on both this map and its own.
            if (!moveLayer(stored, map, everywhere, visible = shownElsewhere, left = { withShown(stored, layer.visible) })) return false
            if (owner != entry.id) changeLocal { it.withShown(stored, shownHere) }
        } else {
            val moved = moveLayer(
                stored, everywhere, map, visible = shownHere,
                added = { copy(shownHere = this.shownHere - stored) }, undone = { withShown(stored, shownHere) },
            )
            if (!moved) return false
        }
        LiveChecks.featuresMoved(ids, if (toGlobal) null else entry.id)
        return true
    }

    /** The lines used for trail distance, those of maps near this one included. */
    val trailFeatures by derivedStateOf { local.trailsOf(layers, features) }
    /** Whether [trailLines] has all of them: none are still to come, or left out for want of memory. */
    val trailsWhole get() = nearbyReady && unread.isEmpty() && !nearbyTrailsLeftOut
    /** Those the network is built from (see [joinedMaps]); a new value only when they change. */
    val trailLines by derivedStateOf { trailsKeptWith(trailFeatures, joinedMaps.orEmpty()).flatMap { it.segments } }

    /**
     * The layer of trails drawn in the app, or of lines picked from the map: created hidden the
     * first time (they'd clutter the map, and the PDF already shows picked lines), and used
     * for trail distance whenever trails are added to it, including from [folders] if only
     * some of its folders were chosen before.
     */
    private fun MapFeatures.withTrailLayer(kind: LayerKind, folders: Set<String>): Pair<MapFeatures, FeatureLayer> {
        layers.find { it.kind == kind }?.let { l ->
            val updated = l.copy(trails = true, trailGroups = l.trailGroups?.plus(folders))
            return withLayer(l.id) { updated } to updated
        }
        val name = if (kind == LayerKind.DRAWN_TRAILS) "My trails" else "From the map"
        val layer = FeatureLayer(name = name, color = MapStyle.trailLine.toArgb(), kind = kind, visible = false, trails = true)
        return copy(layers = listOf(layer) + layers) to layer
    }

    /** Saves a trail drawn in the app (kept with this map, like all trail layers). */
    fun addTrail(points: List<LatLon>) {
        changeLocal { d ->
            val (data, layer) = d.withTrailLayer(LayerKind.DRAWN_TRAILS, setOf("")) // not in a folder
            val n = data.features.count { it.layerId == layer.id } + 1
            data.copy(features = data.features + Feature(type = FeatureType.LINE, name = "Trail $n", points = points, color = layer.color, layerId = layer.id))
        }
    }

    /** Adds lines picked from the PDF as trails, each in a folder naming how it's drawn. */
    fun addMapLines(picked: List<MapLines.Line>) {
        val geo = entry.geo ?: return
        if (picked.isEmpty()) return
        changeLocal { d ->
            val (data, layer) = d.withTrailLayer(LayerKind.MAP_LINES, picked.map { MapLines.describe(it.style) }.toSet())
            var n = data.features.count { it.layerId == layer.id }
            data.copy(
                features = data.features + picked.map { line ->
                    Feature(
                        type = FeatureType.LINE,
                        name = "Map line ${++n}",
                        points = line.points.map(geo::toLatLon),
                        color = line.style.rgb or 0xFF000000.toInt(),
                        layerId = layer.id,
                        group = MapLines.describe(line.style),
                    )
                },
            )
        }
    }

    /** The lines already picked from the map: page positions of their ends, and their sizes. */
    val pickedLineEnds by derivedStateOf {
        val geo = entry.geo
        val layer = local.layers.find { it.kind == LayerKind.MAP_LINES }
        if (geo == null || layer == null) emptyList()
        else features.filter { it.layerId == layer.id && it.points.isNotEmpty() }
            .map { f -> Triple(geo.toPage(f.points.first()), geo.toPage(f.points.last()), f.points.size) }
    }

    /** Text printed on the map (not in its margins) containing [query]; none if it can't be searched. */
    suspend fun findLabels(query: String): List<MapLabel> {
        val geo = entry.geo ?: return emptyList()
        return renderer?.findText(query).orEmpty()
            .mapNotNull { l -> l.places.filter(geo::contains).ifEmpty { null }?.let { l.copy(places = it) } }
            .take(50)
    }

    private var mapLines: MapLines? = null

    /** The lines in the PDF that can be picked as trails, read the first time they're needed. */
    suspend fun mapLines(): MapLines {
        mapLines?.let { return it }
        val geo = entry.geo?.takeIf { renderer != null } ?: return MapLines(emptyList()) { false }
        return withContext(Dispatchers.IO) {
            val all = runCatching { PdfLayerLines.readAll(PdfFile.open(library.pdfFile(entry.id))) }.getOrDefault(emptyList())
            MapLines(all, geo::contains)
        }.also { mapLines = it }
    }

    // Kept by the library, so it outlives this session.
    private val trailCache = library.trailCache(entry.id)

    /**
     * The trails, joined: lines in the PDF's own trail, path or road layers, plus
     * [trailLines] and any [extra] (trails drawn but not saved yet). Built in the background,
     * and again only when [trailLines] change (always, with extras). Waits a moment for nearby
     * maps' trails (see [joinedMaps]).
     */
    suspend fun trailNetwork(extra: List<List<LatLon>> = emptyList()): TrailNetwork {
        snapshotFlow { joinedMaps }.first { it != null }
        if (extra.isNotEmpty()) {
            val pdf = trailCache.lock.withLock { pdfTrails() }
            val imported = linesThatFit(pdf)
            return withContext(Dispatchers.Default) { TrailNetwork(pdf + imported + extra) }
        }
        return trailCache.lock.withLock {
            trailCache.network?.takeIf { it.first == trailLines }?.let { return@withLock it.second }
            val pdf = pdfTrails()
            val imported = linesThatFit(pdf)
            withContext(Dispatchers.Default) { TrailNetwork(pdf + imported) }.also { trailCache.network = imported to it; library.networkBuilt(entry.id) }
        }
    }

    /** [trailLines], without nearby maps' from now on if there isn't the memory to join them too. */
    private suspend fun linesThatFit(pdf: List<List<LatLon>>): List<List<LatLon>> {
        val lines = trailLines
        if (trailsKeptWith(trailFeatures, joinedMaps.orEmpty()).all { nearbyMapOf(it.layerId) == null }) return lines
        val points = (pdf + lines).sumOf { it.size.toLong() }
        if (withContext(Dispatchers.Default) { library.hasRoom(points * JOINING_BYTES) }) return lines
        joinedMaps = emptySet()
        nearbyTrailsLeftOut = true
        return trailLines
    }

    /** Only with [trailCache]'s lock held. */
    private suspend fun pdfTrails(): List<List<LatLon>> =
        trailCache.pdfTrails ?: withContext(Dispatchers.IO) { readPdfTrails() }.also { trailCache.pdfTrails = it }

    private fun readPdfTrails(): List<List<LatLon>> {
        val geo = entry.geo?.takeIf { renderer != null } ?: return emptyList()
        return runCatching { PdfLayerLines.read(PdfFile.open(library.pdfFile(entry.id)), Trails::looksLikeTrails) }.getOrDefault(emptyList())
            .filter { line -> line.any(geo::contains) } // not a legend's sample line
            .map { line -> line.map(geo::toLatLon) }
    }

    /** Makes sure [f] can be seen: unhides it and its layer. */
    fun reveal(f: Feature) {
        revealLayer(f.layerId)
        setFeatureVisible(f.id, true)
    }

    /** Visible features in visible layers: what's drawn and tappable. */
    val shownFeatures: List<Feature> by derivedStateOf { local.shownOf(layers, features) }

    /** Everything in layer [id] where it's kept: a global one, or another map's, can have more than show on this map. */
    private fun inLayer(id: String) = (if (isGlobal(id)) library.global.value else library.loadFeatures(nearbyMapOf(id) ?: entry.id))
        .features.filter { it.layerId == storedLayerId(id) }

    /** How many features layer [id] has in all. */
    fun layerSize(id: String) = inLayer(id).size

    /** Removes a layer together with everything imported in it, wherever it's kept. */
    fun deleteLayer(id: String) {
        LiveChecks.featuresDeleted(inLayer(id).map { it.id })
        changeLayer(id) { removeLayer(it) }
    }

    override fun close() {
        renderer?.close()
        tiles.clear()
    }
}

/**
 * How far past a map the view can go: the map's georeferencing is fitted to it, and at
 * continent scale it stops making sense.
 */
private const val FREE_REACH_METERS = 1_500_000.0
/** How long routes wait for the trails of maps near the open one: then they use those that are in, and the rest later. */
private const val NEARBY_WAIT_MS = 3_000L

/** One move at a time, each to the end: a second waits for it, even from the next map opened. */
private val featureMoves = Mutex()
/** The layers being moved, by their id where they're kept: any map's, as for [featureMoves]. */
private val movingLayers = mutableSetOf<String>()

/** Every map zooms in at least this far: some 20 m across a phone's screen. */
private const val CLOSEST_METERS_PER_PIXEL = 0.02

/** The points so far of the track being recorded into the stored track [id]. */
data class LiveTrack(val id: String, val points: List<org.geotrailmaps.geo.LatLon>, val track: org.geotrailmaps.data.TrackData)
