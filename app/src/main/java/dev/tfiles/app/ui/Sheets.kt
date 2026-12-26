package dev.tfiles.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.tfiles.app.BrowserViewModel
import dev.tfiles.app.Extract
import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.Kind
import dev.tfiles.app.data.Place
import dev.tfiles.app.data.PlaceIcon
import dev.tfiles.app.data.Places
import dev.tfiles.app.data.PlacesLoader
import dev.tfiles.app.data.Settings
import dev.tfiles.app.data.SortBy
import dev.tfiles.app.data.extensionOf
import dev.tfiles.app.data.formatSize
import dev.tfiles.app.install.InstallStatus
import dev.tfiles.app.install.statusOf
import dev.tfiles.app.ops.FileOps
import kotlinx.coroutines.launch

/** [content] gets a function that slides the sheet away before running what was chosen. */
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            content { action ->
                scope.launch { state.hide() }.invokeOnCompletion {
                    onDismiss()
                    action()
                }
            }
        }
    }
}

@Composable
fun ToggleRow(title: String, detail: String?, checked: Boolean, first: Boolean, last: Boolean, onChange: (Boolean) -> Unit) {
    GroupedRow(first, last, onClick = { onChange(!checked) }, trailing = { Switch(checked, onChange) }) {
        RowText(title, detail, detailLines = 3)
    }
}

@Composable
fun ViewSheet(settings: Settings, path: String, update: ((Settings) -> Settings) -> Unit, onDismiss: () -> Unit) = Sheet(onDismiss) {
    GroupTitle("Sort by")
    ConnectedChoice(SortBy.entries, settings.sort.by, { it.label }, { by ->
        // Names read best from A, everything else from the newest or largest.
        update { it.copy(sort = it.sort.copy(by = by, ascending = by == SortBy.Name || by == SortBy.Type)) }
    })
    ConnectedChoice(
        listOf(settings.sort.copy(ascending = false), settings.sort.copy(ascending = true)),
        settings.sort,
        { it.directionLabel },
        { sort -> update { it.copy(sort = sort) } },
    )
    GroupTitle("Layout")
    ConnectedChoice(listOf(false, true), settings.grid, { if (it) "Grid" else "List" }, { grid -> update { it.copy(grid = grid) } })
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ToggleRow("Folders first", null, settings.foldersFirst, first = true, last = false) { on -> update { it.copy(foldersFirst = on) } }
        ToggleRow("Hide folders here", "They stay one tap away, under a heading", path in settings.foldersHiddenIn, first = false, last = false) {
            update { it.withFoldersToggled(path) }
        }
        ToggleRow("Group by date", "When sorted by date", settings.dateHeaders, first = false, last = false) { on -> update { it.copy(dateHeaders = on) } }
        ToggleRow("Hidden files", null, settings.showHidden, first = false, last = true) { on -> update { it.copy(showHidden = on) } }
    }
}

private val PlaceIcon.vector: ImageVector
    get() = when (this) {
        PlaceIcon.Downloads -> Icons.Rounded.Download
        PlaceIcon.Camera -> Icons.Rounded.CameraAlt
        PlaceIcon.Pictures -> Icons.Rounded.Image
        PlaceIcon.Documents -> Icons.Rounded.Description
        PlaceIcon.Music -> Icons.Rounded.LibraryMusic
        PlaceIcon.Videos -> Icons.Rounded.Movie
        PlaceIcon.Phone -> Icons.Rounded.PhoneAndroid
        PlaceIcon.SdCard -> Icons.Rounded.SdCard
        PlaceIcon.App -> Icons.Rounded.Apps
        PlaceIcon.Pin -> Icons.Rounded.PushPin
    }

