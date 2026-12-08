package com.cyberstoics.audiobooks.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One audiobook. A book is either a folder of audio files (one file per chapter)
 * or a single audio file (for example an .m4b) in the library folder.
 */
@Entity(tableName = "books")
data class BookEntity(
    /** Stable id derived from the book's path relative to the library folder. */
    @PrimaryKey val id: String,
    val title: String,
    val author: String?,
    /** Relative path inside the library folder, used for display and as the id seed. */
    val relativePath: String,
    /** File name of the cached cover inside filesDir/covers, if any. */
    val coverFile: String?,
    val durationMs: Long,
    val trackCount: Int,
    val currentTrack: Int = 0,
    /** Position inside [currentTrack]. */
    val positionMs: Long = 0,
    /** Position across the whole book, kept in sync for progress bars. */
    val listenedMs: Long = 0,
    val lastPlayedAt: Long = 0,
    val addedAt: Long = System.currentTimeMillis(),
    val finished: Boolean = false,
    /** Starred by the user; shown first and under the Favorites filter. */
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
)

@Entity(
    tableName = "tracks",
    primaryKeys = ["bookId", "trackIndex"],
    indices = [Index("bookId")],
)
data class TrackEntity(
    val bookId: String,
    val trackIndex: Int,
    /** content:// document URI inside the persisted library tree. */
    val uri: String,
    val title: String,
    val durationMs: Long,
    /** Sum of the durations of all earlier tracks in the book. */
    val startOffsetMs: Long,
    val size: Long,
    val lastModified: Long,
)

/** A saved spot in a book, with an optional note. */
@Entity(tableName = "bookmarks", indices = [Index("bookId")])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val trackIndex: Int,
    val positionMs: Long,
    val comment: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** Overall position inside a book, across all of its tracks. */
fun BookEntity.overallPositionMs(tracks: List<TrackEntity>): Long {
    val offset = tracks.getOrNull(currentTrack)?.startOffsetMs ?: 0L
    return offset + positionMs
}
