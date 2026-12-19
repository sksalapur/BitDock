<h1 align="center">🎧 BitDock</h1>

<p align="center">
  <strong>Offline USB OTG Digital Audio Player (DAP) Sync, Smart FFmpeg Transcoder &amp; Library Health Manager</strong>
</p>

<p align="center">
  <em>Zero cloud dependencies. Strict SAF storage safety. Automated playlist mirroring, pre-transcode quality upgrades, DAP-compatible encoding, corrupt-file scanning, and safe FAT32 batch renaming straight from your Android phone.</em>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" />
  <img src="https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?logo=jetpackcompose&logoColor=white" />
  <img src="https://img.shields.io/badge/Android-API_26--35-3DDC84?logo=android&logoColor=white" />
  <img src="https://img.shields.io/badge/USB_OTG-Mass_Storage_%2B_SAF-0EA5E9" />
  <img src="https://img.shields.io/badge/FFmpegKit_Audio-6.0.4_%2816KB%29-FF4500" />
  <img src="https://img.shields.io/badge/Hilt_%2B_DataStore-Clean_MVVM-2DD4BF" />
  <img src="https://img.shields.io/badge/Unit_Tests-24_Passing-brightgreen" />
</p>

---

## 🤔 Why BitDock Exists

| Existing Workflow | The Problem |
|-------------------|-------------|
| Manual File Manager Copying | Tedious drag-and-drop, duplicate filenames across `.mp3`/`.flac`, broken alphabetical order on FAT32 DAPs, and no post-write size check. |
| Generic Android Converters | Blindly re-encode `.m4a` to VBR or leave ID3v2.4 / oversized album art that budget DAPs (e.g., Audiocular M61 / MP3-01F) choke on or fail to seek accurately. |
| Naive Duplicate Overwrites | Treat a 128 kbps AAC `.m4a` queued for 320 kbps MP3 transcode as "better" than an existing 256 kbps or 320 kbps MP3 on the SD card. |
| PC-Only Library Tools | Require a laptop and card reader just to fix filenames, delete leftover `.part`/0-byte files, or keep playlists mirrored on the go. |

**BitDock fixes all of this** as a 100% offline Android utility engineered specifically around USB OTG Mass Storage DAPs, strict Storage Access Framework (SAF) permissions, and FAT32 quirks.

---

## ⚡ System Architecture

```text
┌──────────────────────────────────────────────────────────────────────────┐
│                            BitDock Platform                              │
│                                                                          │
│  [USB OTG DAP (Class 8)] ──(Cold Start)──> UsbAttachActivity             │
│           │              ──(In-App Live)─> UsbAttachReceiver             │
│           ▼                                                              │
│  [SAF Content URIs] ──> AndroidSafStorageRepository (@UsbIoDispatcher)   │
│  (Zero raw /storage/ paths • single-threaded sequential USB 2.0 I/O)     │
│                                 │                                        │
│                                 ▼                                        │
│   ┌──────────────────────────────────────────────────────────────────┐   │
│   │  Pure-Kotlin Domain Core                                         │   │
│   │  • FormatTrackNameUseCase   • CompareAudioQualityUseCase         │   │
│   │  • BuildSyncPlanUseCase     • SyncPlaylistsUseCase               │   │
│   │  • ScanCorruptAudioUseCase  • BatchRenameDapUseCase              │   │
│   └─────────────────────────────┬────────────────────────────────────┘   │
│                                 ▼                                        │
│   ┌──────────────────────────────────────────────────────────────────┐   │
│   │  FfmpegAudioEngine (dev.ffmpegkit-maintained:ffmpeg-kit-audio)   │   │
│   │  • ffprobe + MediaMetadataRetriever fallback                     │   │
│   │  • Smart Codec: AAC→MP3 320k CBR | ALAC→FLAC 16/44.1             │   │
│   │  • ID3v2.3 + 300×300 baseline JPEG art + Hi-Res FLAC downsample  │   │
│   │  • Start / Middle / End bounded decode slice health checks       │   │
│   └───────┬──────────────────────────┬───────────────────────┬───────┘   │
│           │                          │                       │           │
│           ▼                          ▼                       ▼           │
│  [SyncForegroundService]    [Material 3 Dark UI]    [Local Persistence]  │
│  WakeLock + Live Progress   4-Tab Compose Scaffold  DataStore Prefs +    │
│  Sync & Corrupt Scan        Dashboard • Renamer •   Atomic JSON Logs     │
│                             Logs • Settings         (sync_logs.json)     │
└──────────────────────────────────────────────────────────────────────────┘
```

