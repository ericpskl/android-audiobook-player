package com.cyberstoics.audiobooks.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cyberstoics.audiobooks.data.BookmarkEntity
import com.cyberstoics.audiobooks.data.TrackEntity

/** Asks for an optional note for a new bookmark, or edits the note of an existing one. */
@Composable
fun BookmarkNoteDialog(
    title: String,
    where: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var note by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(where, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(note) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Where a bookmark points, such as "Lecture 3 - LLM training · 12:04". */
fun bookmarkPlace(tracks: List<TrackEntity>, trackIndex: Int, positionMs: Long): String {
    val chapter = tracks.getOrNull(trackIndex)?.title?.takeIf { tracks.size > 1 }
    return listOfNotNull(chapter, formatDuration(positionMs)).joinToString(" · ")
}

@Composable
fun BookmarksDialog(
    bookmarks: List<BookmarkEntity>,
    tracks: List<TrackEntity>,
    onDismiss: () -> Unit,
    onJump: (BookmarkEntity) -> Unit,
    onEdit: (BookmarkEntity) -> Unit,
    onDelete: (BookmarkEntity) -> Unit,
) {
    var confirmDelete by remember { mutableStateOf<BookmarkEntity?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bookmarks") },
        text = {
            if (bookmarks.isEmpty()) {
                Text("No bookmarks yet. Tap the bookmark button while listening to save your place, with an optional note.")
            } else {
                LazyColumn {
                    items(bookmarks, key = { it.id }) { b ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onJump(b) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    bookmarkPlace(tracks, b.trackIndex, b.positionMs),
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                                if (b.comment.isNotBlank()) {
                                    Text(b.comment, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            IconButton(onClick = { onEdit(b) }) { Icon(Icons.Default.Edit, "Edit note") }
                            IconButton(onClick = { confirmDelete = b }) { Icon(Icons.Default.Delete, "Delete bookmark") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
    confirmDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete bookmark?") },
            text = { Text(bookmarkPlace(tracks, b.trackIndex, b.positionMs) + if (b.comment.isNotBlank()) "\n${b.comment}" else "") },
            confirmButton = { TextButton(onClick = { onDelete(b); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}
