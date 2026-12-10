# Offline Video Tube

**Offline Video Tube** is a modern Android media player, audio trimmer, and offline organizer built with Jetpack Compose and Material 3. It lets you search and watch online videos—including signing in with your account—stream or cache clips from external video URLs, convert saved videos into high-quality MP3 tracks, trim and cut MP3s non-destructively in the built-in **Cutter** studio, discover related clips from the offline player, and organize your offline videos and audio into custom playlists and folders.

---

## Key Capabilities

- **Video Search with Pagination & Recent Suggestions**
  - Search online videos directly from the **Watch** tab with **10 results per page**, page number chips, **Previous / Next** navigation, and automatic continuation loading.
  - Tap or type in the search bar to see **Latest searches** and filtered suggestions, with one-tap search or individual history removal.
  - Opens with your **latest cached, watched, or searched clip** ready to play rather than hardcoded demo feeds.

- **Offline Player Suggestions & 5-Item Pagination**
  - When watching downloaded or cached clips in the full-screen offline player (**Watch Offline**), scroll down to browse suggested songs by the **Same Artist** or **Related Clips** (**5 items per page** with **Prev / Next** pagination).
  - Watch, **Cache**, or **Download** any suggested clip directly without leaving the player.

- **MP3 Cutter Studio (`Cutter` Tab)**
  - Dedicated **Cutter** tab placed right after **Library** for trimming offline audio and video clips.
  - Pick any downloaded/cached clip or **Import** an external file from your device; non-MP3 videos are automatically converted to MP3 before editing.
  - Interactive waveform preview with `RangeSlider`, **±1s** Start/End nudge controls, live selection preview playback, and optional 2-second **Fade In / Fade Out**.
  - **Non-destructive saving:** Never overwrites your original video or MP3. Saves cut tracks to **`Music/OfflineVideoTube/mp3Cut`** by default, or lets you choose **`Downloads/OfflineVideoTube/mp3Cut`**, **`App Storage`**, or any custom folder via the system file picker.

- **Saved Device Path Info & Numeric Track Reordering**
  - Every item downloaded from cache displays its exact saved device location (`Saved: ...`) in both **Cached** and **Library**.
  - Inside **Playlists** and **Library Folders**, tap a track's `#X` index badge or reorder button to move any song directly to a chosen position (`1..N`, **Top (#1)**, or **Bottom (#N)**) in addition to up/down adjustments.

- **Account Sign-In**
  - Sign in with your account via the **Account Sign-In** chip to access authenticated sessions and watch videos that require a signed-in session.
  - Cookies remain inside the local session and can be cleared anytime with **Sign Out**.

- **Watch, Cache & Download Clips from Other URLs**
  - Paste any video or audio link from **Vimeo, Dailymotion, Streamable, Archive.org, direct MP4/WebM/MP3/M4A URLs, or general web video pages** using the top-bar link button, the **Paste Clip URL** chip, or Android's **Share** menu.
  - Inspect link metadata before choosing **Watch**, **Cache**, or **Download**.

- **Smart Stream Caching & Local Storage Export**
  - Clips cache locally as you watch or via **Batch Cache** (up to 3 simultaneous cache jobs).
  - Export cached media directly to your device using the clip's original title for filenames, and save copies to **Movies/OfflineVideoTube**, **Music/OfflineVideoTube**, **Downloads/OfflineVideoTube**, or share via Android's share sheet.

- **MP3 Audio Extraction, Visualizers & Vinyl Turntable Themes**
  - Extract **128, 192, or 320 kbps MP3** audio from downloaded or cached videos.
  - Enjoy three visualizer styles in the full-screen player:
    - **Vinyl Video** — Plays the actual video in real time inside the circular vinyl disc porthole with rotating vinyl grooves, radial spectrum bars, and sonar pulse rings whenever cached/downloaded video is available (falls back cleanly to cover art with an "Audio Only" badge if only audio was downloaded).
    - **Vinyl Pulse** — Classic vinyl disc with spinning cover art, 48-bar radial spectrum, and floating motes.
    - **Aurora Waves** — Flowing tri-layer harmonic ribbons with a 28-bar symmetrical mirror equalizer.
  - Customize your vinyl deck with **5 Vinyl Turntable Themes** (**Classic Obsidian**, **Retro Gold**, **Cyberpunk Neon**, **Ruby Cherry**, and **Pastel Aurora**), cycle styles live on the stage, and control **Animated**, **Paused**, or **Off** FX modes.

- **5-Band Equalizer & Sleep Timer**
  - Shape audio playback with the built-in **5-Band Equalizer** (`60Hz`, `230Hz`, `910Hz`, `3.6kHz`, `14kHz`), presets (**Flat**, **Bass Boost**, **Vocal Clarity**, **Acoustic**, **Dance**, **Rock**), **Bass Boost**, and **Virtualizer** controls accessible from the top bar, full-screen player, and Settings.
  - Set a **Sleep Timer** (`10`, `15`, `30`, `45`, `60`, or `90` minutes) with optional **Gentle Volume Fade-Out** over the final 10 seconds.

- **Keep Screen Awake, Single-Active Playback & Background Play**
  - Keep your phone display awake during active video/audio playback (**Keep Screen Awake During Playback**) so the screen doesn't turn off mid-clip.
  - Switching between the main Watch player and offline audio/video playback automatically pauses the other player so two streams never play at once.
  - Choose in **Settings** whether playback stops automatically when leaving/exiting the app (**Background Playback** off by default) or continues in the background with restored mini-player, full-screen player, and **Stop** controls when you return.

