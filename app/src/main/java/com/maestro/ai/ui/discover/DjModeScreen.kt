package com.maestro.ai.ui.discover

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.maestro.ai.data.S

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DjModeScreen(onBack: () -> Unit, viewModel: DjModeViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    val djQueue = uiState.djQueue
    val isDjActive = uiState.isDjActive
    val djState = uiState.djState
    val currentDjScript = uiState.currentDjScript
    val currentQueueIndex = uiState.currentQueueIndex
    val searchQuery = uiState.searchQuery
    val searchResults = uiState.searchResults
    val isSearching = uiState.isSearching
    val showSearch = uiState.showSearch

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.aiRadioDj, fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = { viewModel.stopDj(); onBack() }) {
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
                    shape = RoundedCornerShape(16.dp),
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
                        Button(onClick = { viewModel.startDj() }, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50), enabled = djQueue.size >= 2) {
                            Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(S.startDj, maxLines = 1)
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.stopDj() }, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50)) {
                            Icon(Icons.Filled.Stop, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(S.stopDj, maxLines = 1)
                        }
                    }
                    OutlinedButton(onClick = { viewModel.toggleSearch() },
                        shape = RoundedCornerShape(50)) {
                        Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(S.addSongs, fontSize = 13.sp, maxLines = 1)
                    }
                    if (djQueue.isNotEmpty() && !isDjActive) {
                        OutlinedButton(onClick = { viewModel.clearQueue() },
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
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = searchQuery, onValueChange = { viewModel.onSearchQueryChange(it) },
                                    modifier = Modifier.weight(1f),
                                    placeholder = { Text(S.searchSongs, fontSize = 13.sp) },
                                    singleLine = true, shape = RoundedCornerShape(20.dp),
                                    textStyle = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.width(8.dp))
                                FilledIconButton(onClick = { viewModel.searchSongs() },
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
                                            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)),
                                            contentScale = ContentScale.Crop)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(song.name, fontSize = 13.sp, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                        Text(song.artist, fontSize = 11.sp, maxLines = 1,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TextButton(onClick = { viewModel.addToQueue(song) }) { Text(S.add, fontSize = 12.sp) }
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
                                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)),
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
                            IconButton(onClick = { viewModel.removeFromQueue(index) }, modifier = Modifier.size(32.dp)) {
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
