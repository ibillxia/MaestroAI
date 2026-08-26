package com.maestro.ai.ui.discover

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.maestro.ai.ai.AudioAnalyzer
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.LocationWeatherHelper
import com.maestro.ai.ai.SceneAnalyzer
import com.maestro.ai.ai.SceneMusicRecommender
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.recommend.SongRow
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

@OptIn(ExperimentalPermissionsApi::class, ExperimentalLayoutApi::class)
@Composable
fun SceneRecScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val cameraPermission = rememberPermissionState(android.Manifest.permission.CAMERA)
    val audioPermission = rememberPermissionState(android.Manifest.permission.RECORD_AUDIO)
    val locationPermission = rememberPermissionState(android.Manifest.permission.ACCESS_FINE_LOCATION)

    val gemmaClient = remember { Gemma4Client() }
    val audioAnalyzer = remember { AudioAnalyzer(context) }
    val locationWeatherHelper = remember { LocationWeatherHelper(context) }
    val recommender = remember { SceneMusicRecommender() }

    var isAnalyzing by remember { mutableStateOf(false) }
    var sceneText by remember { mutableStateOf("") }
    var sceneMood by remember { mutableStateOf("") }
    var sceneKeywords by remember { mutableStateOf<List<String>>(emptyList()) }
    var recommendedSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var isModelLoading by remember { mutableStateOf(false) }
    var isSceneProcessing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf(S.tapToStart) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var elapsedSec by remember { mutableStateOf<Float?>(null) }
    var sceneUpdatedTime by remember { mutableStateOf("") }

    var locationWeatherText by remember { mutableStateOf("") }
    var currentCity by remember { mutableStateOf("") }
    var currentWeather by remember { mutableStateOf("") }

    var manualQuery by remember { mutableStateOf("") }
    var showManualInput by remember { mutableStateOf(false) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    // Event-driven frame feed: capacity 1 + DROP_OLDEST so a slow consumer always
    // analyzes the freshest frame and never queues stale ones.
    val frameChannel = remember {
        Channel<Bitmap>(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
    var analyzeJob by remember { mutableStateOf<Job?>(null) }

    // Read persisted model dir
    val customModelDir = PrefsManager.modelDir
    val modelAvailable = remember(customModelDir) {
        Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = customModelDir.ifBlank { null })
            || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = customModelDir.ifBlank { null })
    }

    LaunchedEffect(locationPermission.status.isGranted) {
        if (locationPermission.status.isGranted) {
            val info = locationWeatherHelper.getLocationWeather()
            if (info != null) {
                currentCity = info.city
                currentWeather = info.weather
                locationWeatherText = info.description
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            analyzeJob?.cancel()
            frameChannel.close()
            frameChannel.tryReceive().getOrNull()?.recycle()
            gemmaClient.cancelActiveProcess()
            gemmaClient.releaseIfIdle()
            analysisExecutor.shutdown()
        }
    }

    suspend fun captureAudioSafe(): AudioAnalyzer.AudioContext? = try {
        if (audioPermission.status.isGranted) audioAnalyzer.analyze() else null
    } catch (e: Exception) { null }

    /** Progressive preview: show the 场景 line content as it streams in. */
    fun extractLiveScene(raw: String): String {
        val sceneLine = raw.lines().firstOrNull {
            val t = it.trim(); t.startsWith("场景:") || t.startsWith("场景：")
        } ?: return raw.trim().take(120)
        return sceneLine.substringAfter(":").substringAfter("：").trim()
    }

    fun startAnalysis() {
        if (!modelAvailable) {
            showManualInput = true
            statusText = S.noModelHint
            return
        }

        isAnalyzing = true
        isModelLoading = true
        statusText = S.modelLoading
        errorText = null

        scope.launch {
            try {
                // Prefetch ambient audio while the model loads — it's ready by the time the first frame arrives
                var audioDeferred: Deferred<AudioAnalyzer.AudioContext?>? =
                    async { captureAudioSafe() }

                val dir = customModelDir.ifBlank { null }
                val useFull = Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = dir)
                gemmaClient.initModel(context = context, useFull = useFull, customModelDir = dir, isEnglish = PrefsManager.isEnglish)
                isModelLoading = false
                statusText = S.modelReady

                if (locationPermission.status.isGranted) {
                    val info = locationWeatherHelper.getLocationWeather()
                    if (info != null) {
                        currentCity = info.city; currentWeather = info.weather; locationWeatherText = info.description
                    }
                }

                analyzeJob = launch {
                    while (isActive && isAnalyzing) {
                        val bmp = frameChannel.receiveCatching().getOrNull() ?: break
                        try {
                            // Await prefetched capture, then immediately kick off the next one so the
                            // 2s mic window overlaps with inference instead of blocking before it
                            val audioCtx = audioDeferred?.await()
                            audioDeferred = async { captureAudioSafe() }

                            isSceneProcessing = true
                            val startedAt = SystemClock.elapsedRealtime()

                            var fullText = ""
                            gemmaClient.analyzeSceneStream(bmp, audioCtx?.description, locationWeatherText.ifBlank { null })
                                .collect { acc ->
                                    fullText = acc
                                    statusText = S.recognizingLive
                                    sceneText = extractLiveScene(acc)
                                }

                            statusText = S.searching
                            val sceneResult = recommender.recommend(fullText)
                            sceneText = sceneResult.scene; sceneMood = sceneResult.mood
                            sceneKeywords = sceneResult.keywords; recommendedSongs = sceneResult.songs
                            elapsedSec = (SystemClock.elapsedRealtime() - startedAt) / 1000f
                            sceneUpdatedTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                            statusText = if (sceneResult.songs.isNotEmpty()) S.foundSongs(sceneResult.songs.size)
                                else S.searching
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e("Discover", "Analysis error: ${e.message}")
                            statusText = "分析出错: ${e.message?.take(30)}"
                        } finally {
                            if (!bmp.isRecycled) bmp.recycle()
                            isSceneProcessing = false
                        }
                    }
                }
            } catch (e: Exception) {
                isModelLoading = false; isAnalyzing = false
                errorText = e.message; statusText = "模型加载失败: ${e.message?.take(40)}"
            }
        }
    }

    fun stopAnalysis() {
        isAnalyzing = false
        gemmaClient.cancelActiveProcess()   // cut a mid-stream generation short
        analyzeJob?.cancel(); analyzeJob = null
        statusText = S.analysisStopped
        scope.launch { gemmaClient.releaseSafely() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, S.back, tint = MaterialTheme.colorScheme.onBackground)
                }
                Text(S.sceneRec, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            }
        }

        // Permission check
        item {
            val needs = !cameraPermission.status.isGranted || !audioPermission.status.isGranted || !locationPermission.status.isGranted
            if (needs) {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(S.needPermissions, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.height(8.dp))
                        if (!cameraPermission.status.isGranted) {
                            TextButton(onClick = { cameraPermission.launchPermissionRequest() }) {
                                Icon(Icons.Filled.CameraAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(S.grantCamera) }
                        }
                        if (!audioPermission.status.isGranted) {
                            TextButton(onClick = { audioPermission.launchPermissionRequest() }) {
                                Icon(Icons.Filled.Mic, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(S.grantMic) }
                        }
                        if (!locationPermission.status.isGranted) {
                            TextButton(onClick = { locationPermission.launchPermissionRequest() }) {
                                Icon(Icons.Filled.LocationOn, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(S.grantLocation) }
                        }
                    }
                }
            }
        }

        // Location + Weather bar
        if (currentCity.isNotBlank()) {
            item {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))) {
                    Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.LocationOn, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp)); Text(currentCity, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        if (currentWeather.isNotBlank()) {
                            Spacer(Modifier.width(12.dp))
                            Icon(Icons.Filled.Cloud, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp)); Text(currentWeather, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
            }
        }

        // Camera preview + controls
        item {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column {
                    if (cameraPermission.status.isGranted && isAnalyzing) {
                        Box(modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f)
                            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))) {
                            AndroidView(factory = { ctx ->
                                PreviewView(ctx).also { pv ->
                                    pv.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    val cpf = ProcessCameraProvider.getInstance(ctx)
                                    cpf.addListener({
                                        val cp = cpf.get()
                                        val preview = Preview.Builder().build().apply { surfaceProvider = pv.surfaceProvider }
                                        val ia = ImageAnalysis.Builder()
                                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888).build()
                                        val analyzer = SceneAnalyzer { bmp -> frameChannel.trySend(bmp) }
                                        analyzer.minIntervalMs = 2000L
                                        analyzer.idleRefreshMs = 8000L
                                        ia.setAnalyzer(analysisExecutor, analyzer)
                                        try { cp.unbindAll(); cp.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, ia) }
                                        catch (e: Exception) { Log.e("Discover", "Camera bind failed: ${e.message}") }
                                    }, ContextCompat.getMainExecutor(ctx))
                                }
                            }, modifier = Modifier.fillMaxSize())
                            if (isSceneProcessing) {
                                Box(modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.8f), MaterialTheme.shapes.medium)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(modifier = Modifier.size(12.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 1.5.dp)
                                        Spacer(Modifier.width(6.dp)); Text(S.analyzing, fontSize = 11.sp, color = MaterialTheme.colorScheme.onPrimary)
                                    }
                                }
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxWidth().height(180.dp)
                            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                            .background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.CameraAlt, null, modifier = Modifier.size(48.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                                Spacer(Modifier.height(8.dp))
                                Text(S.aiSceneAnalysis, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                                Text(S.sceneAnalysisDesc,
                                    style = MaterialTheme.typography.bodySmall, fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                            }
                        }
                    }

                    Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(statusText, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
                        if (isModelLoading) { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.primary) }
                        Spacer(Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!isAnalyzing) {
                                Button(onClick = { startAnalysis() }, modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(50), enabled = cameraPermission.status.isGranted) {
                                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(S.startAnalysis) }
                            } else {
                                OutlinedButton(onClick = { stopAnalysis() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(50)) {
                                    Icon(Icons.Filled.Stop, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(S.stop) }
                            }
                            OutlinedButton(onClick = { showManualInput = !showManualInput }, shape = RoundedCornerShape(50)) {
                                Icon(Icons.Filled.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(S.manual, fontSize = 13.sp) }
                        }
                    }
                }
            }
        }

        // Manual input
        if (showManualInput) {
            item {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(S.manualScene, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(4.dp))
                        Text(S.manualSceneHint,
                            style = MaterialTheme.typography.bodySmall, fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = manualQuery, onValueChange = { manualQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(S.manualPlaceholder, fontSize = 13.sp) },
                            singleLine = true, shape = MaterialTheme.shapes.small, textStyle = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            if (manualQuery.isNotBlank()) {
                                scope.launch {
                                    isSceneProcessing = true; statusText = S.searching
                                    val result = recommender.recommendFromText(manualQuery)
                                    sceneText = result.scene; sceneKeywords = result.keywords; recommendedSongs = result.songs
                                    isSceneProcessing = false; statusText = S.foundSongs(result.songs.size)
                                }
                            }
                        }, shape = RoundedCornerShape(50), enabled = manualQuery.isNotBlank() && !isSceneProcessing) { Text(S.searchRecommend) }
                    }
                }
            }
        }

        // Scene result
        if (sceneText.isNotBlank()) {
            item {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Landscape, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(S.sceneRecognition, style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            if (isSceneProcessing) {
                                Spacer(Modifier.width(8.dp))
                                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(sceneText, style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurface)
                        if (sceneMood.isNotBlank() && !isSceneProcessing) {
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f), shape = RoundedCornerShape(50)) {
                                    Text("${S.moodChip} $sceneMood",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                }
                                if (elapsedSec != null) {
                                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), shape = RoundedCornerShape(50)) {
                                        Text(S.analysisElapsed(elapsedSec!!),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (sceneUpdatedTime.isNotBlank()) {
                                    Text(S.sceneUpdatedAgo(sceneUpdatedTime),
                                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                                }
                            }
                        }
                        if (sceneKeywords.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                sceneKeywords.take(6).forEach { kw ->
                                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                                        Text(kw, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recommended songs
        if (recommendedSongs.isNotEmpty()) {
            item { Spacer(Modifier.height(8.dp)); Text(S.sceneRecommendedSongs, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            itemsIndexed(recommendedSongs) { index, song ->
                SongRow(song = song, index = index + 1) { MusicPlayerManager.play(song, recommendedSongs) }
            }
        }

        // Error
        if (errorText != null) {
            item {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(errorText!!, modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
    }
}
