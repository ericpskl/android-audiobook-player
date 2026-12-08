package com.cyberstoics.audiobooks.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY title COLLATE NOCASE")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books ORDER BY title COLLATE NOCASE")
    suspend fun getAll(): List<BookEntity>

    @Query("SELECT * FROM books WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<BookEntity>

    @Query("SELECT * FROM books WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 1")
    suspend fun lastPlayed(): BookEntity?

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun get(id: String): BookEntity?

    @Query("SELECT * FROM books WHERE id = :id")
    fun observe(id: String): Flow<BookEntity?>

    @Query(
        "SELECT * FROM books WHERE title LIKE '%' || :query || '%' OR author LIKE '%' || :query || '%' " +
            "ORDER BY lastPlayedAt DESC, title COLLATE NOCASE"
    )
    suspend fun search(query: String): List<BookEntity>

    @Query("SELECT * FROM tracks WHERE bookId = :bookId ORDER BY trackIndex")
    suspend fun tracks(bookId: String): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE bookId = :bookId ORDER BY trackIndex")
    fun observeTracks(bookId: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks")
    suspend fun allTracks(): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBook(book: BookEntity): Long

    @Query(
        "UPDATE books SET title = :title, author = :author, relativePath = :relativePath, " +
            "coverFile = :coverFile, durationMs = :durationMs, trackCount = :trackCount WHERE id = :id"
    )
    suspend fun updateMetadata(
        id: String,
        title: String,
        author: String?,
        relativePath: String,
        coverFile: String?,
        durationMs: Long,
        trackCount: Int,
    )

    @Query("DELETE FROM tracks WHERE bookId = :bookId")
    suspend fun deleteTracks(bookId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<TrackEntity>)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteBook(id: String)

    @Query(
        "UPDATE books SET currentTrack = :track, positionMs = :positionMs, listenedMs = :listenedMs, " +
            "lastPlayedAt = :playedAt, finished = :finished WHERE id = :id"
    )
    suspend fun saveProgress(id: String, track: Int, positionMs: Long, listenedMs: Long, playedAt: Long, finished: Boolean)

    @Query("SELECT startOffsetMs FROM tracks WHERE bookId = :bookId AND trackIndex = :track")
    suspend fun trackOffset(bookId: String, track: Int): Long?

    @Query("UPDATE books SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("SELECT * FROM books WHERE favorite = 1 ORDER BY title COLLATE NOCASE")
    suspend fun favorites(): List<BookEntity>

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY trackIndex, positionMs")
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>>

    @Insert
    suspend fun insertBookmark(bookmark: BookmarkEntity): Long

    @Query("UPDATE bookmarks SET comment = :comment WHERE id = :id")
    suspend fun updateBookmarkComment(id: Long, comment: String)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: Long)

    @Query("UPDATE books SET currentTrack = 0, positionMs = 0, listenedMs = 0, finished = 0 WHERE id = :id")
    suspend fun resetProgress(id: String)
}
