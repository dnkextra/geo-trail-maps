package org.geotrailmaps.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureLayer
import org.geotrailmaps.data.LayerKind
import org.geotrailmaps.data.MapEntry
import org.geotrailmaps.data.nearbyMapOf

/**
 * Picks a file name, a format and (when there's more than one) which features to download.
 * [onDownload] gets the name without extension, KML or not, and the chosen features in their original order.
 * With [onDownloadRaw], a track's [org.geotrailmaps.track.RawPositions] are offered too, as "Raw GPS".
 */
@Composable
fun ExportDialog(
    defaultName: String,
    features: List<Feature>,
    layers: List<FeatureLayer>,
    /** The other maps some of [features] are kept with. */
    nearbyMaps: List<MapEntry> = emptyList(),
    title: String = "Download features",
    /** GPX suits a single track; KML keeps layers as folders. */
    defaultKml: Boolean = true,
    onDownload: (name: String, kml: Boolean, features: List<Feature>) -> Unit,
    onDismiss: () -> Unit,
    /** Gets the name without extension. */
    onDownloadRaw: ((name: String) -> Unit)? = null,
    /** Whether each feature starts ticked; the others are listed, to tick if wanted. */
    tickedAtFirst: (Feature) -> Boolean = { true },
) {
    var name by rememberSaveable { mutableStateOf(defaultName) }
    var format by rememberSaveable { mutableStateOf(if (defaultKml) KML else GPX) }
    val kml = format == KML
    val raw = format == RAW && onDownloadRaw != null
    // The ones unticked, so a feature added while this is open (a track being recorded) is included.
    val unticked = remember {
        mutableStateMapOf<String, Boolean>().apply { features.filterNot(tickedAtFirst).forEach { put(it.id, true) } }
    }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }

    // Features drawn in the app (or in a layer that's gone) first, then each layer, then each other map.
    val groups = remember(features, layers, nearbyMaps) {
        val others = layers.filter { it.kind != LayerKind.DEFAULT && it.map == null }
        val known = others.map { it.id }.toSet()
        val byGroup = features.groupBy { f -> nearbyMapOf(f.layerId) ?: f.layerId.takeIf { it in known }.orEmpty() }
        (listOf("" to FeatureLayer.default().name) + others.map { it.id to it.name } + nearbyMaps.map { it.id to "From ${it.name}" })
            .map { (id, label) -> Triple(id, label, byGroup[id].orEmpty()) }
            .filter { it.third.isNotEmpty() }
    }
    val picked = features.count { it.id !in unticked }
    fun setAll(items: List<Feature>, on: Boolean) = items.forEach { if (on) unticked.remove(it.id) else unticked[it.id] = true }
    val fileName = name.trim().replace(Regex("\\.(kml|gpx|csv)$", RegexOption.IGNORE_CASE), "").trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // One scrolling list, header included: in landscape with the keyboard up there's
            // no room to give the features a list of their own.
            LazyColumn {
                item(key = "header") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("File name") },
                            suffix = { Text(if (raw) ".csv" else if (kml) ".kml" else ".gpx") },
                            isError = fileName.isEmpty(),
                            supportingText = if (fileName.isEmpty()) ({ Text("Enter a file name") }) else null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val formats = listOf(KML to "KML", GPX to "GPX") + if (onDownloadRaw != null) listOf(RAW to "Raw GPS") else emptyList()
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            formats.forEachIndexed { i, (f, label) ->
                                SegmentedButton(
                                    selected = format == f || f == GPX && format == RAW && !raw,
                                    onClick = { format = f },
                                    shape = SegmentedButtonDefaults.itemShape(i, formats.size),
                                    // No check mark: three labels have to fit on a small phone.
                                    icon = {},
                                ) { Text(label, maxLines = 1) }
                            }
                        }
                        if (raw) Text(
                            "Every GPS position taken while this track recorded, including those left out of it, with accuracy, speed and bearing (CSV).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (features.size > 1 && !raw) {
                            HorizontalDivider()
                            CheckRow(toggleState(picked, features.size), onClick = { setAll(features, picked < features.size) }) {
                                Text("$picked of ${features.size} selected", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                if (features.size > 1 && !raw) for ((id, label, items) in groups) {
                    val open = expanded[id] ?: (groups.size == 1)
                    item(key = "layer:$id") {
                        val inGroup = items.count { it.id !in unticked }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CheckRow(
                                toggleState(inGroup, items.size),
                                onClick = { setAll(items, inGroup < items.size) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    "$label ($inGroup/${items.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { expanded[id] = !open }) {
                                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Collapse $label" else "Expand $label")
                            }
                        }
                    }
                    if (open) items(items, key = { it.id }) { f ->
                        val on = f.id !in unticked
                        CheckRow(ToggleableState(on), onClick = { setAll(listOf(f), !on) }, modifier = Modifier.padding(start = 24.dp)) {
                            Text(f.name.ifBlank { "Unnamed" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = fileName.isNotEmpty() && (raw || picked > 0),
                onClick = { if (raw) onDownloadRaw?.invoke(fileName) else onDownload(fileName, kml, features.filter { it.id !in unticked }) },
            ) { Text("Download") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val KML = 0
private const val GPX = 1
private const val RAW = 2

/** A checkbox and its label as one tap target, read by TalkBack as one checkbox. */
@Composable
private fun CheckRow(state: ToggleableState, onClick: () -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).triStateToggleable(state, role = Role.Checkbox, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(state = state, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
        label()
    }
}

private fun toggleState(picked: Int, total: Int) = when (picked) {
    0 -> ToggleableState.Off
    total -> ToggleableState.On
    else -> ToggleableState.Indeterminate
}
