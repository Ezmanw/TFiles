package dev.tfiles.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import dev.tfiles.app.BuildConfig
import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.Fs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class ShizukuState { NotInstalled, NotRunning, NoPermission, Connecting, Ready }

object ShizukuManager {
    const val PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 7

    private lateinit var app: Context
    private val _state = MutableStateFlow(ShizukuState.NotInstalled)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    @Volatile
    private var service: IFileService? = null

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(app.packageName, FileService::class.java.name))
            .daemon(false)
            .processNameSuffix("files")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                service = IFileService.Stub.asInterface(binder)
                _state.value = ShizukuState.Ready
            } else {
                refresh()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            _state.value = idleState()
        }
    }

    fun init(context: Context) {
        app = context.applicationContext
        _state.value = idleState()
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener {
            service = null
            _state.value = idleState()
        }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
    }

    /** Re-reads the state, and connects when that's possible. */
    fun refresh() {
        if (service?.asBinder()?.pingBinder() == true) {
            _state.value = ShizukuState.Ready
            return
        }
        service = null
        val idle = idleState()
        _state.value = idle
        if (idle == ShizukuState.Connecting) {
            try {
                Shizuku.bindUserService(args, connection)
            } catch (_: RuntimeException) {
                _state.value = ShizukuState.NotRunning
            }
        }
    }

    fun requestPermission() {
        try {
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (_: RuntimeException) {
            refresh()
        }
    }

    private fun idleState(): ShizukuState = try {
        when {
            !Shizuku.pingBinder() -> if (isInstalled()) ShizukuState.NotRunning else ShizukuState.NotInstalled
            Shizuku.isPreV11() -> ShizukuState.NotRunning
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuState.NoPermission
            else -> ShizukuState.Connecting
        }
    } catch (_: RuntimeException) {
        ShizukuState.NotRunning
    }

    private fun isInstalled() = try {
        app.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun service(): IFileService? = service

    fun fs(): Fs? = service?.let(::ShizukuFs)
}

/** Binder failures surface as [IOException], like any other failed file access. */
private data class ShizukuFs(private val service: IFileService) : Fs {

    private inline fun <T> call(block: IFileService.() -> T): T = try {
        service.block()
    } catch (e: RemoteException) {
        throw IOException("Lost the connection to Shizuku", e)
    }

    override fun list(path: String): List<FileItem>? {
        val pipe = call { list(path) } ?: return null
        val prefix = path.trimEnd('/')
        return DataInputStream(ParcelFileDescriptor.AutoCloseInputStream(pipe).buffered()).use { input ->
            List(input.readInt()) {
                FileItem("$prefix/${input.readUTF()}", input.readBoolean(), input.readLong(), input.readLong())
            }
        }
    }

    override fun stat(path: String): FileItem? {
        val (exists, isDir, size, modified) = call { stat(path) }
        return if (exists == 1L) FileItem(path, isDir == 1L, size, modified) else null
    }

    override fun mkdir(path: String) = call { mkdir(path) }
    override fun deleteOne(path: String) = call { deleteOne(path) }
    override fun rename(from: String, to: String) = call { rename(from, to) }
    override fun setModified(path: String, time: Long) = call { setModified(path, time) }
    override fun isLink(path: String) = call { stat(path) }[4] == 1L

    override fun read(path: String): InputStream =
        ParcelFileDescriptor.AutoCloseInputStream(open(path, write = false))

    override fun write(path: String): OutputStream =
        ParcelFileDescriptor.AutoCloseOutputStream(open(path, write = true))

    private fun open(path: String, write: Boolean): ParcelFileDescriptor =
        call { open(path, write) } ?: throw IOException("Can't open ${path.substringAfterLast('/')}")
}
