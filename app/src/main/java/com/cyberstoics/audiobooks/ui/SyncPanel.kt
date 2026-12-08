package com.cyberstoics.audiobooks.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.2f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

/** Detailed Google Drive sync status shown at the top of the library. */
@Composable
fun SyncPanel(status: SyncStatus, onDismiss: () -> Unit) {
    if (status == SyncStatus.Idle) return
    val failed = status is SyncStatus.Failed
    Surface(
        color = if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            when (status) {
                SyncStatus.Checking -> {
                    Text("Syncing: checking Google Drive for new or changed files…", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is SyncStatus.Waiting -> Text(status.reason, style = MaterialTheme.typography.bodyMedium)
                is SyncStatus.Downloading -> Downloading(status)
                is SyncStatus.Scanning -> {
                    Text("Downloads finished. Adding books to the library…", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is SyncStatus.Finished -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (status.copied == 0) "Sync complete. Everything is already on this phone (${status.onPhone} files)."
                        else "Sync complete. Downloaded ${status.copied} file${if (status.copied == 1) "" else "s"} " +
                            "(${formatBytes(status.bytes)}). ${status.onPhone} were already on this phone.",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onDismiss) { Text("OK") }
                }
                is SyncStatus.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sync failed: ${status.message}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
                SyncStatus.Idle -> Unit
            }
        }
    }
}

@Composable
private fun Downloading(s: SyncStatus.Downloading) {
    val small = MaterialTheme.typography.bodySmall
    Text("Syncing from Google Drive: file ${s.index} of ${s.count}", style = MaterialTheme.typography.titleSmall)
    Text(s.file, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(6.dp))
    val fileFraction = if (s.fileSize > 0) (s.fileDone.toFloat() / s.fileSize).coerceIn(0f, 1f) else null
    if (fileFraction != null) LinearProgressIndicator(progress = { fileFraction }, modifier = Modifier.fillMaxWidth())
    else LinearProgressIndicator(Modifier.fillMaxWidth())
    Text(
        buildString {
            append("This file: ${formatBytes(s.fileDone)}")
            if (s.fileSize > 0) append(" of ${formatBytes(s.fileSize)} (${(fileFraction!! * 100).toInt()}%)")
            if (s.bytesPerSecond > 0) append(" · ${formatBytes(s.bytesPerSecond)}/s")
        },
        style = small,
    )
    Spacer(Modifier.height(6.dp))
    val overall = if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(progress = { overall }, modifier = Modifier.fillMaxWidth())
    Text(
        buildString {
            append("Overall: ${formatBytes(s.done)} of ${formatBytes(s.total)} (${(overall * 100).toInt()}%)")
            if (s.bytesPerSecond > 0 && s.total > s.done) {
                append(" · about ${formatHoursMinutes((s.total - s.done) * 1000 / s.bytesPerSecond)} left")
            }
            if (s.onPhone > 0) append(" · ${s.onPhone} already on phone")
        },
        style = small,
    )
}
