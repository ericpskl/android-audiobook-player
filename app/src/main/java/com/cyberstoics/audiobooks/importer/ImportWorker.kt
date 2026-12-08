package com.cyberstoics.audiobooks.importer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.cyberstoics.audiobooks.R
import com.cyberstoics.audiobooks.container
import com.cyberstoics.audiobooks.library.MediaFiles
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Copies audiobooks into the library folder in the background, with a progress
 * notification. Two sources are supported:
 *  - an SMB share (a whole folder, or a single file)
 *  - documents picked with the system file picker (Google Drive, Downloads, OneDrive, ...)
 */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private data class Item(val relativePath: String, val size: Long, val open: () -> InputStream)

    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val tree = c.settings.libraryUri.value ?: return failure("Choose a library folder first")
        val root = DocumentFile.fromTreeUri(applicationContext, tree) ?: return failure("Library folder is unavailable")
        val bookName = MediaFiles.safeFileName(inputData.getString(KEY_BOOK_NAME) ?: "Imported")

        runCatching { setForeground(foregroundInfo("Preparing $bookName", 0, 0)) }

        return try {
            when (inputData.getString(KEY_SOURCE)) {
                SOURCE_SMB -> importSmb(root, bookName)
                SOURCE_DOCUMENTS -> importDocuments(root, bookName)
                else -> failure("Unknown import source")
            }
        } catch (e: Exception) {
            failure(e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun importSmb(root: DocumentFile, bookName: String): Result {
        val store = applicationContext.container.smbServers
        val server = store.get(inputData.getString(KEY_SERVER_ID) ?: "") ?: return failure("SMB server not found")
        val path = inputData.getString(KEY_REMOTE_PATH) ?: return failure("No path")
        val isDir = inputData.getBoolean(KEY_IS_DIR, true)
        SmbSession.open(server, store.password(server)).use { smb ->
            return if (isDir) {
                val files = smb.walk(path)
                    .filter { (_, e) -> MediaFiles.isPlayable(e.name, null) || MediaFiles.isImage(e.name, null) }
                    .map { (rel, e) -> Item(rel, e.size) { smb.open(e.path) } }
                copyAll(root, bookName, files)
            } else {
                val name = path.substringAfterLast('/')
                val size = smb.list(path.substringBeforeLast('/', "")).firstOrNull { it.name == name }?.size ?: 0L
                copyAll(root, null, listOf(Item(MediaFiles.safeFileName(name), size) { smb.open(path) }))
            }
        }
    }

    private suspend fun importDocuments(root: DocumentFile, bookName: String): Result {
        val resolver = applicationContext.contentResolver
        // The URI list is passed in a private file because WorkManager input data is limited to 10 KB.
        val listFile = inputData.getString(KEY_URI_FILE)?.let { File(it) }
        val uris = listFile?.takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() }?.map(Uri::parse).orEmpty()
        listFile?.delete()
        if (uris.isEmpty()) return failure("No files selected")
        val items = uris.mapNotNull { uri ->
            var name = uri.lastPathSegment ?: "file"
            var size = 0L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
            val mime = resolver.getType(uri)
            if (!MediaFiles.isPlayable(name, mime) && !MediaFiles.isImage(name, mime)) return@mapNotNull null
            Item(MediaFiles.safeFileName(name), size) {
                resolver.openInputStream(uri) ?: throw IllegalStateException("Cannot open $name")
            }
        }
        try {
            if (items.isEmpty()) return failure("None of the selected files are audio or video")
            // A single file becomes its own book at the library root; several files get a folder.
            return if (items.size == 1) copyAll(root, null, items) else copyAll(root, bookName, items)
        } finally {
            uris.forEach { runCatching { resolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        }
    }

    private suspend fun copyAll(root: DocumentFile, folderName: String?, items: List<Item>): Result {
        val target = if (folderName == null) root else findOrCreateDir(root, folderName)
        val total = items.sumOf { it.size }.coerceAtLeast(1)
        var done = 0L
        val buffer = ByteArray(256 * 1024)
        for ((i, item) in items.withIndex()) {
            if (isStopped) return Result.failure()
            val parts = item.relativePath.split('/').map(MediaFiles::safeFileName)
            var dir = target
            for (part in parts.dropLast(1)) dir = findOrCreateDir(dir, part)
            val fileName = parts.last()

            val existing = dir.findFile(fileName)
            if (existing != null && existing.isFile && item.size > 0 && existing.length() == item.size) {
                done += item.size
                continue // Already imported.
            }
            val partialName = ".$fileName.partial"
            dir.findFile(partialName)?.delete()
            val dest = dir.createFile("application/octet-stream", partialName)
                ?: throw IllegalStateException("Cannot create $fileName")
            val label = "${i + 1}/${items.size}: $fileName"
            try {
                applicationContext.contentResolver.openOutputStream(dest.uri, "w")!!.use { out ->
                    item.open().use { input ->
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            if (done - lastReport > 2 * 1024 * 1024) {
                                lastReport = done
                                report(label, done, total)
                            }
                            if (isStopped) throw InterruptedException("Cancelled")
                        }
                    }
                }
            } catch (e: Exception) {
                dest.delete() // Do not leave a partial file behind.
                throw e
            }
            existing?.delete()
            if (!dest.renameTo(fileName)) {
                dest.delete()
                throw IllegalStateException("Cannot rename downloaded $fileName")
            }
        }
        applicationContext.container.library.scan()
        return Result.success()
    }

    private fun findOrCreateDir(parent: DocumentFile, name: String): DocumentFile {
        val existing = parent.findFile(name)
        if (existing != null && existing.isDirectory) return existing
        return parent.createDirectory(name) ?: throw IllegalStateException("Cannot create folder $name")
    }

    private suspend fun report(label: String, done: Long, total: Long) {
        val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
        setProgress(workDataOf(PROGRESS_LABEL to label, PROGRESS_PERCENT to pct))
        runCatching { setForeground(foregroundInfo(label, pct, 100)) }
    }

    private fun failure(message: String): Result = Result.failure(workDataOf(KEY_ERROR to message))

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo("Importing", 0, 0)

    private fun foregroundInfo(text: String, progress: Int, max: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Imports", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Importing audiobook")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, max == 0)
            .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val UNIQUE_NAME = "audiobook-import"
        const val TAG = "import"
        const val KEY_SOURCE = "source"
        const val KEY_BOOK_NAME = "book_name"
        const val KEY_SERVER_ID = "server_id"
        const val KEY_REMOTE_PATH = "remote_path"
        const val KEY_IS_DIR = "is_dir"
        const val KEY_URI_FILE = "uri_file"
        const val KEY_ERROR = "error"
        const val PROGRESS_LABEL = "label"
        const val PROGRESS_PERCENT = "percent"
        private const val SOURCE_SMB = "smb"
        private const val SOURCE_DOCUMENTS = "documents"
        private const val CHANNEL = "imports"
        private const val NOTIFICATION_ID = 4201

        fun enqueueSmb(context: Context, serverId: String, path: String, isDir: Boolean, bookName: String): UUID =
            enqueue(
                context,
                workDataOf(
                    KEY_SOURCE to SOURCE_SMB, KEY_SERVER_ID to serverId, KEY_REMOTE_PATH to path,
                    KEY_IS_DIR to isDir, KEY_BOOK_NAME to bookName,
                ),
            )

        /** [uris] must already have persistable read permission taken by the caller. */
        fun enqueueDocuments(context: Context, uris: List<Uri>, bookName: String): UUID =
            enqueue(
                context,
                workDataOf(
                    KEY_SOURCE to SOURCE_DOCUMENTS,
                    KEY_URI_FILE to writeUriList(context, uris).absolutePath,
                    KEY_BOOK_NAME to bookName,
                ),
            )

        private fun writeUriList(context: Context, uris: List<Uri>): File {
            val dir = File(context.noBackupFilesDir, "imports").apply { mkdirs() }
            return File(dir, "${UUID.randomUUID()}.txt").apply { writeText(uris.joinToString("\n")) }
        }

        private fun enqueue(context: Context, data: Data): UUID {
            val request = OneTimeWorkRequestBuilder<ImportWorker>()
                .setInputData(data)
                .addTag(TAG)
                .build()
            // Imports run one after another so they do not compete for bandwidth.
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            return request.id
        }
    }
}
