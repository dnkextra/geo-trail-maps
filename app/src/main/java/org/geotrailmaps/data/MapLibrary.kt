package org.geotrailmaps.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.geotrailmaps.geo.GeoPdfParser
import org.geotrailmaps.geo.GeoReference
import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.geo.PagePoint
import org.geotrailmaps.geo.TrailNetwork
import org.geotrailmaps.render.PdfPageRenderer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.lang.ref.Reference
import java.lang.ref.SoftReference
import java.lang.ref.WeakReference
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** An imported map. Page size is in PDF points as PdfRenderer reports it. */
data class MapEntry(
    val id: String,
    val name: String,
    val importedAt: Long,
    val fileSize: Long,
    val pageWidth: Int,
    val pageHeight: Int,
    val geo: GeoReference?,
    /** Folder in My Maps; null = not in a folder. */
    val folder: String? = null,
    /**
     * How much the background map shows through the PDF's paper colour, 0..1: 0 is the
     * plain PDF, 1 makes the paper fully transparent. Lines and labels stay opaque.
     */
    val seeThrough: Float = 0f,
    /**
     * The background map chosen for this map: a [org.geotrailmaps.render.BasemapSource] name, or
     * [NO_BASEMAP]; null until one is chosen (the default from Settings is used).
     */
    val basemap: String? = null,
    /** Moved to the Archived section at the bottom of My Maps, out of the way. */
    val archived: Boolean = false,
    /** Pages in the PDF; only the first is shown. */
    val pageCount: Int = 1,
    /**
     * An off-map area: no PDF, just the background map, around where it was made. Its
     * "page" is a frame [OFF_MAP_SIZE] points square at [OFF_MAP_METERS_PER_POINT], centred
     * there; its Map area (the neatline) starts small and grows to take in what's added.
     */
    val offMap: Boolean = false,
    /** Its PDF is missing (restored from Android's backup, which leaves them out) until put back with [MapLibrary.reattach]. */
    val fileMissing: Boolean = false,
    /** Its PDF was deleted but its features kept ([MapLibrary.removeMapFile]): [fileMissing] on purpose. It can still be put back. */
    val fileRemoved: Boolean = false,
) {
    val hasMapFile: Boolean get() = !offMap && !fileMissing

    /**
     * With what its files say about it, at startup. With a [thumbnail], the [pdf] of a map whose
     * file was removed is one the app was killed before deleting: it's still removed. Without one,
     * an older version put it back, not knowing it had been removed.
     */
    fun withFiles(pdf: Boolean, thumbnail: Boolean): MapEntry {
        val removed = fileRemoved && (!pdf || thumbnail)
        return copy(fileMissing = !offMap && (removed || !pdf), fileRemoved = removed)
    }
}

const val NO_BASEMAP = "NONE"

/**
 * Side of an off-map area's frame, in points. Only the georeferencing is fitted to it: the
 * view and the area itself can go well past it.
 */
const val OFF_MAP_SIZE = 4000
/** Ground size of a point on an off-map area's frame: 5 m, so the frame is 20 km across. */
const val OFF_MAP_METERS_PER_POINT = 5.0
/** A new off-map area reaches this far each way from where it was made. */
const val OFF_MAP_START_METERS = 500.0
/** An off-map area grows to keep what's added at least this far inside its edge. */
const val OFF_MAP_MARGIN_METERS = 200.0

/**
 * The rectangle on an off-map area's page around [points] (page points), reaching [margin]
 * points past them, clockwise from the north-west: its neatline. Drawn on the page, where the
 * neatline lives, so growing it never leaves out what it held.
 */
fun areaOutline(points: List<PagePoint>, margin: Double): List<PagePoint> {
    val left = points.minOf { it.x } - margin
    val top = points.minOf { it.y } - margin
    val right = points.maxOf { it.x } + margin
    val bottom = points.maxOf { it.y } + margin
    return listOf(PagePoint(left, top), PagePoint(right, top), PagePoint(right, bottom), PagePoint(left, bottom))
}

/**
 * Off-map area [geo]'s neatline grown to take in [points] with [OFF_MAP_MARGIN_METERS] around
 * them (it never shrinks); null if it already does.
 */
fun grownOutline(geo: GeoReference, points: List<LatLon>): List<PagePoint>? {
    val margin = OFF_MAP_MARGIN_METERS / OFF_MAP_METERS_PER_POINT
    val wanted = points.map(geo::toPage).flatMap { p -> listOf(PagePoint(p.x - margin, p.y - margin), PagePoint(p.x + margin, p.y + margin)) }
    if (wanted.all(geo::contains)) return null
    // Points on its edge aren't inside it, so it may already be this.
    return areaOutline(geo.neatline + wanted, 0.0).takeIf { it != geo.neatline }
}

/**
 * A new, unsaved off-map area centred on [center] (see [MapEntry.offMap]): shown with only
 * the background map. It's kept in the library once [MapLibrary.saveOffMap] saves it.
 */
fun offMapEntry(center: LatLon, name: String = "Off-map area"): MapEntry {
    val half = OFF_MAP_SIZE / 2.0
    val reach = half * OFF_MAP_METERS_PER_POINT
    // North-up and square on the ground: each corner is reach north or south, then east or west.
    fun corner(north: Boolean, east: Boolean, x: Double, y: Double): Pair<LatLon, PagePoint> {
        val ns = Geodesy.destination(center, if (north) 0.0 else 180.0, reach)
        return Geodesy.destination(ns, if (east) 90.0 else 270.0, reach) to PagePoint(x, y)
    }
    val s = OFF_MAP_SIZE.toDouble()
    val corners = listOf(corner(true, false, 0.0, 0.0), corner(true, true, s, 0.0), corner(false, true, s, s), corner(false, false, 0.0, s))
    // The middle too, so the centre is exact.
    val cps = corners + (center to PagePoint(half, half))
    val frame = GeoReference(cps, corners.map { it.second }, null)
    return MapEntry(
        id = UUID.randomUUID().toString(),
        name = name,
        importedAt = System.currentTimeMillis(),
        fileSize = 0,
        pageWidth = OFF_MAP_SIZE,
        pageHeight = OFF_MAP_SIZE,
        geo = frame.withNeatline(areaOutline(listOf(PagePoint(half, half)), OFF_MAP_START_METERS / OFF_MAP_METERS_PER_POINT)),
        offMap = true,
    )
}

