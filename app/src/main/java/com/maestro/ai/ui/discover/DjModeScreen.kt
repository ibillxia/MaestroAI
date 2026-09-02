package com.maestro.ai.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.maestro.ai.ai.DjBrain
import com.maestro.ai.ai.DjLogLevel
import com.maestro.ai.ai.DjLogLine
import com.maestro.ai.ai.DjScript
import com.maestro.ai.ai.DjScriptOrigin
import com.maestro.ai.ai.DjStep
import com.maestro.ai.ai.DjStepState
import com.maestro.ai.ai.DjStepStatus
import com.maestro.ai.ai.DjTrace
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.SongInfoEnricher
import com.maestro.ai.ai.TtsHelper
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.theme.MaestroShapes
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.Locale

private enum class DjState { IDLE, PLAYING_SONG, DJ_TALKING }

/** Max wait for web-sourced song facts before the DJ speaks without them (ms). */
private const val SONG_INFO_BUDGET_MS = 5_000L

private val LOG_TIME_FMT = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DjModeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val djBrain = remember { DjBrain() }
    val ttsHelper = remember { TtsHelper(context) }
    val repository = remember { MusicRepository() }
    val gemmaClient = remember { Gemma4Client() }
    val trace = remember { DjTrace() }

    // Read per composition: the user toggles this in Settings, which sits behind a
    // different tab, so re-entering this screen always picks up the new value.
    val debugOn = PrefsManager.debugMode

    val steps by trace.steps.collectAsState()
    val logLines by trace.log.collectAsState()

    // Load DJ queue: persisted > current playlist > empty
    var djQueue by remember {
        val saved = PrefsManager.loadDjQueue()
        val fallback = if (saved.isNotEmpty()) saved else MusicPlayerManager.state.value.playlist
        mutableStateOf(fallback)
    }
    var isDjActive by remember { mutableStateOf(false) }
    var djState by remember { mutableStateOf(DjState.IDLE) }
    var currentDjScript by remember { mutableStateOf("") }
    var djJob by remember { mutableStateOf<Job?>(null) }
    var currentQueueIndex by remember { mutableIntStateOf(0) }

    // Pre-generated transition script for an upcoming queue entry (index, songId, script)
    var pendingScript by remember { mutableStateOf<Triple<Int, Long, DjScript>?>(null) }
    var scriptPrefetchJob by remember { mutableStateOf<Job?>(null) }

    // Latest facts / script, rendered by the debug panel
    var lastInfo by remember { mutableStateOf<SongInfoEnricher.SongInfo?>(null) }
    var lastScript by remember { mutableStateOf<DjScript?>(null) }
    var ttsDiag by remember { mutableStateOf(ttsHelper.diagnostics()) }

    // Keep the TTS snapshot live while the debug panel is open, so a binding failure
    // (or a rebound engine) shows up without waiting for the next utterance.
    LaunchedEffect(debugOn) {
        while (debugOn) {
            ttsDiag = ttsHelper.diagnostics()
            delay(1000)
        }
    }

    // Search
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<Song>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }

    /** Speak a fixed line so the listener can tell "no voice" from "no script". */
    fun testTts() {
        scope.launch {
            MusicPlayerManager.pause()
            val result = ttsHelper.speakAndWait(S.ttsSelfTestSample)
            ttsDiag = result.diag ?: ttsHelper.diagnostics()
            if (result.spoken) {
                trace.note(DjLogLevel.INFO, "TTS self-test ok ${result.elapsedMs}ms")
            } else {
                trace.fail(DjStep.SPEAK, "${S.ttsSelfTestFailed}：${result.reason}")
            }
            result.warnings.forEach { trace.note(DjLogLevel.WARN, it) }
        }
    }

    fun refreshFacts(song: Song) {
        scope.launch {
            SongInfoEnricher.invalidate(song)
            trace.running(DjStep.FACTS, S.stepFactsRunning)
            val info = withTimeoutOrNull(SONG_INFO_BUDGET_MS) { SongInfoEnricher.getInfo(song) }
            lastInfo = info
            if (info == null) trace.fail(DjStep.FACTS, "${S.srcTimeout} ${SONG_INFO_BUDGET_MS}ms")
            else if (!info.hasStory) trace.warn(DjStep.FACTS, S.djNoFactsHint)
            else trace.success(DjStep.FACTS, S.stepFacts)
        }
    }

    /**
     * Generate the script for [index] ahead of time, in the background.
     *
     * Generation is the slowest stage by far — tens of seconds on a CPU backend —
     * and the first song is the only one the listener ever waits on, since later
     * ones are generated while the previous song is still playing. Starting it as
     * soon as the model is up (rather than on the Start tap) hides that cost.
     */
    fun prefetchScript(index: Int, prev: Song?) {
        val target = djQueue.getOrNull(index) ?: return
        scriptPrefetchJob?.cancel()
        scriptPrefetchJob = scope.launch {
            val info = SongInfoEnricher.getInfo(target)
            val script = if (prev == null) {
                djBrain.generateIntro(target, info, gemmaClient.takeIf { it.isInitialized })
            } else {
                djBrain.generateScript(prev, target, info, gemmaClient.takeIf { it.isInitialized })
            }
            coroutineContext.ensureActive()
            pendingScript = Triple(index, target.id, script)
            // Warm facts one song further ahead too
            djQueue.getOrNull(index + 1)?.let { SongInfoEnricher.prefetch(it) }
        }
    }

    // Initialize Gemma model for DJ commentary
    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            val customDir = PrefsManager.modelDir.takeIf { it.isNotBlank() }
            val hasE2B = Gemma4Client.isModelAvailable(false, context, customDir)
            val hasE4B = Gemma4Client.isModelAvailable(true, context, customDir)
            if (!hasE2B && !hasE4B) {
                trace.skip(DjStep.MODEL, S.noModelHint)
                return@launch
            }
            trace.track(DjStep.MODEL, S.stepModelRunning) {
                // E4B only when E2B is absent — it is ~1GB heavier and much slower.
                gemmaClient.initModel(context, useFull = !hasE2B, customDir, PrefsManager.isEnglish)
            }?.let {
                trace.note(DjLogLevel.INFO, "model ready: ${gemmaClient.currentModeName}")
                // Warm the opening script while the listener is still setting up.
                if (!isDjActive && djQueue.isNotEmpty()) prefetchScript(0, null)
            }
        }

        // Bind the speech engine as soon as the screen opens. The bind is the one
        // stage nothing else can hide behind: unlike script generation it cannot be
        // pre-computed, and doing it at Start time puts a second of silence between
        // the music stopping and the DJ starting to talk.
        launch {
            val problem = ttsHelper.prewarm()
            ttsDiag = ttsHelper.diagnostics()
            if (problem != null) trace.note(DjLogLevel.ERROR, "TTS: $problem")
            else trace.note(DjLogLevel.INFO, "TTS ready: ${ttsHelper.diagnostics()}")
        }
    }

    // Persist queue changes
    LaunchedEffect(djQueue) {
        PrefsManager.saveDjQueue(djQueue)
    }

    // Warm the song-info cache so early DJ intros already have facts to draw from
    LaunchedEffect(Unit) {
        djQueue.take(3).forEach { SongInfoEnricher.prefetch(it) }
    }

    DisposableEffect(Unit) {
        onDispose {
            djJob?.cancel()
            scriptPrefetchJob?.cancel()
            ttsHelper.stop()
            ttsHelper.release()
            MusicPlayerManager.setAutoAdvanceEnabled(true)
            gemmaClient.releaseIfIdle()
        }
    }

    fun startDj() {
        if (djQueue.isEmpty()) return
        isDjActive = true
        currentQueueIndex = 0
        trace.reset()
        trace.clearLog()
        // The DJ drives the queue itself — the player must stop at the end of a song
        // instead of auto-advancing, otherwise the wait loop below never sees a song
        // end and the DJ never gets to introduce the next track.
        MusicPlayerManager.setAutoAdvanceEnabled(false)

        djJob = scope.launch {
            // Bind the speech engine before the first intro rather than during it:
            // a cold bind costs a second or two, and inline it lands as dead air
            // between the music stopping and the DJ starting to talk.
            trace.note(DjLogLevel.INFO, "TTS before warm-up: ${ttsHelper.diagnostics()}")
            ttsHelper.prewarm()?.let { trace.note(DjLogLevel.ERROR, "TTS: $it") }
            ttsDiag = ttsHelper.diagnostics()
            trace.note(DjLogLevel.INFO, "TTS after warm-up: $ttsDiag")

            while (isActive && isDjActive && currentQueueIndex < djQueue.size) {
                val currentSong = djQueue[currentQueueIndex]
                trace.beginSong("${currentQueueIndex + 1}. ${currentSong.artist} · ${currentSong.name}")

                // DJ introduces the song BEFORE playing it
                djState = DjState.DJ_TALKING
                val prevSong = if (currentQueueIndex > 0) djQueue[currentQueueIndex - 1] else null

                // Reuse the transition script pre-generated during the previous playback
                val ready = pendingScript
                    ?.takeIf { (idx, songId, _) -> idx == currentQueueIndex && songId == currentSong.id }
                    ?.third
                if (ready == null) scriptPrefetchJob?.cancel()
                pendingScript = null

                val script: DjScript = if (ready != null) {
                    // FACTS and SCRIPT already ran while the previous song was playing.
                    trace.success(DjStep.FACTS, S.djPrefetched)
                    trace.success(DjStep.SCRIPT, S.djPrefetched)
                    ready
                } else {
                    val fetched = trace.track(DjStep.FACTS, S.stepFactsRunning) {
                        withTimeoutOrNull(SONG_INFO_BUDGET_MS) { SongInfoEnricher.getInfo(currentSong) }
                    }
                    val info = fetched ?: SongInfoEnricher.SongInfo()
                    lastInfo = info
                    when {
                        fetched == null -> trace.fail(DjStep.FACTS, "${S.srcTimeout} ${SONG_INFO_BUDGET_MS}ms")
                        !info.hasStory -> trace.warn(DjStep.FACTS, S.djNoFactsHint)
                    }

                    trace.track(DjStep.SCRIPT, S.stepScriptRunning) {
                        if (currentQueueIndex == 0) {
                            djBrain.generateIntro(currentSong, info, gemmaClient.takeIf { it.isInitialized })
                        } else {
                            djBrain.generateScript(prevSong, currentSong, info, gemmaClient.takeIf { it.isInitialized })
                        }
                    } ?: DjScript(
                        text = S.djScriptFallback(currentSong),
                        origin = DjScriptOrigin.TEMPLATE,
                        detail = S.djScriptFailed
                    )
                }
                lastScript = script
                trace.note(DjLogLevel.INFO, "script: ${script.origin} — ${script.detail}")

                // Silence whatever is playing first: TTS shares the music stream, so an
                // already-playing track would bury the DJ's voice even with ducking.
                trace.track(DjStep.DUCK, S.stepDuckRunning) { MusicPlayerManager.pause() }

                currentDjScript = script.text
                val spoken = trace.track(DjStep.SPEAK, S.stepSpeakRunning) {
                    ttsHelper.speakAndWait(script.text)
                }
                when {
                    spoken == null -> trace.fail(DjStep.SPEAK, S.ttsFailed("exception"))
                    !spoken.spoken -> trace.fail(DjStep.SPEAK, spoken.reason ?: S.ttsFailed("unknown"))
                    else -> {
                        spoken.warnings.forEach { trace.note(DjLogLevel.WARN, it) }
                        trace.note(DjLogLevel.INFO, "TTS ok ${spoken.elapsedMs}ms")
                    }
                }
                spoken?.diag?.let { ttsDiag = it }

                if (!isDjActive || !isActive) break

                // Play the song after DJ intro
                djState = DjState.PLAYING_SONG
                currentDjScript = ""
                trace.track(DjStep.PLAY, S.stepPlayRunning) { MusicPlayerManager.play(currentSong, djQueue) }
                val endedMarker = MusicPlayerManager.state.value.songEndedAt

                // Pre-generate the next script while this song plays, so the DJ can
                // talk the moment it ends instead of after another inference.
                prefetchScript(currentQueueIndex + 1, currentSong)

                // Wait for song to finish (poll every 300ms)
                trace.running(DjStep.WAIT_END, S.stepWaitEndRunning)
                var stalled = false
                while (isActive && isDjActive) {
                    delay(300)
                    val ps = MusicPlayerManager.state.value
                    // Primary signal: the player reported STATE_ENDED for this song
                    if (ps.songEndedAt != endedMarker) break
                    // Fallbacks in case the end callback is missed
                    if (!ps.isPlaying && ps.position > 0 && ps.duration > 0 &&
                        ps.position >= ps.duration - 500) break
                    if (!ps.isPlaying && ps.position == 0L && !ps.isLoading) {
                        delay(2000) // Wait for playback to start
                        if (!MusicPlayerManager.state.value.isPlaying) { stalled = true; break }
                    }
                }
                if (stalled) trace.fail(DjStep.WAIT_END, S.djPlaybackStalled)
                else trace.success(DjStep.WAIT_END)

                if (!isDjActive || !isActive) break

                currentQueueIndex++
            }

            isDjActive = false
            djState = DjState.IDLE
            currentDjScript = ""
        }
    }

    fun stopDj() {
        isDjActive = false
        djJob?.cancel()
        djJob = null
        scriptPrefetchJob?.cancel()
        scriptPrefetchJob = null
        pendingScript = null
        ttsHelper.stop()
        MusicPlayerManager.pause()
        MusicPlayerManager.setAutoAdvanceEnabled(true)
        djState = DjState.IDLE
        currentDjScript = ""
    }

    fun searchSongs(query: String) {
        if (query.isBlank()) return
        isSearching = true
        scope.launch {
            searchResults = try { repository.searchSongs(query, 10) } catch (_: Exception) { emptyList() }
            isSearching = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.aiRadioDj, fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = { stopDj(); onBack() }) {
                    Icon(Icons.Filled.ArrowBack, S.back) } }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 100.dp)
        ) {
            // DJ Status card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = when (djState) {
                            DjState.DJ_TALKING -> MaterialTheme.colorScheme.primaryContainer
                            DjState.PLAYING_SONG -> MaterialTheme.colorScheme.secondaryContainer
                            DjState.IDLE -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                when (djState) {
                                    DjState.DJ_TALKING -> Icons.Filled.RecordVoiceOver
                                    DjState.PLAYING_SONG -> Icons.Filled.MusicNote
                                    DjState.IDLE -> Icons.Filled.Radio
                                }, null, modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                when (djState) {
                                    DjState.DJ_TALKING -> S.djTalking
                                    DjState.PLAYING_SONG -> S.djPlaying
                                    DjState.IDLE -> S.djIdle
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (djState == DjState.DJ_TALKING && currentDjScript.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text(currentDjScript, fontSize = 13.sp, lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
                        }
                        if (djState == DjState.PLAYING_SONG && currentQueueIndex < djQueue.size) {
                            Spacer(Modifier.height(8.dp))
                            val song = djQueue[currentQueueIndex]
                            Text("${song.artist} - ${song.name}", fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                        }
                    }
                }
            }

            // Pipeline progress
            if (isDjActive || steps.any { it.status != DjStepStatus.PENDING }) {
                item { DjProgressCard(steps = steps, trace = trace) }
            }

            // Errors — always visible, this is the whole point of the trace
            val failures = steps.filter { it.status == DjStepStatus.FAILED }
            if (failures.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(S.djLastError, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error)
                            }
                            failures.forEach { f ->
                                Spacer(Modifier.height(4.dp))
                                Text("${stepLabel(f.step)}：${f.error ?: ""}", fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }
            }

            // Debug panel
            if (debugOn) {
                item {
                    DjDebugCard(
                        steps = steps,
                        logLines = logLines,
                        info = lastInfo,
                        script = lastScript,
                        currentSong = djQueue.getOrNull(currentQueueIndex),
                        ttsDiag = ttsDiag,
                        onRefreshFacts = { it?.let { song -> refreshFacts(song) } },
                        onTestTts = { testTts() },
                        onClearLog = { trace.clearLog() }
                    )
                }
            }

            // Controls
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isDjActive) {
                        Button(onClick = { startDj() }, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50), enabled = djQueue.isNotEmpty()) {
                            Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(S.startDj, maxLines = 1)
                        }
                    } else {
                        OutlinedButton(onClick = { stopDj() }, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50)) {
                            Icon(Icons.Filled.Stop, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(S.stopDj, maxLines = 1)
                        }
                    }
                    OutlinedButton(onClick = { showSearch = !showSearch },
                        shape = RoundedCornerShape(50)) {
                        Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(S.addSongs, fontSize = 13.sp, maxLines = 1)
                    }
                    if (djQueue.isNotEmpty() && !isDjActive) {
                        OutlinedButton(onClick = {
                            pendingScript = null
                            djQueue = emptyList()
                        },
                            shape = RoundedCornerShape(50)) {
                            Icon(Icons.Filled.DeleteSweep, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(S.clear, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }

            // Search panel
            if (showSearch) {
                item {
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = searchQuery, onValueChange = { searchQuery = it },
                                    modifier = Modifier.weight(1f),
                                    placeholder = { Text(S.searchSongs, fontSize = 13.sp) },
                                    singleLine = true, shape = MaterialTheme.shapes.medium,
                                    textStyle = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.width(8.dp))
                                FilledIconButton(onClick = { searchSongs(searchQuery) },
                                    enabled = searchQuery.isNotBlank() && !isSearching) {
                                    if (isSearching) CircularProgressIndicator(Modifier.size(18.dp),
                                        strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    else Icon(Icons.Filled.Search, "Search", Modifier.size(20.dp))
                                }
                            }
                            searchResults.forEach { song ->
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    if (song.coverUrl.isNotBlank()) {
                                        AsyncImage(model = song.coverUrl, contentDescription = null,
                                            modifier = Modifier.size(36.dp).clip(MaestroShapes.thumbnail),
                                            contentScale = ContentScale.Crop)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(song.name, fontSize = 13.sp, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                        Text(song.artist, fontSize = 11.sp, maxLines = 1,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TextButton(onClick = {
                                        if (djQueue.none { it.id == song.id }) {
                                            djQueue = djQueue + song
                                            // Start collecting background facts right away
                                            SongInfoEnricher.prefetch(song)
                                            // Generate and speak a brief intro for the added song
                                            if (!isDjActive) {
                                                scope.launch {
                                                    trace.beginSong("${song.artist} · ${song.name}")
                                                    val info = trace.track(DjStep.FACTS, S.stepFactsRunning) {
                                                        withTimeoutOrNull(SONG_INFO_BUDGET_MS) {
                                                            SongInfoEnricher.getInfo(song)
                                                        }
                                                    } ?: SongInfoEnricher.SongInfo()
                                                    lastInfo = info
                                                    val intro = trace.track(DjStep.SCRIPT, S.stepScriptRunning) {
                                                        djBrain.generateIntro(
                                                            song, info, gemmaClient.takeIf { it.isInitialized })
                                                    } ?: DjScript(S.djScriptFallback(song),
                                                        DjScriptOrigin.TEMPLATE, S.djScriptFailed)
                                                    lastScript = intro
                                                    currentDjScript = intro.text
                                                    djState = DjState.DJ_TALKING
                                                    trace.track(DjStep.DUCK, S.stepDuckRunning) {
                                                        MusicPlayerManager.pause()
                                                    }
                                                    val spoken = trace.track(DjStep.SPEAK, S.stepSpeakRunning) {
                                                        ttsHelper.speakAndWait(intro.text)
                                                    }
                                                    if (spoken == null || !spoken.spoken) {
                                                        trace.fail(DjStep.SPEAK,
                                                            spoken?.reason ?: S.ttsFailed("exception"))
                                                    }
                                                    spoken?.warnings?.forEach {
                                                        trace.note(DjLogLevel.WARN, it)
                                                    }
                                                    djState = DjState.IDLE
                                                    currentDjScript = ""
                                                }
                                            }
                                        }
                                    }) { Text(S.add, fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            }

            // Queue section
            item {
                Spacer(Modifier.height(8.dp))
                Text(S.djQueue + " (${djQueue.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }

            if (djQueue.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().height(100.dp),
                        contentAlignment = Alignment.Center) {
                        Text(S.djEmpty, fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                    }
                }
            } else {
                itemsIndexed(djQueue) { index, song ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .then(if (isDjActive && index == currentQueueIndex)
                                Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                            else Modifier)
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${index + 1}", fontSize = 12.sp, modifier = Modifier.width(24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (song.coverUrl.isNotBlank()) {
                            AsyncImage(model = song.coverUrl, contentDescription = null,
                                modifier = Modifier.size(40.dp).clip(MaestroShapes.thumbnail),
                                contentScale = ContentScale.Crop)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.name, fontSize = 14.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(song.artist, fontSize = 12.sp, maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (isDjActive && index == currentQueueIndex) {
                            Icon(Icons.Filled.GraphicEq, null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        }
                        if (!isDjActive) {
                            IconButton(onClick = {
                                djQueue = djQueue.toMutableList().also { it.removeAt(index) }
                            }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Filled.Close, "Remove",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun stepLabel(step: DjStep) = when (step) {
    DjStep.MODEL -> S.stepModel
    DjStep.FACTS -> S.stepFacts
    DjStep.SCRIPT -> S.stepScript
    DjStep.DUCK -> S.stepDuck
    DjStep.SPEAK -> S.stepSpeak
    DjStep.PLAY -> S.stepPlay
    DjStep.WAIT_END -> S.stepWaitEnd
}

@Composable
private fun stepColor(status: DjStepStatus): Color = when (status) {
    DjStepStatus.DONE -> MaterialTheme.colorScheme.primary
    DjStepStatus.RUNNING -> MaterialTheme.colorScheme.tertiary
    DjStepStatus.FAILED -> MaterialTheme.colorScheme.error
    DjStepStatus.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    DjStepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
}

/** Compact progress tip: what the pipeline is doing right now. */
@Composable
private fun DjProgressCard(steps: List<DjStepState>, trace: DjTrace) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(S.djPipeline, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(10.dp))
            // Only the stages a listener would recognise as "the DJ doing something".
            val visible = listOf(DjStep.FACTS, DjStep.SCRIPT, DjStep.SPEAK, DjStep.PLAY)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                visible.forEach { step ->
                    val state = steps.firstOrNull { it.step == step } ?: DjStepState(step)
                    val color = stepColor(state.status)
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(color)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(stepLabel(step), fontSize = 10.sp, color = color, maxLines = 1)
                    }
                }
            }
            val active = trace.activeStep
            if (active != null) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (active.status == DjStepStatus.RUNNING) {
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                    } else {
                        Icon(
                            when (active.status) {
                                DjStepStatus.FAILED -> Icons.Filled.ErrorOutline
                                DjStepStatus.SKIPPED -> Icons.Filled.RemoveCircleOutline
                                else -> Icons.Filled.CheckCircleOutline
                            },
                            null, modifier = Modifier.size(14.dp), tint = stepColor(active.status))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${stepLabel(active.step)}：${active.message.ifBlank { stepLabel(active.step) }}",
                        fontSize = 11.sp, lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Full pipeline dump: per-step status and timing, which fact source answered, where
 * the script came from, and a rolling log. Shown only when debug mode is on.
 */
@Composable
private fun DjDebugCard(
    steps: List<DjStepState>,
    logLines: List<DjLogLine>,
    info: SongInfoEnricher.SongInfo?,
    script: DjScript?,
    currentSong: Song?,
    ttsDiag: String,
    onRefreshFacts: (Song?) -> Unit,
    onTestTts: () -> Unit,
    onClearLog: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.BugReport, null, tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(S.djDebugPanel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                TextButton(onClick = onClearLog, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(S.djResetLog, fontSize = 10.sp)
                }
            }

            Spacer(Modifier.height(8.dp))
            steps.forEach { s ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        when (s.status) {
                            DjStepStatus.DONE -> Icons.Filled.CheckCircleOutline
                            DjStepStatus.RUNNING -> Icons.Filled.HourglassEmpty
                            DjStepStatus.FAILED -> Icons.Filled.ErrorOutline
                            DjStepStatus.SKIPPED -> Icons.Filled.RemoveCircleOutline
                            DjStepStatus.PENDING -> Icons.Filled.RadioButtonUnchecked
                        },
                        null, modifier = Modifier.size(13.dp), tint = stepColor(s.status)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stepLabel(s.step), fontSize = 11.sp, modifier = Modifier.width(64.dp),
                        color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        if (s.status == DjStepStatus.PENDING) "—"
                        else "${s.elapsedMs}ms ${s.message.ifBlank { s.error ?: "" }}",
                        fontSize = 10.sp, lineHeight = 13.sp, modifier = Modifier.weight(1f),
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ─── Fact sources ───
            val sources = info?.sources.orEmpty()
            if (sources.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(S.djSources, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
                sources.forEach { src ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                        Icon(
                            if (src.ok) Icons.Filled.CheckCircleOutline else Icons.Filled.ErrorOutline,
                            null, modifier = Modifier.size(11.dp),
                            tint = if (src.ok) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("${src.source} · ${src.detail}", fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!info!!.hasStory) {
                    Spacer(Modifier.height(6.dp))
                    Text(S.djNoFactsHint, fontSize = 10.sp, lineHeight = 14.sp,
                        color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { onRefreshFacts(currentSong) },
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(S.djRefreshFacts, fontSize = 11.sp)
                    }
                }
            }

            // ─── Script provenance ───
            if (script != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "${S.djScriptOrigin}：" +
                        (if (script.origin == DjScriptOrigin.GEMMA) S.djByGemma else S.djByTemplate) +
                        " · ${script.detail}" +
                        " · ${S.djScriptChars(script.text.length)}",
                    fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ─── Speech engine ───
            Spacer(Modifier.height(10.dp))
            Text(S.djSpeechEngine, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(ttsDiag, fontSize = 10.sp, lineHeight = 13.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onTestTts, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(Icons.Filled.RecordVoiceOver, null, Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text(S.ttsSelfTest, fontSize = 11.sp)
            }

            // ─── Rolling log ───
            if (logLines.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f))
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().height(150.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    logLines.takeLast(40).forEach { line ->
                        val color = when (line.level) {
                            DjLogLevel.ERROR -> MaterialTheme.colorScheme.error
                            DjLogLevel.WARN -> Color(0xFFB26A00)
                            DjLogLevel.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            "${LOG_TIME_FMT.format(java.util.Date(line.timeMs))} ${line.message}",
                            fontSize = 9.5.sp, lineHeight = 12.sp,
                            fontFamily = FontFamily.Monospace, color = color
                        )
                    }
                }
            }
        }
    }
}
