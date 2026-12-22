# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build Commands

```bash
./gradlew assembleDebug       # Build debug APK (~68MB, includes LiteRT-LM native libs)
./gradlew installDebug        # Build and install to connected device
./gradlew assembleRelease     # Build release APK
./gradlew lintDebug           # Run lint checks
```

Requires **JDK 17+**. `gradle.properties` points to Android Studio's bundled JDK. No automated tests exist yet.

## Architecture

```
app/src/main/java/com/maestro/ai/
├── ai/          # On-device AI + scene analysis + TTS + location/weather
├── data/        # API layer, persistence, i18n strings, models
├── player/      # ExoPlayer singleton + PlaybackService (MediaSession FGS)
└── ui/          # Jetpack Compose screens + navigation
```

### Navigation (MainScreen.kt)

`MainScreen` hosts a `NavHost` with three bottom tabs + nested routes:

```
recommend              → RecommendScreen (genre playlists + trending)
discover               → DiscoverListScreen (3 feature cards)
  discover/scene       → SceneRecScreen (camera+mic AI scene analysis)
  discover/chat        → PromptedRecScreen (chat-based rec + voice input)
  discover/dj          → DjModeScreen (AI Radio DJ with TTS commentary)
profile                → ProfileScreen (settings + local music + history)
```

Bottom nav bar hides on sub-pages (`discover/scene`, `discover/chat`, `discover/dj`). `MiniPlayerBar` with playlist sheet sits above the nav bar; tapping expands `PlayerScreen` (full-screen overlay).

### Music Data Sources (3-tier search)

```
MusicRepository.searchSongs(keywords):
  1. LocalMusicScanner.search() — local device audio (content:// URIs, full songs)
  2. iTunes Search API — 30s preview URLs, good Chinese music coverage
  3. Deezer API — fallback, 30s preview URLs

Last.fm API — chart/tag data for Recommend tab (needs API key, configured in Profile)
```

All search callers (SceneMusicRecommender, ChatRecommender, DjModeScreen) go through `MusicRepository.searchSongs()`, so local songs are automatically included everywhere.

### AI Scene Analysis Pipeline (discover/scene)

```
CameraX frame → SceneAnalyzer (16×16 Y-plane change detection)
                    ↓ (only on scene change or 3.5s timeout)
              Full YUV→NV21→JPEG→Bitmap (≤512px)
                    ↓
AudioRecord → AudioAnalyzer (2s capture → RMS dB + ZCR → text)
                    ↓
FusedLocation → LocationWeatherHelper → city + weather (wttr.in)
                    ↓
         Gemma4Client.analyzeScene(bitmap, audioCtx, locationWeatherCtx)
              LiteRT-LM on-device multimodal inference (GPU)
                    ↓
         Structured output: "场景: ... 关键词: a,b,c 氛围: ..."
                    ↓
         SceneMusicRecommender → parse keywords → searchSongs()
```

### Three Discover Features

1. **Scene Rec** (`SceneRecScreen`) — Camera+mic+GPS realtime analysis → Gemma 4 → music search
2. **Prompted Rec** (`PromptedRecScreen`) — Chat UI with speech recognition (`SpeechRecognizer`), `ChatRecommender` extracts keywords → search
3. **AI Radio DJ** (`DjModeScreen`) — Song queue + DJ commentary loop: play song → `DjBrain` generates script → `TtsHelper` speaks → next song. Queue persisted via PrefsManager.

### Persistence (PrefsManager + Gson)

Play history is stored in Room (`data/db/PlayHistoryEntity`, accessed via `HistoryStore` behind `PrefsManager.loadPlayHistoryV2()` / `appendPlayHistory()`; legacy `play_history_v2` JSON is migrated once and deleted). Settings (`custom_model_dir`, `app_language`) are stored in Preferences DataStore via `SettingsStore` behind `PrefsManager.modelDir` / `language` (legacy prefs values migrated once and deleted; Last.fm key stays in EncryptedSharedPreferences). Caches/playlists are stored via `PrefsManager` (SharedPreferences + Gson serialization):

