<div align="center">
  <img src="docs/icon.svg" alt="Emrex app icon" width="96" height="96" />
  <h1>Emrex</h1>
  <p><code>Kotlin</code> · <code>Jetpack Compose</code> · <code>Material 3</code> · <code>LibVLC</code> · <code>Rclone (JNI)</code> · <code>Android 8.0+</code></p>
</div>

**Emrex** is a fast, strictly monochrome omni file explorer for Android—bringing local storage, external SAF volumes, cloud remotes, universal document viewing, dual-engine media playback, and power file tools into one calm, zero-bloat workspace. The name **Emrex** has roots associated with two distinct linguistic traditions: the Old Turkic root *amraq / amran* (expressing affection and devotion) and the Persian **hamrāh (همراه)**, literally meaning **“companion” or “fellow traveler.”**

---

## Screenshot

<table align="center">
  <tr><th align="center">File Explorer</th></tr>
  <tr><td align="center"><img src="docs/screenshots/file_explorer.png" alt="File Explorer" width="240" /></td></tr>
</table>

## A Quiet Space for Every File

Emrex is designed to feel calm, tactile, and instantaneous—built around floating pill headers, a floating monochrome navigation bar, predictive back gestures, and local-first speed with no unnecessary background bloat.

| Space | What Lives Inside |
| :--- | :--- |
| **File Explorer & Search** | Multi-tab directory browsing, Storage Overview, quick categories, bookmarks, **Storage Access (SAF)** SD & USB mounts, **Files Recycle Bin**, background file transfers, `.tar`/`.gz` extraction, AES-GCM `.enc` file encryption, and **SQLite FTS4 in-file content search** across PDF, DOCX, XLSX, PPTX, Markdown, and source code |
| **Universal File Viewer** | Built-in offline viewer powered by the **Gander** document engine and native renderers—opening **PDF, DOCX, XLSX, PPTX, ODT, EPUB, RTF, Markdown, HTML**, syntax-highlighted code & text editing, JSON pretty-printing, CSV tables, **ZIP archive browsing**, **APK package inspection**, **Audio playback**, and paged **Hex inspection** |
| **Omni Media Player** | Lightweight monochrome image & video viewer with pinch-to-zoom, Coil decoding (**GIF, SVG, WebP, HEIC, video frames**), and dual-engine playback combining **AndroidX Media3 ExoPlayer** (HLS/DASH/OkHttp) with automatic and 1-tap **LibVLC 3.7.8** fallback for MKV, AVI, FLV, DTS/AC3 audio, subtitles, speed control, and RTSP/SMB/Rclone streams |
| **Rclone Cloud Remotes** | Native **Rclone (JNI)** engine supporting 40+ cloud & network providers (Google Drive, S3/B2/R2, OneDrive, SFTP, WebDAV, Dropbox), remote file browsing, background sync/copy tasks, `rclone.conf` & `.zip` import/export, and local HTTP/WebDAV **`rclone serve`** for instant cloud media streaming |
| **File Tools Suite** | Dedicated 1-tap **Tools** hub featuring **Disk Tree** squarified treemap storage analysis, **Krokiet** fast-hash (**BLAKE3 / XXH64**) Duplicate, Similar Image/Video, Same Music, Big, Empty, Temporary, Bad Extension, and Broken File scanners, multi-format **File Converter** (PDF, Images, Media, Docs, Data & Archives), and **App Manager** APK backups |

## Crafted With

| Layer | Foundations |
| :--- | :--- |
| **Interface & Design** | Kotlin, Jetpack Compose (`2024.12.01`), Material 3 (strict monochrome light/dark palette), Floating Pill Headers & Bottom Bar, Predictive Back |
| **Document & File Viewing** | `:gander` Universal Document Engine, Android `PdfRenderer`, ZIP/TAR/GZIP, APK Inspector, FTS4 Content Search, Hex Viewer |
| **Media & Playback** | Coil 2.7 (GIF, Video, SVG), AndroidX Media3 1.5.1 (ExoPlayer, HLS, DASH, OkHttp), LibVLC 3.7.8 (JNI) |
| **Cloud & Storage** | Native Rclone (JNI / CMake), OkHttp, Storage Access Framework (SAF), DataStore, WorkManager |

## Folder Structure

```text
Emrex/
├── app/                     # AndroidManifest, Compose resources, launcher icons, Rclone JNI & Gradle config
├── core/                    # Shared monochrome foundations
│   ├── catalog/             # Lightweight MediaItem model for Explorer & Rclone media
│   ├── media/               # Media formatting, PlaybackSourceResolver & SharedLibVlcEngine
│   ├── preferences/         # DataStore theme & app preferences
│   ├── storage/             # OkHttp downloader & AppStorageCleanupManager
│   └── ui/                  # Monochrome Theme.kt, EmreTextField, FastScrollbars & PredictiveBackSupport
├── files/                   # Core omni file explorer engine & UI
│   ├── explorer/            # FilesScreen, FileViewerScreen, QuickMediaViewerScreen, GanderBridge, SAF & FTS4 search
│   ├── rclone/              # Native Rclone (JNI) remotes, provider setup, sync tasks, transfers & serve
│   └── tools/               # FileToolsHubScreen, DiskTree, DuplicateFinder (BLAKE3/XXH64) & FileConverter
├── gander/                  # Universal offline document rendering library module
├── navigation/              # Instant-start EmreApp shell & FloatingNavigationBar
├── search/                  # FuzzySearchMatcher for fast filename & path matching
├── settings/                # Minimal Settings, Storage & Cache, and About screens
├── tests/                   # 13 unit test suites (95 tests) covering Explorer, Rclone, Tools & Playback
├── docs/                    # Stacked-sheets vector icon & screenshots
└── scripts/                 # Native Rclone Android build script
```

## Building & Testing Emrex

Requires **JDK 21**, **Android SDK 37**, **NDK `27.2.12479018`**, and **CMake `3.22.1`**.

```bash
# Build debug APK (arm64-v8a)
./gradlew :app:assembleDebug -PabiFilters=arm64-v8a

# Run all 13 unit test suites (95 tests)
./gradlew :app:testDebugUnitTest
```