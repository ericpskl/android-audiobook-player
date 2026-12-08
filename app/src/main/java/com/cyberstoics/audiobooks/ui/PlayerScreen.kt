package com.cyberstoics.audiobooks.ui

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cyberstoics.audiobooks.data.BookmarkEntity
import com.cyberstoics.audiobooks.data.TrackEntity
import com.cyberstoics.audiobooks.playback.SleepState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import java.io.File

private val SPEEDS = listOf(0.75f, 0.9f, 1.0f, 1.1f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)
private val SLEEP_MINUTES = listOf(5, 10, 15, 30, 45, 60, 90)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(vm: MainViewModel) {
    val player by vm.player.collectAsState()
    val bookId = player.bookId
    val book by remember(bookId) { bookId?.let { vm.library.observeBook(it) } ?: flowOf(null) }.collectAsState(initial = null)
    val tracks by remember(bookId) { bookId?.let { vm.library.observeTracks(it) } ?: flowOf(emptyList()) }
        .collectAsState(initial = emptyList())
    val sleep by vm.container.sleepTimer.state.collectAsState()
    val skipBack by vm.settings.skipBackSeconds.collectAsState()
    val skipForward by vm.settings.skipForwardSeconds.collectAsState()

    var showChapters by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    // Position captured when the bookmark button is tapped, so typing a note doesn't move it.
    var newBookmark by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var editing by remember { mutableStateOf<BookmarkEntity?>(null) }
    val bookmarks by remember(bookId) { bookId?.let { vm.library.observeBookmarks(it) } ?: flowOf(emptyList()) }
        .collectAsState(initial = emptyList())
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (bookId != null) {
                        IconButton(onClick = { newBookmark = player.chapterIndex to player.positionMs }) {
                            Icon(Icons.Default.BookmarkAdd, "Add bookmark")
                        }
                        IconButton(onClick = { showBookmarks = true }) { Icon(Icons.Default.Bookmarks, "Bookmarks") }
                    }
                    if (player.chapterCount > 1) {
                        IconButton(onClick = { showChapters = true }) { Icon(Icons.AutoMirrored.Filled.List, "Chapters") }
                    }
                },
            )
        },
    ) { padding ->
        if (bookId == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing playing. Pick a book from your library.")
            }
            return@Scaffold
        }
        Column(
            // Scrolls so long book and chapter names are never cut off.
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            Cover(book?.coverFile?.let { File(vm.library.covers.directory, it) }, 260)
            Spacer(Modifier.height(20.dp))
            Text(
                player.bookTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            player.author?.let { Text(it, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) }
            if (player.chapterCount > 1) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "${player.chapterTitle} (${player.chapterIndex + 1} of ${player.chapterCount})",
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(16.dp))
            val duration = player.durationMs.coerceAtLeast(1)
            Slider(
                value = if (dragging) dragValue else (player.positionMs.toFloat() / duration).coerceIn(0f, 1f),
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { vm.seekTo((dragValue * duration).toLong()); dragging = false },
                modifier = Modifier.fillMaxWidth(),
            )
            val shown = if (dragging) (dragValue * duration).toLong() else player.positionMs
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration(shown), style = MaterialTheme.typography.bodySmall)
                Text("-" + formatDuration(player.durationMs - shown), style = MaterialTheme.typography.bodySmall)
            }

            // Whole-book progress.
            val current = tracks.getOrNull(player.chapterIndex)
            val total = book?.durationMs ?: 0L
            if (tracks.size > 1 && total > 0 && current != null) {
                val overall = current.startOffsetMs + shown
                val speed = player.speed.coerceAtLeast(0.1f)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { (overall.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text(
                    "Book: ${formatHoursMinutes(((total - overall) / speed).toLong())} left at ${speedLabel(player.speed)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = vm::previousChapter) { Icon(Icons.Default.SkipPrevious, "Previous chapter", Modifier.size(32.dp)) }
                IconButton(onClick = { vm.seekBack() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Default.Replay30, "Back $skipBack seconds", Modifier.size(36.dp))
                }
                FilledIconButton(onClick = vm::togglePlay, modifier = Modifier.size(76.dp)) {
                    Icon(
                        if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (player.isPlaying) "Pause" else "Play", Modifier.size(44.dp),
                    )
                }
                IconButton(onClick = { vm.seekForward() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Default.Forward30, "Forward $skipForward seconds", Modifier.size(36.dp))
                }
                IconButton(onClick = { vm.nextChapter() }) { Icon(Icons.Default.SkipNext, "Next chapter", Modifier.size(32.dp)) }
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    AssistChip(
                        onClick = { speedMenu = true },
                        label = { Text(speedLabel(player.speed)) },
                        leadingIcon = { Icon(Icons.Default.Speed, null) },
                    )
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        SPEEDS.forEach { s ->
                            DropdownMenuItem(text = { Text(speedLabel(s)) }, onClick = { speedMenu = false; vm.setSpeed(s) })
                        }
                    }
                }
                Box {
                    AssistChip(
                        onClick = { sleepMenu = true },
                        label = { Text(sleepLabel(sleep)) },
                        leadingIcon = { Icon(Icons.Default.Bedtime, null) },
                    )
                    DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                        if (sleep != SleepState.Off) {
                            DropdownMenuItem(text = { Text("Turn off") }, onClick = { sleepMenu = false; vm.container.sleepTimer.cancel() })
                        }
                        SLEEP_MINUTES.forEach { m ->
                            DropdownMenuItem(text = { Text("$m minutes") }, onClick = {
                                sleepMenu = false
                                vm.container.sleepTimer.startMinutes(m)
                            })
                        }
                        DropdownMenuItem(text = { Text("End of chapter") }, onClick = {
                            sleepMenu = false
                            vm.container.sleepTimer.startEndOfChapter()
                        })
                    }
                }
            }
        }
    }

    newBookmark?.let { (track, pos) ->
        BookmarkNoteDialog(
            title = "Add bookmark",
            where = bookmarkPlace(tracks, track, pos),
            initial = "",
            onDismiss = { newBookmark = null },
            onSave = { note ->
                bookId?.let { vm.addBookmark(it, track, pos, note) }
                newBookmark = null
            },
        )
    }
    if (showBookmarks) {
        BookmarksDialog(
            bookmarks = bookmarks,
            tracks = tracks,
            onDismiss = { showBookmarks = false },
            onJump = { b -> showBookmarks = false; vm.jumpTo(b.trackIndex, b.positionMs) },
            onEdit = { b -> editing = b },
            onDelete = { b -> vm.deleteBookmark(b.id) },
        )
    }
    editing?.let { b ->
        BookmarkNoteDialog(
            title = "Edit bookmark",
            where = bookmarkPlace(tracks, b.trackIndex, b.positionMs),
            initial = b.comment,
            onDismiss = { editing = null },
            onSave = { note -> vm.updateBookmark(b.id, note); editing = null },
        )
    }

    if (showChapters) {
        ChaptersDialog(tracks, player.chapterIndex, onDismiss = { showChapters = false }) { index ->
            showChapters = false
            vm.playChapter(index)
        }
    }
}

private fun speedLabel(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}.0x" else "${"%.2f".format(speed).trimEnd('0')}x"

@Composable
private fun sleepLabel(state: SleepState): String = when (state) {
    SleepState.Off -> "Sleep"
    SleepState.EndOfChapter -> "End of chapter"
    is SleepState.Counting -> {
        var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(state) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(1000)
            }
        }
        formatDuration((state.endsAtElapsedMs - now).coerceAtLeast(0))
    }
}

@Composable
private fun ChaptersDialog(tracks: List<TrackEntity>, current: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chapters") },
        text = {
            LazyColumn(state = listState) {
                itemsIndexed(tracks) { index, t ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(index) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            t.title, Modifier.weight(1f),
                            color = if (index == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal,
                        )
                        Text(formatDuration(t.durationMs), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