- **File-Based Settings Backup & Restore**
  - Save all app settings, equalizer presets, turntable theme, search history, and account sign-in profile into a `.json` backup file on your device (**Save Backup File** / **Load Backup File**), or view/copy/paste JSON directly when reinstalling or switching devices.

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
- **Saved Device Location:** Once downloaded from cache, each card in **Cached** and **Library** displays its exact `Saved:` folder path on your device.
- **Multiple Clips at Once:** Tap **Batch Cache** on the **Watch** tab, select multiple clips, choose **Auto-save MP4** and/or **Auto-extract Audio**, and start parallel caching.
- **Extract Audio:** Tap the **Headphones** icon on a cached or downloaded video to extract an MP3 track (128, 192, or 320 kbps).
- **Save to Device Folders / Share:** From the **Library**, **Cached**, or full-screen player, tap **Music**, **Movies**, or **Share** to export or send the file to other apps.

### 5. Trimming Audio with the MP3 Cutter (`Cutter` Tab)
1. Open the **Cutter** tab (right after **Library**) or pick **Cut / Trim in MP3 Cutter** from a clip's menu in **Library**.
2. Tap **Choose Clip / MP3** to select a downloaded/cached video or audio track, or tap **Import** to load a file from your device. Videos without an existing MP3 track are automatically converted to MP3 before loading.
3. Drag the waveform range handles (or use the **±1s** Start/End nudge buttons) and tap **Play Selection** to audition your trim. Optionally enable **Fade In (2s)** and/or **Fade Out (2s)**.
4. Edit the **Cut File Title** and select a destination (**`OfflineVideoTube/mp3Cut`** in Music by default, **`Downloads/mp3Cut`**, **`App Storage`**, or **Choose Folder**).
5. Tap **Cut & Save MP3** — your original video and MP3 stay untouched, and the cut track appears in both **Recent Cuts** and your **Library**.

### 6. Managing Playlists, Folders & Discovering Suggested Clips
- **Playlists Tab:** Tap **+ New Playlist** to create custom mixes from your downloaded videos, offline audio tracks, or cached clips. Open a playlist to jump any song to a specific position number (tap its `#X` badge or reorder button), switch between **Play Videos** and **Play Audio**, or remove tracks.
- **Library Tab:** Filter between **All**, **Videos**, **Audio**, and **Playlists**, organize clips into **Folders** (also supporting numeric position reordering), view saved device paths, run batch delete or batch audio extraction, or tap **Import Local** to add existing media from your device.
- **Cached Tab:** View cache storage usage, saved device paths, active background cache jobs, and one-tap **Save**, **MP3**, **Watch**, or **Clear** actions.
- **Offline Player Suggestions:** While watching in **Watch Offline** (full-screen player), scroll to the bottom **More Suggested Songs & Clips** section to switch between **Related Clips** and **Same Artist**, page through **5 clips at a time** (**Prev / Next**), and **Watch**, **Cache**, or **Download** new songs directly.

### 7. Audio Visualizers, Equalizer, Sleep Timer, Screen Awake & Backup
- **Top-Bar Quick Tools:** Tap the **Equalizer** or **Sleep Timer** icon in the top bar (or inside Settings / full-screen player) to customize sound frequencies and auto-pause timers anytime.
- Tap the gear icon in the top-right corner to open **Appearance & Offline Preferences**:
  - **Theme:** Switch between **System**, **Dark**, and **Light**.
  - **Audio Playback Animation:** Choose **Animated**, **Paused**, or **Off**.
  - **Visualizer Style & Turntable Theme:** Choose **Vinyl Video**, **Vinyl Pulse**, or **Aurora Waves**, plus your favorite **Vinyl Turntable Theme** (**Classic Obsidian**, **Retro Gold**, **Cyberpunk Neon**, **Ruby Cherry**, **Pastel Aurora**).
  - **MP3 Audio Quality & Default Storage:** Choose **128 / 192 / 320 kbps** and your default download folder.
  - **Keep Screen Awake During Playback:** Prevent your device display from turning off while playing video or audio.
  - **Background Playback:** Keep audio/offline media playing when leaving the app or locking the screen (**Off** by default).
  - **Backup & Restore:** Save settings, equalizer presets, search history, and account cookies directly to a `.json` file (**Save Backup File** / **Load Backup File**) or use **View / copy JSON** and **Paste JSON**.
- **Stopping Playback:** Whenever media is playing (or when returning to the app during background playback), use the **Stop** square button on the bottom **Mini-Player** bar or inside the **Full-Screen Player** to stop and clear playback immediately.

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material Design 3
- **Media & Audio:** AndroidX Media3 (ExoPlayer, MediaSessionService, SimpleCache), MediaExtractor / MediaCodec + LAME MP3 encoding (`Mp3CutterEngine`, `AudioExtractor`), Android `AudioEffect` Equalizer / BassBoost / Virtualizer
- **Persistence:** Room (with non-destructive migrations across app updates for media items, folders, playlists, and saved paths) & Jetpack DataStore (user preferences, equalizer settings & search history)
- **Networking & Serialization:** OkHttp, Kotlin Coroutines & Flow, `kotlinx.serialization`
