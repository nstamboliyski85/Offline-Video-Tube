# Offline Video Tube — User Usage Manual

Welcome to **Offline Video Tube**, your all-in-one Android offline video/audio player, stream cacher, MP3 trimmer, ringtone studio, and playlist organizer.

---

## App Layout & Top Bar Overview

- **Bottom Navigation (5 Tabs):**
  - **Watch** — Search online videos, paste external links, watch in-app, and queue single or batch cache jobs.
  - **Playlists** — Create and manage custom mixes, reorder tracks, and play video or audio collections offline.
  - **Library** — Browse all downloaded offline videos and extracted MP3 tracks, scan device folders, and organize into folders/playlists.
  - **Cutter** — Trim MP3s/videos on an interactive waveform, edit ID3 tags, and export ringtones or alarms.
  - **Cached** — Monitor active downloads, pin/export cached streams, and inspect the **Storage Gauge & Breakdown Dashboard**.
- **Top App Bar Actions:**
  - **Info (`i` badge)** — Open **Cache & Download Diagnostics** to inspect stream resolution traces and retry/copy error logs.
  - **Link (`Paste Clip URL`)** — Inspect, watch, cache, or download clips from Vimeo, Dailymotion, Streamable, Archive.org, or direct media URLs.
  - **Theme Toggle** — Quickly switch between **System**, **Dark**, and **Light** palettes.
  - **Settings (Gear)** — Open the 4-tab Settings sheet (**Appearance**, **Audio & Play**, **Storage & Cache**, **Backup & Restore**).

---

## 1. Searching, Watching & Batch Caching (`Watch` Tab)

| Watch, Search & Recent Clips | Open Clip from Any URL |
| :---: | :---: |
| <img src="screenshots/watch_search.jpg" width="240" alt="Watch tab with search suggestions and active clip" /> | <img src="screenshots/external_url.jpg" width="240" alt="Open Clip from Any URL bottom sheet" /> |

### Search & Top/Bottom Pagination
1. Tap the search bar (`Search videos or paste any video link`) to reveal your **Latest searches** history or type keywords and press **Search**.
2. Results are shown **10 videos per page** with streamlined **Previous / Next** and numbered page controls available at **both the top and bottom** of the results list for effortless browsing.
3. Tap **Clear** to return to your **Latest Cached & Recent** feed, or filter using the **All** / **Watched** chips.

### Signing In for Account-Gated Videos
1. Tap the **Account Sign-In** chip in the Watch quick-action bar.
2. Complete sign-in inside the built-in session dialog. Once it reads **Session active — tap Done to watch**, tap **Done**.
3. Your chip switches to **Signed In** and automatically reloads account-gated or age-restricted streams. Tap **Signed In → Sign Out** anytime to clear cookies.

### Watching or Downloading External Links
1. Tap the top-bar **Link** icon (or share a URL to **Offline Video Tube** from any browser).
2. Paste a link and tap **Inspect Clip** to preview the detected platform and stream status.
3. Choose **Watch**, **Cache** (saves to temporary stream cache), or **Download** (caches and exports directly to offline storage).

### Simultaneous Batch Caching
1. Tap the **Batch Cache** chip on the **Watch** tab.
2. Check multiple clips (or tap **All**), toggle **Auto-save MP4** and/or **Auto-extract Audio**, and press **Cache & Save Offline**.
3. Up to **3 clips** download concurrently; monitor real-time progress in the **Cached** tab or tap **Stop** to cancel.

---

## 2. Storage Gauge Dashboard & Smart Storage Policy (`Cached` Tab)

<p align="center">
  <img src="screenshots/storage_dashboard.jpg" width="260" alt="Storage Gauge and Breakdown Dashboard in the Cached tab" />
</p>

