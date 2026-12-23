package lk.singlish.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.IOException

/** Saves a small copy of the chosen photo, so the keyboard never loads the full-size one. */
object Picture {
    private const val MAX = 720

    private var cached: Bitmap? = null
    private var cachedAt = 0L

    /** The saved picture if it is already in memory. */
    @Synchronized
    fun ready(file: File): Bitmap? = cached?.takeIf { cachedAt == file.lastModified() }

    /** Slow on small phones: call it away from the main thread. */
    @Synchronized
    fun load(file: File): Bitmap? {
        ready(file)?.let { return it }
        cachedAt = file.lastModified()
        cached = BitmapFactory.decodeFile(file.path)
        return cached
    }

    @Synchronized
    fun save(context: Context, source: Uri, target: File) {
        val bitmap = if (Build.VERSION.SDK_INT >= 28) decode(context, source) else decodeOld(context, source)
        val part = File(target.path + ".part")
        part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (!part.renameTo(target)) throw IOException("Could not save the picture")
        // The keyboard can show it at once, without reading it back.
        cached = bitmap
        cachedAt = target.lastModified()
    }

    private fun decode(context: Context, source: Uri): Bitmap {
        if (Build.VERSION.SDK_INT < 28) throw IOException()
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, source)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
            decoder.setTargetSampleSize(sample(info.size.width, info.size.height))
        }
    }

    private fun decodeOld(context: Context, source: Uri): Bitmap {
        fun open() = context.contentResolver.openInputStream(source) ?: throw IOException("Could not open the picture")
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, options) }
        options.inSampleSize = sample(options.outWidth, options.outHeight)
        options.inJustDecodeBounds = false
        options.inPreferredConfig = Bitmap.Config.RGB_565
        val bitmap = open().use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("Not a picture")
        if (Build.VERSION.SDK_INT < 24) return bitmap
        val turn = when (open().use { ExifInterface(it) }.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(turn) }, true)
    }

    private fun sample(width: Int, height: Int): Int {
        var n = 1
        while (minOf(width, height) / (n * 2) >= MAX || maxOf(width, height) / n > MAX * 3) n *= 2
        return n
    }
}
