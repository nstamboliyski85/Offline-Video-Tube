# Offline Video Tube

**Offline Video Tube** is a modern Android media player and offline organizer built with Jetpack Compose and Material 3. It lets you search and watch online videos—including signing in with your account—stream or cache clips from external video URLs, convert saved videos into high-quality MP3 tracks, and organize your offline videos and audio into custom playlists and folders.

---

## Key Capabilities

- **Video Search with Pagination & Recent Suggestions**
  - Search online videos directly from the **Watch** tab with **10 results per page**, page number chips, **Previous / Next** navigation, and automatic continuation loading.
  - Tap or type in the search bar to see **Latest searches** and filtered suggestions, with one-tap search or individual history removal.
  - Opens with your **latest cached, watched, or searched clip** ready to play rather than hardcoded demo feeds.

- **Account Sign-In**
  - Sign in with your account via the **Account Sign-In** chip to access authenticated sessions and watch videos that require a signed-in session.
  - Cookies remain inside the local session and can be cleared anytime with **Sign Out**.

- **Watch, Cache & Download Clips from Other URLs**
  - Paste any video or audio link from **Vimeo, Dailymotion, Streamable, Archive.org, direct MP4/WebM/MP3/M4A URLs, or general web video pages** using the top-bar link button, the **Paste Clip URL** chip, or Android's **Share** menu.
  - Inspect link metadata before choosing **Watch**, **Cache**, or **Download**.

- **Smart Stream Caching & Local Storage Export**
  - Clips cache locally as you watch or via **Batch Cache** (up to 3 simultaneous cache jobs).
  - Export cached media directly to your device using the clip's original title for filenames, and save copies to **Movies/OfflineVideoTube** or **Music/OfflineVideoTube** or share via Android's share sheet.

- **MP3 Audio Extraction & Playback Visualizer**
  - Extract **128, 192, or 320 kbps MP3** audio from downloaded or cached videos.
  - Enjoy three visualizer styles in the full-screen player:
    - **Vinyl Video** — Plays the actual video in real time inside the circular vinyl disc porthole with rotating vinyl grooves, radial spectrum bars, and sonar pulse rings whenever cached/downloaded video is available (falls back cleanly to cover art with an "Audio Only" badge if only audio was downloaded).
    - **Vinyl Pulse** — Classic vinyl disc with spinning cover art, 48-bar radial spectrum, and floating motes.
    - **Aurora Waves** — Flowing tri-layer harmonic ribbons with a 28-bar symmetrical mirror equalizer.
  - Easily cycle styles directly on the visualizer stage or select your default in **Settings**, with instant **Animated**, **Paused**, or **Off** FX controls.

- **Dedicated Playlists & Library Tabs**
  - Organize locally downloaded and cached videos/audio into custom **Playlists** with drag/button track reordering, **Play Videos**, and **Play Audio** queues.
  - Manage files, **Folders**, and imported local media (`Import Local`) from the **Library** tab, and monitor cache progress in the **Cached** tab.

- **Single-Active Playback & Background Play Options**
  - Switching between the main Watch player and offline audio/video playback automatically pauses the other player so two streams never play at once.
  - Choose in **Settings** whether playback stops automatically when leaving/exiting the app (**Background Playback** off by default) or continues in the background with restored mini-player, full-screen player, and **Stop** controls when you return.

- **Settings Backup & Restore**
  - Export all settings, preferences, search history, and account sign-in profile credentials to JSON, and import backups anytime when reinstalling or switching devices.

---

## Screenshots

| Watch, Search & Recent Clips | Open Clip from Any URL |
| :---: | :---: |
| <img src="docs/screenshots/watch_search.jpg" width="260" alt="Watch screen with search suggestions and active clip" /> | <img src="docs/screenshots/external_url.jpg" width="260" alt="Open Clip from Any URL bottom sheet" /> |

| Audio Mode & Visualizer | Playlists & Offline Library |
| :---: | :---: |
| <img src="docs/screenshots/audio_player.jpg" width="260" alt="Full-screen audio player with animated visualizer and stop button" /> | <img src="docs/screenshots/playlists_library.jpg" width="260" alt="Playlists screen with offline videos and audio tracks" /> |

---

## User Manual

