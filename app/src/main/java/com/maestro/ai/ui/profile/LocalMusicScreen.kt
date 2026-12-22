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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.maestro.ai.ui.rememberPermissionState
import com.maestro.ai.ai.GemmaCoordinator
import com.maestro.ai.ai.MusicPortraitGenerator
import com.maestro.ai.data.S
import com.maestro.ai.ui.profile.components.PortraitDashboard
import com.maestro.ai.ui.recommend.SongRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalMusicScreen(onBack: () -> Unit, viewModel: LocalMusicViewModel = viewModel()) {
    val audioPermission = rememberPermissionState(
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    )

    val uiState by viewModel.uiState.collectAsState()
    val localSongCount = uiState.localSongCount
    val lastScanTime = uiState.lastScanTime
    val isScanning = uiState.isScanning
    val showLocalSongs = uiState.showLocalSongs
    val localSongs = uiState.localSongs
    val portrait = uiState.portrait
    val portraitProgress by viewModel.portraitProgress.collectAsState()
    val gemmaOwner by viewModel.gemmaOwner.collectAsState()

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
                            if (!audioPermission.isGranted) {
                                TextButton(onClick = { audioPermission.launchPermissionRequest() }) {
                                    Text(S.grantAudioPermission, fontSize = 11.sp)
                                }
                            } else {
                                Button(
                                    onClick = { viewModel.scan() },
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
                val running = portraitProgress as? MusicPortraitGenerator.Progress.Running
                when {
                    running != null -> PortraitProgressCard(running)
                    portrait == null -> PortraitGenerateCard(enabled = localSongCount > 0) {
                        viewModel.generatePortrait()
                    }
                    else -> PortraitDashboard(portrait!!)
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
                        OutlinedButton(onClick = { viewModel.generatePortrait() },
                            shape = RoundedCornerShape(50)) {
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
                    TextButton(onClick = { viewModel.toggleShowLocalSongs() },
                        modifier = Modifier.padding(horizontal = 20.dp)) {
                        Text(
                            if (showLocalSongs) {
                                if (uiState.isEnglish) "Hide local songs" else "收起本地歌曲"
                            } else {
                                if (uiState.isEnglish) "Show local songs ($localSongCount)" else "展开本地歌曲 ($localSongCount)"
                            },
                            fontSize = 12.sp
                        )
                    }
                }
                if (showLocalSongs) {
                    itemsIndexed(localSongs.take(100)) { idx, song ->
                        SongRow(song = song, index = idx + 1) {
                            viewModel.play(song, localSongs)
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
