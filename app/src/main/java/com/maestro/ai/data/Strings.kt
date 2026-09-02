package com.maestro.ai.data

import com.maestro.ai.data.model.Song

/**
 * Simple i18n helper. Returns Chinese or English strings based on PrefsManager.language.
 * Usage: S.recommendTitle, S.discoverTitle, etc.
 */
object S {
    private val isEn get() = PrefsManager.isEnglish

    // ─── Bottom tabs ───
    val tabRecommend get() = if (isEn) "Recommend" else "推荐"
    val tabDiscover get() = if (isEn) "Discover" else "发现"
    val tabProfile get() = if (isEn) "Profile" else "我的"

    // ─── Recommend ───
    val recommendTitle get() = if (isEn) "Recommend" else "推荐"
    val recommendPlaylists get() = if (isEn) "Playlists" else "推荐歌单"
    val recommendNewSongs get() = if (isEn) "New Songs" else "推荐新歌"
    val loadFailed get() = if (isEn) "Load failed" else "加载失败"
    val retry get() = if (isEn) "Retry" else "重试"

    // ─── Discover ───
    val discoverTitle get() = if (isEn) "Discover" else "发现"
    val needPermissions get() = if (isEn) "Permissions Required" else "需要权限"
    val grantCamera get() = if (isEn) "Grant camera permission" else "授予摄像头权限"
    val grantMic get() = if (isEn) "Grant microphone permission" else "授予麦克风权限"
    val grantLocation get() = if (isEn) "Grant location (for city & weather)" else "授予位置权限 (获取城市和天气)"
    val aiSceneAnalysis get() = if (isEn) "AI Scene Analysis" else "AI 场景分析"
    val sceneAnalysisDesc get() = if (isEn) "Sense your surroundings via camera, mic, and location to recommend music" else "通过摄像头、麦克风和位置感知环境，推荐匹配歌曲"
    val startAnalysis get() = if (isEn) "Start" else "开始分析"
    val stop get() = if (isEn) "Stop" else "停止"
    val manual get() = if (isEn) "Manual" else "手动"
    val analyzing get() = if (isEn) "Analyzing" else "分析中"
    val tapToStart get() = if (isEn) "Tap to start scene analysis" else "点击开始分析场景"
    val modelLoading get() = if (isEn) "Loading AI model..." else "正在加载 AI 模型..."
    val modelReady get() = if (isEn) "Model ready, analyzing scene..." else "模型就绪，正在分析场景..."
    val analysisStopped get() = if (isEn) "Analysis stopped" else "分析已停止"
    val noModelHint get() = if (isEn) "No Gemma 4 model found. Configure in Profile → Gemma 4 Model Settings, or use manual input" else "未检测到 Gemma 4 模型，请在「我的」→「Gemma 4 模型设置」中配置，或使用手动输入"
    val manualScene get() = if (isEn) "Describe Scene Manually" else "手动描述场景"
    val manualSceneHint get() = if (isEn) "e.g.: café jazz, running energetic, late night quiet" else "输入当前场景或心情，如: 咖啡馆 轻音乐、跑步 节奏感、深夜 安静"
    val manualPlaceholder get() = if (isEn) "Describe your scene or mood..." else "描述你的场景或心情..."
    val searchRecommend get() = if (isEn) "Search" else "搜索推荐"
    val searching get() = if (isEn) "Searching..." else "正在搜索..."
    val sceneRecognition get() = if (isEn) "Scene Recognition" else "场景识别"
    val sceneRecommendedSongs get() = if (isEn) "Scene-based Recommendations" else "场景推荐歌曲"
    fun foundSongs(n: Int) = if (isEn) "Found $n recommended songs" else "找到 ${n} 首推荐歌曲"
    val recognizingLive get() = if (isEn) "Recognizing scene…" else "正在识别场景…"
    val moodChip get() = if (isEn) "Mood" else "氛围"
    fun analysisElapsed(sec: Float) = if (isEn) "%.1fs".format(sec) else "耗时 %.1f 秒".format(sec)
    fun sceneUpdatedAgo(time: String) = if (isEn) "Updated $time" else "更新于 $time"

