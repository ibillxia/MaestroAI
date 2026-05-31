# MaestroAI

AI-powered music discovery app for Android. Combines on-device Gemma 4 multimodal AI, real-time scene understanding (camera + microphone + GPS), chat-based recommendations, and an AI Radio DJ — all backed by iTunes, Deezer, Last.fm APIs and local music library scanning.

## Features

### Three-Tab Design

- **推荐 (Recommend)** — Personalized **For You** section (genres + artist similar picks driven by your local music portrait), Last.fm tag playlists, and Deezer trending charts. Empty playlist covers auto-fill from the first track.
- **发现 (Discover)** — Three AI-powered music discovery modes (see below)
- **我的 (Profile)** — Three sub-pages:
  - **设置 (Settings)** — language, Gemma model paths, Last.fm API key, music data sources
  - **本地音乐 (Local Music)** — scan device audio + generate a multi-dimensional **Music Portrait** (top genres, languages, artists)
  - **最近播放 (Recent Plays)** — timestamped play history (5,000-song cap) + weekly listening report with shareable PNG cards

### Discover: Three AI Music Discovery Modes

**1. Scene Rec (场景推歌)**
Camera + microphone + GPS sense your environment in real time. On-device Gemma 4 analyzes the scene, weather, and ambient audio to recommend contextually appropriate music.

**2. Prompted Rec (对话推歌)**
Chat-based interface — describe what you want to hear via text or voice input (Android SpeechRecognizer). AI extracts intent and searches for matching tracks. Supports multi-turn conversation ("换个快节奏的", "要英文歌").

**3. AI Radio DJ**
AI DJ hosts your playlist with personalized commentary. The DJ now opens each song with a 1–2 sentence intro before it plays (Gemma-generated when the model is loaded, with bilingual template fallbacks), then transitions between tracks with longer commentary. Adding a song outside an active session also triggers an immediate intro. TTS waits up to 5s for engine init, so opening the screen and tapping play "just works."

### Music Portrait (本地音乐画像)

After scanning your local library, generate a music portrait that summarizes your taste across four dimensions:

- **Overview** — total songs, unique artists, total listening hours
- **Language Distribution** — Chinese / English / Japanese / Korean / Other (CJK rule-based detection)
- **Top Genres** — top 5 genres, primary tag per artist via **Last.fm** with **on-device Gemma fallback**, results cached per-artist for re-runs
- **Top Artists** — top 10 artists by song count, with cover art from Last.fm

The portrait drives the **For You** section on the Recommend tab — top genres become tag-driven playlists, top artists become "similar picks" lists via `artist.getsimilar` + `artist.getTopTracks`. Generation runs on a background coroutine with live progress + ETA; concurrency with Scene Rec is coordinated by a global Gemma mutex so only one feature uses the engine at a time.

### Weekly Listening Report (听歌周报)

The Recent Plays sub-page surfaces a weekly report for the current ISO calendar week (Mon → Sun, local time) and the past 3 weeks via filter chips. Each report aggregates 8 dimensions:

1. Total plays + listening minutes
2. Top 5 songs
3. Top 5 artists (with cover art)
4. Top 3 genres + language distribution (reuses the artist-tag cache from the music portrait)
5. New artists this week (first-time plays vs. last week)
6. Hourly listening distribution (24-hour bar chart)
7. **Weekly keyword** — a 4-CJK-char / 12-ASCII-char mood label (Gemma-generated, with `<时段><流派>` template fallback like "深夜民谣" / "Late Night Folk")
8. Delta vs. last week (play count %, new artist count)

Tap **Share Card** in the top-right of the weekly report to render a full 9:16 portrait PNG with gradient background (mood-aware palette), watermark, and key stats. Save to `Pictures/MaestroAI/` via `MediaStore` (Android 10+) or share via `ACTION_SEND`.

### Music Playback

ExoPlayer (Media3) plays both 30-second API previews and full local audio files. Features:
- Persistent mini player bar across all tabs with progress indicator
- Full-screen player with album art, seek bar, skip controls
- **Playlist sheet**: tap queue icon on mini player to view current playlist + last 3 historical playlists
- All playlists and history (timestamped, 5,000-song cap) persisted to disk
- Coil 3 image cache configured globally — 25% memory + 100MB disk for fewer repeated downloads

