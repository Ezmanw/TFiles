package dev.tfiles.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.Kind
import dev.tfiles.app.data.PlacesLoader
import dev.tfiles.app.data.Settings
import dev.tfiles.app.data.SortBy
import dev.tfiles.app.data.dateGroup
import dev.tfiles.app.data.formatSize
import dev.tfiles.app.install.ApkInfo
import dev.tfiles.app.install.ApkInfoLoader
import dev.tfiles.app.install.InstallStatus
import dev.tfiles.app.install.InstalledVersion
import dev.tfiles.app.install.statusOf

class FileActions(
    val open: (FileItem) -> Unit,
    val toggle: (FileItem) -> Unit,
    val details: (FileItem) -> Unit,
    val install: (FileItem) -> Unit,
    val toggleFolders: (String) -> Unit,
)

/** Files under one heading. The heading is null when the list isn't divided. */
private data class Section(val title: String?, val items: List<FileItem>, val isFolders: Boolean = false)

private fun sections(items: List<FileItem>, settings: Settings, foldersHidden: Boolean): List<Section> {
    // Folders at the top aren't in order with the files, so they get their own heading.
    val apart = settings.foldersFirst || foldersHidden
    val (folders, rest) = items.partition { apart && it.isDir }
    return buildList {
        if (folders.isNotEmpty()) add(Section("Folders", folders, isFolders = true))
        if (settings.dateHeaders && settings.sort.by == SortBy.Date) {
            rest.groupBy { dateGroup(it.modified) }.forEach { (title, files) -> add(Section(title, files)) }
        } else if (rest.isNotEmpty()) {
            add(Section(if (folders.isEmpty()) null else "Files", rest))
        }
    }
}