---

## ✨ Key Capabilities

### 🔌 Cold-Start USB OTG Detection, Pairing & SAF Mirroring
- **Android 8+ Reliable Attach Trampoline:** A translucent, zero-history `UsbAttachActivity` intercepts `USB_DEVICE_ATTACHED` (USB Mass Storage `class="8"`) even when BitDock is closed, while `UsbAttachReceiver` tracks live in-app attach/detach events and unexpected mid-transfer unplugs.
- **Paired DAP VID/PID Filtering:** Save your player's USB `vendorId` + `productId` so only your paired DAP (e.g., Audiocular M61 / MP3-01F) triggers sync prompts or auto-start — unrelated flash drives are silently ignored.
- **Strict Persistable SAF Access:** Uses `ACTION_OPEN_DOCUMENT_TREE` + `takePersistableUriPermission` with `DocumentFile` / `DocumentsContract`. Zero raw `/storage/` file paths anywhere, and all USB OTG I/O runs sequentially on a single-threaded `@UsbIoDispatcher` so budget USB 2.0 SD card controllers are never choked.
- **Deterministic Playlist Mirroring:** Mirrors `PhoneSource/<playlist>/` → `DAPRoot/<playlist>/` in alphabetical order for clean FAT32 browsing, auto-creates missing folders, avoids SAF double-extension bugs via `application/octet-stream`, and verifies non-zero file size after every write.
- **Foreground Safety & Dry-Run Preview:** Runs inside `SyncForegroundService` (`dataSync`) with partial `WakeLock`, live progress notifications (`Probing`, `Converting`, `Copying`, `Deleting`, `Health Scan`) with Cancel support, free-space validation, and optional **Mirror Deletions** (OFF by default, with explicit preview warnings).

### 🎚️ Smart FFmpeg Audio Engine & DAP Compatibility Sanitizer
- **16 KB Page-Size Aligned Audio Engine:** Built on `dev.ffmpegkit-maintained:ffmpeg-kit-audio:6.0.4` (~19.4 MB audio-only AAR, `com.arthenica.ffmpegkit` API, SDK 35 compatible) with `MediaMetadataRetriever` fallback and clear diagnostic errors if an encoder is missing.
- **Smart Codec Mode (Default):** Auto-detects `.m4a` (plus optional `.opus` / `.ogg` toggles) and probes streams before converting:
  - Lossy **AAC** → strict **MP3 320 kbps CBR** (`libmp3lame`, never VBR) for accurate DAP seeking.
  - Lossless **ALAC** → **FLAC 16-bit / 44.1 kHz** (or **MP3 320 kbps CBR** when *Force MP3 to save space* is enabled).
- **DAP Compatibility Sanitizer (ON by default):** Writes **ID3v2.3** tags (avoiding ID3v2.4), resizes embedded cover art to max **300×300 baseline JPEG** (or strips art completely via toggle), and optionally downsamples **>16-bit / >48 kHz FLAC** to 16-bit / 44.1 kHz.
- **Isolated Transcode Cache & Hygiene:** Transcodes via atomic `.part` files inside `cacheDir/bitdock_transcode`, immediately deletes temp files after verified SAF copy (unless *Keep converted local cache* is selected), and sweeps orphaned `*.part` remnants on every app startup.

