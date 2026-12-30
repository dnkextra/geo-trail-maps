package org.geotrailmaps.ui.map

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import org.geotrailmaps.geo.LatLon
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.geotrailmaps.HiddenWhileLocked
import org.geotrailmaps.data.Feature
import org.geotrailmaps.data.FeatureType
import org.geotrailmaps.data.Formats
import org.geotrailmaps.data.AlertsWhen
import org.geotrailmaps.data.MapEntry
import org.geotrailmaps.data.MapLibrary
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

/** Another map's Alerts near the open one, [on] or off together. */
class MapAlerts(val map: MapEntry, val on: Boolean, val alerts: List<FeatureAlert>)

/** In a Feature's sheet: opens the Alert editor. [offFor]: the name of the map it's kept with, if that map's Alerts are off. */
@Composable
fun AlertRow(alert: Alert?, alertsWhen: AlertsWhen, offFor: String?, onClick: () -> Unit) {
    val alertsOn = alertsWhen != AlertsWhen.OFF
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Notifications, null, tint = if (alert?.on == true && alertsOn && offFor == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            when {
                alert == null -> "Add alert"
                alert.canFire(System.currentTimeMillis()) ->
                    "Alert: ${alert.kind.summary.lowercase()} · ${repeatText(alert)}" + when {
                        !alertsOn -> " (all alerts are off)"
                        offFor != null -> " (alerts are off for \"$offFor\")"
                        alertsWhen == AlertsWhen.WHILE_ACTIVE -> " (only while recording or navigating)"
                        else -> ""
                    }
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

/** While a point's Alert is edited: the point, and how close counts as there (m), for the map to draw. */
val editingRadius = MutableStateFlow<Pair<LatLon, Int>?>(null)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AlertEditor(
    feature: Feature,
    /** Null to add one. */
    alert: Alert?,
    /** The map it's kept with; null for all maps. */
    map: MapEntry?,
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
    // The map shows how far that is around the point.
    LaunchedEffect(point, meters) { editingRadius.value = if (point && meters != null) feature.points.first() to meters else null }
    DisposableEffect(Unit) { onDispose { editingRadius.value = null } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text("Alert for ${feature.name}", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (map == null) "Works everywhere" else "Works whichever map is open, unless alerts are off for \"${map.name}\"",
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

/**
 * The Alert editor for [feature] (null when closed), then whether to turn Alerts on if they're
 * off, for all maps or for [map], the one it's kept with (null if it's in a global layer).
 */
@Composable
fun AlertEditing(feature: Feature?, map: MapEntry?, settings: Settings, controls: RecordingControls, onClose: () -> Unit) {
    val alerts by LiveChecks.alerts.collectAsState()
    val units by settings.units.collectAsState()
    /** Asking whether to turn Alerts on, after one was saved. */
    var asking by remember { mutableStateOf(false) }
    /** The map the one just saved is kept with; null for a global layer's. */
    var saved by remember { mutableStateOf<MapEntry?>(null) }
    var explaining by remember { mutableStateOf(false) }
    // A choice waiting for precise location counts as made: it's set once that's allowed.
    fun allOff() = settings.alertsWhen.value == AlertsWhen.OFF && controls.pendingAlertsWhen == null
    fun askIfOff() {
        if (allOff() || saved?.id in settings.alertsOffMaps.value) asking = true
    }
    if (feature != null) key(feature.id) {
        AlertEditor(
            feature, alerts[feature.id], map, units,
            onSave = {
                LiveChecks.setAlert(feature.id, it.copy(map = map?.id))
                // The first one that could keep using GPS for as long as it's on.
                explaining = it.until == null && settings.alertsWhen.value != AlertsWhen.WHILE_ACTIVE && !settings.alertBatteryShown
                saved = map
                if (!explaining) askIfOff()
                onClose()
            },
            onRemove = { LiveChecks.setAlert(feature.id, null); onClose() },
            onDismiss = onClose,
        )
    }
    if (explaining) {
        // Choosing when they work turns them on, if they were off.
        fun choose(whenOn: AlertsWhen) {
            settings.alertBatteryShown = true
            controls.setAlertsWhen(whenOn)
            explaining = false
            askIfOff()
        }
        // Like the route notice, only its buttons close it.
        AlertBatteryDialog(units, choosing = true, onDismiss = {}) {
            TextButton(onClick = { choose(AlertsWhen.ANY_TIME) }) { Text("Always on") }
            TextButton(onClick = { choose(AlertsWhen.WHILE_ACTIVE) }) { Text("While recording or navigating") }
        }
    }
    if (asking) {
        val allOff = allOff()
        val offMap = saved?.takeIf { it.id in settings.alertsOffMaps.value }
        fun turnOn(whenOn: AlertsWhen?) {
            asking = false
            if (offMap != null) LiveChecks.setMapAlertsOn(offMap.id, true)
            if (whenOn != null) controls.setAlertsWhen(whenOn)
        }
        TurnAlertsOnDialog(
            text = when {
                allOff && offMap != null -> "The alert is saved, but alerts are off in Settings and for \"${offMap.name}\". This turns both on. Always on, the app checks your location in the background whenever an alert could go off."
                allOff -> "The alert is saved, but alerts are off. Always on, the app checks your location in the background whenever an alert could go off."
                else -> "The alert is saved, but alerts are off for \"${offMap?.name}\"."
            },
            onDismiss = { asking = false },
        ) {
            if (allOff) {
                TextButton(onClick = { turnOn(AlertsWhen.WHILE_ACTIVE) }) { Text("While recording or navigating") }
                TextButton(onClick = { turnOn(AlertsWhen.ANY_TIME) }) { Text("Always on") }
            } else {
                TextButton(onClick = { turnOn(null) }) { Text("Turn on") }
            }
        }
    }
}

/** Saving an Alert that can't go off. [buttons] turn them on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TurnAlertsOnDialog(text: String, onDismiss: () -> Unit, buttons: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Turn proximity alerts on?") },
        text = { Text(text) },
        // Wraps onto more lines with large fonts.
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Not now") }
                buttons()
            }
        },
    )
}

/** How Alerts use battery, and how to use less: before the first with no end time, and from Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertBatteryDialog(units: Units, choosing: Boolean, onDismiss: () -> Unit, buttons: @Composable () -> Unit) {
    val (near, mid, far, veryFar) = if (units == Units.METRIC) listOf("4 km", "10 km", "60 km", "300 km") else listOf("2.5 miles", "6 miles", "37 miles", "190 miles")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Proximity alerts and battery") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("An alert with no end time can keep using GPS for days. How much depends on how close you are to the edge of any alert, even if you're inside it. The closest one matters most:")
                Text(
                    "• Within $near: GPS stays on while you move, like recording a track. That can use a lot of your battery in a day.\n" +
                        "• Still for 5 minutes: about every 10 minutes, or less often if you're far away. Moving around at home can keep GPS on.\n" +
                        "• Further away: about every 5 minutes at $mid, 30 minutes from $far, and 2 hours from $veryFar.\n" +
                        "• Where GPS can't find you, such as indoors, checks take longer and use more.",
                )
                Text("To use less:", style = MaterialTheme.typography.titleSmall)
                Text(
                    "• Set alerts to work only while recording or navigating. Recording and navigating keep GPS on anyway, so alerts add little.\n" +
                        "• Use Until… to give an alert an end time.\n" +
                        "• Turn off alerts near where you spend your time. One near home usually costs the most.\n" +
                        "• Turn all alerts off when you don't need them.",
                )
                if (choosing) {
                    Text("When should alerts work?", style = MaterialTheme.typography.titleSmall)
                    Text("You can change this, or read it again, in Settings.")
                }
            }
        },
        // Wraps onto more lines with large fonts.
        confirmButton = { FlowRow(horizontalArrangement = Arrangement.End) { buttons() } },
    )
}

/** Over the map: a switch for this map's Alerts, those that can fire from here, with a switch for each map near it that has any, and recent events. Settings that apply everywhere are only linked to. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(
    /** This map's name, and whether its own Alerts are on. */
    map: String,
    mapOn: Boolean,
    /** When all Alerts work, in Settings. */
    alertsWhen: AlertsWhen,
    /** Kept with this map. */
    here: List<FeatureAlert>,
    /** Kept with all maps. */
    everywhere: List<FeatureAlert>,
    /** Kept with other maps, near this one. */
    nearby: List<MapAlerts>,
    /** Without the Live Route's, which are in its details. */
    recent: List<RecentEvent>,
    units: Units,
    /** Turns a map's Alerts on or off, by its id; null for this one. */
    onTurnMap: (String?, Boolean) -> Unit,
    onSettings: () -> Unit,
    onTurnAlert: (FeatureAlert, Boolean) -> Unit,
    onEdit: (FeatureAlert) -> Unit,
    onShow: (RecentEvent) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    HiddenWhileLocked(onBack)
    BackHandler(onBack = onBack)
    Scaffold(
        Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Proximity alerts") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item { MapAlertsSwitch(map, mapOn) { onTurnMap(null, it) } }
            item {
                ListItem(
                    headlineContent = { Text("Alert settings for all maps") },
                    supportingContent = {
                        if (alertsWhen == AlertsWhen.OFF) Text("All alerts are off", color = MaterialTheme.colorScheme.error)
                        else Text(alertsWhen.label)
                    },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    modifier = Modifier.clickable(role = Role.Button, onClick = onSettings),
                )
            }
            section("This map", here, "No alerts on features kept with this map. To add one, tap a feature on the map.", units, onTurnAlert, onEdit)
            section("Everywhere", everywhere, "Alerts on features kept with all maps work everywhere. No map's switch changes them.", units, onTurnAlert, onEdit)
            for (m in nearby) section("From ${m.map.name}", m.alerts, "", units, onTurnAlert, onEdit) {
                MapAlertsSwitch(m.map.name, m.on) { onTurnMap(m.map.id, it) }
            }
            item {
                HorizontalDivider(Modifier.padding(top = 12.dp))
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Title("Recent", Modifier.weight(1f))
                    if (recent.isNotEmpty()) TextButton(onClick = onClear) { Text("Clear") }
                }
            }
            if (recent.isEmpty()) item { Hint("Alerts that go off are listed here.") }
            items(recent) { e ->
                ListItem(
                    headlineContent = { Text(e.text) },
                    supportingContent = { Text(eventTime(e)) },
                    trailingContent = if (e.at != null) ({ Icon(Icons.Filled.Place, null) }) else null,
                    modifier = if (e.at != null) Modifier.clickable(onClickLabel = "Show on the map") { onShow(e) } else Modifier,
                )
            }
        }
    }
}

/** Every map's Alerts, which all work whichever map is open, grouped by map; from My Maps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllAlertsScreen(library: MapLibrary, maps: List<MapEntry>, settings: Settings, controls: RecordingControls, onBack: () -> Unit) {
    HiddenWhileLocked(onBack)
    BackHandler(onBack = onBack)
    val alerts by LiveChecks.alerts.collectAsState()
    val global by library.global.collectAsState()
    val offMaps by settings.alertsOffMaps.collectAsState()
    val alertsWhen by settings.alertsWhen.collectAsState()
    val units by settings.units.collectAsState()
    var editing by remember { mutableStateOf<FeatureAlert?>(null) }
    val everywhere = remember(alerts, global) { global.features.mapNotNull { f -> alerts[f.id]?.let { FeatureAlert(f, it, true) } } }
    // Only maps with Alerts are loaded, as for checking them.
    val byMap = remember(alerts, global, maps) {
        val ids = global.features.mapTo(HashSet()) { it.id }
        val wanted = alerts.filter { (id, a) -> id !in ids && a.map != null }.entries.groupBy { it.value.map!! }
        maps.filter { it.id in wanted }.sortedBy { it.name.lowercase() }.map { m ->
            val features = library.loadFeatures(m.id).features.associateBy { it.id }
            m to wanted.getValue(m.id).mapNotNull { (id, a) -> features[id]?.let { FeatureAlert(it, a, false) } }
        }
    }
    val unplaced = alerts.count { (id, a) -> a.map == null && global.features.none { it.id == id } }
    Scaffold(
        Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Proximity alerts") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item {
                Hint(
                    if (alertsWhen == AlertsWhen.OFF) "All alerts are off in Settings."
                    else "${alertsWhen.label}. Every map's alerts work whichever map is open, unless that map's alerts are off.",
                )
            }
            val turn = { a: FeatureAlert, on: Boolean ->
                // One whose time is up needs a new time first.
                if (on && a.alert.expired(System.currentTimeMillis())) editing = a else LiveChecks.setAlert(a.feature.id, a.alert.copy(on = on))
            }
            if (everywhere.isNotEmpty()) section("Everywhere", everywhere, "", units, turn, onEdit = { editing = it })
            for ((m, list) in byMap) {
                section(m.name, list, "", units, turn, onEdit = { editing = it }) {
                    MapAlertsSwitch(m.name, m.id !in offMaps) { LiveChecks.setMapAlertsOn(m.id, it) }
                }
            }
            if (everywhere.isEmpty() && byMap.isEmpty() && unplaced == 0) item { Hint("No alerts yet. To add one, open a map and tap a feature.") }
            if (unplaced > 0) item { Hint("${if (unplaced == 1) "1 alert" else "$unplaced alerts"} saved before alerts knew their map: open its map to list it here.") }
        }
    }
    // Always there, as asking to turn Alerts on comes after the editor closes.
    val a = editing
    AlertEditing(a?.feature, a?.takeIf { !it.everywhere }?.let { e -> maps.find { it.id == e.alert.map } }, settings, controls) { editing = null }
}

/** Short, such as "5 min. ago". */
fun eventAge(e: RecentEvent): String =
    DateUtils.getRelativeTimeSpanString(e.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()

@Composable
private fun eventTime(e: RecentEvent): String =
    DateUtils.getRelativeDateTimeString(LocalContext.current, e.time, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString()

/** Turns the Alerts on features kept with [map] on or off together: the same wherever it's offered. */
@Composable
private fun MapAlertsSwitch(map: String, on: Boolean, onTurn: (Boolean) -> Unit) = ListItem(
    headlineContent = { Text("Alerts kept with $map") },
    supportingContent = { Text("Turns them all on or off, whichever map is open. Each one's own switch stays as it is.") },
    trailingContent = { Switch(checked = on, onCheckedChange = null) },
    modifier = Modifier.toggleable(on, role = Role.Switch, onValueChange = onTurn),
)

private fun LazyListScope.section(
    title: String,
    alerts: List<FeatureAlert>,
    empty: String,
    units: Units,
    onTurn: (FeatureAlert, Boolean) -> Unit,
    onEdit: (FeatureAlert) -> Unit,
    /** A row above them. */
    header: (@Composable () -> Unit)? = null,
) {
    item { Title(title, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)) }
    if (header != null) item { header() }
    if (alerts.isEmpty()) item { Hint(empty) }
    items(alerts, key = { it.feature.id }) { a ->
        ListItem(
            headlineContent = { Text(a.feature.name) },
            supportingContent = {
                val near = if (a.feature.type == FeatureType.POINT) ", " + Formats.distance(a.alert.distance.toDouble(), units) else ""
                Text("${a.alert.kind.summary}$near · ${repeatText(a.alert)}")
            },
            // The row opens it; past the line, the switch turns it on or off.
            trailingContent = {
                Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    VerticalDivider()
                    Switch(
                        checked = a.alert.canFire(System.currentTimeMillis()),
                        onCheckedChange = { onTurn(a, it) },
                        modifier = Modifier.semantics { contentDescription = "Alert for ${a.feature.name}" },
                    )
                }
            },
            modifier = Modifier.clickable(onClickLabel = "Edit alert") { onEdit(a) },
        )
    }
}

@Composable
private fun Title(text: String, modifier: Modifier) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = modifier.semantics { heading() })

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

private const val HOUR_MS = 3_600_000L
/** How close to a point its Alert can be set to (m). */
private val ALERT_METERS = 10..100_000
