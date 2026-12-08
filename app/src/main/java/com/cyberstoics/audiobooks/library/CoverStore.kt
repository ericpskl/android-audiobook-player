package com.cyberstoics.audiobooks.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/** Saves downscaled cover images to app-private storage, keyed by book id. */
class CoverStore(private val context: Context) {
    val directory: File = File(context.filesDir, DIR).apply { mkdirs() }

    fun fileFor(bookId: String): File = File(directory, "$bookId.jpg")

    fun exists(bookId: String): Boolean = fileFor(bookId).exists()

    fun saveFromUri(bookId: String, uri: Uri): Boolean = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return false
        saveFromBytes(bookId, bytes)
    }.getOrDefault(false)

    fun saveFromBytes(bookId: String, bytes: ByteArray): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIZE && bounds.outHeight / (sample * 2) >= MAX_SIZE) {
            sample *= 2
        }
        val bitmap = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return false
        val tmp = File(directory, "$bookId.tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
        tmp.renameTo(fileFor(bookId))
    }.getOrDefault(false)

    fun saveBitmap(bookId: String, bitmap: Bitmap): Boolean = runCatching {
        val scale = MAX_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else bitmap
        val tmp = File(directory, "$bookId.tmp")
        tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        tmp.renameTo(fileFor(bookId))
    }.getOrDefault(false)

    fun delete(bookId: String) {
        fileFor(bookId).delete()
    }

    /** content:// URI that Android Auto and the system media UI can read. */
    fun publicUri(bookId: String): Uri =
        Uri.parse("content://${context.packageName}.covers/$bookId.jpg")

    companion object {
        const val DIR = "covers"
        private const val MAX_SIZE = 512
    }
}
