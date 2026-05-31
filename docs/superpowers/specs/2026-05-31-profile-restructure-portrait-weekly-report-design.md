# Profile 重构 + 本地音乐画像 + 听歌周报 — 设计稿

**日期**:2026-05-31
**作者**:brainstorming session
**状态**:已通过 brainstorming 评审,等待 implementation plan

---

## 1. 背景与目标

当前 `ProfileScreen.kt` 是一个单页 `LazyColumn`,把"设置 / 本地音乐扫描 / 最近播放"三类无关内容混在一起。本次工作做三件事:

1. **重构 Profile**:把上述三类内容拆成 3 个二级页(`profile/settings`、`profile/local-music`、`profile/recent`),Profile 一级页瘦身为纯导航。
2. **本地音乐画像**:扫描完本地音乐后,基于歌手 / 语种 / 流派 等维度生成"音乐画像";画像同步驱动推荐页 `RecommendScreen` 顶部新增的"为你"区块。
3. **听歌周报**:基于带时间戳的播放历史,聚合自然周(周一至周日)的多维度统计 + 一句关键词总结,并支持生成精美分享卡(竖图 PNG,带 logo/水印,可分享/保存)。

## 2. 范围

### In scope
- Profile 一级页 + 3 个二级页(Settings / LocalMusic / RecentPlays)
- 本地音乐画像:总数 / 歌手 / 语种 / 流派维度,Last.fm enrich + Gemma 兜底
- 推荐页"为你"区块(画像驱动)
- 播放历史改造:加时间戳,容量提到 5000
- 听歌周报:8 个维度 + 周次切换(最近 4 周)
- 分享卡:竖图 9:16,Compose 离屏渲染 → PNG → FileProvider + ACTION_SEND

### Out of scope
- 周聚合快照(后续若有性能问题再做)
- 流派语义归一(`indie rock` / `alternative rock` 仍视为不同流派)
- 二维码 / app 下载链接
- 推荐页"为你"区块的进一步个性化算法(协同过滤等)

## 3. 整体架构

延续项目"无 ViewModel + 单例 `object` + `StateFlow` / `mutableStateOf`"的风格,新增逻辑放新文件,不引入 DI 框架。

### 路由结构(`MainScreen.kt`)

```
recommend                  → RecommendScreen (顶部新增"为你"区块)
discover                   → DiscoverListScreen (不变)
  discover/scene
  discover/chat
  discover/dj
profile                    → ProfileScreen (瘦身 — 仅导航)
  profile/settings         → SettingsScreen
  profile/local-music      → LocalMusicScreen (含画像)
  profile/recent           → RecentPlaysScreen (周报入口)
    profile/recent/report  → WeeklyReportScreen (周报详情)
```

`showBottomBar` 规则:`currentRoute in listOf("recommend", "discover", "profile")`,所有子页自动隐藏底部 nav。

### 新增/修改文件清单

```
app/src/main/java/com/maestro/ai/
├── ai/
│   ├── MusicPortraitGenerator.kt      [NEW] Last.fm enrich + Gemma 兜底
│   ├── WeeklyReportGenerator.kt       [NEW] 周报聚合
│   ├── GemmaPortraitClient.kt         [NEW] Gemma 文本推断 (流派/关键词)
│   ├── GemmaCoordinator.kt            [NEW] 全局 Gemma 并发闸门
│   ├── Gemma4Client.kt                [EDIT] 删除 private mutex; 改用 GemmaCoordinator;新增 generateText
│   └── ShareCardRenderer.kt           [NEW] Compose 截图 → PNG → 分享
├── data/
│   ├── PrefsManager.kt                [EDIT] 加 5 个 key + 迁移标记 + 迁移逻辑
│   ├── Strings.kt                     [EDIT] i18n 新增条目
│   ├── api/MusicApi.kt                [EDIT] LastFmApi 新增 artist.getInfo / getsimilar / artist.getTopTags
│   ├── model/
│   │   ├── PlayHistoryEntry.kt        [NEW]
│   │   ├── MusicPortrait.kt           [NEW]
│   │   ├── WeeklyReport.kt            [NEW]
│   │   └── ArtistTagCacheEntry.kt     [NEW]
│   └── repository/
│       └── MusicRepository.kt         [EDIT] +getForYouGenrePlaylists / +getForYouArtistPlaylists / +getForYouPlaylistSongs / getPlaylistSongs 加负 id 分支
├── player/
│   └── MusicPlayerManager.kt          [EDIT] play() 写入 PlayHistoryEntry(playedAt)
└── ui/
    ├── MainScreen.kt                  [EDIT] 新增 4 条 composable 路由
    ├── profile/
    │   ├── ProfileScreen.kt           [REWRITE] 瘦身为导航页
    │   ├── SettingsScreen.kt          [NEW] 从 ProfileScreen 搬出
    │   ├── LocalMusicScreen.kt        [NEW] 扫描 + 画像
    │   ├── RecentPlaysScreen.kt       [NEW] 历史 + 周报入口
    │   ├── WeeklyReportScreen.kt      [NEW] 周报详情
    │   ├── ShareCardSheet.kt          [NEW] 分享卡 BottomSheet
    │   └── components/
    │       ├── PortraitDashboard.kt   [NEW] 画像仪表盘
    │       └── WeeklyReportCard.kt    [NEW] 周报概览卡
    └── recommend/
        └── RecommendScreen.kt         [EDIT] 顶部"为你"区块

app/src/main/res/
├── xml/file_paths.xml                 [NEW] FileProvider 路径配置
└── AndroidManifest.xml                [EDIT] 注册 FileProvider
```

