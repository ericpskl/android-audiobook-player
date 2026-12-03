package com.cyberstoics.audiobooks.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SleepState {
    data object Off : SleepState
    data class Counting(val endsAtElapsedMs: Long) : SleepState
    data object EndOfChapter : SleepState
}

/**
 * Pauses playback after a delay or at the end of the current chapter.
 * Lives in the app container; the playback service attaches its player.
 * All methods must be called on the main thread.
 */
class SleepTimer {
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private val _state = MutableStateFlow<SleepState>(SleepState.Off)
    val state: StateFlow<SleepState> = _state.asStateFlow()

    private val pauseRunnable = Runnable {
        player?.pause()
        cancel()
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // Pause-at-end already stopped at the chapter boundary; clear the timer.
            if (_state.value == SleepState.EndOfChapter) cancel()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                _state.value == SleepState.EndOfChapter
            ) {
                cancel()
            }
        }
    }

    fun attach(player: ExoPlayer) {
        this.player = player
        player.addListener(listener)
    }

    fun detach() {
        cancel()
        player?.removeListener(listener)
        player = null
    }

    fun startMinutes(minutes: Int) {
        cancel()
        val delay = minutes * 60_000L
        _state.value = SleepState.Counting(android.os.SystemClock.elapsedRealtime() + delay)
        handler.postDelayed(pauseRunnable, delay)
    }

    fun startEndOfChapter() {
        cancel()
        player?.pauseAtEndOfMediaItems = true
        _state.value = SleepState.EndOfChapter
    }

    fun cancel() {
        handler.removeCallbacks(pauseRunnable)
        player?.pauseAtEndOfMediaItems = false
        _state.value = SleepState.Off
    }
}
