package org.geotrailmaps.ui.map

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.Units
import org.geotrailmaps.live.Alert
import org.geotrailmaps.live.AlertKind
import org.geotrailmaps.live.AlertRepeat
import org.geotrailmaps.live.LiveChecks
import org.geotrailmaps.live.RecentEvent
import kotlin.math.roundToInt

/** A Feature with its Alert; [everywhere] if it's in a global layer, so it doesn't depend on the map. */
data class FeatureAlert(val feature: Feature, val alert: Alert, val everywhere: Boolean)

/** In a Feature's sheet: opens the Alert editor. */
@Composable
fun AlertRow(alert: Alert?, alertsOn: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Notifications, null, tint = if (alert?.on == true && alertsOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            when {
                alert == null -> "Add alert"
                alert.canFire(System.currentTimeMillis()) ->
                    "Alert: ${alert.kind.label.lowercase()} · ${repeatText(alert)}" + if (alertsOn) "" else " (all alerts are off)"
                else -> "Alert: off"
            },
            Modifier.weight(1f),
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
}

@Composable
private fun repeatText(alert: Alert): String {
    val until = alert.until
    if (alert.repeat != AlertRepeat.UNTIL || until == null) return alert.repeat.label.lowercase()
    return "until " + DateUtils.formatDateTime(LocalContext.current, until, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AlertEditor(
    feature: Feature,
    /** Null to add one. */
    alert: Alert?,
    everywhere: Boolean,
    units: Units,
    onSave: (Alert) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val start = alert ?: Alert()
    val now = remember { System.currentTimeMillis() }
    var kind by remember { mutableStateOf(start.kind) }
    var repeat by remember { mutableStateOf(start.repeat) }
    // On the hour, about a day ahead, unless one was set that hasn't passed.
    var until by remember { mutableStateOf(start.until?.takeIf { it > now } ?: ((now / HOUR_MS + 25) * HOUR_MS)) }
    val perUnit = if (units == Units.METRIC) 1.0 else Formats.METERS_PER_FOOT
    var distance by remember { mutableStateOf((start.distance / perUnit).roundToInt().toString()) }
    val meters = distance.toIntOrNull()?.let { (it * perUnit).roundToInt() }?.takeIf { it in ALERT_METERS }
    val point = feature.type == FeatureType.POINT
    val untilPassed = repeat == AlertRepeat.UNTIL && until <= now

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text("Alert for ${feature.name}", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (everywhere) "Works everywhere" else "Works when this map was the last one opened",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column {
                Text("Buzz when you", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in AlertKind.entries) FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.label) })
                }
            }
            if (point) {
                OutlinedTextField(
                    value = distance,
                    onValueChange = { text -> distance = text.filter(Char::isDigit).take(6) },
                    label = { Text(if (units == Units.METRIC) "Distance (m)" else "Distance (ft)") },
                    isError = meters == null,
                    supportingText = if (meters == null) ({
                        Text("From ${Formats.distance(ALERT_METERS.first.toDouble(), units)} to ${Formats.distance(ALERT_METERS.last.toDouble(), units)}")
                    }) else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Column {
                Text("How often", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (r in AlertRepeat.entries) FilterChip(selected = repeat == r, onClick = { repeat = r }, label = { Text(r.label) })
                }
                if (repeat == AlertRepeat.UNTIL) {
                    TimeRow(until) { until = it }
                    if (untilPassed) Text("That time has passed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (kind != AlertKind.LEAVE) {
                Text(
                    "If you're already there, arriving waits until you've left and come back.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Wraps onto more lines with large fonts.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically) {
                if (alert != null) {
                    TextButton(onClick = onRemove, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(
                    enabled = (!point || meters != null) && !untilPassed,
                    // Saving also turns it back on.
                    onClick = {
                        onSave(Alert(kind = kind, repeat = repeat, until = until.takeIf { repeat == AlertRepeat.UNTIL }, distance = meters ?: start.distance))
                    },
                ) { Text("Save") }
            }
        }
    }
}

/** The Alert editor for [feature] (null when closed), then whether to turn Alerts on if they're off. */
@Composable
fun AlertEditing(feature: Feature?, everywhere: Boolean, settings: Settings, controls: RecordingControls, onClose: () -> Unit) {
    val alerts by LiveChecks.alerts.collectAsState()
    val units by settings.units.collectAsState()
    var asking by remember { mutableStateOf(false) }
    if (feature != null) key(feature.id) {
        AlertEditor(
            feature, alerts[feature.id], everywhere, units,
            onSave = {
                LiveChecks.setAlert(feature.id, it)
                asking = !settings.alertsOn.value
                onClose()
            },
            onRemove = { LiveChecks.setAlert(feature.id, null); onClose() },
            onDismiss = onClose,
        )
    }
    if (asking) TurnAlertsOnDialog(onTurnOn = { asking = false; controls.setAlertsOn(true) }, onDismiss = { asking = false })
}

/** Saving an Alert while they're all off. */
@Composable
private fun TurnAlertsOnDialog(onTurnOn: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Turn alerts on?") },
        text = { Text("The alert is saved, but alerts are off. While they're on, the app checks your location in the background.") },
        confirmButton = { TextButton(onClick = onTurnOn) { Text("Turn on") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

/** Over the map: the main switch, the Alerts that can fire from here, and recent events. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(
    on: Boolean,
    alerts: List<FeatureAlert>,
    recent: List<RecentEvent>,
    units: Units,
    onTurn: (Boolean) -> Unit,
    onTurnAlert: (FeatureAlert, Boolean) -> Unit,
    onEdit: (FeatureAlert) -> Unit,
    onShow: (RecentEvent) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(
        Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Alerts") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item {
                ListItem(
                    headlineContent = { Text("All alerts") },
                    supportingContent = { Text("While they're on, the app checks your location in the background.") },
                    trailingContent = { Switch(checked = on, onCheckedChange = null) },
                    colors = if (on) ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        headlineColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        supportingColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) else ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.toggleable(on, role = Role.Switch, onValueChange = onTurn),
                )
            }
            section("This map", alerts.filter { !it.everywhere }, "No alerts on this map. To add one, tap a feature on the map.", units, onTurnAlert, onEdit)
            section("Everywhere", alerts.filter { it.everywhere }, "Alerts on features in layers shown on all maps work everywhere.", units, onTurnAlert, onEdit)
            item {
                HorizontalDivider(Modifier.padding(top = 12.dp))
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Title("Recent", Modifier.weight(1f))
                    if (recent.isNotEmpty()) TextButton(onClick = onClear) { Text("Clear") }
                }
            }
            if (recent.isEmpty()) item { Hint("Alerts and live route events are listed here.") }
            items(recent) { e ->
                ListItem(
                    headlineContent = { Text(e.text) },
                    supportingContent = { Text(DateUtils.getRelativeDateTimeString(LocalContext.current, e.time, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString()) },
                    modifier = if (e.at != null) Modifier.clickable(onClickLabel = "Show on the map") { onShow(e) } else Modifier,
                )
            }
        }
    }
}

private fun LazyListScope.section(
    title: String,
    alerts: List<FeatureAlert>,
    empty: String,
    units: Units,
    onTurn: (FeatureAlert, Boolean) -> Unit,
    onEdit: (FeatureAlert) -> Unit,
) {
    item { Title(title, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)) }
    if (alerts.isEmpty()) item { Hint(empty) }
    items(alerts, key = { it.feature.id }) { a ->
        ListItem(
            headlineContent = { Text(a.feature.name) },
            supportingContent = {
                val near = if (a.feature.type == FeatureType.POINT) ", " + Formats.distance(a.alert.distance.toDouble(), units) else ""
                val kind = if (a.alert.kind == AlertKind.BOTH) "Arrive and leave" else a.alert.kind.label
                Text("$kind$near · ${repeatText(a.alert)}")
            },
            trailingContent = {
                Switch(
                    checked = a.alert.canFire(System.currentTimeMillis()),
                    onCheckedChange = { onTurn(a, it) },
                    modifier = Modifier.semantics { contentDescription = "Alert for ${a.feature.name}" },
                )
            },
            modifier = Modifier.clickable(onClickLabel = "Edit alert") { onEdit(a) },
        )
    }
}

@Composable
private fun Title(text: String, modifier: Modifier) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = modifier)

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

private const val HOUR_MS = 3_600_000L
/** How close to a point its Alert can be set to (m). */
private val ALERT_METERS = 10..100_000