## 4. 数据模型

### 4.1 PlayHistoryEntry

```kotlin
// data/model/PlayHistoryEntry.kt
data class PlayHistoryEntry(
    val song: Song,
    val playedAt: Long       // 0L 表示迁移自旧版,不参与时间窗统计
)
```

### 4.2 MusicPortrait

```kotlin
// data/model/MusicPortrait.kt
data class MusicPortrait(
    val totalSongs: Int,
    val totalArtists: Int,
    val totalDurationMs: Long,
    val languageDist: List<LanguageStat>,    // 全部展示
    val genreDist: List<GenreStat>,          // Top 5
    val topArtists: List<ArtistStat>,        // Top 10
    val generatedAt: Long,
    val coverage: PortraitCoverage
)

data class LanguageStat(val code: String, val displayName: String, val count: Int)
data class GenreStat(val name: String, val count: Int)
data class ArtistStat(val name: String, val songCount: Int, val coverUrl: String = "")
data class PortraitCoverage(
    val genreFromLastFm: Int,
    val genreFromGemma: Int,
    val genreUnknown: Int
)
```

### 4.3 WeeklyReport

```kotlin
// data/model/WeeklyReport.kt
data class WeeklyReport(
    val weekStart: Long,                      // ISO 周一 00:00 (本地时区)
    val weekEnd: Long,                        // 下周一 00:00 (exclusive)
    val totalPlays: Int,                      // 维度 1
    val totalDurationMs: Long,
    val topSongs: List<SongPlayStat>,         // 维度 2 — Top 5
    val topArtists: List<ArtistPlayStat>,     // 维度 3 — Top 5
    val topGenres: List<GenreStat>,           // 维度 4 — Top 3
    val topLanguages: List<LanguageStat>,
    val newArtists: List<String>,             // 维度 5
    val hourlyDistribution: IntArray,         // 维度 6 — 24 长度
    val keyword: String,                       // 维度 7 — Gemma 输出
    val deltaVsLastWeek: WeeklyDelta?,         // 维度 8
    val generatedAt: Long
)

data class SongPlayStat(val song: Song, val playCount: Int)
data class ArtistPlayStat(val artist: String, val playCount: Int, val coverUrl: String = "")
data class WeeklyDelta(val playsDeltaPct: Int, val newArtistsDelta: Int)
```

### 4.4 ArtistTagCacheEntry

```kotlin
// data/model/ArtistTagCacheEntry.kt
data class ArtistTagCacheEntry(
    val artist: String,
    val genres: List<String>,    // 已归一化 (小写、连字符 → 空格)
    val coverUrl: String,
    val source: TagSource,       // LASTFM | GEMMA | UNKNOWN
    val cachedAt: Long
)
enum class TagSource { LASTFM, GEMMA, UNKNOWN }
```

## 5. PrefsManager 改动

### 5.1 新增 keys

```kotlin
private const val KEY_PLAY_HISTORY_V2     = "play_history_v2"      // List<PlayHistoryEntry>
private const val KEY_MUSIC_PORTRAIT      = "music_portrait"       // MusicPortrait?
private const val KEY_ARTIST_TAG_CACHE    = "artist_tag_cache"     // Map<String, ArtistTagCacheEntry>
private const val KEY_WEEKLY_REPORT_CACHE = "weekly_report_cache"  // Map<Long, WeeklyReport>(key = weekStart)
private const val KEY_HISTORY_MIGRATED_V2 = "history_migrated_v2"  // Boolean — 迁移标记
private const val MAX_HISTORY = 5000                               // 从 1000 提升
```

### 5.2 旧数据一次性迁移

`PrefsManager.init()` 末尾追加:

