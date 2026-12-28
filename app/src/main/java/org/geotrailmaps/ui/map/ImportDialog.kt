package org.geotrailmaps.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.geotrailmaps.data.ImportContents

/** Asked once a file has been read, before anything in it is kept: whether it goes with the open map, called [map], or all maps. */
@Composable
fun ImportDialog(contents: ImportContents, map: String, allMapsAtFirst: Boolean, onImport: (allMaps: Boolean) -> Unit, onDismiss: () -> Unit) {
    var allMaps by remember { mutableStateOf(allMapsAtFirst) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import this file?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(contents.summary)
                KeepWithRow(KeepWith(map, allMaps, canBeOnAllMaps = true) { allMaps = it })
                contents.note(allMaps)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { onImport(allMaps) }) { Text("Import") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
