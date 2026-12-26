package dev.tfiles.app.shizuku

import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Runs in a separate process started by Shizuku, with the shell's (or root's) file access. */
@Keep
class FileService : IFileService.Stub() {

    override fun destroy() = exitProcess(0)

    override fun list(path: String): ParcelFileDescriptor? {
        val files = File(path).listFiles() ?: return null
        val (read, write) = ParcelFileDescriptor.createPipe()
        thread(name = "list") {
            try {
                DataOutputStream(BufferedOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(write))).use { out ->
                    out.writeInt(files.size)
                    for (file in files) {
                        val isDir = file.isDirectory
                        out.writeUTF(file.name)
                        out.writeBoolean(isDir)
                        out.writeLong(if (isDir) 0 else file.length())
                        out.writeLong(file.lastModified())
                    }
                }
            } catch (_: IOException) {
                // The app stopped reading.
            }
        }
        return read
    }

    override fun stat(path: String): LongArray {
        val file = File(path)
        fun Boolean.long() = if (this) 1L else 0L
        return longArrayOf(
            file.exists().long(),
            file.isDirectory.long(),
            if (file.isDirectory) 0 else file.length(),
            file.lastModified(),
            Files.isSymbolicLink(file.toPath()).long(),
        )
    }

    override fun mkdir(path: String) = File(path).mkdir()
    override fun deleteOne(path: String) = File(path).delete()
    override fun rename(from: String, to: String) = File(from).renameTo(File(to))

    override fun open(path: String, write: Boolean): ParcelFileDescriptor? = try {
        val mode = if (write) {
            ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
        } else {
            ParcelFileDescriptor.MODE_READ_ONLY
        }
        ParcelFileDescriptor.open(File(path), mode)
    } catch (_: IOException) {
        null
    }

    override fun setModified(path: String, time: Long) {
        File(path).setLastModified(time)
    }

    /** Results of the writes of each open install session. */
    private val writes = ConcurrentHashMap<String, MutableList<Future<String>>>()
    private val executor = Executors.newCachedThreadPool()

    override fun installBegin(totalSize: Long, userId: Int): String {
        val output = pm("install-create", "-r", "--user", "$userId", "-S", "$totalSize")
        val session = Regex("\\[(\\d+)]").find(output)?.groupValues?.get(1) ?: return "!$output"
        writes[session] = mutableListOf()
        return session
    }

    override fun installWrite(session: String, index: Int, size: Long): ParcelFileDescriptor {
        val (read, write) = ParcelFileDescriptor.createPipe()
        writes.getValue(session) += executor.submit<String> {
            pm("install-write", "-S", "$size", session, "$index.apk", "-", input = read)
        }
        return write
    }

    override fun installFinish(session: String): String? {
        val failed = writes.remove(session).orEmpty().map { it.get() }.firstOrNull { !it.contains("Success") }
        if (failed != null) {
            pm("install-abandon", session)
            return failed
        }
        val result = pm("install-commit", session)
        return if (result.contains("Success")) null else result
    }

    override fun installAbandon(session: String) {
        writes.remove(session)
        pm("install-abandon", session)
    }

    private fun pm(vararg args: String, input: ParcelFileDescriptor? = null): String = try {
        val process = ProcessBuilder("pm", *args).redirectErrorStream(true).start()
        try {
            process.outputStream.use { out ->
                input?.let { ParcelFileDescriptor.AutoCloseInputStream(it).use { apk -> apk.copyTo(out, 1 shl 18) } }
            }
        } catch (_: IOException) {
            // pm quit early. Its output says why.
        }
        val output = process.inputStream.bufferedReader().readText().trim()
        process.waitFor()
        output.ifEmpty { "pm ${args.first()} gave no result" }
    } catch (e: IOException) {
        e.message ?: "Can't run pm"
    }
}
