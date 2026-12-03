package com.cyberstoics.audiobooks

import android.app.Application
import android.content.Context
import com.cyberstoics.audiobooks.data.AppDatabase
import com.cyberstoics.audiobooks.data.Settings
import com.cyberstoics.audiobooks.importer.SmbServerStore
import com.cyberstoics.audiobooks.library.LibraryRepository
import com.cyberstoics.audiobooks.playback.SleepTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AudiobookApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Simple manual dependency container shared by the UI, playback service and workers. */
class AppContainer(context: Context) {
    /** Scope for work that must outlive a screen or the service, such as saving progress. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val database = AppDatabase.build(context)
    val settings = Settings(context)
    val library = LibraryRepository(context, database, settings, appScope)
    val smbServers = SmbServerStore(context)
    val sleepTimer = SleepTimer()
}

val Context.container: AppContainer
    get() = (applicationContext as AudiobookApp).container
