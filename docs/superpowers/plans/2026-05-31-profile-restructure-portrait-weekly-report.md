# Profile 重构 + 本地音乐画像 + 听歌周报 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Restructure Profile into 3 sub-pages (Settings / Local Music / Recent Plays), add a Last.fm + Gemma-driven local music portrait that powers a "For You" recommend section, and add a weekly listening report with shareable PNG cards.

**Architecture:** Continues the project's existing style — singleton `object`s + `mutableStateOf` / `StateFlow` (no ViewModel, no DI). New AI logic in `ai/` package, new screens in `ui/profile/`. Persistence stays in `PrefsManager` with new keys + a one-time migration of old `play_history` to a new `play_history_v2` that carries timestamps.

**Tech Stack:** Kotlin 2.3.0, Jetpack Compose (Material 3, BOM 2025.04.00), Navigation Compose 2.8.9, Retrofit 2.11.0, LiteRT-LM 0.10.0 (on-device Gemma 4), Coil 3, Gson, Media3 ExoPlayer.

**Spec:** `docs/superpowers/specs/2026-05-31-profile-restructure-portrait-weekly-report-design.md`

**Testing approach:** This codebase has no automated test infrastructure (per CLAUDE.md). The verification rhythm for each task is:

1. Implement.
2. Run `./gradlew assembleDebug` to verify compilation. **Expected: `BUILD SUCCESSFUL`.**
3. For UI tasks: `./gradlew installDebug` to a connected device + manual smoke check.
4. Commit.

If a task introduces non-trivial logic that benefits from a unit test, the task adds the test (`androidx.test.ext:junit` + Robolectric for SharedPreferences-backed code if needed). Otherwise we lean on `assembleDebug` + manual QA against the QA checklist in the spec.

---

## File Structure

### New files

```
app/src/main/java/com/maestro/ai/
├── ai/
│   ├── GemmaCoordinator.kt            Global Gemma engine mutex (Scene/Portrait/Weekly)
│   ├── GemmaPortraitClient.kt         Text-only Gemma inference (genre / weekly keyword)
│   ├── MusicPortraitGenerator.kt      Last.fm enrich + Gemma fallback + aggregation
│   ├── WeeklyReportGenerator.kt       Aggregates a single week from play_history_v2
│   └── ShareCardRenderer.kt           Compose graphicsLayer → PNG → FileProvider/MediaStore
├── data/
│   └── model/
│       ├── PlayHistoryEntry.kt        Song + playedAt timestamp
│       ├── ArtistTagCacheEntry.kt     Cached tags per artist (LASTFM/GEMMA/UNKNOWN)
│       ├── MusicPortrait.kt           Aggregated library stats
│       └── WeeklyReport.kt            Aggregated weekly stats
└── ui/
    └── profile/
        ├── SettingsScreen.kt          Settings sub-page (split out of ProfileScreen)
        ├── LocalMusicScreen.kt        Scan + portrait sub-page
        ├── RecentPlaysScreen.kt       History list + weekly report entry
        ├── WeeklyReportScreen.kt      Weekly report detail (multi-week chips)
        ├── ShareCardSheet.kt          Bottom sheet rendering shareable card
        └── components/
            ├── PortraitDashboard.kt   Reusable portrait composables
            └── WeeklyReportCard.kt    Reusable report sub-cards

app/src/main/res/xml/
└── file_paths.xml                     FileProvider path config
```

### Modified files

```
app/src/main/AndroidManifest.xml                        Register FileProvider
app/src/main/java/com/maestro/ai/ai/Gemma4Client.kt     Drop private mutex; route through GemmaCoordinator; add generateText()
app/src/main/java/com/maestro/ai/data/PrefsManager.kt   New keys + history v2 migration
app/src/main/java/com/maestro/ai/data/Strings.kt        New i18n entries
app/src/main/java/com/maestro/ai/data/api/MusicApi.kt   New LastFm artist endpoints
app/src/main/java/com/maestro/ai/data/repository/MusicRepository.kt   "For You" methods + negative-id branch
app/src/main/java/com/maestro/ai/player/MusicPlayerManager.kt         Write PlayHistoryEntry on play()
app/src/main/java/com/maestro/ai/ui/MainScreen.kt                     New composable routes
app/src/main/java/com/maestro/ai/ui/profile/ProfileScreen.kt          Slim to navigation only
app/src/main/java/com/maestro/ai/ui/recommend/RecommendScreen.kt      "For You" top section
.gitignore                                                            Add .superpowers/
```

---

## Task 1: Add `.superpowers/` to .gitignore

**Why first:** The brainstorming session left `.superpowers/` untracked in the working tree. Catch it before it gets accidentally committed.

**Files:**
- Modify: `.gitignore`

- [ ] **Step 1: Append to .gitignore**

Add to the bottom of `.gitignore`:

```
# Superpowers brainstorming session artifacts
.superpowers/
```

- [ ] **Step 2: Verify**

Run: `git status`
Expected: `.superpowers/` is no longer in untracked files.

- [ ] **Step 3: Commit**

```bash
git add .gitignore
git commit -m "chore: ignore .superpowers/ brainstorming artifacts"
```

---

## Task 2: New data models

**Files:**
- Create: `app/src/main/java/com/maestro/ai/data/model/PlayHistoryEntry.kt`
- Create: `app/src/main/java/com/maestro/ai/data/model/ArtistTagCacheEntry.kt`
- Create: `app/src/main/java/com/maestro/ai/data/model/MusicPortrait.kt`
- Create: `app/src/main/java/com/maestro/ai/data/model/WeeklyReport.kt`

- [ ] **Step 1: Create `PlayHistoryEntry.kt`**

```kotlin
package com.maestro.ai.data.model

/**
 * Persisted play history entry. `playedAt = 0L` indicates an entry migrated
 * from the legacy timestamp-less `play_history` and should be excluded from
 * time-window aggregations (e.g. weekly report).
 */
data class PlayHistoryEntry(
    val song: Song,
    val playedAt: Long
)
```

- [ ] **Step 2: Create `ArtistTagCacheEntry.kt`**

```kotlin
package com.maestro.ai.data.model

/**
 * Persisted per-artist tag cache used by the music portrait generator.
 * `genres` are normalized (lowercased, hyphens → spaces, trimmed).
 */
data class ArtistTagCacheEntry(
    val artist: String,
    val genres: List<String>,
    val coverUrl: String,
    val source: TagSource,
    val cachedAt: Long
)

enum class TagSource { LASTFM, GEMMA, UNKNOWN }
```

- [ ] **Step 3: Create `MusicPortrait.kt`**

```kotlin
package com.maestro.ai.data.model

/**
 * Aggregated profile of the user's local library, generated from the
 * scanned songs + Last.fm/Gemma enrichment.
 */
data class MusicPortrait(
    val totalSongs: Int,
    val totalArtists: Int,
    val totalDurationMs: Long,
    val languageDist: List<LanguageStat>,
    val genreDist: List<GenreStat>,
    val topArtists: List<ArtistStat>,
    val generatedAt: Long,
    val coverage: PortraitCoverage
)

data class LanguageStat(
    val code: String,        // "zh" / "en" / "ja" / "ko" / "other"
    val displayName: String, // localized display name
    val count: Int
)

data class GenreStat(
    val name: String,
    val count: Int
)

data class ArtistStat(
    val name: String,
    val songCount: Int,
    val coverUrl: String = ""
)

data class PortraitCoverage(
    val genreFromLastFm: Int,
    val genreFromGemma: Int,
    val genreUnknown: Int
)
```

- [ ] **Step 4: Create `WeeklyReport.kt`**

```kotlin
package com.maestro.ai.data.model

/**
 * Aggregated stats for a single ISO calendar week (Mon 00:00 — next Mon 00:00, local time).
 */
data class WeeklyReport(
    val weekStart: Long,
    val weekEnd: Long,
    val totalPlays: Int,
    val totalDurationMs: Long,
    val topSongs: List<SongPlayStat>,
    val topArtists: List<ArtistPlayStat>,
    val topGenres: List<GenreStat>,
    val topLanguages: List<LanguageStat>,
    val newArtists: List<String>,
    val hourlyDistribution: IntArray,   // size 24
    val keyword: String,
    val deltaVsLastWeek: WeeklyDelta?,
    val generatedAt: Long
)

data class SongPlayStat(val song: Song, val playCount: Int)
data class ArtistPlayStat(val artist: String, val playCount: Int, val coverUrl: String = "")
data class WeeklyDelta(val playsDeltaPct: Int, val newArtistsDelta: Int)
```

- [ ] **Step 5: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/maestro/ai/data/model/PlayHistoryEntry.kt \
        app/src/main/java/com/maestro/ai/data/model/ArtistTagCacheEntry.kt \
        app/src/main/java/com/maestro/ai/data/model/MusicPortrait.kt \
        app/src/main/java/com/maestro/ai/data/model/WeeklyReport.kt
git commit -m "feat(data): add models for play history, portrait, weekly report"
```

---

## Task 3: PrefsManager — new keys + history v2 + migration

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/data/PrefsManager.kt`

- [ ] **Step 1: Add new key constants**

In `PrefsManager.kt`, locate the existing `KEY_LOCAL_SCAN_TIME` constant block and append immediately after it:

```kotlin
    // New v2 keys
    private const val KEY_PLAY_HISTORY_V2     = "play_history_v2"
    private const val KEY_MUSIC_PORTRAIT      = "music_portrait"
    private const val KEY_ARTIST_TAG_CACHE    = "artist_tag_cache"
    private const val KEY_WEEKLY_REPORT_CACHE = "weekly_report_cache"
    private const val KEY_HISTORY_MIGRATED_V2 = "history_migrated_v2"
```

- [ ] **Step 2: Bump `MAX_HISTORY` from 1000 to 5000**

Find the line:
```kotlin
private const val MAX_HISTORY = 1000
```
Replace with:
```kotlin
private const val MAX_HISTORY = 5000
```

- [ ] **Step 3: Add new imports**

At the top of the file, in the import block, add:

```kotlin
import com.maestro.ai.data.model.ArtistTagCacheEntry
import com.maestro.ai.data.model.MusicPortrait
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.WeeklyReport
```

- [ ] **Step 4: Add migration to `init()`**

Replace the existing `init()` body with:

```kotlin
    fun init(context: Context) {
        if (_prefs == null) {
            _prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            migrateLegacyHistoryIfNeeded()
        }
    }

    private fun migrateLegacyHistoryIfNeeded() {
        val p = prefs
        if (p.getBoolean(KEY_HISTORY_MIGRATED_V2, false)) return
        try {
            val legacy = loadSongList(KEY_PLAY_HISTORY)
            if (legacy.isNotEmpty()) {
                val migrated = legacy.map { PlayHistoryEntry(it, playedAt = 0L) }
                val json = gson.toJson(migrated)
                p.edit().putString(KEY_PLAY_HISTORY_V2, json).apply()
            }
            p.edit()
                .putBoolean(KEY_HISTORY_MIGRATED_V2, true)
                .remove(KEY_PLAY_HISTORY)
                .apply()
            Log.d(TAG, "Migrated ${legacy.size} legacy history entries to v2")
        } catch (e: Exception) {
            Log.w(TAG, "History v2 migration failed: ${e.message}")
        }
    }
```

- [ ] **Step 5: Add v2 history accessors**

Append a new section to `PrefsManager` (anywhere after the existing "Play History" section but before "Generic helpers"):

```kotlin
    // ═══════════════════════════════════════
    // Play History V2 (with timestamps)
    // ═══════════════════════════════════════

    fun loadPlayHistoryV2(): List<PlayHistoryEntry> {
        return try {
            val json = prefs.getString(KEY_PLAY_HISTORY_V2, null) ?: return emptyList()
            val type = object : TypeToken<List<PlayHistoryEntry>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load play_history_v2: ${e.message}")
            emptyList()
        }
    }

    fun savePlayHistoryV2(history: List<PlayHistoryEntry>) {
        try {
            val capped = history.take(MAX_HISTORY)
            val json = gson.toJson(capped)
            prefs.edit().putString(KEY_PLAY_HISTORY_V2, json).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save play_history_v2: ${e.message}")
        }
    }
```