```kotlin
if (!prefs.getBoolean(KEY_HISTORY_MIGRATED_V2, false)) {
    val legacy = loadSongList(KEY_PLAY_HISTORY)
    if (legacy.isNotEmpty()) {
        val migrated = legacy.map { PlayHistoryEntry(it, playedAt = 0L) }
        savePlayHistoryV2(migrated)
    }
    prefs.edit()
        .putBoolean(KEY_HISTORY_MIGRATED_V2, true)
        .remove(KEY_PLAY_HISTORY)
        .apply()
}
```

### 5.3 新增方法

```kotlin
fun loadPlayHistoryV2(): List<PlayHistoryEntry>
fun savePlayHistoryV2(history: List<PlayHistoryEntry>)
fun loadMusicPortrait(): MusicPortrait?
fun saveMusicPortrait(p: MusicPortrait?)
fun loadArtistTagCache(): MutableMap<String, ArtistTagCacheEntry>
fun saveArtistTagCache(cache: Map<String, ArtistTagCacheEntry>)
fun loadWeeklyReports(): MutableMap<Long, WeeklyReport>
fun cacheWeeklyReport(report: WeeklyReport)
```

## 6. Profile 一级页(瘦身)

布局:

- `TopAppBar` 标题 = `S.profileTitle`
- 用户卡片(保留)
- 三行 `SettingsItem` 风格:
  - ⚙️ 设置 → `nav("profile/settings")`
  - 🎵 本地音乐 — `subtitle = "{LocalMusicScanner.getCachedCount()} 首"` → `nav("profile/local-music")`
  - 🕐 最近播放 — `subtitle = "{PrefsManager.loadPlayHistoryV2().size} 首"` → `nav("profile/recent")`

count 用 `remember { mutableStateOf(...) }` 持有,从 PrefsManager 同步读(无网络,几毫秒)。返回 Profile 时通过 `DisposableEffect` 重新读一次,保证从二级页改动后回来时数字是新的。

## 7. 设置二级页

`SettingsScreen.kt`:从 `ProfileScreen` 中**原样剪出**以下卡片(逻辑不变):

- 语言切换(SegmentedButton)
- Gemma 4 模型设置(自定义路径 / 文件夹选择 / 所有文件访问 / 检测列表)
- Last.fm API Key
- 音乐数据源说明

Compose 顶部包 `TopAppBar(title=S.settingsPageTitle, navigationIcon=back)`,内容为 `LazyColumn`。

## 8. 本地音乐二级页(含画像)

### 8.1 UI 布局(B 仪表盘风格)

```
TopAppBar (← 本地音乐)
─ 扫描状态卡 (1247 首 · 89 歌手 · 上次扫描 + [重新扫描])
─ 我的音乐画像
   - 未生成 → 入口卡 ([生成画像])
   - 生成中 → 进度卡 (n/total · 预计还需 X 秒)
   - 已生成 → PortraitDashboard (4 张子卡):
       a) 概览卡 (totalSongs / totalArtists / totalDurationMs)
       b) 语种分布 (横条 + 百分比, 全部展示)
       c) Top 流派 (横条排行, Top 5)
       d) Top 歌手 (LazyRow 头像列表, Top 10)
   - 底部: 上次生成时间 + [重新生成]
─ 全部本地歌曲
   - [展开/收起] 切换
   - 展开后用现有 SongRow 渲染
```

### 8.2 画像生成流程(`MusicPortraitGenerator`)

```kotlin
object MusicPortraitGenerator {
    sealed class Progress {
        object Idle : Progress()
        data class Running(val current: Int, val total: Int, val etaMs: Long) : Progress()
        data class Done(val portrait: MusicPortrait) : Progress()
        data class Error(val msg: String) : Progress()
    }

    private val _progress = MutableStateFlow<Progress>(Progress.Idle)
    val progress: StateFlow<Progress> = _progress

    suspend fun generate(context: Context) {
        val songs = LocalMusicScanner.getCached()
        val cache = PrefsManager.loadArtistTagCache()
        val artists = songs.map { it.artist }.distinct()
        val total = artists.size
        val perArtistMs = mutableListOf<Long>()

        artists.forEachIndexed { idx, artist ->
            if (cache[artist] == null) {
                val start = System.currentTimeMillis()
                val entry = lookupArtistTag(artist) ?: gemmaFallback(artist)
                cache[artist] = entry
                perArtistMs.add(System.currentTimeMillis() - start)
                if ((idx + 1) % 5 == 0) PrefsManager.saveArtistTagCache(cache)
                delay(200)  // Last.fm 限流
            }
            val avgMs = if (perArtistMs.isEmpty()) 200L else perArtistMs.average().toLong()
            val eta = avgMs * (total - idx - 1)
            _progress.value = Progress.Running(idx + 1, total, eta)
        }

        PrefsManager.saveArtistTagCache(cache)

        val portrait = aggregate(songs, cache)
        PrefsManager.saveMusicPortrait(portrait)
        _progress.value = Progress.Done(portrait)
    }

    private suspend fun lookupArtistTag(artist: String): ArtistTagCacheEntry? { /* Last.fm artist.getInfo */ }
    private suspend fun gemmaFallback(artist: String): ArtistTagCacheEntry { /* GemmaPortraitClient.inferGenre */ }
    private fun aggregate(songs: List<Song>, cache: Map<String, ArtistTagCacheEntry>): MusicPortrait { /* ... */ }
}
```

