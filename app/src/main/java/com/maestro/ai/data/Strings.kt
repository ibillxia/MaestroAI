package com.maestro.ai.data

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

    // ─── DJ Mode ───
    val djQueue get() = if (isEn) "DJ Queue" else "DJ 队列"
    val startDj get() = if (isEn) "Start DJ" else "开始 DJ"
    val stopDj get() = if (isEn) "Stop DJ" else "停止 DJ"
    val addSongs get() = if (isEn) "Add Songs" else "添加歌曲"
    val djIdle get() = if (isEn) "Add songs and start the DJ!" else "添加歌曲后开始 DJ 模式！"
    val djPlaying get() = if (isEn) "Now Playing" else "正在播放"
    val djTalking get() = if (isEn) "DJ is talking..." else "DJ 口播中..."
    val djEmpty get() = if (isEn) "Queue is empty. Search and add songs to get started!" else "队列为空，搜索并添加歌曲来开始！"
    val searchSongs get() = if (isEn) "Search songs..." else "搜索歌曲..."
    val add get() = if (isEn) "Add" else "添加"
    val back get() = if (isEn) "Back" else "返回"

    // ─── Local Music ───
    val localMusic get() = if (isEn) "Local Music" else "本地音乐"
    val scanLocalMusic get() = if (isEn) "Scan" else "扫描"
    val scanning get() = if (isEn) "Scanning..." else "扫描中..."
    val localSongCount get() = if (isEn) "songs" else "首歌曲"
    val lastScanTime get() = if (isEn) "Last scanned" else "上次扫描"
    val neverScanned get() = if (isEn) "Not scanned yet. Tap Scan to import local music." else "尚未扫描，点击扫描导入本地音乐"
    val grantAudioPermission get() = if (isEn) "Grant audio permission to scan local music" else "授予音频权限以扫描本地音乐"
}