- [ ] **Step 6: Add portrait accessors**

Append:

```kotlin
    // ═══════════════════════════════════════
    // Music Portrait
    // ═══════════════════════════════════════

    fun loadMusicPortrait(): MusicPortrait? {
        return try {
            val json = prefs.getString(KEY_MUSIC_PORTRAIT, null) ?: return null
            gson.fromJson(json, MusicPortrait::class.java)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load music_portrait: ${e.message}")
            null
        }
    }

    fun saveMusicPortrait(portrait: MusicPortrait?) {
        try {
            if (portrait == null) {
                prefs.edit().remove(KEY_MUSIC_PORTRAIT).apply()
            } else {
                prefs.edit().putString(KEY_MUSIC_PORTRAIT, gson.toJson(portrait)).apply()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save music_portrait: ${e.message}")
        }
    }
```

- [ ] **Step 7: Add artist tag cache accessors**

Append:

```kotlin
    // ═══════════════════════════════════════
    // Artist Tag Cache
    // ═══════════════════════════════════════

    fun loadArtistTagCache(): MutableMap<String, ArtistTagCacheEntry> {
        return try {
            val json = prefs.getString(KEY_ARTIST_TAG_CACHE, null) ?: return mutableMapOf()
            val type = object : TypeToken<MutableMap<String, ArtistTagCacheEntry>>() {}.type
            gson.fromJson(json, type) ?: mutableMapOf()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load artist_tag_cache: ${e.message}")
            mutableMapOf()
        }
    }

    fun saveArtistTagCache(cache: Map<String, ArtistTagCacheEntry>) {
        try {
            prefs.edit().putString(KEY_ARTIST_TAG_CACHE, gson.toJson(cache)).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save artist_tag_cache: ${e.message}")
        }
    }
```

- [ ] **Step 8: Add weekly report cache accessors**

Append:

```kotlin
    // ═══════════════════════════════════════
    // Weekly Report Cache
    // ═══════════════════════════════════════

    fun loadWeeklyReports(): MutableMap<Long, WeeklyReport> {
        return try {
            val json = prefs.getString(KEY_WEEKLY_REPORT_CACHE, null) ?: return mutableMapOf()
            val type = object : TypeToken<MutableMap<Long, WeeklyReport>>() {}.type
            gson.fromJson(json, type) ?: mutableMapOf()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load weekly_report_cache: ${e.message}")
            mutableMapOf()
        }
    }

    fun cacheWeeklyReport(report: WeeklyReport) {
        try {
            val map = loadWeeklyReports()
            map[report.weekStart] = report
            prefs.edit().putString(KEY_WEEKLY_REPORT_CACHE, gson.toJson(map)).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cache weekly_report: ${e.message}")
        }
    }
```

- [ ] **Step 9: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 10: Commit**

```bash
git add app/src/main/java/com/maestro/ai/data/PrefsManager.kt
git commit -m "feat(prefs): add play_history_v2 with migration + portrait/tag/report caches"
```

---

## Task 4: MusicPlayerManager — write timestamps on play

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/player/MusicPlayerManager.kt`

- [ ] **Step 1: Locate the history write site**

Open `MusicPlayerManager.kt`. Find the place where `PrefsManager.savePlayHistory(...)` is called (likely inside `play()` and/or a dedicated history-update helper). The `history` `StateFlow` likely holds `List<Song>`.

- [ ] **Step 2: Migrate the in-memory history to `PlayHistoryEntry`**

Change the `history` `StateFlow` type from `MutableStateFlow<List<Song>>` to `MutableStateFlow<List<PlayHistoryEntry>>`. Initial value loads from `PrefsManager.loadPlayHistoryV2()` instead of `loadPlayHistory()`.

Add the import:
```kotlin
import com.maestro.ai.data.model.PlayHistoryEntry
```

- [ ] **Step 3: Update the play() history write**

Wherever the old code did `history = (listOf(song) + history).take(...)` then `PrefsManager.savePlayHistory(history)`, change to:

```kotlin
val now = System.currentTimeMillis()
val entry = PlayHistoryEntry(song, now)
val updated = (listOf(entry) + _history.value).take(5000)
_history.value = updated
PrefsManager.savePlayHistoryV2(updated)
```

(`5000` matches `PrefsManager.MAX_HISTORY` — keep the `take(5000)` here even though `savePlayHistoryV2` also caps, so the in-memory value matches what got persisted.)

- [ ] **Step 4: Update consumers that expected `List<Song>`**

Anywhere else in `MusicPlayerManager` that reads `history.value` as `List<Song>` for playback purposes (e.g. "play next from history") — adapt to `entry.song`. If a consumer outside this file (e.g. `ProfileScreen`) does `history` → `List<Song>`, expose a derived flow:

```kotlin
val historySongs: StateFlow<List<Song>> = history
    .map { it.map(PlayHistoryEntry::song) }
    .stateIn(scope = ..., started = SharingStarted.Eagerly, initialValue = emptyList())
```

If a `CoroutineScope` isn't readily available, simpler alternative: define `fun historySongs(): List<Song> = _history.value.map { it.song }` and update existing call sites.

(If the existing `ProfileScreen` is about to be rewritten anyway in Task 17 — and it is — the temporary derived view here just needs to keep things compiling. Pick whichever is least invasive.)

- [ ] **Step 5: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`. If failures, they'll be at consumer sites — fix each by reading `.song` off entries.

- [ ] **Step 6: Manual smoke test**

Run: `./gradlew installDebug`
Open the app, play a song, then open Profile (still old layout) and confirm the song shows up in "最近播放" / "Recent Plays".

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/com/maestro/ai/player/MusicPlayerManager.kt
git commit -m "feat(player): write play history with timestamps via PlayHistoryEntry"
```

---

## Task 5: GemmaCoordinator — global Gemma engine mutex

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ai/GemmaCoordinator.kt`

- [ ] **Step 1: Create `GemmaCoordinator.kt`**

```kotlin
package com.maestro.ai.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Global mutex coordinating exclusive use of the Gemma engine across
 * Scene analysis, Music Portrait generation, and Weekly Report keyword inference.
 *
 * Only one Owner can hold the engine at a time. Other callers suspend until released.
 * UI surfaces observe `currentOwner` to display "AI 推断中" / "AI inferring" hints.
 */
object GemmaCoordinator {
    val mutex = Mutex()

    sealed class Owner {
        data object None : Owner()
        data object Scene : Owner()
        data object Portrait : Owner()
        data object Weekly : Owner()
    }

    private val _currentOwner = MutableStateFlow<Owner>(Owner.None)
    val currentOwner: StateFlow<Owner> = _currentOwner

    suspend fun <T> withOwner(owner: Owner, block: suspend () -> T): T {
        return mutex.withLock {
            _currentOwner.value = owner
            try {
                block()
            } finally {
                _currentOwner.value = Owner.None
            }
        }
    }

    /** Best-effort owner check; returns true if no one holds the lock. */
    fun isFree(): Boolean = !mutex.isLocked
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ai/GemmaCoordinator.kt
git commit -m "feat(ai): add GemmaCoordinator global mutex for exclusive engine use"
```

---

## Task 6: Gemma4Client — route through GemmaCoordinator + add `generateText`

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ai/Gemma4Client.kt`

- [ ] **Step 1: Remove the private mutex**

In `Gemma4Client.kt`, delete the line:

```kotlin
private val analysisMutex = Mutex()
```

Then remove the now-unused import:
```kotlin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
```

- [ ] **Step 2: Replace `analysisMutex.withLock` calls with `GemmaCoordinator.withOwner(Owner.Scene)`**

In `initModel(...)`, change:
```kotlin
analysisMutex.withLock {
    ...
}
```
to:
```kotlin
GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Scene) {
    ...
}
```

In `analyzeScene(...)`, replace the same pattern.

In `releaseSafely()`, replace the same pattern.

In `releaseIfIdle()`, replace:
```kotlin
if (!analysisMutex.tryLock()) return false
return try {
    releaseInternal()
    true
} finally {
    analysisMutex.unlock()
}
```
with:
```kotlin
if (!GemmaCoordinator.mutex.tryLock()) return false
return try {
    releaseInternal()
    true
} finally {
    GemmaCoordinator.mutex.unlock()
}
```

- [ ] **Step 3: Add `generateText` method**

Add a new method to `Gemma4Client` (sibling of `analyzeScene`):

```kotlin
    /**
     * Pure-text Gemma inference — no image input. Used by Portrait/Weekly callers via
     * GemmaPortraitClient. Caller MUST already hold the GemmaCoordinator (e.g. via
     * GemmaCoordinator.withOwner(Owner.Portrait) { client.generateText(...) }).
     *
     * Engine must already be initialized (call initModel() first).
     */
    suspend fun generateText(prompt: String): String {
        return try {
            if (frameCount >= 5) resetConversation()
            val conv = conversation ?: run { resetConversation(); conversation!! }
            val response = withContext(Dispatchers.IO) {
                conv.sendMessage(Contents.of(Content.Text(prompt)))
            }
            frameCount++
            response.toString()
        } catch (e: Exception) {
            Log.e(TAG, "generateText failed: ${e.message}", e)
            try { resetConversation() } catch (_: Exception) {}
            ""
        }
    }
```

This method intentionally does NOT acquire the coordinator — the caller must already hold it. This avoids deadlock when `GemmaPortraitClient` calls `generateText` from inside `withOwner(Portrait)`.

- [ ] **Step 4: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Manual smoke test**

Run: `./gradlew installDebug`
Open the app, go to Discover → Scene, start scene analysis. It should still work end-to-end (mutex behavior unchanged for single-tenant usage).

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ai/Gemma4Client.kt
git commit -m "refactor(ai): route Gemma4Client through GemmaCoordinator + add generateText()"
```

---

## Task 7: GemmaPortraitClient — text-only inference for genre + weekly keyword

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ai/GemmaPortraitClient.kt`

- [ ] **Step 1: Create `GemmaPortraitClient.kt`**

```kotlin
package com.maestro.ai.ai

import android.content.Context
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.ArtistPlayStat
import com.maestro.ai.data.model.GenreStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Text-only Gemma inference helper. Shares the global Gemma engine via
 * GemmaCoordinator — only one feature (Scene / Portrait / Weekly) runs at a time.
 *
 * Usage:
 *   GemmaPortraitClient.inferGenre(context, "周杰伦")
 *   GemmaPortraitClient.summarizeWeek(context, genres, artists, hourly)
 */
object GemmaPortraitClient {
    private const val TAG = "GemmaPortraitClient"

    private val client = Gemma4Client()
    @Volatile private var initialized: Boolean = false

    private suspend fun ensureInitialized(context: Context) {
        if (initialized && client.isInitialized) return
        // initModel itself acquires the GemmaCoordinator — call OUTSIDE the
        // outer withOwner block.
        val customDir = PrefsManager.modelDir.ifBlank { null }
        client.initModel(
            context = context,
            useFull = false,                         // E2B (faster) is enough for text
            customModelDir = customDir,
            isEnglish = PrefsManager.isEnglish
        )
        initialized = true
    }

    /**
     * Infer the primary genre for an artist when Last.fm has no data.
     * Returns a normalized lowercase genre word, or empty string on failure.
     */
    suspend fun inferGenre(context: Context, artist: String): String {
        return try {
            ensureInitialized(context)
            GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Portrait) {
                val prompt = if (PrefsManager.isEnglish) {
                    """Identify the primary music genre for the artist "$artist".
Output exactly ONE genre word, lowercase, no punctuation, no explanation.
Examples of valid output: pop, rock, folk, electronic, classical, hiphop, jazz, country.
Output:"""
                } else {
                    """请判断歌手"$artist"的主要音乐流派。
只输出一个流派词,小写,不要解释,不要标点。
有效输出示例: 流行, 摇滚, 民谣, 电子, 古典, 嘻哈, 爵士, 乡村。
输出:"""
                }
                client.generateText(prompt).trim().lowercase()
                    .take(20)            // safety cap
                    .replace(Regex("[^a-z\\u4e00-\\u9fff ]"), "")  // strip junk
            }
        } catch (e: Exception) {
            Log.w(TAG, "inferGenre failed for $artist: ${e.message}")
            ""
        }
    }

    /**
     * Summarize the week into a short keyword (≤4 CJK chars / ≤12 ASCII chars).
     * Empty string on failure — caller should fall back to template keyword.
     */
    suspend fun summarizeWeek(
        context: Context,
        topGenres: List<GenreStat>,
        topArtists: List<ArtistPlayStat>,
        hourlyDistribution: IntArray
    ): String {
        return try {
            ensureInitialized(context)
            GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Weekly) {
                val peakHour = hourlyDistribution.withIndex().maxByOrNull { it.value }?.index ?: 12
                val genresStr = topGenres.take(3).joinToString(", ") { "${it.name}(${it.count})" }
                val artistsStr = topArtists.take(3).joinToString(", ") { it.artist }
                val prompt = if (PrefsManager.isEnglish) {
                    """User's weekly listening data:
Top genres: $genresStr
Top artists: $artistsStr
Peak hour: $peakHour:00
Summarize the week in <= 12 ASCII characters as ONE catchy phrase.
Output the phrase only, no quotes, no explanation.
Output:"""
                } else {
                    """用户本周听歌数据:
Top 流派: $genresStr
Top 歌手: $artistsStr
听歌高峰: $peakHour:00
请用 ≤4 个汉字总结一个本周关键词,只输出关键词,不要解释,不要引号。
输出:"""
                }
                val raw = client.generateText(prompt).trim()
                truncateKeyword(raw, PrefsManager.isEnglish)
            }
        } catch (e: Exception) {
            Log.w(TAG, "summarizeWeek failed: ${e.message}")
            ""
        }
    }

    private fun truncateKeyword(raw: String, isEnglish: Boolean): String {
        val cleaned = raw
            .lines().firstOrNull().orEmpty()
            .trim()
            .trim('"', '\'', '「', '」', '"', '"')
        return if (isEnglish) cleaned.take(12) else cleaned.take(4)
    }

    /** Release engine if it's been idle (caller is responsible for choosing when). */
    suspend fun releaseIfIdle() = withContext(Dispatchers.IO) {
        if (initialized) {
            client.releaseSafely()
            initialized = false
        }
    }
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ai/GemmaPortraitClient.kt
git commit -m "feat(ai): add GemmaPortraitClient for text-only genre + weekly keyword"
```

---

## Task 8: LastFmApi — add artist endpoints

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/data/api/MusicApi.kt`

- [ ] **Step 1: Add three new methods to `LastFmApi`**

Inside the existing `interface LastFmApi { ... }`, append before the closing brace:

```kotlin

    /** Artist top tags (used as primary genre source for music portrait) */
    @GET("/2.0/?method=artist.gettoptags&format=json")
    suspend fun getArtistTopTags(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("autocorrect") autocorrect: Int = 1
    ): JsonObject

    /** Artist info (image, listeners) */
    @GET("/2.0/?method=artist.getinfo&format=json")
    suspend fun getArtistInfo(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("autocorrect") autocorrect: Int = 1
    ): JsonObject

    /** Similar artists (used for "For You" similar picks) */
    @GET("/2.0/?method=artist.getsimilar&format=json")
    suspend fun getSimilarArtists(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("limit") limit: Int = 8,
        @Query("autocorrect") autocorrect: Int = 1
    ): JsonObject

    /** Artist top tracks (used for "For You" similar picks track list) */
    @GET("/2.0/?method=artist.gettoptracks&format=json")
    suspend fun getArtistTopTracks(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("limit") limit: Int = 5,
        @Query("autocorrect") autocorrect: Int = 1
    ): JsonObject
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/data/api/MusicApi.kt
git commit -m "feat(api): add LastFm artist.getInfo / getsimilar / getTopTags / getTopTracks"
```

---

## Task 9: MusicPortraitGenerator — Last.fm enrich + Gemma fallback

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ai/MusicPortraitGenerator.kt`

- [ ] **Step 1: Create `MusicPortraitGenerator.kt`**

```kotlin
package com.maestro.ai.ai

import android.content.Context
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.ArtistStat
import com.maestro.ai.data.model.ArtistTagCacheEntry
import com.maestro.ai.data.model.GenreStat
import com.maestro.ai.data.model.LanguageStat
import com.maestro.ai.data.model.MusicPortrait
import com.maestro.ai.data.model.PortraitCoverage
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.model.TagSource
import com.maestro.ai.data.repository.LocalMusicScanner
import com.maestro.ai.data.repository.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Generates a MusicPortrait from the local library:
 * 1. Scan unique artists.
 * 2. For each: Last.fm tag lookup (200ms throttle); Gemma fallback if miss/error.
 * 3. Aggregate by genre (top tag per artist × song count) + language (CJK rules).
 * 4. Persist portrait + per-artist tag cache.
 */
object MusicPortraitGenerator {
    private const val TAG = "MusicPortraitGenerator"

    sealed class Progress {
        data object Idle : Progress()
        data class Running(val current: Int, val total: Int, val etaMs: Long) : Progress()
        data class Done(val portrait: MusicPortrait) : Progress()
        data class Error(val msg: String) : Progress()
    }

    private val _progress = MutableStateFlow<Progress>(Progress.Idle)
    val progress: StateFlow<Progress> = _progress

    suspend fun generate(context: Context) = withContext(Dispatchers.IO) {
        try {
            val songs = LocalMusicScanner.getCached()
            if (songs.isEmpty()) {
                _progress.value = Progress.Error("no_local_songs")
                return@withContext
            }
            val cache = PrefsManager.loadArtistTagCache()
            val artists = songs.map { it.artist }.filter { it.isNotBlank() }.distinct()
            val total = artists.size
            val perArtistMs = mutableListOf<Long>()
            var lastFmCount = 0
            var gemmaCount = 0
            var unknownCount = 0

            artists.forEachIndexed { idx, artist ->
                val cached = cache[artist]
                if (cached == null) {
                    val started = System.currentTimeMillis()
                    val entry = lookupArtistOnLastFm(artist)
                        ?: gemmaFallback(context, artist)
                    cache[artist] = entry
                    perArtistMs.add(System.currentTimeMillis() - started)
                    if (entry.source == TagSource.LASTFM) {
                        // Throttle Last.fm: 200ms gap between requests
                        delay(200)
                    }
                    if ((idx + 1) % 5 == 0) {
                        PrefsManager.saveArtistTagCache(cache)
                    }
                }
                val resolved = cache[artist]!!
                when (resolved.source) {
                    TagSource.LASTFM -> lastFmCount++
                    TagSource.GEMMA -> gemmaCount++
                    TagSource.UNKNOWN -> unknownCount++
                }
                val avgMs = if (perArtistMs.isEmpty()) 200L
                            else perArtistMs.average().toLong()
                val eta = avgMs * (total - idx - 1)
                _progress.value = Progress.Running(idx + 1, total, eta)
            }
            PrefsManager.saveArtistTagCache(cache)

            val portrait = aggregate(songs, cache,
                PortraitCoverage(lastFmCount, gemmaCount, unknownCount))
            PrefsManager.saveMusicPortrait(portrait)
            _progress.value = Progress.Done(portrait)
        } catch (e: Exception) {
            Log.e(TAG, "generate failed: ${e.message}", e)
            _progress.value = Progress.Error(e.message ?: "unknown")
        }
    }

    private suspend fun lookupArtistOnLastFm(artist: String): ArtistTagCacheEntry? {
        val key = MusicRepository.lastFmApiKey
        if (key.isBlank()) return null
        return try {
            val tagsJson = MusicRepository.lastFmApi.getArtistTopTags(key, artist)
            val tagArr = tagsJson.getAsJsonObject("toptags")
                ?.getAsJsonArray("tag") ?: return null
            val genres = tagArr.take(3)
                .mapNotNull { it.asJsonObject.get("name")?.asString }
                .map { normalizeGenre(it) }
                .filter { it.isNotBlank() }
            if (genres.isEmpty()) return null

            val coverUrl = try {
                val info = MusicRepository.lastFmApi.getArtistInfo(key, artist)
                val images = info.getAsJsonObject("artist")?.getAsJsonArray("image")
                images?.lastOrNull()?.asJsonObject?.get("#text")?.asString.orEmpty()
            } catch (_: Exception) { "" }

            ArtistTagCacheEntry(
                artist = artist,
                genres = genres,
                coverUrl = coverUrl,
                source = TagSource.LASTFM,
                cachedAt = System.currentTimeMillis()
            )
        } catch (e: Exception) {
            Log.w(TAG, "Last.fm lookup failed for $artist: ${e.message}")
            null
        }
    }

    private suspend fun gemmaFallback(context: Context, artist: String): ArtistTagCacheEntry {
        val genre = try {
            GemmaPortraitClient.inferGenre(context, artist)
        } catch (e: Exception) {
            Log.w(TAG, "Gemma fallback failed for $artist: ${e.message}")
            ""
        }
        val normalized = normalizeGenre(genre)
        return if (normalized.isNotBlank()) {
            ArtistTagCacheEntry(artist, listOf(normalized), "", TagSource.GEMMA, System.currentTimeMillis())
        } else {
            ArtistTagCacheEntry(artist, emptyList(), "", TagSource.UNKNOWN, System.currentTimeMillis())
        }
    }

    /** lowercase + hyphen→space + trim. No semantic merging. */
    fun normalizeGenre(raw: String): String =
        raw.lowercase().replace('-', ' ').trim()

    private fun aggregate(
        songs: List<Song>,
        cache: Map<String, ArtistTagCacheEntry>,
        coverage: PortraitCoverage
    ): MusicPortrait {
        // Language distribution
        val langCounts = mutableMapOf<String, Int>()
        songs.forEach {
            val code = detectLanguage("${it.name} ${it.artist}")
            langCounts.merge(code, 1, Int::plus)
        }
        val isEn = PrefsManager.isEnglish
        val langDist = langCounts.entries
            .sortedByDescending { it.value }
            .map { LanguageStat(it.key, languageDisplayName(it.key, isEn), it.value) }

        // Genre distribution: each song counts under its artist's PRIMARY tag
        val genreCounts = mutableMapOf<String, Int>()
        songs.forEach { song ->
            val primary = cache[song.artist]?.genres?.firstOrNull() ?: return@forEach
            genreCounts.merge(primary, 1, Int::plus)
        }
        val genreDist = genreCounts.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { GenreStat(it.key, it.value) }

        // Top artists by song count
        val artistCounts = songs.groupingBy { it.artist }.eachCount()
        val topArtists = artistCounts.entries
            .sortedByDescending { it.value }
            .take(10)
            .map {
                ArtistStat(
                    name = it.key,
                    songCount = it.value,
                    coverUrl = cache[it.key]?.coverUrl.orEmpty()
                )
            }

        return MusicPortrait(
            totalSongs = songs.size,
            totalArtists = artistCounts.size,
            totalDurationMs = songs.sumOf { it.duration },
            languageDist = langDist,
            genreDist = genreDist,
            topArtists = topArtists,
            generatedAt = System.currentTimeMillis(),
            coverage = coverage
        )
    }

    fun detectLanguage(text: String): String {
        // Order matters: Japanese kana before generic CJK, Hangul before generic CJK.
        if (Regex("[\\u3040-\\u309F\\u30A0-\\u30FF]").containsMatchIn(text)) return "ja"
        if (Regex("[\\uAC00-\\uD7AF]").containsMatchIn(text)) return "ko"
        if (Regex("[\\u4E00-\\u9FFF]").containsMatchIn(text)) return "zh"
        if (text.matches(Regex("[A-Za-z\\d\\s'.,!?\\-&()/]+"))) return "en"
        return "other"
    }

