package dev.tfiles.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tfiles.app.BrowserState
import dev.tfiles.app.BrowserViewModel
import dev.tfiles.app.FolderProblem
import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.Kind
import dev.tfiles.app.data.PlacesLoader
import dev.tfiles.app.data.Settings
import dev.tfiles.app.data.arranged
import dev.tfiles.app.data.extensionOf
import dev.tfiles.app.ops.Conflict
import dev.tfiles.app.ops.FileOps
import dev.tfiles.app.ops.OpState
import dev.tfiles.app.shizuku.ShizukuManager
import kotlinx.coroutines.delay

@Composable
fun Root(model: BrowserViewModel, settings: Settings) {
    var inSettings by rememberSaveable { mutableStateOf(false) }
    val hasAccess by model.hasAccess.collectAsStateWithLifecycle()
    val motion = MaterialTheme.motionScheme
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(
            hasAccess,
            transitionSpec = { (fadeIn(motion.slowEffectsSpec()) + scaleIn(motion.slowSpatialSpec(), 0.92f)) togetherWith fadeOut(motion.defaultEffectsSpec()) },
            label = "access",
        ) { allowed ->
            if (!allowed) {
                AccessScreen()
            } else {
                SeekableStack(
                    stack = if (inSettings) listOf("browser", "settings") else listOf("browser"),
                    onBack = { inSettings = false },
                ) { screen ->
                    if (screen == "settings") {
                        SettingsScreen(settings, model::updateSettings) { inSettings = false }
                    } else {
                        // Back belongs to whichever screen is on top.
                        BrowserScreen(model, settings, active = !inSettings) { inSettings = true }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccessScreen() {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Message(
            Icons.Rounded.FolderOpen,
            "Let TFiles see your files",
            "Android asks you to switch this on yourself. Turn on “Allow access to manage all files”, then come back.",
        ) {
            Button(
                onClick = {
                    val action = android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
                    try {
                        context.startActivity(Intent(action, Uri.parse("package:${context.packageName}")))
                    } catch (_: ActivityNotFoundException) {
                        // Some phones only have the list of every app.
                        context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(top = 12.dp),
            ) { Text("Open settings") }
        }
    }
}

private sealed interface Dialog {
    data object View : Dialog
    data object Places : Dialog
    data object NewFolder : Dialog
    data class Details(val item: FileItem) : Dialog
    data class Rename(val item: FileItem) : Dialog
    data class Delete(val paths: List<String>) : Dialog
}

@Composable
private fun BrowserScreen(model: BrowserViewModel, settings: Settings, active: Boolean, onSettings: () -> Unit) {
    val context = LocalContext.current
    val state by model.state.collectAsStateWithLifecycle()
    val op by model.ops.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    var fabOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { model.ops.messages.collect { snackbar.showSnackbar(it) } }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.paste() }
    val paste = {
        val granted = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        // Pasting goes ahead whatever the answer is. The notification only shows progress.
        if (granted) model.paste() else notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val actions = remember(model) {
        FileActions(
            open = { item ->
                when {
                    item.isDir -> model.open(item.path)
                    item.kind == Kind.Apk || extensionOf(item.name) == "zip" -> dialog = Dialog.Details(item)
                    else -> model.view(context, item)
                }
            },
            toggle = { model.toggleSelected(it.path) },
            details = { dialog = Dialog.Details(it) },
            install = { model.install(listOf(it)) },
            toggleFolders = { path -> model.updateSettings { it.withFoldersToggled(path) } },
        )
    }

    val selecting = state.selection.isNotEmpty()
    val motion = MaterialTheme.motionScheme
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            Column {
                val mode = if (selecting) "select" else if (state.search != null) "search" else "browse"
                AnimatedContent(
                    mode,
                    transitionSpec = {
                        (fadeIn(motion.defaultEffectsSpec()) + slideInVertically(motion.defaultSpatialSpec()) { -it / 3 }) togetherWith
                            (fadeOut(motion.fastEffectsSpec()) + slideOutVertically(motion.defaultSpatialSpec()) { it / 3 })
                    },
                    label = "bar",
                ) { shown ->
                    when (shown) {
                        "select" -> SelectionBar(state, settings, model)
                        "search" -> SearchBar(state.search?.query.orEmpty(), model::search, model::closeSearch)
                        else -> FolderBar(state, settings, model, { dialog = it })
                    }
                }
                AnimatedVisibility(
                    state.search == null,
                    enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(),
                    exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(),
                ) {
                    Column {
                        Trail(state.path, model::open)
                        Filters(state, settings, model::setFilter)
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val listPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottom + 104.dp)
            val search = state.search
            AnimatedContent(
                search != null,
                transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                label = "search",
            ) { searching ->
                if (searching) {
                    SearchResults(state, settings, actions, listPadding)
                } else {
                    val pull = rememberPullToRefreshState()
                    PullToRefreshBox(
                        isRefreshing = state.refreshing,
                        onRefresh = model::refresh,
                        state = pull,
                        modifier = Modifier.fillMaxSize(),
                        indicator = {
                            PullToRefreshDefaults.LoadingIndicator(pull, state.refreshing, Modifier.align(Alignment.TopCenter))
                        },
                    ) {
                        SeekableStack(
                            state.stack,
                            onBack = model::back,
                            modifier = Modifier.fillMaxSize(),
                            backEnabled = active && search == null && !selecting && !fabOpen,
                        ) { path ->
                            FolderPage(path, state, settings, actions, listPadding)
                        }
                    }
                }
            }

            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SnackbarHost(snackbar) { Snackbar(it, shape = CircleShape) }
                Progress(op, model.ops::cancel)
                BottomToolbar(
                    state, settings, model,
                    onPaste = paste,
                    onDialog = { dialog = it },
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = !selecting && state.clip == null && search == null && op == null && snackbar.currentSnackbarData == null && state.folder.problem == null,
                enter = scaleIn(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
                exit = scaleOut(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding(),
            ) {
                FabMenu(fabOpen, { fabOpen = it }, onSearch = model::openSearch, onNewFolder = { dialog = Dialog.NewFolder })
            }
        }
    }

    BackHandler(active && state.search != null && !selecting, model::closeSearch)
    BackHandler(active && selecting, model::clearSelection)
    BackHandler(active && fabOpen) { fabOpen = false }

    when (val shown = dialog) {
        null -> Unit
        Dialog.View -> ViewSheet(settings, state.path, model::updateSettings) { dialog = null }
        Dialog.Places -> PlacesSheet(model, settings, state.path, model::open, onSettings) { dialog = null }
        Dialog.NewFolder -> NameDialog("New folder", "", "Create", false, model::createFolder) { dialog = null }
        is Dialog.Details -> DetailsSheet(shown.item, model, shown.item.path in state.installing) { dialog = null }
        is Dialog.Rename -> NameDialog("Rename", shown.item.name, "Rename", !shown.item.isDir, { model.rename(shown.item.path, it) }) { dialog = null }
        is Dialog.Delete -> DeleteDialog(shown.paths, { model.delete(shown.paths) }) { dialog = null }
    }
    state.extract?.let { ExtractSheet(it, settings, model) }
    state.question?.let { ConflictDialog(it.taken, model::answer) }
}

@Composable
private fun FolderBar(state: BrowserState, settings: Settings, model: BrowserViewModel, onDialog: (Dialog) -> Unit) {
    TopAppBar(
        title = {
            Column {
                Text(
                    PlacesLoader.title(state.path),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    settings.sort.directionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        navigationIcon = {
            FilledTonalIconButton(onClick = { onDialog(Dialog.Places) }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Rounded.Menu, "Places")
            }
        },
        actions = {
            IconButton(onClick = model::openSearch, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Search, "Search") }
            IconButton(onClick = { onDialog(Dialog.View) }, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.AutoMirrored.Rounded.Sort, "Sort and view")
            }
            Overflow { close ->
                val pinned = state.path in settings.pinned
                if (state.path != settings.startFolder) {
                    DropdownMenuItem(text = { Text("Start here") }, onClick = {
                        close()
                        model.updateSettings { it.copy(startFolder = state.path) }
                        model.ops.say("TFiles now opens in ${PlacesLoader.title(state.path)}")
                    })
                }
                DropdownMenuItem(text = { Text(if (pinned) "Unpin folder" else "Pin folder") }, onClick = {
                    close()
                    model.updateSettings { it.copy(pinned = if (pinned) it.pinned - state.path else it.pinned + state.path) }
                })
                DropdownMenuItem(text = { Text("Select all") }, onClick = {
                    close()
                    model.select(visibleItems(state, settings).map { it.path })
                })
            }
        },
    )
}

@Composable
private fun Overflow(content: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.MoreVert, "More") }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) { content { open = false } }
    }
}

@Composable
private fun SelectionBar(state: BrowserState, settings: Settings, model: BrowserViewModel) {
    // The count stays put while the bar animates away.
    var count by remember { mutableStateOf(state.selection.size) }
    if (state.selection.isNotEmpty()) count = state.selection.size
    TopAppBar(
        title = {
            AnimatedContent(count, transitionSpec = {
                val up = if (targetState > initialState) 1 else -1
                (slideInVertically { it * up } + fadeIn()) togetherWith (slideOutVertically { -it * up } + fadeOut())
            }, label = "count") { Text("$it selected", style = MaterialTheme.typography.titleLargeEmphasized) }
        },
        navigationIcon = {
            FilledTonalIconButton(onClick = model::clearSelection, shapes = IconButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Rounded.Close, "Clear selection")
            }
        },
        actions = {
            TextButton(onClick = { model.select(visibleItems(state, settings).map { it.path }) }, shapes = ButtonDefaults.shapes()) { Text("Select all") }
        },
    )
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Held here, because text that comes back through the view model arrives too late for the keyboard.
    var text by remember { mutableStateOf(query) }
    TopAppBar(
        title = {
            BasicTextField(
                value = text,
                onValueChange = {
                    text = it
                    onQuery(it)
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("search"),
                decorationBox = { field ->
                    if (text.isEmpty()) Text("Search this folder", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    field()
                },
            )
        },
        navigationIcon = {
            IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close search") }
        },
    )
}

/** The path as a row of folders that can each be tapped. */
@Composable
private fun Trail(path: String, onOpen: (String) -> Unit) {
    val trail = remember(path) { PlacesLoader.trail(path) }
    val list = rememberLazyListState()
    LaunchedEffect(path) { list.animateScrollToItem(trail.lastIndex) }
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(trail, key = { _, it -> it }) { index, folder ->
            Row(Modifier.animateItem(), verticalAlignment = Alignment.CenterVertically) {
                if (index > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
                }
                TextButton(
                    onClick = { onOpen(folder) },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = if (index == trail.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) { Text(PlacesLoader.title(folder)) }
            }
        }
    }
}

/** Only offers the kinds of file that are in this folder. */
@Composable
private fun Filters(state: BrowserState, settings: Settings, onFilter: (Kind?) -> Unit) {
    val items = state.folder.items.orEmpty()
    val kinds = remember(items, settings.showHidden) {
        items.filter { settings.showHidden || !it.isHidden }.map { it.kind }.distinct().sorted()
    }
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        kinds.size > 1 || state.filter != null,
        enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(),
        exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 4.dp),
        ) {
            items(listOf(null) + (kinds + listOfNotNull(state.filter)).distinct().sorted(), key = { it?.name ?: "All" }) { kind ->
                ToggleButton(
                    checked = state.filter == kind,
                    onCheckedChange = { onFilter(if (it) kind else null) },
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier.animateItem(),
                ) { Text(kind?.label ?: "All") }
            }
        }
    }
}

/** What "Select all" means. Leaves out hidden folders, so nobody deletes what they can't see. */
private fun visibleItems(state: BrowserState, settings: Settings): List<FileItem> =
    state.search?.results ?: state.folder.items.orEmpty()
        .filter { if (state.filter == null) !it.isDir || state.path !in settings.foldersHiddenIn else it.kind == state.filter }
        .arranged(settings.sort, settings.foldersFirst, settings.showHidden)

@Composable
private fun FolderPage(path: String, state: BrowserState, settings: Settings, actions: FileActions, padding: PaddingValues) {
    // Folders that have left the stack stay on screen while they slide away.
    var folder by remember { mutableStateOf(state.folders[path]) }
    state.folders[path]?.let { folder = it }
    val shown = folder
    val filter = state.filter.takeIf { path == state.path }
    val items = shown?.items
    when {
        shown?.problem == FolderProblem.NeedsShizuku -> Centered { ShizukuNeeded() }
        shown?.problem == FolderProblem.Unreadable -> Centered {
            Message(Icons.Rounded.FolderOff, "Can't open this folder", "It may have been removed, or Android doesn't allow reading it.")
        }
        items == null -> LateLoading()
        else -> {
            val arranged = remember(items, settings.sort, settings.foldersFirst, settings.showHidden, filter) {
                items.filter { filter == null || it.kind == filter }.arranged(settings.sort, settings.foldersFirst, settings.showHidden)
            }
            if (arranged.isEmpty()) {
                Centered { Message(Icons.Rounded.FolderOpen, "Nothing here", if (filter == null) "This folder is empty." else "No ${filter.label} in this folder.") }
            } else {
                FileList(arranged, settings, state.selection, state.installing, actions, padding, foldersHidden = filter == null && path in settings.foldersHiddenIn) {
                    actions.toggleFolders(path)
                }
            }
        }
    }
}

/** Scrollable, so that pulling to refresh works here too. */
@Composable
private fun Centered(content: @Composable () -> Unit) {
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
        item { Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) { content() } }
    }
}

