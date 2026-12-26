package dev.tfiles.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.FsRouter
import dev.tfiles.app.data.Kind
import dev.tfiles.app.data.Thumbs
import dev.tfiles.app.install.ApkInfo
import dev.tfiles.app.install.ApkInfoLoader

val Kind.icon: ImageVector
    get() = when (this) {
        Kind.Folder -> Icons.Rounded.Folder
        Kind.Apk -> Icons.Rounded.Android
        Kind.Image -> Icons.Rounded.Image
        Kind.Video -> Icons.Rounded.Movie
        Kind.Audio -> Icons.Rounded.MusicNote
        Kind.Document -> Icons.Rounded.Description
        Kind.Archive -> Icons.Rounded.FolderZip
        Kind.Other -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }

/** Each kind has its own silhouette, so a list can be scanned without reading it. */
@Composable
private fun Kind.shape(): Shape = when (this) {
    Kind.Folder -> RoundedCornerShape(16.dp)
    Kind.Apk -> MaterialShapes.Cookie9Sided.toShape()
    Kind.Image -> MaterialShapes.Cookie4Sided.toShape()
    Kind.Video -> MaterialShapes.Slanted.toShape()
    Kind.Audio -> MaterialShapes.Sunny.toShape()
    Kind.Document -> MaterialShapes.Arch.toShape()
    Kind.Archive -> MaterialShapes.Cookie6Sided.toShape()
    Kind.Other -> MaterialShapes.Circle.toShape()
}

/** The file's own picture when it has one, otherwise an icon for its kind. Turns into a tick when selected. */
@Composable
fun FileIcon(item: FileItem, apk: ApkInfo?, selected: Boolean, modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    val thumb by produceState(Thumbs.cached(item), item) {
        if (Thumbs.supports(item) && !FsRouter.isRestricted(item.path)) value = Thumbs.load(item)
    }
    val picture: Bitmap? = apk?.icon ?: thumb
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = selected,
        modifier = modifier,
        transitionSpec = {
            (scaleIn(motion.fastSpatialSpec(), 0.5f) + fadeIn(motion.fastEffectsSpec())) togetherWith
                (scaleOut(motion.fastSpatialSpec(), 0.5f) + fadeOut(motion.fastEffectsSpec()))
        },
        label = "icon",
    ) { ticked ->
        val colors = MaterialTheme.colorScheme
        when {
            ticked -> Tile(MaterialShapes.Cookie9Sided.toShape(), colors.primary) {
                Icon(Icons.Rounded.Check, null, Modifier.size(iconSize), tint = colors.onPrimary)
            }
            picture != null -> Image(
                bitmap = remember(picture) { picture.asImageBitmap() },
                contentDescription = null,
                contentScale = if (apk != null) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(if (apk != null) 0.dp else 14.dp)),
            )
            else -> {
                val (container, content) = when (item.kind) {
                    Kind.Folder -> colors.primaryContainer to colors.onPrimaryContainer
                    Kind.Apk, Kind.Archive -> colors.tertiaryContainer to colors.onTertiaryContainer
                    Kind.Other -> colors.surfaceContainerHighest to colors.onSurfaceVariant
                    else -> colors.secondaryContainer to colors.onSecondaryContainer
                }
                Tile(item.kind.shape(), container) { Icon(item.kind.icon, null, Modifier.size(iconSize), tint = content) }
            }
        }
    }
}

@Composable
private fun Tile(shape: Shape, color: androidx.compose.ui.graphics.Color, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().clip(shape).background(color), contentAlignment = Alignment.Center) { content() }
}

@Composable
fun rememberApkInfo(item: FileItem): ApkInfo? {
    val context = LocalContext.current
    val info by produceState(ApkInfoLoader.cached(item), item) { value = ApkInfoLoader.load(context, item) }
    return info
}

/**
 * One row of a grouped list. The outer corners of a group are round and the inner ones tight, and
 * a row loosens into a rounder shape while it's pressed or selected.
 */
@Composable
fun GroupedRow(
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    fun corner(outer: Boolean) = when {
        selected || pressed -> 28.dp
        outer -> 24.dp
        else -> 6.dp
    }
    val top by animateDpAsState(corner(first), spatial, label = "top")
    val bottom by animateDpAsState(corner(last), spatial, label = "bottom")
    val color by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "color",
    )
    // Springs overshoot, and a corner can't be negative.
    val shape = RoundedCornerShape(top.coerceAtLeast(0.dp), top.coerceAtLeast(0.dp), bottom.coerceAtLeast(0.dp), bottom.coerceAtLeast(0.dp))
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(color)
            .combinedClickable(interaction, androidx.compose.material3.ripple(), onLongClick = onLongClick, onClick = onClick)
            .semantics { this.selected = selected }
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        leading?.invoke()
        Box(Modifier.weight(1f)) { content() }
        trailing?.invoke(this)
    }
}

@Composable
fun RowText(title: String, detail: String?, titleLines: Int = 2, detailLines: Int = 1) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = titleLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.isNullOrEmpty()) {
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = detailLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** Connected buttons for picking exactly one option. */
@Composable
fun <T> ConnectedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
            ) {
                Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A large icon in a shape with a message, for screens that have nothing else to show. */
@Composable
fun Message(
    icon: ImageVector,
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(120.dp)) {
            Tile(MaterialShapes.Cookie12Sided.toShape(), MaterialTheme.colorScheme.secondaryContainer) {
                Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
        Text(
            detail,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}

/** The time for today's files, otherwise the date. */
fun formatWhen(context: Context, time: Long): String =
    if (DateUtils.isToday(time)) {
        DateFormat.getTimeFormat(context).format(time)
    } else {
        DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }
