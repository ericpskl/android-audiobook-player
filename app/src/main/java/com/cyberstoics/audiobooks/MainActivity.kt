package com.cyberstoics.audiobooks

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import com.cyberstoics.audiobooks.ui.AudiobooksTheme
import com.cyberstoics.audiobooks.ui.BookDetailScreen
import com.cyberstoics.audiobooks.ui.LibraryScreen
import com.cyberstoics.audiobooks.ui.MainViewModel
import com.cyberstoics.audiobooks.ui.PlayerScreen
import com.cyberstoics.audiobooks.ui.Screen
import com.cyberstoics.audiobooks.ui.SettingsScreen
import com.cyberstoics.audiobooks.ui.SmbBrowseScreen
import com.cyberstoics.audiobooks.ui.SmbServersScreen

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            AudiobooksTheme {
                Surface {
                    BackHandler(enabled = vm.backStack.size > 1) { vm.back() }
                    when (val screen = vm.backStack.last()) {
                        Screen.Library -> LibraryScreen(vm)
                        Screen.Player -> PlayerScreen(vm)
                        Screen.Settings -> SettingsScreen(vm)
                        Screen.SmbServers -> SmbServersScreen(vm)
                        is Screen.SmbBrowse -> SmbBrowseScreen(vm, screen.serverId, screen.path)
                        is Screen.BookDetail -> BookDetailScreen(vm, screen.bookId)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.resumeIfIdle()
    }
}