    // ─── Profile ───
    val profileTitle get() = if (isEn) "Profile" else "我的"
    val settings get() = if (isEn) "Settings" else "设置"
    val recentPlays get() = if (isEn) "Recent Plays" else "最近播放"
    val noHistory get() = if (isEn) "No play history yet" else "还没有播放记录"
    val language get() = if (isEn) "Language" else "语言"
    val modelSettings get() = if (isEn) "Gemma 4 Model Settings" else "Gemma 4 模型设置"
    val modelReady2 get() = if (isEn) "Model ready" else "模型已就绪"
    val modelNotFound get() = if (isEn) "Model not found" else "未检测到模型"
    val musicSource get() = if (isEn) "Music Data Source" else "音乐数据源"
    val browse get() = if (isEn) "Browse" else "浏览"
    val detectModel get() = if (isEn) "Detect" else "检测模型"
    val clear get() = if (isEn) "Clear" else "清除"
    val save get() = if (isEn) "Save" else "保存"
    val allFileAccessNeeded get() = if (isEn) "\"All Files Access\" permission required" else "需要「所有文件访问」权限"
    val allFileAccessDesc get() = if (isEn) "LiteRT-LM engine needs direct access to model files on external storage. Tap to authorize" else "LiteRT-LM 引擎需要直接读取外部存储的模型文件，点击授权"

    // ─── Gemma inference backend ───
    val backendTitle get() = if (isEn) "Inference backend" else "推理后端"
    val backendAuto get() = if (isEn) "Auto" else "自动"
    val backendGpu get() = if (isEn) "GPU only" else "仅 GPU"
    val backendCpu get() = if (isEn) "CPU only" else "仅 CPU"
    val backendAutoDesc get() = if (isEn) "Try GPU, fall back to CPU automatically" else "优先 GPU，失败自动改用 CPU"
    val backendGpuDesc get() = if (isEn) "GPU only — fastest when supported" else "仅 GPU — 支持时最快"
    val backendCpuDesc get() = if (isEn) "CPU only — slow, but works everywhere" else "仅 CPU — 很慢，但兼容性最好"
    val backendGpuBroken get() = if (isEn) "GPU unavailable on this device (no OpenCL) — using CPU" else "本机 GPU 不可用（缺少 OpenCL），已自动改用 CPU"
    val backendRedetect get() = if (isEn) "Re-detect GPU" else "重新检测 GPU"
    val backendHint get() = if (isEn) "Takes effect the next time the model is loaded." else "下次加载模型时生效。"

    // ─── Player ───
    val nowPlaying get() = if (isEn) "Now Playing" else "正在播放"

    // ─── Discover list ───
    val sceneRec get() = if (isEn) "Scene Rec" else "场景推歌"
    val sceneRecDesc get() = if (isEn) "Camera + mic sense your surroundings to recommend music" else "摄像头+麦克风感知环境，AI 分析场景推荐歌曲"
    val promptedRec get() = if (isEn) "Prompted Rec" else "对话推歌"
    val promptedRecDesc get() = if (isEn) "Tell AI what you want to hear via text or voice" else "告诉 AI 你想听什么，支持文字和语音输入"
    val aiRadioDj get() = if (isEn) "AI Radio DJ" else "AI Radio DJ"
    val aiRadioDjDesc get() = if (isEn) "AI DJ hosts your playlist with commentary between songs" else "AI DJ 为你串联歌曲，歌曲间插入个性化口播"

    // ─── Prompted Rec (chat) ───
    val chatPlaceholder get() = if (isEn) "Tell me what you want to hear..." else "告诉我你想听什么..."
    val chatWelcome get() = if (isEn) "Hi! Tell me what kind of music you're in the mood for, and I'll find the perfect tracks for you." else "你好！告诉我你想听什么类型的音乐，我来帮你找到完美的歌曲。"
    val voiceInput get() = if (isEn) "Voice" else "语音"
    val clearChat get() = if (isEn) "Clear chat" else "清空对话"
    val listening get() = if (isEn) "Listening..." else "聆听中..."
    val voiceUnavailable get() = if (isEn)
        "Speech recognition unavailable — no recognition service installed or enabled"
    else "无法使用语音识别，系统未安装或未启用语音识别服务"
    fun voiceError(code: Int) = if (isEn)
        "Speech recognition failed (code=$code)"
    else "语音识别失败 (code=$code)"

    // ─── DJ Mode ───
    val djQueue get() = if (isEn) "DJ Queue" else "DJ 队列"
    val startDj get() = if (isEn) "Start" else "开始"
    val stopDj get() = if (isEn) "Stop" else "停止"
    val addSongs get() = if (isEn) "Add" else "添加"
    val djIdle get() = if (isEn) "Add songs and start the DJ!" else "添加歌曲后开始 DJ 模式！"
    val djPlaying get() = if (isEn) "Now Playing" else "正在播放"
    val djTalking get() = if (isEn) "DJ is talking..." else "DJ 口播中..."
    val djEmpty get() = if (isEn) "Queue is empty. Search and add songs to get started!" else "队列为空，搜索并添加歌曲来开始！"
    val searchSongs get() = if (isEn) "Search songs..." else "搜索歌曲..."
    val add get() = if (isEn) "Add" else "添加"
    val back get() = if (isEn) "Back" else "返回"

