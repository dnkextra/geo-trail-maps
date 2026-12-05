package org.geotrailmaps.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.geotrailmaps.data.PointIcons

// Fixed sizes, so a toggle's width can be worked out before it's drawn: only its count's text varies.
private val EMOJI = 18.dp
private val PAD = 6.dp
private val INNER_GAP = 2.dp
/** Between toggles. */
val TOGGLE_GAP = 4.dp

private val shape = RoundedCornerShape(8.dp)

private fun PointIcons.Usage.label() = if (shown == 0 || allShown) "$count" else "$shown/$count"

/** Works out how wide each toggle (and a "+N" one) will be, at the current font size. */
class ToggleWidths(private val measure: (String) -> Float, private val fixed: Float, private val pad: Float) {
    fun of(u: PointIcons.Usage) = fixed + measure(u.label())
    /** As wide as [u]'s toggle gets, with some of them shown. */
    fun widest(u: PointIcons.Usage) = fixed + measure(if (u.count == 1) "1" else "${u.count}/${u.count}")
    fun more(n: Int) = pad + measure("+$n")
}

@Composable
fun rememberToggleWidths(): ToggleWidths {
    val measurer = rememberTextMeasurer()
    val style = countStyle()
    val density = LocalDensity.current
    return remember(measurer, style, density) {
        with(density) {
            ToggleWidths(
                measure = { measurer.measure(it, style).size.width.toFloat() },
                fixed = (PAD * 2 + EMOJI + INNER_GAP).toPx(),
                pad = (PAD * 2).toPx(),
            )
        }
    }
}

@Composable
private fun countStyle(): TextStyle = MaterialTheme.typography.labelMedium

/**
 * Shows or hides everything with [u]'s icon in [layerName]. Filled when all are shown, filled
 * in part when some are (with how many), and outlined with the icon greyed when none are.
 */
@Composable
fun IconToggle(u: PointIcons.Usage, layerName: String, onToggle: () -> Unit) {
    val state = when {
        u.allShown -> ToggleableState.On
        u.shown == 0 -> ToggleableState.Off
        else -> ToggleableState.Indeterminate
    }
    val fill = MaterialTheme.colorScheme.secondaryContainer
    val background = when (state) {
        ToggleableState.On -> Modifier.background(fill, shape)
        ToggleableState.Off -> Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
        // Filled as far as the share shown.
        ToggleableState.Indeterminate -> {
            val f = u.shown.toFloat() / u.count
            Modifier.border(1.dp, fill, shape).background(Brush.horizontalGradient(0f to fill, f to fill, f to Color.Transparent, 1f to Color.Transparent), shape)
        }
    }
    // A full-height touch target around the smaller pill.
    Box(
        Modifier.heightIn(min = 48.dp)
            .triStateToggleable(state, role = Role.Checkbox, onClick = onToggle)
            .semantics {
                contentDescription = "Show ${u.icon} in $layerName, ${countText(u.count)}"
                if (state == ToggleableState.Indeterminate) stateDescription = "${u.shown} of ${u.count} shown"
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.clip(shape).then(background).padding(horizontal = PAD, vertical = 3.dp).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(INNER_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val off = state == ToggleableState.Off
            Box(Modifier.size(EMOJI).alpha(if (off) 0.4f else 1f), contentAlignment = Alignment.Center) {
                Text(u.icon, fontSize = with(LocalDensity.current) { (EMOJI * 0.8f).toSp() }, maxLines = 1)
            }
            Text(
                u.label(),
                style = countStyle(),
                color = if (off) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSecondaryContainer,
                textDecoration = if (off) TextDecoration.LineThrough else null,
                maxLines = 1,
            )
        }
    }
}

/** Stands for [n] icons that didn't fit on the line: opens the layer, where they all are. */
@Composable
fun MoreIconsToggle(n: Int, layerName: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "Open") { onClick() }
            .semantics { contentDescription = "$n more icons in $layerName" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "+$n",
            style = countStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .padding(horizontal = PAD, vertical = 4.dp).clearAndSetSemantics {},
        )
    }
}

/** A [Dp] in pixels. */
internal fun Dp.px(density: androidx.compose.ui.unit.Density) = with(density) { toPx() }
