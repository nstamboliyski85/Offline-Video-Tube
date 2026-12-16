# Offline Video Tube

**Offline Video Tube** is a modern Android media player, smart cache manager, MP3 trimmer, ringtone studio, and offline playlist organizer built with Jetpack Compose and Material 3. Search and watch online videos—including signing in with your account—stream or batch-cache clips from any URL, monitor space with a dual-ring **Storage Gauge & Breakdown Dashboard** backed by an automatic **Smart Storage Policy**, convert videos into high-quality MP3 tracks, trim and tag audio in the built-in **MP3 Cutter Studio**, play offline videos in **Picture-in-Picture** with gesture controls, assign clips across multiple playlists while watching offline, and back up or restore your entire library and playlists.

> 📖 **Full Guide:** Read the step-by-step **[User Usage Manual](docs/USER_MANUAL.md)** for detailed instructions on every screen and setting.

---

## Key Capabilities

- **Video Search with Top & Bottom Pagination & Recent Suggestions**
  - Search online videos directly from the **Watch** tab with **10 results per page**, numbered page chips, **Previous / Next** navigation mirrored at both the **top and bottom** of the results list, and automatic continuation loading.
  - Tap or type in the search bar to see **Latest searches** and filtered suggestions, with one-tap search or individual history removal.
  - Opens with your **latest cached, watched, or searched clip** ready to play.

- **Storage Gauge & Breakdown Dashboard (`Cached` Tab)**
  - Dedicated **Storage Dashboard** tab inside **Cached** featuring a **dual-ring 240° radial Storage Gauge** (**Media & Cache** breakdown on the outer ring, **Cache Limit %** on the inner ring).
  - Visualizes **Device Internal Storage** proportions (Offline Video Tube vs. other apps vs. free space), category totals for **Offline Videos**, **Offline Audio & MP3s**, and **Stream Cache**, cleanable vs. pinned cache, and a **Largest Stored Files** list with one-tap navigation.
  - Includes one-tap **Clean Saved Clips from Cache**, **Clear Cache**, and live **Cache & Download Diagnostics**.

- **Smart Storage Policy & Cache Limits**
  - Built-in **Smart Storage Policy** (enabled by default in **Settings → Storage & Cache** and reflected live on the Storage Dashboard):
    - Automatically removes cached stream copies for clips that are already downloaded and verified offline.
    - Automatically prunes unpinned cached files older than **30 days** whenever cache usage or device internal storage exceeds **85% capacity**, while protecting pinned clips and active downloads.
  - Supports configurable **Maximum Cache Limits** (`2–20 GB`), **Auto-Cleanup Unpinned Streams** (`Off`, `7`, `14`, `30 Days`), and **Remove from Cache After Saving**.

- **Offline Playback, Multi-Playlist Membership & Suggestions**
  - **Add to Multiple Playlists During Playback:** Tap **Add to Playlist** inside the offline player or on any clip card to see which playlists a clip already belongs to and add it to additional existing playlists or a brand-new playlist (a single clip can belong to many playlists).
  - **Picture-in-Picture (PiP), Gestures & Queue:** Pop out offline videos into a floating PiP window, double-tap left/right to seek **±10s**, swipe horizontally to scrub, swipe left/right edges for brightness & volume, toggle **Shuffle / Repeat**, and reorder the **Up Next Queue**.
  - **Offline Player Suggestions (5-Item Pagination):** Scroll down in the full-screen offline player to browse **Related Clips** or **Same Artist** suggestions with **Prev / Next** controls and direct **Watch**, **Cache**, or **Download** actions.

- **MP3 Cutter Studio, ID3 Tag Editor & Ringtone/Alarm Export (`Cutter` Tab)**
  - Dedicated **Cutter** tab for trimming downloaded/cached clips or imported device audio files (videos are automatically converted to MP3 before editing).
  - Interactive waveform `RangeSlider`, **±1s** Start/End nudge buttons, live selection playback, and 2-second **Fade In / Fade Out**.
  - Built-in **ID3v2.3 & ID3v1** editor (**Track Title**, **Artist**, **Album**) plus non-destructive saving to **`Music/OfflineVideoTube/mp3Cut`**, **`Downloads/OfflineVideoTube/mp3Cut`**, **`Ringtones`**, **`Alarms`**, **`App Storage`**, or any custom folder.