/** The name an off-map area is saved with, e.g. "Off-map area, 3 Dec 2026"; renamed in My Maps like any map. */
fun offMapName(date: Date, taken: Collection<String>): String {
    val base = "Off-map area, " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(date)
    return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { it !in taken }
}

/** [name], or "[name] 2", "[name] 3"... if [taken] has it as a file name ([fileKey]): see [FolderBackup]. */
fun uniqueName(name: String, taken: Collection<String>): String {
    val keys = taken.mapTo(HashSet(), ::fileKey)
    return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { fileKey(it) !in keys }
}

class ImportException(message: String) : Exception(message)

/** Larger than any real map, and PDFs over 2 GB can't be memory-mapped for reading anyway. */
internal const val MAX_PDF_BYTES = 1L shl 30
/** Longer side of the stored page preview, in pixels: quick to read, sharp enough for a moment. */
private const val PREVIEW_SIZE = 1024
/** How many maps' trail networks are kept at a time. */
private const val MAX_NETWORKS = 3

/**
 * Copies a PDF from [input] to [out], checking it looks like a PDF before copying the rest and
 * stopping after [maxBytes] (a provider can report any size, or stream forever).
 */
internal fun copyPdf(input: InputStream, out: OutputStream, displayName: String, maxBytes: Long = MAX_PDF_BYTES) {
    val head = input.readNBytes(1024)
    if (!String(head, Charsets.ISO_8859_1).contains("%PDF")) {
        throw ImportException("\"$displayName\" isn't a PDF. Only geospatial PDF maps are supported.")
    }
    out.write(head)
    var copied = head.size.toLong()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return
        copied += n
        if (copied > maxBytes) throw ImportException("\"$displayName\" is too large to import.")
        out.write(buffer, 0, n)
    }
}

/**
 * Stores imported maps in app storage, one folder per map:
 * maps/<id>/map.pdf, meta.json, thumb.png, features.json
 * and the global layers, shown on every map they reach or come near, in global-features.json.
 */
class MapLibrary(private val context: Context) {
    private val root = File(context.filesDir, "maps").apply { mkdirs() }

    private val _maps = MutableStateFlow(loadAll())
    val maps: StateFlow<List<MapEntry>> = _maps

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Messages for the user: something couldn't be saved or read, or an import note. */
    val messages: SharedFlow<String> = _messages

    fun get(id: String): MapEntry? = _maps.value.find { it.id == id }
    fun pdfFile(id: String) = File(File(root, id), "map.pdf")
    /** Opens the map's PDF for rendering; blocks, so not on the main thread. */
    fun pdfRenderer(id: String) = PdfPageRenderer(context, pdfFile(id))
    fun thumbnailFile(id: String) = File(File(root, id), "thumb.png")
    private fun previewFile(id: String) = File(File(root, id), "preview.webp")

    /**
     * A small image of the whole page, shown while the map opens until the page is rendered;
     * null until [savePreview] has made one. Blocks, so not on the main thread.
     */
    fun loadPreview(id: String): Bitmap? = previewFile(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    /**
     * Keeps a reduced copy of [page], the whole page as rendered, for [loadPreview], unless
     * the map has one (its PDF never changes). Failing only means there's no preview.
     */
    suspend fun savePreview(id: String, page: Bitmap) = withContext(Dispatchers.IO) {
        val file = previewFile(id)
        if (file.exists()) return@withContext
        // Written under another name first, so a half-written file is never taken for the preview.
        val partial = File(file.parentFile, "preview.partial")
        runCatching {
            val k = min(1f, PREVIEW_SIZE.toFloat() / max(page.width, page.height))
            val small = Bitmap.createScaledBitmap(page, (page.width * k).roundToInt().coerceAtLeast(1), (page.height * k).roundToInt().coerceAtLeast(1), true)
            val written = partial.outputStream().use { small.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, it) }
            if (!written || !partial.renameTo(file)) partial.delete()
        }.onFailure { partial.delete() }
    }

    private fun metaFile(id: String) = File(File(root, id), "meta.json")
    private fun featuresFile(id: String) = File(File(root, id), "features.json")

