package org.geotrailmaps.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.Units
import org.geotrailmaps.geo.TrailRoute
import org.geotrailmaps.ui.theme.MapStyle

/**
 * Navigate's Stops, over the top of the map, like a satnav's list of where a route goes: each
 * with how far it is from the one before, a way to move it earlier or later, and to remove it.
 * Tapping one picks it, so the next tap on the map moves it. Folds away to show more map.
 */
@Composable
fun PlanStopsCard(
    plan: RoutePlan,
    fromMe: Boolean,
    /** The last Stop is the end even when it's the only one: the route starts where you are. */
    endsAtLast: Boolean,
    /** Found for the Stops as they are now, to say how far apart they are; null until then. */
    route: TrailRoute?,
    selected: Int?,
    folded: Boolean,
    units: Units,
    onSelect: (Int?) -> Unit,
    onReorder: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onReverse: () -> Unit,
    onFold: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = plan.size
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (count == 1) "1 stop" else "$count stops",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (count >= 2) {
                    IconButton(onClick = onReverse) { Icon(Icons.Filled.SwapVert, "Reverse the stops") }
                }
                IconButton(onClick = { onFold(!folded) }) {
                    Icon(if (folded) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess, if (folded) "Show the stops" else "Hide the stops")
                }
            }
            if (folded) return@Column
            // Scrolls with many Stops, so the map stays in view, in landscape too.
            val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.3f).dp.coerceAtMost(240.dp)
            Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
                if (fromMe) Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.MyLocation, null, Modifier.size(18.dp), tint = MapStyle.locationDot)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("Your location", style = MaterialTheme.typography.bodyLarge)
                }
                // How far along the route each of its points is: where you are first, if it's from you.
                val along = route?.stops
                val first = if (fromMe) 1 else 0
                for (i in 0 until count) {
                    val isSelected = i == selected
                    val name = planStopName(plan, i)
                    val leg = along?.let { a -> (i + first).takeIf { it in 1 until a.size }?.let { a[it] - a[it - 1] } }
                    val note = when {
                        isSelected -> "Tap the map to move it here"
                        leg != null -> Formats.distance(leg, units) + if (i == 0) " from you" else " from stop $i"
                        i == 0 && !fromMe -> "Start"
                        else -> null
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClickLabel = if (isSelected) "Keep it here" else "Move it") { onSelect(i.takeIf { !isSelected }) }
                            .semantics {
                                this.selected = isSelected
                                if (i == count - 1 && (count > 1 || endsAtLast)) stateDescription = "The end"
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StopBadge(i, count, isSelected, endsAtLast)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                plan.stops[i].name?.takeIf { it.isNotBlank() } ?: name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onReorder(i, -1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Move $name earlier") }
                        IconButton(onClick = { onReorder(i, 1) }, enabled = i < count - 1) { Icon(Icons.Filled.KeyboardArrowDown, "Move $name later") }
                        IconButton(onClick = { onRemove(i) }) { Icon(Icons.Filled.Close, "Remove $name") }
                    }
                }
            }
            Spacer(Modifier.size(4.dp))
        }
    }
}

/** Stop [i]'s number, in its colour on the map. */
@Composable
private fun StopBadge(i: Int, count: Int, selected: Boolean, endsAtLast: Boolean) {
    Box(
        Modifier.size(24.dp)
            .background(if (selected) MapStyle.stopSelected else Color.White, CircleShape)
            .padding(2.dp)
            .background(stopColor(i, count, endsAtLast = endsAtLast), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("${i + 1}", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
    }
}
