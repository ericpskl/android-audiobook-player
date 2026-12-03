package com.cyberstoics.audiobooks.library

import java.security.MessageDigest

object MediaFiles {
    private val audioExtensions = setOf(
        "mp3", "m4a", "m4b", "aac", "ogg", "oga", "opus", "flac", "wav", "mka", "wma", "mp4",
    )
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
    private val preferredCoverNames = listOf("cover", "folder", "front", "albumart")

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun isAudio(name: String, mime: String?): Boolean =
        mime?.startsWith("audio/") == true || extension(name) in audioExtensions

    fun isImage(name: String, mime: String?): Boolean =
        mime?.startsWith("image/") == true || extension(name) in imageExtensions

    /** Picks the most likely cover image from a list of image file names. */
    fun <T> pickCover(images: List<T>, name: (T) -> String): T? =
        images.minByOrNull { item ->
            val base = name(item).substringBeforeLast('.').lowercase()
            val rank = preferredCoverNames.indexOf(base)
            if (rank >= 0) rank else preferredCoverNames.size
        }

    fun stripExtension(name: String): String =
        if ('.' in name) name.substringBeforeLast('.') else name

    /** Stable, opaque id for a book, derived from its path inside the library. */
    fun bookId(relativePath: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(relativePath.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Removes characters that are unsafe in file names on common filesystems. */
    fun safeFileName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().trim('.')
        return cleaned.ifEmpty { "untitled" }.take(120)
    }
}
