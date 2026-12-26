package dev.tfiles.app.ops

import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.Fs
import dev.tfiles.app.data.FsRouter
import dev.tfiles.app.data.isInside
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class Conflict { KeepBoth, Replace, Skip }

/** Reports work done. Implementations may throw to cancel, so every loop calls it. */
fun interface Progress {
    fun advance(name: String, bytes: Long)
}

/**
 * Blocking file operations. New content is always written to a temporary name and renamed once it
 * is complete, so a failure or a cancel never leaves half a file, or destroys the one being replaced.
 */
class FileOps(private val route: (String) -> Fs = FsRouter::of) {

    fun totalSize(paths: List<String>): Long = paths.sumOf { path ->
        val item = route(path).stat(path)
        when {
            item == null -> 0L
            !item.isDir -> item.size
            route(path).isLink(path) -> 0L
            else -> totalSize(children(path).map(FileItem::path))
        }
    }

    fun conflicts(sources: List<String>, targetDir: String): List<String> =
        sources.filter { parentOf(it) != targetDir && exists(join(targetDir, nameOf(it))) }

    fun copy(sources: List<String>, targetDir: String, conflict: Conflict, progress: Progress) =
        transfer(sources, targetDir, conflict, move = false, progress)

    fun move(sources: List<String>, targetDir: String, conflict: Conflict, progress: Progress) =
        transfer(sources, targetDir, conflict, move = true, progress)

    private fun transfer(sources: List<String>, targetDir: String, conflict: Conflict, move: Boolean, progress: Progress) {
        for (source in sources) {
            if (isInside(targetDir, source)) throw IOException("Can't put ${nameOf(source)} inside itself")
            val sameFolder = parentOf(source) == targetDir
            if (sameFolder && move) continue
            val wanted = join(targetDir, nameOf(source))
            val target = when {
                !exists(wanted) -> wanted
                sameFolder || conflict == Conflict.KeepBoth -> uniquePath(wanted)
                conflict == Conflict.Skip -> continue
                else -> wanted
            }
            transferTree(source, target, move, progress)
        }
    }

    /** Folders that exist on both sides are merged. Files that do are replaced. */
    private fun transferTree(source: String, target: String, move: Boolean, progress: Progress) {
        val from = route(source)
        val to = route(target)
        val item = from.stat(source) ?: throw IOException("${nameOf(source)} no longer exists")
        val existing = to.stat(target)
        progress.advance(item.name, 0)
        if (existing != null && existing.isDir != item.isDir) {
            throw IOException("${item.name} is a file in one place and a folder in the other")
        }
        if (move && from == to && (existing == null || !item.isDir)) {
            val size = totalSize(listOf(source))
            if (from.rename(source, target)) {
                progress.advance(item.name, size)
                return
            }
        }
        if (item.isDir) {
            if (existing == null && !to.mkdir(target)) throw IOException("Can't create ${item.name}")
            for (child in children(source)) transferTree(child.path, join(target, child.name), move, progress)
        } else {
            from.read(source).use { writeSafely(it, target, item.modified, progress) }
        }
        if (move && !from.deleteOne(source)) throw IOException("Copied ${item.name}, but can't delete the original")
    }