### Local Music

Scan and import device audio files via MediaStore. Local songs appear in all search results alongside API results (local-first ranking). Supports playback of full-length local files via `content://` URIs.

### Bilingual (中/EN)

Full Chinese and English support. Language toggle in Profile settings. When set to Chinese, Gemma automatically translates English weather data to Chinese in scene descriptions.

## Build

```bash
./gradlew assembleDebug     # Build debug APK (~68MB)
./gradlew installDebug      # Build & install to device
```

Requirements:
- Android Studio with JDK 17+
- Android SDK (compileSdk 35, minSdk 26)

## Tech Stack

| Component | Technology |
|-----------|-----------|
| UI | Jetpack Compose + Material 3 |
| AI Inference | LiteRT-LM 0.10.0 (Gemma 4, GPU accelerated) |
| Camera | CameraX 1.4.2 |
| Audio Playback | Media3 ExoPlayer 1.6.0 |
| Music APIs | iTunes Search + Deezer + Last.fm |
| Location | Play Services Location 21.3.0 |
| Weather | wttr.in (free, no key) |
| Networking | Retrofit 2.11.0 + OkHttp 4.12.0 |
| Image Loading | Coil 3.1.0 |
| Persistence | SharedPreferences + Gson |
| Language | Kotlin 2.3.0 |

## AI Model Setup

Scene Rec and AI Radio DJ use a Gemma 4 `.litertlm` model on device:

| Model | Size | Characteristics |
|-------|------|-----------------|
| `gemma-4-E2B-it.litertlm` | ~2.6 GB | Speed-optimized |
| `gemma-4-E4B-it.litertlm` | ~3.6 GB | Quality-optimized |

Configure the model directory in Profile → Gemma 4 Model Settings (supports folder picker or manual path). Or push via ADB:

```bash
adb push gemma-4-E2B-it.litertlm /data/local/tmp/
```

Without a model, Discover features fall back to manual text input or template-based DJ scripts.

## Music APIs

