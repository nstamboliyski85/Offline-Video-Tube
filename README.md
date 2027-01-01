# Offline Video Tube

**Offline Video Tube** (`v1.3`, `versionCode 4`) is an Android offline video and audio player, resilient stream cacher, MP3 converter/trimmer, ringtone studio, and playlist organizer built with **Kotlin**, **Jetpack Compose**, and **Material Design 3**.

Search and watch videos online across **All YouTube** or **YouTube Audio** (including optional WebView sign-in for session-gated content and automatic YouTube Music fallback proposals), paste or share links from other apps, batch-cache streams with automatic failover, convert videos to MP3 with ID3 tags, trim audio in the **MP3 Cutter Studio**, monitor space with a dual-ring **Storage Gauge & Breakdown Dashboard**, organize media across folders and multi-playlist collections, back up & relink permanent offline files without duplicates, update directly from GitHub Releases or local APKs, play offline videos in **Picture-in-Picture (PiP)** with touch gestures, and inspect detailed **Download & App Error Diagnostics**.

> **Detailed Walkthroughs:** You can also browse the standalone **[User Usage Manual](docs/USER_MANUAL.md)** with screenshots of each major screen.

> **Important Notice:** This app is **99% AI-generated**. It has been tested **only on a Huawei nova 9 running Android 12** — behavior, permissions, background playback, and compatibility on other devices or Android versions have not been verified.

---

## Table of Contents

