package com.cyberstoics.audiobooks.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import com.cyberstoics.audiobooks.MainActivity
import com.cyberstoics.audiobooks.R
import com.cyberstoics.audiobooks.container
import com.cyberstoics.audiobooks.data.BookEntity
import com.cyberstoics.audiobooks.library.LibraryRepository
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Hosts the player. Exposes a browse tree for Android Auto, saves the position of the
 * current book every few seconds and on every pause, and resolves "book:" media ids
 * into a queue that starts at the saved position.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private lateinit var library: LibraryRepository
    private lateinit var items: MediaItemFactory
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val c = container
        library = c.library
        items = MediaItemFactory(library.covers)

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // Pause when headphones or Bluetooth disconnect.
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(c.settings.skipBackSeconds.value * 1000L)
            .setSeekForwardIncrementMs(c.settings.skipForwardSeconds.value * 1000L)
            .build()
        player.playbackParameters = PlaybackParameters(c.settings.playbackSpeed.value)
        // Video files play as audio only: the video and subtitle tracks are never selected,
        // so no video decoder runs and no surface is needed, and battery use matches audio.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_IMAGE, true)
            .build()
        player.addListener(progressListener)
        c.sleepTimer.attach(player)

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val rewind = CommandButton.Builder()
            .setDisplayName("Back ${c.settings.skipBackSeconds.value}s")
            .setIconResId(R.drawable.ic_replay)
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .build()
        val forward = CommandButton.Builder()
            .setDisplayName("Forward ${c.settings.skipForwardSeconds.value}s")
            .setIconResId(R.drawable.ic_forward)
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .build()

        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(openApp)
            .setCustomLayout(ImmutableList.of(rewind, forward))
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        saveProgressNow()
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveProgressBlocking()
        progressJob?.cancel()
        container.sleepTimer.detach()
        session.release()
        player.release()
        mainScope.cancel()
        super.onDestroy()
    }

    // ---- Progress tracking ----

    private data class Snapshot(val bookId: String, val track: Int, val positionMs: Long, val finished: Boolean)

    private fun snapshot(): Snapshot? {
        val item = player.currentMediaItem ?: return null
        val parsed = MediaIds.parse(item.mediaId) as? MediaIds.Track ?: return null
        val ended = player.playbackState == Player.STATE_ENDED
        return Snapshot(parsed.bookId, parsed.index, player.currentPosition, ended)
    }

    private fun saveProgressNow() {
        val s = snapshot() ?: return
        container.appScope.launch { library.saveProgress(s.bookId, s.track, s.positionMs, s.finished) }
    }

    private fun saveProgressBlocking() {
        val s = snapshot() ?: return
        runBlocking(Dispatchers.IO) { library.saveProgress(s.bookId, s.track, s.positionMs, s.finished) }
    }

    private val progressListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            saveProgressNow()
            progressJob?.cancel()
            if (isPlaying) {
                progressJob = mainScope.launch {
                    while (isActive) {
                        delay(SAVE_INTERVAL_MS)
                        saveProgressNow()
                    }
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = saveProgressNow()

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) saveProgressNow()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) saveProgressNow()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            container.settings.setSpeed(playbackParameters.speed)
        }
    }

    // ---- Resolving books into a playable queue ----

    /** Builds the queue for a book and works out where to start. */
    private suspend fun resolveBook(book: BookEntity, chapter: Int?): MediaItemsWithStartPosition? {
        val tracks = library.tracks(book.id)
        if (tracks.isEmpty()) return null
        val queue = items.queue(book, tracks)
        val (index, position) = when {
            chapter != null -> chapter.coerceIn(0, tracks.lastIndex) to 0L
            book.finished -> 0 to 0L
            book.currentTrack > tracks.lastIndex -> 0 to 0L
            else -> book.currentTrack to book.positionMs
        }
        // Mark as current so "Continue listening" and auto-resume pick it up immediately.
        library.saveProgress(book.id, index, position)
        return MediaItemsWithStartPosition(queue, index, position)
    }

    private suspend fun resolve(requested: List<MediaItem>): MediaItemsWithStartPosition? {
        val first = requested.firstOrNull() ?: return null
        // Voice search from Android Auto or Assistant arrives as a search query.
        val query = first.requestMetadata.searchQuery
        if (first.mediaId.isEmpty() && query != null) {
            val match = if (query.isBlank()) library.lastPlayed() else library.search(query).firstOrNull()
            return match?.let { resolveBook(it, null) }
        }
        return when (val parsed = MediaIds.parse(first.mediaId)) {
            is MediaIds.Book -> library.book(parsed.bookId)?.let { resolveBook(it, null) }
            is MediaIds.Chapter -> library.book(parsed.bookId)?.let { resolveBook(it, parsed.index) }
            is MediaIds.Track -> library.book(parsed.bookId)?.let { resolveBook(it, parsed.index) }
            null -> null
        }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val extras = Bundle().apply {
                putInt(MediaItemFactory.CONTENT_STYLE_BROWSABLE, MediaItemFactory.CONTENT_STYLE_LIST)
                putInt(MediaItemFactory.CONTENT_STYLE_PLAYABLE, MediaItemFactory.CONTENT_STYLE_GRID)
            }
            val rootParams = LibraryParams.Builder().setExtras(extras).build()
            val rootId = if (params?.isRecent == true) MediaIds.RECENT_ROOT else MediaIds.ROOT
            val root = items.folder(rootId, "Audiobooks", MediaMetadata.MEDIA_TYPE_FOLDER_AUDIO_BOOKS)
            return Futures.immediateFuture(LibraryResult.ofItem(root, rootParams))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = mainScope.future {
            val children: List<MediaItem> = when (parentId) {
                MediaIds.ROOT -> listOf(
                    items.folder(MediaIds.CONTINUE, "Continue listening", MediaMetadata.MEDIA_TYPE_FOLDER_AUDIO_BOOKS),
                    items.folder(MediaIds.FAVORITES, "Favorites", MediaMetadata.MEDIA_TYPE_FOLDER_AUDIO_BOOKS),
                    items.folder(MediaIds.ALL_BOOKS, "All books", MediaMetadata.MEDIA_TYPE_FOLDER_AUDIO_BOOKS),
                )
                MediaIds.FAVORITES -> library.favorites().map { items.book(it) }
                MediaIds.RECENT_ROOT -> library.lastPlayed()?.let { listOf(items.book(it)) }.orEmpty()
                MediaIds.CONTINUE -> library.recentBooks(10).filter { !it.finished }.map { items.book(it) }
                MediaIds.ALL_BOOKS -> library.allBooks().map { items.book(it) }
                else -> emptyList()
            }
            LibraryResult.ofItemList(paged(children, page, pageSize), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = mainScope.future {
            val bookId = when (val p = MediaIds.parse(mediaId)) {
                is MediaIds.Book -> p.bookId
                is MediaIds.Chapter -> p.bookId
                is MediaIds.Track -> p.bookId
                null -> null
            }
            val book = bookId?.let { library.book(it) }
            if (book != null) LibraryResult.ofItem(items.book(book), null)
            else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = mainScope.future {
            val count = library.search(query).size
            session.notifySearchResultChanged(browser, query, count, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = mainScope.future {
            val results = library.search(query).map { items.book(it) }
            LibraryResult.ofItemList(paged(results, page, pageSize), params)
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            // Save the book we are leaving before the queue is replaced.
            saveProgressNow()
            return mainScope.future {
                resolve(mediaItems) ?: throw UnsupportedOperationException("Unknown media item")
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = mainScope.future {
            resolve(mediaItems)?.mediaItems?.toMutableList() ?: mutableListOf()
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaItemsWithStartPosition> = mainScope.future {
            val last = library.lastPlayed() ?: throw IllegalStateException("Nothing to resume")
            resolveBook(last, null) ?: throw IllegalStateException("Nothing to resume")
        }
    }

    private fun paged(list: List<MediaItem>, page: Int, pageSize: Int): ImmutableList<MediaItem> {
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return ImmutableList.copyOf(list)
        val from = (page.toLong() * pageSize).coerceAtMost(list.size.toLong()).toInt()
        val to = (from + pageSize).coerceAtMost(list.size)
        return ImmutableList.copyOf(list.subList(from, to))
    }

    private companion object {
        const val SAVE_INTERVAL_MS = 5_000L
    }
}
