package app.lucent.launcher.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Keeps the user's picked wallpaper inside app storage.
 *
 * The image comes from the system photo picker, which grants access to that one item only, so
 * no storage permission is involved. It is decoded once, bounded to the screen size, and
 * re-encoded; Lucent never holds on to the original URI.
 */
class WallpaperStore(private val context: Context) {
    private val file: File get() = File(context.filesDir, FILE_NAME)

    /** Copies [source] into app storage. @return true when the image could be decoded. */
    suspend fun import(source: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decode(ImageDecoder.createSource(context.contentResolver, source), software = true)
            val temp = File(context.filesDir, "$FILE_NAME.tmp")
            temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            bitmap.recycle()
            check(temp.renameTo(file)) { "could not replace wallpaper file" }
        }.isSuccess
    }

    /** Loads the stored image as a GPU-backed bitmap, or null when there is none. */
    suspend fun load(): ImageBitmap? = withContext(Dispatchers.IO) {
        val stored = file
        if (!stored.exists()) return@withContext null
        runCatching { decode(ImageDecoder.createSource(stored), software = false).asImageBitmap() }.getOrNull()
    }

    private fun decode(source: ImageDecoder.Source, software: Boolean): Bitmap {
        val metrics = context.resources.displayMetrics
        val longestScreenSide = max(metrics.widthPixels, metrics.heightPixels)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val longestSide = max(info.size.width, info.size.height)
            // Wallpapers are cropped to fill, so keep a little headroom over the screen size.
            val limit = (longestScreenSide * 1.25f).toInt()
            if (longestSide > limit) {
                val scale = limit.toFloat() / longestSide
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
            if (software) decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private companion object {
        const val FILE_NAME = "wallpaper.jpg"
        const val JPEG_QUALITY = 94
    }
}