    suspend fun import(uri: Uri): MapEntry = withContext(Dispatchers.IO) {
        val displayName = context.displayName(uri) ?: "Map"
        val lower = displayName.lowercase()
        if (lower.endsWith(".avenzamap")) {
            throw ImportException(
                "\"$displayName\" is in Avenza's proprietary format, which other apps can't read. " +
                    "Ask the sender for a geospatial PDF of the map.",
            )
        }
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        try {
            val pdf = pdfFile(id)
            val input = context.contentResolver.openInputStream(uri) ?: throw ImportException("Couldn't open the file")
            input.use { inp -> pdf.outputStream().use { copyPdf(inp, it, displayName) } }
            val info = runCatching { GeoPdfParser.parse(pdf) }.getOrNull()
            val geo = info?.geo
            val (w, h) = try {
                pdfRenderer(id).use { r ->
                    thumbnailFile(id).outputStream().use { r.renderThumbnail(256).compress(Bitmap.CompressFormat.PNG, 90, it) }
                    r.width to r.height
                }
            } catch (e: Exception) {
                throw ImportException("Couldn't open \"$displayName\". It may be damaged or password protected.")
            }
            val entry = MapEntry(
                id = id,
                name = uniqueName(displayName.removeSuffix(".pdf").removeSuffix(".PDF"), _maps.value.map { it.name }),
                importedAt = System.currentTimeMillis(),
                fileSize = pdf.length(),
                pageWidth = w,
                pageHeight = h,
                geo = geo,
                pageCount = info?.pageCount?.coerceAtLeast(1) ?: 1,
            )
            writeMeta(entry)
            _maps.update { (it + entry).sortedBy { m -> m.name.lowercase() } }
            importNotes(entry)?.let { _messages.tryEmit(it) }
            entry
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Puts back map [id]'s missing PDF from [uri]; throws [ImportException] unless it opens with the same page size. */
    suspend fun reattach(id: String, uri: Uri) = withContext(Dispatchers.IO) {
        val entry = get(id) ?: throw ImportException("That map was deleted.")
        val name = context.displayName(uri) ?: "The file"
        val tmp = File(pdfFile(id).path + ".tmp")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw ImportException("Couldn't open the file")
            input.use { inp -> tmp.outputStream().use { copyPdf(inp, it, name) } }
            val (size, thumbnail) = runCatching { PdfPageRenderer(context, tmp).use { (it.width to it.height) to it.renderThumbnail(256) } }.getOrNull()
                ?: throw ImportException("Couldn't open \"$name\". It may be damaged or password protected.")
            if (size != entry.pageWidth to entry.pageHeight) throw ImportException("\"$name\" isn't this map: its page is a different size.")
            if (!tmp.renameTo(pdfFile(id))) throw ImportException("Couldn't save the map file. Storage may be full.")
            // It was removed on purpose: no longer. Before its thumbnail, which would make this a file still to delete (see [MapEntry.withFiles]).
            if (entry.fileRemoved && !update(id) { it.copy(fileRemoved = false) }) {
                pdfFile(id).delete()
                throw ImportException("Couldn't save the map file. Storage may be full.")
            }
            if (!thumbnailFile(id).exists()) runCatching { thumbnailFile(id).outputStream().use { thumbnail.compress(Bitmap.CompressFormat.PNG, 90, it) } }
        } catch (e: Exception) { // providers fail in many ways
            throw e as? ImportException ?: ImportException("Couldn't copy the map file.")
        } finally {
            tmp.delete()
        }
        trailCaches.remove(id)
        _maps.update { list -> list.map { if (it.id == id) it.copy(fileMissing = false) else it } }
    }

    /** What a successful import doesn't show: pages left out, or a datum whose shift isn't applied. */
    private fun importNotes(e: MapEntry): String? = listOfNotNull(
        if (e.pageCount > 1) "\"${e.name}\" has ${e.pageCount} pages; only the first is shown." else null,
        if (e.geo?.oldDatum == true) "\"${e.name}\" uses an older datum (${e.geo.crsName}). Positions on it may be off by tens to hundreds of metres." else null,
    ).joinToString(" ").ifEmpty { null }

    /** Writes the map's PDF, exactly as it was imported, to [uri]; false if that failed. */
    suspend fun exportPdf(id: String, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val ok = try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { o -> pdfFile(id).inputStream().use { it.copyTo(o) } } != null
        } catch (e: Exception) {
            // Providers fail in many ways (IO, permissions, bad state); all mean it wasn't saved.
            false
        }
        // The save dialog already made the file: don't leave it empty or cut short.
        if (!ok) runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
        ok
    }

    /**
     * Keeps the off-map area [entry] (made by [offMapEntry], not saved yet) in the library,
     * named for today (see [offMapName]), so what's added to it has a place to live and it
     * can be opened again from My Maps. Returns the name, or null (and the user is told) if it
     * couldn't be written. Saving one already saved just returns its name.
     */
    fun saveOffMap(entry: MapEntry): String? {
        get(entry.id)?.let { return it.name }
        val now = System.currentTimeMillis()
        val named = entry.copy(name = offMapName(Date(now), _maps.value.map { it.name }.toSet()), importedAt = now)
        val dir = File(root, named.id)
        try {
            dir.mkdirs()
            writeMeta(named)
        } catch (e: IOException) {
            dir.deleteRecursively()
            _messages.tryEmit("Couldn't save this area. Storage may be full.")
            return null
        }
        _maps.update { (it + named).sortedBy { m -> m.name.lowercase() } }
        // Anything kept before it was saved (e.g. a layer hidden here) is written now, with it.
        _features.value[named.id]?.let { saveFeatures(named.id, it) }
        return named.name
    }

    /**
     * Grows off-map area [id] to take in [points] (see [grownOutline]). Main thread only. False
     * if it couldn't be saved, or it's not a saved off-map area.
     */
    fun growOffMap(id: String, points: List<LatLon>): Boolean {
        val geo = get(id)?.takeIf { it.offMap }?.geo ?: return false
        val outline = grownOutline(geo, points) ?: return true
        return update(id) { it.copy(geo = geo.withNeatline(outline)) }
    }

    fun setFolder(id: String, folder: String?) = update(id) { it.copy(folder = folder?.trim()?.ifEmpty { null }) }

    fun setArchived(id: String, archived: Boolean) = update(id) { it.copy(archived = archived) }

    fun setBasemap(id: String, value: String) = update(id) { it.copy(basemap = value) }

    fun setSeeThrough(id: String, value: Float) = update(id) { it.copy(seeThrough = value) }

    fun rename(id: String, name: String) = update(id) { e ->
        e.copy(name = uniqueName(name, _maps.value.filter { it.id != id }.map { it.name }).also { if (it != name) toldTaken(name, it) })
    }

    private fun toldTaken(typed: String, given: String) = _messages.tryEmit("\"$typed\" is already used, so it's named \"$given\".")

    /** Saves a change to a map's details; if that fails, nothing changes, the user is told, and it returns false. */
    private fun update(id: String, change: (MapEntry) -> MapEntry): Boolean {
        val entry = get(id)?.let(change) ?: return false
        try {
            writeMeta(entry)
        } catch (e: IOException) {
            _messages.tryEmit("Couldn't save the change. Storage may be full.")
            return false
        }
        _maps.update { list -> list.map { if (it.id == id) entry else it }.sortedBy { it.name.lowercase() } }
        return true
    }