### 🧠 True Pre-Transcode Quality Comparison & Track Naming
- **Strict Quality Hierarchy (`CompareAudioQualityUseCase`):**
  1. **Lossless > Lossy** (`FLAC`, `WAV`, `ALAC`, `APE` always outrank `MP3`, `AAC`, `OGG`, `OPUS`, `WMA`).
  2. **Within Lossless:** compares sample rate (Hz) → bit depth (bits) → bitrate (kbps).
  3. **Within Lossy:** evaluates the **pre-transcode source bitrate** with codec-efficiency weighting (`opus` `1.25×`, `aac`/`vorbis` `1.12×`, `mp3` `1.00×`, `wma` `0.90×`) and a configurable minimum gain threshold (default **+32 kbps**). A **128 kbps AAC `.m4a`** pending MP3 320k transcode is judged as 128 kbps AAC and will **never** overwrite an existing 256k/320k MP3.
- **4 Duplicate Policies & Cross-Extension Matching:** Matches normalized base names across extensions by default (e.g., `Song - Artist.mp3` vs `Song - Artist.flac`) with `Replace only if better quality`, `Always skip existing`, `Always overwrite`, and interactive `Ask per conflict` (Keep/Replace chips right in the Dry-Run sheet). Same-name upgrades stage via `<stem>.bitdock_tmp.<ext>` → verify → delete old → rename so SAF never creates `"Song (1).mp3"`.
- **Track Naming Formatter (`FormatTrackNameUseCase`):** Defaults to `{title} - {artist}`, ships 4 presets plus a **Custom Pattern Builder** (`{title}`, `{artist}`, `{album}`, `{track}` zero-padded, `{year}`, `{playlist}`) with live preview, missing-tag fallback rules, sentinel-based separator cleanup, FAT32 illegal-character / reserved-name sanitization, and optional code-point emoji stripping.
- **Source & Cache Retention Policy:** Keep phone downloads untouched (default), delete source only after verified DAP copy, or keep converted local cache for faster re-syncs.

### 🩺 Corrupt File Scanner, Batch Renamer & Persistent Logs
- **DAP Health Scanner (`ScanCorruptAudioUseCase`):** Recursively scans playlist folders inside `SyncForegroundService` for `0-byte` files, suspicious `< 10 KB` audio files, `.part`/`.tmp`/`.bitdock_tmp.` temp remnants, `.crdownload`/`.downloading` incomplete downloads, unreadable headers, and truncated streams via fast 2-second **start / middle / near-end** FFmpeg decode slice probes (`-v error -xerror`). Surfaces either a selectable cleanup sheet (`Select All` / `Delete Selected` + confirmation) or an explicit healthy confirmation dialog.
- **Existing DAP Batch Renamer (`BatchRenameDapUseCase`):** Two-step workflow (*Preview Changes* → *Apply Rename to DAP*) reusing `FormatTrackNameUseCase` with exact-match skips, FAT32 collision detection (`Skip colliding` or `Auto-append (2)`), live progress/cancel, and automatic **two-step case-only renames** (`old` → `<stem>.bitdock_tmp.<ext>` → `new`, with rollback) so FAT32 never rejects or ignores capitalization fixes.
- **Structured Activity Logs (`JsonSyncLogRepository`):** Atomic JSON history (`filesDir/sync_logs.json`, capped at 100 runs / 500 events per run) with `All` / `Upgrades` / `Conversions` / `Errors` filter chips showing timestamped sync runs, `Old → New` quality upgrades, conversions, renames, health scans, cleanups, and errors.

---

## 📂 Project Architecture

