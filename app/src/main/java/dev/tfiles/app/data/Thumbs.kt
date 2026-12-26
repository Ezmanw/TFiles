package dev.tfiles.app.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.ThumbnailUtils
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

object Thumbs {
    private const val EDGE = 320
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val slots = Semaphore(4)

    fun supports(item: FileItem) = when (item.kind) {
        Kind.Image -> extensionOf(item.name) !in setOf("svg", "ico")
        Kind.Video, Kind.Audio -> true
        Kind.Document -> extensionOf(item.name) == "pdf"
        else -> false
    }

    fun cached(item: FileItem): Bitmap? = cache[key(item)]

    suspend fun load(item: FileItem): Bitmap? {
        cached(item)?.let { return it }
        return withContext(Dispatchers.IO) { slots.withPermit { create(item) } }?.also { cache.put(key(item), it) }
    }

    private fun key(item: FileItem) = "${item.path}:${item.modified}:${item.size}"

    private fun create(item: FileItem): Bitmap? = try {
        val file = File(item.path)
        val size = Size(EDGE, EDGE)
        when (item.kind) {
            Kind.Image -> ThumbnailUtils.createImageThumbnail(file, size, null)
            Kind.Video -> ThumbnailUtils.createVideoThumbnail(file, size, null)
            Kind.Audio -> ThumbnailUtils.createAudioThumbnail(file, size, null)
            Kind.Document -> firstPage(file)
            else -> null
        }
    } catch (_: Exception) {
        // Damaged, encrypted, without cover art, or not really this type.
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun firstPage(file: File): Bitmap =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                pdf.openPage(0).use { page ->
                    val scale = EDGE / maxOf(page.width, page.height).toFloat()
                    createBitmap(
                        (page.width * scale).toInt().coerceAtLeast(1),
                        (page.height * scale).toInt().coerceAtLeast(1),
                    ).also {
                        it.eraseColor(Color.WHITE)
                        page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
}