    /**
     * Whether feature [id] is in the global layers or on any map; maps not opened since the app
     * started are checked in their files. Reads storage, so call it off the main thread. True
     * when unsure (a file that can't be read), so nothing is cleaned up by mistake.
     */
    fun isStored(id: String): Boolean {
        if (_global.value.features.any { it.id == id }) return true
        return _maps.value.any { m ->
            loaded(m.id)?.features?.any { it.id == id }
                ?: featuresFile(m.id).takeIf { it.exists() }?.let { f -> runCatching { f.readUnzippedText().contains("\"$id\"") }.getOrDefault(true) }
                ?: false
        }
    }

    /**
     * Deletes map [id]'s PDF and pictures but keeps the map in the library without them, with its
     * features. They're only deleted once that's saved; false (and the user is told) if it couldn't be.
     */
    fun removeMapFile(id: String): Boolean {
        if (!update(id) { it.copy(fileMissing = true, fileRemoved = true) }) return false
        deleteMapFile(id)
        trailCaches.remove(id)
        return true
    }

    /** The PDF first: until it's gone, the thumbnail says it's still to be deleted (see [MapEntry.withFiles]). */
    private fun deleteMapFile(id: String) {
        if (!pdfFile(id).delete() && pdfFile(id).exists()) return
        previewFile(id).delete()
        thumbnailFile(id).delete()
    }

    fun delete(id: String) {
        File(root, id).deleteRecursively()
        _features.update { it - id }
        clean.remove(id)
        featuresVersion.incrementAndGet()
        nameCounts.remove(id)
        trailCaches.remove(id)
        _maps.update { list -> list.filter { it.id != id } }
        FolderBackup.soon()
    }

    /** What trail distance needs from a map, slow to work out, kept while the app runs (see [trailCache]). */
    class TrailCache {
        /** Held while [pdfTrails] or [network] is read or built, so it's only built once. */
        val lock = Mutex()
        /** Lines in the PDF's own trail, path or road layers: they never change. */
        var pdfTrails: List<List<LatLon>>? = null
        /** The network, and the trails besides [pdfTrails] it was built from. */
        var network: Pair<List<List<LatLon>>, TrailNetwork>? = null
    }

    private val trailCaches = ConcurrentHashMap<String, TrailCache>()

    /** Map [id]'s trail cache, so reopening a map doesn't read and join its trails again. */
    fun trailCache(id: String): TrailCache = trailCaches.getOrPut(id) { TrailCache() }

    private val networks = ArrayDeque<String>()

    /** Map [id]'s network was built: only the last few are kept, as each can hold the trails of all the maps near it. */
    fun networkBuilt(id: String) = synchronized(networks) {
        networks.remove(id)
        networks.addLast(id)
        while (networks.size > MAX_NETWORKS) trailCaches[networks.removeFirst()]?.network = null
    }

    // Features are kept in memory once a map is opened or changed, so a reopened map never sees a
    // stale file while a write is still queued. Writes run in order on one thread.
    private val _features = MutableStateFlow<Map<String, MapFeatures>>(emptyMap())
    /** The features of maps opened or changed since the app started, by map id: always the latest. */
    val features: StateFlow<Map<String, MapFeatures>> = _features

    /**
     * Those of maps only read to show on others near them, just as in their files. Let go of when
     * memory is short, once no open map shows them; changing or opening one keeps it in [_features].
     */
    private val clean = ConcurrentHashMap<String, Reference<MapFeatures>>()
    private fun loaded(id: String): MapFeatures? = _features.value[id] ?: clean[id]?.get()

    /**
     * Whether [bytes] more fit in memory (see [fitsInMemory]), once what's only kept to save time is
     * let go of: other maps' features no open map shows, and trail networks. Off the main thread.
     */
    fun hasRoom(bytes: Long): Boolean {
        val runtime = Runtime.getRuntime()
        fun fits() = fitsInMemory(bytes, used = runtime.totalMemory() - runtime.freeMemory(), max = runtime.maxMemory())
        if (fits()) return true
        clean.replaceAll { _, ref -> WeakReference(ref.get()) }
        synchronized(networks) {
            for (id in networks) trailCaches[id]?.network = null
            networks.clear()
        }
        // What's in use counts what nothing refers to any more, until it's collected.
        runtime.gc()
        return fits()
    }

    /** Held while a map's file is read, so it's only read once at a time: a damaged one is moved aside, and mustn't be taken for what's saved after. */
    private val reading = ConcurrentHashMap<String, Any>()
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /** Each map's feature names, counted (see [featureNames]); dropped when its features change. */
    private val nameCounts = ConcurrentHashMap<String, Map<String, Int>>()
    /** Bumped whenever a map's features change, so counts made from what it had before aren't kept. */
    private val featuresVersion = AtomicLong()

    /**
     * How many features have each name, on every map and in the global layers, to suggest as
     * names. Maps that aren't open are read once (only their names are kept), then kept count of.
     */
    suspend fun featureNames(): Map<String, Int> = withContext(Dispatchers.IO) {
        val total = HashMap<String, Int>()
        fun add(counts: Map<String, Int>) = counts.forEach { (k, v) -> total.merge(k, v, Int::plus) }
        for (m in _maps.value) {
            ensureActive()
            nameCounts[m.id]?.let { add(it); continue }
            val version = featuresVersion.get()
            val names = loaded(m.id)?.features?.map { it.name } ?: readNames(featuresFile(m.id))
            val counts = PointNames.count(names.orEmpty().asSequence())
            add(counts)
            // Not kept if the file couldn't be read (tried again next time), or the map changed meanwhile.
            if (names != null && featuresVersion.get() == version) {
                nameCounts.putIfAbsent(m.id, counts)
                // A change between that check and the put: drop what may be out of date.
                if (featuresVersion.get() != version) nameCounts.remove(m.id, counts)
            }
        }
        add(PointNames.count(_global.value.features.asSequence().map { it.name }))
        total
    }

    /**
     * The feature names in a map's file, without reading the rest (a track's points can be
     * large). Only reads: one that can't be parsed is left for the map to deal with when opened.
     * Null if it couldn't be read; empty if there's no file.
     */
    private fun readNames(file: File): List<String>? {
        if (!file.exists()) return emptyList()
        return try {
            val list = JSONObject(file.readUnzippedText()).getJSONArray("features")
            List(list.length()) { list.getJSONObject(it).optString("name") }
        } catch (e: Exception) {
            null
        }
    }

