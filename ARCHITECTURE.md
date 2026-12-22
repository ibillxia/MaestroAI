# MaestroAI — Architecture (index)

> Single source of truth for product behaviour is `README.md`.
> Build / contribution guidance for AI assistants is `CLAUDE.md`.
> This file is only an index + a short map. Do not duplicate the
> architecture tree or the API table here — the previous version of
> this file did exactly that and went stale (it still described the
> retired NeteaseCloudMusic API, a 30-song history cap and "no
> persistence", all of which were wrong by 2026-05-31).

## What it is

Android music-discovery app. On-device Gemma 4 (LiteRT-LM) analyses
the scene (camera + microphone + GPS/weather) and recommends music;
a chat mode and an AI Radio DJ do the same from text / a queue.
Playback is ExoPlayer (Media3). Local music is scanned from
MediaStore and ranked first in search results.

## Current stack (2026-06-16, branch `optimize/p0-batch1`)

- Language: Kotlin 2.3.0, UI: Jetpack Compose + Material 3
- AI: LiteRT-LM 0.10.0, Gemma 4 E2B (~2.6 GB) / E4B (~3.6 GB)
- Playback: Media3 ExoPlayer 1.6.0
- Music APIs: iTunes Search (primary, 30 s previews), Deezer
  (fallback + charts), Last.fm (charts / tags, needs a free API key)
- Weather: wttr.in. Location: Play Services Location 21.3.0
- Networking: Retrofit 2.11.0 + OkHttp 4.12.0, Gson
- Images: Coil 3.1.0. Camera: CameraX 1.4.2
- Build: Gradle KTS, AGP 8.8.2, compileSdk 35, minSdk 26, JDK 17
- Persistence: play history in Room (`data/db/`, `HistoryStore`),
  settings in Preferences DataStore (`SettingsStore`), both with
  in-memory caches + one-time SharedPreferences migration;
  caches/playlists still SharedPreferences + Gson
- Tests / CI: GitHub Actions runs `testDebugUnitTest`,
  `lintDebug` and `assembleDebug` on push / PR to `main`
  (`.github/workflows/ci.yml`). Unit tests live under
  `app/src/test/` and cover only pure, JVM-testable logic:
  `AiOutputParser`, `WeeklyStats`, `HistoryMigration`,
  `WeeklyReportGenerator.currentWeekStart` and
  `MusicPortraitGenerator.detectLanguage` / `normalizeGenre`.

## Module map

```
app/src/main/java/com/maestro/ai/
├── ai/          # Gemma clients, scene/audio analysis, recommenders,
│                # portrait + weekly-report generators, TTS, DJ brain
├── data/        # PrefsManager, Strings (i18n), api/, model/, repository/
├── player/      # MusicPlayerManager (ExoPlayer singleton)
└── ui/          # Compose screens + navigation (MainScreen, 10 routes)
```

Full per-file map: `README.md` ("Architecture" section) and
`CLAUDE.md` ("Architecture", "Navigation", "Music Data Sources").

## Data flow (one paragraph)

`SceneRecScreen` → CameraX frame + `AudioAnalyzer` (RMS/ZCR) +
`LocationWeatherHelper` → `Gemma4Client.analyzeScene()` →
`SceneMusicRecommender` parses `场景 / 关键词 / 氛围` and calls
`MusicRepository.searchSongs()` (local → iTunes → Deezer) →
ExoPlayer plays the 30 s preview or the full local file.
`GemmaCoordinator` is a global mutex: only one of Scene / Portrait /
Weekly may use the engine at a time.

## Known limitations (current, not aspirational)

1. Model is not in the APK — the user places the `.litertlm`
   file manually (see `README.md` "AI Model Setup").
2. Non-local playback is 30 s previews only.
3. Background playback via MediaSession since the P1
   MediaSession batch: `PlaybackService` (mediaPlayback FGS)
   hosts the session on the shared ExoPlayer, the whole queue
   is loaded as media items with metadata, and notification /
   lock-screen next-previous sync back into UI state + history.
   Needs POST_NOTIFICATIONS on Android 13+ for the notification
   UI (requested at startup; playback works without it).
4. Play history (cap 5,000) lives in Room since the P1 Room
   batch: single-row append + dedup + trim, in-memory cache for
   the synchronous readers, legacy JSON migrated once and then
   deleted (JSON fallback kept if Room cannot open). Settings
   (model dir, language) live in Preferences DataStore since
   the P1 DataStore batch, same cache + migration pattern;
   caches/playlists are still SharedPreferences + Gson
   whole-JSON rewrites.
5. ViewModels for every screen (P1 ViewModel batches):
   player/settings first, then Recommend / Scene / Prompted /
   DJ / LocalMusic / WeeklyReport / RecentPlays / Profile /
   Main. Screens keep only pure UI toggles (expand/collapse,
   sheet/tab selection) in `remember`; the
   `MusicPlayerManager` singleton stays for background
   playback. No DI yet.
6. `targetSdk` is 35. (Accompanist Permissions removed in P1 batch 3; runtime permissions use Activity Result APIs via `ui/PermissionState.kt`.)
7. `MANAGE_EXTERNAL_STORAGE` is intentionally retained for now:
   the Gemma model is loaded by filesystem path from a
   user-chosen directory, and SAF URIs alone cannot supply that
   path. Dropping the permission needs a copy-to-private-storage
   flow first. Cleartext traffic is already forbidden via
   `network_security_config.xml` (all APIs are HTTPS).

## Where to change things

- New music endpoint: `data/api/MusicApi.kt` → `MusicRepository.kt`
  → callers go through `MusicRepository.searchSongs()`.
- New screen: `ui/{feature}/{Feature}Screen.kt` + route in
  `ui/MainScreen.kt`.
- AI behaviour: system prompt in `Gemma4Client.kt`; parsing of
  its output lives in `ai/AiOutputParser.kt` (unit-tested —
  change the parser and its tests together).
- Weekly aggregation: `ai/WeeklyStats.kt` (pure, unit-tested);
  `WeeklyReportGenerator` only adds caching + the Gemma keyword.