| Key | Data | Scope |
|-----|------|-------|
| `play_history` | `List<Song>` (max 1000) | Survives app restart |
| `current_playlist` | `List<Song>` | Survives app restart |
| `recent_playlists` | `List<List<Song>>` (max 3) | Survives app restart |
| `dj_queue` | `List<Song>` | Survives app restart |
| `local_songs_cache` | `List<Song>` | Survives app restart |
| `recommend_*_cache` | Playlists + Songs | Survives app restart |
| `custom_model_dir` | String | Persistent setting |
| `lastfm_api_key` | String (encrypted, see below) | Persistent setting |
| `app_language` | `"zh"` / `"en"` | Persistent setting |

`MusicPlayerManager.play()` loads the whole queue into ExoPlayer as media items (metadata included), starts `PlaybackService` (MediaSession foreground service: notification / lock-screen / headset controls, background playback), and auto-persists: history (cap 5000, single-row Room insert on Dispatchers.IO so playback is never blocked), current playlist, and pushes old playlist to recent (max 3).

### Secrets (P0 batch 2)

The Last.fm API key is stored in `SecurePrefs` (EncryptedSharedPreferences, Android Keystore). `PrefsManager.init()` migrates a legacy plaintext key one-way and only then deletes the plaintext copy; if encrypted storage cannot be created the plaintext key stays in place. `MusicRepository`'s HTTP logging is `BASIC` in debug builds only — in release it is `NONE`, so the key never leaks into logcat via request URLs. Cleartext traffic is forbidden by `app/src/main/res/xml/network_security_config.xml`.

### i18n (Strings.kt)

`data/Strings.kt` object `S` — computed properties that return Chinese or English based on `PrefsManager.language`. All UI text goes through `S.*`. Gemma system prompt and user prompt are also language-aware (Chinese mode translates English weather to Chinese).

### Local Music (LocalMusicScanner)

Scans device via `MediaStore.Audio`, builds `Song` objects with `content://` URIs. Cached in PrefsManager. Integrated into `MusicRepository.searchSongs()` — local results appear first in all search flows.

### State Management

ViewModels for every screen since the P1 ViewModel batches (Player/Settings, then Recommend/Scene/Prompted/DJ/LocalMusic/WeeklyReport/RecentPlays/Profile/Main); screens keep only pure UI toggles in `remember`. `MusicPlayerManager` is a singleton `object` with `StateFlow<PlaybackState>` and `StateFlow<List<Song>>` (history). `RecommendCache` is a singleton with disk-backed session cache.

## Key Dependencies

| Library | Version | Purpose |
|---------|---------|---------|
| LiteRT-LM | 0.10.0 | On-device Gemma 4 inference (GPU) |
| CameraX | 1.4.2 | Camera capture + frame analysis |
| Media3 ExoPlayer | 1.6.0 | Audio playback (local + streaming) |
| Retrofit | 2.11.0 | HTTP client (iTunes/Deezer/Last.fm) |
| Coil 3 | 3.1.0 | Album cover image loading |
| Play Services Location | 21.3.0 | FusedLocationProvider |
| Compose BOM | 2025.04.00 | UI framework |
| Navigation Compose | 2.8.9 | Tab + nested routing |

Versions in `gradle/libs.versions.toml`. Toolchain: Kotlin 2.3.0, AGP 8.8.2, compileSdk 35, minSdk 26.

## Permissions

| Permission | Purpose | Android Version |
|-----------|---------|----------------|
| `INTERNET` | Music APIs, weather | All |
| `CAMERA` | Scene analysis | Runtime |
| `RECORD_AUDIO` | Audio analysis + voice input | Runtime |
| `ACCESS_FINE_LOCATION` | City + weather context | Runtime |
| `ACCESS_COARSE_LOCATION` | Fallback location | Runtime |
| `READ_MEDIA_AUDIO` | Local music scanning | 13+ (runtime) |
| `READ_EXTERNAL_STORAGE` | Local music scanning | ≤12 (runtime) |
| `MANAGE_EXTERNAL_STORAGE` | Gemma model files on external storage | 11+ (settings page) |

## Gemma 4 Model Setup

Model files searched in order:
1. Custom directory (configurable in Profile → Gemma 4 Model Settings, with folder picker)
2. App internal storage: `context.filesDir/models/`
3. ADB fallback: `/data/local/tmp/`

Two variants: `gemma-4-E2B-it.litertlm` (~2.6GB, speed) or `gemma-4-E4B-it.litertlm` (~3.6GB, quality). External storage paths require "All Files Access" permission (prompted in settings).

## Documentation

- `docs/api-research.md` — iTunes, Deezer, Last.fm, wttr.in API reference with field mappings