    private fun languageDisplayName(code: String, isEnglish: Boolean): String = when (code) {
        "zh" -> if (isEnglish) "Chinese" else "华语"
        "en" -> if (isEnglish) "English" else "英语"
        "ja" -> if (isEnglish) "Japanese" else "日语"
        "ko" -> if (isEnglish) "Korean" else "韩语"
        else -> if (isEnglish) "Other" else "其他"
    }
}
```

- [ ] **Step 2: Make `MusicRepository.lastFmApi` accessible**

`MusicPortraitGenerator` reads `MusicRepository.lastFmApi`. The current file (Task 0 reading) already exposes that as a `companion object val`. Verify with:

Run: `grep -n "val lastFmApi" app/src/main/java/com/maestro/ai/data/repository/MusicRepository.kt`
Expected: a hit on `companion object { ... val lastFmApi: LastFmApi by lazy { ... } }`. If missing, hoist it to public companion-object scope.

- [ ] **Step 3: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ai/MusicPortraitGenerator.kt
git commit -m "feat(ai): add MusicPortraitGenerator with Last.fm + Gemma enrichment"
```

---

## Task 10: WeeklyReportGenerator

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ai/WeeklyReportGenerator.kt`

- [ ] **Step 1: Create `WeeklyReportGenerator.kt`**

```kotlin
package com.maestro.ai.ai

import android.content.Context
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.ArtistPlayStat
import com.maestro.ai.data.model.GenreStat
import com.maestro.ai.data.model.LanguageStat
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.SongPlayStat
import com.maestro.ai.data.model.WeeklyDelta
import com.maestro.ai.data.model.WeeklyReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone

/**
 * Aggregates a single ISO calendar week (Mon 00:00 — next Mon 00:00, local time)
 * from PlayHistoryEntry data into a WeeklyReport.
 */
object WeeklyReportGenerator {
    private const val TAG = "WeeklyReportGenerator"
    private const val WEEK_MS = 7L * 24L * 3600L * 1000L

    /** Return Monday 00:00 (local time) for the week containing `now`. */
    fun currentWeekStart(now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            firstDayOfWeek = Calendar.MONDAY
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            // Roll back to Monday
            while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
                add(Calendar.DAY_OF_MONTH, -1)
            }
        }
        return cal.timeInMillis
    }

    /** Return up to N most recent week starts (descending), limited by available history. */
    fun availableWeekStarts(maxWeeks: Int = 4): List<Long> {
        val current = currentWeekStart()
        return (0 until maxWeeks).map { current - it * WEEK_MS }
    }

    suspend fun generate(context: Context, weekStart: Long): WeeklyReport = withContext(Dispatchers.IO) {
        val cached = PrefsManager.loadWeeklyReports()[weekStart]
        // Cache is valid for closed weeks; for the current week, allow 5min staleness
        val isCurrentWeek = weekStart == currentWeekStart()
        if (cached != null) {
            val isFresh = !isCurrentWeek ||
                System.currentTimeMillis() - cached.generatedAt < 5 * 60 * 1000
            if (isFresh) return@withContext cached
        }

        val history = PrefsManager.loadPlayHistoryV2()
        val weekEnd = weekStart + WEEK_MS
        val thisWeek = history.filter { it.playedAt > 0 && it.playedAt in weekStart until weekEnd }

        if (thisWeek.isEmpty()) {
            val empty = emptyReport(weekStart, weekEnd)
            PrefsManager.cacheWeeklyReport(empty)
            return@withContext empty
        }

        val lastWeek = history.filter { it.playedAt > 0 && it.playedAt in (weekStart - WEEK_MS) until weekStart }

        val totalPlays = thisWeek.size
        val totalDuration = thisWeek.sumOf { it.song.duration }

        val topSongs = thisWeek.groupBy { it.song.id }
            .map { (_, plays) -> SongPlayStat(plays.first().song, plays.size) }
            .sortedByDescending { it.playCount }
            .take(5)

        val tagCache = PrefsManager.loadArtistTagCache()
        val topArtists = thisWeek.groupBy { it.song.artist }
            .map { (a, plays) ->
                ArtistPlayStat(a, plays.size, tagCache[a]?.coverUrl.orEmpty())
            }
            .sortedByDescending { it.playCount }
            .take(5)

        val genreCounts = mutableMapOf<String, Int>()
        thisWeek.forEach { entry ->
            tagCache[entry.song.artist]?.genres?.firstOrNull()?.let { g ->
                genreCounts.merge(g, 1, Int::plus)
            }
        }
        val topGenres = genreCounts.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { GenreStat(it.key, it.value) }

        val isEn = PrefsManager.isEnglish
        val langCounts = mutableMapOf<String, Int>()
        thisWeek.forEach {
            val code = MusicPortraitGenerator.detectLanguage("${it.song.name} ${it.song.artist}")
            langCounts.merge(code, 1, Int::plus)
        }
        val topLanguages = langCounts.entries
            .sortedByDescending { it.value }
            .map { LanguageStat(it.key, languageDisplayName(it.key, isEn), it.value) }

        val lastWeekArtists = lastWeek.map { it.song.artist }.toSet()
        val newArtists = thisWeek.map { it.song.artist }.toSet()
            .filter { it !in lastWeekArtists }
            .toList()

        val hourly = IntArray(24)
        thisWeek.forEach { e ->
            val cal = Calendar.getInstance(TimeZone.getDefault())
                .apply { timeInMillis = e.playedAt }
            hourly[cal.get(Calendar.HOUR_OF_DAY)]++
        }

        val keyword = try {
            val gemmaResult = GemmaPortraitClient.summarizeWeek(context, topGenres, topArtists, hourly)
            gemmaResult.ifBlank { templateKeyword(topGenres, hourly, isEn) }
        } catch (e: Exception) {
            Log.w(TAG, "Gemma keyword failed: ${e.message}")
            templateKeyword(topGenres, hourly, isEn)
        }

        val delta = if (lastWeek.isNotEmpty()) {
            val pct = ((totalPlays - lastWeek.size) * 100) /
                      lastWeek.size.coerceAtLeast(1)
            WeeklyDelta(pct, newArtists.size)
        } else null

        val report = WeeklyReport(
            weekStart = weekStart,
            weekEnd = weekEnd,
            totalPlays = totalPlays,
            totalDurationMs = totalDuration,
            topSongs = topSongs,
            topArtists = topArtists,
            topGenres = topGenres,
            topLanguages = topLanguages,
            newArtists = newArtists,
            hourlyDistribution = hourly,
            keyword = keyword,
            deltaVsLastWeek = delta,
            generatedAt = System.currentTimeMillis()
        )
        PrefsManager.cacheWeeklyReport(report)
        report
    }

    private fun emptyReport(weekStart: Long, weekEnd: Long) = WeeklyReport(
        weekStart, weekEnd, 0, 0L,
        emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), IntArray(24), "", null,
        System.currentTimeMillis()
    )

    private fun templateKeyword(
        topGenres: List<GenreStat>,
        hourly: IntArray,
        isEnglish: Boolean
    ): String {
        val genre = topGenres.firstOrNull()?.name?.let { displayGenre(it, isEnglish) }
            ?: if (isEnglish) "Mix" else "杂烩"
        val peakHour = hourly.withIndex().maxByOrNull { it.value }?.index ?: 12
        val timeLabel = when (peakHour) {
            in 0..5 -> if (isEnglish) "LateNight" else "深夜"
            in 6..8 -> if (isEnglish) "Morning" else "清晨"
            in 9..11 -> if (isEnglish) "Day" else "上午"
            in 12..17 -> if (isEnglish) "Day" else "午后"
            in 18..21 -> if (isEnglish) "Evening" else "晚间"
            else -> if (isEnglish) "LateNight" else "深夜"
        }
        return if (isEnglish) "$timeLabel $genre".take(12) else "$timeLabel$genre".take(4)
    }

    private fun displayGenre(g: String, isEnglish: Boolean): String {
        if (isEnglish) return g.replaceFirstChar { it.titlecase() }
        // Map a few common english tags to Chinese
        return when (g.lowercase()) {
            "pop" -> "流行"
            "rock" -> "摇滚"
            "folk" -> "民谣"
            "electronic", "edm" -> "电子"
            "classical" -> "古典"
            "hip-hop", "hiphop", "rap" -> "嘻哈"
            "jazz" -> "爵士"
            "country" -> "乡村"
            else -> g.replaceFirstChar { it.titlecase() }.take(4)
        }
    }

    private fun languageDisplayName(code: String, isEnglish: Boolean): String = when (code) {
        "zh" -> if (isEnglish) "Chinese" else "华语"
        "en" -> if (isEnglish) "English" else "英语"
        "ja" -> if (isEnglish) "Japanese" else "日语"
        "ko" -> if (isEnglish) "Korean" else "韩语"
        else -> if (isEnglish) "Other" else "其他"
    }
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ai/WeeklyReportGenerator.kt
git commit -m "feat(ai): add WeeklyReportGenerator with template keyword fallback"
```

---

## Task 11: Strings.kt — i18n entries

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/data/Strings.kt`

- [ ] **Step 1: Append all new entries to `object S`**

At the bottom of `object S`, before the closing brace, add:

```kotlin
    // ─── Page titles (sub-pages) ───
    val settingsPageTitle get() = if (isEn) "Settings" else "设置"
    val localMusicPageTitle get() = if (isEn) "Local Music" else "本地音乐"
    val recentPlaysPageTitle get() = if (isEn) "Recent Plays" else "最近播放"
    val weeklyReportPageTitle get() = if (isEn) "Weekly Report" else "本周周报"

    // ─── Profile entry rows ───
    fun historyCount(n: Int) = if (isEn) "$n songs" else "$n 首"

    // ─── Music Portrait ───
    val portraitTitle get() = if (isEn) "Your Music Profile" else "我的音乐画像"
    val portraitNotGenerated get() = if (isEn) "Portrait not generated yet" else "还没有生成画像"
    val portraitNotGeneratedHint get() = if (isEn)
        "Generate a portrait after scanning to unlock personalized recommendations"
        else "扫描完成后,生成画像可获得个性化推荐"
    val portraitGenerate get() = if (isEn) "Generate Portrait" else "生成画像"
    val portraitRegenerate get() = if (isEn) "Regenerate" else "重新生成"
    val portraitGenerating get() = if (isEn) "Generating portrait..." else "生成画像中..."
    fun portraitProgress(cur: Int, total: Int, etaSec: Int): String =
        if (isEn) "$cur/$total · ~${etaSec}s remaining"
        else "$cur/$total · 预计还需 ${etaSec}s"
    val portraitOverview get() = if (isEn) "Overview" else "概览"
    val portraitTotalSongs get() = if (isEn) "Songs" else "首"
    val portraitTotalArtists get() = if (isEn) "Artists" else "歌手"
    val portraitTotalDuration get() = if (isEn) "Hours" else "小时"
    val portraitLanguage get() = if (isEn) "Language Distribution" else "语种分布"
    val portraitGenre get() = if (isEn) "Top Genres" else "Top 流派"
    val portraitTopArtists get() = if (isEn) "Top Artists" else "Top 歌手"
    fun portraitGeneratedAt(ts: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        return if (isEn) "Generated: ${sdf.format(java.util.Date(ts))}"
               else "上次生成: ${sdf.format(java.util.Date(ts))}"
    }
    val portraitAiPaused get() = if (isEn)
        "AI engine busy with portrait — Scene Rec paused"
        else "AI 推断中,场景推荐暂停"

    // ─── For You (Recommend) ───
    val forYou get() = if (isEn) "For You" else "为你"
    val yourFavorite get() = if (isEn) "Your Favorite" else "你的最爱"
    fun songsInLibrary(n: Int) = if (isEn) "$n in library" else "$n 首在曲库"
    val similarPicks get() = if (isEn) "Similar Picks" else "相似精选"
    val forYouNeedApiKey get() = if (isEn)
        "Configure Last.fm API key in Settings to enable For You"
        else "在设置中配置 Last.fm API Key 后启用「为你」"

    // ─── Recent plays filtering ───
    val filterAll get() = if (isEn) "All" else "全部"
    val filterThisWeek get() = if (isEn) "This Week" else "本周"
    val filterLastWeek get() = if (isEn) "Last Week" else "上周"
    val relativeJustNow get() = if (isEn) "just now" else "刚刚"
    fun relativeMinutesAgo(n: Int) = if (isEn) "${n}m ago" else "$n 分钟前"
    fun relativeHoursAgo(n: Int) = if (isEn) "${n}h ago" else "$n 小时前"
    fun relativeDaysAgo(n: Int) = if (isEn) "${n}d ago" else "$n 天前"
    val historyEarly get() = if (isEn) "earlier" else "早期记录"

    // ─── Weekly report ───
    val weeklyReport get() = if (isEn) "Weekly Report" else "听歌周报"
    val viewWeeklyReport get() = if (isEn) "View Report" else "查看周报"
    val weekKeyword get() = if (isEn) "Your Week" else "本周关键词"
    fun weekRange(start: Long, end: Long): String {
        val sdf = java.text.SimpleDateFormat("M/d", java.util.Locale.getDefault())
        return "${sdf.format(java.util.Date(start))} - ${sdf.format(java.util.Date(end - 1))}"
    }
    val weekTopSongs get() = if (isEn) "Top Songs" else "Top 单曲"
    val weekTopArtists get() = if (isEn) "Top Artists" else "Top 歌手"
    val weekTopGenres get() = if (isEn) "Top Genres" else "Top 流派"
    val weekTopLanguages get() = if (isEn) "Top Languages" else "Top 语种"
    val weekNewArtists get() = if (isEn) "New Artists" else "新发现的歌手"
    val weekHourly get() = if (isEn) "Listening Hours" else "听歌时段"
    fun weekDeltaUp(pct: Int) = if (isEn) "↑$pct% vs last week" else "比上周多 $pct%"
    fun weekDeltaDown(pct: Int) = if (isEn) "↓${-pct}% vs last week" else "比上周少 ${-pct}%"
    val weekNoData get() = if (isEn) "No plays this week" else "这周没有听歌记录"
    val weekNoDataHint get() = if (isEn)
        "No plays yet this week — listen to a few songs and come back!"
        else "本周还没有听歌记录,听几首再回来吧"
    val weekThis get() = if (isEn) "This Week" else "本周"
    val weekLast get() = if (isEn) "Last Week" else "上周"
    val weekTwoAgo get() = if (isEn) "2 Weeks Ago" else "上上周"
    val weekThreeAgo get() = if (isEn) "3 Weeks Ago" else "上 3 周"

    // ─── Share card ───
    val generateShareCard get() = if (isEn) "Share Card" else "生成分享卡"
    val shareWeeklyReport get() = if (isEn) "Share" else "分享"
    val saveToGallery get() = if (isEn) "Save" else "保存到相册"
    val sharing get() = if (isEn) "Sharing..." else "分享中..."
    val savedToGallery get() = if (isEn) "Saved to Pictures/MaestroAI" else "已保存到 Pictures/MaestroAI"
    val savedToGalleryFailed get() = if (isEn) "Save failed" else "保存失败"
    val shareCardLogoSubtitle get() = if (isEn) "AI Music Profile" else "AI 音乐画像"
    val shareCardWatermark get() = "MaestroAI"
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/data/Strings.kt
git commit -m "feat(i18n): add strings for portrait, weekly report, share card, sub-pages"
```

