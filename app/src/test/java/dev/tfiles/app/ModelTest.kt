package dev.tfiles.app

import dev.tfiles.app.data.FileItem
import dev.tfiles.app.data.FsRouter
import dev.tfiles.app.data.Kind
import dev.tfiles.app.data.Sort
import dev.tfiles.app.data.SortBy
import dev.tfiles.app.data.arranged
import dev.tfiles.app.data.compareNatural
import dev.tfiles.app.data.dateGroup
import dev.tfiles.app.data.isInside
import dev.tfiles.app.install.ApkInstaller
import dev.tfiles.app.install.InstallStatus
import dev.tfiles.app.install.statusOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ModelTest {
    private fun file(name: String, modified: Long = 0, size: Long = 0, dir: Boolean = false) =
        FileItem("/x/$name", dir, size, modified)

    private fun List<FileItem>.names() = map { it.name }

    @Test
    fun `newest first is the default, with folders on top`() {
        val items = listOf(file("old", 1), file("new", 9), file("folder", 0, dir = true), file("mid", 5))
        assertEquals(listOf("folder", "new", "mid", "old"), items.arranged(Sort(), foldersFirst = true, showHidden = false).names())
        assertEquals(listOf("new", "mid", "old", "folder"), items.arranged(Sort(), foldersFirst = false, showHidden = false).names())
    }

    @Test
    fun `hidden files only show when asked for`() {
        val items = listOf(file(".nomedia"), file("a"))
        assertEquals(listOf("a"), items.arranged(Sort(), true, showHidden = false).names())
        assertEquals(2, items.arranged(Sort(), true, showHidden = true).size)
    }

    @Test
    fun `numbers in names sort by value`() {
        val names = listOf("file 10", "File 2", "file 1", "file 002b", "a")
        assertEquals(listOf("a", "file 1", "File 2", "file 002b", "file 10"), names.sortedWith(::compareNatural))
        assertEquals(0, compareNatural("same", "same"))
    }

    @Test
    fun `sorts by size and type`() {
        val items = listOf(file("b.apk", size = 5), file("a.png", size = 9), file("c.apk", size = 1))
        assertEquals(listOf("a.png", "b.apk", "c.apk"), items.arranged(Sort(SortBy.Size, false), true, true).names())
        assertEquals(listOf("b.apk", "c.apk", "a.png"), items.arranged(Sort(SortBy.Type, true), true, true).names())
    }

    @Test
    fun `date headings`() {
        val today = LocalDate.of(2026, 3, 20)
        fun group(date: LocalDate) = dateGroup(date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), today, ZoneOffset.UTC)
        assertEquals("Today", group(today))
        assertEquals("Today", group(today.plusDays(1)))
        assertEquals("Yesterday", group(today.minusDays(1)))
        assertEquals("Earlier this week", group(today.minusDays(6)))
        assertEquals("Earlier this month", group(today.minusDays(7)))
        assertEquals("February", group(LocalDate.of(2026, 2, 27)))
        assertEquals("December 2025", group(LocalDate.of(2025, 12, 31)))
    }

    @Test
    fun `kinds and bundles`() {
        assertEquals(Kind.Apk, Kind.of("App.APK"))
        assertEquals(Kind.Other, Kind.of("noextension"))
        assertTrue(file("a.xapk").isApkBundle)
        assertFalse(file("a.apk").isApkBundle)
    }

    @Test
    fun `only the folders Android hides need Shizuku`() {
        assertTrue(FsRouter.isRestricted("/storage/emulated/0/Android/data"))
        assertTrue(FsRouter.isRestricted("/storage/emulated/0/Android/obb/com.game/main.obb"))
        assertTrue(FsRouter.isRestricted("/storage/1234-ABCD/Android/data/x"))
        assertFalse(FsRouter.isRestricted("/storage/emulated/0/Android"))
        assertFalse(FsRouter.isRestricted("/storage/emulated/0/Android/media/x"))
        assertFalse(FsRouter.isRestricted("/storage/emulated/0/Download/Android/data"))
    }

    @Test
    fun `inside means the folder itself or below, not a similar name`() {
        assertTrue(isInside("/a/b", "/a/b"))
        assertTrue(isInside("/a/b/c", "/a/b"))
        assertFalse(isInside("/a/bc", "/a/b"))
    }

    @Test
    fun `bundles only keep the splits for this processor`() {
        val phone = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        assertEquals(
            listOf("base.apk", "split_config.arm64_v8a.apk", "split_config.en.apk", "split_config.xxhdpi.apk"),
            ApkInstaller.selectSplits(
                listOf("base.apk", "split_config.arm64_v8a.apk", "split_config.armeabi_v7a.apk", "split_config.x86.apk", "split_config.en.apk", "split_config.xxhdpi.apk"),
                phone,
            ),
        )
        assertEquals(
            listOf("splits/base-master.apk", "splits/base-armeabi_v7a.apk"),
            ApkInstaller.selectSplits(listOf("splits/base-master.apk", "splits/base-armeabi_v7a.apk", "splits/base-x86_64.apk"), phone),
        )
        assertEquals(listOf("com.x86.app.apk"), ApkInstaller.selectSplits(listOf("com.x86.app.apk"), phone))
    }

    @Test
    fun `install status`() {
        assertEquals(InstallStatus.New, statusOf(5, null))
        assertEquals(InstallStatus.Update, statusOf(5, 4))
        assertEquals(InstallStatus.Installed, statusOf(5, 5))
        assertEquals(InstallStatus.Older, statusOf(5, 6))
    }
}
