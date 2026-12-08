package com.cyberstoics.audiobooks.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small settings store backed by SharedPreferences and exposed as StateFlows. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _libraryUri = MutableStateFlow(prefs.getString(KEY_LIBRARY, null)?.let(Uri::parse))
    val libraryUri: StateFlow<Uri?> = _libraryUri.asStateFlow()

    private val _autoPlay = MutableStateFlow(prefs.getBoolean(KEY_AUTOPLAY, true))
    val autoPlayOnLaunch: StateFlow<Boolean> = _autoPlay.asStateFlow()

    private val _skipBack = MutableStateFlow(prefs.getInt(KEY_SKIP_BACK, 30))
    val skipBackSeconds: StateFlow<Int> = _skipBack.asStateFlow()

    private val _skipForward = MutableStateFlow(prefs.getInt(KEY_SKIP_FORWARD, 30))
    val skipForwardSeconds: StateFlow<Int> = _skipForward.asStateFlow()

    private val _speed = MutableStateFlow(prefs.getFloat(KEY_SPEED, 1.0f))
    val playbackSpeed: StateFlow<Float> = _speed.asStateFlow()

    /** Cloud folder (for example on Google Drive) that is copied into the library. */
    private val _syncSourceUri = MutableStateFlow(prefs.getString(KEY_SYNC_SOURCE, null)?.let(Uri::parse))
    val syncSourceUri: StateFlow<Uri?> = _syncSourceUri.asStateFlow()

    private val _syncOnMobileData = MutableStateFlow(prefs.getBoolean(KEY_SYNC_MOBILE, false))
    val syncOnMobileData: StateFlow<Boolean> = _syncOnMobileData.asStateFlow()

    private val _lastSyncAt = MutableStateFlow(prefs.getLong(KEY_LAST_SYNC, 0L))
    val lastSyncAt: StateFlow<Long> = _lastSyncAt.asStateFlow()

    fun setSyncSourceUri(uri: Uri?) {
        prefs.edit().putString(KEY_SYNC_SOURCE, uri?.toString()).apply()
        _syncSourceUri.value = uri
    }

    fun setSyncOnMobileData(value: Boolean) {
        prefs.edit().putBoolean(KEY_SYNC_MOBILE, value).apply()
        _syncOnMobileData.value = value
    }

    fun setLastSyncAt(time: Long) {
        prefs.edit().putLong(KEY_LAST_SYNC, time).apply()
        _lastSyncAt.value = time
    }

    fun setLibraryUri(uri: Uri) {
        prefs.edit().putString(KEY_LIBRARY, uri.toString()).apply()
        _libraryUri.value = uri
    }

    fun setAutoPlay(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOPLAY, value).apply()
        _autoPlay.value = value
    }

    fun setSkipBack(seconds: Int) {
        prefs.edit().putInt(KEY_SKIP_BACK, seconds).apply()
        _skipBack.value = seconds
    }

    fun setSkipForward(seconds: Int) {
        prefs.edit().putInt(KEY_SKIP_FORWARD, seconds).apply()
        _skipForward.value = seconds
    }

    fun setSpeed(speed: Float) {
        prefs.edit().putFloat(KEY_SPEED, speed).apply()
        _speed.value = speed
    }

    private companion object {
        const val KEY_LIBRARY = "library_tree_uri"
        const val KEY_AUTOPLAY = "auto_play_on_launch"
        const val KEY_SKIP_BACK = "skip_back_seconds"
        const val KEY_SKIP_FORWARD = "skip_forward_seconds"
        const val KEY_SPEED = "playback_speed"
        const val KEY_SYNC_SOURCE = "sync_source_tree_uri"
        const val KEY_SYNC_MOBILE = "sync_on_mobile_data"
        const val KEY_LAST_SYNC = "last_sync_at"
    }
}
