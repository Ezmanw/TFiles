package dev.tfiles.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tfiles.app.BuildConfig
import dev.tfiles.app.data.Settings
import dev.tfiles.app.data.ThemeMode
import dev.tfiles.app.shizuku.ShizukuManager
import dev.tfiles.app.shizuku.ShizukuState

@Composable
fun SettingsScreen(settings: Settings, update: ((Settings) -> Settings) -> Unit, onBack: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    FilledTonalIconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            GroupTitle("Start folder")
            GroupedRow(first = true, last = settings.startFolder == Settings.defaultStartFolder, onClick = {}) {
                RowText(
                    settings.startFolder,
                    "To change it, open a folder and choose “Start here” from its menu.",
                    detailLines = 3,
                )
            }
            AnimatedVisibility(settings.startFolder != Settings.defaultStartFolder) {
                GroupedRow(first = false, last = true, onClick = { update { it.copy(startFolder = Settings.defaultStartFolder) } }) {
                    RowText("Use Downloads again", null)
                }
            }

            GroupTitle("Installing apps")
            ShizukuRow()
            ToggleRow(
                "Install with Shizuku", "Skips Android's confirmation. Used only while Shizuku is running.",
                settings.shizukuInstall, first = false, last = false,
            ) { on -> update { it.copy(shizukuInstall = on) } }
            ToggleRow(
                "Delete APKs after installing", "Only when the install worked.",
                settings.deleteAfterInstall, first = false, last = true,
            ) { on -> update { it.copy(deleteAfterInstall = on) } }

            GroupTitle("Look")
            ConnectedChoice(ThemeMode.entries, settings.theme, { it.label }, { theme -> update { it.copy(theme = theme) } }, Modifier.padding(bottom = 8.dp))
            val canUseWallpaper = Build.VERSION.SDK_INT >= 31
            if (canUseWallpaper) {
                ToggleRow("Colours from wallpaper", null, settings.dynamicColor, first = true, last = false) { on -> update { it.copy(dynamicColor = on) } }
            }
            ToggleRow("Pure black", "In the dark theme", settings.pureBlack, first = !canUseWallpaper, last = true) { on -> update { it.copy(pureBlack = on) } }

            GroupTitle("About")
            GroupedRow(first = true, last = true, onClick = {}) { RowText("TFiles", "Version ${BuildConfig.VERSION_NAME}") }
        }
    }
}

@Composable
private fun ShizukuRow() {
    val state by ShizukuManager.state.collectAsStateWithLifecycle()
    GroupedRow(first = true, last = false, onClick = {}, trailing = { ShizukuButton(state) }) {
        RowText("Shizuku", state.explanation, detailLines = 3)
    }
}

val ShizukuState.explanation: String
    get() = when (this) {
        ShizukuState.NotInstalled -> "Not installed. It lets TFiles open Android/data and install without asking."
        ShizukuState.NotRunning -> "Installed, but not running. Start it from the Shizuku app."
        ShizukuState.NoPermission -> "Running. TFiles still needs your permission to use it."
        ShizukuState.Connecting -> "Connecting"
        ShizukuState.Ready -> "Connected"
    }

/** The one next step towards a working connection. Shows nothing when there isn't one. */
@Composable
fun ShizukuButton(state: ShizukuState) {
    val context = LocalContext.current
    val (label, action) = when (state) {
        ShizukuState.NotInstalled -> "Get it" to {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
            } catch (_: ActivityNotFoundException) {
                // No browser.
            }
        }
        ShizukuState.NotRunning -> "Open" to {
            context.packageManager.getLaunchIntentForPackage(ShizukuManager.PACKAGE)?.let(context::startActivity)
            Unit
        }
        ShizukuState.NoPermission -> "Allow" to { ShizukuManager.requestPermission() }
        ShizukuState.Connecting, ShizukuState.Ready -> return
    }
    Button(onClick = action, shapes = ButtonDefaults.shapes()) { Text(label) }
}