---

## Task 12: MusicRepository — "For You" methods + negative-id branch

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/data/repository/MusicRepository.kt`

- [ ] **Step 1: Add new imports**

At top of `MusicRepository.kt`:

```kotlin
import com.maestro.ai.data.model.MusicPortrait
```

- [ ] **Step 2: Add "For You" generators (companion-of-class methods, member-level)**

Inside `class MusicRepository { ... }`, add:

```kotlin
    // ─── For You (portrait-driven) ───

    /** Build genre-based playlists from portrait Top genres. Negative id avoids collision. */
    fun getForYouGenrePlaylists(portrait: MusicPortrait, max: Int = 3): List<Playlist> {
        return portrait.genreDist.take(max).map { genre ->
            Playlist(
                id = -("genre:${genre.name}".hashCode().toLong().let { if (it == Long.MIN_VALUE) -1L else if (it > 0) -it else it }),
                name = "${genre.name} · ${com.maestro.ai.data.S.yourFavorite}",
                description = com.maestro.ai.data.S.songsInLibrary(genre.count)
            )
        }
    }

    /** Build artist-similar playlists from portrait Top artists. Negative id avoids collision. */
    fun getForYouArtistPlaylists(portrait: MusicPortrait, max: Int = 3): List<Playlist> {
        return portrait.topArtists.take(max).map { artist ->
            Playlist(
                id = -("artist:${artist.name}".hashCode().toLong().let { if (it == Long.MIN_VALUE) -1L else if (it > 0) -it else it }),
                name = "${artist.name} ${com.maestro.ai.data.S.similarPicks}",
                coverUrl = artist.coverUrl,
                description = artist.name
            )
        }
    }
```

(The `if (it == Long.MIN_VALUE) -1L else if (it > 0) -it else it` dance guarantees negative.)

- [ ] **Step 3: Add similar-artists song fetcher**

Add to `MusicRepository`:

```kotlin
    /** For "{artist} 相似精选" — returns ~25 tracks from similar artists, enriched with playback URLs. */
    suspend fun getSimilarArtistTracks(seedArtist: String, limit: Int = 25): List<Song> {
        if (lastFmApiKey.isBlank()) return emptyList()
        return try {
            val similarJson = lastFmApi.getSimilarArtists(lastFmApiKey, seedArtist, limit = 8)
            val arr = similarJson.getAsJsonObject("similarartists")
                ?.getAsJsonArray("artist") ?: return emptyList()
            val similarArtists = arr.mapNotNull {
                it.asJsonObject.get("name")?.asString
            }
            val songs = mutableListOf<Song>()
            for (artist in similarArtists) {
                if (songs.size >= limit) break
                try {
                    val tracksJson = lastFmApi.getArtistTopTracks(lastFmApiKey, artist, limit = 3)
                    val tracksArr = tracksJson.getAsJsonObject("toptracks")
                        ?.getAsJsonArray("track") ?: continue
                    tracksArr.forEach { item ->
                        if (songs.size >= limit) return@forEach
                        parseLastFmTrack(item.asJsonObject)?.let { songs.add(it) }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "getArtistTopTracks failed for $artist: ${e.message}")
                }
            }
            enrichWithPlaybackUrls(songs)
        } catch (e: Exception) {
            Log.w(TAG, "getSimilarArtistTracks failed: ${e.message}")
            emptyList()
        }
    }
```

- [ ] **Step 4: Patch `getPlaylistSongs` to recognize negative-id "For You" playlists**

Find the existing `getPlaylistSongs(playlistId)` method. Currently it does `getTagNameForPlaylist(...)` then `getTagTopTracks(...)`. Replace its body with:

```kotlin
    suspend fun getPlaylistSongs(playlistId: Long): List<Song> {
        // Negative id → For You. Resolve via portrait (loaded from prefs).
        if (playlistId < 0) {
            val portrait = PrefsManager.loadMusicPortrait() ?: return emptyList()
            // Try genre match
            portrait.genreDist.forEach { g ->
                val genreId = -("genre:${g.name}".hashCode().toLong().let { if (it == Long.MIN_VALUE) -1L else if (it > 0) -it else it })
                if (genreId == playlistId) {
                    return getTagTopTracks(g.name, limit = 25)
                }
            }
            // Try artist match
            portrait.topArtists.forEach { a ->
                val artistId = -("artist:${a.name}".hashCode().toLong().let { if (it == Long.MIN_VALUE) -1L else if (it > 0) -it else it })
                if (artistId == playlistId) {
                    return getSimilarArtistTracks(a.name, limit = 25)
                }
            }
            return emptyList()
        }

        val tagName = getTagNameForPlaylist(playlistId)
        return getTagTopTracks(tagName, limit = 25)
    }
```

Also add the import at the top of the file:
```kotlin
import com.maestro.ai.data.PrefsManager
```

- [ ] **Step 5: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/maestro/ai/data/repository/MusicRepository.kt
git commit -m "feat(repo): add For You playlists + similar-artist tracks + negative-id routing"
```

---

## Task 13: ShareCardRenderer

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ai/ShareCardRenderer.kt`

- [ ] **Step 1: Create `ShareCardRenderer.kt`**

```kotlin
package com.maestro.ai.ai

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.core.content.FileProvider
import com.maestro.ai.data.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Captures a Compose GraphicsLayer to PNG and exposes share / save-to-gallery actions.
 * Files go to cacheDir/share/ and surface via FileProvider for Intent.ACTION_SEND.
 */
object ShareCardRenderer {
    private const val TAG = "ShareCardRenderer"

    suspend fun renderToPng(context: Context, layer: GraphicsLayer): Uri =
        withContext(Dispatchers.IO) {
            val bitmap: Bitmap = layer.toImageBitmap().asAndroidBitmap()
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            val file = File(dir, "weekly_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }

    fun launchShare(context: Context, contentUri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, S.shareWeeklyReport))
    }

    /** Returns true on success. */
    suspend fun saveToGallery(context: Context, src: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val displayName = "MaestroAI_Weekly_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MaestroAI")
                }
                val outUri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
                ) ?: return@withContext false
                context.contentResolver.openOutputStream(outUri)?.use { os ->
                    context.contentResolver.openInputStream(src)?.use { it.copyTo(os) }
                }
                true
            } else {
                // Android <10 — fall back to Pictures/MaestroAI on external storage.
                val picsDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "MaestroAI"
                ).apply { mkdirs() }
                val target = File(picsDir, displayName)
                context.contentResolver.openInputStream(src)?.use { ins ->
                    FileOutputStream(target).use { os -> ins.copyTo(os) }
                }
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "saveToGallery failed: ${e.message}", e)
            false
        }
    }
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`. (If `GraphicsLayer` import fails, the local Compose BOM may not yet expose it; verify the import path matches `androidx.compose.ui.graphics.layer.GraphicsLayer`. If the BOM is older than Compose 1.6, escalate — the spec relies on `rememberGraphicsLayer`.)

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ai/ShareCardRenderer.kt
git commit -m "feat(ai): add ShareCardRenderer (Compose layer → PNG → share/save)"
```

---

## Task 14: FileProvider config

**Files:**
- Create: `app/src/main/res/xml/file_paths.xml`
- Modify: `app/src/main/AndroidManifest.xml`

- [ ] **Step 1: Create `file_paths.xml`**

Path: `app/src/main/res/xml/file_paths.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<paths>
    <cache-path name="share" path="share/" />
</paths>
```

- [ ] **Step 2: Register FileProvider in AndroidManifest**

Open `app/src/main/AndroidManifest.xml`. Inside `<application ...>`, after the existing `<activity>` blocks, add:

```xml
        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.fileprovider"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/file_paths" />
        </provider>
```

- [ ] **Step 3: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/res/xml/file_paths.xml app/src/main/AndroidManifest.xml
git commit -m "feat(android): register FileProvider for share-card PNG export"
```

---

## Task 15: SettingsScreen — extracted from ProfileScreen

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/profile/SettingsScreen.kt`

- [ ] **Step 1: Create `SettingsScreen.kt`**

This is the existing ProfileScreen settings code, lifted as-is and wrapped in a TopAppBar. The exact logic of language switch / Gemma model settings / Last.fm key / API source info MUST match the current `ProfileScreen.kt` (lines 47–445 from the existing file). Copy verbatim, then adjust:

1. Wrap `LazyColumn` in a `Scaffold(topBar = ...)`.
2. Drop sections that aren't settings (user info card stays; local music card and Recent Plays sections are excluded).
3. Take `onBack: () -> Unit` parameter.