- **Audio Visualizers, Equalizer, Crossfade & Sleep Timer**
  - Extract **128, 192, or 320 kbps MP3** audio with embedded ID3 metadata.
  - Enjoy **Vinyl Video** (live video inside the spinning vinyl porthole), **Vinyl Pulse**, and **Aurora Waves** visualizers with **5 Vinyl Turntable Themes** and **Animated / Paused / Off** FX modes.
  - Shape sound with a **5-Band Equalizer**, presets, **Bass Boost**, **Virtualizer**, **Loudness Normalization**, **Crossfade** (`Off`, `2s`, `4s`, `6s`), and **Sleep Timer** with gentle fade-out.

- **Categorized Settings, Full JSON Backup & Playlist-Safe Restore**
  - Clean 4-tab **Settings** sheet (**Appearance**, **Audio & Play**, **Storage & Cache**, **Backup & Restore**).
  - Export and import `.json` backups preserving settings, equalizer presets, search history, sign-in profile, **clip URLs, folders, and playlists**—relinking surviving local files first and preserving playlist associations when batch re-downloading missing clips.

---

## Screenshots

| Watch, Search & Recent Clips | Open Clip from Any URL | Storage Gauge & Breakdown |
| :---: | :---: | :---: |
| <img src="docs/screenshots/watch_search.jpg" width="230" alt="Watch screen with search suggestions and active clip" /> | <img src="docs/screenshots/external_url.jpg" width="230" alt="Open Clip from Any URL bottom sheet" /> | <img src="docs/screenshots/storage_dashboard.jpg" width="230" alt="Storage Gauge and Breakdown Dashboard in Cached tab" /> |

| Audio Mode & Visualizer | Playlists & Offline Library | MP3 Cutter Studio | Settings — Storage & Smart Policy |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/audio_player.jpg" width="200" alt="Full-screen audio player with animated visualizer" /> | <img src="docs/screenshots/playlists_library.jpg" width="200" alt="Playlists screen with offline videos and audio tracks" /> | <img src="docs/screenshots/mp3_cutter.jpg" width="200" alt="MP3 Cutter Studio with waveform trimmer and ID3 tags" /> | <img src="docs/screenshots/settings_storage.jpg" width="200" alt="Settings sheet Storage and Cache tab with Smart Storage Policy" /> |

---

## User Manual Quick Start

See the complete **[User Usage Manual](docs/USER_MANUAL.md)** for full walkthroughs.

1. **Watch & Search:** Open the **Watch** tab, tap the search bar to reuse **Latest searches** or search new videos, and browse **10 results per page** using the top and bottom pagination bars. Tap **Account Sign-In** for session-gated videos or the top-bar **Link** button to inspect/watch/cache external URLs.
2. **Batch Cache & Storage Dashboard:** Select multiple clips via **Batch Cache** (up to 3 parallel downloads) and track progress in **Cached → Clips & Progress**. Switch to **Cached → Storage Dashboard** to monitor the **Device Storage Gauge**, category space breakdown, **Smart Storage Policy** status, and largest files.
3. **Offline Playback & Playlists:** Play downloaded or cached clips full-screen with PiP and gesture controls. Tap **Add to Playlist** anytime to view existing memberships and add a clip to multiple playlists or create new ones. Reorder playlist tracks numerically via their `#X` badge.
4. **MP3 Cutter Studio:** Open **Cutter**, load an offline clip or import audio, adjust the waveform selection, edit ID3 tags, and save non-destructively to `mp3Cut`, **Ringtones**, or **Alarms**.
5. **Settings & Backups:** Open the top-right **Settings** gear to configure **Appearance**, **Audio & Play**, **Storage & Cache** (including **Smart Storage Policy**), and **Backup & Restore** (`.json` export/import).

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material Design 3
- **Media & Audio:** AndroidX Media3 (ExoPlayer, MediaSessionService, SimpleCache), MediaExtractor / MediaCodec + LAME MP3 encoding (`Mp3CutterEngine`, `AudioExtractor`), ID3v2.3/ID3v1 tag editor (`Mp3Id3TagHelper`), Android `AudioEffect` Equalizer / BassBoost / Virtualizer / LoudnessEnhancer
- **Storage & Caching:** `AppCache` with `StatFs` device storage telemetry, automated Smart Storage Policy enforcement, and SAF/MediaStore recovery scanner
- **Persistence:** Room (non-destructive migrations across versions for media items, folders, playlists, and saved paths) & Jetpack DataStore (preferences, equalizer presets, smart policy toggle, and search history)
- **Networking & Serialization:** OkHttp, Kotlin Coroutines & Flow, `kotlinx.serialization`