/** Tapping this tucks the folders away, or brings them back. */
@Composable
private fun FoldersTitle(count: Int, hidden: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val turn by animateFloatAsState(if (hidden) 0f else 180f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "turn")
    Row(
        modifier
            .padding(top = 12.dp, bottom = 4.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = if (hidden) "Show folders" else "Hide folders", onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("folders"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Folders · $count", style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
        Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(20.dp).rotate(turn), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun FileList(
    items: List<FileItem>,
    settings: Settings,
    selection: Set<String>,
    installing: Set<String>,
    actions: FileActions,
    contentPadding: PaddingValues,
    showFolder: Boolean = false,
    foldersHidden: Boolean = false,
    onToggleFolders: () -> Unit = {},
) {
    val sections = remember(items, settings, foldersHidden) {
        if (showFolder) listOf(Section(null, items)) else sections(items, settings, foldersHidden)
    }
    val haptics = LocalHapticFeedback.current
    val selecting = selection.isNotEmpty()
    val click = { item: FileItem -> if (selecting) actions.toggle(item) else actions.open(item) }
    val longClick = { item: FileItem ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        actions.toggle(item)
    }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    if (settings.grid) {
        val state = rememberLazyGridState()
        StayAtTop(items, settings, { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }) { state.requestScrollToItem(0) }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(108.dp),
            state = state,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize().testTag("files"),
        ) {
            for (section in sections) {
                val shown = if (section.isFolders && foldersHidden) emptyList() else section.items
                section.title?.let { title ->
                    item(key = "# $title", span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                        val motion = Modifier.animateItem(fade, spatial, fade)
                        if (section.isFolders) {
                            FoldersTitle(section.items.size, foldersHidden, onToggleFolders, motion)
                        } else {
                            GroupTitle(title, motion)
                        }
                    }
                }
                items(shown, key = { it.path }, contentType = { "file" }) { item ->
                    FileCell(
                        item, item.path in selection,
                        onClick = { click(item) },
                        onLongClick = { longClick(item) },
                        modifier = Modifier.animateItem(fade, spatial, fade),
                    )
                }
            }
        }
    } else {
        val state = rememberLazyListState()
        StayAtTop(items, settings, { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }) { state.requestScrollToItem(0) }
        LazyColumn(
            state = state,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize().testTag("files"),
        ) {
            for (section in sections) {
                val shown = if (section.isFolders && foldersHidden) emptyList() else section.items
                section.title?.let { title ->
                    item(key = "# $title", contentType = "title") {
                        val motion = Modifier.animateItem(fade, spatial, fade)
                        if (section.isFolders) {
                            FoldersTitle(section.items.size, foldersHidden, onToggleFolders, motion)
                        } else {
                            GroupTitle(title, motion)
                        }
                    }
                }
                itemsIndexed(shown, key = { _, it -> it.path }, contentType = { _, _ -> "file" }) { index, item ->
                    FileRow(
                        item = item,
                        first = index == 0,
                        last = index == section.items.lastIndex,
                        selected = item.path in selection,
                        selecting = selecting,
                        installing = item.path in installing,
                        showFolder = showFolder,
                        actions = actions,
                        onClick = { click(item) },
                        onLongClick = { longClick(item) },
                        modifier = Modifier.animateItem(fade, spatial, fade),
                    )
                }
            }
        }
    }
}

/**
 * Lazy lists hold on to whatever was at the top, so a new download would slide in out of sight.
 * This keeps the very top in view when it already was, and returns there when the order changes.
 */
@Composable
private fun StayAtTop(items: List<FileItem>, settings: Settings, isAtTop: () -> Boolean, scroll: () -> Unit) {
    remember(items) { if (Snapshot.withoutReadObservation(isAtTop)) scroll() }
    val order = "${settings.sort} ${settings.foldersFirst}"
    var shown by rememberSaveable { mutableStateOf(order) }
    LaunchedEffect(order) {
        if (shown != order) {
            shown = order
            scroll()
        }
    }
}

/** What's installed right now for this APK's app. Looks again after every install. */
@Composable
fun rememberInstalled(apk: ApkInfo?): InstalledVersion? {
    val context = LocalContext.current
    val installs by ApkInfoLoader.installs.collectAsStateWithLifecycle()
    val installed by produceState<InstalledVersion?>(null, apk?.packageName, installs) {
        value = apk?.let { ApkInfoLoader.installed(context, it.packageName) }
    }
    return installed
}

@Composable
private fun FileRow(
    item: FileItem,
    first: Boolean,
    last: Boolean,
    selected: Boolean,
    selecting: Boolean,
    installing: Boolean,
    showFolder: Boolean,
    actions: FileActions,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val apk = rememberApkInfo(item)
    val detail = remember(item, apk, showFolder) {
        buildList {
            if (showFolder) add(PlacesLoader.title(item.path.substringBeforeLast('/')))
            apk?.versionName?.takeIf { it.isNotEmpty() }?.let { add(it) }
            if (!item.isDir) add(formatSize(item.size))
            add(formatWhen(context, item.modified))
        }.joinToString(" · ")
    }
    GroupedRow(
        first = first,
        last = last,
        selected = selected,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        leading = { FileIcon(item, apk, selected, Modifier.size(48.dp)) },
        trailing = {
            when {
                selecting -> Unit
                item.kind == Kind.Apk -> InstallButton(item, apk, installing) { actions.install(item) }
                else -> IconButton(onClick = { actions.details(item) }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.MoreVert, "More about ${item.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
    ) {
        RowText(item.name, detail)
    }
}

@Composable
private fun InstallButton(item: FileItem, apk: ApkInfo?, installing: Boolean, onClick: () -> Unit) {
    if (installing) {
        LoadingIndicator(Modifier.size(40.dp))
        return
    }
    val installed = rememberInstalled(apk)
    val status = if (apk == null) InstallStatus.New else statusOf(apk.versionCode, installed?.versionCode)
    val needsAttention = status == InstallStatus.New || status == InstallStatus.Update
    // An APK that can't be read is either a bundle or broken. Installing will say which.
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = if (needsAttention) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
        contentPadding = PaddingValues(horizontal = 14.dp),
        modifier = Modifier.testTag("install ${item.name}"),
    ) {
        Text(if (status == InstallStatus.Installed) "Installed" else status.action, maxLines = 1)
    }
}

@Composable
private fun FileCell(
    item: FileItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val apk = rememberApkInfo(item)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        if (selected || pressed) 32.dp else 16.dp, MaterialTheme.motionScheme.fastSpatialSpec<Dp>(), label = "corner",
    )
    val color by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "color",
    )
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(corner))
            .background(color)
            .combinedClickable(interaction, ripple(), onLongClick = onLongClick, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.15f), contentAlignment = Alignment.Center) {
            FileIcon(item, apk, selected, Modifier.size(72.dp), iconSize = 32.dp)
        }
        Text(
            item.name,
            style = MaterialTheme.typography.labelLarge,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