```kotlin
package com.maestro.ai.ui.profile

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.StoragePathUtil
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.repository.MusicRepository

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    var showApiInfo by remember { mutableStateOf(false) }
    var showApiKeyInput by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf(PrefsManager.lastFmApiKey) }
    var currentLanguage by remember { mutableStateOf(PrefsManager.language) }

    var showModelSettings by remember { mutableStateOf(false) }
    var customModelDir by remember { mutableStateOf(PrefsManager.modelDir) }
    var foundModels by remember(customModelDir) {
        mutableStateOf(
            if (customModelDir.isNotBlank()) StoragePathUtil.listModelFiles(customModelDir)
            else emptyList()
        )
    }
    var modelAvailable by remember(customModelDir) {
        mutableStateOf(
            Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = customModelDir.ifBlank { null })
                || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = customModelDir.ifBlank { null })
        )
    }

    var hasAllFileAccess by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
            else true
        )
    }

    val manageStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            hasAllFileAccess = Environment.isExternalStorageManager()
            if (customModelDir.isNotBlank()) {
                foundModels = StoragePathUtil.listModelFiles(customModelDir)
                val dir = customModelDir.ifBlank { null }
                modelAvailable = Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = dir)
                    || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = dir)
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(treeUri, takeFlags)
        val filePath = StoragePathUtil.treeUriToFilePath(treeUri)
        if (filePath != null) {
            customModelDir = filePath
            PrefsManager.modelDir = filePath
            foundModels = StoragePathUtil.listModelFiles(filePath)
            val dir = filePath
            modelAvailable = Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = dir)
                || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = dir)
        } else {
            Toast.makeText(context, "无法解析路径,请手动输入", Toast.LENGTH_SHORT).show()
        }
    }

    fun applyModelDir(path: String) {
        val trimmed = path.trim()
        customModelDir = trimmed
        PrefsManager.modelDir = trimmed
        foundModels = if (trimmed.isNotBlank()) StoragePathUtil.listModelFiles(trimmed) else emptyList()
        val dir = trimmed.ifBlank { null }
        modelAvailable = Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = dir)
            || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = dir)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.settingsPageTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = S.back)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            // ─── Language ───
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Language, null, modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(S.language, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        SingleChoiceSegmentedButtonRow {
                            SegmentedButton(
                                selected = currentLanguage == "zh",
                                onClick = { currentLanguage = "zh"; PrefsManager.language = "zh" },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                            ) { Text("中文", fontSize = 13.sp) }
                            SegmentedButton(
                                selected = currentLanguage == "en",
                                onClick = { currentLanguage = "en"; PrefsManager.language = "en" },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                            ) { Text("English", fontSize = 13.sp) }
                        }
                    }
                }
            }

            // ─── Gemma 4 Model Settings ───
            // (Copy verbatim from the original ProfileScreen — same nested Column/Row composition,
            // same showModelSettings expand/collapse, same hasAllFileAccess banner, same OutlinedTextField
            // and three buttons. Refer to ProfileScreen.kt:213-362 in the pre-refactor source.)

            // ─── Last.fm API Key card + expanded form ───
            // (Copy verbatim from ProfileScreen.kt:364-419)

            // ─── API source info card + expanded info ───
            // (Copy verbatim from ProfileScreen.kt:420-445)
        }
    }
}

// ─── Helpers (private to this file) ───

@Composable
private fun ApiInfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SettingsItemRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String, subtitle: String, onClick: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().clickable { onClick() }
        .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp))
    }
}
```

The "(Copy verbatim from ProfileScreen.kt:LINE-LINE)" comments mark sections that should be lifted unchanged. Open the source file and copy those exact `item { ... }` blocks into the corresponding spots.

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`. Compilation will fail until the verbatim sections are filled — that's the point. Fill them and re-run.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/SettingsScreen.kt
git commit -m "feat(ui): extract SettingsScreen as standalone profile sub-page"
```

---

## Task 16: PortraitDashboard component

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/profile/components/PortraitDashboard.kt`

- [ ] **Step 1: Create the dashboard composable**

```kotlin
package com.maestro.ai.ui.profile.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.maestro.ai.data.S
import com.maestro.ai.data.model.MusicPortrait

@Composable
fun PortraitDashboard(portrait: MusicPortrait, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        OverviewCard(portrait)
        Spacer(Modifier.height(8.dp))
        LanguageCard(portrait)
        Spacer(Modifier.height(8.dp))
        GenreCard(portrait)
        Spacer(Modifier.height(8.dp))
        TopArtistsCard(portrait)
    }
}

@Composable
private fun OverviewCard(p: MusicPortrait) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            StatNumber(p.totalSongs.toString(), S.portraitTotalSongs)
            StatNumber(p.totalArtists.toString(), S.portraitTotalArtists)
            StatNumber((p.totalDurationMs / 3_600_000L).toString(), S.portraitTotalDuration)
        }
    }
}

