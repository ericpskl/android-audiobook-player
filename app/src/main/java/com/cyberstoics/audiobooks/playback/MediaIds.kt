package com.cyberstoics.audiobooks.playback

/** Media ids shared by the phone UI, the playback service and Android Auto. */
object MediaIds {
    const val ROOT = "root"
    const val RECENT_ROOT = "recent_root" // Used by system media resumption.
    const val CONTINUE = "continue"
    const val ALL_BOOKS = "all"
    const val FAVORITES = "favorites"

    private const val BOOK = "book:"
    private const val CHAPTER = "chapter:"
    private const val TRACK = "track:"

    /** Resume a book at its saved position. */
    fun book(bookId: String) = "$BOOK$bookId"

    /** Play a book starting at the beginning of a chapter. */
    fun chapter(bookId: String, index: Int) = "$CHAPTER$bookId:$index"

    /** An item in the player queue. */
    fun track(bookId: String, index: Int) = "$TRACK$bookId:$index"

    sealed interface Parsed
    data class Book(val bookId: String) : Parsed
    data class Chapter(val bookId: String, val index: Int) : Parsed
    data class Track(val bookId: String, val index: Int) : Parsed

    fun parse(mediaId: String): Parsed? = when {
        mediaId.startsWith(BOOK) -> Book(mediaId.removePrefix(BOOK))
        mediaId.startsWith(CHAPTER) -> splitIndexed(mediaId.removePrefix(CHAPTER))?.let { Chapter(it.first, it.second) }
        mediaId.startsWith(TRACK) -> splitIndexed(mediaId.removePrefix(TRACK))?.let { Track(it.first, it.second) }
        else -> null
    }

    private fun splitIndexed(rest: String): Pair<String, Int>? {
        val id = rest.substringBeforeLast(':', "")
        val index = rest.substringAfterLast(':').toIntOrNull()
        return if (id.isEmpty() || index == null) null else id to index
    }
}
