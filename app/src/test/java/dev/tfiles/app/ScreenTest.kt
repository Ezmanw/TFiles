package dev.tfiles.app

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Environment
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.tfiles.app.data.Settings
import dev.tfiles.app.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowEnvironment
import java.io.File

/** Robolectric has no storage volumes, which the real check looks up. */
@Implements(Environment::class)
class AllFilesAccess : ShadowEnvironment() {
    companion object {
        @JvmStatic
        @Implementation
        fun isExternalStorageManager() = true
    }
}

/** Drives the real activity over real files, and saves pictures to build/screenshots. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [AllFilesAccess::class], qualifiers = "w411dp-h891dp-420dpi")
abstract class ScreenTestBase {
    @get:Rule(order = 0)
    val files = object : ExternalResource() {
        override fun before() = setUp()
    }

    // Launches the activity, so the files have to be there first.
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    protected val scenario get() = compose.activityRule.scenario
    protected val app get() = ApplicationProvider.getApplicationContext<App>()
    protected val downloads get() = File(Settings.defaultStartFolder)
    private val hour = 3_600_000L

    private fun setUp() {
        fun file(name: String, size: Int, hoursAgo: Long) = File(downloads, name).apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(size))
            setLastModified(System.currentTimeMillis() - hoursAgo * hour)
        }
        file("Projects/notes.txt", 1200, 50)
        file("Projects/nested/deep.txt", 10, 50)
        file("Spotube-4.1.apk", 41_000_000, 0)
        file("NewPipe_v0.29.apk", 12_400_000, 0)
        file("Signal-7.60.apk", 88_000_000, 0)
        file("invoice march.docx", 230_000, 30)
        file("holiday.mp4", 9_000_000, 80)
        file("backup.zip", 3_000_000, 24 * 40)
        file("song.flac", 6_000_000, 24 * 40)
        file("wallpaper.png", 0, 24 * 45).outputStream().use {
            picture(Color.rgb(255, 140, 90), Color.rgb(90, 60, 200)).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        apk("Spotube-4.1.apk", "oss.krtirtho.spotube", "Spotube", "4.1.0", 41, Color.rgb(30, 160, 90))
        apk("NewPipe_v0.29.apk", "org.schabi.newpipe", "NewPipe", "0.29.0", 1010, Color.rgb(205, 32, 31))
        apk("Signal-7.60.apk", "org.thoughtcrime.securesms", "Signal", "7.60.1", 1600, Color.rgb(59, 69, 253))
        installed("org.schabi.newpipe", "0.28.1", 1005)
        installed("org.thoughtcrime.securesms", "7.60.1", 1600)
    }

    private fun picture(from: Int, to: Int) = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawRoundRect(0f, 0f, 200f, 200f, 60f, 60f, Paint().apply {
            shader = LinearGradient(0f, 0f, 200f, 200f, from, to, Shader.TileMode.CLAMP)
        })
    }

    private fun apk(file: String, id: String, label: String, version: String, code: Long, color: Int) {
        val info = PackageInfo().apply {
            packageName = id
            versionName = version
            longVersionCode = code
            requestedPermissions = arrayOf("android.permission.INTERNET", "android.permission.WAKE_LOCK")
            applicationInfo = ApplicationInfo().apply {
                packageName = id
                nonLocalizedLabel = label
                minSdkVersion = 24
                targetSdkVersion = 35
            }
        }
        shadowOf(app.packageManager).run {
            setPackageArchiveInfo(File(downloads, file).path, info)
            setApplicationIcon(id, BitmapDrawable(app.resources, picture(color, Color.WHITE)))
        }
    }

    private fun installed(id: String, version: String, code: Long) =
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = id
            versionName = version
            longVersionCode = code
            applicationInfo = ApplicationInfo().apply { packageName = id }
        })

    protected fun launch(change: (Settings) -> Settings = { it }) {
        app.settings.update { change(it.copy(dynamicColor = false)) }
        waitFor("Spotube-4.1.apk")
    }

    protected fun waitFor(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    protected fun waitForGone(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
    }

    protected fun shoot(name: String) {
        // Icons load on another thread.
        Thread.sleep(300)
        compose.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name.png")
    }

    protected fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
}

class BrowsingScreenTest : ScreenTestBase() {
    @Test
    fun `opens in Downloads with the newest first`() {
        launch()
        waitFor("Update")
        compose.onNodeWithText("Newest first").assertIsDisplayed()
        assertTrue(top("Spotube-4.1.apk") < top("invoice march.docx"))
        shoot("1-downloads")
        compose.onNodeWithTag("fab").performClick()
        waitFor("New folder")
        shoot("2-fab")
    }

    @Test
    fun `goes into a folder and back`() {
        launch()
        compose.onNodeWithText("Projects").performClick()
        waitFor("notes.txt")
        waitForGone("Spotube")
        shoot("3-folder")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Spotube-4.1.apk")
        waitForGone("notes.txt")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        scenario.onActivity { assertTrue(it.isFinishing) }
    }

    @Test
    fun `new files show up at the top by themselves`() {
        launch()
        File(downloads, "just arrived.apk").writeText("x")
        // Robolectric has no file watching, so come back to the app instead.
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        waitFor("just arrived.apk")
        compose.onNodeWithText("just arrived.apk").assertIsDisplayed()
    }

    @Test
    fun `selects, copies and pastes`() {
        launch()
        compose.onNodeWithText("invoice march.docx").performTouchInput { longClick() }
        compose.onNodeWithText("Spotube-4.1.apk").performClick()
        waitFor("2 selected")
        shoot("4-selection")
        compose.onNodeWithText("Spotube-4.1.apk").performClick()
        compose.onNodeWithContentDescription("Copy").performClick()
        compose.onNodeWithText("Projects").performClick()
        waitFor("notes.txt")
        waitFor("Copy 1 here")
        shoot("5-paste")
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        compose.onNodeWithText("Copy 1 here").performClick()
        waitFor("invoice march.docx")
        assertEquals(230_000, File(downloads, "Projects/invoice march.docx").length())
    }

    @Test
    fun `sorting is remembered`() {
        launch()
        compose.onNodeWithContentDescription("Sort and view").performClick()
        waitFor("Sort by")
        shoot("6-view")
        compose.onNodeWithText("Name").performClick()
        compose.waitForIdle()
        assertEquals("A to Z", dev.tfiles.app.data.SettingsStore(app).state.value.sort.directionLabel)
    }

    @Test
    fun `shows what an APK is before installing`() {
        launch()
        compose.onNodeWithText("NewPipe_v0.29.apk").performClick()
        waitFor("Version installed")
        shoot("7-apk")
    }
}

class ToolsScreenTest : ScreenTestBase() {
    @Test
    fun `filters to APKs from the shortcut`() {
        launch()
        scenario.onActivity { it.startActivity(Intent("dev.tfiles.app.VIEW_APKS").setClass(it, MainActivity::class.java)) }
        compose.onNodeWithText("APKs").performClick()
        waitForGone("invoice")
        compose.onNodeWithText("Signal-7.60.apk").assertIsDisplayed()
        shoot("8-apks")
    }

    @Test
    fun `finds files in subfolders`() {
        launch()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("search").performTextInput("deep")
        waitFor("deep.txt")
        shoot("9-search")
    }

    @Test
    fun `grid in the dark`() {
        launch { it.copy(theme = ThemeMode.Dark, grid = true) }
        shoot("10-grid-dark")
    }

    @Test
    fun `settings and places in the dark`() {
        launch { it.copy(theme = ThemeMode.Dark) }
        shoot("11-dark")
        compose.onNodeWithContentDescription("Places").performClick()
        waitFor("Internal storage")
        shoot("12-places")
        compose.onNode(hasText("Settings")).performScrollTo().performClick()
        waitFor("Start folder")
        waitForGone("Spotube")
        shoot("13-settings")
    }

    @Test
    fun `deletes only after asking`() {
        launch()
        compose.onNodeWithTag("files").performScrollToNode(hasText("backup.zip"))
        compose.onNodeWithText("backup.zip").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Delete").performClick()
        waitFor("Delete this?")
        assertTrue(File(downloads, "backup.zip").exists())
        shoot("14-delete")
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil(10_000) { !File(downloads, "backup.zip").exists() }
        waitForGone("backup.zip will")
        assertTrue(File(downloads, "song.flac").exists())
    }

    @Test
    fun `folders can be tucked away, and stay that way`() {
        launch()
        compose.onNodeWithTag("folders").performClick()
        waitForGone("Projects")
        waitFor("Folders · 1")
        shoot("15-folders-hidden")
        assertTrue(downloads.path in dev.tfiles.app.data.SettingsStore(app).state.value.foldersHiddenIn)
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Select all").performClick()
        // The folder can't be seen, so it isn't selected.
        waitFor("8 selected")
        compose.onNodeWithTag("folders").performClick()
        waitFor("Projects")
    }

    @Test
    fun `extracts a shared zip straight into Downloads`() {
        launch()
        val uri = android.net.Uri.parse("content://other.app/1")
        val bytes = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use {
                it.putNextEntry(java.util.zip.ZipEntry("unpacked.txt"))
                it.write(1)
            }
        }.toByteArray()
        shadowOf(app.contentResolver).registerInputStream(uri, bytes.inputStream())
        val share = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
        scenario.onActivity { org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(it, "onNewIntent", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Intent::class.java, share)) }
        waitFor("Extract Archive.zip")
        compose.onNodeWithText("Straight into Downloads").performClick()
        compose.waitForIdle()
        shoot("16-extract")
        compose.onNodeWithTag("extract").performClick()
        waitFor("unpacked.txt")
        assertTrue(File(downloads, "unpacked.txt").exists())
    }
}
