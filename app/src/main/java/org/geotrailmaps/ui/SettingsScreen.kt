package org.geotrailmaps.ui

import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.geotrailmaps.live.buzz
import org.geotrailmaps.live.Buzz
import org.geotrailmaps.data.AlertsWhen
import org.geotrailmaps.data.BuzzSwitch
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Slider
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.text.format.DateUtils
import org.geotrailmaps.data.FolderBackup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import org.geotrailmaps.data.CoordinateFormat
import org.geotrailmaps.data.Formats
import org.geotrailmaps.HiddenWhileLocked
import org.geotrailmaps.data.Settings
import org.geotrailmaps.data.TrackAccuracy
import org.geotrailmaps.data.Units
import org.geotrailmaps.geo.LatLon
import org.geotrailmaps.render.BasemapSource
import org.geotrailmaps.render.CustomBasemap
import org.geotrailmaps.render.Tile
import org.geotrailmaps.ui.map.AlertBatteryDialog
import org.geotrailmaps.ui.map.rememberRecordingControls
import java.util.UUID

/** Every setting that isn't just for one map, route or Alert. [atAlerts]: opens scrolled to the Alerts section. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: Settings, onRequestLocationPermission: () -> Unit, atAlerts: Boolean = false, onBack: () -> Unit) {
    HiddenWhileLocked(onBack)
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    if (showLicenses) {
        LicensesScreen(onBack = { showLicenses = false })
        return
    }
    BackHandler(onBack = onBack)
    val format by settings.coordinateFormat.collectAsState()
    val units by settings.units.collectAsState()
    val trackAccuracy by settings.trackAccuracy.collectAsState()
    val reopenLastMap by settings.reopenLastMap.collectAsState()
    val useWhileLocked by settings.useWhileLocked.collectAsState()
    val showNearby by settings.showNearby.collectAsState()
    val googleBackup by settings.googleBackup.collectAsState()
    val defaultBasemap by settings.defaultBasemap.collectAsState()
    val basemaps by settings.basemaps.collectAsState()
    val customBasemaps by settings.customBasemaps.collectAsState()
    var adding by rememberSaveable { mutableStateOf(false) }
    // The id, so the dialog survives rotation.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = customBasemaps.firstOrNull { it.id == editingId }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // Turning Alerts on can need permissions.
    val controls = rememberRecordingControls(
        showMessage = { text, duration -> scope.launch { snackbar.showSnackbar(text, duration = duration) } },
        onRequestLocationPermission = onRequestLocationPermission,
    )
    controls.Dialogs()
    val example = LatLon(49.2827, -123.1207)

    if (adding || editing != null) {
        val close = { adding = false; editingId = null }
        CustomBasemapDialog(
            initial = editing,
            onSave = { settings.saveCustomBasemap(it); close() },
            onDelete = { settings.deleteCustomBasemap(it.id); close() },
            onDismiss = close,
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        val scroll = rememberScrollState()
        var alertsTop by remember { mutableStateOf<Int?>(null) }
        // Once it has been laid out, and only the first time, so it can be scrolled away from.
        var wentToAlerts by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(alertsTop != null) {
            val top = alertsTop
            if (atAlerts && !wentToAlerts && top != null) {
                wentToAlerts = true
                scroll.scrollTo(top)
            }
        }
        Column(Modifier.padding(padding).verticalScroll(scroll)) {
            SectionTitle("General")
            ChoiceSetting("Coordinate format", format.label) { close ->
                for (f in CoordinateFormat.entries) {
                    Choice(f.label, Formats.coordinate(example, f), selected = f == format) { settings.setCoordinateFormat(f); close() }
                }
            }
            ChoiceSetting("Units", units.label) { close ->
                for (u in Units.entries) {
                    Choice(u.label, Formats.distance(1234.0, u), selected = u == units) { settings.setUnits(u); close() }
                }
            }
            SwitchSetting("Reopen the last map", "If a map was open when you left, start on it when you're on or near it", reopenLastMap, settings::setReopenLastMap)
            SwitchSetting(
                "Use while locked",
                "While recording or navigating, use the map without unlocking: lock the phone with the map open, or tap the notification. You can add things; editing and deleting need it unlocked. Anyone holding the phone can use it.",
                useWhileLocked, settings::setUseWhileLocked,
            )
            SwitchSetting("Show nearby features from other maps", "A map also shows features kept with maps close to it, archived ones too, and routes can follow their trails. Layers has a tick to hide each map's.", showNearby, settings::setShowNearby)

            SectionTitle("Background maps")
            ChoiceSetting(
                "Background for new maps",
                defaultBasemap?.label ?: "None",
                note = "Used the first time you open a map. Maps you've already opened keep their own; change those under Layers.",
            ) { close ->
                Choice("None", "New maps show no background", selected = defaultBasemap == null) { settings.setDefaultBasemap(null); close() }
                for (b in basemaps) {
                    val custom = customBasemaps.firstOrNull { it.id == b.id }
                    Choice(
                        b.label,
                        "Downloads tiles from ${b.host}",
                        selected = b == defaultBasemap,
                        trailing = custom?.let { { IconButton(onClick = { close(); editingId = it.id }) { Icon(Icons.Filled.Edit, "Edit ${b.label}") } } },
                    ) { settings.setDefaultBasemap(b); close() }
                }
            }
            ListItem(
                headlineContent = { Text("Add a map source") },
                supportingContent = { Text("Use tiles from another provider as a background map") },
                trailingContent = { Icon(Icons.Filled.Add, null) },
                modifier = Modifier.clickable(role = Role.Button) { adding = true },
            )

            SectionTitle("Recording")
            ChoiceSetting("GPS accuracy needed to record a point", trackAccuracy.label(units)) { close ->
                for (a in TrackAccuracy.entries) {
                    Choice(a.label(units), null, selected = a == trackAccuracy) { settings.setTrackAccuracy(a); close() }
                }
            }

            SectionTitle("Proximity alerts", Modifier.onGloballyPositioned { alertsTop = it.positionInParent().y.roundToInt() })
            val alertsWhen by settings.alertsWhen.collectAsState()
            ChoiceSetting("All alerts", alertsWhen.label, note = "For all maps. Doesn't affect navigation.") { close ->
                for (w in AlertsWhen.entries) {
                    val text = when (w) {
                        AlertsWhen.ANY_TIME -> "The app checks your location in the background whenever an alert could go off"
                        AlertsWhen.WHILE_ACTIVE -> "Saves battery: alerts never use GPS by themselves. Paused tracks and routes don't count."
                        AlertsWhen.OFF -> null
                    }
                    Choice(w.label, text, selected = w == alertsWhen) { controls.setAlertsWhen(w); close() }
                }
            }
            var explaining by rememberSaveable { mutableStateOf(false) }
            LinkSetting("How alerts use battery") { explaining = true }
            if (explaining) AlertBatteryDialog(units, choosing = false, onDismiss = { explaining = false }) {
                TextButton(onClick = { explaining = false }) { Text("OK") }
            }

            SectionTitle("Navigation and proximity alerts")
            val margin by settings.routeMargin.collectAsState()
            ChoiceSetting(
                "How close counts as on a route or line",
                Formats.distance(margin.toDouble(), units),
                note = "For navigation, and proximity alerts on lines and tracks. Alerts for leaving anything wait until you're this far past its edge. If GPS is less accurate than this, its accuracy is used instead.",
            ) {
                // The thumb follows the finger freely: only the stored value (and the label) snap to 5 m, and it's saved on release.
                var dragged by remember { mutableFloatStateOf(margin.toFloat()) }
                val shown = Formats.distance(((dragged / 5).roundToInt() * 5).toDouble(), units)
                Text(shown, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
                Slider(
                    value = dragged,
                    onValueChange = { dragged = it },
                    onValueChangeFinished = {
                        val saved = (dragged / 5).roundToInt() * 5
                        // Settles on what's saved, so the thumb matches the label.
                        dragged = saved.toFloat()
                        settings.setRouteMargin(saved)
                    },
                    valueRange = 10f..100f,
                    modifier = Modifier.padding(horizontal = 16.dp).semantics {
                        contentDescription = "How close counts as on a route or line"
                        stateDescription = shown
                    },
                )
            }
            BuzzSetting(settings, BuzzSwitch.VIBRATE, "To mute one route, use the speaker button in its navigation sheet")
            BuzzSetting(settings, BuzzSwitch.SOUND, "Uses your notification volume. No sound on silent, vibrate or Do Not Disturb.")
            val vibrate by settings.buzzes(BuzzSwitch.VIBRATE).collectAsState()
            if (vibrate) BuzzSetting(settings, BuzzSwitch.ON_SILENT, "Vibrates even then. Your phone's own settings can still block it.")
            val onSilent by settings.buzzes(BuzzSwitch.ON_SILENT).collectAsState()
            val sound by settings.buzzes(BuzzSwitch.SOUND).collectAsState()
            ChoiceSetting("Try the buzzes", "There are four kinds. Feel each one, and see what it means.") {
                for (b in Buzz.entries) ListItem(
                    headlineContent = { Text(b.label) },
                    supportingContent = { Text(b.meaning) },
                    trailingContent = { Icon(Icons.Filled.PlayArrow, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    // Always vibrates, so it can be felt even with vibrating off.
                    modifier = Modifier.clickable(onClickLabel = "Try this buzz", role = Role.Button) { context.buzz(listOf(b), vibrate = true, onSilent, sound) },
                )
            }

            SectionTitle("Backup")
            BackupSetting { scope.launch { snackbar.showSnackbar(it) } }
            SwitchSetting(
                "Android cloud backup",
                "Usually to your Google account. Map files aren't included.",
                googleBackup, settings::setGoogleBackup,
            )

            SectionTitle("About")
            TextSetting(
                "Maps and background maps",
                "Opens geospatial PDF maps (GeoPDFs), the format Avenza Maps imports and exports. Files in Avenza's own " +
                    ".avenzamap format are encrypted and can only be opened in Avenza Maps.\n\n" +
                    "The background map (its default is in Settings, and each map's is under Layers) uses OpenStreetMap tiles, ${BasemapSource.OSM.credit}, " +
                    "satellite imagery: ${BasemapSource.SATELLITE.credit}, licensed CC BY-NC-SA 4.0 for noncommercial use, or a source you add. " +
                    "Tiles are downloaded when online and cached; requests reveal the area you're viewing to the tile provider " +
                    "(openstreetmap.org, eox.at, or the source you added).",
            )
            TextSetting("Using routes safely", "$ROUTE_NOTICE_TITLE\n\n$ROUTE_NOTICE_TEXT")
            TextSetting(
                "Your data",
                "Maps, tracks and features are stored on this phone. If you turn on Android cloud backup, " +
                    "Android's backup keeps them, and the raw GPS of tracks newest first while it fits its 25 MB limit. To keep " +
                    "everything as you go, turn on Back up to a folder. Map files are left out of both (except moving " +
                    "straight to a new phone): keep the original PDFs. A restored map without its file can have it put " +
                    "back from My Maps.",
            )
            LinkSetting("Open-source licenses", "License and notices for this app and its components") { showLicenses = true }
            ListItem(
                headlineContent = { Text("Privacy policy") },
                supportingContent = { Text("Opens on GitHub") },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                modifier = Modifier.clickable { uriHandler.openUri(PRIVACY_POLICY_URL) },
            )
        }
    }
}

/** Backing up to a folder: turning it on picks the folder, off stops it (what's there stays). */
@Composable
private fun BackupSetting(showMessage: (String) -> Unit) {
    val state by FolderBackup.state.collectAsState()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) try {
            FolderBackup.start(tree)
        } catch (e: SecurityException) {
            showMessage("That folder can't be used for backups. Pick another.")
        }
    }
    val on = state.folder != null
    val folder = state.folderName ?: "the folder"
    val text = when {
        !on -> "Keep a copy of your tracks, points and settings in a folder you pick"
        state.error != null -> "Couldn't save to $folder. Turn it off and on to pick the folder again."
        state.lastAt == 0L -> "Saving to $folder"
        else -> "Saving to $folder · last saved ${backupAge(state.lastAt)}"
    }
    ListItem(
        headlineContent = { Text("Back up to a folder") },
        supportingContent = { Text(text, color = if (on && state.error != null) MaterialTheme.colorScheme.error else Color.Unspecified) },
        trailingContent = { Switch(checked = on, onCheckedChange = null) },
        modifier = Modifier.toggleable(on, role = Role.Switch) { if (it) pick.launch(null) else FolderBackup.stop() },
    )
}

