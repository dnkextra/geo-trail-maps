package org.geotrailmaps.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.geotrailmaps.track.RawPositions
import org.geotrailmaps.track.TrackRecorder
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.CRC32

/** Where backups go and how the last one went. [error] is null after a backup that worked. */
data class BackupState(val folder: Uri?, val folderName: String?, val lastAt: Long, val error: String?)

/** [name] as a file name: spaces, and the characters file systems refuse, become "_". */
internal fun fileName(name: String) = name.trim().replace(NOT_IN_FILE_NAMES, "_").trimEnd('.').ifEmpty { "Untitled" }

private val NOT_IN_FILE_NAMES = Regex("""[\\/:*?"<>|\p{Cntrl}\s]""")

/** Equal for names that become the same file, also where case doesn't count (SD cards). */
internal fun fileKey(name: String) = fileName(name).lowercase()

/**
 * One-way backup into [SUBFOLDER] of a folder the user chooses (off until they do), a few
 * seconds after something changes and when the app leaves the screen. Files are named after
 * maps and tracks, whose names are kept unique for it ([uniqueName]); [README] says what each
 * holds. Only what changed is written, and a map or track renamed or deleted in the app is too.
 */
object FolderBackup {
    const val SUBFOLDER = "Geo_Trail_Maps_backup"
    /** The folder and how it went: not in Android's backup (see [AppBackupAgent]). */
    const val PREFS = "backup"
    private const val GRANTS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private lateinit var app: Context
    private lateinit var library: Lazy<MapLibrary>
    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = Mutex()
    private var pending: Job? = null

    private val _state = MutableStateFlow(BackupState(null, null, 0, null))
    val state: StateFlow<BackupState> = _state

    private val _problems = MutableSharedFlow<String>(extraBufferCapacity = 2)
    /** Said once when backups start failing, not again until one works. */
    val problems: SharedFlow<String> = _problems