**语种识别规则**(纯本地):

```kotlin
fun detectLanguage(text: String): String {
    val cjk = Regex("\\p{IsHan}")
    val hiragana = Regex("\\p{IsHiragana}|\\p{IsKatakana}")
    val hangul = Regex("\\p{IsHangul}")
    return when {
        hiragana.containsMatchIn(text) -> "ja"
        hangul.containsMatchIn(text) -> "ko"
        cjk.containsMatchIn(text) -> "zh"
        text.matches(Regex("[\\p{Alpha}\\s'.,!?-]+")) -> "en"
        else -> "other"
    }
}
```
对每首歌取 `name + " " + artist` 输入,统计每语种条数。

**流派归一化**:仅 `lowercase()` + `replace("-", " ")` + `trim()`,不做语义合并。

**进度 ETA 算法**:取已处理歌手的实际平均耗时,乘剩余数量。无样本时默认 200ms。

### 8.3 与现有 `SongRow` 复用

"全部本地歌曲"列表沿用 `recommend/RecommendScreen.kt` 暴露的 `SongRow` composable。

## 9. 推荐页"为你"区块

### 9.1 触发条件

`RecommendScreen` 的 `LaunchedEffect(Unit)` 中:

```kotlin
val portrait = PrefsManager.loadMusicPortrait()
val hasApiKey = MusicRepository.lastFmApiKey.isNotBlank()
when {
    portrait != null && hasApiKey -> loadForYou(portrait)
    portrait != null && !hasApiKey -> showApiKeyHint = true
    else -> Unit  // 不显示
}
```

### 9.2 UI

```
[标题: 为你]
LazyRow:
  - 流派歌单 ×3 (基于 portrait.genreDist Top 3 → name = "{genre} · 你的最爱")
  - 歌手相似精选 ×3 (基于 portrait.topArtists Top 3 → name = "{artist} 相似精选")

(无 API key 时:替换为提示卡 "配置 Last.fm API Key 后启用 → 跳转设置")
```

### 9.3 数据接口(`MusicRepository`)

```kotlin
suspend fun getForYouGenrePlaylists(portrait: MusicPortrait, max: Int = 3): List<Playlist>
suspend fun getForYouArtistPlaylists(portrait: MusicPortrait, max: Int = 3): List<Playlist>
suspend fun getForYouPlaylistSongs(playlist: Playlist): List<Song>
   /* 流派歌单 → getTagTopTracks
      歌手相似精选 → lastFmApi.getSimilarArtists → 每相似歌手取 top 1-2 → enrichWithPlaybackUrls */
```

`Playlist.id` 用负值避免与默认 ID 冲突:
- 流派歌单:`-(genre.name.hashCode().toLong())`
- 歌手歌单:`-("artist:$name".hashCode().toLong())`

`MusicRepository.getPlaylistSongs(id)` 添加分支:`id < 0` → 走"为你"逻辑。

### 9.4 LastFmApi 扩展

```kotlin
@GET("/2.0/?method=artist.getsimilar&format=json")
suspend fun getSimilarArtists(
    @Query("api_key") apiKey: String,
    @Query("artist") artist: String,
    @Query("limit") limit: Int = 8
): JsonObject

@GET("/2.0/?method=artist.gettoptags&format=json")
suspend fun getArtistTopTags(
    @Query("api_key") apiKey: String,
    @Query("artist") artist: String
): JsonObject

@GET("/2.0/?method=artist.getinfo&format=json")
suspend fun getArtistInfo(
    @Query("api_key") apiKey: String,
    @Query("artist") artist: String
): JsonObject
```

### 9.5 缓存

`RecommendCache` 增加字段:

```kotlin
object RecommendCache {
    var forYouGenrePlaylists: List<Playlist> = emptyList()
    var forYouArtistPlaylists: List<Playlist> = emptyList()
    var forYouPortraitGeneratedAt: Long = 0L  // 与画像 generatedAt 比对,过期则重拉
}
```

## 10. 最近播放二级页

### 10.1 UI

```
TopAppBar (← 最近播放)
─ 周报入口卡:
    数据存在 → 显示周关键词 + 数字 + [查看周报]
    数据不存在 → 提示卡 "本周还没有听歌记录,听几首再回来吧"
─ 播放历史
    [筛选 chip: 全部 / 本周 / 上周]
    SongRow 列表 (附 "X 分钟前" / "昨天 14:23" 等相对时间)
```

### 10.2 时间显示

`fun relativeTime(playedAt: Long): String`,简单实现:`< 60s → "刚刚"`、`< 60min → "X 分钟前"`、`< 24h → "X 小时前"`、`< 7d → "X 天前"`、其余显示 `MM-dd HH:mm`。`playedAt == 0L` 显示 `"早期记录"`。

## 11. 周报详情页 (`WeeklyReportScreen.kt`)

### 11.1 UI

```
TopAppBar (← 本周周报 | 右上 [生成分享卡])
─ 周次切换 chip 行 (本周 / 上周 / 上上周 / 上 3 周)
─ 关键词大字卡 ("「深夜民谣」" + 47 首 · 3.2 小时 · ↑32%)
─ Top 单曲 (Top 5)
─ Top 歌手 (Top 5,头像 LazyRow + 播放次数)
─ Top 流派 / 语种 (横条 + 百分比, Top 3)
─ 新发现的歌手 (Chip 列表, 上周首次出现的歌手)
─ 听歌时段 (24 柱状条 + 0/6/12/18 刻度)
```

无数据周(切到完全空的某周)显示空态:`"这周没有听歌记录"`。

### 11.2 周次计算

```kotlin
fun currentWeekStart(): Long {
    val cal = Calendar.getInstance().apply {
        firstDayOfWeek = Calendar.MONDAY
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}
```

可切换的周列表:`generateSequence(currentWeekStart()) { it - 7*24*3600*1000L }.take(4).toList()`,过滤掉完全无数据的过早周(在 chip 上仍显示但点入显示空态)。

### 11.3 周报缓存策略

- 入页时若已缓存(`PrefsManager.loadWeeklyReports()[weekStart]`)则直接渲染
- 否则现场调用 `WeeklyReportGenerator.generate(weekStart)`,完成后写缓存
- 当周(本周)缓存的有效期 = 5 分钟(超过则重算,因为还在累积)
- 历史周(已闭合)缓存永久有效,直到用户主动重置或迁移

## 12. 周报生成器 (`WeeklyReportGenerator`)

### 12.1 核心算法

```kotlin
object WeeklyReportGenerator {
    suspend fun generate(weekStart: Long): WeeklyReport = withContext(Dispatchers.IO) {
        val history = PrefsManager.loadPlayHistoryV2()
        val weekEnd = weekStart + 7 * 24 * 3600 * 1000L
        val thisWeek = history.filter { it.playedAt in weekStart until weekEnd }
        if (thisWeek.isEmpty()) return@withContext emptyReport(weekStart, weekEnd)

        val lastWeekStart = weekStart - 7 * 24 * 3600 * 1000L
        val lastWeek = history.filter { it.playedAt in lastWeekStart until weekStart }

        // 维度 1
        val totalPlays = thisWeek.size
        val totalDuration = thisWeek.sumOf { it.song.duration }

        // 维度 2 — Top songs
        val topSongs = thisWeek.groupBy { it.song.id }
            .map { (_, plays) -> SongPlayStat(plays.first().song, plays.size) }
            .sortedByDescending { it.playCount }.take(5)

        // 维度 3 — Top artists
        val tagCache = PrefsManager.loadArtistTagCache()
        val topArtists = thisWeek.groupBy { it.song.artist }
            .map { (a, plays) -> ArtistPlayStat(a, plays.size, tagCache[a]?.coverUrl ?: "") }
            .sortedByDescending { it.playCount }.take(5)

        // 维度 4 — Top genres / languages
        val genreCounts = mutableMapOf<String, Int>()
        thisWeek.forEach {
            val tags = tagCache[it.song.artist]?.genres ?: emptyList()
            tags.firstOrNull()?.let { g -> genreCounts.merge(g, 1, Int::plus) }
        }
        val topGenres = genreCounts.entries.sortedByDescending { it.value }
            .take(3).map { GenreStat(it.key, it.value) }
        val langCounts = mutableMapOf<String, Int>()
        thisWeek.forEach {
            val l = MusicPortraitGenerator.detectLanguage("${it.song.name} ${it.song.artist}")
            langCounts.merge(l, 1, Int::plus)
        }
        val topLanguages = langCounts.entries.sortedByDescending { it.value }
            .map { LanguageStat(it.key, displayName(it.key), it.value) }

        // 维度 5 — new artists
        val lastWeekArtists = lastWeek.map { it.song.artist }.toSet()
        val newArtists = thisWeek.map { it.song.artist }.toSet()
            .filter { it !in lastWeekArtists }.toList()

        // 维度 6 — hourly
        val hourly = IntArray(24)
        thisWeek.forEach {
            if (it.playedAt > 0L) {
                val h = Calendar.getInstance().apply { timeInMillis = it.playedAt }
                    .get(Calendar.HOUR_OF_DAY)
                hourly[h]++
            }
        }

        // 维度 7 — keyword (Gemma 优先, 失败降级模板)
        val keyword = try {
            GemmaPortraitClient.summarizeWeek(topGenres, topArtists, hourly)
        } catch (_: Exception) {
            templateKeyword(topGenres, hourly)
        }

        // 维度 8 — delta
        val delta = if (lastWeek.isNotEmpty()) {
            val pct = ((totalPlays - lastWeek.size) * 100 / lastWeek.size.coerceAtLeast(1))
            WeeklyDelta(pct, newArtists.size)
        } else null

        WeeklyReport(weekStart, weekEnd, totalPlays, totalDuration,
            topSongs, topArtists, topGenres, topLanguages,
            newArtists, hourly, keyword, delta, System.currentTimeMillis())
            .also { PrefsManager.cacheWeeklyReport(it) }
    }
}
```

