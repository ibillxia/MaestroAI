# MaestroAI - Technical Architecture Document

## Quick Start

**What is MaestroAI?**
An Android music app that uses on-device AI (Gemma-4 LLM) to analyze your surroundings (camera + microphone) and recommend music that fits your current scene and mood.

**Tech Stack:**
- Language: Kotlin (100%)
- UI: Jetpack Compose + Material3
- Music: ExoPlayer (Media3) + NeteaseCloudMusic API
- AI: Gemma-4 via LiteRT-LM (on-device inference)
- Build: Gradle KTS, AGP 8.8.2

**Build:** `./gradlew assembleDebug` (5-10 min cold build)

---

## Architecture at a Glance

```
UI (Compose)
    ↓
Business Logic (Managers)
    ├─ MusicPlayerManager (ExoPlayer)
    ├─ Gemma4Client (AI model)
    ├─ SceneAnalyzer (Camera)
    └─ AudioAnalyzer (Microphone)
    ↓
Data Layer (Repository)
    ├─ MusicRepository
    └─ MusicApi (Retrofit)
    ↓
External Services
    ├─ NeteaseCloudMusic API
    ├─ LiteRT-LM (on-device)
    ├─ CameraX (hardware)
    └─ AudioRecord (hardware)
```

---

## Core Components

### 1. MusicPlayerManager
**Role:** Playback state machine  
**Key Feature:** Singleton with StateFlow  
**State:** CurrentSong, IsPlaying, Position, Duration, Playlist  
**Updates:** Every 500ms during playback  

### 2. Gemma4Client
**Role:** On-device LLM inference  
**Model:** Gemma-4-E2B (2B) or E4B (4B quantized)  
**Input:** Camera frame + audio description  
**Output:** Scene + keywords + mood (structured text)  
**Optimization:** Mutex-protected, 5-frame memory reset  

### 3. SceneAnalyzer
**Role:** Intelligent camera frame processing  
**Optimization:** 16×16 thumbnail for scene detection (low cost)  
**Full Processing:** Only when scene changes >10%  
**Output:** Bitmap to Gemma4Client  

### 4. AudioAnalyzer
**Role:** 2-second audio feature extraction  
**Features:** RMS (volume) + ZCR (frequency)  
**Output:** Human-readable description  

### 5. MusicRepository
**Role:** API client + JSON parsing  
**API:** NeteaseCloudMusic (via public proxy)  
**Endpoints:** Playlists, Songs, Search, URLs  
**Resilience:** Soft fail (empty list on error)  

---

## Data Models

```kotlin
data class Song(
    val id: Long,
    val name: String,
    val artist: String,
    val album: String,
    val coverUrl: String,
    val duration: Long,      // ms
    val url: String? = null  // lazy-loaded
)

data class Playlist(
    val id: Long,
    val name: String,
    val coverUrl: String,
    val description: String,
    val songs: List<Song> = emptyList()
)

data class PlaybackState(
    val currentSong: Song?,
    val isPlaying: Boolean,
    val position: Long,
    val duration: Long,
    val playlist: List<Song>,
    val currentIndex: Int,
    val isLoading: Boolean
)
```

---

## Three Main Features

### 1. Recommendations Tab (推荐)
- Shows 6 recommended playlists (carousel)
- Shows ~20 new songs (list)
- Tap playlist → browse songs
- Tap song → play with queue

### 2. Discover Tab (发现) - AI Scene Analysis
- **Step 1:** Camera + audio permissions
- **Step 2:** Start analysis (loads Gemma-4 model)
- **Step 3:** Camera preview with real-time analysis
- **Step 4:** Every 5 seconds:
  - Capture audio context
  - Analyze camera frame
  - Query Gemma-4 for scene + keywords
  - Search music
  - Display results
- **Fallback:** Manual text input when model unavailable

### 3. Profile Tab (我的)
- Play history (max 30 songs)
- API endpoint configuration
- User placeholder info

---

## Playback & Player

**MiniPlayerBar:** Always visible when song playing
- Tap to expand → PlayerScreen (full-screen)
- Play/pause, skip next, progress bar

**PlayerScreen:** Full-screen player
- Album cover, song info
- Seekable progress bar
- Play/pause, previous/next
- Collapse to mini player

---

## AI Pipeline Deep Dive

### Step 1: Camera Frame Acquisition
```
CameraX → YUV420 frames @ 30fps
    ↓
SceneAnalyzer extracts 16×16 thumbnail
    ↓
Compare to previous frame
    ↓
If change > 10% OR 2+ seconds elapsed:
    └─ Convert to Bitmap (YUV→NV21→JPEG→Bitmap)
    └─ Scale to 512px max
    └─ Pass to Gemma4Client
```

### Step 2: Audio Context
```
AudioRecord captures 2s @ 16kHz mono
    ↓
Compute RMS (volume in dB)
Compute ZCR (frequency indicator)
    ↓
Generate description:
"环境安静，有中频声音"
```

### Step 3: LLM Inference
```
Input:
  - Image (Bitmap)
  - Audio description (String)
  - System prompt (Chinese)

Gemma-4-E2B processes via LiteRT-LM (GPU)

Output (structured):
  场景: 安静咖啡馆
  关键词: 咖啡,轻松,爵士,放松,舒适
  氛围: 轻松
```