```text
BitDock/
├── .github/workflows/
│   └── android-ci.yml         # JDK 17 + Gradle 8.9 CI: unit tests, APK build & upload
├── app/src/main/java/com/bitdock/app/
│   ├── BitDockApplication.kt  # @HiltAndroidApp, dynamic USB receiver, cache hygiene
│   ├── MainActivity.kt        # Edge-to-edge dark Material 3 host & deep-link triggers
│   ├── UsbAttachActivity.kt   # Translucent zero-history cold-start USB_DEVICE_ATTACHED
│   ├── data/
│   │   ├── audio/             # FfmpegAudioEngine (probe, transcode, slice check, cache)
│   │   ├── logs/              # JsonSyncLogRepository (atomic JSON run/event history)
│   │   ├── metadata/          # AndroidMetadataReader (MediaMetadataRetriever + release)
│   │   ├── preferences/       # DataStoreSettingsRepository (all user & pairing prefs)
│   │   ├── storage/           # AndroidSafStorageRepository (strict SAF, sequential I/O)
│   │   └── usb/               # AndroidUsbDeviceRepository (Class 8 detection & perms)
│   ├── di/                    # AppModule (@UsbIoDispatcher + use cases), BindingsModule
│   ├── domain/                # 100% pure Kotlin (zero Android imports)
│   │   ├── audio/             # AudioEngine interface, AudioTranscodePolicy, Passthrough
│   │   ├── model/             # AppSettings, PairedDap, SyncModels, Phase3Models
│   │   ├── repository/        # Repository & SyncController contracts
│   │   └── usecase/           # FormatTrackName, CompareAudioQuality, BuildSyncPlan,
│   │                          # SyncPlaylists, ScanCorruptAudio, BatchRenameDap
│   ├── service/               # SyncForegroundService, UsbAttachReceiver, Notifications
│   └── ui/
│       ├── components/        # BitDockCard, StatusPill, SectionHeader, formatters
│       ├── navigation/        # 4-tab BitDockDestination scaffold
│       ├── screens/           # home/, renamer/, logs/, settings/
│       └── theme/             # Audiophile obsidian/teal Material 3 dark palette
└── app/src/test/java/com/bitdock/app/
    └── domain/                # 5 JUnit 4 suites (24 unit tests, pure-JVM runnable)
```

---

## 🛠️ Tech Stack

| Layer | Technology | Role |
|-------|------------|------|
| **UI & Navigation** | Jetpack Compose + Material 3 + Navigation Compose `2.8.5` | Dark-first 4-tab dashboard, preview sheets, renamer, logs & settings |
| **Architecture & DI** | Clean Architecture + MVVM + Hilt `2.52` + Coroutines `1.9.0` | Pure-Kotlin domain layer, `StateFlow` state, single-threaded `@UsbIoDispatcher` |
| **Storage & Hardware** | Storage Access Framework (`DocumentFile` / `DocumentsContract`) + Android USB Host API | Persistable SD card access & Mass Storage (`class="8"`) VID/PID pairing |
| **Audio Engine** | `dev.ffmpegkit-maintained:ffmpeg-kit-audio:6.0.4` + `MediaMetadataRetriever` | 16 KB aligned probing, strict MP3 320k CBR / FLAC 16/44.1 transcoding & slice checks |
| **Local Persistence** | Jetpack DataStore Preferences `1.1.2` + Atomic JSON Store | Offline-first settings, paired DAP metadata & structured sync history |
| **Build & CI** | AGP `8.7.3`, Gradle `8.9`, Kotlin `2.0.21`, KSP `2.0.21-1.0.28`, GitHub Actions | `minSdk 26` / `targetSdk 35`, `useLegacyPackaging = false` (16 KB alignment) |
| **Verification** | JUnit `4.13.2` (`24` unit tests across 5 suites) | Track formatting, quality hierarchy, smart routing, corrupt scan & batch rename |

---

## 📦 Release & Development History