    /** How many features are kept with map [id]; null if they can't be read. Off the main thread. */
    fun countFeatures(id: String): Int? = loaded(id)?.features?.size ?: readNames(featuresFile(id))?.size

    /** Whether features kept with map [id] couldn't be read and were kept aside (see [readFeatures]): deleting it deletes those too. */
    fun hasSetAside(id: String): Boolean = File(root, id).list().orEmpty().any { ".damaged-" in it }

    /** Map [id]'s features, to open or change it. Reads its file the first time, so off the main thread then. */
    fun loadFeatures(id: String): MapFeatures = _features.value[id] ?: synchronized(reading.getOrPut(id) { Any() }) {
        loaded(id)?.let { keep(id, it) }
            ?: tidied(id, readFeatures(featuresFile(id), "The features kept with \"${get(id)?.name ?: "this map"}\" couldn't be read.")).let { keep(id, it) }
    }

    /** Keeps [data] as map [id]'s, unless it has changed since it was read. */
    private fun keep(id: String, data: MapFeatures): MapFeatures {
        _features.update { if (id in it) it else it + (id to data) }
        clean.remove(id)
        return _features.value[id] ?: data
    }

    /**
     * What was [read] from map [id]'s file, ready to use, and without leftovers. Those are only
     * looked for when a map is read: nothing can have moved to or from it yet since the app started
     * (that keeps it in memory), so a copy in both places is from before, and the global one was
     * already on disk. Any later, a move could be under way.
     */
    private fun tidied(id: String, read: MapFeatures): MapFeatures {
        val data = read.withDefaultLayer()
        val tidy = data.withoutLeftovers(drawnGlobalAtStart)
        if (tidy === data) return data
        return keep(id, tidy).also {
            // Written as it is by then, not as read: it may have changed since.
            writeScope.launch { _features.value[id]?.let { if (File(root, id).exists()) writeFeatures(featuresFile(id), it) } }
        }
    }

    /** A map's features to show on another near them, null if there are none. [noRoom]: they weren't read, as there isn't the memory. */
    class NearbyRead(val data: MapFeatures?, val noRoom: Boolean = false)

    /**
     * Map [id]'s features, to show on another map near them: none if none can be within [area]. Its
     * file isn't read if it's known from before that nothing in it is. One that can't be read is left
     * as it is, for the map itself to deal with when it's opened. Reads storage, so off the main thread.
     */
    fun nearbyFeatures(id: String, area: LatLonBox): NearbyRead {
        loaded(id)?.let { return NearbyRead(it.takeIf { d -> mayReach(extentOf(d.features), area) }) }
        val file = featuresFile(id)
        // From before it's read: if it's written meanwhile, the extent isn't taken for the new file's.
        val stamp = "${file.lastModified()} ${file.length()}"
        if (!file.exists()) return NearbyRead(null)
        extents[id]?.takeIf { it.stamp == stamp }?.let { if (!mayReach(it.box, area)) return NearbyRead(null) }
        val size = runCatching { file.unzippedSize() }.getOrElse { return NearbyRead(null) }
        if (!hasRoom(size * READING_BYTES)) return NearbyRead(null, noRoom = true)
        return synchronized(reading.getOrPut(id) { Any() }) {
            loaded(id)?.let { return@synchronized NearbyRead(it) }
            val data = try {
                tidied(id, parseFeatures(file.readUnzippedText()))
            } catch (e: Exception) {
                return@synchronized NearbyRead(null)
            } catch (e: OutOfMemoryError) {
                return@synchronized NearbyRead(null, noRoom = true) // it's only an extra: better without it than closing the app
            }
            val box = extentOf(data.features)
            extents[id] = Extent(stamp, box)
            NearbyRead(data.takeIf { mayReach(box, area) }?.also { if (id !in _features.value) clean[id] = SoftReference(it) })
        }
    }

    /** Where all of a map's features are ([extentOf]), and which version of its file that's of. */
    private class Extent(val stamp: String, val box: LatLonBox?)

    // In the cache, as it can always be found again.
    private val extentsFile = File(context.cacheDir, "feature-extents.json")
    private val extents: ConcurrentHashMap<String, Extent> by lazy {
        ConcurrentHashMap<String, Extent>().apply {
            runCatching {
                val o = JSONObject(extentsFile.readText())
                for (id in o.keys()) {
                    val e = o.getJSONArray(id)
                    put(id, Extent(e.getString(0), if (e.length() == 1) null else LatLonBox(e.getDouble(1), e.getDouble(2), e.getDouble(3), e.getDouble(4))))
                }
            }
        }
    }

    /** Keeps what [nearbyFeatures] found out for the next time the app runs. Off the main thread. */
    fun saveExtents() = synchronized(extentsFile) {
        val json = JSONObject()
        for ((id, e) in extents) if (get(id) != null) json.put(id, JSONArray(listOf(e.stamp) + (e.box?.let { listOf(it.south, it.west, it.north, it.east) }.orEmpty())))
        val text = json.toString()
        runCatching { if (!extentsFile.exists() || extentsFile.readText() != text) extentsFile.writeTextAtomically(text) }
        Unit
    }

    private fun readFeatures(file: File, damagedMessage: String, report: (String) -> Unit = { _messages.tryEmit(it) }): MapFeatures {
        if (!file.exists()) return MapFeatures()
        return try {
            parseFeatures(file.readUnzippedText())
        } catch (e: Exception) { // unreadable, JSONException, or a bad enum name
            // Damaged (e.g. by a storage fault): keep it aside, so a later save can't overwrite it,
            // and carry on without it rather than not at all.
            val kept = file.renameTo(File(file.path + ".damaged-" + System.currentTimeMillis()))
            report(damagedMessage + if (kept) " The damaged data was kept in the app's storage." else "")
            MapFeatures()
        }
    }

    /**
     * Set if the global layers couldn't be read at startup: [messages] has no one listening
     * yet then, so the app shows this once it's up (see [takeStartupNotice]).
     */
    private var startupNotice: String? = null

