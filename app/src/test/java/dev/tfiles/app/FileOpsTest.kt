package dev.tfiles.app

import dev.tfiles.app.data.Fs
import dev.tfiles.app.data.LocalFs
import dev.tfiles.app.ops.Conflict
import dev.tfiles.app.ops.FileOps
import dev.tfiles.app.ops.Progress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileOpsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val ops = FileOps { LocalFs }
    private val quiet = Progress { _, _ -> }
    private lateinit var from: File
    private lateinit var to: File

    @Before
    fun setUp() {
        from = temp.newFolder("from")
        to = temp.newFolder("to")
    }

    private fun File.with(name: String, text: String = name) =
        File(this, name).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun File.tree(): Map<String, String> =
        walkTopDown().filter { it.isFile }.associate { it.relativeTo(this).path to it.readText() }

    /** Behaves like a second storage volume: files can't be renamed onto it, only copied. */
    private inner class SeparateVolumes : Fs by LocalFs {
        override fun rename(from: String, to: String) =
            File(from).parentFile!!.startsWith(this@FileOpsTest.to) == File(to).parentFile!!.startsWith(this@FileOpsTest.to) &&
                LocalFs.rename(from, to)
    }

    @Test
    fun `copies trees and keeps dates`() {
        val file = from.with("dir/sub/a.txt", "hello")
        file.setLastModified(1_600_000_000_000)
        var bytes = 0L
        ops.copy(listOf("$from/dir"), to.path, Conflict.KeepBoth) { _, count -> bytes += count }
        assertEquals(mapOf("dir/sub/a.txt" to "hello"), to.tree())
        assertEquals(1_600_000_000_000, File(to, "dir/sub/a.txt").lastModified())
        assertEquals(5, bytes)
        assertTrue(file.exists())
    }

    @Test
    fun `keeping both never touches the existing file`() {
        from.with("a.tar.gz", "new")
        to.with("a.tar.gz", "old")
        ops.copy(listOf("$from/a.tar.gz"), to.path, Conflict.KeepBoth, quiet)
        assertEquals(mapOf("a.tar.gz" to "old", "a.tar (1).gz" to "new"), to.tree())
    }

    @Test
    fun `replace merges folders, skip leaves them alone`() {
        from.with("d/shared", "new")
        from.with("d/added", "added")
        to.with("d/shared", "old")
        to.with("d/kept", "kept")
        assertEquals(listOf("$from/d"), ops.conflicts(listOf("$from/d"), to.path))
        ops.copy(listOf("$from/d"), to.path, Conflict.Skip, quiet)
        assertEquals(mapOf("d/shared" to "old", "d/kept" to "kept"), to.tree())
        ops.move(listOf("$from/d"), to.path, Conflict.Replace, quiet)
        assertEquals(mapOf("d/shared" to "new", "d/added" to "added", "d/kept" to "kept"), to.tree())
        assertFalse(File(from, "d").exists())
    }

    @Test
    fun `moves between volumes by copying`() {
        from.with("d/a", "1")
        from.with("d/e/b", "2")
        FileOps { SeparateVolumes() }.move(listOf("$from/d"), to.path, Conflict.KeepBoth, quiet)
        assertEquals(mapOf("d/a" to "1", "d/e/b" to "2"), to.tree())
        assertFalse(File(from, "d").exists())
    }

    @Test
    fun `cancelling a replace leaves the old file and no leftovers`() {
        from.with("a", "new")
        to.with("a", "old")
        assertThrows(IllegalStateException::class.java) {
            ops.copy(listOf("$from/a"), to.path, Conflict.Replace) { _, bytes -> check(bytes == 0L) }
        }
        assertEquals(mapOf("a" to "old"), to.tree())
    }

    @Test
    fun `cancelling a move between volumes keeps the original`() {
        from.with("a", "data")
        assertThrows(IllegalStateException::class.java) {
            FileOps { SeparateVolumes() }.move(listOf("$from/a"), to.path, Conflict.KeepBoth) { _, bytes -> check(bytes == 0L) }
        }
        assertEquals(mapOf("a" to "data"), from.tree())
        assertEquals(emptyMap<String, String>(), to.tree())
    }

    @Test
    fun `a folder can't go inside itself`() {
        from.with("d/a")
        assertThrows(IOException::class.java) { ops.move(listOf("$from/d"), "$from/d", Conflict.KeepBoth, quiet) }
        assertThrows(IOException::class.java) { ops.copy(listOf("$from"), "$from/d", Conflict.KeepBoth, quiet) }
        assertEquals(mapOf("d/a" to "d/a"), from.tree())
    }

    @Test
    fun `pasting into the same folder duplicates a copy and ignores a move`() {
        from.with("a.txt", "x")
        ops.move(listOf("$from/a.txt"), from.path, Conflict.Replace, quiet)
        assertEquals(mapOf("a.txt" to "x"), from.tree())
        ops.copy(listOf("$from/a.txt"), from.path, Conflict.Replace, quiet)
        assertEquals(mapOf("a.txt" to "x", "a (1).txt" to "x"), from.tree())
    }

    @Test
    fun `deleting a link leaves what it points to`() {
        to.with("precious")
        from.with("d/a")
        Files.createSymbolicLink(File(from, "d/link").toPath(), to.toPath())
        ops.delete(listOf("$from/d"), quiet)
        assertFalse(File(from, "d").exists())
        assertEquals(mapOf("precious" to "precious"), to.tree())
    }

    @Test
    fun `renames, but never over something else`() {
        from.with("a")
        from.with("b")
        assertThrows(IOException::class.java) { ops.rename("$from/a", "b") }
        assertThrows(IOException::class.java) { ops.rename("$from/a", "x/y") }
        assertEquals("$from/A", ops.rename("$from/a", "A"))
        assertEquals(mapOf("A" to "a", "b" to "b"), from.tree())
    }

    @Test
    fun `zip and unzip give the same files back`() {
        from.with("d/a.txt", "one")
        from.with("d/e/b.txt", "two")
        from.with("c.txt", "three")
        val zip = ops.zip(listOf("$from/d", "$from/c.txt"), to.path, quiet)
        assertEquals("to.zip", File(zip).name)
        val files = ops.unzip(File(zip), to.path, "out", quiet)
        assertEquals(from.tree(), File(to, "out").tree())
        assertEquals(setOf("$to/out/d/a.txt", "$to/out/d/e/b.txt", "$to/out/c.txt"), files.toSet())
        ops.unzip(File(zip), to.path, "out", quiet)
        assertEquals(from.tree(), File(to, "out (1)").tree())
    }

    @Test
    fun `an archive can't write outside its folder`() {
        val evil = File(from, "evil.zip")
        ZipOutputStream(evil.outputStream()).use {
            it.putNextEntry(ZipEntry("ok.txt"))
            it.write(1)
            it.putNextEntry(ZipEntry("../../escaped.txt"))
            it.write(1)
        }
        assertThrows(IOException::class.java) { ops.unzip(evil, to.path, null, quiet) }
        assertEquals(emptyList<File>(), to.listFiles()!!.toList())
        assertFalse(File(temp.root, "escaped.txt").exists())
    }

    @Test
    fun `a file that isn't an archive leaves nothing behind`() {
        val fake = from.with("fake.zip", "not a zip")
        assertThrows(IOException::class.java) { ops.unzip(fake, to.path, "fake", quiet) }
        assertEquals(emptyList<File>(), to.listFiles()!!.toList())
    }

    private fun zipOf(vararg entries: Pair<String, String>) = File(from, "z.zip").also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }

    @Test
    fun `extracting without a folder keeps everything that was there`() {
        to.with("app.apk", "mine")
        to.with("docs/mine.txt", "mine")
        val files = ops.unzip(zipOf("app.apk" to "new", "docs/a.txt" to "a", "docs/b.txt" to "b"), to.path, null, quiet)
        assertEquals(
            mapOf("app.apk" to "mine", "docs/mine.txt" to "mine", "app (1).apk" to "new", "docs (1)/a.txt" to "a", "docs (1)/b.txt" to "b"),
            to.tree(),
        )
        assertEquals(listOf("$to/app (1).apk", "$to/docs (1)/a.txt", "$to/docs (1)/b.txt"), files)
    }

    @Test
    fun `cancelling an extract only removes what it made`() {
        to.with("a", "mine")
        to.with("other", "mine")
        val zip = zipOf("a" to "new", "b" to "new", "c" to "new")
        assertThrows(IllegalStateException::class.java) { ops.unzip(zip, to.path, null) { name, _ -> check(name != "c") } }
        assertEquals(mapOf("a" to "mine", "other" to "mine"), to.tree())
    }
}
