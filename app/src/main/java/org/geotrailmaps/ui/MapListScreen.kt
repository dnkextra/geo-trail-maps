package org.geotrailmaps.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.geotrailmaps.LocalScreenLock
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.MapEntry
import org.geotrailmaps.data.MapSort
import org.geotrailmaps.data.Units
import org.geotrailmaps.geo.LatLon
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapListScreen(
    maps: List<MapEntry>,
    thumbnail: (String) -> File,
    myLocation: LatLon?,
    units: Units,
    importing: Boolean,
    snackbar: SnackbarHostState,
    onImport: () -> Unit,
    /** Opens the background map alone, around where you are, for places no map covers. */
    onOffMap: () -> Unit,
    onOpen: (String) -> Unit,
    onRename: (String, String) -> Unit,
    /** Deletes a map, or if keepFeatures, only its file: see [org.geotrailmaps.data.MapLibrary.removeMapFile]. */
    onDelete: (id: String, keepFeatures: Boolean) -> Unit,
    /** Exports the map's PDF, in case the original is lost. */
    onSavePdf: (MapEntry) -> Unit,
    onReattach: (MapEntry) -> Unit,
    onMoveToFolder: (String, String?) -> Unit,
    /** Moves a map to the Archived section at the bottom, or back out of it. */
    onSetArchived: (String, Boolean) -> Unit,
    sort: MapSort,
    onSortChange: (MapSort) -> Unit,
    onSettings: () -> Unit,
    /** Opens Tracks & features: the recording, and what's kept with all maps, whatever map it's on. */
    onTracks: () -> Unit,
    /** Opens every map's proximity alerts. */
    onAlerts: () -> Unit,
    /** What to ask before deleting a map (see [deleteMapQuestion]). */
    deleteQuestion: suspend (MapEntry) -> DeleteMapQuestion,
    /** What's running, recording and navigating, with Pause and Stop: at the top of the list. */
    activity: @Composable () -> Unit = {},
) {
    var renaming by remember { mutableStateOf<MapEntry?>(null) }
    var deleting by remember { mutableStateOf<MapEntry?>(null) }
    var moving by remember { mutableStateOf<MapEntry?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    val lock = LocalScreenLock.current
    // Left open when the phone locks, they'd still change things over the lock screen.
    LaunchedEffect(lock.locked) { if (lock.locked) { renaming = null; deleting = null; moving = null } }
    var collapsed by rememberSaveable { mutableStateOf(setOf<String>()) }
    // Archived maps start hidden; the section is opened by tapping its header.
    var archiveOpen by rememberSaveable { mutableStateOf(false) }
    val active = maps.filter { !it.archived }
    val folders = active.mapNotNull { it.folder }.distinct().sortedBy { it.lowercase() }
    val sorted = when (sort) {
        MapSort.NAME -> maps.sortedBy { it.name.lowercase() }
        MapSort.RECENT -> maps.sortedByDescending { it.importedAt }
        // Maps you're on come first (distance 0); without a fix, fall back to name order.
        MapSort.DISTANCE -> if (myLocation == null) maps.sortedBy { it.name.lowercase() } else {
            maps.sortedWith(compareBy({ it.geo?.distanceFromMap(myLocation) ?: Double.MAX_VALUE }, { it.name.lowercase() }))
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("My Maps") },
                    actions = {
                        Box {
                            IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort maps") }
                            DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                                for (s in MapSort.entries) {
                                    val needsFix = s == MapSort.DISTANCE && myLocation == null
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(s.label)
                                                if (needsFix) Text("Needs a GPS fix", style = MaterialTheme.typography.bodySmall)
                                            }
                                        },
                                        leadingIcon = { if (s == sort) Icon(Icons.Filled.Check, null) },
                                        enabled = !needsFix,
                                        onClick = { sortMenu = false; onSortChange(s) },
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onAlerts) { Icon(Icons.Filled.Notifications, "Proximity alerts") }
                        IconButton(onClick = onOffMap) { Icon(Icons.Filled.Public, "New off-map area") }
                        IconButton(onClick = onTracks) { Icon(Icons.Filled.Timeline, "Tracks & features") }
                        IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Settings") }
                    },
                )
                if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onImport,
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Import maps") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (maps.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(padding)) {
            // Recording and navigating show here too: they don't need a map.
            activity()
            Column(
                Modifier.fillMaxWidth().weight(1f).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Map, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                Text("No maps yet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
                Text(
                    "Import a geospatial PDF map, or open one from your files, email or browser with this app.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                OutlinedButton(onClick = onOffMap, modifier = Modifier.padding(top = 24.dp)) {
                    Icon(Icons.Filled.Public, null, Modifier.padding(end = 8.dp))
                    Text("Off-map area")
                }
                Text(
                    "No map for where you are? Use the background map alone.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            }
        } else {
            // Rows scroll behind the nav bar; extra bottom space clears the import button.
            val layoutDirection = LocalLayoutDirection.current
            LazyColumn(
                contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(layoutDirection),
                    bottom = padding.calculateBottomPadding() + 88.dp,
                ),
            ) {
                // Maps outside folders first, then one collapsible group per folder.
                val row: @Composable (MapEntry) -> Unit = { map ->
                    MapRow(
                        map = map,
                        thumbnail = thumbnail(map.id),
                        status = statusText(map, myLocation, units),
                        onClick = { onOpen(map.id) },
                        onRename = { renaming = map },
                        onMove = { moving = map },
                        onSavePdf = { onSavePdf(map) },
                        onReattach = { onReattach(map) },
                        onToggleArchived = { onSetArchived(map.id, !map.archived) },
                        onDelete = { deleting = map },
                    )
                    HorizontalDivider()
                }
                item(key = "activity") { activity() }
                items(sorted.filter { !it.archived && it.folder == null }, key = { it.id }) { row(it) }
                for (folder in folders) {
                    val inFolder = sorted.filter { !it.archived && it.folder == folder }
                    val open = folder !in collapsed
                    item(key = "folder:$folder") {
                        ListItem(
                            headlineContent = { Text(folder, style = MaterialTheme.typography.titleSmall) },
                            supportingContent = { Text(if (inFolder.size == 1) "1 map" else "${inFolder.size} maps") },
                            leadingContent = { Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = { Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null) },
                            modifier = Modifier.clickable(onClickLabel = if (open) "Collapse" else "Expand") {
                                collapsed = if (open) collapsed + folder else collapsed - folder
                            },
                        )
                        HorizontalDivider()
                    }
                    if (open) items(inFolder, key = { it.id }) { Box(Modifier.padding(start = 16.dp)) { Column { row(it) } } }
                }
                // Archived maps go last, in one section (their folders are kept for when they're unarchived).
                val archived = sorted.filter { it.archived }
                if (archived.isNotEmpty()) {
                    item(key = "archived") {
                        ListItem(
                            headlineContent = { Text("Archived", style = MaterialTheme.typography.titleSmall) },
                            supportingContent = { Text(if (archived.size == 1) "1 map" else "${archived.size} maps") },
                            leadingContent = { Icon(Icons.Filled.Archive, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            trailingContent = { Icon(if (archiveOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null) },
                            modifier = Modifier.clickable(onClickLabel = if (archiveOpen) "Collapse" else "Expand") { archiveOpen = !archiveOpen },
                        )
                        HorizontalDivider()
                    }
                    if (archiveOpen) items(archived, key = { it.id }) { Box(Modifier.padding(start = 16.dp)) { Column { row(it) } } }
                }
            }
        }
    }

    renaming?.let { map ->
        RenameDialog("Rename map", map.name, onRename = { onRename(map.id, it); renaming = null }, onDismiss = { renaming = null })
    }

    moving?.let { map ->
        var name by remember(map.id) { mutableStateOf(map.folder ?: "") }
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text("Move to folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        name, { name = it }, singleLine = true, label = { Text("Folder name") },
                        supportingText = { Text("Type a new name to create a folder") },
                    )
                    if (folders.isNotEmpty()) {
                        Text("Existing folders", style = MaterialTheme.typography.labelMedium)
                        for (f in folders) {
                            Row(
                                Modifier.fillMaxWidth().selectable(f == name, role = Role.RadioButton) { name = f },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = f == name, onClick = null)
                                Text(f, modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 12.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { onMoveToFolder(map.id, name.trim()); moving = null }) { Text("Move") }
            },
            dismissButton = {
                Row {
                    if (map.folder != null) TextButton(onClick = { onMoveToFolder(map.id, null); moving = null }) { Text("Remove from folder") }
                    TextButton(onClick = { moving = null }) { Text("Cancel") }
                }
            },
        )
    }

    deleting?.let { map ->
        val question by produceState<DeleteMapQuestion?>(null, map.id) { value = deleteQuestion(map) }
        question?.let { q ->
            DeleteMapDialog(
                q,
                onDelete = { keep -> onDelete(map.id, keep); deleting = null },
                onDismiss = { deleting = null },
            )
        }
    }
}

/** What's asked before a map is deleted. [canKeep]: its features can be kept without its file, just the [one] of them or more. */
data class DeleteMapQuestion(val text: String, val canKeep: Boolean, val one: Boolean = false)

/**
 * [features]: how many are kept with [map]; null if that isn't known. [setAside]: some couldn't be
 * read, and are only in the app's storage.
 */
fun deleteMapQuestion(map: MapEntry, features: Int?, setAside: Boolean = false): DeleteMapQuestion {
    if (setAside) return deleteMapQuestion(map, features).let { q ->
        q.copy(text = q.text + " Features that couldn't be read earlier were kept in the app's storage. They'll be deleted too" + if (q.canKeep) ", unless you keep the others." else ".")
    }
    val name = "\"${map.name}\""
    val what = when (features) {
        null -> "its features"
        1 -> "its 1 feature"
        else -> "its $features features"
    }
    return when {
        features == 0 -> DeleteMapQuestion("$name will be removed from this device.", canKeep = false)
        // An off-map area, or a map whose file was already deleted, is nothing but its features.
        map.offMap || map.fileRemoved -> DeleteMapQuestion("$name will be removed from this device, and $what will be gone from every map.", canKeep = false)
        else -> {
            val them = if (features == 1) "it" else "them"
            DeleteMapQuestion(
                "I${what.drop(1)} will be gone from every map unless you keep $them. If you keep $them, $name stays in My Maps without its map file.",
                canKeep = true, one = features == 1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeleteMapDialog(question: DeleteMapQuestion, onDelete: (keepFeatures: Boolean) -> Unit, onDismiss: () -> Unit) {
    if (!question.canKeep) return ConfirmDeleteDialog("Delete map?", question.text, onDelete = { onDelete(false) }, onDismiss = onDismiss)
    val what = if (question.one) "feature" else "features"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete map?") },
        text = { Text(question.text) },
        // Wraps onto more lines with large fonts.
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = { onDelete(false) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete $what too") }
                TextButton(onClick = { onDelete(true) }) { Text("Keep $what") }
            }
        },
    )
}

private fun statusText(map: MapEntry, me: LatLon?, units: Units): String = when {
    map.fileRemoved -> "Map deleted, features kept · "
    map.fileMissing -> "Map file missing · "
    else -> ""
} + locationText(map, me, units)

private fun locationText(map: MapEntry, me: LatLon?, units: Units): String {
    val geo = map.geo ?: return "No location information"
    if (me == null) return if (map.offMap) "Off-map area" else geo.crsName ?: "Georeferenced"
    val d = geo.distanceFromMap(me)
    val where = when {
        d > 0.0 -> "${Formats.distance(d, units)} away"
        map.offMap -> "You are in this area"
        else -> "You are on this map"
    }
    return if (map.offMap) "Off-map area · $where" else where
}

/**
 * Decoded thumbnails by file path, kept while the app runs: rows show their image at once
 * when the list comes back or scrolls, rather than a placeholder while the file is read
 * again. A map's thumbnail never changes, so the path is key enough; it's dropped with the map's file.
 */
private val thumbnails = object : LruCache<String, ImageBitmap>(8 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

@Composable
private fun MapRow(
    map: MapEntry,
    thumbnail: File,
    status: String,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onSavePdf: () -> Unit,
    onReattach: () -> Unit,
    onToggleArchived: () -> Unit,
    onDelete: () -> Unit,
) {
    val path = thumbnail.path
    // Again once a map's file is put back, with a new thumbnail.
    val image by produceState(thumbnails[path], path, map.fileRemoved, map.fileMissing) {
        if (map.fileRemoved) thumbnails.remove(path)
        value = thumbnails[path]
            ?: withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() }?.also { thumbnails.put(path, it) }
    }
    val lock = LocalScreenLock.current
    var menu by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            Box(
                Modifier.size(56.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                image?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    ?: Icon(if (map.offMap) Icons.Filled.Public else Icons.Filled.Map, null)
            }
        },
        headlineContent = { Text(map.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(status) },
        trailingContent = {
            Box {
                // All of it changes the map, or opens another app.
                IconButton(onClick = { lock.unlocked { menu = true } }) { Icon(Icons.Filled.MoreVert, "Options") }
                DropdownMenu(menu && !lock.locked, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                    if (!map.archived) DropdownMenuItem(text = { Text("Move to folder…") }, onClick = { menu = false; onMove() })
                    // An off-map area has no PDF; a missing one can be put back.
                    if (map.hasMapFile) DropdownMenuItem(text = { Text("Export PDF…") }, onClick = { menu = false; onSavePdf() })
                    if (map.fileMissing) DropdownMenuItem(text = { Text("Put back map file…") }, onClick = { menu = false; onReattach() })
                    DropdownMenuItem(
                        text = { Text(if (map.archived) "Unarchive" else "Archive") },
                        onClick = { menu = false; onToggleArchived() },
                    )
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                }
            }
        },
    )
}