The **Cached** tab is divided into two sub-tabs:
- **Clips & Progress** — Filter cached items, pin important streams so they are never auto-cleaned, export to **Movies/Music**, extract MP3s, or tap **Repeat Download** on incomplete files.
- **Storage Dashboard** — Gives you a visual breakdown of all space used by the app and your device:
  1. **Device Storage Gauge:** A dual-ring 240° radial meter showing total **Media & Cache** usage on the outer ring (split into **Offline Videos**, **Offline Audio**, and **Stream Cache**) and your **Cache Cap %** on the inner ring.
  2. **Device Internal Storage Bar:** Compares space used by **Offline Video Tube**, **Other apps**, and **Available free space** on internal storage.
  3. **Space Breakdown & Quick Cleanup:** Shows exact file counts and byte sizes per category, cleanable unpinned cache, a **Clean Saved Clips from Cache** button, and **Clear Cache**.
  4. **Smart Storage Policy Badge:** Shows live status of automatic cleanup. When **Smart Storage Policy** is enabled:
     - Any cached stream whose clip is already safely downloaded and verified offline is automatically cleared from temporary cache.
     - Whenever cache usage or device internal storage exceeds **85% capacity**, unpinned cached files older than **30 days** are automatically removed while preserving pinned clips and active downloads.
  5. **Largest Stored Files:** Lists your biggest offline videos, audio files, and cached streams—tap any item to jump straight to playing or managing it.

---

## 3. Offline Player, Multi-Playlist Assignment, PiP & Visualizers

<p align="center">
  <img src="screenshots/audio_player.jpg" width="260" alt="Full-screen Audio Mode with Vinyl Pulse visualizer" />
</p>

### Adding Clips to One or Multiple Playlists During Playback
- A single clip can belong to **as many playlists as you want**.
- While watching or listening in the **Offline Player** (or from any clip card), tap **Add to Playlist** (or **Playlist**).
- Any playlists the clip already belongs to are clearly displayed, and you can add the clip to additional existing playlists or create a **New Playlist** right from the picker.

### Picture-in-Picture (PiP), Video Gestures & Queue
- **PiP Mode:** Tap the **PiP** icon in the top bar of the offline video player—or press Android's Home button while video is playing—to continue watching in a floating window.
- **Full-Screen Gestures:**
  - **Double-tap left/right:** Seek **-10s / +10s**.
  - **Horizontal swipe:** Scrub smoothly through timestamps.
  - **Vertical swipe (left edge):** Adjust screen brightness.
  - **Vertical swipe (right edge):** Adjust media volume.
- **Up Next Queue & Playback Controls:** Toggle **Shuffle**, **Repeat**, playback speed (`0.75x`–`2.0x`), use **Play Next / Add to Queue** from Library/Cached, or tap **Queue** to reorder or remove upcoming tracks. Use the square **Stop** button on the mini-player or full player to stop playback completely.
- **Suggested Clips (5 per page):** Scroll down inside the offline player to browse **Related Clips** or **Same Artist** suggestions with **Prev / Next** controls and one-tap **Watch**, **Cache**, or **Download**.

