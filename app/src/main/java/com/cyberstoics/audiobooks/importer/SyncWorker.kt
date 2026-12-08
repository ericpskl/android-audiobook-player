package com.cyberstoics.audiobooks.importer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.cyberstoics.audiobooks.R
import com.cyberstoics.audiobooks.container
import com.cyberstoics.audiobooks.library.MediaFiles
import java.util.concurrent.TimeUnit

/**
 * Copies a cloud folder (for example a Google Drive folder picked with the system folder
 * picker) into the library folder on the phone. Playback always uses the local copy, so a
 * book is downloaded once. Only new or changed files are copied. Files deleted in the
 * cloud folder are kept on the phone, so nothing you are listening to disappears.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private data class Remote(val id: String, val name: String, val mime: String, val size: Long) {
        val isDir get() = mime == Document.MIME_TYPE_DIR
    }

    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val source = c.settings.syncSourceUri.value ?: return Result.success()
        val libraryUri = c.settings.libraryUri.value ?: return failure("Choose a folder on this phone for the copies first")
        val library = DocumentFile.fromTreeUri(applicationContext, libraryUri) ?: return failure("Library folder is unavailable")

        runCatching { setForeground(foregroundInfo("Checking for new audiobooks", 0, 0)) }
        return try {
            val plan = ArrayList<Pair<List<String>, Remote>>() // relative folder path, file
            walk(source, DocumentsContract.getTreeDocumentId(source), emptyList(), 0, plan)
            val toCopy = plan.filter { (dirs, f) -> needsCopy(library, dirs, f) }
            val total = toCopy.sumOf { it.second.size }.coerceAtLeast(1)
            var done = 0L
            var lastScan = SystemClock.elapsedRealtime()
            for ((i, entry) in toCopy.withIndex()) {
                if (isStopped) return Result.retry()
                val (dirs, f) = entry
                var dir = library
                for (d in dirs) dir = findOrCreateDir(dir, d)
                done = copy(source, f, dir, "${i + 1}/${toCopy.size}: ${f.name}", done, total)
                // Show finished files right away instead of after the whole sync, which can take hours.
                if (SystemClock.elapsedRealtime() - lastScan > RESCAN_INTERVAL_MS) {
                    c.library.scan()
                    lastScan = SystemClock.elapsedRealtime()
                }
            }
            c.settings.setLastSyncAt(System.currentTimeMillis())
            c.library.scan()
            Result.success(workDataOf(KEY_COPIED to toCopy.size))
        } catch (e: SecurityException) {
            failure("Access to the cloud folder was lost. Pick it again in Settings.")
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else failure(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun walk(tree: Uri, parentId: String, path: List<String>, depth: Int, out: MutableList<Pair<List<String>, Remote>>) {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        val children = ArrayList<Remote>()
        applicationContext.contentResolver.query(uri, projection, null, null, null)?.use { cur ->
            while (cur.moveToNext()) {
                val name = cur.getString(1) ?: continue
                if (name.startsWith(".")) continue
                children += Remote(cur.getString(0), name, cur.getString(2) ?: "", if (cur.isNull(3)) 0 else cur.getLong(3))
            }
        }
        for (child in children) {
            when {
                child.isDir && depth < MAX_DEPTH -> walk(tree, child.id, path + MediaFiles.safeFileName(child.name), depth + 1, out)
                !child.isDir && (MediaFiles.isPlayable(child.name, child.mime) || MediaFiles.isImage(child.name, child.mime)) ->
                    out += path to child
            }
        }
    }

    private fun needsCopy(library: DocumentFile, dirs: List<String>, f: Remote): Boolean {
        var dir: DocumentFile = library
        for (d in dirs) dir = dir.findFile(d)?.takeIf { it.isDirectory } ?: return true
        val existing = dir.findFile(MediaFiles.safeFileName(f.name)) ?: return true
        return f.size > 0 && existing.length() != f.size
    }

    private suspend fun copy(tree: Uri, f: Remote, dir: DocumentFile, label: String, doneBefore: Long, total: Long): Long {
        val name = MediaFiles.safeFileName(f.name)
        // Download under a hidden temporary name, then rename. The library scan skips dot-files,
        // so a half-copied file never shows up as a broken book.
        val partialName = ".$name.partial"
        dir.findFile(partialName)?.delete()
        val dest = dir.createFile("application/octet-stream", partialName)
            ?: throw IllegalStateException("Cannot create $name")
        var done = doneBefore
        val resolver = applicationContext.contentResolver
        try {
            resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, f.id))!!.use { input ->
                resolver.openOutputStream(dest.uri, "w")!!.use { out ->
                    val buffer = ByteArray(256 * 1024)
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (done - lastReport > 2 * 1024 * 1024) {
                            lastReport = done
                            val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                            setProgress(workDataOf(ImportWorker.PROGRESS_LABEL to label, ImportWorker.PROGRESS_PERCENT to pct))
                            runCatching { setForeground(foregroundInfo(label, pct, 100)) }
                        }
                        if (isStopped) throw InterruptedException("Stopped")
                    }
                }
            }
        } catch (e: Exception) {
            dest.delete() // Never leave a partial file; it is copied again next time.
            throw e
        }
        dir.findFile(name)?.delete()
        if (!dest.renameTo(name)) {
            dest.delete()
            throw IllegalStateException("Cannot rename downloaded $name")
        }
        return done
    }

    private fun findOrCreateDir(parent: DocumentFile, name: String): DocumentFile =
        parent.findFile(name)?.takeIf { it.isDirectory }
            ?: parent.createDirectory(name) ?: throw IllegalStateException("Cannot create folder $name")

    private fun failure(message: String): Result = Result.failure(workDataOf(ImportWorker.KEY_ERROR to message))

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo("Syncing", 0, 0)

    private fun foregroundInfo(text: String, progress: Int, max: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Cloud sync", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Syncing audiobooks")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, max == 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val TAG = "sync"
        const val KEY_COPIED = "copied"
        private const val NOW = "cloud-sync-now"
        private const val PERIODIC = "cloud-sync-periodic"
        private const val CHANNEL = "sync"
        private const val NOTIFICATION_ID = 4202
        private const val MAX_DEPTH = 4
        private const val RESCAN_INTERVAL_MS = 30_000L

        private fun constraints(context: Context): Constraints {
            val mobile = context.container.settings.syncOnMobileData.value
            return Constraints.Builder()
                .setRequiredNetworkType(if (mobile) NetworkType.CONNECTED else NetworkType.UNMETERED)
                .setRequiresStorageNotLow(true)
                .build()
        }

        /** Syncs as soon as the network rule allows (Wi-Fi only by default). */
        fun syncNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(constraints(context)).addTag(TAG).build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
        }

        /** Checks for new files every 6 hours while a cloud folder is set. */
        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (context.container.settings.syncSourceUri.value == null) {
                wm.cancelUniqueWork(PERIODIC)
                wm.cancelUniqueWork(NOW)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints(context)).addTag(TAG).build()
            wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