@Composable
private fun ShizukuNeeded() {
    val state by ShizukuManager.state.collectAsStateWithLifecycle()
    Message(Icons.Rounded.Lock, "Android hides this folder", "TFiles can open it through Shizuku. ${state.explanation}") { ShizukuButton(state) }
}

/** Most folders open at once. An indicator that flashes past only makes that look slower. */
@Composable
private fun LateLoading() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(200)
        visible = true
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (visible) LoadingIndicator(Modifier.size(72.dp))
    }
}

@Composable
private fun SearchResults(state: BrowserState, settings: Settings, actions: FileActions, padding: PaddingValues) {
    // Kept while the results fade out after the search is closed.
    var search by remember { mutableStateOf(state.search) }
    state.search?.let { search = it }
    val shown = search ?: return
    Column(Modifier.fillMaxSize()) {
        AnimatedVisibility(shown.running) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        }
        when {
            shown.results.isNotEmpty() -> {
                val arranged = remember(shown.results, settings.sort) { shown.results.arranged(settings.sort, settings.foldersFirst, showHidden = true) }
                FileList(arranged, settings, state.selection, state.installing, actions, padding, showFolder = true)
            }
            shown.query.isNotBlank() && !shown.running -> Centered {
                Message(Icons.Rounded.SearchOff, "No matches", "Nothing in ${PlacesLoader.title(state.path)} is called “${shown.query.trim()}”.")
            }
        }
    }
}

