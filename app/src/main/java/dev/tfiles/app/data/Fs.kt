package dev.tfiles.app.data

import dev.tfiles.app.shizuku.ShizukuManager
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files

/** The few primitive operations everything else is built from. All of them block. */
interface Fs {
    /** Null when the folder can't be read. */
    fun list(path: String): List<FileItem>?
    fun stat(path: String): FileItem?
    fun mkdir(path: String): Boolean
    /** Deletes one file or one empty folder. Never follows links. */
    fun deleteOne(path: String): Boolean
    /** Replaces an existing file at [to]. */
    fun rename(from: String, to: String): Boolean
    fun read(path: String): InputStream
    fun write(path: String): OutputStream
    fun setModified(path: String, time: Long)
    /** Links are deleted, not descended into. */
    fun isLink(path: String): Boolean
}

object LocalFs : Fs {
    override fun list(path: String): List<FileItem>? = File(path).listFiles()?.map(::item)

    override fun stat(path: String): FileItem? = File(path).takeIf { it.exists() }?.let(::item)

    private fun item(file: File): FileItem {
        val isDir = file.isDirectory
        return FileItem(file.path, isDir, if (isDir) 0 else file.length(), file.lastModified())
    }

    override fun mkdir(path: String) = File(path).mkdir()
    override fun deleteOne(path: String) = File(path).delete()
    override fun rename(from: String, to: String) = File(from).renameTo(File(to))
    override fun read(path: String): InputStream = FileInputStream(path)
    override fun write(path: String): OutputStream = FileOutputStream(path)
    override fun setModified(path: String, time: Long) {
        File(path).setLastModified(time)
    }

    override fun isLink(path: String) = Files.isSymbolicLink(File(path).toPath())
}

/** Thrown when a path is only reachable through Shizuku and Shizuku isn't ready. */
class NeedsShizukuException : IOException("This folder needs Shizuku")

object FsRouter {
    private val restricted = Regex("^/storage/[^/]+(/\\d+)?/Android/(data|obb)(/.*)?$")

    /** Android hides these from every app, even with all-files access. */
    fun isRestricted(path: String): Boolean = restricted.matches(path)

    private fun isSharedStorage(path: String) = path.startsWith("/storage/") && path != "/storage/emulated"

    fun of(path: String): Fs {
        if (isRestricted(path)) return ShizukuManager.fs() ?: throw NeedsShizukuException()
        if (isSharedStorage(path) || File(path).canRead()) return LocalFs
        return ShizukuManager.fs() ?: LocalFs
    }
}
