package com.cyberstoics.audiobooks.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.cyberstoics.audiobooks.data.BookEntity
import com.cyberstoics.audiobooks.data.TrackEntity
import com.cyberstoics.audiobooks.library.CoverStore

/** Builds Media3 items for the browse tree (Android Auto) and the playback queue. */
class MediaItemFactory(private val covers: CoverStore) {

    fun folder(id: String, title: String, mediaType: Int): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(mediaType)
                    .build()
            )
            .build()

    /** A playable book entry. Selecting it resumes from the saved position. */
    fun book(book: BookEntity): MediaItem {
        val extras = Bundle()
        val status = when {
            book.finished -> STATUS_FULLY_PLAYED
            book.lastPlayedAt > 0 -> STATUS_PARTIALLY_PLAYED
            else -> STATUS_NOT_PLAYED
        }
        extras.putInt(EXTRA_PLAYBACK_STATUS, status)
        if (book.durationMs > 0 && status == STATUS_PARTIALLY_PLAYED) {
            val pct = book.listenedMs.toDouble() / book.durationMs
            extras.putDouble(EXTRA_COMPLETION_PERCENTAGE, pct.coerceIn(0.0, 1.0))
        }
        return MediaItem.Builder()
            .setMediaId(MediaIds.book(book.id))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(book.title)
                    .setArtist(book.author)
                    .setArtworkUri(artwork(book))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    /** Queue items for a book: one per audio file, with playable URIs. */
    fun queue(book: BookEntity, tracks: List<TrackEntity>): List<MediaItem> {
        val art = artwork(book)
        return tracks.map { t ->
            MediaItem.Builder()
                .setMediaId(MediaIds.track(book.id, t.trackIndex))
                .setUri(Uri.parse(t.uri))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(if (tracks.size > 1) t.title else book.title)
                        .setDisplayTitle(book.title)
                        .setSubtitle(if (tracks.size > 1) t.title else book.author)
                        .setArtist(book.author)
                        .setAlbumTitle(book.title)
                        .setAlbumArtist(book.author)
                        .setTrackNumber(t.trackIndex + 1)
                        .setTotalTrackCount(tracks.size)
                        .setArtworkUri(art)
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER)
                        .build()
                )
                .build()
        }
    }

    private fun artwork(book: BookEntity): Uri? =
        if (book.coverFile != null) covers.publicUri(book.id) else null

    companion object {
        // Android Auto content hints (androidx.media MediaConstants values).
        const val EXTRA_PLAYBACK_STATUS = "android.media.extra.PLAYBACK_STATUS"
        const val EXTRA_COMPLETION_PERCENTAGE = "androidx.media.MediaItem.Extras.COMPLETION_PERCENTAGE"
        const val STATUS_NOT_PLAYED = 0
        const val STATUS_PARTIALLY_PLAYED = 1
        const val STATUS_FULLY_PLAYED = 2
        const val CONTENT_STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        const val CONTENT_STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        const val CONTENT_STYLE_LIST = 1
        const val CONTENT_STYLE_GRID = 2
    }
}