@Composable
private fun FabMenu(open: Boolean, onOpen: (Boolean) -> Unit, onSearch: () -> Unit, onNewFolder: () -> Unit) {
    FloatingActionButtonMenu(
        expanded = open,
        button = {
            ToggleFloatingActionButton(checked = open, onCheckedChange = onOpen, modifier = Modifier.testTag("fab")) {
                val icon = rememberVectorPainter(if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add)
                Icon(icon, if (open) "Close menu" else "Add", Modifier.animateIcon({ checkedProgress }))
            }
        },
    ) {
        FloatingActionButtonMenuItem(
            onClick = { onOpen(false); onNewFolder() },
            icon = { Icon(Icons.Rounded.CreateNewFolder, null) },
            text = { Text("New folder") },
        )
        FloatingActionButtonMenuItem(
            onClick = { onOpen(false); onSearch() },
            icon = { Icon(Icons.Rounded.Search, null) },
            text = { Text("Search") },
        )
    }
}

@Composable
private fun Progress(op: OpState?, onCancel: () -> Unit) {
    // Anything that finishes this quickly doesn't need a progress bar.
    var visible by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf(op) }
    if (op != null) last = op
    LaunchedEffect(op != null) {
        if (op != null) delay(400)
        visible = op != null
    }
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible,
        enter = slideInVertically(motion.defaultSpatialSpec()) { it } + fadeIn(),
        exit = slideOutVertically(motion.defaultSpatialSpec()) { it } + fadeOut(),
    ) {
        Surface(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 3.dp,
        ) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(last?.title.orEmpty(), style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1)
                    Text(last?.current.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val fraction = last?.fraction
                    if (fraction == null) {
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LinearWavyProgressIndicator({ fraction }, Modifier.fillMaxWidth())
                    }
                }
                TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun BottomToolbar(
    state: BrowserState,
    settings: Settings,
    model: BrowserViewModel,
    onPaste: () -> Unit,
    onDialog: (Dialog) -> Unit,
) {
    val context = LocalContext.current
    val motion = MaterialTheme.motionScheme
    val mode = when {
        state.selection.isNotEmpty() -> "select"
        state.clip != null -> "paste"
        else -> "none"
    }
    AnimatedContent(
        mode,
        transitionSpec = {
            (slideInVertically(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                (slideOutVertically(motion.defaultSpatialSpec()) { it } + fadeOut(motion.fastEffectsSpec()))
        },
        contentAlignment = Alignment.BottomCenter,
        label = "toolbar",
    ) { shown ->
        when (shown) {
            "select" -> HorizontalFloatingToolbar(expanded = true, colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()) {
                IconButton({ model.hold(state.selection.toList(), move = false) }) { Icon(Icons.Rounded.ContentCopy, "Copy") }
                IconButton({ model.hold(state.selection.toList(), move = true) }) { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move") }
                IconButton({ model.share(context, state.selected) }) { Icon(Icons.Rounded.Share, "Share") }
                IconButton({ onDialog(Dialog.Delete(state.selection.toList())) }) { Icon(Icons.Rounded.Delete, "Delete") }
                Overflow { close ->
                    SelectionMenu(state.selected, settings, model, onDialog, close)
                }
            }
            "paste" -> {
                val clip = remember { state.clip }
                HorizontalFloatingToolbar(expanded = true, colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()) {
                    IconButton(model::dropClip) { Icon(Icons.Rounded.Close, "Cancel") }
                    Button(onClick = onPaste, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.ContentPaste, null, Modifier.padding(end = 8.dp).size(20.dp))
                        val count = clip?.paths?.size ?: 0
                        Text("${if (clip?.move == true) "Move" else "Copy"} $count here")
                    }
                }
            }
            else -> Box(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SelectionMenu(
    selected: List<FileItem>,
    settings: Settings,
    model: BrowserViewModel,
    onDialog: (Dialog) -> Unit,
    close: () -> Unit,
) {
    @Composable
    fun Entry(label: String, action: () -> Unit) = DropdownMenuItem(text = { Text(label) }, onClick = {
        close()
        action()
    })

    val single = selected.singleOrNull()
    val apks = selected.filter { it.kind == Kind.Apk }
    if (apks.isNotEmpty()) Entry(if (apks.size == 1) "Install" else "Install ${apks.size} apps") { model.install(apks) }
    if (single != null) {
        Entry("Rename") { onDialog(Dialog.Rename(single)) }
        Entry("Details") { onDialog(Dialog.Details(single)) }
        if (single.isDir) {
            Entry("Start here") {
                model.updateSettings { it.copy(startFolder = single.path) }
                model.clearSelection()
                model.ops.say("TFiles now opens in ${single.name}")
            }
            if (single.path !in settings.pinned) {
                Entry("Pin folder") {
                    model.updateSettings { it.copy(pinned = it.pinned + single.path) }
                    model.clearSelection()
                }
            }
        }
    }
    Entry("Compress to zip") { model.zip(selected.map { it.path }) }
}

@Composable
private fun DeleteDialog(paths: List<String>, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Delete, null) },
        title = { Text(if (paths.size == 1) "Delete this?" else "Delete ${paths.size} items?") },
        text = { Text("${if (paths.size == 1) FileOps.nameOf(paths[0]) else "They"} will be gone for good. There's no bin to restore from.") },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onDelete()
                },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
            ) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}

@Composable
private fun ConflictDialog(taken: List<String>, onAnswer: (Conflict?) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        title = { Text(if (taken.size == 1) "${FileOps.nameOf(taken[0])} is already here" else "${taken.size} items are already here") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Replacing a folder adds to it, and overwrites files with the same name.")
                Button({ onAnswer(Conflict.KeepBoth) }, ButtonDefaults.shapes(), Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Keep both") }
                androidx.compose.material3.FilledTonalButton({ onAnswer(Conflict.Replace) }, ButtonDefaults.shapes(), Modifier.fillMaxWidth()) { Text("Replace") }
                androidx.compose.material3.FilledTonalButton({ onAnswer(Conflict.Skip) }, ButtonDefaults.shapes(), Modifier.fillMaxWidth()) { Text("Skip") }
            }
        },
        confirmButton = { TextButton({ onAnswer(null) }, ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}