### Step 4: Search & Recommend
```
Extract keywords (top 3)
Query: "咖啡 轻松 爵士"
    ↓
MusicRepository.searchSongs(query, limit=15)
    ↓
Parse JSON → List<Song>
    ↓
Display in DiscoverScreen
```

---

## Network Configuration

**Default API:** `https://netease-cloud-music-api-five-roan.vercel.app`

**Configurable via:** ProfileScreen → API 服务地址

**HTTP Client:** OkHttp 4.12.0
- Connect timeout: 15s
- Read timeout: 15s
- Logging interceptor: BASIC level

**Retrofit:** 2.11.0 with Gson converter

---

## Permissions

**Declared:**
```xml
INTERNET (background)
CAMERA (runtime request in DiscoverScreen)
RECORD_AUDIO (runtime request in DiscoverScreen)
MANAGE_EXTERNAL_STORAGE (declared but unused)
```

**Runtime Requests:** Via Accompanist-Permissions composable

---

## State Management

**Pattern:** Compose `remember { mutableStateOf() }` + coroutines

**No ViewModel:** State is local to composables

**Async Work:** `scope.launch { }` with try-catch

**ExoPlayer State:** Exposed via StateFlow
```kotlin
MusicPlayerManager.state.collectAsState()
MusicPlayerManager.history.collectAsState()
```

---

## Performance Optimizations

### Camera Analysis
- 16×16 thumbnail extraction: <1ms per frame
- Full Bitmap conversion: ~50ms (only on scene change)
- Buffer reuse: ByteArrayOutputStream, NV21 cache

### Audio Analysis
- 2-second capture: Non-blocking (Dispatchers.IO)
- Simple RMS + ZCR: O(N) complexity

### Model Inference
- Mutex-protected: Prevents concurrent calls
- Conversation reset every 5 frames
- GPU backend: LiteRT-LM acceleration

### Music API
- 15s timeout (reasonable for mobile)
- Soft failures (empty list instead of crash)
- Image caching via Coil

---

## File Organization

```
app/src/main/java/com/maestro/ai/
├── MaestroApp.kt                  # Application class
├── ui/
│   ├── MainActivity.kt            # Activity
│   ├── MainScreen.kt              # Navigation root + 3 tabs
│   ├── discover/DiscoverScreen.kt # AI tab
│   ├── recommend/RecommendScreen.kt # Playlists tab
│   ├── profile/ProfileScreen.kt   # History tab
│   ├── player/
│   │   ├── PlayerScreen.kt
│   │   └── MiniPlayerBar.kt
│   └── theme/Theme.kt
├── ai/
│   ├── Gemma4Client.kt
│   ├── SceneAnalyzer.kt
│   ├── AudioAnalyzer.kt
│   └── SceneMusicRecommender.kt
├── player/
│   └── MusicPlayerManager.kt
└── data/
    ├── api/MusicApi.kt
    ├── repository/MusicRepository.kt
    └── model/Song.kt
```

---

## Build Targets

| Target | SDK | Purpose |
|--------|-----|---------|
| Compile | 35 | Latest features |
| Target | 35 | Distribution target |
| Min | 26 | Oldest supported (Android 8.0) |

**Kotlin:** 2.3.0 (latest compiler)  
**JVM:** Java 17  
**AGP:** 8.8.2

---

## Known Limitations

1. **Model Distribution:** Gemma-4 not in APK (manual device placement)
2. **No Offline:** All features require internet
3. **No Accounts:** Public API, no auth
4. **No Persistence:** History lost on app restart
5. **No Tests:** Manual testing only
6. **No CI/CD:** No GitHub Actions configured

---

## Adding Features

### Add Music Search Endpoint
1. Add method to `MusicApi.kt` (Retrofit interface)
2. Implement in `MusicRepository.kt` (JSON parsing)
3. Use in composable via `repository.methodName()`

### Add New Screen
1. Create composable in `ui/{feature}/{FeatureScreen}.kt`
2. Add to `BottomTab` enum in `MainScreen.kt`
3. Add route to NavHost in `MainScreen`

### Modify AI Behavior
1. Edit system prompt in `Gemma4Client.kt` (SYSTEM_PROMPT)
2. Adjust sampling config (topK, topP, temperature)
3. Test with different models (E2B vs E4B)

---

## Debugging Tips

**Logcat Tags:**
- `MusicPlayer` - ExoPlayer operations
- `MusicRepository` - API calls
- `Gemma4Client` - AI inference
- `SceneAnalyzer` - Camera frames
- `AudioAnalyzer` - Microphone capture
- `Discover` - UI layer

**Crash Investigation:**
1. Check Android Studio Logcat
2. Enable HttpLoggingInterceptor BODY level
3. Verify permissions granted
4. Test model file existence

---

## References

- Jetpack Compose: https://developer.android.com/compose
- CameraX: https://developer.android.com/training/camerax
- Media3/ExoPlayer: https://developer.android.com/media/media3
- LiteRT-LM: https://ai.google.dev/edge/litert
- NeteaseCloudMusicApi: https://github.com/Binaryify/NeteaseCloudMusicApi
- Retrofit: https://square.github.io/retrofit/
- Coil: https://coil-kt.github.io/coil/

---

**Created:** 2026-04-29  
**Status:** Complete