    // ─── DJ pipeline stages (progress tips + debug panel) ───
    val stepModel get() = if (isEn) "AI model" else "AI 模型"
    val stepFacts get() = if (isEn) "Song facts" else "歌曲资料"
    val stepScript get() = if (isEn) "Script" else "口播稿"
    val stepDuck get() = if (isEn) "Audio focus" else "音频焦点"
    val stepSpeak get() = if (isEn) "Speaking" else "朗读"
    val stepPlay get() = if (isEn) "Playback" else "播放"
    val stepWaitEnd get() = if (isEn) "Waiting" else "等待结束"

    val stepModelRunning get() = if (isEn) "Loading the on-device model..." else "正在加载端侧模型…"
    val stepFactsRunning get() = if (isEn) "Looking up background for this song..." else "正在查询这首歌的背景资料…"
    val stepScriptRunning get() = if (isEn) "Writing the DJ script..." else "正在生成口播稿…"
    val stepDuckRunning get() = if (isEn) "Pausing music and grabbing audio focus..." else "正在暂停音乐并申请音频焦点…"
    val stepSpeakRunning get() = if (isEn) "DJ is on air..." else "DJ 正在口播…"
    val stepPlayRunning get() = if (isEn) "Starting playback..." else "开始播放…"
    val stepWaitEndRunning get() = if (isEn) "Waiting for the song to end..." else "等待歌曲播放结束…"

    val djPipeline get() = if (isEn) "Pipeline" else "口播流程"
    val djDebugPanel get() = if (isEn) "Debug log" else "调试日志"
    val djSources get() = if (isEn) "Fact sources" else "资料来源"
    val djScriptOrigin get() = if (isEn) "Script by" else "稿件来源"
    val djByGemma get() = if (isEn) "Gemma (on-device)" else "Gemma 端侧生成"
    val djByTemplate get() = if (isEn) "Template" else "模板兜底"
    /** Script length, so the debug panel can show whether the cap actually bit. */
    fun djScriptChars(n: Int) = if (isEn) "$n chars" else "${n}字"
    val djNoFactsHint get() = if (isEn)
        "No background found for this song — the intro will only name it. Check the network or add a Last.fm key."
    else "这首歌没有查到背景资料，口播只会报歌名。请检查网络，或配置 Last.fm API Key。"
    val djRefreshFacts get() = if (isEn) "Retry" else "重试"
    val djLastError get() = if (isEn) "Something went wrong" else "出现错误"
    val djPrefetched get() = if (isEn) "prefetched during the previous song" else "上一首播放期间已预生成"
    val djScriptFailed get() = if (isEn) "script generation failed" else "口播稿生成失败"
    fun djScriptFallback(song: Song) = if (isEn)
        "Up next, \"${song.name}\" by ${song.artist}. Enjoy!"
    else "接下来这首是${song.artist}的《${song.name}》，一起来听吧！"
    val djPlaybackStalled get() = if (isEn)
        "the song never started playing (bad preview URL or network?)"
    else "歌曲始终没能开始播放（试听链接失效或网络问题）"

    // ─── Fact-source outcomes (debug panel) ───
    val srcNoMatch get() = if (isEn) "reached, no match" else "已连通，无匹配条目"
    val srcTimeout get() = if (isEn) "timeout after" else "超时"

    // ─── Why the script came from Gemma or from the template ───
    val djReasonNoModel get() = if (isEn) "no model loaded" else "未加载模型"
    fun djReasonGemmaOk(ms: Long) = if (isEn) "generated in ${ms}ms" else "端侧生成 ${ms}ms"
    fun djReasonTimeout(ms: Long) = if (isEn) "inference timed out (${ms}ms)" else "推理超时 ${ms}ms"
    fun djReasonEmptyOutput(ms: Long) = if (isEn) "empty output (${ms}ms)" else "输出为空 ${ms}ms"

