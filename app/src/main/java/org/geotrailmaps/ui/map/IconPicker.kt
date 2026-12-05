package org.geotrailmaps.ui.map

import android.graphics.Paint
import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.geotrailmaps.data.PointIcons

private val SLOT = 48.dp

/** Emoji sized in dp so they fit their fixed slots at any font scale. */
@Composable
private fun dpSp(size: Dp) = with(LocalDensity.current) { size.toSp() }

/**
 * A feature's icon: none, the icons used most recently (as many as fit on one line, with this
 * feature's own first if it isn't among them), and a button to choose another.
 */
@Composable
fun IconRow(icon: String?, recent: List<String>, onSelect: (String?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    // The last couple picked in this sheet, then the point's own icon, go first and stay, so
    // choosing between them never shifts the row under your finger.
    val initial = remember { icon }
    val picked = remember { mutableStateListOf<String>() }
    if (choosing) IconPickerDialog(
        onPick = {
            choosing = false
            picked.remove(it); picked.add(0, it)
            // A couple at most, so the recent icons still fit beside them.
            while (picked.size > 2) picked.removeAt(picked.lastIndex)
            onSelect(it)
        },
        onDismiss = { choosing = false },
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Less the "no icon" and "choose" slots.
        val room = ((maxWidth / SLOT).toInt() - 2).coerceAtLeast(0)
        val shown = (picked + listOfNotNull(initial) + recent).distinct().take(room)
        Row(Modifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            Slot(selected = icon == null, description = "No icon", onClick = { onSelect(null) }) {
                Icon(Icons.Filled.Block, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for (e in shown) {
                Slot(selected = e == icon, description = e, onClick = { onSelect(e) }) { Text(e, fontSize = dpSp(22.dp)) }
            }
            Box(
                Modifier.size(SLOT).semantics { contentDescription = "Choose another icon" }
                    .clickable(role = Role.Button) { choosing = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.AddReaction, null, tint = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun Slot(selected: Boolean, description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(SLOT).selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).clearAndSetSemantics {}.then(
                if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                    .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                else Modifier,
            ),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

private fun isEmoji(cp: Int) = UCharacter.hasBinaryProperty(cp, UProperty.EMOJI)
private fun isEmojiPresentation(cp: Int) = UCharacter.hasBinaryProperty(cp, UProperty.EMOJI_PRESENTATION)

/** Every single-character emoji this phone can draw, with its Unicode name. Slow-ish: built once, off the main thread. */
private val deviceEmoji: List<Pair<String, String>> by lazy {
    val paint = Paint()
    (0x203C..0x1FAFF).mapNotNull { cp ->
        // Components (skin tones, flag letters, keycap parts) aren't emoji by themselves.
        if (!isEmoji(cp) || UCharacter.hasBinaryProperty(cp, UProperty.EMOJI_COMPONENT)) return@mapNotNull null
        val s = String(Character.toChars(cp))
        // Drawn as text by default (e.g. ⛰): asked to draw as an emoji, as the keyboard does.
        val icon = if (isEmojiPresentation(cp)) s else s + "\uFE0F"
        val name = UCharacter.getName(cp) ?: return@mapNotNull null
        if (paint.hasGlyph(icon)) icon to name else null
    }
}

/** Search by name or keyword, an emoji from the keyboard (or pasted), or one of the suggestions. Picking closes it. */
@Composable
fun IconPickerDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose an icon") },
        text = {
            // Held while the keyboard is still composing (e.g. romaji on its way to kana), so only
            // finished input is picked.
            var draft by remember { mutableStateOf(TextFieldValue("")) }
            // Null until it's ready; meanwhile searches find the suggestions by their keywords.
            val named by produceState<List<Pair<String, String>>?>(null) { value = withContext(Dispatchers.Default) { deviceEmoji } }
            val results = remember(draft.text, named) { PointIcons.search(draft.text, named.orEmpty()) }
            Column {
                OutlinedTextField(
                    draft, { v -> draft = v; if (v.composition == null) PointIcons.typed(v.text, ::isEmoji, ::isEmojiPresentation)?.let(onPick) },
                    label = { Text("Search, or type any emoji") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                if (results.isEmpty() && named != null) Text("No matching icons", Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyVerticalGrid(GridCells.Adaptive(SLOT), Modifier.fillMaxWidth().heightIn(max = 260.dp).padding(top = 12.dp)) {
                    items(results) { e ->
                        Box(
                            Modifier.size(SLOT).clickable(onClickLabel = "Use $e", role = Role.Button) { onPick(e) },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = dpSp(24.dp)) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
