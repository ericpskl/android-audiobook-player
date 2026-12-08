package com.cyberstoics.audiobooks.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cyberstoics.audiobooks.data.BookEntity
import com.cyberstoics.audiobooks.importer.ImportWorker
import com.cyberstoics.audiobooks.library.MediaFiles
import com.cyberstoics.audiobooks.library.ScanState
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val books by vm.library.observeBooks().collectAsState(initial = emptyList())
    val libraryUri by vm.settings.libraryUri.collectAsState()
    val scan by vm.library.scanState.collectAsState()
    val importStatus by vm.importStatus.collectAsState()
    val player by vm.player.collectAsState()
    val syncStatus by vm.syncStatus.collectAsState()

    var importMenu by remember { mutableStateOf(false) }
    var pendingDocs by remember { mutableStateOf<List<Uri>?>(null) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.library.setLibraryFolder(uri)
    }
    val syncUri by vm.settings.syncSourceUri.collectAsState()
    val pickSyncFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.library.setSyncFolder(uri)
    }
    val pickDocs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            // Keep read access after the picker closes so the background import can read the files.
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            pendingDocs = uris
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Audiobooks") },
                actions = {
                    if (libraryUri != null) {
                        // Sync pulls new books from Google Drive; without a Drive folder it opens Settings to pick one.
                        IconButton(onClick = { if (syncUri != null) vm.syncNow() else vm.navigate(Screen.Settings) }) {
                            Icon(Icons.Default.Sync, "Sync with Google Drive")
                        }
                        IconButton(onClick = { vm.library.scanAsync() }) { Icon(Icons.Default.Refresh, "Rescan library") }
                        Box {
                            IconButton(onClick = { importMenu = true }) { Icon(Icons.Default.Add, "Import audiobooks") }
                            DropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("From network share (SMB)") },
                                    leadingIcon = { Icon(Icons.Default.Lan, null) },
                                    onClick = { importMenu = false; vm.navigate(Screen.SmbServers) },
                                )
                                DropdownMenuItem(
                                    text = { Text("From Google Drive or other apps") },
                                    leadingIcon = { Icon(Icons.Default.Cloud, null) },
                                    onClick = {
                                        importMenu = false
                                        pickDocs.launch(arrayOf("audio/*", "video/*", "application/octet-stream", "image/*"))
                                    },
                                )
                            }
                        }
                    }
                    IconButton(onClick = { vm.navigate(Screen.Settings) }) { Icon(Icons.Default.Settings, "Settings") }
                },
            )
        },
        bottomBar = {
            if (player.bookId != null) MiniPlayer(player, onOpen = { vm.navigate(Screen.Player) }, onToggle = vm::togglePlay)
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SyncPanel(syncStatus, onDismiss = vm::dismissSyncResult)
            StatusBanners(scan, importStatus, onDismissImportError = vm::dismissImportError)
            when {
                libraryUri == null || !vm.library.hasLibraryAccess() -> Onboarding(
                    syncFolderChosen = syncUri != null,
                    onPickDrive = { pickSyncFolder.launch(null) },
                    onPickLocal = { pickFolder.launch(null) },
                )
                books.isEmpty() && scan !is ScanState.Scanning -> EmptyState(
                    title = "No audiobooks yet",
                    body = "Import books from a network share or Google Drive with the + button, or copy them into ${describeTree(libraryUri)}.",
                    action = "Rescan",
                    onAction = { vm.library.scanAsync() },
                )
                else -> BookList(
                    books = books,
                    coversDir = vm.library.covers.directory,
                    currentBookId = player.bookId,
                    onOpen = { vm.navigate(Screen.BookDetail(it.id)) },
                    onPlay = { vm.playBook(it.id); vm.navigate(Screen.Player) },
                    onPlayFromStart = { vm.playBook(it.id, fromStart = true); vm.navigate(Screen.Player) },
                    onToggleFavorite = { vm.setFavorite(it.id, !it.favorite) },
                )
            }
        }
    }

    pendingDocs?.let { uris ->
        ImportNameDialog(
            initial = suggestBookName(context, uris),
            count = uris.size,
            onDismiss = {
                uris.forEach { runCatching { context.contentResolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                pendingDocs = null
            },
            onConfirm = { name ->
                ImportWorker.enqueueDocuments(context, uris, name)
                pendingDocs = null
            },
        )
    }
}

private fun suggestBookName(context: android.content.Context, uris: List<Uri>): String {
    val name = uris.firstOrNull()?.let { uri ->
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } ?: return "New audiobook"
    // "Dune - Part 01.mp3" -> "Dune"
    return MediaFiles.stripExtension(name)
        .replace(Regex("[\\s_\\-.]*(part|chapter|track|disc|cd)?[\\s_\\-.]*\\d+$", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifEmpty { "New audiobook" }
}

@Composable
private fun StatusBanners(scan: ScanState, importStatus: ImportStatus, onDismissImportError: () -> Unit) {
    when (scan) {
        is ScanState.Scanning -> Banner(scan.message, progress = null)
        is ScanState.Error -> Banner("Scan failed: ${scan.message}", progress = 0f)
        ScanState.Idle -> Unit
    }
    when (importStatus) {
        is ImportStatus.Running -> Banner(
            "Importing ${importStatus.label}" + if (importStatus.queued > 0) " (+${importStatus.queued} queued)" else "",
            progress = importStatus.percent / 100f,
        )
        is ImportStatus.Failed -> Surface(color = MaterialTheme.colorScheme.errorContainer) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Import failed: ${importStatus.message}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onDismissImportError) { Text("Dismiss") }
            }
        }
        ImportStatus.None -> Unit
    }
}

