package com.cyberstoics.audiobooks.library

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Read-only provider for cached cover art. Android Auto runs in another process and
 * cannot read the app's private files or the user's library folder, so covers are
 * served from here. Only files named "<40 hex chars>.jpg" in the covers directory
 * can be opened, which rules out path traversal.
 */
class CoverProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        val name = uri.lastPathSegment ?: throw FileNotFoundException()
        if (!NAME.matches(name) || uri.pathSegments.size != 1) throw FileNotFoundException()
        val ctx = context ?: throw FileNotFoundException()
        val file = File(File(ctx.filesDir, CoverStore.DIR), name)
        if (!file.isFile) throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException()

    private companion object {
        val NAME = Regex("^[0-9a-f]{40}\\.jpg$")
    }
}
