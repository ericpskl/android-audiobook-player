package com.cyberstoics.audiobooks.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val SKIP_OPTIONS = listOf(10, 15, 30, 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s = vm.settings
    val libraryUri by s.libraryUri.collectAsState()
    val autoPlay by s.autoPlayOnLaunch.collectAsState()
    val skipBack by s.skipBackSeconds.collectAsState()
    val skipForward by s.skipForwardSeconds.collectAsState()

    val context = androidx.compose.ui.platform.LocalContext.current
    val syncUri by s.syncSourceUri.collectAsState()
    val syncMobile by s.syncOnMobileData.collectAsState()
    val lastSync by s.lastSyncAt.collectAsState()
    val pickSyncFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.library.setSyncFolder(uri)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.library.setLibraryFolder(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Library folder")
            Text(describeTree(libraryUri), style = MaterialTheme.typography.bodyLarge)
            Text(
                "Pick any folder, including one on an SD card or USB drive. Progress is kept when you move the " +
                    "same book folders to a new location and point the app there.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickFolder.launch(libraryUri) }) { Text("Change folder") }
                OutlinedButton(onClick = { vm.library.scanAsync() }, enabled = libraryUri != null) { Text("Rescan") }
            }

            HorizontalDivider()
            Section("Google Drive sync")
            Text(if (syncUri == null) "Off" else describeTree(syncUri), style = MaterialTheme.typography.bodyLarge)
            Text(
                "Books in this cloud folder are copied to the library folder above, then played from the phone. " +
                    "New or changed files are fetched every 6 hours and when you tap Sync now. " +
                    "Books deleted from Drive stay on the phone." +
                    if (lastSync > 0) "\nLast sync: " + android.text.format.DateUtils.getRelativeTimeSpanString(lastSync) else "",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickSyncFolder.launch(syncUri) }) { Text(if (syncUri == null) "Pick Drive folder" else "Change") }
                if (syncUri != null) {
                    OutlinedButton(onClick = { com.cyberstoics.audiobooks.importer.SyncWorker.syncNow(context) }) { Text("Sync now") }
                    OutlinedButton(onClick = { vm.library.setSyncFolder(null) }) { Text("Stop") }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sync on mobile data", style = MaterialTheme.typography.bodyLarge)
                    Text("Off: downloads wait for Wi-Fi.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = syncMobile, onCheckedChange = {
                    s.setSyncOnMobileData(it)
                    com.cyberstoics.audiobooks.importer.SyncWorker.schedule(context)
                })
            }

            HorizontalDivider()
            Section("Playback")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Start playing when the app opens", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "When nothing is loaded, the last book always reopens at its saved spot. " +
                            "With this on, it also starts playing.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = autoPlay, onCheckedChange = s::setAutoPlay)
            }
            Text("Skip back", style = MaterialTheme.typography.bodyLarge)
            ChipRow(SKIP_OPTIONS, skipBack) { s.setSkipBack(it) }
            Text("Skip forward", style = MaterialTheme.typography.bodyLarge)
            ChipRow(SKIP_OPTIONS, skipForward) { s.setSkipForward(it) }
            Text(
                "Skip changes apply to the notification and Android Auto the next time playback starts.",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider()
            Section("Android Auto")
            Text(
                "Plug in or connect to your car and choose Audiobooks from the media apps. " +
                    "Books show under Continue listening and All books. Voice search works with \"play <title> on Audiobooks\".\n\n" +
                    "Because this app is not installed from the Play Store, Android Auto hides it until you turn on " +
                    "\"Unknown sources\": open the Android Auto settings on your phone, tap the Version entry ten times " +
                    "to enable developer mode, then open the menu, choose Developer settings and check Unknown sources.",
                style = MaterialTheme.typography.bodyMedium,
            )

            HorizontalDivider()
            Section("Security")
            Text(
                "Network share passwords are encrypted with a key held in the Android Keystore and are excluded from " +
                    "backups. SMB connections use SMB 2 or 3 with message signing required; SMB 1 is never used. " +
                    "Google Drive files are picked through the system file picker, so this app never sees your Google password or tokens.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ChipRow(options: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text("${o}s") })
        }
    }
}