@Composable
private fun Banner(text: String, progress: Float?) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * First run. Step 1 picks the Google Drive folder to sync from (optional);
 * step 2 picks the folder on the phone that holds the downloaded copies.
 */
@Composable
private fun Onboarding(syncFolderChosen: Boolean, onPickDrive: () -> Unit, onPickLocal: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.Cloud, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Set up your library", style = MaterialTheme.typography.headlineSmall)

        Text("1. Pick your Google Drive audiobook folder", style = MaterialTheme.typography.titleMedium)
        Text(
            "In the next screen, open the menu, choose Drive, open your audiobooks folder and tap \"Use this folder\".\n\n" +
                "How sync works:\n" +
                "• Books are copied from Drive to this phone over Wi-Fi only, so listening never uses mobile data.\n" +
                "• You always play the copy on the phone, so playback works offline and in the car.\n" +
                "• The app checks Drive for new or changed files every 6 hours on Wi-Fi, and whenever you tap Sync now in Settings.\n" +
                "• Deleting a book from Drive does not delete it from the phone.\n" +
                "• Each sub-folder becomes one book. Files that share a name, like \"Course ｜ Lecture 1\" and \"Course ｜ Lecture 2\", " +
                "become one book with a chapter per file. Video files play as audio only.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (syncFolderChosen) {
            Text("Drive folder chosen.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            OutlinedButton(onClick = onPickDrive) { Text("Pick a different Drive folder") }
        } else {
            Button(onClick = onPickDrive) { Text("Pick Google Drive folder") }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            if (syncFolderChosen) "2. Choose where to keep the copies on this phone" else "Or: my books are already on this phone",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            if (syncFolderChosen) "Pick or create a folder on internal storage or an SD card, such as \"Audiobooks\". " +
                "Downloaded books go here. Make sure it has room for your books."
            else "Pick the folder that already holds your audiobooks. It can be on internal storage, an SD card or a USB drive.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (syncFolderChosen) Button(onClick = onPickLocal) { Text("Choose phone folder") }
        else OutlinedButton(onClick = onPickLocal) { Text("Choose phone folder") }
    }
}

@Composable
private fun EmptyState(title: String, body: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.Folder, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAction) { Text(action) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookList(
    books: List<BookEntity>,
    coversDir: File,
    currentBookId: String?,
    onOpen: (BookEntity) -> Unit,
    onPlay: (BookEntity) -> Unit,
    onPlayFromStart: (BookEntity) -> Unit,
    onToggleFavorite: (BookEntity) -> Unit,
) {
    var menuFor by remember { mutableStateOf<String?>(null) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // Favorites first, then in progress (most recent on top), then unstarted, then finished.
    val sorted = remember(books, favoritesOnly, query) {
        val q = query.trim()
        books
            .filter { !favoritesOnly || it.favorite }
            .filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) || it.author?.contains(q, ignoreCase = true) == true }
            .sortedWith(
                compareByDescending<BookEntity> { it.favorite }
                    .thenBy { if (it.finished) 2 else if (it.lastPlayedAt > 0) 0 else 1 }
                    .thenByDescending { it.lastPlayedAt }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            )
    }
    val favoriteCount = books.count { it.favorite }
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "filters") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search titles and authors") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear search") }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !favoritesOnly, onClick = { favoritesOnly = false }, label = { Text("All (${books.size})") })
                    FilterChip(
                        selected = favoritesOnly,
                        onClick = { favoritesOnly = true },
                        label = { Text("Favorites ($favoriteCount)") },
                        leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(18.dp)) },
                    )
                }
                if (favoritesOnly && favoriteCount == 0) {
                    Spacer(Modifier.height(8.dp))
                    Text("No favorites yet. Tap the star on a book to add it.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        items(sorted, key = { it.id }) { book ->
            Box {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = { onOpen(book) }, onLongClick = { menuFor = book.id })
                        .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(book.coverFile?.let { File(coversDir, it) }, 64)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            book.title, style = MaterialTheme.typography.titleMedium, maxLines = 5, overflow = TextOverflow.Ellipsis,
                            color = if (book.id == currentBookId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        book.author?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(6.dp))
                        val fraction = if (book.durationMs > 0) (book.listenedMs.toFloat() / book.durationMs).coerceIn(0f, 1f) else 0f
                        if (book.lastPlayedAt > 0 || book.finished) {
                            LinearProgressIndicator(progress = { if (book.finished) 1f else fraction }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            when {
                                book.finished -> "Finished"
                                book.lastPlayedAt > 0 -> "${(fraction * 100).toInt()}% · ${formatHoursMinutes(book.durationMs - book.listenedMs)} left"
                                else -> formatHoursMinutes(book.durationMs) + if (book.trackCount > 1) " · ${book.trackCount} files" else ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(onClick = { onToggleFavorite(book) }) {
                            Icon(
                                if (book.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                                if (book.favorite) "Remove from favorites" else "Add to favorites",
                                tint = if (book.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onPlay(book) }) {
                            Icon(Icons.Default.PlayCircle, if (book.lastPlayedAt > 0) "Resume" else "Play")
                        }
                    }
                }
                DropdownMenu(expanded = menuFor == book.id, onDismissRequest = { menuFor = null }) {
                    DropdownMenuItem(text = { Text("Details") }, onClick = { menuFor = null; onOpen(book) })
                    DropdownMenuItem(text = { Text("Play from beginning") }, onClick = { menuFor = null; onPlayFromStart(book) })
                    DropdownMenuItem(
                        text = { Text(if (book.favorite) "Remove from favorites" else "Add to favorites") },
                        onClick = { menuFor = null; onToggleFavorite(book) },
                    )
                }
            }
        }
    }
}

@Composable
fun Cover(file: File?, sizeDp: Int) {
    val shape = RoundedCornerShape(8.dp)
    if (file != null) {
        AsyncImage(
            model = file,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(sizeDp.dp).clip(shape),
        )
    } else {
        Box(
            Modifier.size(sizeDp.dp).clip(shape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniPlayer(player: PlayerUi, onOpen: () -> Unit, onToggle: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column {
            if (player.durationMs > 0) {
                LinearProgressIndicator(
                    progress = { (player.positionMs.toFloat() / player.durationMs).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    // Long names scroll sideways so the whole title can be read.
                    Text(player.bookTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.basicMarquee())
                    if (player.chapterTitle != player.bookTitle) {
                        Text(player.chapterTitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, modifier = Modifier.basicMarquee())
                    }
                }
                IconButton(onClick = onToggle) {
                    Icon(if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (player.isPlaying) "Pause" else "Play")
                }
            }
        }
    }
}

@Composable
private fun ImportNameDialog(initial: String, count: Int, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import $count file${if (count == 1) "" else "s"}") },
        text = {
            Column {
                Text(
                    if (count == 1) "The file will be copied into your library."
                    else "The files will be copied into a new folder in your library.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (count > 1) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Book title") }, singleLine = true)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(name.ifBlank { initial }) }) { Text("Import") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
