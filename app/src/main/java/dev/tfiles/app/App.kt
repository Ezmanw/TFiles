package dev.tfiles.app

import android.app.Application
import dev.tfiles.app.data.SettingsStore
import dev.tfiles.app.install.ApkInstaller
import dev.tfiles.app.ops.FileOps
import dev.tfiles.app.ops.OpsManager
import dev.tfiles.app.shizuku.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { SettingsStore(this) }
    val ops by lazy { OpsManager(this, scope) }
    val fileOps = FileOps()
    val installer by lazy { ApkInstaller(this) }

    override fun onCreate() {
        super.onCreate()
        ShizukuManager.init(this)
        // Copies made for sharing and installing. Anything left is from an earlier run.
        scope.launch(Dispatchers.IO) {
            File(cacheDir, "install").deleteRecursively()
            File(cacheDir, "shared").deleteRecursively()
            File(cacheDir, "incoming").deleteRecursively()
        }
    }
}