| API | Auth | Used For |
|-----|------|----------|
| [iTunes Search](https://developer.apple.com/library/archive/documentation/AudioVideo/Conceptual/iTuneSearchAPI/) | None | Primary search + 30s previews |
| [Deezer](https://developers.deezer.com/api) | None | Fallback search + charts |
| [Last.fm](https://www.last.fm/api) | API Key (free) | Chart data + genre browsing |
| [wttr.in](https://wttr.in) | None | Weather context for scene analysis |

Last.fm API key configurable in Profile settings. See `docs/api-research.md` for detailed API documentation.

## Data Persistence

All user data persisted via SharedPreferences + Gson:

| Data | Max Size | Survives Restart |
|------|---------|-----------------|
| Play history (timestamped, `play_history_v2`) | 5,000 entries | Yes |
| Current playlist | Unlimited | Yes |
| Recent playlists | 3 lists | Yes |
| DJ queue | Unlimited | Yes |
| Local music cache | Unlimited | Yes |
| Recommend cache | Session | Yes |
| Music portrait (genres / languages / top artists) | 1 snapshot | Yes |
| Artist tag cache (Last.fm + Gemma fallback) | Per artist | Yes |
| Weekly report cache | Per week | Yes |
| Settings | - | Yes |

Legacy `play_history` (untimestamped) is auto-migrated to `play_history_v2` once on first launch — old entries are flagged `LEGACY_TIMESTAMP` and excluded from time-window aggregations like the weekly report.

## Architecture

```
com.maestro.ai/
├── ai/
│   ├── Gemma4Client              # LiteRT-LM wrapper (bilingual prompts) — image + text
│   ├── GemmaCoordinator          # Global mutex (Scene / Portrait / Weekly owners)
│   ├── GemmaPortraitClient       # Text-only inference: artist genre + weekly keyword
│   ├── MusicPortraitGenerator    # Last.fm enrich + Gemma fallback + aggregate (Progress flow)
│   ├── WeeklyReportGenerator     # Aggregate 1 ISO calendar week + Gemma keyword
│   ├── ShareCardRenderer         # Compose GraphicsLayer → PNG → FileProvider/MediaStore
│   ├── SceneAnalyzer             # CameraX 16×16 change detection
│   ├── AudioAnalyzer             # Mic RMS/ZCR feature extraction
│   ├── LocationWeatherHelper     # GPS + wttr.in weather
│   ├── SceneMusicRecommender     # Scene → keywords → music search
│   ├── ChatRecommender           # Multi-turn chat → keyword extraction
│   ├── DjBrain                   # DJ scripts + per-song intros (Gemma + templates)
│   ├── TtsHelper                 # Android TTS wrapper, awaits engine init up to 5s
│   └── StoragePathUtil           # SAF URI → filesystem path
├── data/
│   ├── PrefsManager              # All persistence (Gson + SharedPrefs) + v2 migration
│   ├── Strings (S)               # i18n (150+ bilingual strings)
│   ├── api/MusicApi              # ITunesApi + DeezerApi + LastFmApi (incl. artist endpoints)
│   ├── model/
│   │   ├── Song / Playlist
│   │   ├── PlayHistoryEntry      # song + playedAt timestamp + isLegacy helper
│   │   ├── ArtistTagCacheEntry   # genres + cover + source (LASTFM/GEMMA/UNKNOWN)
│   │   ├── MusicPortrait         # totals + lang/genre/artist stats + coverage
│   │   └── WeeklyReport          # 8-dimension aggregate + delta-vs-last-week
│   └── repository/
│       ├── MusicRepository       # 3-tier search (local → iTunes → Deezer) + For You
│       │                         #   getForYouGenrePlaylists / ArtistPlaylists
│       │                         #   getSimilarArtistTracks (artist.getsimilar + getTopTracks)
│       │                         #   negative-id routing in getPlaylistSongs
│       └── LocalMusicScanner     # MediaStore audio scanning
├── player/
│   └── MusicPlayerManager        # ExoPlayer singleton + timestamped history + auto-persist
└── ui/
    ├── MainScreen                # NavHost (10 routes) + bottom tabs
    ├── discover/
    │   ├── DiscoverScreen        # Feature list (3 cards)
    │   ├── SceneRecScreen        # Camera AI scene analysis
    │   ├── PromptedRecScreen     # Chat + voice input
    │   └── DjModeScreen          # AI Radio DJ + queue (uses Gemma4Client + DjBrain.generateIntro)
    ├── recommend/
    │   └── RecommendScreen       # For You + Last.fm playlists + trending (cached)
    ├── profile/
    │   ├── ProfileScreen         # Slim — 3-row navigation page
    │   ├── SettingsScreen        # Language / Gemma path / Last.fm key / API sources
    │   ├── LocalMusicScreen      # Scan + portrait generation (progress + ETA)
    │   ├── RecentPlaysScreen     # Filtered history + weekly report entry card
    │   ├── WeeklyReportScreen    # Multi-week chips + 8-dim report + share button
    │   ├── ShareCardSheet        # 9:16 BottomSheet preview + save / share
    │   └── components/
    │       ├── PortraitDashboard # Overview / language / genre / top-artists cards
    │       └── WeeklyReportCard  # WeeklyKeywordCard + HourlyChart
    └── player/
        ├── MiniPlayerBar         # Mini player + playlist sheet
        └── PlayerScreen          # Full-screen player
```

## Credits

- Scene analysis architecture inspired by [VisionAI-Companion](https://github.com/user/VisionAI-Companion)
- Music data: iTunes Search API, Deezer API, Last.fm API

## Design Docs

- `docs/api-research.md` — iTunes / Deezer / Last.fm / wttr.in API field reference
- `docs/superpowers/specs/2026-05-31-profile-restructure-portrait-weekly-report-design.md` — spec for the profile restructure, music portrait, and weekly report features
- `docs/superpowers/plans/2026-05-31-profile-restructure-portrait-weekly-report.md` — 25-task implementation plan for the same
