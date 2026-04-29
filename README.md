# MaestroAI

AI-powered music discovery app for Android. Combines on-device Gemma 4 multimodal AI, real-time scene understanding (camera + microphone + GPS), chat-based recommendations, and an AI Radio DJ — all backed by iTunes, Deezer, Last.fm APIs and local music library scanning.

## Features

### Three-Tab Design

- **推荐 (Recommend)** — Genre-based playlists via Last.fm tags + trending songs from Deezer charts, with iTunes search fallback
- **发现 (Discover)** — Three AI-powered music discovery modes (see below)
- **我的 (Profile)** — Settings (language, Gemma model, Last.fm API key), local music scanning, play history (persisted, 1000 songs)

### Discover: Three AI Music Discovery Modes

**1. Scene Rec (场景推歌)**
Camera + microphone + GPS sense your environment in real time. On-device Gemma 4 analyzes the scene, weather, and ambient audio to recommend contextually appropriate music.

**2. Prompted Rec (对话推歌)**
Chat-based interface — describe what you want to hear via text or voice input (Android SpeechRecognizer). AI extracts intent and searches for matching tracks. Supports multi-turn conversation ("换个快节奏的", "要英文歌").

**3. AI Radio DJ**
AI DJ hosts your playlist with personalized commentary between songs. After each track, Gemma 4 generates a 10-15 second DJ script (song background, why it was recommended), spoken via Android TTS. Queue persists across sessions.

### Music Playback

ExoPlayer (Media3) plays both 30-second API previews and full local audio files. Features:
- Persistent mini player bar across all tabs with progress indicator
- Full-screen player with album art, seek bar, skip controls
- **Playlist sheet**: tap queue icon on mini player to view current playlist + last 3 historical playlists
- All playlists and history persisted to disk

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
| Play history | 1000 songs | Yes |
| Current playlist | Unlimited | Yes |
| Recent playlists | 3 lists | Yes |
| DJ queue | Unlimited | Yes |
| Local music cache | Unlimited | Yes |
| Recommend cache | Session | Yes |
| Settings | - | Yes |

## Architecture

```
com.maestro.ai/
├── ai/
│   ├── Gemma4Client              # LiteRT-LM wrapper (bilingual prompts)
│   ├── SceneAnalyzer             # CameraX 16×16 change detection
│   ├── AudioAnalyzer             # Mic RMS/ZCR feature extraction
│   ├── LocationWeatherHelper     # GPS + wttr.in weather
│   ├── SceneMusicRecommender     # Scene → keywords → music search
│   ├── ChatRecommender           # Multi-turn chat → keyword extraction
│   ├── DjBrain                   # DJ script generation (Gemma + templates)
│   ├── TtsHelper                 # Android TTS wrapper (bilingual)
│   └── StoragePathUtil           # SAF URI → filesystem path
├── data/
│   ├── PrefsManager              # All persistence (Gson + SharedPrefs)
│   ├── Strings (S)               # i18n (60+ bilingual strings)
│   ├── api/MusicApi              # ITunesApi + DeezerApi + LastFmApi
│   ├── model/Song                # Song, Playlist data classes
│   └── repository/
│       ├── MusicRepository       # 3-tier search (local → iTunes → Deezer)
│       └── LocalMusicScanner     # MediaStore audio scanning
├── player/
│   └── MusicPlayerManager        # ExoPlayer singleton + auto-persist
└── ui/
    ├── MainScreen                # NavHost (6 routes) + bottom tabs
    ├── discover/
    │   ├── DiscoverScreen        # Feature list (3 cards)
    │   ├── SceneRecScreen        # Camera AI scene analysis
    │   ├── PromptedRecScreen     # Chat + voice input
    │   └── DjModeScreen          # AI Radio DJ + queue
    ├── recommend/
    │   └── RecommendScreen       # Playlists + trending (cached)
    ├── profile/
    │   └── ProfileScreen         # Settings + local music + history
    └── player/
        ├── MiniPlayerBar         # Mini player + playlist sheet
        └── PlayerScreen          # Full-screen player
```

## Credits

- Scene analysis architecture inspired by [VisionAI-Companion](https://github.com/user/VisionAI-Companion)
- Music data: iTunes Search API, Deezer API, Last.fm API
