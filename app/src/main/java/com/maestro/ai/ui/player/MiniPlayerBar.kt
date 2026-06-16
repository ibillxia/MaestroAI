package com.maestro.ai.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import coil3.compose.AsyncImage
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.theme.MaestroShapes
import com.maestro.ai.ui.theme.glassSurface
import com.maestro.ai.ui.theme.springClick

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniPlayerBar(onTap: () -> Unit = {}) {
    val state by MusicPlayerManager.state.collectAsState()
    val song = state.currentSong ?: return
    val progress = if (state.duration > 0) state.position.toFloat() / state.duration else 0f

    var showPlaylist by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassSurface(cornerRadius = 0.dp)
            .springClick(onClick = onTap)
    ) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = song.coverUrl, contentDescription = "Album cover",
                modifier = Modifier.size(44.dp).clip(MaestroShapes.thumbnail),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(song.name, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
            }
            IconButton(onClick = { MusicPlayerManager.togglePlayPause() }) {
                Icon(
                    if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    "Play/Pause", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(28.dp))
            }
            // Playlist button
            IconButton(onClick = { showPlaylist = true }) {
                Icon(Icons.Filled.QueueMusic, "Playlist",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
            }
        }
    }

    // Playlist bottom sheet
    if (showPlaylist) {
        PlaylistSheet(onDismiss = { showPlaylist = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistSheet(onDismiss: () -> Unit) {
    val state by MusicPlayerManager.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // 0 = current, 1/2/3 = recent playlists
    var selectedTab by remember { mutableIntStateOf(0) }
    val recentPlaylists = remember { PrefsManager.loadRecentPlaylists() }

    val isEn = PrefsManager.isEnglish

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaestroShapes.bottomSheetTop,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
            // Tab row
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                edgePadding = 16.dp
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 },
                    text = { Text(
                        if (isEn) "Now Playing (${state.playlist.size})" else "当前播放 (${state.playlist.size})",
                        fontSize = 13.sp) })
                recentPlaylists.forEachIndexed { idx, pl ->
                    val firstSong = pl.firstOrNull()
                    val label = firstSong?.let {
                        if (isEn) "Recent ${idx + 1}" else "最近 ${idx + 1}"
                    } ?: ""
                    if (label.isNotBlank()) {
                        Tab(selected = selectedTab == idx + 1, onClick = { selectedTab = idx + 1 },
                            text = { Text("$label (${pl.size})", fontSize = 13.sp) })
                    }
                }
            }

            // Song list
            val displayList = when {
                selectedTab == 0 -> state.playlist
                selectedTab - 1 in recentPlaylists.indices -> recentPlaylists[selectedTab - 1]
                else -> emptyList()
            }

            if (displayList.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    Text(if (isEn) "No songs" else "暂无歌曲", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    itemsIndexed(displayList) { index, song ->
                        val isCurrentlyPlaying = selectedTab == 0
                            && state.currentSong?.id == song.id
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .then(if (isCurrentlyPlaying)
                                    Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                                else Modifier)
                                .clickable {
                                    if (selectedTab == 0) {
                                        MusicPlayerManager.playAt(index)
                                    } else {
                                        // Switch to this historical playlist
                                        MusicPlayerManager.play(song, displayList)
                                    }
                                    onDismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${index + 1}", fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(28.dp))
                            if (song.coverUrl.isNotBlank()) {
                                AsyncImage(model = song.coverUrl, contentDescription = null,
                                    modifier = Modifier.size(36.dp).clip(MaestroShapes.thumbnail),
                                    contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(song.name, fontSize = 14.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (isCurrentlyPlaying) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrentlyPlaying) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface)
                                Text(song.artist, fontSize = 11.sp, maxLines = 1,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (isCurrentlyPlaying) {
                                Icon(Icons.Filled.GraphicEq, null,
                                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
