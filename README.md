# Emre — Fast File Explorer, Rclone & File Tools

A minimalist, monochrome, high-performance Android file explorer built with Kotlin and Jetpack Compose, focused exclusively on three pillars:

- **File Explorer** (`files/explorer/`): Multi-tab local & SAF (SD/USB) browsing, persistent SQLite search & full-text content search (`eye_file_explorer.db`), fast hardware-accelerated thumbnails, background transfer queue (`FileTransferService`), bookmarks, Recycle Bin, ZIP/TAR/GZIP/AES-256 tools, built-in code/text/Markdown/Hex/APK/ZIP/Audio viewer, Gander universal document viewer (`:gander`), and lightweight image/video previewer (`QuickMediaViewerScreen`).
- **Rclone** (`files/rclone/`): Native bundled `librclone.so` + JNI bridge (`libemre_rclone.so`), cloud remote configuration, remote browsing, sync/copy/move tasks, background transfer service (`RcloneTransferService`), and local HTTP streaming (`RcloneServeManager`).
- **File Tools** (`files/tools/`): Dedicated 1-tap Tools hub with 9 Krokiet-style scanners (Duplicates, Similar Images, Similar Videos, Same Music, Big Files, Empty Files, Temp Files, Bad Extensions, Broken Files), Disk Space Tree analyzer, App Manager (APK backup/inspect), PDF/Image/Media/Document/Data & Archive converters, Recycle Bin, and Storage Access (SAF).

## Architecture

- `files/explorer/` — File Explorer engine, database, search, transfers, viewers, and UI
- `files/rclone/` — Native Rclone bridge, remote manager, tasks, and UI
- `files/tools/` — Disk Tree, Duplicate/Junk Finder, File Converter, and Tools Hub
- `gander/` — Universal document viewer module
- `core/` — Minimal theme (`EmreTheme`), `EmreTextField`, fast scrollbars, predictive back, storage cache cleanup, and formatting utilities
- `navigation/` — Instant-launch root host (`Files`, `Rclone`, `Tools`, `Settings`)
- `settings/` — Monochrome appearance, permissions, storage & cache cleanup, and About
- `tests/files/` — Unit test suites for Explorer, Rclone, and File Tools

## Build & Test

```bash
# Run unit tests (no native Rclone build required)
./gradlew -PbuildRcloneNative=false testDebugUnitTest

# Build Rclone native libs and assemble R8-optimized APK
bash scripts/native/build_rclone_android.sh arm64-v8a
./gradlew -PabiFilters=arm64-v8a -PbuildRcloneNative=true assembleOptimized
```