package dev.tfiles.app.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.FsRouter
import dev.tfiles.app.shizuku.IFileService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

class InstallCancelled : Exception()

class ApkInstaller(private val context: Context) {

    private class Part(val size: Long, val open: () -> InputStream)

    /** Returns once the app is installed. Throws [IOException] with a readable reason when it can't be. */
    suspend fun install(item: FileItem, shizuku: IFileService?) = withContext(Dispatchers.IO) {
        val unpacked = File(context.cacheDir, "install/${UUID.randomUUID()}")
        try {
            val parts = if (item.isApkBundle) {
                unpack(item, unpacked)
            } else {
                listOf(Part(item.size) { FsRouter.of(item.path).read(item.path) })
            }
            if (shizuku != null) installWithShizuku(shizuku, parts) else installWithSystem(parts)
        } finally {
            unpacked.deleteRecursively()
        }
        ApkInfoLoader.installsChanged()
    }

    private fun unpack(item: FileItem, folder: File): List<Part> {
        folder.mkdirs()
        val files = mutableMapOf<String, File>()
        ZipInputStream(FsRouter.of(item.path).read(item.path).buffered(1 shl 18)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory || !entry.name.endsWith(".apk", ignoreCase = true)) continue
                val file = File(folder, "${files.size}.apk")
                file.outputStream().use { zip.copyTo(it, 1 shl 18) }
                files[entry.name] = file
            }
        }
        if (files.isEmpty()) throw IOException("There are no APKs inside this file")
        return selectSplits(files.keys.toList(), Build.SUPPORTED_ABIS.toList())
            .map { name -> files.getValue(name).let { Part(it.length(), it::inputStream) } }
    }

    private fun installWithShizuku(service: IFileService, parts: List<Part>) {
        try {
            val session = service.installBegin(parts.sumOf { it.size }, Process.myUid() / 100_000)
            if (session.startsWith("!")) throw IOException(explain(session.drop(1)))
            try {
                parts.forEachIndexed { index, part ->
                    val pipe = ParcelFileDescriptor.AutoCloseOutputStream(service.installWrite(session, index, part.size))
                    try {
                        part.open().use { input -> pipe.use { input.copyTo(it, 1 shl 18) } }
                    } catch (e: IOException) {
                        // When pm refuses the APK the pipe breaks. installFinish knows the real reason.
                        val reason = service.installFinish(session)
                        throw IOException(reason?.let(::explain) ?: e.message, e)
                    }
                }
            } catch (e: IOException) {
                runCatching { service.installAbandon(session) }
                throw e
            }
            service.installFinish(session)?.let { throw IOException(explain(it)) }
        } catch (e: RemoteException) {
            throw IOException("Lost the connection to Shizuku", e)
        }
    }

    private suspend fun installWithSystem(parts: List<Part>) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            setSize(parts.sumOf { it.size })
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        val result = CompletableDeferred<Unit>()
        waiting[id] = result
        try {
            installer.openSession(id).use { session ->
                parts.forEachIndexed { index, part ->
                    session.openWrite("$index.apk", 0, part.size).use { out ->
                        part.open().use { it.copyTo(out, 1 shl 18) }
                        session.fsync(out)
                    }
                }
                val callback = PendingIntent.getBroadcast(
                    context, id, Intent(context, InstallReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(callback.intentSender)
            }
            result.await()
        } catch (e: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw e
        } finally {
            waiting.remove(id)
        }
    }

    companion object {
        internal val waiting = ConcurrentHashMap<Int, CompletableDeferred<Unit>>()

        private val abis = listOf("arm64_v8a", "armeabi_v7a", "armeabi", "x86_64", "x86", "mips64", "mips")

        /** Drops the splits built for other processors. Everything else can be installed safely. */
        fun selectSplits(names: List<String>, supportedAbis: List<String>): List<String> {
            fun abiOf(name: String): String? {
                val config = name.substringAfterLast('/').removeSuffix(".apk").replace('-', '_')
                    .substringAfter("config.", missingDelimiterValue = "")
                    .ifEmpty { name.substringAfterLast('/').removeSuffix(".apk").replace('-', '_').substringAfter("base_", "") }
                return abis.firstOrNull { it == config }
            }
            val present = names.mapNotNull(::abiOf).toSet()
            val best = supportedAbis.map { it.replace('-', '_') }.firstOrNull { it in present }
            return names.filter { name -> abiOf(name).let { it == null || it == best } }
        }

        /** Turns the package manager's codes into something a person can act on. */
        fun explain(message: String): String = when {
            "UPDATE_INCOMPATIBLE" in message || "signatures do not match" in message ->
                "The installed version is signed with a different key. Uninstall it first."
            "VERSION_DOWNGRADE" in message -> "A newer version is already installed. Uninstall it first."
            "INSUFFICIENT_STORAGE" in message -> "There isn't enough free storage."
            "OLDER_SDK" in message -> "This app needs a newer version of Android."
            "DEPRECATED_SDK_VERSION" in message -> "This app was made for a very old version of Android, which blocks it."
            "NO_MATCHING_ABIS" in message -> "This app wasn't built for this phone's processor."
            "MISSING_SPLIT" in message -> "Part of this app is missing. Look for a complete APK."
            "INVALID_APK" in message || "NOT_APK" in message || "PARSE_FAILED" in message ->
                "This APK is damaged, or didn't finish downloading."
            "USER_RESTRICTED" in message -> "This phone blocks installs over USB or ADB. Allow them in Developer options."
            else -> message.lineSequence().firstOrNull { it.isNotBlank() }?.take(200) ?: "Install failed"
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val result = ApkInstaller.waiting[id]
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> result?.complete(Unit)
            PackageInstaller.STATUS_FAILURE_ABORTED -> result?.completeExceptionally(InstallCancelled())
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed ($status)"
                result?.completeExceptionally(IOException(ApkInstaller.explain(message)))
            }
        }
    }
}