@Composable
fun PlacesSheet(
    model: BrowserViewModel,
    settings: Settings,
    current: String,
    onOpen: (String) -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(onDismiss) { close ->
    val places by produceState<Places?>(null) { value = model.places() }

    @Composable
    fun Group(title: String, entries: List<Place>) {
        if (entries.isEmpty()) return
        GroupTitle(title)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            entries.forEachIndexed { index, place ->
                GroupedRow(
                    first = index == 0,
                    last = index == entries.lastIndex,
                    selected = place.path == current,
                    onClick = { close { onOpen(place.path) } },
                    leading = { Icon(place.icon.vector, null, tint = MaterialTheme.colorScheme.primary) },
                    trailing = if (place.path == settings.startFolder) {
                        { Text("Start", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                    } else {
                        null
                    },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RowText(place.name, if (place.total > 0) "${formatSize(place.free)} free of ${formatSize(place.total)}" else null)
                        if (place.total > 0) {
                            LinearWavyProgressIndicator(
                                progress = { 1f - place.free.toFloat() / place.total },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }

    Group("Pinned", settings.pinned.map { Place(PlacesLoader.title(it), it, PlaceIcon.Pin) })
    places?.let {
        Group("Folders", it.folders)
        Group("Storage", it.storage)
        Group("App files, with Shizuku", it.apps)
    }
    GroupTitle("App")
    GroupedRow(
        first = true, last = true, onClick = { close(onSettings) },
        leading = { Icon(Icons.Rounded.Settings, null, tint = MaterialTheme.colorScheme.primary) },
    ) { RowText("Settings", null) }
}

@Composable
fun DetailsSheet(
    item: FileItem,
    model: BrowserViewModel,
    installing: Boolean,
    onDismiss: () -> Unit,
) = Sheet(onDismiss) { close ->
    val context = LocalContext.current
    val apk = rememberApkInfo(item)
    val installed = rememberInstalled(apk)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(horizontal = 8.dp),
    ) {
        FileIcon(item, apk, selected = false, Modifier.size(72.dp), iconSize = 32.dp)
        Column {
            Text(apk?.label ?: item.name, style = MaterialTheme.typography.titleLargeEmphasized)
            if (apk != null) {
                Text(apk.packageName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (item.kind == Kind.Apk) {
            val status = if (apk == null) InstallStatus.New else statusOf(apk.versionCode, installed?.versionCode)
            Button(
                onClick = { close { model.install(listOf(item)) } },
                shapes = ButtonDefaults.shapes(),
                enabled = !installing,
                modifier = Modifier.weight(1f),
            ) { Text(if (status == InstallStatus.Older) "Install older version" else status.action) }
            if (apk != null && installed != null) {
                FilledTonalButton(
                    onClick = { close { model.launchApp(context, apk.packageName) } },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) { Text("Open app") }
            }
        } else if (!item.isDir) {
            if (extensionOf(item.name) == "zip") {
                Button(onClick = { close { model.askToExtract(item) } }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Unarchive, null, Modifier.padding(end = 8.dp).size(20.dp))
                    Text("Extract")
                }
            }
            FilledTonalButton(onClick = { close { model.view(context, item, chooser = true) } }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.padding(end = 8.dp).size(20.dp))
                Text("Open with")
            }
        }
    }

    GroupTitle("Details")
    val rows = buildList {
        if (apk != null) {
            add("Version in this file" to "${apk.versionName} (${apk.versionCode})")
            installed?.let { add("Version installed" to "${it.versionName} (${it.versionCode})") }
            add("Made for" to "Android API ${apk.targetSdk}, runs on ${apk.minSdk} and up")
            if (apk.permissions.isNotEmpty()) {
                add("Asks for ${apk.permissions.size} permissions" to apk.permissions.joinToString(", ") { it.substringAfterLast('.') })
            }
            add("File" to item.name)
        }
        if (!item.isDir) add("Size" to formatSize(item.size))
        add("Changed" to formatWhen(context, item.modified))
        add("Location" to FileOps.parentOf(item.path))
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { (label, value) ->
            Column {
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!item.isDir) {
            FilledTonalButton(onClick = { close { model.share(context, listOf(item)) } }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Share, null, Modifier.padding(end = 8.dp).size(20.dp))
                Text("Share")
            }
        }
        FilledTonalButton(onClick = { close { model.select(listOf(item.path)) } }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
            Text("Select")
        }
    }
}

@Composable
fun ExtractSheet(request: Extract, settings: Settings, model: BrowserViewModel) = Sheet(model::cancelExtract) { close ->
    val place = PlacesLoader.title(request.targetDir)
    Text("Extract ${request.name}", style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.padding(horizontal = 16.dp))
    GroupTitle("Put the files in")
    ConnectedChoice(
        listOf(true, false), settings.extractToFolder,
        { if (it) "A new folder" else "Straight into $place" },
        { inFolder -> model.updateSettings { it.copy(extractToFolder = inFolder) } },
    )
    Text(
        if (settings.extractToFolder) "$place/${FileOps.stem(request.name)}" else "Folders inside the zip stay folders.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
    ToggleRow("Install apps when done", "Installs any APKs in the zip", settings.installAfterExtract, first = true, last = true) { on ->
        model.updateSettings { it.copy(installAfterExtract = on) }
    }
    Button(
        onClick = { close { model.extract(request) } },
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.padding(top = 20.dp).fillMaxWidth().testTag("extract"),
    ) {
        Icon(Icons.Rounded.Unarchive, null, Modifier.padding(end = 8.dp).size(20.dp))
        Text(if (settings.installAfterExtract) "Extract and install" else "Extract")
    }
}

@Composable
fun NameDialog(title: String, initial: String, action: String, selectStem: Boolean, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember {
        val end = if (selectStem) FileOps.stem(initial).length else initial.length
        mutableStateOf(TextFieldValue(initial, TextRange(0, end)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val problem = FileOps.nameProblem(value.text.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                isError = problem != null && value.text.isNotEmpty(),
                supportingText = { if (problem != null && value.text.isNotEmpty()) Text(problem) },
                label = { Text("Name") },
                modifier = Modifier.focusRequester(focus).testTag("name"),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onDone(value.text.trim())
                },
                enabled = problem == null,
                shapes = ButtonDefaults.shapes(),
            ) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}
