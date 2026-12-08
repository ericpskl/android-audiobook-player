package com.cyberstoics.audiobooks.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cyberstoics.audiobooks.importer.ImportWorker
import com.cyberstoics.audiobooks.importer.SmbEntry
import com.cyberstoics.audiobooks.importer.SmbServer
import com.cyberstoics.audiobooks.importer.SmbSession
import com.cyberstoics.audiobooks.library.MediaFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmbServersScreen(vm: MainViewModel) {
    val servers by vm.container.smbServers.servers.collectAsState()
    var editing by remember { mutableStateOf<SmbServer?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<SmbServer?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Network shares") },
                navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { adding = true }) { Icon(Icons.Default.Add, "Add share") }
        },
    ) { padding ->
        if (servers.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Add a Windows or NAS share (SMB) to browse it and copy audiobooks to this phone. " +
                        "Your phone must be on the same network.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(servers, key = { it.id }) { s ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { vm.navigate(Screen.SmbBrowse(s.id, s.basePath.trim('/'))) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Lan, null)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name.ifBlank { s.host }, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "\\\\${s.host}\\${s.share}" + if (s.isGuest) " (guest)" else " as ${s.username}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IconButton(onClick = { editing = s }) { Icon(Icons.Default.Edit, "Edit") }
                        IconButton(onClick = { confirmDelete = s }) { Icon(Icons.Default.Delete, "Delete") }
                    }
                }
            }
        }
    }

    if (adding || editing != null) {
        SmbServerDialog(
            initial = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { server, password ->
                vm.container.smbServers.save(server, password)
                adding = false
                editing = null
            },
        )
    }
    confirmDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove ${s.name.ifBlank { s.host }}?") },
            text = { Text("The saved address and password are deleted from this phone. Books already imported stay.") },
            confirmButton = { TextButton(onClick = { vm.container.smbServers.delete(s.id); confirmDelete = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SmbServerDialog(initial: SmbServer?, onDismiss: () -> Unit, onSave: (SmbServer, String?) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var share by remember { mutableStateOf(initial?.share ?: "") }
    var basePath by remember { mutableStateOf(initial?.basePath ?: "") }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var domain by remember { mutableStateOf(initial?.domain ?: "") }
    var password by remember { mutableStateOf("") }
    var encrypt by remember { mutableStateOf(initial?.requireEncryption ?: true) }
    val hasStoredPassword = initial?.encryptedPassword?.isNotEmpty() == true

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add network share" else "Edit network share") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true)
                OutlinedTextField(
                    host, { host = it }, label = { Text("Server name or IP") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(share, { share = it }, label = { Text("Share name") }, singleLine = true)
                OutlinedTextField(basePath, { basePath = it }, label = { Text("Start folder (optional)") }, singleLine = true)
                OutlinedTextField(username, { username = it }, label = { Text("Username (blank for guest)") }, singleLine = true)
                OutlinedTextField(
                    password, { password = it },
                    label = { Text(if (hasStoredPassword) "Password (leave blank to keep)" else "Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                OutlinedTextField(domain, { domain = it }, label = { Text("Domain or workgroup (optional)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Require SMB 3 encryption", style = MaterialTheme.typography.bodyLarge)
                        Text("Turn off only for older servers that speak SMB 2.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = encrypt, onCheckedChange = { encrypt = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = host.isNotBlank() && share.isNotBlank(),
                onClick = {
                    val server = (initial ?: SmbServer(name = "", host = "", share = "")).copy(
                        name = name.trim(), host = host.trim(), share = share.trim().trim('\\', '/'),
                        basePath = basePath.trim().replace('\\', '/').trim('/'),
                        username = username.trim(), domain = domain.trim(), requireEncryption = encrypt,
                    )
                    // null keeps the stored password; "" clears it (guest); otherwise replace.
                    val newPassword = when {
                        username.isBlank() -> ""
                        password.isEmpty() && hasStoredPassword -> null
                        else -> password
                    }
                    onSave(server, newPassword)
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private sealed interface Listing {
    data object Loading : Listing
    data class Loaded(val entries: List<SmbEntry>) : Listing
    data class Failed(val message: String) : Listing
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmbBrowseScreen(vm: MainViewModel, serverId: String, path: String) {
    val context = LocalContext.current
    val store = vm.container.smbServers
    val server = remember(serverId) { store.get(serverId) }
    var listing by remember(serverId, path) { mutableStateOf<Listing>(Listing.Loading) }
    var reload by remember { mutableStateOf(0) }
    var confirm by remember { mutableStateOf<SmbEntry?>(null) }
    var queuedMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(serverId, path, reload) {
        listing = Listing.Loading
        listing = if (server == null) Listing.Failed("Share not found") else withContext(Dispatchers.IO) {
            try {
                SmbSession.open(server, store.password(server)).use { smb ->
                    val entries = smb.list(path)
                        .filter { it.isDirectory || MediaFiles.isPlayable(it.name, null) }
                        .sortedWith(compareBy<SmbEntry> { !it.isDirectory }.thenComparator { a, b ->
                            com.cyberstoics.audiobooks.library.NaturalOrder.compare(a.name, b.name)
                        })
                    Listing.Loaded(entries)
                }
            } catch (e: Exception) {
                Listing.Failed(friendlySmbError(e))
            }
        }
    }

    val title = if (path.isEmpty()) server?.share ?: "Share" else path.substringAfterLast('/')
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (path.isNotEmpty()) {
                        IconButton(onClick = { confirm = SmbEntry(title, path, true, 0) }) {
                            Icon(Icons.Default.Download, "Import this folder as a book")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            queuedMessage?.let {
                Text(
                    it, Modifier.fillMaxWidth().padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                )
            }
            when (val l = listing) {
                Listing.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is Listing.Failed -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Could not open the share", style = MaterialTheme.typography.titleMedium)
                    Text(l.message, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { reload++ }) { Text("Try again") }
                }
                is Listing.Loaded -> if (l.entries.isEmpty()) {
                    Text("No folders, audio or video files here.", Modifier.padding(24.dp))
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(l.entries, key = { it.path }) { e ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        if (e.isDirectory) vm.navigate(Screen.SmbBrowse(serverId, e.path)) else confirm = e
                                    }
                                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    when {
                                        e.isDirectory -> Icons.Default.Folder
                                        MediaFiles.isVideo(e.name, null) -> Icons.Default.VideoFile
                                        else -> Icons.Default.AudioFile
                                    },
                                    null,
                                )
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (!e.isDirectory) Text(formatSize(e.size), style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = { confirm = e }) { Icon(Icons.Default.Download, "Import") }
                            }
                        }
                    }
                }
            }
        }
    }

    confirm?.let { e ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Import ${e.name}?") },
            text = {
                Text(
                    if (e.isDirectory) "Copies the audio files and cover art in this folder into your library as one book. " +
                        "It runs in the background; you can keep using the app."
                    else "Copies this file into your library as a single-file book."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ImportWorker.enqueueSmb(context, serverId, e.path, e.isDirectory, e.name)
                    queuedMessage = "Import of ${e.name} started. Progress shows in the library and notifications."
                    confirm = null
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%.0f KB".format(bytes / 1024.0)
}

private fun friendlySmbError(e: Exception): String {
    val msg = e.message.orEmpty()
    return when {
        "STATUS_LOGON_FAILURE" in msg -> "The username or password was not accepted."
        "STATUS_ACCESS_DENIED" in msg -> "Access denied. Check the account's permissions on this share or folder."
        "STATUS_BAD_NETWORK_NAME" in msg -> "The share name was not found on the server."
        "STATUS_OBJECT_NAME_NOT_FOUND" in msg || "STATUS_OBJECT_PATH_NOT_FOUND" in msg -> "That folder no longer exists."
        "encrypt" in msg.lowercase() -> "The server does not support SMB 3 encryption. Edit the share and turn off \"Require SMB 3 encryption\" if you trust this network."
        e is java.net.UnknownHostException -> "Could not find that server name. Try its IP address."
        e is java.net.ConnectException || e is java.net.SocketTimeoutException ->
            "Could not reach the server on port 445. Check that the phone is on the same network."
        else -> msg.ifBlank { e.javaClass.simpleName }
    }
}
