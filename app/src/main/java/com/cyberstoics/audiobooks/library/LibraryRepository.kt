package com.cyberstoics.audiobooks.library

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import androidx.room.withTransaction
import com.cyberstoics.audiobooks.data.AppDatabase
import com.cyberstoics.audiobooks.data.BookEntity
import com.cyberstoics.audiobooks.data.BookmarkEntity
import com.cyberstoics.audiobooks.data.Settings
import com.cyberstoics.audiobooks.data.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface ScanState {
    data object Idle : ScanState
    data class Scanning(val message: String) : ScanState
    data class Error(val message: String) : ScanState
}

/**
 * Owns the book list. Books are discovered by scanning the library folder the user
 * picked through the Storage Access Framework, so the folder can live on internal
 * storage, an SD card or a USB drive.
 */
class LibraryRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: Settings,
    private val scope: CoroutineScope,
) {
    private val dao = db.books()
    val covers = CoverStore(context)
    private val scanMutex = Mutex()

    private val _scanState = MutableStateFlow<ScanState>(ScanState.Idle)
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    fun observeBooks(): Flow<List<BookEntity>> = dao.observeAll()
    fun observeBook(id: String): Flow<BookEntity?> = dao.observe(id)
    fun observeTracks(bookId: String): Flow<List<TrackEntity>> = dao.observeTracks(bookId)

    suspend fun allBooks() = dao.getAll()
    suspend fun recentBooks(limit: Int = 10) = dao.recent(limit)
    suspend fun lastPlayed() = dao.lastPlayed()
    suspend fun book(id: String) = dao.get(id)
    suspend fun tracks(bookId: String) = dao.tracks(bookId)
    suspend fun search(query: String) = dao.search(query.trim())

    suspend fun saveProgress(bookId: String, track: Int, positionMs: Long, finished: Boolean = false) {
        val pos = positionMs.coerceAtLeast(0)
        val listened = (dao.trackOffset(bookId, track) ?: 0L) + pos
        dao.saveProgress(bookId, track, pos, listened, System.currentTimeMillis(), finished)
    }

    suspend fun resetProgress(bookId: String) = dao.resetProgress(bookId)

    suspend fun setFavorite(bookId: String, favorite: Boolean) = dao.setFavorite(bookId, favorite)
    suspend fun favorites() = dao.favorites()

    fun observeBookmarks(bookId: String) = dao.observeBookmarks(bookId)
    suspend fun addBookmark(bookId: String, trackIndex: Int, positionMs: Long, comment: String) =
        dao.insertBookmark(BookmarkEntity(bookId = bookId, trackIndex = trackIndex, positionMs = positionMs, comment = comment.trim()))
    suspend fun updateBookmark(id: Long, comment: String) = dao.updateBookmarkComment(id, comment.trim())
    suspend fun deleteBookmark(id: Long) = dao.deleteBookmark(id)

    /** Called after the user picks a library folder with ACTION_OPEN_DOCUMENT_TREE. */
    fun setLibraryFolder(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val resolver = context.contentResolver
        // Release the grant on the previous folder so the app does not keep access it no longer needs.
        settings.libraryUri.value?.takeIf { it != treeUri }?.let { old ->
            runCatching { resolver.releasePersistableUriPermission(old, flags) }
        }
        resolver.takePersistableUriPermission(treeUri, flags)
        settings.setLibraryUri(treeUri)
        scanAsync()
        if (settings.syncSourceUri.value != null) com.cyberstoics.audiobooks.importer.SyncWorker.syncNow(context)
    }

    /** Called after the user picks a cloud folder (such as Google Drive) to copy books from. */
    fun setSyncFolder(treeUri: Uri?) {
        val resolver = context.contentResolver
        settings.syncSourceUri.value?.takeIf { it != treeUri }?.let { old ->
            runCatching { resolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        if (treeUri != null) resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        settings.setSyncSourceUri(treeUri)
        com.cyberstoics.audiobooks.importer.SyncWorker.schedule(context)
        if (treeUri != null && settings.libraryUri.value != null) com.cyberstoics.audiobooks.importer.SyncWorker.syncNow(context)
    }

    fun hasLibraryAccess(): Boolean {
        val uri = settings.libraryUri.value ?: return false
        return context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    }

    fun scanAsync(): Job = scope.launch { scan() }

    suspend fun scan() = scanMutex.withLock {
        val tree = settings.libraryUri.value
        if (tree == null) {
            _scanState.value = ScanState.Idle
            return@withLock
        }
        _scanState.value = ScanState.Scanning("Scanning library")
        try {
            doScan(tree)
            _scanState.value = ScanState.Idle
        } catch (e: Exception) {
            Log.w(TAG, "Library scan failed", e)
            _scanState.value = ScanState.Error(e.message ?: "Library scan failed")
        }
    }

    private data class Doc(
        val id: String,
        val name: String,
        val mime: String,
        val size: Long,
        val lastModified: Long,
    ) {
        val isDir get() = mime == Document.MIME_TYPE_DIR
    }

    private data class FoundBook(
        val relativePath: String,
        val folderTitle: String,
        val audio: List<Pair<String, Doc>>, // relative name inside the book, document
        val images: List<Doc>,
    )

    private fun listChildren(tree: Uri, parentId: String): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )
        val out = ArrayList<Doc>()
        context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (name.startsWith(".")) continue
                out += Doc(
                    id = c.getString(0),
                    name = name,
                    mime = c.getString(2) ?: "",
                    size = if (c.isNull(3)) 0 else c.getLong(3),
                    lastModified = if (c.isNull(4)) 0 else c.getLong(4),
                )
            }
        }
        return out
    }

    private fun collectAudio(tree: Uri, dir: Doc, prefix: String, depth: Int, into: MutableList<Pair<String, Doc>>) {
        for (child in listChildren(tree, dir.id)) {
            when {
                child.isDir && depth < MAX_DEPTH ->
                    collectAudio(tree, child, "$prefix${child.name}/", depth + 1, into)
                !child.isDir && MediaFiles.isPlayable(child.name, child.mime) ->
                    into += "$prefix${child.name}" to child
            }
        }
    }

    private suspend fun doScan(tree: Uri) {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val found = ArrayList<FoundBook>()
        val looseFiles = ArrayList<Doc>()
        for (child in listChildren(tree, rootId)) {
            if (child.isDir) {
                val audio = ArrayList<Pair<String, Doc>>()
                collectAudio(tree, child, "", 0, audio)
                if (audio.isEmpty()) continue
                val images = listChildren(tree, child.id).filter { !it.isDir && MediaFiles.isImage(it.name, it.mime) }
                found += FoundBook(child.name, child.name, audio, images)
            } else if (MediaFiles.isPlayable(child.name, child.mime)) {
                looseFiles += child
            }
        }
        // Loose files that share a name, such as "Course ｜ Lecture 1 …", "Course ｜ Lecture 2 …",
        // become one book with a chapter per file. Other loose files are books on their own.
        for ((title, members) in ChapterNaming.group(looseFiles) { it.name }) {
            val relativePath = if (members.size == 1) members.first().name else "series:${title.lowercase()}"
            found += FoundBook(relativePath, title, members.map { it.name to it }, emptyList())
        }

        val knownTracks = dao.allTracks().associateBy { it.uri }
        val keepIds = HashSet<String>()

        for ((n, book) in found.withIndex()) {
            _scanState.value = ScanState.Scanning("Scanning ${n + 1} of ${found.size}: ${book.folderTitle}")
            val bookId = MediaFiles.bookId(book.relativePath)
            keepIds += bookId
            val sorted = book.audio.sortedWith { a, b -> NaturalOrder.compare(a.first, b.first) }
            val shortTitles = ChapterNaming.chapterTitles(sorted.map { it.first.substringAfterLast('/') })

            var offset = 0L
            var author: String? = null
            var album: String? = null
            var embeddedArt: ByteArray? = null
            val tracks = sorted.mapIndexed { index, (relName, doc) ->
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, doc.id)
                val cached = knownTracks[uri.toString()]
                val needsArt = index == 0 && book.images.isEmpty() && !covers.exists(bookId)
                val meta = if (cached != null && cached.size == doc.size &&
                    cached.lastModified == doc.lastModified && cached.durationMs > 0 && !needsArt && index != 0
                ) {
                    TrackMeta(cached.durationMs, cached.title, null, null, null)
                } else {
                    readMeta(uri, wantArt = needsArt)
                }
                if (index == 0) {
                    author = meta.artist
                    album = meta.album
                    embeddedArt = meta.art
                }
                val title = shortTitles?.get(index)
                    ?: meta.title?.takeIf { it.isNotBlank() && sorted.size > 1 }
                    ?: ChapterNaming.clean(relName.substringAfterLast('/'))
                TrackEntity(
                    bookId = bookId,
                    trackIndex = index,
                    uri = uri.toString(),
                    title = title,
                    durationMs = meta.durationMs,
                    startOffsetMs = offset,
                    size = doc.size,
                    lastModified = doc.lastModified,
                ).also { offset += meta.durationMs }
            }

            if (!covers.exists(bookId)) {
                val image = MediaFiles.pickCover(book.images) { it.name }
                val saved = image?.let { covers.saveFromUri(bookId, DocumentsContract.buildDocumentUriUsingTree(tree, it.id)) } == true
                if (!saved) embeddedArt?.let { covers.saveFromBytes(bookId, it) }
                // Video with no cover image or embedded art: use a frame from the first file.
                if (!covers.exists(bookId)) {
                    sorted.firstOrNull()?.second?.takeIf { MediaFiles.isVideo(it.name, it.mime) }?.let { doc ->
                        videoFrame(DocumentsContract.buildDocumentUriUsingTree(tree, doc.id))?.let { covers.saveBitmap(bookId, it) }
                    }
                }
            }

            // A single-file book is better titled by its album tag than its file name.
            val title = if (sorted.size == 1 && !album.isNullOrBlank()) album!! else book.folderTitle
            val coverFile = if (covers.exists(bookId)) "$bookId.jpg" else null

            db.withTransaction {
                dao.insertBook(
                    BookEntity(
                        id = bookId, title = title, author = author, relativePath = book.relativePath,
                        coverFile = coverFile, durationMs = offset, trackCount = tracks.size,
                    )
                )
                dao.updateMetadata(bookId, title, author, book.relativePath, coverFile, offset, tracks.size)
                dao.deleteTracks(bookId)
                dao.insertTracks(tracks)
            }
        }

        // Remove books whose files are gone. Their progress is dropped with them.
        for (book in dao.getAll()) {
            if (book.id !in keepIds) {
                db.withTransaction {
                    dao.deleteTracks(book.id)
                    dao.deleteBook(book.id)
                }
                covers.delete(book.id)
            }
        }
    }

    private class TrackMeta(
        val durationMs: Long,
        val title: String?,
        val artist: String?,
        val album: String?,
        val art: ByteArray?,
    )

    private fun readMeta(uri: Uri, wantArt: Boolean): TrackMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            TrackMeta(
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR),
                album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                art = if (wantArt) retriever.embeddedPicture else null,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not read metadata for $uri", e)
            TrackMeta(0L, null, null, null, null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun videoFrame(uri: Uri): android.graphics.Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durationUs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
            // A frame 10% in is less likely to be a black title card than the first frame.
            retriever.getFrameAtTime(durationUs / 10, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (e: Exception) {
            Log.w(TAG, "Could not grab a video frame for $uri", e)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private companion object {
        const val TAG = "LibraryRepository"
        const val MAX_DEPTH = 3
    }
}