### 1. Searching & Watching Videos
1. Open the **Watch** tab.
2. Tap the search bar (`Search videos or paste any video link`) to view your **Latest searches**, or type keywords (e.g., an artist or song title) and press **Search**.
3. Browse results **10 per page** using **Previous**, **Next**, or the numbered page chips.
4. Tap any clip card (or its **Play** icon) to load and watch it in the main player card.
5. Your latest cached, watched, or searched clip automatically loads on startup for quick access.

### 2. Signing In with Your Account
1. On the **Watch** tab, scroll the quick-action chips and tap **Account Sign-In**.
2. Sign in with your account in the built-in sign-in dialog.
3. Once the header shows **Session active — tap Done to watch**, tap **Done**.
4. The chip changes to **Signed In**, and age-restricted or account-gated streams automatically reload using your active session.
5. To disconnect your account, tap **Signed In** and select **Sign Out**.

### 3. Watching, Caching & Downloading Clips from Other URLs
1. Tap the **link icon** in the top bar (or the **Paste Clip URL** chip on the **Watch** tab).
2. Paste a link from Vimeo, Dailymotion, Streamable, Archive.org, a direct `.mp4` / `.webm` / `.mp3` / `.m4a` URL, or a web page containing a video—or share a link directly into **Offline Video Tube** from your browser.
3. Tap **Inspect Clip** to preview the detected platform and stream status.
4. Choose one of three actions:
   - **Watch** — Opens the clip in the main Watch player (automatically capturing playable web streams when needed).
   - **Cache** — Caches the clip locally in the background so it appears in the **Cached** tab.
   - **Download** — Caches and exports the clip straight to offline storage (and extracts MP3 audio automatically if enabled in Settings).

### 4. Caching, Saving & Converting Clips to MP3 Audio
- **Single Clip:** Tap the **Cache** icon on any clip card to buffer it in the background. Once it shows **CACHED 100% — READY**, tap **Download** to save it as a local file named after the clip's title.
- **Multiple Clips at Once:** Tap **Batch Cache** on the **Watch** tab, select multiple clips, choose **Auto-save MP4** and/or **Auto-extract Audio**, and start parallel caching.
- **Extract Audio:** Tap the **Headphones** icon on a cached or downloaded video to extract an MP3 track (128, 192, or 320 kbps).
- **Save to Device Folders / Share:** From the **Library**, **Cached**, or full-screen player, tap **Music**, **Movies**, or **Share** to export or send the file to other apps.

### 5. Managing Playlists & Offline Library
- **Playlists Tab:** Tap **+ New Playlist** to create custom mixes from your downloaded videos, offline audio tracks, or cached clips. Open a playlist to reorder tracks, switch between **Play Videos** and **Play Audio**, or remove tracks.
- **Library Tab:** Filter between **All**, **Videos**, **Audio**, and **Playlists**, organize clips into **Folders**, run batch delete or batch audio extraction, or tap **Import Local** to add existing video/audio files from your device.
- **Cached Tab:** View cache storage usage, active background cache jobs, and one-tap **Save**, **MP3**, **Watch**, or **Clear** actions.

### 6. Audio Visualizers, Background Playback, Stop Controls & Backup
- Tap the gear icon in the top-right corner to open **Appearance & Offline Preferences**:
  - **Theme:** Switch between **System**, **Dark**, and **Light**.
  - **Audio Playback Animation:** Choose **Animated**, **Paused**, or **Off**.
  - **Visualizer Style:** Choose **Vinyl Video** (real-time video in the circular vinyl disc), **Vinyl Pulse**, or **Aurora Waves** (or cycle between them live on the stage by tapping the style pill).
  - **MP3 Audio Quality:** Choose **128 kbps**, **192 kbps**, or **320 kbps**.
  - **Background Playback:**
    - **Off (default):** Playback pauses when you leave the app and stops when exiting.
    - **On:** Cached/offline music and videos continue playing in the background.
  - **Backup & Restore:** Export or import app settings, search history, and profile cookies as JSON.
- **Stopping Playback:** Whenever media is playing (or when returning to the app during background playback), use the **Stop** square button on the bottom **Mini-Player** bar or inside the **Full-Screen Player** to stop and clear playback immediately.

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material Design 3
- **Media & Audio:** AndroidX Media3 (ExoPlayer, MediaSessionService, SimpleCache), MediaExtractor / MediaCodec + LAME MP3 encoding
- **Persistence:** Room (media items, folders, playlists) & Jetpack DataStore (user preferences & search history)
- **Networking & Serialization:** OkHttp, Kotlin Coroutines & Flow, `kotlinx.serialization`
