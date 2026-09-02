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
├── player/      # ExoPlayer singleton playback manager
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
3. **AI Radio DJ** (`DjModeScreen`) — Song queue + DJ commentary loop: play song → `DjBrain` generates script → `TtsHelper` speaks → next song. Scripts are enriched with web facts via `SongInfoEnricher` and pre-generated during playback so the DJ talks instantly between songs. Queue persisted via PrefsManager.

### DJ Song Background & Script Generation

The DJ's *content* pipeline is separate from its playback pipeline, and both halves
must work when the network does not:

**Fact sources** (`SongInfoEnricher`), queried in parallel, each bounded by an 8s
timeout and each recording its own status:

| Source | Key? | Gives the DJ |
|--------|------|--------------|
| iTunes | no | genre, release year, album |
| Last.fm | yes | track wiki, artist bio, listener tags |
| Wikipedia | no | song creation background + artist story |
| NetEase Cloud Music | no | artist bio (mainland-reachable) |

**Wikipedia is blocked on mainland Chinese networks** (all language editions, since
2019), so it silently returns nothing for most users. That is why NetEase exists, and
why the Wikipedia host is user-overridable (`PrefsManager.wikipediaHost`, editable
under Settings → 维基百科镜像) so a mirror or proxy can be substituted.

**Script generation** (`DjBrain`) has two paths, and the prompts ask for a
creating-a-story in *both*:

- Gemma inference — the "tell the story" instruction is **unconditional**. Gating it
  on `info.hasStory` meant that whenever the web sources came back empty the prompt
  stopped asking for a story and the model produced filler. With no facts the prompt
  tells the model to draw on its own knowledge of the artist, and to talk about sound
  and mood rather than invent specifics it cannot know.
- Template fallback — composed as opener → background → closer from randomised pools.
  When even genre/year/album is missing, the middle beat falls back to an atmosphere
  line rather than being dropped.

Because a CPU backend is roughly an order of magnitude slower than GPU, the inference
budget is **per-backend** (`GEMMA_BUDGET_CPU_MS` / `GEMMA_BUDGET_GPU_MS`): one fixed
budget either starves CPU devices into the template path every time or makes GPU
devices wait for nothing. The long CPU budget is affordable only because scripts are
pre-generated while the previous song plays — and the opening script is warmed as soon
as the model finishes loading, so the listener rarely waits at all.

### Gemma Inference Backend

`Gemma4Client` builds its engine from `BackendPreference` (auto / gpu / cpu, persisted in
`PrefsManager.gemmaBackend`, selectable under Profile → Settings → Gemma 4 模型设置).

- `auto` (default) — GPU first, CPU as fallback. Many devices ship no OpenCL driver:
  the GPU backend **initializes fine and only fails on the first real inference**, so the
  recovery lives at the call site (`fallbackToCpu()`), not just in `initModel`.
- A confirmed GPU failure is persisted to `gemma_gpu_backend_broken` so later launches
  skip the doomed attempt; "Re-detect GPU" in settings clears it.
- Backend (re)loading must run on `Dispatchers.IO` — callers such as `DjBrain` are on Main
  and a synchronous 2.6GB load would ANR. It must also **not** re-acquire
  `GemmaCoordinator`'s mutex, which callers already hold (non-reentrant → deadlock).

### Package visibility (API 30+) — silent failures to watch for

`targetSdk = 35`, so anything that binds or queries an external service or app must be
declared in `<queries>`, or it fails **silently** — no exception, no log, feature just
dead. `AndroidManifest.xml` currently declares three intents:

| Intent action | Needed by | Symptom when missing |
|---|---|---|
| `android.intent.action.TTS_SERVICE` | `TtsHelper` | DJ intro never speaks |
| `android.speech.RecognitionService` | `PromptedRecScreen` mic | `isRecognitionAvailable()` false, button dead |
| `android.speech.action.RECOGNIZE_SPEECH` | `RecognizerIntent` activity path | recognition can't resolve a handler |

`Intent.ACTION_SEND` (share cards) needs **no** declaration: the system resolver has its
own visibility and the app never queries candidate targets itself.

Rule of thumb: when a feature silently does nothing on a real device, grep for
`bindService` / `TextToSpeech` / `SpeechRecognizer` / `packageManager.queryIntent` and
check `<queries>` first — the failure is invisible everywhere else.

### TTS (`TtsHelper`) — why the DJ can be silent

`TtsHelper` wraps `TextToSpeech`. Two things make or break it:

1. **Package visibility (API 30+).** `AndroidManifest.xml` must declare
   `<queries><intent><action android:name="android.intent.action.TTS_SERVICE"/></intent></queries>`.
   Without it the system hides TTS engines from `bindService()`, `TextToSpeech.initTts()`
   exhausts its candidate engines and dispatches `ERROR`, and `OnInitListener` **never**
   reports `SUCCESS`. This is the single most common cause of "TTS 引擎始终未就绪".
2. **Init is asynchronous and used to be silent about failures.** `TtsHelper` now records
   `initStatus`, the bound engine package and the selected voice, waits with a budget
   (`INIT_WAIT_MS`), **rebinds once** if the attempt stalls or fails, and returns a
   readable reason. `DjModeScreen` calls `prewarm()` when the screen opens, in parallel
   with the model load: binding is the one stage that cannot be pre-computed behind
   another, so doing it at Start time would put a second of silence between the music
   stopping and the DJ starting to talk.

Other behaviours worth knowing:

- The utterance progress listener is installed **once per binding**, not per utterance;
  completion is routed to continuations by utterance id. Installing it inside the
  coroutine raced with engine callbacks and occasionally hung until the safety timeout.
- `onStop` must complete the continuation too, or `stop()` hangs the caller.
- **`speakAndWait` is serialised** by an `AtomicBoolean` guard. The first chunk is
  queued with `QUEUE_FLUSH`, so a second concurrent caller would cut the first one
  off mid-sentence — and the debug panel's "test voice" button sits right next to a
  running DJ. A rejected second caller gets `TtsResult(ttsBusy)` instead.
- Missing voice data (`LANG_MISSING_DATA`) is a **warning, not a fatal error** — engines
  still speak with their default voice, and dropping the intro is worse than an accent.
  Only `LANG_NOT_SUPPORTED` for every candidate is fatal.
- Speech is routed to the music stream (`setAudioAttributes(USAGE_MEDIA)`) and every
  utterance holds `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` so it ducks playback instead of
  being buried under it.
- **Long text is split into chunks** (~60 CJK / 160 Latin chars, at sentence
  boundaries) and every chunk is queued up front so they play back-to-back without a
  gap. A single long utterance is the most common reason an intro dies halfway
  through: engines drop them, and one dropped utterance takes the whole script with it.
- **`speak()` returning an error means the service connection is gone**, not that the
  text was bad. It fires **no callback at all**, so `speakAndWait` cannot simply wait
  it out. `speakChunks` returns `null` in that case and `speakAndWait` rebinds the
  engine and retries once (`MAX_SPEAK_ATTEMPTS`). Without this the symptom is
  "朗读 speak() 被拒约" and a completely silent intro.

### DJ script length

Scripts are capped in `DjBrain` (`MAX_SCRIPT_CJK` / `MAX_SCRIPT_LATIN`) because small
on-device models treat "about 100 characters" as a suggestion and hand back two or
three times that. Current target is **20-25 seconds of speech** (~110 CJK chars):

| Path | Controlled by |
|------|---------------|
| Gemma output | `trimToSpokenLength()` — cuts at the last sentence boundary inside the cap |
| Template output | `STORY_SPOKEN_LEN` — the only lever, since templates have no cap of their own |

Keep `STORY_SPOKEN_LEN` sized so opener + background + closer lands near the cap;
otherwise the template path is *longer* than the model path it is standing in for.

**Invariant for `splitForSpeech`:** no emitted chunk may exceed the chunk limit,
*wherever* the over-long sentence appears in the input. The tempting shortcut —
only breaking up a long sentence when the accumulator is empty — lets a short
opener followed by one enormous run-on emit the whole run-on as a single chunk at
the end of the loop. That shape ("short opener, then one long comma-ridden
sentence") is exactly what a small model that has lost the thread produces, so it
is the case that matters most, not an edge case.
- `diagnostics()` returns a one-line snapshot (ready / init code / engine / voice / media
  volume) rendered in the debug panel, which also has a "测试朗读" self-test button.

### Persistence (PrefsManager + Gson)

All persistent data stored via `PrefsManager` (SharedPreferences + Gson serialization):

| Key | Data | Scope |
|-----|------|-------|
| `play_history` | `List<Song>` (max 1000) | Survives app restart |
| `current_playlist` | `List<Song>` | Survives app restart |
| `recent_playlists` | `List<List<Song>>` (max 3) | Survives app restart |
| `dj_queue` | `List<Song>` | Survives app restart |
| `local_songs_cache` | `List<Song>` | Survives app restart |
| `recommend_*_cache` | Playlists + Songs | Survives app restart |
| `custom_model_dir` | String | Persistent setting |
| `lastfm_api_key` | String | Persistent setting |
| `app_language` | `"zh"` / `"en"` | Persistent setting |
| `gemma_backend` | `"auto"` / `"gpu"` / `"cpu"` | Persistent setting |
| `gemma_gpu_backend_broken` | Boolean | Persistent setting |
| `debug_mode` | Boolean | Persistent setting |
| `wikipedia_host` | String (blank = default zh/en) | Persistent setting |

`MusicPlayerManager.play()` auto-persists: history (cap 1000), current playlist, and pushes old playlist to recent (max 3).

### i18n (Strings.kt)

`data/Strings.kt` object `S` — computed properties that return Chinese or English based on `PrefsManager.language`. All UI text goes through `S.*`. Gemma system prompt and user prompt are also language-aware (Chinese mode translates English weather to Chinese).

### Local Music (LocalMusicScanner)

Scans device via `MediaStore.Audio`, builds `Song` objects with `content://` URIs. Cached in PrefsManager. Integrated into `MusicRepository.searchSongs()` — local results appear first in all search flows.

### State Management

No ViewModel. Screens use `remember { mutableStateOf() }`. `MusicPlayerManager` is a singleton `object` with `StateFlow<PlaybackState>` and `StateFlow<List<Song>>` (history). `RecommendCache` is a singleton with disk-backed session cache.

## Key Dependencies

| Library | Version | Purpose |
|---------|---------|---------|
| LiteRT-LM | 0.10.0 | On-device Gemma 4 inference (GPU) |
| CameraX | 1.4.2 | Camera capture + frame analysis |
| Media3 ExoPlayer | 1.6.0 | Audio playback (local + streaming) |
| Retrofit | 2.11.0 | HTTP client (iTunes/Deezer/Last.fm) |
| Coil 3 | 3.1.0 | Album cover image loading |
| Play Services Location | 21.3.0 | FusedLocationProvider |
| Accompanist Permissions | 0.37.2 | Runtime permission UI |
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