1. [Screenshots](#screenshots)
2. [User Manual](#user-manual)
   - [Navigation & Top Bar](#navigation--top-bar)
   - [Watch Tab — Search, Sign-In & Batch Cache](#1-watch-tab--search-sign-in--batch-cache)
   - [Playlists Tab — Mixes, Folders & Reordering](#2-playlists-tab--mixes-folders--reordering)
   - [Library Tab — Offline Media & Folder Recovery](#3-library-tab--offline-media--folder-recovery)
   - [Cutter Tab — MP3 Cutter Studio & Ringtone Export](#4-cutter-tab--mp3-cutter-studio--ringtone-export)
   - [Cached Tab — Downloads & Storage Dashboard](#5-cached-tab--downloads--storage-dashboard)
   - [Offline Player — Gestures, PiP, Visualizers, EQ & Queue](#6-offline-player--gestures-pip-visualizers-eq--queue)
   - [Settings, Backup/Restore & In-App Updates](#7-settings-backuprestore--in-app-updates)
   - [Diagnostics & App Error Logs](#8-diagnostics--app-error-logs)
3. [Technologies Used](#technologies-used)
4. [How Things Work](#how-things-work)
   - [Architecture & Package Structure](#architecture--package-structure)
   - [Multi-Stage Stream Resolution Pipeline](#multi-stage-stream-resolution-pipeline)
   - [Resilient Chunked Downloader & CDN Failover](#resilient-chunked-downloader--cdn-failover)
   - [Smart Storage Policy & Caching Model](#smart-storage-policy--caching-model)
   - [Audio Extraction, LAME Encoding & MP3 Cutter Pipeline](#audio-extraction-lame-encoding--mp3-cutter-pipeline)
   - [Playback Service, Equalizer & Visualizers](#playback-service-equalizer--visualizers)
   - [Persistence & Backup Rules](#persistence--backup-rules)
   - [Persistent Error & Crash Logger](#persistent-error--crash-logger)
5. [Build, Test & Permissions](#build-test--permissions)
6. [Troubleshooting & Known Limitations](#troubleshooting--known-limitations)

---

## Screenshots

| Watch, Search & Recent Clips | Open Clip from Any URL | Storage Gauge & Breakdown |
| :---: | :---: | :---: |
| <img src="docs/screenshots/watch_search.jpg" width="230" alt="Watch screen with search suggestions and active clip" /> | <img src="docs/screenshots/external_url.jpg" width="230" alt="Open Clip from Any URL bottom sheet" /> | <img src="docs/screenshots/storage_dashboard.jpg" width="230" alt="Storage Gauge and Breakdown Dashboard in Cached tab" /> |

| Audio Mode & Visualizer | Playlists & Offline Library | MP3 Cutter Studio | Settings — Storage & Smart Policy |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/audio_player.jpg" width="200" alt="Full-screen audio player with animated visualizer" /> | <img src="docs/screenshots/playlists_library.jpg" width="200" alt="Playlists screen with offline videos and audio tracks" /> | <img src="docs/screenshots/mp3_cutter.jpg" width="200" alt="MP3 Cutter Studio with waveform trimmer and ID3 tags" /> | <img src="docs/screenshots/settings_storage.jpg" width="200" alt="Settings sheet Storage and Cache tab with Smart Storage Policy" /> |

---

## User Manual

### Navigation & Top Bar

The app uses a **5-tab NavigationBar** on phones (automatically switching to a **NavigationRail** on wider/tablet screens):

- **Watch** — Search online videos, open/share URLs, watch in the embedded player, and start single or batch cache jobs.
- **Playlists** — Organize mixes into folders, create custom playlists, reorder tracks, and launch offline video/audio playback.
- **Library** — Browse downloaded offline videos and extracted MP3 files, scan device folders to recover media, and manage playlists.
- **Cutter** — Trim downloaded clips or imported audio on an interactive waveform, edit ID3 tags, and save ringtones/alarms.
- **Cached** — Track active/completed cache jobs, pin streams, export offline copies, and inspect the **Storage Dashboard**.

**Top App Bar actions:**

- **Info (`i` with alert badge)** — Opens **Cache & Download Diagnostics** (`Downloads` and `App Errors` tabs).
- **Link (`Paste Clip URL`)** — Opens the **Open Clip from Any URL** sheet to inspect, watch, cache, or download external links.
- **Theme Toggle** — Cycles between **System**, **Dark**, and **Light** modes quickly (more themes live in **Settings → Appearance**).
- **Settings (Gear)** — Opens the 5-tab Settings sheet (**Appearance**, **Audio & Play**, **Storage & Cache**, **Backup & Restore**, **Updates**).

---

### 1. Watch Tab — Search, Sign-In & Batch Cache

- **Search & Source Filters:** Tap the search field to view **Latest searches** or type keywords to search. Use the **All YouTube** and **YouTube Audio** filter chips right below the search bar to prioritize full video results or audio-focused YouTube Music tracks. Results display **10 videos per page** with **Previous / Next** and numbered page controls at **both the top and bottom** of the list. Tap **Clear** to return to your recent/cached feed, or switch between **All** and **Watched** filters.
- **YouTube Music Fallback Proposals:** If a YouTube clip is unavailable or caching fails, the app searches for and proposes a matching **YouTube Music** audio alternative so you can still listen or cache it.
- **Duplicate Download Confirmation:** Before re-downloading a clip that already matches an existing offline video or audio file (by ID, canonical YouTube ID, or normalized title), the app asks for confirmation with **Open Existing**, **Cancel**, and **Download Anyway**.
- **Account Sign-In (optional):** Tap **Account Sign-In** in the quick-action bar to open the WebView sign-in dialog. Once it reports an active session, tap **Done**. Sign-in cookies are stored locally in WebView (excluded from cloud backup) and help unlock account-gated or age-restricted streams. Tap **Signed In → Sign Out** to clear them.
- **Paste or Share External URLs:** Tap the top-bar **Link** button or use Android's **Share → Offline Video Tube** (`ACTION_SEND` `text/plain`) from any browser or app. Inspect the URL, then pick **Watch**, **Cache** (temporary stream cache), or **Download** (caches and exports to offline storage).
- **Batch Caching:** Tap **Batch Cache**, select multiple clips (or **All**), optionally enable **Auto-save MP4** and/or **Auto-extract Audio**, then tap **Cache & Save Offline**. Up to **3 clips** download in parallel.
- **Smart Ear *(currently hidden)*:** Source code for microphone-based AI audio, humming, lyric, and voice-search identification (powered by Firebase AI Logic) is kept in the repository for future use, but its search bar button is currently removed from the UI.

---

### 2. Playlists Tab — Mixes, Folders & Reordering

- **Create Playlists & Folders:** Tap **+ New Playlist** to build custom collections. A single clip can belong to **multiple playlists** at once while preventing duplicate entries inside the same playlist.
- **Reorder Tracks:** Tap a track's **`#X` index badge** or reorder control to move it directly to position `1..N`, **Top (#1)**, or **Bottom (#N)**.
- **Launch Playback:** Play an entire playlist with **Play Videos** or **Play Audio**.

---

### 3. Library Tab — Offline Media & Folder Recovery

- **Filter, Source Tags & Inspect:** Filter saved media by **All**, **Videos**, **Audio**, or **Playlists**. Cards display origin tag badges (**`YOUTUBE`**, **`YT MUSIC`**, **`RESTORED`**, **`MP3 CUT`**, **`DEVICE`**) and exported MediaStore files include artist and source platform tags. View exact `Saved:` device locations, export/share MP4 or MP3 copies, extract MP3s from saved videos, or send a file straight to **MP3 Cutter**.
- **Import & Folder Recovery Scan:** Use the horizontal **Import** and **Scan Folders** buttons at the top of **Library** (or **Pick Folder** in **Settings → Storage & Cache**) to import media files or scan `OfflineVideoTube` directories (`Movies`, `Music`, `mp3Cut`, `Downloads`, or a custom SAF folder). Discovered files are relinked by ID, canonical YouTube ID, or normalized title (stripping embedded `__<id>` backup suffixes) while preserving clean titles and thumbnails.

---

### 4. Cutter Tab — MP3 Cutter Studio & Ringtone Export

1. Pick an offline clip via **Choose Clip / MP3**—use the live **search bar** and format filter chips (**All**, **MP3 Ready**, **Needs Convert**) to find tracks quickly—or tap **Import** to load a local audio file via the system picker (videos without an MP3 track are converted to MP3 first).
2. Adjust the waveform **RangeSlider** handles or fine-tune with **-1s / +1s** nudge buttons. Use **Play Selection** to preview and toggle **Fade In (2s)** / **Fade Out (2s)**.
3. Edit **ID3v2.3 & ID3v1 tags** (**Track Title**, **Artist**, **Album**). You can either save tags directly to the loaded MP3 or set a custom **Cut File Title**.
4. Choose a destination (**`Music/OfflineVideoTube/mp3Cut`** default, **`Downloads/OfflineVideoTube/mp3Cut`**, **`Ringtones`**, **`Alarms`**, **`App Storage`**, or a custom folder) and tap **Cut & Save MP3**. The original source file is never overwritten.
5. For **Ringtones** and **Alarms**, tap **Sound Settings** afterwards to assign the tone in Android settings.

---

### 5. Cached Tab — Downloads & Storage Dashboard

- **Clips & Progress sub-tab:** Monitor active downloads, cancel or **Repeat Download** on incomplete files, pin important streams to protect them from auto-cleanup, export to permanent storage, or extract MP3 audio.
- **Storage Dashboard sub-tab:**
  - **Dual-Ring 240° Storage Gauge:** Outer ring splits **Offline Videos**, **Offline Audio**, and **Stream Cache**; inner ring shows your **Cache Cap %**.
  - **Device Internal Storage Bar:** Compares **Offline Video Tube**, **Other apps**, and **Available free space** via `StatFs`.
  - **Quick Cleanup:** View exact counts/sizes and run **Clean Saved Clips from Cache** or **Clear Cache**.
  - **Smart Storage Policy Status:** Shows whether automatic cleanup is active (details in [Smart Storage Policy & Caching Model](#smart-storage-policy--caching-model)).
  - **Largest Stored Files:** Lists your biggest videos, audio tracks, and cached streams with one-tap jump actions.

---

### 6. Offline Player — Gestures, PiP, Visualizers, EQ & Queue

- **Picture-in-Picture (PiP):** Tap the **PiP** button in the offline video player—or press Home while a video is playing—to float the video in a `16:9` PiP window (Android 8.0+).
- **Full-Screen Touch Gestures:**
  - **Double-tap left / right:** Seek **-10s / +10s**.
  - **Horizontal swipe:** Scrub smoothly through timestamps.
  - **Vertical swipe (left edge):** Adjust screen brightness.
  - **Vertical swipe (right edge):** Adjust media volume.
- **Queue & Playback Controls:** Use **Shuffle**, **Repeat**, playback speed controls, **Play Next / Add to Queue**, and drag/reorder items inside **Queue**. Use **Stop** on the mini-player or full player to halt playback and clear the active session.
- **Multi-Playlist Picker:** Tap **Add to Playlist** during playback to view existing memberships and add the track to additional playlists or create a new one.
- **Suggested Clips:** Scroll down in the offline player to browse **Related Clips** / **Same Artist** suggestions (5 per page) with **Watch**, **Cache**, and **Download** actions.
- **Audio Mode & Visualizers:** Switch between **Audio** and **Video** modes seamlessly (offering one-tap MP3 extraction if needed). Choose between **Vinyl Video**, **Vinyl Pulse**, and **Aurora Waves** visualizers, **5 Vinyl Turntable Themes** (*Classic Obsidian*, *Retro Gold*, *Cyberpunk Neon*, *Ruby Cherry*, *Pastel Aurora*), and **Animated / Paused / Off** FX modes.
- **5-Band Equalizer & Sleep Timer:** Open the **Equalizer** (5 bands, presets, **Bass Boost**, **Virtualizer**, **Loudness Normalization**) or **Sleep Timer** (with fade-out) directly from the player.

---

### 7. Settings, Backup/Restore & In-App Updates

Tap the top-right **Settings** gear to open five tabs:

1. **Appearance:** Choose from **18 themes** (*System*, *Dark*, *Light*, *Cyberpunk*, *Aurora*, *Synthwave*, *Nebula*, *Tropical*, *Emerald*, *Jungle*, *Sunset*, *Lava Gold*, *Midnight*, *Candy Pop*, *Lagoon*, *Citrus*, *Sakura*, *Prism*), visualizer style, vinyl turntable theme, and FX animation mode.
2. **Audio & Play:** MP3 bitrate (**128 / 192 / 320 kbps**), **Auto-extract Audio on Download**, **Crossfade** (`Off`, `2s`, `4s`, `6s`), **Loudness Normalization**, **Keep Screen Awake**, **Background Playback**, **Equalizer**, and **Sleep Timer**.
3. **Storage & Cache:**
   - **Download Storage Destination:** Choose `App Offline Storage`, `Device Movies & Music`, `Device Downloads`, or `Custom Folder / Location`, plus **Ask Storage Path Before Download**.
   - **Default Custom Folder:** Tap **Choose Folder** / **Change Folder** to persist any folder via Android's system folder picker (SAF), or **Clear** to reset. When a default custom folder is set and **Custom Folder / Location** is active, both batch downloads and clips saved from cache copy automatically into `videos/` and `audio/` subfolders (if unset, a one-off file picker opens instead).
   - **Cache Controls:** **Maximum Cache Limit** (`2–20 GB`), **Auto-Cleanup Unpinned Streams** (`Off`, `7`, `14`, `30 Days`), **Remove from Cache After Saving**, **Smart Storage Policy**, and **Pick Folder** for recovery scans.
4. **Backup & Restore:**
   - **Save Backup File** exports a `.json` file with settings, equalizer presets, search history, sign-in profile metadata, **clip URLs, folders, and playlist memberships**.
   - **Save Backup with Media (Folder)** copies downloaded offline videos and MP3s into permanent SAF storage alongside the backup manifest so restoring can reuse local files without re-downloading.
   - **Load Backup File** scans accessible permanent folders to relink surviving media first (matching by ID, canonical YouTube ID, and normalized title while stripping backup `__<id>` suffixes), marks restored clips as already downloaded to avoid duplicates, and lets you batch re-download only missing items while keeping playlist and folder assignments intact.
5. **Updates:**
   - **GitHub Releases:** Enter your repository (`owner/repo`), check for newer releases, download the APK with optional **SHA-256 checksum verification**, and launch Android's package installer—or open the release page in a browser.
   - **Internal Storage APKs:** Scan accessible APK files or pick an `.apk` directly via the system file picker; the app verifies package name, version, and signing-key compatibility before launching the installer (no `REQUEST_INSTALL_PACKAGES` permission needed).

---

### 8. Diagnostics & App Error Logs

Tap the **Info (`i`)** button in the top bar (badged when failures or errors exist) to open **Cache & Download Diagnostics**:

- **Downloads tab:** Keeps the latest **40** cache/download diagnostic traces, including resolved source client, stream URL metadata, HTTP status/protocol/range headers, alternate hosts tried, and failover history.
- **App Errors tab:** Displays up to **50** persisted error and crash reports (categories: *Crash*, *Playback*, *Download*, *Muxing*, *Audio Export*, *Storage*, *Backup*, *General*) with expandable context details and stack traces.
- **Copy & Share:** Copy an individual entry or tap **Copy All** to include the device environment header (app version, device model, Android API level, active network type).
- **Clear:** Clear either tab independently.

---

## Technologies Used

Exact versions configured in `gradle/libs.versions.toml` and `app/build.gradle.kts`:

| Area | Technology / Library | Version |
| :--- | :--- | :--- |
| **Language & Build** | Kotlin / Android Gradle Plugin (AGP) / KSP | `2.4.21` / `9.1.1` / `2.3.12` |
| **Target SDKs** | `minSdk` 24 · `compileSdk` 36 (minor 1) · `targetSdk` 36 | Java 11 target |
| **UI Framework** | Jetpack Compose BOM (`ui`, `ui-graphics`, `material3`, `material-icons-extended`) | `2024.09.00` |
| **Navigation** | AndroidX Navigation Compose (type-safe `@Serializable` routes) | `2.8.9` |
| **Activity & Lifecycle** | `activity-compose` / `lifecycle-runtime-compose` / `viewmodel-compose` | `1.10.1` / `2.8.7` |
| **Media & Playback** | AndroidX Media3 (`exoplayer`, `exoplayer-hls`, `ui`, `common`, `session`) | `1.11.1` |
| **MP3 Encoding** | `io.github.raphimc:jump3r` (Java LAME MP3 encoder) + Android `MediaExtractor` / `MediaCodec` / `MediaMuxer` | `1.0.6` |
| **Audio Effects** | Android `Equalizer`, `BassBoost`, `Virtualizer`, `LoudnessEnhancer` | Platform SDK |
| **Local Database** | AndroidX Room (`room-runtime`, `room-ktx`, `room-compiler` via KSP) | `2.7.0` |
| **Preferences** | AndroidX DataStore Preferences | `1.1.7` |
| **Networking** | OkHttp + Android `WebView` / `CookieManager` | `4.10.0` |
| **Concurrency** | Kotlin Coroutines (`core`, `android`) & `StateFlow` / `Flow` | `1.10.2` |
| **Serialization** | `kotlinx.serialization-json` | `1.8.0` |
| **Images** | Coil Compose | `2.7.0` |
| **Background Scheduling** | AndroidX WorkManager (`work-runtime-ktx`) | `2.10.1` |
| **Firebase AI Logic *(Smart Ear, currently hidden)*** | Firebase BoM (`firebase-ai`, `firebase-appcheck-recaptcha`, `firebase-appcheck-debug`) | `35.1.0` |
| **Core & Sharing** | AndroidX Core KTX, `FileProvider`, Storage Access Framework (SAF), `MediaStore`, PiP | `1.18.0` |
| **Testing** | JUnit 4 (`4.13.2`), Robolectric (`4.16.1`), Coroutines Test (`1.10.2`), Compose UI Test, AndroidX Test Core/JUnit | See TOML |

> **Note:** Several optional dependencies (Firestore, Firebase Auth, Retrofit, Moshi, CameraX, Location, Media3 Transformer) remain commented out in `app/build.gradle.kts` and are not bundled into the APK.

---

## How Things Work

### Architecture & Package Structure

The app follows an **MVVM** architecture with unidirectional state flows (`StateFlow` + `collectAsStateWithLifecycle`) and zero heavy DI frameworks (simple constructor injection via `MainViewModel`).

```text
app/src/main/java/com/example/
├── MainActivity.kt              # Edge-to-edge host, Navigation Compose / Rail, PiP, ACTION_SEND, AppErrorLogger.init
├── data/
│   ├── model/
│   │   └── MediaModels.kt       # Room entities (MediaItem, Folder, Playlist, cross-refs) & feed models
│   ├── local/
│   │   ├── AppDatabase.kt       # Room DB v4 (offline_youtube.db) with migrations 1→2→3→4
│   │   ├── MediaDao.kt          # Queries, joins, playlist/folder mutations
│   │   ├── Converters.kt        # Room TypeConverters
│   │   ├── MediaRepository.kt   # Data access facade & backup/restore coordination
│   │   ├── RestoredContainerMatcher.kt # Relinks restored backups to discovered files
│   │   └── UserPreferencesRepository.kt # DataStore prefs (theme, storage, audio, EQ, history)
│   ├── remote/
│   │   ├── YouTubeFeedService.kt        # Search, InnerTube rotation (11 clients), stream probing, public mirrors
│   │   ├── WebViewStreamExtractor.kt    # WebView capture, UmpDemuxer, UI asset URL guard
│   │   ├── BackgroundWebCaptureEngine.kt# Silent offscreen WebView capture fallback
│   │   └── JsCipherEngine.kt            # Evaluates player JS signature & `n`-parameter transforms
│   └── media/
│       ├── BatchCacheManager.kt         # Parallel queue (max 3), chunked range downloader, CDN failover, muxing
│       ├── AppCache.kt                  # Media3 SimpleCache, StatFs telemetry, Smart Storage Policy
│       ├── AppErrorLogger.kt            # Ring-buffer JSON error/crash logger + global UncaughtExceptionHandler
│       ├── CacheDiagnostics.kt          # Structured download trace model & formatting
│       ├── MediaMuxerHelper.kt          # Combines separate adaptive video + audio tracks
│       ├── AudioExtractor.kt            # Demux/decode video → MP3 via Mp3LameEncoder
│       ├── Mp3LameEncoder.kt            # jump3r LAME wrapper (128 / 192 / 320 kbps)
│       ├── Mp3CutterEngine.kt           # Waveform trim, 2s fade-in/fade-out, non-destructive export
│       ├── Mp3Id3TagHelper.kt           # Read/write ID3v2.3 & ID3v1 tags
│       ├── MediaExportHelper.kt         # MediaStore / SAF export, Ringtones/Alarms, folder recovery scan
│       ├── OfflinePlaybackController.kt # MediaController bridge, queue, shuffle/repeat, sleep timer, crossfade
│       ├── PlaybackService.kt           # Media3 MediaSessionService foreground playback service
│       ├── AppEqualizerManager.kt       # 5-band Equalizer, presets, BassBoost, Virtualizer, LoudnessEnhancer
│       ├── AppUpdateManager.kt          # GitHub Releases updater, SHA-256 verification, local APK inspector
│       ├── AppCheckInit.kt              # Firebase App Check setup (debug token & release reCAPTCHA)
│       ├── SmartHearAudioRecorder.kt    # Compact AAC/M4A MediaRecorder wrapper (Smart Ear, button hidden)
│       └── SmartHearRepository.kt       # Gemini AI audio/voice/lyric recognition via Firebase AI Logic (button hidden)
└── ui/
    ├── MainViewModel.kt         # Central state orchestrator for all tabs, player, jobs, and dialogs
    ├── screens/                 # WatchScreen, PlaylistsScreen, LibraryScreen, Mp3CutterScreen, CachedScreen
    ├── components/              # WatchPlayerCard, PlayerOverlays, AudioVisualizer, StorageDashboard, DialogsAndSheets, SmartHearSheet
    ├── theme/                   # Color.kt, Theme.kt (18 themes), Type.kt
    └── util/                    # FormatUtils.kt
```

### High-Level Download & Resolution Flow

```text
User taps Watch / Cache / Download (or Share Intent / Paste URL)
        │
        ▼
┌───────────────────────────────────────────────────────────┐
│ BatchCacheManager.resolvePlayableStream (serialized gate) │
├───────────────────────────────────────────────────────────┤
│ 1. Registered / WebView capture snapshot (validates media │
│    & rejects non-media UI assets like failure.mp3)        │
│ 2. Silent BackgroundWebCaptureEngine fallback (if needed) │
│ 3. YouTubeFeedService InnerTube multi-client rotation     │
│    (11 clients: WEB, WEB_SAFARI, MWEB, TVHTML5,           │
│    WEB_EMBEDDED_PLAYER, ANDROID_VR, ANDROID,              │
│    ANDROID_MUSIC, ANDROID_TESTSUITE,                      │
│    TVHTML5_SIMPLY_EMBEDDED_PLAYER, IOS)                   │
│    + JsCipherEngine (`sig` & `n` deciphering, 8s timeout) │
│    + Deferred mobile adaptive deep-offset probe           │
│      (checks 2.2 MB, 4.5 MB, 10.6 MB w/ real 1 KB read)   │
│ 4. Automatic Public Mirror proxy fallback                 │
│    (Invidious, Piped, Cobalt instances discovered live)   │
└───────────────────────────────┬───────────────────────────┘
                                ▼
┌───────────────────────────────────────────────────────────┐
│ Chunked Downloader & Failover (up to 3 clips in parallel) │
├───────────────────────────────────────────────────────────┤
│ • Alternating `query-range` vs `header-range` requests    │
│ • Keep-alive / HTTP/2 & `Cache-Control: no-cache` retries │
│ • Adaptive chunk shrinking: 2 MB → 1 MB → 512 → 256 →     │
│   128 → 64 KB                                             │
│ • CDN host failover: validated `fallback_host`            │
│   (`*.googlevideo.com`) + sibling `rr1`–`rr5` hosts       │
│   using a fast 4s connect / 20s read alt-host client      │
│ • UmpDemuxer for Google UMP-framed payloads               │
│ • MediaMuxerHelper merges adaptive video + audio → MP4    │
└───────────────────────────────┬───────────────────────────┘
                                ▼
    ExoPlayer SimpleCache  ──(optional)──►  Offline Export (Movies/Music/Downloads/App Storage)
                                                    │
                                        (optional)  ▼
                                            AudioExtractor → Mp3LameEncoder → ID3 tags
```

---

### Multi-Stage Stream Resolution Pipeline

1. **Capture-first & Non-Media Filtering:** Reuses valid captured WebView URLs while filtering out YouTube static UI audio assets (`isNonMediaUiAssetUrl` blocks paths such as `/s/search/audio/failure.mp3`, `/s/player/`, `/youtubei/`, and `/pagead/`).
2. **Background Web Capture (`BackgroundWebCaptureEngine`):** Uses an offscreen WebView to load player metadata/streams when direct APIs lack them, waiting up to **5 s** when only player JSON is present without a PO token so late media requests can arrive.
3. **JS Cipher Engine (`JsCipherEngine`):** Evaluates YouTube's player `base.js` signature (`sig`) and throttling (`n`) transform functions inside WebView JS, using an **8 s** `statusProbe` timeout with one automatic retry on timeout.
4. **InnerTube Client Rotation (`YouTubeFeedService`):** Rotates across **11** InnerTube client profiles with signed-in, cookie-less, and anonymous retry paths. When primary candidates fail, deferred `ANDROID` / `IOS` adaptive tracks without a PO token are deep-probed (`verifyStreamWithDiagnostics`) using `Accept-Encoding: identity` at **2.2 MB**, **4.5 MB**, and **10.6 MB** offsets with an actual 1 KB body read to detect hidden HTTP 403/401 caps or EOF truncation before selecting a track.
5. **Public Mirror Proxy Fallback:** If all direct YouTube clients fail, `BatchCacheManager` automatically calls `fetchPublicMirrorStream`, querying curated and dynamically refreshed **Invidious**, **Piped**, and **Cobalt** instances for a downloadable stream.

---

### Resilient Chunked Downloader & CDN Failover

- **Serialized Resolution, Parallel Transfers:** Stream resolution is serialized (`resolveSemaphore(1)`) to avoid hammering WebView/cipher evaluation, while up to **3** media downloads run concurrently (`Semaphore(3)`).
- **Range & Header Adaptation:** Strictly alternates `query-range` and `header-range` requests across retries (`shouldUseQueryRangeForAttempt`), rotates keep-alive vs. `Connection: close`, sends `Cache-Control: no-cache` / `Pragma: no-cache` on retries, and shrinks chunk sizes down to **64 KB** on stalls or unexpected EOFs.
- **GoogleVideo CDN Failover:** `buildAlternateGoogleVideoUrls` extracts an explicit `fallback_host` query parameter (strictly restricted to `*.googlevideo.com` hosts) and sibling cluster hosts (`rr1`–`rr5` / `r1`–`r5`). Alternate hosts are tried with a dedicated **4 s connect / 20 s read** OkHttp client so dead IPs fail fast and the original primary error is preserved if every host fails.
- **Detailed Telemetry:** Failed range reads record exact byte offset, chunk size, last read bytes, skipped bytes, retry count, HTTP status, protocol (`http/1.1` / `h2`), `Content-Length`, `Content-Range`, active host, and all alternate hosts tried.
- **UMP Demuxing & Adaptive Muxing:** `UmpDemuxer` unwraps UMP-framed payloads into raw MP4/WebM streams; `MediaMuxerHelper` muxes separate adaptive video and audio tracks into a single offline MP4.

---

### Smart Storage Policy & Caching Model

- **Stream Cache (`AppCache`):** Built on Media3 `SimpleCache` with a custom `CacheEvictor` and `StatFs` device telemetry.
- **Two Separate Tiers:**
  - *Temporary Stream Cache* — Fast replay cache; items can be pinned to prevent cleanup.
  - *Offline Library* — Exported MP4/MP3 files saved to `App Storage`, `Movies / Music`, `Downloads`, or a user-chosen SAF folder.
- **Smart Storage Policy:**
  - Removes temporary cached stream copies for clips already downloaded and verified offline.
  - When either cache usage reaches **≥ 85%** of the configured **Maximum Cache Limit** (`2–20 GB`) **or** device internal storage reaches **≥ 85%** full, unpinned cached items older than **30 days** are automatically evicted while protecting pinned items and active downloads.

---

### Audio Extraction, LAME Encoding & MP3 Cutter Pipeline

- **`AudioExtractor` + `Mp3LameEncoder`:** Decodes local MP4/WebM/audio tracks with Android `MediaExtractor` and `MediaCodec`, encodes PCM to MP3 at **128**, **192**, or **320 kbps** using `jump3r`, and writes ID3 metadata.
- **`Mp3CutterEngine`:** Performs non-destructive waveform trimming with optional **2-second Fade In / Fade Out** and exports to `Music/OfflineVideoTube/mp3Cut`, `Downloads/OfflineVideoTube/mp3Cut`, `Ringtones`, `Alarms`, `App Storage`, or a custom SAF folder.
- **`Mp3Id3TagHelper`:** Reads and updates **ID3v2.3** and **ID3v1** tags (*Title*, *Artist*, *Album*).

---

### Playback Service, Equalizer & Visualizers

- **`PlaybackService` (`MediaSessionService`):** Runs foreground media playback with lock-screen/notification controls, keeping audio playing with the screen off or app backgrounded.
- **`OfflinePlaybackController`:** Connects UI to the `MediaController`, managing the Up Next queue, shuffle/repeat, playback speed, audio/video mode switching, crossfade, and sleep timer fade-out.
- **`AppEqualizerManager`:** Wraps Android's `AudioEffect` APIs (`Equalizer`, `BassBoost`, `Virtualizer`, `LoudnessEnhancer`) on the active audio session.

---

### Persistence & Backup Rules

- **Room (`offline_youtube.db`, version 4):** Stores `MediaItemEntity`, `FolderEntity`, `PlaylistEntity`, `PlaylistMediaCrossRef`, and `FolderMediaCrossRef` with explicit schema migrations (`1→2`, `2→3`, `3→4`).
- **DataStore (`offline_yt_prefs.preferences_pb`):** Stores theme, visualizer/turntable settings, MP3 bitrate, cache limits, smart policy toggle, storage destination, equalizer presets, and search history.
- **Cloud Backup & Device Transfer Exclusions** (`backup_rules.xml` & `data_extraction_rules.xml`): Excludes `app_cache_clip_index.xml`, `app_webview`, `cache`, and `diagnostics/` (plus `datastore/offline_yt_prefs.preferences_pb` from cloud backup) so session cookies, volatile media caches, and local error logs are never uploaded or transferred unexpectedly.

---

### Persistent Error & Crash Logger

- **`AppErrorLogger`:** Initialized in `MainActivity.onCreate`, installs a global `UncaughtExceptionHandler` (using `thread.threadId()` on Android 16 / API 36+ with a suppressed deprecated `thread.id` fallback for older APIs) and persists a ring buffer of up to **50** entries (`6,000` char stack trace cap) in `filesDir/diagnostics/error_log.json`.
- **Automatic Capture:** Hooks into `BatchCacheManager` failures, playback errors, muxing/audio extraction errors, export/storage errors, and uncaught crashes—deduplicating repeated entries per clip where appropriate.

---

## Build, Test & Permissions

### Requirements
- Android Studio / JDK 11+ (AGP `9.1.1`, Kotlin `2.4.21`)
- Android SDK `36` (minor API level `1`)

### Common Gradle Commands
```bash
# Run local JVM & Robolectric unit tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Build signed release APK (requires KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD)
./gradlew :app:assembleRelease
```

### Automated Release APK (GitHub Actions)
The included `.github/workflows/release_apk.yml` workflow builds a signed Release APK (`app-release.apk`) and SHA-256 checksum (compatible with the in-app updater).

1. Generate a release keystore once locally with alias `upload` (keep it private; `*.jks` is gitignored):
   ```bash
   keytool -genkey -v -keystore my-upload-key.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
   ```
2. Add these 3 secrets under **GitHub → Settings → Secrets and variables → Actions**:
   - `KEYSTORE_BASE64` — Base64-encoded contents of `my-upload-key.jks`
   - `STORE_PASSWORD` — Keystore password
   - `KEY_PASSWORD` — Key password for alias `upload`
3. Trigger manually from the **Actions** tab to download the APK artifact, or push a tag like `v1.3` to publish a GitHub Release with the APK and `.sha256` file attached.

### Android Manifest Permissions
| Permission | Purpose |
| :--- | :--- |
| `INTERNET` | Stream playback, search, mirror failover, updates, and downloads |
| `ACCESS_NETWORK_STATE` | Network type reporting in diagnostics (`Wi-Fi`, `Cellular`, etc.) |
| `POST_NOTIFICATIONS` | Foreground media playback notifications (runtime prompt on Android 13+) |
| `RECORD_AUDIO` | Microphone capture for **Smart Ear** *(only requested at runtime if re-enabled and used)* |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Background audio playback via `PlaybackService` |
| `WAKE_LOCK` | Keep CPU awake during uninterrupted audio playback |

No broad storage permissions (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_*`) or `REQUEST_INSTALL_PACKAGES` are requested—imports, exports, and custom storage folders use Android's **Storage Access Framework (SAF)** and **`MediaStore`**, and `usesCleartextTraffic` is explicitly `false`.

---

## Troubleshooting & Known Limitations

- **Downloads stall mid-stream (e.g., `offset=66757`, `HTTP 206` then immediate EOF or `failed to connect` on `rr1`–`rr5.googlevideo.com`):**
  This typically happens when your ISP or Wi-Fi network throttles/drops specific `googlevideo.com` edge caches or when YouTube enforces PO tokens / SABR adaptive streaming for that clip. Try:
  1. Opening the clip in the **Watch** tab first so the WebView player can capture fresh session context, then retry caching.
  2. Switching between **Wi-Fi and mobile data** (or another network) to hit a different CDN edge cluster.
  3. Checking **Diagnostics (`i` icon)** to see whether the **Public Mirror** fallback (Invidious / Piped / Cobalt) was reachable; public mirrors are third-party services and can be temporarily rate-limited or offline.
- **`E/ActivityThread: Failed to find provider info for androidx.car.app.connection` in logcat:**
  This is a harmless system log emitted by `androidx.media3:media3-session` when probing for Android Auto on devices or emulators without Android Auto installed. It does not affect app functionality.
- **No DRM / Widevine bypass:**
  DRM-protected or encrypted commercial streams cannot be cached or downloaded.
- **Third-party mirror availability:**
  Invidious, Piped, and Cobalt public instances change frequently; availability depends on community-operated servers outside this app.
- **AI-generated codebase & limited device testing:**
  This app is **99% AI-generated** and has only been tested on a **Huawei nova 9 (Android 12)**. Issues may occur on other manufacturers, screen sizes, or Android versions.
