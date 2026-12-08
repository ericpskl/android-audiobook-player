package com.cyberstoics.audiobooks.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cyberstoics.audiobooks.data.BookEntity
import com.cyberstoics.audiobooks.data.TrackEntity
import java.io.File

/** A book's files with duration, size and listening progress; tap a file to play from it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailScreen(vm: MainViewModel, bookId: String) {
    val book by remember(bookId) { vm.library.observeBook(bookId) }.collectAsState(initial = null)
    val tracks by remember(bookId) { vm.library.observeTracks(bookId) }.collectAsState(initial = emptyList())
    val player by vm.player.collectAsState()
    val b = book

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Book details") },
                navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (b != null) {
                        IconButton(onClick = { vm.setFavorite(b.id, !b.favorite) }) {
                            Icon(
                                if (b.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                                if (b.favorite) "Remove from favorites" else "Add to favorites",
                                tint = if (b.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (b == null) return@Scaffold
        // While this book is playing, use the live position so progress moves.
        val live = player.bookId == b.id
        val currentIndex = if (live) player.chapterIndex else b.currentTrack
        val currentPos = if (live) player.positionMs else b.positionMs

        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item { Header(b, tracks, vm, currentIndex, currentPos) }
            itemsIndexed(tracks, key = { _, t -> t.trackIndex }) { index, t ->
                FileRow(
                    track = t,
                    status = when {
                        b.finished || index < currentIndex -> FileState.Done
                        index == currentIndex && (b.lastPlayedAt > 0 || live) -> FileState.Current(currentPos)
                        else -> FileState.NotStarted
                    },
                    isPlaying = live && player.isPlaying && index == currentIndex,
                    onClick = { vm.playChapterOf(b.id, index); vm.navigate(Screen.Player) },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Header(b: BookEntity, tracks: List<TrackEntity>, vm: MainViewModel, currentIndex: Int, currentPos: Long) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Cover(b.coverFile?.let { File(vm.library.covers.directory, it) }, 180)
        Spacer(Modifier.height(12.dp))
        Text(b.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        b.author?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        Spacer(Modifier.height(8.dp))
        val totalSize = tracks.sumOf { it.size }
        Text(
            "${tracks.size} file${if (tracks.size == 1) "" else "s"} · ${formatHoursMinutes(b.durationMs)} · ${formatBytes(totalSize)} on this phone",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text("Folder: ${b.relativePath.removePrefix("series:")}", style = MaterialTheme.typography.bodySmall)
        val listened = (tracks.getOrNull(currentIndex)?.startOffsetMs ?: 0L) + currentPos
        if (b.durationMs > 0 && (b.lastPlayedAt > 0 || b.finished)) {
            val f = if (b.finished) 1f else (listened.toFloat() / b.durationMs).coerceIn(0f, 1f)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
            Text(
                if (b.finished) "Finished" else "${(f * 100).toInt()}% listened · ${formatHoursMinutes(b.durationMs - listened)} left",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.playBook(b.id); vm.navigate(Screen.Player) }) {
                Icon(Icons.Default.PlayArrow, null)
                Text(if (b.lastPlayedAt > 0 && !b.finished) "Resume" else "Play")
            }
            if (b.lastPlayedAt > 0) {
                OutlinedButton(onClick = { vm.playBook(b.id, fromStart = true); vm.navigate(Screen.Player) }) { Text("Start over") }
            }
        }
        if (tracks.size > 1) {
            Spacer(Modifier.height(8.dp))
            Text("Tap a file to play from its start.", style = MaterialTheme.typography.bodySmall)
        }
    }
    HorizontalDivider()
}

private sealed interface FileState {
    data object Done : FileState
    data class Current(val positionMs: Long) : FileState
    data object NotStarted : FileState
}

@Composable
private fun FileRow(track: TrackEntity, status: FileState, isPlaying: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${track.trackIndex + 1}", Modifier.width(32.dp), style = MaterialTheme.typography.titleSmall)
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (status is FileState.Current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            val fileName = fileNameOf(track.uri)
            if (fileName != null && fileName != track.title) {
                Text(fileName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "${formatDuration(track.durationMs)} · ${formatBytes(track.size)} · " + when (status) {
                    FileState.Done -> "Listened"
                    FileState.NotStarted -> "Not started"
                    is FileState.Current -> "At ${formatDuration(status.positionMs)}" +
                        if (track.durationMs > 0) " (${(status.positionMs * 100 / track.durationMs).coerceIn(0, 100)}%)" else ""
                },
                style = MaterialTheme.typography.bodySmall,
            )
            if (status is FileState.Current && track.durationMs > 0) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (status.positionMs.toFloat() / track.durationMs).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            isPlaying -> Icon(Icons.Default.PlayCircle, "Playing", tint = MaterialTheme.colorScheme.primary)
            status == FileState.Done -> Icon(Icons.Default.CheckCircle, "Listened", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The file name behind a library document URI, such as "Lecture 3 - LLM training [S3bCDcJhz4s].webm". */
private fun fileNameOf(uri: String): String? =
    runCatching { Uri.decode(Uri.parse(uri).lastPathSegment ?: return null).substringAfterLast('/').substringAfterLast(':') }.getOrNull()
