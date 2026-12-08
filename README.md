# Audiobooks

A private Android audiobook player with Android Auto support.

## Features

- **Library on any storage.** Pick the library folder with the system folder picker. It can be on internal storage, an SD card or a USB drive, and you can change it in Settings. Each sub-folder is one book (nested `CD1/`, `CD2/` folders are fine); a single `.m4b`/`.mp3` file at the top level is also a book.
- **Per-book position tracking.** Position is saved every 5 seconds, on pause, on seek and on chapter change. Every book keeps its own spot.
- **Auto-resume.** Opening the app reloads the last book at its saved spot and (by default) starts playing. Bluetooth/headset "play" also resumes the last book through Android's media resumption.
- **Android Auto.** Browse "Continue listening" and "All books" with cover art and progress, skip 30 s back/forward, and voice search ("play *title* on Audiobooks").
- **Imports in the background:**
  - **SMB/CIFS** (Windows shares, NAS): browse a share and import a folder as a book. SMB 2/3 only, signing required, SMB 3 encryption required by default.
  - **Google Drive** (and Downloads, OneDrive, Dropbox, etc.): uses the system file picker, so no Google sign-in or API keys are needed in the app.
- **Video files play as audio only.** MP4, M4V, MKV, WebM, MOV, AVI, 3GP, TS and FLV files are treated like audio: the video track is never decoded, so battery use is the same as an audio file. A frame from the video is used as the cover when there is no cover image.
- **Google Drive sync.** Pick a Drive folder; books are copied to the phone over Wi-Fi only (every 6 hours and on demand) and played from the local copy. Deleting from Drive never deletes from the phone.
- **Loose files become chapters.** Files at the top of the library that share a name, such as `Course ｜ Lecture 1 - Intro.webm` and `Course ｜ Lecture 2 - …`, become one book with one chapter per file, in number order, with short chapter titles.
- **Sync button and detailed sync status.** The library has a Sync button. While syncing it shows file X of Y, the file name, per-file and overall progress bars, speed and time left, and when it is waiting for Wi-Fi or has failed.
- **Book details.** Tap a book to see each file's title, file name, duration, size and listening progress. Tap a file to play from it; the round play button on the list resumes directly.
- **Favorites and search.** Star books to pin them at the top. Use the Favorites filter and the search box in large libraries. Favorites also appear as a folder in Android Auto.
- **Bookmarks** with optional notes, from the player screen.
- Playback speed, sleep timer (minutes or end of chapter), chapter list.

## Install

1. Download the APK from the latest successful run under **Actions → Build APK → Artifacts**.
2. Install it on the phone (allow installs from your browser or file manager when asked).
3. **Android Auto:** sideloaded apps are hidden by default. In the Android Auto settings on the phone, tap **Version** ten times to enable developer mode, then open the overflow menu → **Developer settings** → check **Unknown sources**.

## Build locally

Open the project in Android Studio (Ladybug or newer) or run `./gradlew assembleDebug`. JDK 17+.

## Security notes

- SMB passwords are encrypted with AES-256-GCM using a key in the Android Keystore. App data is excluded from cloud backup and device transfer.
- The library folder grant is a scoped Storage Access Framework permission; the app requests no broad storage permission.
- `CoverProvider` is exported so Android Auto can show cover art. It serves only cached cover JPEGs whose names match a SHA-1 pattern and is read-only.
- Release builds are signed with the debug key for convenience. Create your own keystore before distributing the app.