    private fun writeSafely(input: InputStream, target: String, modified: Long?, progress: Progress) {
        val fs = route(target)
        val name = nameOf(target)
        val temporary = temporaryPath(parentOf(target))
        try {
            fs.write(temporary).use { output ->
                val buffer = ByteArray(1 shl 18)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    progress.advance(name, count.toLong())
                }
            }
            modified?.let { fs.setModified(temporary, it) }
            if (!fs.rename(temporary, target)) throw IOException("Can't write $name")
        } catch (e: Throwable) {
            runCatching { fs.deleteOne(temporary) }
            throw e
        }
    }

    fun delete(paths: List<String>, progress: Progress) {
        for (path in paths) deleteTree(path, progress)
    }

    private fun deleteTree(path: String, progress: Progress) {
        val fs = route(path)
        progress.advance(nameOf(path), 0)
        if (!fs.isLink(path)) {
            val item = fs.stat(path) ?: return
            if (item.isDir) children(path).forEach { deleteTree(it.path, progress) }
        }
        if (!fs.deleteOne(path)) throw IOException("Can't delete ${nameOf(path)}")
    }

    fun rename(path: String, newName: String): String {
        nameProblem(newName)?.let { throw IOException(it) }
        val target = join(parentOf(path), newName)
        if (target == path) return path
        // Shared storage ignores case, so changing only the case of a name isn't a clash.
        if (!target.equals(path, ignoreCase = true) && exists(target)) throw IOException("$newName already exists")
        if (!route(path).rename(path, target)) throw IOException("Can't rename ${nameOf(path)}")
        return target
    }

    fun createFolder(parent: String, name: String): String {
        nameProblem(name)?.let { throw IOException(it) }
        val target = join(parent, name)
        if (exists(target)) throw IOException("$name already exists")
        if (!route(parent).mkdir(target)) throw IOException("Can't create a folder here")
        return target
    }

    fun zip(sources: List<String>, targetDir: String, progress: Progress): String {
        val base = if (sources.size == 1) nameOf(sources[0]).let { if (isDir(sources[0])) it else stem(it) } else nameOf(targetDir)
        val target = uniquePath(join(targetDir, "${base.ifEmpty { "Archive" }}.zip"))
        val fs = route(target)
        val temporary = temporaryPath(targetDir)
        try {
            ZipOutputStream(fs.write(temporary).buffered(1 shl 18)).use { out ->
                sources.forEach { addToZip(out, it, nameOf(it), progress) }
            }
            if (!fs.rename(temporary, target)) throw IOException("Can't write ${nameOf(target)}")
        } catch (e: Throwable) {
            runCatching { fs.deleteOne(temporary) }
            throw e
        }
        return target
    }

    private fun addToZip(out: ZipOutputStream, path: String, entryName: String, progress: Progress) {
        val fs = route(path)
        val item = fs.stat(path) ?: return
        if (item.isDir) {
            if (fs.isLink(path)) return
            out.putNextEntry(ZipEntry("$entryName/").apply { time = item.modified })
            out.closeEntry()
            children(path).forEach { addToZip(out, it.path, "$entryName/${it.name}", progress) }
            return
        }
        out.putNextEntry(ZipEntry(entryName).apply { time = item.modified })
        fs.read(path).use { input ->
            val buffer = ByteArray(1 shl 18)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                progress.advance(item.name, count.toLong())
            }
        }
        out.closeEntry()
    }

    /**
     * Extracts into a new folder called [folderName], or right into [targetDir] when that's null.
     * Nothing existing is ever overwritten: whatever clashes gets a new name. Returns the files.
     */
    fun unzip(archive: File, targetDir: String, folderName: String?, progress: Progress): List<String> {
        // Everything made directly inside targetDir, by its name in the archive. Undone on failure.
        val made = LinkedHashMap<String, String>()
        val files = LinkedHashSet<String>()
        try {
            openZip(archive).use { zip ->
                if (zip.size() == 0) throw IOException("This zip is empty")
                val root = folderName?.let { name ->
                    uniquePath(join(targetDir, name)).also {
                        if (!route(it).mkdir(it)) throw IOException("Can't create $name")
                        made[""] = it
                    }
                }
                for (entry in zip.entries()) {
                    val parts = entry.name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
                    // An entry like "../../x" would land outside the folder being extracted into.
                    if (".." in parts) throw IOException("This zip contains unsafe paths")
                    if (parts.isEmpty()) continue
                    val top = if (root != null) join(root, parts[0]) else made.getOrPut(parts[0]) { uniquePath(join(targetDir, parts[0])) }
                    val path = parts.drop(1).fold(top, ::join)
                    makeFolders(if (entry.isDirectory) path else parentOf(path), root ?: targetDir)
                    if (!entry.isDirectory) {
                        zip.getInputStream(entry).use { writeSafely(it, path, entry.time.takeIf { it > 0 }, progress) }
                        files += path
                    }
                }
            }
        } catch (e: Throwable) {
            made.values.forEach { path -> runCatching { deleteTree(path) { _, _ -> } } }
            throw e
        }
        return files.toList()
    }

    private fun openZip(archive: File) = try {
        ZipFile(archive)
    } catch (e: ZipException) {
        throw IOException("This isn't a zip file, or it's damaged", e)
    }

    private fun makeFolders(path: String, base: String) {
        if (path == base || exists(path)) return
        makeFolders(parentOf(path), base)
        if (!route(path).mkdir(path)) throw IOException("Can't create ${nameOf(path)}")
    }

    private fun exists(path: String) = route(path).stat(path) != null
    private fun isDir(path: String) = route(path).stat(path)?.isDir == true
    private fun children(path: String): List<FileItem> =
        route(path).list(path) ?: throw IOException("Can't read ${nameOf(path)}")

    private fun temporaryPath(dir: String) = join(dir, ".tfiles-${UUID.randomUUID()}.part")

    /** "name.txt", then "name (1).txt", "name (2).txt" and so on. */
    fun uniquePath(path: String): String {
        if (!exists(path)) return path
        val parent = parentOf(path)
        val name = nameOf(path)
        val stem = if (isDir(path)) name else stem(name)
        val suffix = name.removePrefix(stem)
        return generateSequence(1) { it + 1 }.map { join(parent, "$stem ($it)$suffix") }.first { !exists(it) }
    }

    companion object {
        fun nameOf(path: String) = path.substringAfterLast('/')
        fun parentOf(path: String) = path.substringBeforeLast('/').ifEmpty { "/" }
        fun join(parent: String, name: String) = "${parent.trimEnd('/')}/$name"
        fun stem(name: String): String = name.lastIndexOf('.').let { if (it > 0) name.substring(0, it) else name }

        /** Why [name] can't be used, or null when it can. */
        fun nameProblem(name: String): String? = when {
            name.isBlank() -> "Enter a name"
            name == "." || name == ".." -> "That name is reserved"
            name.any { it in "/\\:*?\"<>|" || it < ' ' } -> "Names can't contain / \\ : * ? \" < > |"
            name.toByteArray().size > 255 -> "That name is too long"
            else -> null
        }
    }
}
