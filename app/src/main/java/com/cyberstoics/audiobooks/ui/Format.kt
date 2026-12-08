package com.cyberstoics.audiobooks.ui

import android.net.Uri
import android.provider.DocumentsContract

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatHoursMinutes(ms: Long): String {
    val totalMin = (ms / 60_000).coerceAtLeast(0)
    val h = totalMin / 60
    val m = totalMin % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

/** Human-readable label for a SAF tree URI, such as "Internal storage/Audiobooks". */
fun describeTree(uri: Uri?): String {
    if (uri == null) return "Not set"
    if (uri.authority?.startsWith("com.google.android.apps.docs") == true) return "Google Drive folder"
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return uri.toString()
    val volume = docId.substringBefore(':')
    val path = docId.substringAfter(':', "")
    val volumeName = when (volume) {
        "primary" -> "Internal storage"
        "home" -> "Documents"
        else -> "SD card or USB ($volume)"
    }
    return if (path.isEmpty()) volumeName else "$volumeName/$path"
}