### 12.2 关键词降级模板

```kotlin
private fun templateKeyword(topGenres: List<GenreStat>, hourly: IntArray): String {
    val genre = topGenres.firstOrNull()?.name?.let { displayGenre(it) } ?: defaultGenreLabel()
    val timeBucket = hourly.withIndex().maxByOrNull { it.value }?.index ?: 12
    val timeLabel = when (timeBucket) {
        in 0..5 -> if (isEnglish) "Late Night" else "深夜"
        in 6..8 -> if (isEnglish) "Morning" else "清晨"
        in 9..11 -> if (isEnglish) "AM" else "上午"
        in 12..17 -> if (isEnglish) "Afternoon" else "午后"
        in 18..21 -> if (isEnglish) "Evening" else "晚间"
        else -> if (isEnglish) "Late Night" else "深夜"
    }
    return "$timeLabel$genre"  // 中:"深夜民谣" 英:"Late Night Folk"
}
```

字数限制 ≤4 汉字 / ≤12 英字符,Gemma 输出超出时截断。

## 13. Gemma 文本推断 (`GemmaPortraitClient`)

复用 `Gemma4Client` 的引擎,但用纯文本 prompt(无图)。

### 13.1 全局并发协调

引入新对象 `ai/GemmaCoordinator.kt` 作为全局并发闸门,**取代** `Gemma4Client` 内部的 `analysisMutex`(它原本是 private,无法跨场景复用):

```kotlin
// ai/GemmaCoordinator.kt
object GemmaCoordinator {
    val mutex = Mutex()  // 全局唯一,Scene / Portrait / Weekly 共享

    sealed class Owner { object None: Owner(); object Scene: Owner()
        object Portrait: Owner(); object Weekly: Owner() }
    private val _currentOwner = MutableStateFlow<Owner>(Owner.None)
    val currentOwner: StateFlow<Owner> = _currentOwner

    suspend fun <T> withOwner(owner: Owner, block: suspend () -> T): T {
        mutex.withLock {
            _currentOwner.value = owner
            try { return block() } finally { _currentOwner.value = Owner.None }
        }
    }
}
```

`Gemma4Client` 重构:
- 删除内部 `private val analysisMutex = Mutex()`
- `analyzeScene`、`initModel`、`releaseSafely` 改为 `GemmaCoordinator.withOwner(Scene) { ... }` 包裹
- `releaseIfIdle()` 改成 `if (!GemmaCoordinator.mutex.tryLock()) return false` 同样语义

### 13.2 Portrait / Weekly 用法

```kotlin
object GemmaPortraitClient {
    private val client by lazy { Gemma4Client() }

    suspend fun inferGenre(artist: String): String =
        GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Portrait) {
            ensureInitialized()
            client.generateText("...prompt...")  // 新增 generateText 纯文本接口
        }

    suspend fun summarizeWeek(...): String =
        GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Weekly) { ... }

    /** 5 分钟空闲后释放,避免 GPU 占用 */
    private fun scheduleReleaseIfIdle()
}
```

`Gemma4Client` 还需新增一个轻量纯文本接口 `suspend fun generateText(prompt: String): String`,跟 `analyzeScene` 共用同一个 engine,但不带 image。

### 13.3 UI 互斥提示

通过 `GemmaCoordinator.currentOwner` 在 UI 上反映当前占用方:

- 画像 / 周报推断中(`Owner.Portrait` / `Owner.Weekly`)→ Scene 屏幕显示 "AI 推断中,场景推荐暂停"
- Scene 占用中 → 画像生成进度卡显示 "AI 模型正在场景推理,请稍候"
- 已请求 mutex 的一方排队等待,不会失败

