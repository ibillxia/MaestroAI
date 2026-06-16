package com.maestro.ai.ui.discover

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.maestro.ai.ai.DjBrain
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.TtsHelper
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.theme.MaestroShapes
import kotlinx.coroutines.*

private enum class DjState { IDLE, PLAYING_SONG, DJ_TALKING }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DjModeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val djBrain = remember { DjBrain() }
    val ttsHelper = remember { TtsHelper(context) }
    val repository = remember { MusicRepository() }
    val gemmaClient = remember { Gemma4Client() }

    // Initialize Gemma model for DJ commentary
    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            try {
                val customDir = PrefsManager.modelDir.takeIf { it.isNotBlank() }
                if (Gemma4Client.isModelAvailable(false, context, customDir) ||
                    Gemma4Client.isModelAvailable(true, context, customDir)) {
                    val useFull = !Gemma4Client.isModelAvailable(false, context, customDir)
                    gemmaClient.initModel(context, useFull, customDir, PrefsManager.isEnglish)
                }
            } catch (e: Exception) {
                Log.w("DjMode", "Gemma init skipped: ${e.message}")
            }
        }
    }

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

    // Search
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<Song>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }

    val playerState by MusicPlayerManager.state.collectAsState()

    // Persist queue changes
    LaunchedEffect(djQueue) {
        PrefsManager.saveDjQueue(djQueue)
    }

    DisposableEffect(Unit) {
        onDispose {
            djJob?.cancel()
            ttsHelper.stop()
            ttsHelper.release()
            gemmaClient.releaseIfIdle()
        }
    }

    fun startDj() {
        if (djQueue.isEmpty()) return
        isDjActive = true
        currentQueueIndex = 0

        djJob = scope.launch {
            while (isActive && isDjActive && currentQueueIndex < djQueue.size) {
                val currentSong = djQueue[currentQueueIndex]

                // DJ introduces the song BEFORE playing it
                djState = DjState.DJ_TALKING
                val prevSong = if (currentQueueIndex > 0) djQueue[currentQueueIndex - 1] else null
                val introScript = if (currentQueueIndex == 0) {
                    djBrain.generateIntro(currentSong, gemmaClient.takeIf { it.isInitialized })
                } else {
                    djBrain.generateScript(prevSong, currentSong, gemmaClient.takeIf { it.isInitialized })
                }
                currentDjScript = introScript
                ttsHelper.speakAndWait(introScript)

                if (!isDjActive || !isActive) break

                // Play the song after DJ intro
                djState = DjState.PLAYING_SONG
                currentDjScript = ""
                MusicPlayerManager.play(currentSong, djQueue)

                // Wait for song to finish (poll every 500ms)
                while (isActive && isDjActive) {
                    delay(500)
                    val ps = MusicPlayerManager.state.value
                    if (!ps.isPlaying && ps.position > 0 && ps.duration > 0 &&
                        ps.position >= ps.duration - 500) break
                    if (!ps.isPlaying && ps.position == 0L && !ps.isLoading) {
                        delay(2000) // Wait for playback to start
                        if (!MusicPlayerManager.state.value.isPlaying) break
                    }
                }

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
        ttsHelper.stop()
        MusicPlayerManager.pause()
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

            // Controls
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isDjActive) {
                        Button(onClick = { startDj() }, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50), enabled = djQueue.size >= 2) {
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
                        OutlinedButton(onClick = { djQueue = emptyList() },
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
                                            // Generate and speak a brief intro for the added song
                                            if (!isDjActive) {
                                                scope.launch {
                                                    val intro = djBrain.generateIntro(song, gemmaClient.takeIf { it.isInitialized })
                                                    currentDjScript = intro
                                                    djState = DjState.DJ_TALKING
                                                    ttsHelper.speakAndWait(intro)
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