    fun takeStartupNotice(): String? = startupNotice.also { startupNotice = null }

    private val globalFile = File(context.filesDir, "global-features.json")
    /** The global layers' tracks, each in its own file (see [writeFeatures]), as last written or read. */
    private val tracksDir = File(context.filesDir, "tracks")
    private val savedTracks = ConcurrentHashMap<String, Feature>()

    /** Track [id] from its own file; null if it can't be read, and then it's kept aside, like a damaged features file. */
    private fun readTrack(id: String): Feature? {
        val f = File(tracksDir, "$id.json")
        return runCatching { featureFromJson(JSONObject(f.readUnzippedText())).also { savedTracks[id] = it } }.getOrElse {
            val kept = f.renameTo(File(f.path + ".damaged-" + System.currentTimeMillis()))
            startupNotice = "A recorded track couldn't be read." + if (kept) " The damaged data was kept in the app's storage." else ""
            null
        }
    }
    private val _global = MutableStateFlow(
        withUniqueTrackNames(readFeatures(globalFile, "Your recorded tracks and features shown on all maps couldn't be read.") { startupNotice = it }, MapFeatures()),
    )

    /** The drawn features in the global file when the app started: none if it couldn't be read. See [loadFeatures]. */
    private val drawnGlobalAtStart: Set<String> =
        _global.value.features.filter { it.layerId == FeatureLayer.DEFAULT_GLOBAL_ID }.mapTo(HashSet()) { it.id }

    /**
     * Layers kept apart from any one map: recorded tracks, features drawn to show on all maps,
     * and layers chosen to. Each map shows the features that reach or come near it.
     */
    val global: StateFlow<MapFeatures> = _global

    /**
     * Changes the global layers now and writes them in the background; completes with true
     * once written. Main thread only. [backUp]: off for a recording's points (see [FolderBackup]).
     */
    fun updateGlobal(notify: Boolean = true, backUp: Boolean = true, change: (MapFeatures) -> MapFeatures): Deferred<Boolean> {
        val data = withUniqueTrackNames(change(_global.value), _global.value)
        _global.value = data
        return writeScope.async {
            writeFeatures(globalFile, data, backUp, global = true).also {
                if (!it && notify) _messages.tryEmit("Couldn't save your changes. Storage may be full.")
            }
        }
    }

    /** [data] with track names unique (see [uniqueName]): one added or renamed to a name taken in [before] gets " 2"... */
    private fun withUniqueTrackNames(data: MapFeatures, before: MapFeatures): MapFeatures {
        val old = before.features.associate { it.id to it.name }
        val tracks = data.features.filter { it.isTrack }
        if (tracks.all { old[it.id] == it.name }) return data // as while recording
        val taken = ArrayList<String>()
        val names = tracks.sortedBy { old[it.id] != it.name }.associate { f -> f.id to uniqueName(f.name, taken).also { taken += it } }
        val changed = tracks.filter { names[it.id] != it.name }
        // Not one message each for a whole file of them.
        if (old.isNotEmpty() && changed.size == 1) toldTaken(changed[0].name, names.getValue(changed[0].id))
        else if (old.isNotEmpty() && changed.size > 1) _messages.tryEmit("${changed.size} tracks had names already used, so they now end in a number.")
        return data.copy(features = data.features.map { f -> names[f.id]?.takeIf { it != f.name }?.let { f.copy(name = it) } ?: f })
    }

    /** Map [id]'s features as saved, for [FolderBackup]; null if they can't be read. */
    internal fun savedFeatures(id: String): MapFeatures? = runCatching {
        featuresFile(id).takeIf { it.exists() }?.let { parseFeatures(it.readUnzippedText()) } ?: MapFeatures()
    }.getOrNull()?.withDefaultLayer()

    private fun parseFeatures(text: String): MapFeatures {
        val o = JSONObject(text)
        val layers = o.getJSONArray("layers")
        val list = o.getJSONArray("features")
        val hidden = o.optJSONArray("hiddenGlobal")
        val shown = o.optJSONObject("shownHere")
        return MapFeatures(
            layers = List(layers.length()) { layerFromJson(layers.getJSONObject(it)) },
            features = List(list.length()) { list.getJSONObject(it) }.mapNotNull { if (it.has(IN_OWN_FILE)) readTrack(it.getString("id")) else featureFromJson(it) },
            shownHere = shownHere(
                hidden?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty(),
                shown?.let { s -> s.keys().asSequence().associateWith { s.optBoolean(it) } }.orEmpty(),
            ),
        )
    }

    /**
     * Told of the lines in a map's features that a change has made no longer trails (see [Trails.gone]),
     * once it's made. Not of a deleted map's: see [org.geotrailmaps.live.LiveChecks.mapDeleted].
     */
    var onTrailsGone: ((List<List<LatLon>>) -> Unit)? = null

    /**
     * Changes map [id]'s features now, open or not, from what they are now, and writes them in the
     * background; completes with true once written. Main thread only. [notify]: tell the user if the
     * write fails (off when the caller explains it itself).
     */
    fun updateFeatures(id: String, notify: Boolean = true, change: (MapFeatures) -> MapFeatures): Deferred<Boolean> {
        val before = loadFeatures(id)
        val after = change(before)
        return saveFeatures(id, after, notify).also {
            onTrailsGone?.let { tell -> Trails.gone(before, after).takeIf { it.isNotEmpty() }?.let(tell) }
        }
    }

    private fun saveFeatures(id: String, data: MapFeatures, notify: Boolean = true): Deferred<Boolean> {
        _features.update { it + (id to data) }
        featuresVersion.incrementAndGet()
        nameCounts.remove(id)
        return writeScope.async {
            if (!File(root, id).exists()) return@async false // map was deleted
            writeFeatures(featuresFile(id), data).also {
                if (!it && notify) _messages.tryEmit("Couldn't save your changes. Storage may be full.")
            }
        }
    }