| Milestone | Highlights |
|-----------|-----------|
| **v0.1** | First debug APK release combining **Phases 1–3**: SAF mirroring, cold-start `UsbAttachActivity` pairing, FFmpegKit Audio `6.0.4` (16 KB) smart transcoding + ID3v2.3/300×300 JPEG sanitizer, pre-transcode quality comparison engine, corrupt-file slice scanner, two-step FAT32 batch renamer, persistent JSON logs, GitHub Actions CI (`@v5`), and 24/24 passing JUnit 4 tests. |
| **Phase 3** | Cold-start `UsbAttachActivity`, migration to `dev.ffmpegkit-maintained:ffmpeg-kit-audio:6.0.4`, codec diagnostics, `@UsbIoDispatcher`, `InputStream` leak fix, startup cache hygiene, `ScanCorruptAudioUseCase`, `BatchRenameDapUseCase`, and CI workflow. |
| **Phase 2** | `FfmpegAudioEngine`, `CompareAudioQualityUseCase`, cross-extension duplicate upgrades, interactive `Ask per conflict` preview, `JsonSyncLogRepository`, and Phase 2 Settings controls. |
| **Phase 1** | Project foundation, manifest/USB filter, persistable SAF mirroring, `FormatTrackNameUseCase`, `SyncForegroundService` + `WakeLock`, `AudioEngine` boundary, and 4-tab Material 3 UI. |

---

## 🚀 Getting Started

### Option 1: Install Pre-Built Debug APK
1. Download the latest `BitDock-v0.1-debug.apk` from [GitHub Releases](https://github.com/sksalapur/BitDock/releases).
2. Install on Android (`minSdk 26` / Android 8.0+). If prompted by Play Protect, select **More details → Install anyway**.
3. Connect your USB Mass Storage DAP (e.g., **Audiocular M61**) via USB OTG, open **Settings → Pair Connected DAP**, then choose your **Phone Source Folder** and **DAP SD Card Root** on the **Dashboard**.

### Option 2: Build & Run Tests from Source

**Prerequisites:** JDK 17 | Android SDK 35 | Gradle 8.9 (or Android Studio Ladybug+)

```bash
git clone https://github.com/sksalapur/BitDock.git
cd BitDock
gradle :app:testDebugUnitTest :app:assembleDebug
```

> **Note on `gradlew`:** The Gradle wrapper JAR is intentionally not committed; CI runs directly via `gradle/actions/setup-gradle@v5` with Gradle `8.9`. Run `gradle wrapper` locally if you prefer `./gradlew`.

---

## 🧪 Manual USB OTG Test Checklist (Audiocular M61)

1. **Cold-start USB attach:** Force-stop BitDock, plug in the M61 in USB Mass Storage mode → confirm `UsbAttachActivity` routes to Settings pairing (unpaired) or sync preview (paired).
2. **Unpaired flash drive:** Plug in a random USB stick → confirm BitDock silently ignores it.
3. **Smart transcode & sanitizer:** Sync an AAC `.m4a` (verify MP3 320 kbps CBR, ID3v2.3, 300×300 JPEG art), an ALAC `.m4a` (verify FLAC 16-bit/44.1 kHz or MP3 320k with *Force MP3* ON), and a 24-bit/96 kHz FLAC.
4. **Duplicate quality guard:** Place a 256 kbps MP3 on the DAP and sync a 128 kbps AAC `.m4a` with the same target name → verify it is skipped; then test `Ask per conflict`.
5. **Health scan:** Drop a 0-byte `.mp3`, a `.part` file, and a healthy `.flac` onto the DAP → confirm the scanner flags both bad files, deletes them after confirmation, logs the cleanup, and reports healthy on re-scan.
6. **Batch renamer:** Test a case-only rename (`song - artist.mp3` → `Song - Artist.mp3`) and a collision under both `Skip colliding` and `Auto-append (2)`.
7. **Abrupt unplug recovery:** Unplug mid-sync or mid-scan → verify clean error notification, Activity Log entry, and automatic cleanup of orphaned `*.part` cache files on next launch.
