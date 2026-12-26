package dev.tfiles.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

data class Settings(
    val startFolder: String = defaultStartFolder,
    val sort: Sort = Sort(),
    val foldersFirst: Boolean = true,
    val showHidden: Boolean = false,
    val grid: Boolean = false,
    val dateHeaders: Boolean = true,
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val pureBlack: Boolean = false,
    val shizukuInstall: Boolean = true,
    val deleteAfterInstall: Boolean = false,
    val pinned: List<String> = emptyList(),
) {
    companion object {
        val storageRoot: String get() = Environment.getExternalStorageDirectory().path
        val defaultStartFolder: String
            get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path
    }
}

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state.asStateFlow()

    @Synchronized
    fun update(change: (Settings) -> Settings) {
        val next = change(_state.value)
        _state.value = next
        prefs.edit {
            putString("startFolder", next.startFolder)
            putString("sortBy", next.sort.by.name)
            putBoolean("sortAscending", next.sort.ascending)
            putBoolean("foldersFirst", next.foldersFirst)
            putBoolean("showHidden", next.showHidden)
            putBoolean("grid", next.grid)
            putBoolean("dateHeaders", next.dateHeaders)
            putString("theme", next.theme.name)
            putBoolean("dynamicColor", next.dynamicColor)
            putBoolean("pureBlack", next.pureBlack)
            putBoolean("shizukuInstall", next.shizukuInstall)
            putBoolean("deleteAfterInstall", next.deleteAfterInstall)
            putString("pinned", next.pinned.joinToString("\n"))
        }
    }

    private fun load(): Settings {
        val base = Settings()
        return Settings(
            startFolder = prefs.getString("startFolder", null) ?: base.startFolder,
            sort = Sort(
                enumOr(prefs.getString("sortBy", null), base.sort.by),
                prefs.getBoolean("sortAscending", base.sort.ascending),
            ),
            foldersFirst = prefs.getBoolean("foldersFirst", base.foldersFirst),
            showHidden = prefs.getBoolean("showHidden", base.showHidden),
            grid = prefs.getBoolean("grid", base.grid),
            dateHeaders = prefs.getBoolean("dateHeaders", base.dateHeaders),
            theme = enumOr(prefs.getString("theme", null), base.theme),
            dynamicColor = prefs.getBoolean("dynamicColor", base.dynamicColor),
            pureBlack = prefs.getBoolean("pureBlack", base.pureBlack),
            shizukuInstall = prefs.getBoolean("shizukuInstall", base.shizukuInstall),
            deleteAfterInstall = prefs.getBoolean("deleteAfterInstall", base.deleteAfterInstall),
            pinned = prefs.getString("pinned", null)?.split('\n')?.filter { it.isNotEmpty() } ?: base.pinned,
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default
}