## 14. 分享卡(`ShareCardRenderer` + `ShareCardSheet`)

### 14.1 触发与流程

`WeeklyReportScreen` 顶部 "[生成分享卡]" 按钮 → `ShareCardSheet(report)`(ModalBottomSheet)→ 内部 Composable 用 `rememberGraphicsLayer()` 渲染分享卡 → 按钮 [保存到相册] / [分享]。

### 14.2 卡片布局 (9:16, ~1080×1920 理论尺寸)

```
顶部:  MaestroAI logo + "听歌周报" + 日期
主视觉:大字关键词 ("「深夜民谣」")
核心:  N 首 · X 小时 · ↑Y%
TOP 歌曲(3 行)
TOP 歌手(3 个 chip)
TOP 流派 / 语种(2 行)
底部:  app logo + "MaestroAI · AI 音乐画像" 水印
背景:  渐变(根据关键词氛围)
```

### 14.3 渐变规则

```kotlin
fun keywordGradient(keyword: String): Brush {
    val k = keyword.lowercase()
    return Brush.linearGradient(when {
        listOf("深夜","late","night","quiet","安静").any { k.contains(it) } ->
            listOf(Color(0xFF1A1A2E), Color(0xFF16213E))
        listOf("清晨","morning","sunrise").any { k.contains(it) } ->
            listOf(Color(0xFFFFF5D4), Color(0xFFFFD86B))
        listOf("运动","workout","激动","energetic").any { k.contains(it) } ->
            listOf(Color(0xFFFF6E7F), Color(0xFFBFE9FF))
        else -> listOf(Color(0xFFA78BFA), Color(0xFF60A5FA))
    })
}
```

### 14.4 截图实现

```kotlin
@Composable
fun ShareCardSheet(report: WeeklyReport, onDismiss: () -> Unit) {
    val graphicsLayer = rememberGraphicsLayer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column {
            Box(modifier = Modifier
                .aspectRatio(9f/16f)
                .drawWithContent {
                    graphicsLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(graphicsLayer)
                }
            ) {
                ShareCardContent(report)  // 静态布局
            }
            Row {
                OutlinedButton(onClick = {
                    scope.launch {
                        val uri = ShareCardRenderer.renderToPng(context, graphicsLayer)
                        ShareCardRenderer.saveToGallery(context, uri)
                    }
                }) { Text(S.saveToGallery) }
                Button(onClick = {
                    scope.launch {
                        val uri = ShareCardRenderer.renderToPng(context, graphicsLayer)
                        ShareCardRenderer.launchShare(context, uri)
                    }
                }) { Text(S.shareWeeklyReport) }
            }
        }
    }
}
```

### 14.5 保存到相册

```kotlin
suspend fun saveToGallery(context: Context, src: Uri) {
    if (Build.VERSION.SDK_INT >= 29) {
        // MediaStore RELATIVE_PATH = "Pictures/MaestroAI"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "MaestroAI_Weekly_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MaestroAI")
        }
        val out = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        out?.let {
            context.contentResolver.openOutputStream(it)?.use { os ->
                context.contentResolver.openInputStream(src)?.use { ins -> ins.copyTo(os) }
            }
        }
    } else {
        // Android 9- 需 WRITE_EXTERNAL_STORAGE,失败则降级 Toast
    }
}
```

### 14.6 FileProvider

`AndroidManifest.xml`:

```xml
<provider
    android:name="androidx.core.content.FileProvider"
    android:authorities="${applicationId}.fileprovider"
    android:exported="false"
    android:grantUriPermissions="true">
    <meta-data android:name="android.support.FILE_PROVIDER_PATHS" android:resource="@xml/file_paths"/>
</provider>
```

`res/xml/file_paths.xml`:

```xml
<paths>
    <cache-path name="share" path="share/" />
</paths>
```

## 15. i18n 新增字符串

```kotlin
// Page titles
settingsPageTitle, localMusicPageTitle, recentPlaysPageTitle, weeklyReportPageTitle

// Profile entry
historyCount(n: Int)

// Portrait
portraitTitle, portraitNotGenerated, portraitGenerate, portraitRegenerate,
portraitGenerating, portraitProgress(cur: Int, total: Int, etaSec: Int),
portraitOverview, portraitTotalSongs, portraitTotalArtists, portraitTotalDuration,
portraitLanguage, portraitGenre, portraitTopArtists, portraitGeneratedAt(ts: Long),
portraitAiPaused  // "AI 推断中,场景推荐暂停"

// For You
forYou, yourFavorite, songsInLibrary, similarPicks,
forYouNeedApiKey  // "配置 Last.fm API Key 后启用"

// Recent plays
filterAll, filterThisWeek, filterLastWeek,
relativeJustNow, relativeMinutesAgo(n), relativeHoursAgo(n), relativeDaysAgo(n),
historyEarly  // "早期记录"(playedAt=0L)

// Weekly report
weeklyReport, viewWeeklyReport, weekKeyword, weekRange(start, end),
weekTopSongs, weekTopArtists, weekTopGenres, weekTopLanguages,
weekNewArtists, weekHourly, weekDeltaUp(pct), weekDeltaDown(pct),
weekNoData,  // "这周没有听歌记录"
weekNoDataHint  // 入口卡: "本周还没有听歌记录,听几首再回来吧"
weekThis, weekLast, weekTwoAgo, weekThreeAgo

// Share card
generateShareCard, shareWeeklyReport, saveToGallery,
sharing, savedToGallery, savedToGalleryFailed,
shareCardLogoSubtitle  // "AI 音乐画像" / "AI Music Profile"
```