### Audio Visualizers, Equalizer & Sleep Timer
- Switch between **Audio** and **Video** mode anytime inside the offline player (with one-tap MP3 extraction if audio isn't extracted yet).
- Choose from three live visualizer stages—**Vinyl Video** (plays video inside the spinning vinyl porthole), **Vinyl Pulse**, and **Aurora Waves**—plus **5 Vinyl Turntable Themes** and **Animated / Paused / Off** modes.
- Open the **Equalizer** (`60Hz`, `230Hz`, `910Hz`, `3.6kHz`, `14kHz` + presets, **Bass Boost**, **Virtualizer**, **Loudness Normalization**) or **Sleep Timer** (`10–90 min` with optional fade-out) directly from the player.

---

## 4. Playlists & Offline Library (`Playlists` & `Library` Tabs)

<p align="center">
  <img src="screenshots/playlists_library.jpg" width="260" alt="Playlists screen with offline MP4 and MP3 tracks" />
</p>

- **Playlists:** Tap **+ New Playlist** to build custom collections. Duplicate checks keep tracks clean inside a single playlist while allowing the same track across multiple playlists. Tap any track's **`#X` index badge** or reorder action to jump it directly to position `1..N`, **Top (#1)**, or **Bottom (#N)**. Launch a whole playlist with **Play Videos** or **Play Audio**.
- **Library Filters:** Filter offline media by **All**, **Videos**, **Audio**, or **Playlists**, inspect exact `Saved:` device paths, and export/share MP4 or MP3 copies.
- **Folder Recovery Scan:** Reinstalled the app? Tap **Scan** in **Library** (or **Pick Folder** in **Settings → Storage & Cache**) to scan `OfflineVideoTube` directories (`Movies`, `Music`, `mp3Cut`, `Downloads`, or a custom SAF folder) and relink surviving media files automatically.

---

## 5. MP3 Cutter Studio & Ringtone Export (`Cutter` Tab)

<p align="center">
  <img src="screenshots/mp3_cutter.jpg" width="260" alt="MP3 Cutter Studio with waveform trimmer and ID3 tag editor" />
</p>

1. Open the **Cutter** tab (or select **Cut / Trim in MP3 Cutter** from a clip's menu in **Library**).
2. Tap **Choose Clip / MP3** to pick an offline video/track or **Import** to load an audio file from your device (videos without an MP3 track are automatically converted to MP3 first).
3. Drag the start/end handles across the waveform—or fine-tune with **-1s / +1s** buttons—and tap **Play Selection** to preview. Toggle **Fade In (2s)** and/or **Fade Out (2s)** if desired.
4. Edit **ID3 Tag Metadata** (**Track Title**, **Artist**, **Album**) and tap **Save Tags to Loaded MP3** to update tags in place, or set a custom **Cut File Title**.
5. Pick a destination (**`OfflineVideoTube/mp3Cut`** in Music by default, **`Downloads/mp3Cut`**, **`Ringtones`**, **`Alarms`**, **`App Storage`**, or **Choose Folder**) and tap **Cut & Save MP3**. Your original video/MP3 is never overwritten.
6. Use **Save to Ringtones** or **Save to Alarms** (and tap **Sound Settings**) to apply your new tone directly on Android.

---

## 6. Settings, Storage Policy & Backup/Restore

<p align="center">
  <img src="screenshots/settings_storage.jpg" width="260" alt="Settings sheet on the Storage and Cache tab" />
</p>

Tap the **Settings (Gear)** icon in the top-right corner to configure four organized categories:

1. **Appearance:** Choose from all light/dark Material 3 themes, visualizer styles, **5 Vinyl Turntable Themes**, and FX animation mode.
2. **Audio & Play:** Configure MP3 extraction bitrate (**128 / 192 / 320 kbps**), **Auto-extract Audio on Download**, **Crossfade** (`Off`, `2s`, `4s`, `6s`), **Loudness Normalization**, **Keep Screen Awake**, **Background Playback**, **Equalizer**, and **Sleep Timer**.
3. **Storage & Cache:**
   - Choose your default download destination (`App Storage`, `Movies / Music`, `Downloads`, or always ask).
   - View live **Occupied Space** and set **Maximum Cache Limit** (`2–20 GB`) and **Auto-Cleanup Unpinned Streams** (`Off`, `7`, `14`, or `30 Days`).
   - Toggle **Remove from Cache After Saving** and **Smart Storage Policy (>85% Full / Offline Copies)**.
   - Run **Pick Folder** to recover offline files from a custom directory.
4. **Backup & Restore:**
   - Tap **Save Backup File** to export a `.json` backup containing all settings, equalizer presets, search history, sign-in profile, **clip URLs, folders, and playlist memberships**.
   - Tap **Load Backup File** to restore everything on a new install: Offline Video Tube scans local folders to relink surviving media first, then offers one-tap batch re-download for any missing clips while preserving their playlist associations.