    // Held here: SharedPreferences only keeps a weak reference to its listeners.
    private val settingsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> soon() }

    fun init(context: Context, library: Lazy<MapLibrary>) {
        app = context.applicationContext
        this.library = library
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val folder = prefs.getString("folder", null)?.let(Uri::parse)
        _state.value = BackupState(folder, prefs.getString("folderName", null), prefs.getLong("lastAt", 0), prefs.getString("error", null))
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(settingsChanged)
    }

    /** Starts backing up to the folder the user picked ([Intent.ACTION_OPEN_DOCUMENT_TREE]), now. */
    fun start(tree: Uri) {
        app.contentResolver.takePersistableUriPermission(tree, GRANTS)
        _state.value.folder?.takeIf { it != tree }?.let(::release)
        val name = runCatching { app.displayName(DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))) }.getOrNull()
        prefs.edit { clear(); putString("folder", tree.toString()); putString("folderName", name) }
        _state.value = BackupState(tree, name, 0, null)
        soon(0)
    }

    /** Stops backing up. What's in the folder stays. */
    fun stop() {
        pending?.cancel()
        _state.value.folder?.let(::release)
        prefs.edit { clear() }
        _state.value = BackupState(null, null, 0, null)
    }

    private fun release(tree: Uri) {
        runCatching { app.contentResolver.releasePersistableUriPermission(tree, GRANTS) }
    }

    /** Something changed: backs up after [delayMs], with whatever else changes by then. Does nothing while off. */
    fun soon(delayMs: Long = 5_000) {
        if (!::app.isInitialized || _state.value.folder == null) return
        synchronized(this) {
            pending?.cancel()
            pending = scope.launch {
                delay(delayMs)
                running.withLock { backUp() }
            }
        }
    }

    private fun backUp() {
        val tree = _state.value.folder ?: return
        val error = try {
            copy(Tree(app.contentResolver, tree), tree)
            null
        } catch (e: SecurityException) {
            "The app can no longer write to the folder."
        } catch (e: Exception) {
            // Providers fail in many ways: a folder deleted or unmounted, storage full, no connection.
            "Couldn't write to the folder" + (e.message?.let { ": ${it.removeSuffix(".")}." } ?: ".")
        }
        if (_state.value.folder != tree) return
        val now = System.currentTimeMillis()
        val was = _state.value
        prefs.edit { if (error == null) putLong("lastAt", now).remove("error") else putString("error", error) }
        _state.value = if (error == null) was.copy(lastAt = now, error = null) else was.copy(error = error)
        if (error != null && was.error == null) _problems.tryEmit("Backup to a folder failed. $error To pick the folder again, turn it off and on in Settings.")
    }

    /** A file at [path] in [SUBFOLDER]; [stamp], if known before [read], changes when its contents do. Null contents: can't be read now. */
    private class Item(val path: String, val stamp: Long? = null, val read: () -> ByteArray?)

    private fun copy(out: Tree, tree: Uri) {
        // Each file's stamp (or checksum) when last written. The folder made again (deleted from outside): all of them.
        val written = JSONObject(prefs.getString("written", null)?.takeIf { out.exists(SUBFOLDER) } ?: "{}")
        // The track recording, if any: one snapshot, so what's copied and what's deleted agree.
        val recorder = TrackRecorder.state.value
        val idle = recorder.status == TrackRecorder.Status.IDLE
        val (items, complete) = items(recorder.trackId.takeUnless { idle })
        fun upToDate(path: String, stamp: Long?) = written.optLong(path, -1) == stamp && out.exists("$SUBFOLDER/$path")
        try {
            // Renamed or deleted in the app. First, so one renamed only in case is written afresh (SD cards ignore case).
            // Not while something was kept aside as damaged (see [MapLibrary]): it may be under its old name.
            // Nor while recording: a track renamed then isn't copied again till it stops.
            val stale = written.keys().asSequence().toSet() - items.map { it.path }.toSet()
            // Nor if a map couldn't be read: its tracks may be missing from [items].
            val delete = idle && complete && app.filesDir.walk().maxDepth(3).none { ".damaged-" in it.name }
            if (delete) for (path in stale) if (out.delete("$SUBFOLDER/$path")) written.remove(path)
            for (item in items) {
                // Renamed only in case, with the old file kept for now: on SD cards it's the same file.
                if (!delete && stale.any { it.equals(item.path, ignoreCase = true) }) continue
                if (item.stamp != null && upToDate(item.path, item.stamp)) continue
                val bytes = item.read() ?: continue
                val stamp = item.stamp ?: CRC32().apply { update(bytes) }.value
                if (upToDate(item.path, stamp)) continue
                written.put(item.path, -1) // until it's written whole
                out.write("$SUBFOLDER/${item.path}", bytes)
                written.put(item.path, stamp)
            }
        } finally {
            if (_state.value.folder == tree) prefs.edit { putString("written", written.toString()) }
        }
    }

    /** Whether something in [dir] was kept aside as damaged: what it held isn't overwritten. */
    private fun damaged(dir: File) = dir.list().orEmpty().any { ".damaged-" in it }

    /** Each file to back up (see [README]), and whether every map could be read. */
    private fun items(recording: String?): Pair<List<Item>, Boolean> {
        var complete = true
        return buildList {
            val lib = library.value
            val files = app.filesDir
            val global = lib.global.value
            val (tracks, others) = global.features.partition { it.isTrack }
            add(Item("All_maps.kml") { if (damaged(files)) null else lib.kml("All maps", global.copy(features = others)) })
            val maps = lib.maps.value.map { m -> m to if (damaged(File(files, "maps/${m.id}"))) null else lib.savedFeatures(m.id) }
            complete = maps.none { it.second == null }
            for ((m, d) in maps) add(Item("Maps/${fileName(m.name)}.kml") { d?.let { lib.kml(m.name, it) } })
            // Tracks on all maps, then those moved onto one map (also in its KML), which may share a name: then " 2".
            // The one [recording] changes every second: it's copied once it stops.
            val used = HashSet<String>()
            for (t in (tracks + maps.flatMap { (_, d) -> d?.features.orEmpty().filter { it.isTrack } }).distinctBy { it.id }) {
                // Dated, so they sort by when they were recorded.
                val date = LocalDate.ofInstant(Instant.ofEpochMilli(t.createdAt), ZoneId.systemDefault())
                val name = "Tracks/" + fileName(uniqueName("${date}_${fileName(t.name)}", used)).also { used += it }
                add(Item("$name.gpx") { if (t.id == recording) null else FeatureExport.gpx(t.name, listOf(t)).toByteArray() })
                val raw = RawPositions.file(t.id)?.takeIf { it.isFile } ?: continue
                add(Item("${name}_raw_GPS.csv", raw.lastModified() * 31 + raw.length()) { if (t.id == recording) null else runCatching { raw.readUnzipped() }.getOrNull() })
            }
            add(Item("README.txt") { README.toByteArray() })
            add(Item("library.json") { libraryJson(lib) })
        } to complete
    }

    /** Each map's details and placement, alerts and settings. */
    private fun libraryJson(lib: MapLibrary): ByteArray {
        val maps = lib.maps.value.map { m ->
            runCatching { JSONObject(File(app.filesDir, "maps/${m.id}/meta.json").readText()) }.getOrDefault(JSONObject())
                .put("name", m.name).put("file", "Maps/${fileName(m.name)}.kml")
        }
        val settings = app.getSharedPreferences("settings", Context.MODE_PRIVATE).all.toSortedMap()
            .mapValues { (_, v) -> if (v is Set<*>) JSONArray(v.map { it.toString() }.sorted()) else v }
        val alerts = runCatching { JSONTokener(File(app.filesDir, "alerts.json").readText()).nextValue() }.getOrDefault(JSONObject.NULL)
        return JSONObject().put("version", 1).put("maps", JSONArray(maps)).put("alerts", alerts).put("settings", JSONObject(settings))
            .toString(2).toByteArray()
    }

    /** A map's, or the global, layers as KML, with the layers' settings. */
    private fun MapLibrary.kml(name: String, d: MapFeatures) = FeatureExport.kml(
        name, d.features, d.layers,
        listOf("layers" to JSONArray(d.layers.map(::layerToJson)).toString(), "hiddenGlobalLayers" to JSONArray(d.hiddenGlobal.sorted()).toString()) +
            (if (d.nearby.isEmpty()) emptyList() else listOf("nearbyShown" to JSONObject(d.nearby.toSortedMap()).toString())),
    ).toByteArray()

    private val README = """
        Geo Trail Maps backup

        Written by the app whenever your maps, tracks, alerts or settings change. One-way: the app
        doesn't read this folder, and changes made here are overwritten. A map or track renamed or
        deleted in the app is renamed or deleted here too.

        Tracks/<date>_<track>.gpx          Each track, copied once it's stopped
        Tracks/<date>_<track>_raw_GPS.csv  Every position the GPS reported while it recorded
        Maps/<map>.kml                     The features kept with each map, a folder per layer
        All_maps.kml                       Everything but tracks that's shown on all maps
        library.json                       Each map's details and placement, alerts and settings

        <date> is the day a track was recorded, as 2026-12-11. Names are unique (a repeat gets
        _2, _3...); spaces and characters file names can't have become _.
        Map files (PDFs) aren't copied: keep the originals.
    """.trimIndent() + "\n"

    /** Just enough of a document tree to find, write and delete files by path. */
    private class Tree(private val resolver: ContentResolver, private val tree: Uri) {
        private val listed = HashMap<String, MutableMap<String, String>>()

        private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

        /** Name to document id, for what's in folder [dirId]. */
        private fun children(dirId: String) = listed.getOrPut(dirId) {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
            val c = resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?: throw IllegalStateException("the folder can't be read")
            c.use { HashMap<String, String>().apply { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }
        }

        /** The folder [path] is in, made if [make]; null if there's none. */
        private fun parent(path: String, make: Boolean) = path.split('/').dropLast(1).fold(DocumentsContract.getTreeDocumentId(tree) as String?) { id, name ->
            id?.let { if (make) children(it).getOrPut(name) { create(it, Document.MIME_TYPE_DIR, name) } else children(it)[name] }
        }

        fun exists(path: String) = parent(path, make = false)?.let { path.substringAfterLast('/') in children(it) } == true

        fun write(path: String, bytes: ByteArray) {
            val dir = parent(path, make = true)!!
            val name = path.substringAfterLast('/')
            // Some providers add the extension they know for a type to the name: octet-stream keeps it as given.
            val id = children(dir).getOrPut(name) { create(dir, if (name.endsWith(".txt")) "text/plain" else "application/octet-stream", name) }
            (resolver.openOutputStream(uri(id), "wt") ?: throw IllegalStateException("$name can't be written")).use { it.write(bytes) }
        }

        /** False if it's there and couldn't be deleted. */
        fun delete(path: String): Boolean {
            val dir = parent(path, make = false) ?: return true
            val name = path.substringAfterLast('/')
            val id = children(dir)[name] ?: return true
            return DocumentsContract.deleteDocument(resolver, uri(id)).also { if (it) children(dir).remove(name) }
        }

        private fun create(dir: String, mime: String, name: String): String =
            DocumentsContract.createDocument(resolver, uri(dir), mime, name)?.let(DocumentsContract::getDocumentId)
                ?: throw IllegalStateException("$name can't be made")
    }
}