    /** False if it couldn't be written (e.g. storage full); the in-memory copy is kept, and the next save writes it all. */
    private fun writeFeatures(file: File, data: MapFeatures, backUp: Boolean = true, global: Boolean = false): Boolean = try {
        // The global layers' tracks each in their own file, written when changed: recording one rewrites only it.
        val tracks = if (global) data.features.filter { it.isTrack } else emptyList()
        for (t in tracks) if (savedTracks[t.id] !== t) {
            tracksDir.mkdirs()
            File(tracksDir, "${t.id}.json").writeBytesAtomically(gzip(featureToJson(t).toString().toByteArray()))
            savedTracks[t.id] = t
        }
        fun json(f: Feature) = if (global && f.isTrack) JSONObject().put("id", f.id).put(IN_OWN_FILE, true) else featureToJson(f)
        val json = JSONObject()
            // The default layer isn't saved: it's added on load.
            .put("layers", JSONArray().apply { data.layers.filter { it.kind != LayerKind.DEFAULT }.forEach { put(layerToJson(it)) } })
            .put("features", JSONArray().apply { data.features.forEach { put(json(it)) } })
            .apply { if (data.shownHere.isNotEmpty()) put("shownHere", JSONObject(data.shownHere)) }
            .apply { if (data.hiddenGlobal.isNotEmpty()) put("hiddenGlobal", JSONArray(data.hiddenGlobal)) }
        file.writeBytesAtomically(gzip(json.toString().toByteArray()))
        // Deleted tracks' files. Not while the global file is kept aside as damaged: it may refer to them.
        if (global && context.filesDir.list().orEmpty().none { ".damaged-" in it }) {
            val ids = tracks.mapTo(HashSet()) { it.id }
            tracksDir.listFiles().orEmpty().filter { it.name.endsWith(".json") && it.name.removeSuffix(".json") !in ids }.forEach { it.delete() }
            savedTracks.keys.retainAll(ids)
        }
        if (backUp) FolderBackup.soon()
        true
    } catch (e: IOException) {
        false
    }

    // ---------------------------------------------------------------- persistence

    private fun loadAll(): List<MapEntry> {
        // A folder without meta.json is an import the app was killed in the middle of. The
        // library is made once per process, so no import can be running yet.
        root.listFiles().orEmpty().filter { it.isDirectory && !metaFile(it.name).exists() }.forEach { it.deleteRecursively() }
        return root.listFiles().orEmpty()
            .mapNotNull { dir -> runCatching { entryFromJson(JSONObject(metaFile(dir.name).readText())) }.getOrNull() }
            .map { it.withFiles(pdf = pdfFile(it.id).isFile, thumbnail = thumbnailFile(it.id).exists()) }
            .onEach { if (it.fileRemoved) deleteMapFile(it.id) } // any the app was killed before deleting
            // From before names were unique (see [uniqueName]): later ones get " 2"...
            .sortedBy { it.importedAt }
            .fold(emptyList<MapEntry>()) { done, e ->
                val name = uniqueName(e.name, done.map { it.name })
                done + if (name == e.name) e else e.copy(name = name).also { runCatching { writeMeta(it) } }
            }
            .sortedBy { it.name.lowercase() }
    }

    private fun writeMeta(e: MapEntry) {
        val json = JSONObject()
            .put("id", e.id)
            .put("name", e.name)
            .put("importedAt", e.importedAt)
            .put("fileSize", e.fileSize)
            .put("pageWidth", e.pageWidth)
            .put("pageHeight", e.pageHeight)
            .put("folder", e.folder ?: JSONObject.NULL)
            .put("seeThrough", e.seeThrough.toDouble())
            .put("basemap", e.basemap ?: JSONObject.NULL)
            .put("archived", e.archived)
            .put("pageCount", e.pageCount)
            .apply { if (e.offMap) put("offMap", true) }
            .apply { if (e.fileRemoved) put("fileRemoved", true) }
        e.geo?.let { g ->
            json.put(
                "geo",
                JSONObject()
                    .put("crs", g.crsName)
                    .put("controlPoints", JSONArray().apply { g.controlPoints.forEach { (ll, p) -> put(JSONArray(listOf(ll.lat, ll.lon, p.x, p.y))) } })
                    .put("neatline", JSONArray().apply { g.neatline.forEach { put(JSONArray(listOf(it.x, it.y))) } }),
            )
        }
        // A map without readable details wouldn't be listed.
        metaFile(e.id).writeTextAtomically(json.toString())
        FolderBackup.soon()
    }

    private fun entryFromJson(o: JSONObject): MapEntry {
        val geo = o.optJSONObject("geo")?.let { g ->
            val cps = g.getJSONArray("controlPoints").let { a ->
                List(a.length()) { i ->
                    val p = a.getJSONArray(i)
                    LatLon(p.getDouble(0), p.getDouble(1)) to PagePoint(p.getDouble(2), p.getDouble(3))
                }
            }
            val neat = g.getJSONArray("neatline").let { a ->
                List(a.length()) { i -> a.getJSONArray(i).let { PagePoint(it.getDouble(0), it.getDouble(1)) } }
            }
            GeoReference(cps, neat, if (g.isNull("crs")) null else g.getString("crs"))
        }
        return MapEntry(
            id = o.getString("id"),
            name = o.getString("name"),
            importedAt = o.getLong("importedAt"),
            fileSize = o.getLong("fileSize"),
            pageWidth = o.getInt("pageWidth"),
            pageHeight = o.getInt("pageHeight"),
            folder = o.optStringOrNull("folder"),
            seeThrough = o.optDouble("seeThrough", 0.0).toFloat().coerceIn(0f, 1f),
            basemap = o.optStringOrNull("basemap"),
            archived = o.optBoolean("archived", false),
            pageCount = o.optInt("pageCount", 1),
            offMap = o.optBoolean("offMap", false),
            fileRemoved = o.optBoolean("fileRemoved", false),
            geo = geo,
        )
    }

