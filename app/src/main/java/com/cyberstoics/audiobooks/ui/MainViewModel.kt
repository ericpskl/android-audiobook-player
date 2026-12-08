package com.cyberstoics.audiobooks.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.cyberstoics.audiobooks.importer.SyncWorker
import com.cyberstoics.audiobooks.container
import com.cyberstoics.audiobooks.importer.ImportWorker
import com.cyberstoics.audiobooks.playback.MediaIds
import com.cyberstoics.audiobooks.playback.PlaybackService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Library : Screen
    data object Player : Screen
    data object Settings : Screen
    data object SmbServers : Screen
    data class SmbBrowse(val serverId: String, val path: String) : Screen
    data class BookDetail(val bookId: String) : Screen
}

data class PlayerUi(
    val connected: Boolean = false,
    val bookId: String? = null,
    val bookTitle: String = "",
    val author: String? = null,
    val chapterTitle: String = "",
    val chapterIndex: Int = 0,
    val chapterCount: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val artworkUri: Uri? = null,
)

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data class Waiting(val reason: String) : SyncStatus
    data object Checking : SyncStatus
    data class Downloading(
        val file: String, val index: Int, val count: Int, val fileDone: Long, val fileSize: Long,
        val done: Long, val total: Long, val bytesPerSecond: Long, val onPhone: Int,
    ) : SyncStatus
    data class Scanning(val count: Int) : SyncStatus
    data class Finished(val copied: Int, val bytes: Long, val onPhone: Int) : SyncStatus
    data class Failed(val message: String) : SyncStatus
}

sealed interface ImportStatus {
    data object None : ImportStatus
    data class Running(val label: String, val percent: Int, val queued: Int) : ImportStatus
    data class Failed(val message: String) : ImportStatus
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val container = app.container
    val library = container.library
    val settings = container.settings

    val backStack = mutableStateListOf<Screen>(Screen.Library)
    val current: Screen get() = backStack.last()

    fun navigate(screen: Screen) {
        backStack.add(screen)
    }

    fun back(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        return true
    }

    private val _player = MutableStateFlow(PlayerUi())
    val player: StateFlow<PlayerUi> = _player.asStateFlow()

    private var controller: MediaController? = null
    private var ticker: Job? = null

    val importStatus: StateFlow<ImportStatus> =
        WorkManager.getInstance(app).getWorkInfosByTagFlow(ImportWorker.TAG)
            .map { infos -> toImportStatus(infos) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ImportStatus.None)

    private val dismissedSync = MutableStateFlow<Set<java.util.UUID>>(emptySet())

    val syncStatus: StateFlow<SyncStatus> =
        combine(WorkManager.getInstance(app).getWorkInfosByTagFlow(SyncWorker.TAG), dismissedSync) { infos, dismissed ->
            toSyncStatus(infos, dismissed)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncStatus.Idle)

    private var lastSyncResultId: java.util.UUID? = null

    private fun toSyncStatus(infos: List<WorkInfo>, dismissed: Set<java.util.UUID>): SyncStatus {
        val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        if (running != null) {
            val p = running.progress
            return when (p.getString(SyncWorker.P_PHASE)) {
                SyncWorker.PHASE_DOWNLOADING -> SyncStatus.Downloading(
                    file = p.getString(SyncWorker.P_FILE) ?: "",
                    index = p.getInt(SyncWorker.P_INDEX, 0), count = p.getInt(SyncWorker.P_COUNT, 0),
                    fileDone = p.getLong(SyncWorker.P_FILE_DONE, 0), fileSize = p.getLong(SyncWorker.P_FILE_SIZE, 0),
                    done = p.getLong(SyncWorker.P_DONE, 0), total = p.getLong(SyncWorker.P_TOTAL, 0),
                    bytesPerSecond = p.getLong(SyncWorker.P_RATE, 0), onPhone = p.getInt(SyncWorker.P_ON_PHONE, 0),
                )
                SyncWorker.PHASE_SCANNING -> SyncStatus.Scanning(p.getInt(SyncWorker.P_COUNT, 0))
                else -> SyncStatus.Checking
            }
        }
        // A one-time sync that is queued but not running is waiting for its network rule.
        if (infos.any { it.state == WorkInfo.State.ENQUEUED && it.periodicityInfo == null }) {
            return SyncStatus.Waiting(
                if (settings.syncOnMobileData.value) "Waiting for an internet connection"
                else "Waiting for Wi-Fi. Turn on \"Sync on mobile data\" in Settings to sync now."
            )
        }
        val finished = infos.lastOrNull { it.periodicityInfo == null && it.state.isFinished && it.id !in dismissed }
        lastSyncResultId = finished?.id
        return when (finished?.state) {
            WorkInfo.State.SUCCEEDED -> SyncStatus.Finished(
                finished.outputData.getInt(SyncWorker.KEY_COPIED, 0),
                finished.outputData.getLong(SyncWorker.KEY_BYTES, 0),
                finished.outputData.getInt(SyncWorker.P_ON_PHONE, 0),
            )
            WorkInfo.State.FAILED -> SyncStatus.Failed(finished.outputData.getString(ImportWorker.KEY_ERROR) ?: "Sync failed")
            else -> SyncStatus.Idle
        }
    }

    fun syncNow() = SyncWorker.syncNow(getApplication())

    fun dismissSyncResult() {
        lastSyncResultId?.let { id -> dismissedSync.value = dismissedSync.value + id }
    }

    fun setFavorite(bookId: String, favorite: Boolean) {
        viewModelScope.launch { library.setFavorite(bookId, favorite) }
    }

