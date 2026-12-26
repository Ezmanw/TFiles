package dev.tfiles.app.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import dev.tfiles.app.data.FileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

enum class InstallStatus(val action: String) {
    New("Install"), Update("Update"), Installed("Reinstall"), Older("Older")
}

data class ApkInfo(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val icon: Bitmap?,
)

data class InstalledVersion(val versionName: String, val versionCode: Long)

fun statusOf(apk: Long, installed: Long?): InstallStatus = when {
    installed == null -> InstallStatus.New
    apk > installed -> InstallStatus.Update
    apk == installed -> InstallStatus.Installed
    else -> InstallStatus.Older
}

object ApkInfoLoader {
    private val cache = LruCache<Triple<String, Long, Long>, ApkInfo>(200)
    private val slots = Semaphore(3)

    /** Goes up whenever something was installed, so that visible rows look again. */
    val installs = MutableStateFlow(0)

    fun installsChanged() = installs.update { it + 1 }

    fun cached(item: FileItem): ApkInfo? = cache[key(item)]

    suspend fun load(context: Context, item: FileItem): ApkInfo? {
        if (item.kind != dev.tfiles.app.data.Kind.Apk || item.isApkBundle) return null
        cached(item)?.let { return it }
        return withContext(Dispatchers.IO) { slots.withPermit { read(context, item) } }?.also { cache.put(key(item), it) }
    }

    private fun key(item: FileItem) = Triple(item.path, item.modified, item.size)

    @Suppress("DEPRECATION")
    private fun read(context: Context, item: FileItem): ApkInfo? = try {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(item.path, PackageManager.GET_PERMISSIONS)
        info?.applicationInfo?.let { app ->
            app.sourceDir = item.path
            app.publicSourceDir = item.path
            ApkInfo(
                packageName = info.packageName,
                label = app.loadLabel(pm).toString(),
                versionName = info.versionName.orEmpty(),
                versionCode = info.longVersionCode,
                minSdk = app.minSdkVersion,
                targetSdk = app.targetSdkVersion,
                permissions = info.requestedPermissions.orEmpty().toList(),
                icon = app.loadIcon(pm)?.toBitmap(144, 144),
            )
        }
    } catch (_: Exception) {
        // A broken or half-downloaded APK can fail in many ways. It's shown as a plain file.
        null
    }

    suspend fun installed(context: Context, packageName: String): InstalledVersion? = withContext(Dispatchers.IO) {
        try {
            val info: PackageInfo = context.packageManager.getPackageInfo(packageName, 0)
            InstalledVersion(info.versionName.orEmpty(), info.longVersionCode)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }
}