    private fun featureToJson(f: Feature) = JSONObject()
        .put("id", f.id)
        .put("type", f.type.name)
        .put("name", f.name)
        .put("description", f.notes) // stored under its old name
        .put("color", f.color)
        .put("createdAt", f.createdAt)
        .put("layerId", f.layerId)
        .apply { f.track?.let { put("track", trackToJson(it)) } }
        .put("visible", f.visible)
        .put("folder", f.group ?: JSONObject.NULL) // stored under its old name
        .put("trail", f.trail)
        .apply { f.icon?.let { put("icon", it) } }
        .apply { f.time?.let { put("time", it) } }
        .apply { f.opacity?.let { put("opacity", it.toDouble()) } }
        .put("points", JSONArray().apply { f.points.forEach { put(JSONArray(listOf(it.lat, it.lon))) } })

    internal fun layerToJson(l: FeatureLayer) = JSONObject()
        .put("id", l.id)
        .put("name", l.name)
        .put("color", l.color)
        .put("createdAt", l.createdAt)
        .put("visible", l.visible)
        .put("kind", l.kind.name)
        .put("trails", l.trails)
        .put("trailFolders", l.trailGroups?.let { JSONArray(it.toList()) } ?: JSONObject.NULL)

    private fun layerFromJson(o: JSONObject) = FeatureLayer(
        id = o.getString("id"),
        name = o.getString("name"),
        color = o.getInt("color"),
        createdAt = o.getLong("createdAt"),
        visible = o.optBoolean("visible", true),
        kind = LayerKind.of(o.getString("id"), o.optString("kind")),
        trails = o.optBoolean("trails", false),
        trailGroups = o.optJSONArray("trailFolders")?.let { a -> List(a.length()) { a.getString(it) }.toSet() },
    )

    private fun trackToJson(t: TrackData) = JSONObject()
        .put("times", JSONArray().apply { t.times.forEach { put(it ?: JSONObject.NULL) } })
        .put("elevations", JSONArray().apply { t.elevations.forEach { put(it ?: JSONObject.NULL) } })
        .put("durationMillis", t.durationMillis ?: JSONObject.NULL)
        .put("ascent", t.ascent ?: JSONObject.NULL)
        .apply { if (t.segmentStarts.isNotEmpty()) put("segmentStarts", JSONArray(t.segmentStarts)) }

    private fun trackFromJson(o: JSONObject): TrackData {
        val times = o.getJSONArray("times")
        val elevations = o.getJSONArray("elevations")
        val starts = o.optJSONArray("segmentStarts")
        return TrackData(
            times = List(times.length()) { if (times.isNull(it)) null else times.getLong(it) },
            elevations = List(elevations.length()) { if (elevations.isNull(it)) null else elevations.getDouble(it) },
            durationMillis = if (o.isNull("durationMillis")) null else o.getLong("durationMillis"),
            ascent = if (o.isNull("ascent")) null else o.getDouble("ascent"),
            segmentStarts = starts?.let { a -> List(a.length()) { a.getInt(it) } }.orEmpty(),
        )
    }

    private fun featureFromJson(o: JSONObject): Feature {
        val pts = o.getJSONArray("points")
        val type = FeatureType.valueOf(o.getString("type"))
        val createdAt = o.getLong("createdAt")
        return Feature(
            id = o.getString("id"),
            type = type,
            name = o.getString("name"),
            notes = o.optString("description"),
            points = List(pts.length()) { i -> pts.getJSONArray(i).let { LatLon(it.getDouble(0), it.getDouble(1)) } },
            color = o.getInt("color"),
            createdAt = createdAt,
            // Up to 0.9.15, drawn features were saved with a null layer: they're in the default layer.
            layerId = o.optStringOrNull("layerId") ?: FeatureLayer.DEFAULT_ID,
            track = o.optJSONObject("track")?.let(::trackFromJson),
            visible = o.optBoolean("visible", true),
            group = o.optStringOrNull("folder"),
            trail = o.optBoolean("trail", false),
            icon = o.optStringOrNull("icon"),
            // Points saved by 0.9.12 and before have their time only as when they were added.
            time = if (o.has("time")) o.getLong("time") else if (type == FeatureType.POINT) createdAt else null,
            opacity = if (o.has("opacity")) o.getDouble("opacity").toFloat() else null,
        )
    }
}

/** In the global file, marks a track kept in its own file (see [MapLibrary.writeFeatures]). */
private const val IN_OWN_FILE = "inOwnFile"

/** Written aside and renamed over the old file, so a failed write can't leave it damaged. */
internal fun File.writeTextAtomically(text: String) = writeBytesAtomically(text.toByteArray())

internal fun File.writeBytesAtomically(bytes: ByteArray) {
    val tmp = File("$path.tmp")
    tmp.writeBytes(bytes)
    if (!tmp.renameTo(this)) throw IOException("rename failed")
}

/** [text] gzipped, quickly rather than smallest: about a fifth of the size, so more fits in Android's 25 MB backup. */
internal fun gzip(text: ByteArray): ByteArray = ByteArrayOutputStream().also { out ->
    object : GZIPOutputStream(out) { init { def.setLevel(Deflater.BEST_SPEED) } }.use { it.write(text) }
}.toByteArray()

internal fun File.isGzipped() = isFile && inputStream().use { it.read() == 0x1f && it.read() == 0x8b }

/** What the file holds, unzipped if it's gzipped (files from before are plain). Read once: it may be gzipped meanwhile. */
internal fun File.readUnzipped(): ByteArray = readBytes().let { b ->
    if (b.size > 1 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) GZIPInputStream(b.inputStream()).use { it.readBytes() } else b
}

/** How long what [readUnzipped] gives is, without reading it: a gzipped file ends with that. */
internal fun File.unzippedSize(): Long = if (!isGzipped()) length() else RandomAccessFile(this, "r").use { f ->
    f.seek(f.length() - 4)
    Integer.toUnsignedLong(Integer.reverseBytes(f.readInt()))
}

private fun File.readUnzippedText() = String(readUnzipped())

/** The string at [key], or null if it's missing, null or empty. */
private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }

/** The file name a content URI was shared with. */
fun Context.displayName(uri: Uri): String? =
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment?.substringAfterLast('/')