    // ─── TTS outcomes ───
    val ttsNotReady get() = if (isEn) "TTS engine never became ready" else "TTS 引擎始终未就绪"
    fun ttsLangMissing(lang: String) = if (isEn) "missing voice data for $lang" else "缺少 $lang 语音数据"
    fun ttsLangNotSupported(lang: String) = if (isEn) "voice for $lang not supported" else "不支持 $lang 语音"
    fun ttsRejected(code: Int) = if (isEn) "speak() rejected (code=$code)" else "speak() 被拒绝 (code=$code)"
    /** The engine started talking and then stopped before finishing — usually focus loss. */
    val ttsInterrupted get() = if (isEn) "speech was cut off before it finished" else "朗读中途被打断"
    fun ttsEngineError(code: Int) = if (isEn) "engine error (code=$code)" else "语音引擎错误 (code=$code)"
    fun ttsChunkFailed(index: Int, total: Int) = if (isEn)
        "part ${index + 1}/$total of the script could not be spoken"
    else "口播第 ${index + 1}/$total 段未能播出"
    val ttsTimedOut get() = if (isEn) "utterance never finished" else "朗读一直未结束"
    val ttsVolumeZero get() = if (isEn) "media volume is 0 — you will hear nothing" else "媒体音量为 0，听不到声音"
    val ttsFocusDenied get() = if (isEn) "audio focus denied" else "音频焦点申请被拒"
    fun ttsFailed(msg: String) = if (isEn) "TTS failed: $msg" else "TTS 失败：$msg"
    fun ttsInitFailed(code: Int) = if (isEn)
        "TTS engine failed to bind (code=$code) — no speech engine is installed or enabled"
    else "TTS 引擎绑定失败 (code=$code)，系统未安装或未启用语音引擎"
    fun ttsDiag(ready: Boolean, status: String, engine: String, locale: String, volume: String) =
        if (isEn) "TTS ready=$ready · init=$status · engine=$engine · voice=$locale · media vol=$volume"
        else "TTS 就绪=$ready · 初始化=$status · 引擎=$engine · 语音=$locale · 媒体音量=$volume"

    // ─── TTS self-test (debug panel) ───
    val djSpeechEngine get() = if (isEn) "Speech engine" else "语音引擎"
    val ttsSelfTest get() = if (isEn) "Test voice" else "测试朗读"
    val ttsSelfTestSample get() = if (isEn)
        "Voice check: the Maestro DJ is ready."
    else "语音测试：Maestro DJ 已就绪。"
    val ttsSelfTestFailed get() = if (isEn) "voice test failed" else "语音测试失败"
    val ttsBusy get() = if (isEn) "already speaking" else "正在朗读中"

    // ─── Debug ───
    val debugMode get() = if (isEn) "Debug mode" else "调试模式"
    val debugModeDesc get() = if (isEn) "Show pipeline timings, fact sources and errors in AI DJ" else "在 AI DJ 中展示流程耗时、资料来源与错误信息"
    val debugModeHint get() = if (isEn)
        "AI DJ, Gemma4Client, SongInfoEnricher and TtsHelper also log to logcat"
    else "AI DJ · Gemma4Client · SongInfoEnricher · TtsHelper 的日志会同时输出到 logcat"
    val djResetLog get() = if (isEn) "Clear log" else "清空日志"

    // ─── Song background sources ───
    val wikiMirror get() = if (isEn) "Wikipedia mirror" else "维基百科镜像"
    val wikiMirrorDesc get() = if (isEn)
        "Wikipedia is unreachable on some networks — set a reachable mirror here"
    else "官方域名在部分网络下无法访问，可在此填写可达的镜像地址"
    val wikiMirrorHint get() = if (isEn)
        "Leave blank to use zh/en.wikipedia.org. The DJ also draws on NetEase artist bios and the model's own knowledge."
    else "留空则使用 zh/en.wikipedia.org。DJ 同时会参考网易云歌手简介与模型自身知识。"
    val wikiMirrorPlaceholder get() = if (isEn) "https://your-mirror.example" else "https://镜像域名"
    val wikiMirrorSaved get() = if (isEn) "Saved — takes effect on the next lookup" else "已保存，下次查询时生效"

    // ─── Local Music ───
    val localMusic get() = if (isEn) "Local Music" else "本地音乐"
    val scanLocalMusic get() = if (isEn) "Scan" else "扫描"
    val scanning get() = if (isEn) "Scanning..." else "扫描中..."
    val localSongCount get() = if (isEn) "songs" else "首歌曲"
    val lastScanTime get() = if (isEn) "Last scanned" else "上次扫描"
    val neverScanned get() = if (isEn) "Not scanned yet. Tap Scan to import local music." else "尚未扫描，点击扫描导入本地音乐"
    val grantAudioPermission get() = if (isEn) "Grant audio permission to scan local music" else "授予音频权限以扫描本地音乐"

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
}