    /** Plays a book starting at the beginning of one of its files. */
    fun playChapterOf(bookId: String, index: Int) {
        val c = controller ?: return
        if (_player.value.bookId == bookId && index in 0 until c.mediaItemCount) {
            c.seekTo(index, 0)
            c.play()
            return
        }
        c.setMediaItem(MediaItem.Builder().setMediaId(MediaIds.chapter(bookId, index)).build())
        c.prepare()
        c.play()
    }

    private var dismissedFailure: java.util.UUID? = null

    private fun toImportStatus(infos: List<WorkInfo>): ImportStatus {
        val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        val queued = infos.count {
            (it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED) && it.periodicityInfo == null
        }
        if (running != null) {
            return ImportStatus.Running(
                running.progress.getString(ImportWorker.PROGRESS_LABEL) ?: "Starting",
                running.progress.getInt(ImportWorker.PROGRESS_PERCENT, 0),
                queued,
            )
        }
        val failed = infos.lastOrNull { it.state == WorkInfo.State.FAILED && it.id != dismissedFailure }
        if (failed != null) {
            return ImportStatus.Failed(failed.outputData.getString(ImportWorker.KEY_ERROR) ?: "Import failed")
                .also { lastFailedId = failed.id }
        }
        return ImportStatus.None
    }

    private var lastFailedId: java.util.UUID? = null

    fun dismissImportError() {
        dismissedFailure = lastFailedId
        WorkManager.getInstance(getApplication()).pruneWork()
    }

    init {
        viewModelScope.launch { connect() }
    }

    private suspend fun connect() {
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val c = MediaController.Builder(ctx, token).buildAsync().await()
        controller = c
        c.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = refresh()
        })
        refresh()
        resumeIfIdle()
    }

    /**
     * Called when the app comes to the foreground. If nothing is loaded, load the most
     * recently played book at its saved position (and start it if the setting is on).
     */
    fun resumeIfIdle() {
        val c = controller ?: return
        if (c.mediaItemCount > 0) return
        viewModelScope.launch {
            val last = library.lastPlayed() ?: return@launch
            if (!library.hasLibraryAccess()) return@launch
            c.setMediaItem(MediaItem.Builder().setMediaId(MediaIds.book(last.id)).build())
            c.prepare()
            if (settings.autoPlayOnLaunch.value) c.play()
        }
    }

    fun playBook(bookId: String, fromStart: Boolean = false) {
        val c = controller ?: return
        viewModelScope.launch {
            if (_player.value.bookId == bookId && !fromStart) {
                c.play()
                return@launch
            }
            if (fromStart) library.resetProgress(bookId)
            c.setMediaItem(MediaItem.Builder().setMediaId(MediaIds.book(bookId)).build())
            c.prepare()
            c.play()
        }
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0, 0)
            if (c.mediaItemCount == 0) resumeIfIdle() else c.play()
        }
    }

    fun seekBack() = controller?.seekBack()
    fun seekForward() = controller?.seekForward()
    fun seekTo(positionMs: Long) = controller?.seekTo(positionMs)
    fun nextChapter() = controller?.takeIf { it.hasNextMediaItem() }?.seekToNextMediaItem()

    fun previousChapter() {
        val c = controller ?: return
        // Like a CD player: restart the chapter unless we are near its start.
        if (c.currentPosition > 5_000 || !c.hasPreviousMediaItem()) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun playChapter(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) {
            c.seekTo(index, 0)
            c.play()
        }
    }

    /** Saves a bookmark at a position captured when the user tapped the bookmark button. */
    fun addBookmark(bookId: String, trackIndex: Int, positionMs: Long, comment: String) {
        viewModelScope.launch { library.addBookmark(bookId, trackIndex, positionMs, comment) }
    }

    fun updateBookmark(id: Long, comment: String) {
        viewModelScope.launch { library.updateBookmark(id, comment) }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { library.deleteBookmark(id) }
    }

    /** Jumps to a bookmark in the book that is loaded and starts playing. */
    fun jumpTo(trackIndex: Int, positionMs: Long) {
        val c = controller ?: return
        if (trackIndex in 0 until c.mediaItemCount) {
            c.seekTo(trackIndex, positionMs)
            c.play()
        }
    }

    fun setSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed)
        settings.setSpeed(speed)
    }

    private fun refresh() {
        val c = controller ?: return
        val item = c.currentMediaItem
        val meta = c.mediaMetadata
        val parsed = item?.mediaId?.let(MediaIds::parse) as? MediaIds.Track
        _player.value = PlayerUi(
            connected = true,
            bookId = parsed?.bookId,
            bookTitle = meta.albumTitle?.toString() ?: meta.title?.toString() ?: "",
            author = meta.artist?.toString(),
            chapterTitle = meta.title?.toString() ?: "",
            chapterIndex = c.currentMediaItemIndex,
            chapterCount = c.mediaItemCount,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it > 0 } ?: 0,
            speed = c.playbackParameters.speed,
            artworkUri = meta.artworkUri,
        )
        if (c.isPlaying && ticker?.isActive != true) {
            ticker = viewModelScope.launch {
                while (isActive) {
                    delay(500)
                    val cc = controller ?: break
                    _player.value = _player.value.copy(
                        positionMs = cc.currentPosition.coerceAtLeast(0),
                        durationMs = cc.duration.takeIf { it > 0 } ?: _player.value.durationMs,
                    )
                    if (!cc.isPlaying) break
                }
            }
        }
    }

    override fun onCleared() {
        ticker?.cancel()
        controller?.release()
        controller = null
    }
}