@Composable
private fun StatNumber(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LanguageCard(p: MusicPortrait) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.portraitLanguage, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            val total = p.languageDist.sumOf { it.count }.coerceAtLeast(1)
            // Stacked horizontal bar
            Row(modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.outlineVariant)
            ) {
                p.languageDist.forEachIndexed { idx, lang ->
                    val pct = lang.count.toFloat() / total
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .weight(pct)
                            .background(languageColor(idx))
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            p.languageDist.forEachIndexed { idx, lang ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(languageColor(idx)))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${lang.displayName} ${lang.count * 100 / total}% (${lang.count})",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

private val LANG_COLORS = listOf(0xFFA78BFA, 0xFF60A5FA, 0xFFF472B6, 0xFF34D399, 0xFFFBBF24)
private fun languageColor(i: Int) =
    androidx.compose.ui.graphics.Color(LANG_COLORS[i % LANG_COLORS.size])

@Composable
private fun GenreCard(p: MusicPortrait) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.portraitGenre, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val total = p.genreDist.sumOf { it.count }.coerceAtLeast(1)
            p.genreDist.forEach { g ->
                val pct = g.count * 100 / total
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(g.name, fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text("$pct%", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(pct / 100f)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopArtistsCard(p: MusicPortrait) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.portraitTopArtists, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(p.topArtists) { artist ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(64.dp)) {
                        if (artist.coverUrl.isNotBlank()) {
                            AsyncImage(
                                model = artist.coverUrl,
                                contentDescription = artist.name,
                                modifier = Modifier.size(56.dp).clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(Modifier.size(56.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.MusicNote, null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(artist.name, fontSize = 11.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text("${artist.songCount}", fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/components/PortraitDashboard.kt
git commit -m "feat(ui): add PortraitDashboard composable"
```

---

## Task 17: LocalMusicScreen — scan + portrait sub-page

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/profile/LocalMusicScreen.kt`

- [ ] **Step 1: Create `LocalMusicScreen.kt`**

```kotlin
package com.maestro.ai.ui.profile

import android.Manifest
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.maestro.ai.ai.GemmaCoordinator
import com.maestro.ai.ai.MusicPortraitGenerator
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.repository.LocalMusicScanner
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.profile.components.PortraitDashboard
import com.maestro.ai.ui.recommend.SongRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun LocalMusicScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val audioPermission = if (Build.VERSION.SDK_INT >= 33) {
        rememberPermissionState(Manifest.permission.READ_MEDIA_AUDIO)
    } else {
        rememberPermissionState(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    var localSongCount by remember { mutableIntStateOf(LocalMusicScanner.getCachedCount()) }
    var lastScanTime by remember { mutableLongStateOf(LocalMusicScanner.getLastScanTime()) }
    var isScanning by remember { mutableStateOf(false) }
    var showLocalSongs by remember { mutableStateOf(false) }
    var localSongs by remember { mutableStateOf(LocalMusicScanner.getCached()) }
    var portrait by remember { mutableStateOf(PrefsManager.loadMusicPortrait()) }
    val portraitProgress by MusicPortraitGenerator.progress.collectAsState()
    val gemmaOwner by GemmaCoordinator.currentOwner.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.localMusicPageTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            // Scan status card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.LibraryMusic, null, modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(S.localMusic, fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface)
                                if (localSongCount > 0) {
                                    Text("$localSongCount ${S.localSongCount}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (!audioPermission.status.isGranted) {
                                TextButton(onClick = { audioPermission.launchPermissionRequest() }) {
                                    Text(S.grantAudioPermission, fontSize = 11.sp)
                                }
                            } else {
                                Button(
                                    onClick = {
                                        isScanning = true
                                        scope.launch {
                                            val songs = withContext(Dispatchers.IO) {
                                                LocalMusicScanner.scan(context)
                                            }
                                            localSongs = songs
                                            localSongCount = songs.size
                                            lastScanTime = System.currentTimeMillis()
                                            isScanning = false
                                        }
                                    },
                                    enabled = !isScanning,
                                    shape = RoundedCornerShape(50)
                                ) {
                                    if (isScanning) {
                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary)
                                        Spacer(Modifier.width(6.dp))
                                        Text(S.scanning, fontSize = 12.sp)
                                    } else {
                                        Icon(Icons.Filled.Refresh, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(S.scanLocalMusic, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        if (lastScanTime > 0) {
                            Spacer(Modifier.height(6.dp))
                            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                                .format(Date(lastScanTime))
                            Text("${S.lastScanTime}: $ts", fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                        }
                    }
                }
            }

            // Portrait section header
            item {
                Spacer(Modifier.height(16.dp))
                Text(S.portraitTitle, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }

            // Portrait card / progress / empty / dashboard
            item {
                when {
                    portraitProgress is MusicPortraitGenerator.Progress.Running -> {
                        val running = portraitProgress as MusicPortraitGenerator.Progress.Running
                        PortraitProgressCard(running)
                    }
                    portrait == null -> {
                        PortraitGenerateCard(enabled = localSongCount > 0) {
                            scope.launch {
                                MusicPortraitGenerator.generate(context)
                                portrait = PrefsManager.loadMusicPortrait()
                            }
                        }
                    }
                    else -> {
                        PortraitDashboard(portrait!!)
                    }
                }
            }

            // Regenerate row (when portrait exists)
            if (portrait != null && portraitProgress !is MusicPortraitGenerator.Progress.Running) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(S.portraitGeneratedAt(portrait!!.generatedAt),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = {
                            scope.launch {
                                MusicPortraitGenerator.generate(context)
                                portrait = PrefsManager.loadMusicPortrait()
                            }
                        }, shape = RoundedCornerShape(50)) {
                            Text(S.portraitRegenerate, fontSize = 12.sp)
                        }
                    }
                }
            }

            // AI paused notice if Scene grabs the lock
            if (gemmaOwner is GemmaCoordinator.Owner.Scene) {
                item {
                    Text(S.portraitAiPaused, fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                }
            }

            // All local songs (toggle)
            if (localSongCount > 0) {
                item {
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = { showLocalSongs = !showLocalSongs },
                        modifier = Modifier.padding(horizontal = 20.dp)) {
                        Text(
                            if (showLocalSongs) {
                                if (PrefsManager.isEnglish) "Hide local songs" else "收起本地歌曲"
                            } else {
                                if (PrefsManager.isEnglish) "Show local songs ($localSongCount)" else "展开本地歌曲 ($localSongCount)"
                            },
                            fontSize = 12.sp
                        )
                    }
                }
                if (showLocalSongs) {
                    itemsIndexed(localSongs.take(100)) { idx, song ->
                        SongRow(song = song, index = idx + 1) {
                            MusicPlayerManager.play(song, localSongs)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortraitProgressCard(running: MusicPortraitGenerator.Progress.Running) {
    val etaSec = (running.etaMs / 1000).toInt()
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.portraitGenerating, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { running.current.toFloat() / running.total.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(S.portraitProgress(running.current, running.total, etaSec),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PortraitGenerateCard(enabled: Boolean, onGenerate: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.portraitNotGenerated, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(S.portraitNotGeneratedHint, fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onGenerate, enabled = enabled,
                shape = RoundedCornerShape(50)) {
                Text(S.portraitGenerate, fontSize = 13.sp)
            }
        }
    }
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/LocalMusicScreen.kt
git commit -m "feat(ui): add LocalMusicScreen with portrait generation flow"
```

---

## Task 18: WeeklyReportCard component + helpers

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/profile/components/WeeklyReportCard.kt`

- [ ] **Step 1: Create the file**

```kotlin
package com.maestro.ai.ui.profile.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.data.S
import com.maestro.ai.data.model.WeeklyReport

@Composable
fun WeeklyKeywordCard(report: WeeklyReport) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(S.weekKeyword, fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
            Spacer(Modifier.height(4.dp))
            Text(
                if (report.keyword.isNotBlank()) "「${report.keyword}」"
                else if (report.totalPlays == 0) "—" else "—",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(8.dp))
            val hours = report.totalDurationMs / 3_600_000L
            val minutes = (report.totalDurationMs / 60_000L) % 60
            val deltaText = report.deltaVsLastWeek?.let {
                if (it.playsDeltaPct >= 0) S.weekDeltaUp(it.playsDeltaPct)
                else S.weekDeltaDown(it.playsDeltaPct)
            } ?: ""
            Text(
                "${report.totalPlays} · ${hours}h ${minutes}m" +
                    if (deltaText.isNotBlank()) " · $deltaText" else "",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
fun HourlyChart(hourly: IntArray, modifier: Modifier = Modifier) {
    val maxVal = hourly.max().coerceAtLeast(1)
    Row(modifier = modifier
        .fillMaxWidth()
        .height(60.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (h in 0 until 24) {
            val frac = hourly[h].toFloat() / maxVal
            Box(modifier = Modifier
                .weight(1f)
                .fillMaxHeight(frac)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/components/WeeklyReportCard.kt
git commit -m "feat(ui): add WeeklyKeywordCard + HourlyChart components"
```

---

## Task 19: RecentPlaysScreen — history + weekly report entry

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/profile/RecentPlaysScreen.kt`

- [ ] **Step 1: Create the file**

```kotlin
package com.maestro.ai.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.ai.WeeklyReportGenerator
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.recommend.SongRow
import kotlinx.coroutines.launch

private enum class HistoryFilter { All, ThisWeek, LastWeek }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentPlaysScreen(onBack: () -> Unit, onOpenReport: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf(PrefsManager.loadPlayHistoryV2()) }
    var filter by remember { mutableStateOf(HistoryFilter.All) }

    // Load this-week report for the entry card
    var thisWeekReport by remember {
        mutableStateOf(
            PrefsManager.loadWeeklyReports()[WeeklyReportGenerator.currentWeekStart()]
        )
    }
    LaunchedEffect(Unit) {
        scope.launch {
            thisWeekReport = WeeklyReportGenerator.generate(
                context, WeeklyReportGenerator.currentWeekStart()
            )
        }
    }

    val weekStart = WeeklyReportGenerator.currentWeekStart()
    val weekEnd = weekStart + 7L * 24 * 3600 * 1000L
    val lastWeekStart = weekStart - 7L * 24 * 3600 * 1000L
    val filteredEntries = remember(entries, filter) {
        when (filter) {
            HistoryFilter.All -> entries
            HistoryFilter.ThisWeek -> entries.filter { it.playedAt > 0 && it.playedAt in weekStart until weekEnd }
            HistoryFilter.LastWeek -> entries.filter { it.playedAt > 0 && it.playedAt in lastWeekStart until weekStart }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.recentPlaysPageTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            // Weekly report entry card
            item {
                WeeklyEntryCard(thisWeekReport, weekStart, weekEnd, onOpenReport)
            }

            // Filter chips
            item {
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filter == HistoryFilter.All,
                        onClick = { filter = HistoryFilter.All },
                        label = { Text(S.filterAll, fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = filter == HistoryFilter.ThisWeek,
                        onClick = { filter = HistoryFilter.ThisWeek },
                        label = { Text(S.filterThisWeek, fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = filter == HistoryFilter.LastWeek,
                        onClick = { filter = HistoryFilter.LastWeek },
                        label = { Text(S.filterLastWeek, fontSize = 12.sp) }
                    )
                }
            }

            if (filteredEntries.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.MusicNote, null, modifier = Modifier.size(36.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                            Spacer(Modifier.height(8.dp))
                            Text(S.noHistory,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            } else {
                itemsIndexed(filteredEntries) { idx, entry ->
                    Column {
                        SongRow(song = entry.song, index = idx + 1) {
                            MusicPlayerManager.play(entry.song, filteredEntries.map { it.song })
                        }
                        Text(
                            relativeTime(entry.playedAt),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.padding(start = 80.dp, bottom = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyEntryCard(
    report: com.maestro.ai.data.model.WeeklyReport?,
    weekStart: Long,
    weekEnd: Long,
    onOpen: () -> Unit
) {
    val noData = report == null || report.totalPlays == 0
    Card(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clickable(enabled = !noData) { onOpen() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (noData) MaterialTheme.colorScheme.surfaceVariant
                             else MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.weeklyReport, fontWeight = FontWeight.SemiBold,
                color = if (noData) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.height(4.dp))
            if (noData) {
                Text(S.weekNoDataHint, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val r = report!!
                Text("${S.weekRange(weekStart, weekEnd)} · ${r.totalPlays}" +
                    (if (r.keyword.isNotBlank()) " · 「${r.keyword}」" else ""),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.height(8.dp))
                Text(S.viewWeeklyReport, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private fun relativeTime(playedAt: Long): String {
    if (playedAt <= 0L) return S.historyEarly
    val diff = System.currentTimeMillis() - playedAt
    val sec = diff / 1000
    val min = diff / 60_000
    val hour = diff / 3_600_000
    val day = diff / (24L * 3_600_000)
    return when {
        sec < 60 -> S.relativeJustNow
        min < 60 -> S.relativeMinutesAgo(min.toInt())
        hour < 24 -> S.relativeHoursAgo(hour.toInt())
        day < 7 -> S.relativeDaysAgo(day.toInt())
        else -> {
            val sdf = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
            sdf.format(java.util.Date(playedAt))
        }
    }
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/RecentPlaysScreen.kt
git commit -m "feat(ui): add RecentPlaysScreen with weekly report entry card"
```

---

## Task 20: ShareCardSheet

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/profile/ShareCardSheet.kt`

- [ ] **Step 1: Create the file**

```kotlin
package com.maestro.ai.ui.profile

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.ai.ShareCardRenderer
import com.maestro.ai.data.S
import com.maestro.ai.data.model.WeeklyReport
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareCardSheet(report: WeeklyReport, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 16f)
                .drawWithContent {
                    graphicsLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(graphicsLayer)
                }
            ) {
                ShareCardContent(report)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val uri = ShareCardRenderer.renderToPng(context, graphicsLayer)
                            val ok = ShareCardRenderer.saveToGallery(context, uri)
                            Toast.makeText(
                                context,
                                if (ok) S.savedToGallery else S.savedToGalleryFailed,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(S.saveToGallery) }
                Button(
                    onClick = {
                        scope.launch {
                            val uri = ShareCardRenderer.renderToPng(context, graphicsLayer)
                            ShareCardRenderer.launchShare(context, uri)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(S.shareWeeklyReport) }
            }
        }
    }
}

@Composable
private fun ShareCardContent(report: WeeklyReport) {
    Box(modifier = Modifier
        .fillMaxSize()
        .background(brush = keywordGradient(report.keyword))
    ) {
        Column(modifier = Modifier.padding(28.dp).fillMaxSize()) {
            Text(S.shareCardWatermark, color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(S.shareCardLogoSubtitle, color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp)
            Text(S.weekRange(report.weekStart, report.weekEnd),
                color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)

            Spacer(Modifier.weight(0.4f))

            Text(S.weekKeyword, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            Text(
                if (report.keyword.isNotBlank()) "「${report.keyword}」" else "—",
                color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold
            )
            val hours = report.totalDurationMs / 3_600_000L
            val mins = (report.totalDurationMs / 60_000L) % 60
            Text("${report.totalPlays} · ${hours}h ${mins}m" +
                (report.deltaVsLastWeek?.let {
                    if (it.playsDeltaPct >= 0) " · ↑${it.playsDeltaPct}%"
                    else " · ↓${-it.playsDeltaPct}%"
                } ?: ""),
                color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp)

            Spacer(Modifier.height(20.dp))
            Text(S.weekTopSongs, color = Color.White.copy(alpha = 0.6f),
                fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            report.topSongs.take(3).forEachIndexed { i, s ->
                Text("${i + 1}. ${s.song.name} — ${s.song.artist}  · ${s.playCount}",
                    color = Color.White, fontSize = 12.sp)
            }

            Spacer(Modifier.height(10.dp))
            Text(S.weekTopArtists, color = Color.White.copy(alpha = 0.6f),
                fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text(report.topArtists.take(3).joinToString(" · ") { it.artist },
                color = Color.White, fontSize = 12.sp)

            if (report.topGenres.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(S.weekTopGenres, color = Color.White.copy(alpha = 0.6f),
                    fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Text(report.topGenres.take(3).joinToString(" · ") {
                    val total = report.topGenres.sumOf { g -> g.count }.coerceAtLeast(1)
                    "${it.name} ${it.count * 100 / total}%"
                }, color = Color.White, fontSize = 12.sp)
            }

            Spacer(Modifier.weight(1f))
            Text("${S.shareCardWatermark} · ${S.shareCardLogoSubtitle}",
                color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp)
        }
    }
}

private fun keywordGradient(keyword: String): Brush {
    val k = keyword.lowercase()
    val palette = when {
        listOf("深夜","late","night","quiet","安静").any { k.contains(it) } ->
            listOf(Color(0xFF1A1A2E), Color(0xFF16213E))
        listOf("清晨","morning","sunrise").any { k.contains(it) } ->
            listOf(Color(0xFFFFB347), Color(0xFFFF7A45))
        listOf("运动","workout","激动","energetic").any { k.contains(it) } ->
            listOf(Color(0xFFFF6E7F), Color(0xFFBFE9FF))
        else -> listOf(Color(0xFFA78BFA), Color(0xFF60A5FA))
    }
    return Brush.linearGradient(palette)
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`. If `rememberGraphicsLayer` / `drawLayer` import paths fail, the local Compose BOM may pre-date Compose 1.6 — escalate before continuing.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/ShareCardSheet.kt
git commit -m "feat(ui): add ShareCardSheet with Compose graphics-layer screenshotting"
```

---

## Task 21: WeeklyReportScreen — multi-week chips + detail layout

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/profile/WeeklyReportScreen.kt`

- [ ] **Step 1: Create the file**

```kotlin
package com.maestro.ai.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.ai.WeeklyReportGenerator
import com.maestro.ai.data.S
import com.maestro.ai.data.model.WeeklyReport
import com.maestro.ai.ui.profile.components.HourlyChart
import com.maestro.ai.ui.profile.components.WeeklyKeywordCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyReportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val weeks = remember { WeeklyReportGenerator.availableWeekStarts(4) }
    var selectedWeekStart by remember { mutableLongStateOf(weeks.first()) }
    var report by remember { mutableStateOf<WeeklyReport?>(null) }
    var loading by remember { mutableStateOf(true) }
    var showShareSheet by remember { mutableStateOf(false) }

    LaunchedEffect(selectedWeekStart) {
        loading = true
        scope.launch {
            report = WeeklyReportGenerator.generate(context, selectedWeekStart)
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.weeklyReportPageTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back)
                    }
                },
                actions = {
                    if (report != null && report!!.totalPlays > 0) {
                        IconButton(onClick = { showShareSheet = true }) {
                            Icon(Icons.Filled.IosShare, S.generateShareCard)
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            // Week chips
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(weeks) { ws ->
                        FilterChip(
                            selected = ws == selectedWeekStart,
                            onClick = { selectedWeekStart = ws },
                            label = { Text(weekChipLabel(weeks, ws), fontSize = 12.sp) }
                        )
                    }
                }
            }

            if (loading) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                return@LazyColumn
            }

            val r = report ?: return@LazyColumn

            if (r.totalPlays == 0) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(40.dp),
                        contentAlignment = Alignment.Center) {
                        Text(S.weekNoData, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                return@LazyColumn
            }

            item { WeeklyKeywordCard(r) }

            item {
                Spacer(Modifier.height(12.dp))
                ReportSection(title = S.weekTopSongs) {
                    Column {
                        r.topSongs.forEachIndexed { i, s ->
                            Text("${i + 1}. ${s.song.name} — ${s.song.artist}  · ${s.playCount}",
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 2.dp),
                                color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }

            item {
                ReportSection(title = S.weekTopArtists) {
                    Text(r.topArtists.joinToString(" · ") { "${it.artist} ${it.playCount}" },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface)
                }
            }

            if (r.topGenres.isNotEmpty()) {
                item {
                    ReportSection(title = S.weekTopGenres) {
                        val total = r.topGenres.sumOf { it.count }.coerceAtLeast(1)
                        Text(r.topGenres.joinToString(" · ") {
                            "${it.name} ${it.count * 100 / total}%"
                        }, fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            if (r.topLanguages.isNotEmpty()) {
                item {
                    ReportSection(title = S.weekTopLanguages) {
                        val total = r.topLanguages.sumOf { it.count }.coerceAtLeast(1)
                        Text(r.topLanguages.joinToString(" · ") {
                            "${it.displayName} ${it.count * 100 / total}%"
                        }, fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            if (r.newArtists.isNotEmpty()) {
                item {
                    ReportSection(title = S.weekNewArtists) {
                        Text(r.newArtists.joinToString(" · "),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            item {
                ReportSection(title = S.weekHourly) {
                    Column {
                        HourlyChart(r.hourlyDistribution)
                        Row(modifier = Modifier.fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf("0", "6", "12", "18").forEach {
                                Text(it, fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showShareSheet && report != null) {
        ShareCardSheet(report = report!!, onDismiss = { showShareSheet = false })
    }
}

@Composable
private fun ReportSection(title: String, body: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            body()
        }
    }
}

private fun weekChipLabel(weeks: List<Long>, ws: Long): String =
    when (weeks.indexOf(ws)) {
        0 -> S.weekThis
        1 -> S.weekLast
        2 -> S.weekTwoAgo
        3 -> S.weekThreeAgo
        else -> "${ws}"
    }
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/WeeklyReportScreen.kt
git commit -m "feat(ui): add WeeklyReportScreen with multi-week chips + share entry"
```

---

## Task 22: ProfileScreen — slim to navigation only

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/profile/ProfileScreen.kt`

- [ ] **Step 1: Replace ProfileScreen.kt entirely**

```kotlin
package com.maestro.ai.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.repository.LocalMusicScanner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onOpenSettings: () -> Unit,
    onOpenLocalMusic: () -> Unit,
    onOpenRecentPlays: () -> Unit
) {
    var localCount by remember { mutableIntStateOf(LocalMusicScanner.getCachedCount()) }
    var historyCount by remember { mutableIntStateOf(PrefsManager.loadPlayHistoryV2().size) }

    // Refresh counts on resume (every recomposition is also fine for this size of read)
    DisposableEffect(Unit) {
        localCount = LocalMusicScanner.getCachedCount()
        historyCount = PrefsManager.loadPlayHistoryV2().size
        onDispose { }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            Text(S.profileTitle, style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp))
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AccountCircle, null, modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("MaestroAI User", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("AI-powered music experience", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            ProfileNavRow(Icons.Filled.Settings, S.settingsPageTitle, "", onOpenSettings)
            ProfileNavRow(Icons.Filled.LibraryMusic, S.localMusicPageTitle,
                if (localCount > 0) S.historyCount(localCount) else "", onOpenLocalMusic)
            ProfileNavRow(Icons.Filled.History, S.recentPlaysPageTitle,
                if (historyCount > 0) S.historyCount(historyCount) else "", onOpenRecentPlays)
        }
    }
}

@Composable
private fun ProfileNavRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String, subtitle: String, onClick: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().clickable { onClick() }
        .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface)
            if (subtitle.isNotBlank()) {
                Text(subtitle, fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp))
    }
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`. The compile error from the obsolete `ProfileScreen()` call site (in `MainScreen`) is expected and will be fixed in Task 23. If any other call site errors appear, fix them before proceeding.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/ProfileScreen.kt
git commit -m "refactor(ui): slim ProfileScreen to a 3-row navigation page"
```

---

## Task 23: MainScreen — wire up new routes

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/MainScreen.kt`

- [ ] **Step 1: Replace the ProfileScreen route + add 4 new routes**

In `MainScreen.kt`'s `NavHost { ... }`, replace:

```kotlin
            composable("profile") {
                ProfileScreen()
            }
```

with:

```kotlin
            composable("profile") {
                ProfileScreen(
                    onOpenSettings = { navController.navigate("profile/settings") },
                    onOpenLocalMusic = { navController.navigate("profile/local-music") },
                    onOpenRecentPlays = { navController.navigate("profile/recent") }
                )
            }
            composable("profile/settings") {
                SettingsScreen(onBack = { navController.navigateUp() })
            }
            composable("profile/local-music") {
                LocalMusicScreen(onBack = { navController.navigateUp() })
            }
            composable("profile/recent") {
                RecentPlaysScreen(
                    onBack = { navController.navigateUp() },
                    onOpenReport = { navController.navigate("profile/recent/report") }
                )
            }
            composable("profile/recent/report") {
                WeeklyReportScreen(onBack = { navController.navigateUp() })
            }
```

Add the imports at the top:

```kotlin
import com.maestro.ai.ui.profile.LocalMusicScreen
import com.maestro.ai.ui.profile.RecentPlaysScreen
import com.maestro.ai.ui.profile.SettingsScreen
import com.maestro.ai.ui.profile.WeeklyReportScreen
```

- [ ] **Step 2: Verify the bottom-bar logic still hides on sub-routes**

`MainScreen.kt` already uses:
```kotlin
val showBottomBar = currentRoute in listOf("recommend", "discover", "profile")
```
which already excludes `profile/settings`, `profile/local-music`, `profile/recent`, `profile/recent/report`. **No change needed**.

- [ ] **Step 3: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4: Manual smoke test**

Run: `./gradlew installDebug`
- Open the app → tap Profile tab → see 3 rows (Settings / Local Music / Recent Plays).
- Tap each row → sub-page opens with TopAppBar back arrow.
- Bottom nav hides on sub-pages.
- MiniPlayerBar (if a song is playing) still appears on sub-pages.
- Back from each sub-page returns to the Profile tab.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/MainScreen.kt
git commit -m "feat(nav): wire up profile sub-routes (settings, local-music, recent, report)"
```

---

## Task 24: RecommendScreen — "For You" section

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/recommend/RecommendScreen.kt`

- [ ] **Step 1: Extend `RecommendCache`**

Find the `private object RecommendCache { ... }` block and replace with:

```kotlin
private object RecommendCache {
    var playlists: List<Playlist> = emptyList()
    var newSongs: List<Song> = emptyList()
    var forYouGenrePlaylists: List<Playlist> = emptyList()
    var forYouArtistPlaylists: List<Playlist> = emptyList()
    var forYouPortraitGeneratedAt: Long = 0L
    var loaded: Boolean = false

    fun initFromDisk() {
        if (loaded) return
        val diskPlaylists = PrefsManager.loadRecommendPlaylists()
        val diskSongs = PrefsManager.loadRecommendSongs()
        if (diskPlaylists.isNotEmpty() || diskSongs.isNotEmpty()) {
            playlists = diskPlaylists
            newSongs = diskSongs
            loaded = true
        }
    }

    fun saveToDisk() {
        PrefsManager.saveRecommendPlaylists(playlists)
        PrefsManager.saveRecommendSongs(newSongs)
    }
}
```

(For You playlists are intentionally NOT persisted — they're cheap to recompute from the portrait, and we want them to refresh whenever the portrait changes.)

- [ ] **Step 2: Add a "For You" loader inside `RecommendScreen`**

Add at the top of `RecommendScreen()` body, alongside the existing `var playlists = ...` etc.:

```kotlin
    var forYouGenres by remember { mutableStateOf(RecommendCache.forYouGenrePlaylists) }
    var forYouArtists by remember { mutableStateOf(RecommendCache.forYouArtistPlaylists) }
    var showApiKeyHint by remember { mutableStateOf(false) }
```

Then inside the existing `LaunchedEffect(Unit) { ... }` block, after `if (!RecommendCache.loaded) loadData()`, append:

```kotlin
        val portrait = PrefsManager.loadMusicPortrait()
        when {
            portrait != null && MusicRepository.lastFmApiKey.isNotBlank() -> {
                if (RecommendCache.forYouPortraitGeneratedAt != portrait.generatedAt
                    || RecommendCache.forYouGenrePlaylists.isEmpty()) {
                    forYouGenres = repository.getForYouGenrePlaylists(portrait, max = 3)
                    forYouArtists = repository.getForYouArtistPlaylists(portrait, max = 3)
                    RecommendCache.forYouGenrePlaylists = forYouGenres
                    RecommendCache.forYouArtistPlaylists = forYouArtists
                    RecommendCache.forYouPortraitGeneratedAt = portrait.generatedAt
                }
            }
            portrait != null && MusicRepository.lastFmApiKey.isBlank() -> {
                showApiKeyHint = true
            }
            else -> Unit
        }
```

- [ ] **Step 3: Render the "For You" section above existing playlists**

In the `LazyColumn` body, AFTER the header `item { Row { ... } }` (the title + refresh icon) but BEFORE `if (isLoading)`, insert:

```kotlin
        if (forYouGenres.isNotEmpty() || forYouArtists.isNotEmpty()) {
            item {
                Text(S.forYou, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(forYouGenres + forYouArtists) { playlist ->
                        PlaylistCard(
                            playlist = playlist,
                            onClick = {
                                loadingPlaylist = true
                                selectedPlaylistName = playlist.name
                                scope.launch {
                                    val songs = repository.getPlaylistSongs(playlist.id)
                                    selectedPlaylistSongs = songs
                                    loadingPlaylist = false
                                }
                            }
                        )
                    }
                }
            }
        } else if (showApiKeyHint) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Text(S.forYouNeedApiKey, fontSize = 12.sp,
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
```

(The hint card is a "soft" prompt — clicking it doesn't navigate; the user opens Settings via the Profile tab. If you want a click-to-jump, the screen would need a `onOpenSettings` callback wired through `MainScreen`. Spec defers this; keep the static hint for now.)

- [ ] **Step 4: Verify compilation**

Run: `./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/recommend/RecommendScreen.kt
git commit -m "feat(ui): add For You section to RecommendScreen (portrait-driven)"
```

---

## Task 25: End-to-end manual QA + small cleanup

**Files:**
- Modify (if issues found): any of the above

- [ ] **Step 1: Run the QA checklist from the spec**

Run: `./gradlew installDebug`
Walk through the QA checklist in section 16 of the spec doc:

1. Routing — Profile → 3 sub-pages, back works, bottom-bar hides on sub-pages.
2. Settings — language switch, Gemma path, Last.fm key, all-files-access banner work as before.
3. Migration — fresh upgrade from a prior install: old `play_history` rows show as "earlier" in Recent Plays; weekly report ignores them.
4. Portrait generation — scan → generate → progress card with ETA → dashboard shows; offline → Last.fm fails → Gemma fallback → some unknown.
5. For You — with portrait + API key: 6 cards (3 genres + 3 artists). Tap a card → song list loads. Without API key + with portrait: hint card visible.
6. Play history — playing a song advances Recent Plays + updates the in-memory list with timestamps.
7. Weekly report — empty week → entry card says "no plays"; week with plays → keyword card + Top sections + hourly chart; chip switching across 4 weeks works.
8. Share card — generated PNG visible in BottomSheet. [Save] writes to `Pictures/MaestroAI`. [Share] opens chooser. Watermark says "MaestroAI · AI 音乐画像" / "MaestroAI · AI Music Profile".
9. Concurrency — Generate portrait → switch to Discover → Scene → Scene Rec waits for the portrait to finish (you'll see it block briefly).
10. i18n — toggle language in Settings, walk through all new screens and verify localized strings.

- [ ] **Step 2: Fix any issues found**

For each issue found:
1. Fix in the relevant file.
2. Re-run `./gradlew assembleDebug`.
3. Commit per fix:
```bash
git commit -m "fix(<area>): <one-line description>"
```

- [ ] **Step 3: Final lint sweep**

Run: `./gradlew lintDebug`
Expected: No new errors. New warnings on files we created are acceptable; document any blocking errors.

- [ ] **Step 4: Final commit**

If all clean and no fixes needed, no further commit. The branch is ready for review.

---

## Cross-task notes

- **Worktree.** Per CLAUDE.md / superpowers conventions, this plan should run in a worktree branched from `main`. If you (the implementer) entered without one, create one before Task 1: `git checkout -b feat/profile-portrait-weekly-report`.
- **Commit cadence.** Every task ends in a commit. Don't bundle multiple tasks into one commit even if they touch related files.
- **Failure handling.** If a step fails (compile error, unexpected runtime crash), fix in place — don't leap ahead. Adjust the subsequent task if a contract changed (e.g. you renamed a property).
- **No new dependencies.** All work uses libraries already in `gradle/libs.versions.toml`. If a step requires something missing, stop and escalate.