## 16. 测试与验证

项目暂无自动化测试,以下作为手动 QA 清单:

1. **路由**:点击 Profile 三行入口分别进入 3 个二级页;返回箭头能回到 Profile 一级页;底部 nav 在二级页隐藏。
2. **设置页**:语言切换、Gemma 路径配置、Last.fm key 设置、所有文件访问授权,行为与重构前一致。
3. **数据迁移**:升级安装后,旧 `play_history` 自动迁移到 `play_history_v2`;迁移条目 `playedAt = 0L`,在"播放历史"显示为"早期记录",不参与周报。
4. **画像生成**:扫描 → 生成,进度卡更新,ETA 估算合理;断网时 Last.fm 失败 → Gemma 兜底 → unknown;无 Gemma 模型时 → unknown 但不崩溃;artist_tag_cache 命中后再次生成只跑新增歌手。
5. **推荐"为你"**:画像存在 + API key → "为你"区块出现;无 API key → 提示卡;点击歌单进入歌曲列表(走 `getForYouPlaylistSongs`)。
6. **播放历史**:播放歌曲后 `playedAt` 写入;`MAX_HISTORY=5000` 截断生效。
7. **周报**:本周空 → 入口卡显示"听几首再回来";有数据 → 关键词卡 / Top 列表 / 时段图正常;切换上周/上上周;Gemma 失败 → 模板关键词 ("深夜流行")。
8. **分享卡**:生成 PNG → 保存到 `Pictures/MaestroAI/`(Android 10+);点 [分享] → 系统 chooser;水印含 logo + "MaestroAI"。
9. **并发**:画像生成中切到 Discover/Scene → Scene 进入等待或显示"AI 推断中"提示。
10. **i18n**:中文/英文切换后所有新增文本本地化正确。

## 17. 已知风险与权衡

- **首次画像耗时长**:大曲库(几百歌手)首次可能 2-5 分钟。已通过进度 + ETA + 后台运行缓解。如用户在生成中切走应用,跑到的进度持久化,下次回来可继续。
- **Gemma 占用 GPU**:画像生成或周报关键词期间,Scene Rec 暂停。通过 mutex 协调 + UI 提示。考虑画像生成完成后立即 `releaseSafely()`。
- **Last.fm 限流**:5/秒已是保守值,大曲库可能仍触发临时拒绝。失败的歌手降级到 Gemma,不会阻塞流程。
- **流派准确度**:Last.fm tag 由社区贡献,有些 artist 第一个 tag 可能是地域/语种(如 `british`、`female vocalists`),会污染流派统计。一期不做语义清洗,可在二期增加 stop-tag 黑名单(`pop` `rock` 等核心标签优先,过滤掉无意义 tag)。
- **分享卡尺寸**:用 `aspectRatio(9f/16f)` 让卡片宽度跟随 BottomSheet,实际像素由设备决定,不强制 1080×1920。在低分辨率设备上可能不够清晰,二期可改为离屏 `ImageBitmap(width=1080, height=1920)` 强制渲染。

## 18. 实现顺序建议

后续 implementation plan 应按依赖切片:

1. **数据层**:`PrefsManager` 迁移 + 新模型 + `MusicPlayerManager.play()` 改写
2. **路由层**:`MainScreen.kt` 新增路由 + Profile 一级页瘦身 + Settings 页搬迁
3. **本地音乐画像**:`MusicPortraitGenerator` + `LocalMusicScreen` + `PortraitDashboard`
4. **推荐"为你"**:`MusicRepository` 扩展 + `RecommendScreen` 区块
5. **最近播放与周报**:`RecentPlaysScreen` + `WeeklyReportGenerator` + `WeeklyReportScreen`
6. **分享卡**:`ShareCardRenderer` + `ShareCardSheet` + FileProvider 配置
7. **i18n + QA**:补全所有 i18n 字符串,过手动 QA 清单