private fun backupAge(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at < DateUtils.MINUTE_IN_MILLIS) "just now"
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

/** A setting showing its current [value]. Tapping it opens its [options], which are given a way to close. */
@Composable
private fun ChoiceSetting(title: String, value: String, note: String? = null, options: @Composable (close: () -> Unit) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    LinkSetting(title, value) { open = true }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.selectableGroup()) { options { open = false } }
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
    )
}

/** Something to read. Tapping it opens its [text]. */
@Composable
private fun TextSetting(title: String, text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    LinkSetting(title) { open = true }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
    )
}

@Composable
private fun LinkSetting(title: String, text: String? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = text?.let { { Text(it) } },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun SwitchSetting(title: String, text: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = text?.let { { Text(it) } },
        trailingContent = { Switch(checked = on, onCheckedChange = null) },
        modifier = Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
private fun BuzzSetting(settings: Settings, switch: BuzzSwitch, text: String? = null) {
    val on by settings.buzzes(switch).collectAsState()
    SwitchSetting(switch.label, text, on) { settings.setBuzzes(switch, it) }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun Choice(title: String, example: String?, selected: Boolean, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = example?.let { { Text(it) } },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        trailingContent = trailing,
        // In a dialog, which has its own colour.
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}

/** Adds a background map source, or edits [initial]. */
@Composable
private fun CustomBasemapDialog(
    initial: CustomBasemap?,
    onSave: (CustomBasemap) -> Unit,
    onDelete: (CustomBasemap) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var url by rememberSaveable { mutableStateOf(initial?.urlTemplate.orEmpty()) }
    var attribution by rememberSaveable { mutableStateOf(initial?.attribution.orEmpty()) }
    var maxZoom by rememberSaveable { mutableStateOf((initial?.maxZoom ?: Tile.MAX_ZOOM).toString()) }
    val urlError = BasemapSource.templateError(url)
    // No complaint while it's empty or "https://" is still being typed.
    val shownUrlError = urlError.takeUnless { "https://".startsWith(url) }
    val zoom = maxZoom.toIntOrNull()?.takeIf { it in 0..Tile.MAX_ZOOM }

    AlertDialog(
        onDismissRequest = onDismiss,
        // A stray tap outside shouldn't throw away a pasted address.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(if (initial == null) "Add a map source" else "Edit map source") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it.filterNot(Char::isWhitespace) },
                    label = { Text("Tile address") },
                    isError = shownUrlError != null,
                    // The example stays up with an error: that's when it's needed.
                    supportingText = { Text("${shownUrlError ?: "With {z}, {x} and {y} where the tile numbers go"}. Example: $EXAMPLE_TILE_ADDRESS") },
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).semantics { shownUrlError?.let { error(it) } },
                )
                OutlinedTextField(
                    value = attribution,
                    // One paragraph: it's drawn on the map in a small chip.
                    onValueChange = { attribution = it.replace('\n', ' ') },
                    label = { Text("Credit (optional)") },
                    supportingText = { Text("Shown on the map. Most providers require one.") },
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = maxZoom,
                    onValueChange = { maxZoom = it.filter(Char::isDigit).take(2) },
                    label = { Text("Deepest zoom level") },
                    isError = zoom == null,
                    supportingText = { Text("0 to ${Tile.MAX_ZOOM}. Lower it if the background goes blank when you zoom in.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text(
                    "Tiles are downloaded straight from this address, which shows its operator the area you're viewing. " +
                        "You're responsible for following the source's terms of use.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && urlError == null && zoom != null,
                onClick = {
                    onSave(CustomBasemap(initial?.id ?: "custom-${UUID.randomUUID()}", name.trim(), url, attribution.trim(), zoom ?: Tile.MAX_ZOOM))
                },
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (initial != null) {
                    TextButton(onClick = { onDelete(initial) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

private const val EXAMPLE_TILE_ADDRESS = "https://example.com/{z}/{x}/{y}.png"
private const val PRIVACY_POLICY_URL = "https://github.com/dnkextra/geo-trail-maps/blob/main/PRIVACY.md"
