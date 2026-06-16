package com.maestro.ai.ui.recommend

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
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
import com.maestro.ai.data.model.Playlist
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.theme.MaestroShapes
import com.maestro.ai.ui.theme.springClick
import kotlinx.coroutines.launch

/** In-memory + disk cache so data survives tab switches and app restarts. */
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendScreen() {
    val scope = rememberCoroutineScope()
    val repository = remember { MusicRepository() }

    // Try loading from disk on first composition
    LaunchedEffect(Unit) { RecommendCache.initFromDisk() }

    var playlists by remember { mutableStateOf(RecommendCache.playlists) }
    var newSongs by remember { mutableStateOf(RecommendCache.newSongs) }
    var isLoading by remember { mutableStateOf(!RecommendCache.loaded) }
    var error by remember { mutableStateOf<String?>(null) }

    // For You state
    var forYouGenres by remember { mutableStateOf(RecommendCache.forYouGenrePlaylists) }
    var forYouArtists by remember { mutableStateOf(RecommendCache.forYouArtistPlaylists) }
    var showApiKeyHint by remember { mutableStateOf(false) }

    // Selected playlist songs
    var selectedPlaylistSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var selectedPlaylistName by remember { mutableStateOf<String?>(null) }
    var loadingPlaylist by remember { mutableStateOf(false) }

    fun loadData() {
        isLoading = true
        error = null
        scope.launch {
            try {
                val p = repository.getRecommendedPlaylists(6)
                val ns = repository.getNewSongs(20)
                // Enrich playlists with cover from first song if missing
                val enrichedPlaylists = p.map { playlist ->
                    if (playlist.coverUrl.isNotBlank()) playlist
                    else {
                        try {
                            val songs = repository.getPlaylistSongs(playlist.id)
                            val cover = songs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl ?: ""
                            playlist.copy(coverUrl = cover, songs = songs)
                        } catch (_: Exception) { playlist }
                    }
                }
                playlists = enrichedPlaylists
                newSongs = ns
                RecommendCache.playlists = enrichedPlaylists
                RecommendCache.newSongs = ns
                RecommendCache.loaded = true
                RecommendCache.saveToDisk()
                isLoading = false
            } catch (e: Exception) {
                error = e.message
                isLoading = false
            }
        }
    }

    // Auto-load on first launch if cache is empty + load For You from portrait
    LaunchedEffect(Unit) {
        if (!RecommendCache.loaded) loadData()

        val portrait = PrefsManager.loadMusicPortrait()
        when {
            portrait != null && MusicRepository.lastFmApiKey.isNotBlank() -> {
                if (RecommendCache.forYouPortraitGeneratedAt != portrait.generatedAt
                    || RecommendCache.forYouGenrePlaylists.isEmpty()) {
                    val genres = repository.getForYouGenrePlaylists(portrait, max = 3)
                    val artists = repository.getForYouArtistPlaylists(portrait, max = 3)
                    forYouGenres = genres
                    forYouArtists = artists
                    RecommendCache.forYouGenrePlaylists = genres
                    RecommendCache.forYouArtistPlaylists = artists
                    RecommendCache.forYouPortraitGeneratedAt = portrait.generatedAt
                }
            }
            portrait != null && MusicRepository.lastFmApiKey.isBlank() -> {
                showApiKeyHint = true
            }
            else -> Unit
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    S.recommendTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { loadData() }) {
                    Icon(Icons.Filled.Refresh, "Refresh",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (isLoading) {
            item {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            return@LazyColumn
        }

        if (error != null) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("加载失败", style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(8.dp))
                    Text(error ?: "", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { loadData() }) { Text(S.retry) }
                }
            }
            return@LazyColumn
        }

        // ─── "For You" section (portrait-driven) ───
        if (forYouGenres.isNotEmpty() || forYouArtists.isNotEmpty()) {
            item {
                Text(
                    S.forYou,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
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
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Text(S.forYouNeedApiKey, fontSize = 12.sp,
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Recommended playlists section
        if (playlists.isNotEmpty()) {
            item {
                Text(
                    S.recommendPlaylists,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(playlists) { playlist ->
                        PlaylistCard(
                            playlist = playlist,
                            onClick = {
                                loadingPlaylist = true
                                selectedPlaylistName = playlist.name
                                scope.launch {
                                    val songs = repository.getPlaylistSongs(playlist.id)
                                    selectedPlaylistSongs = songs
                                    loadingPlaylist = false
                                    // Update playlist cover if empty
                                    if (playlist.coverUrl.isBlank()) {
                                        val cover = songs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl
                                        if (!cover.isNullOrBlank()) {
                                            val updated = playlists.map {
                                                if (it.id == playlist.id) it.copy(coverUrl = cover) else it
                                            }
                                            playlists = updated
                                            RecommendCache.playlists = updated
                                            RecommendCache.saveToDisk()
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        // Selected playlist songs
        if (selectedPlaylistName != null) {
            item {
                Spacer(Modifier.height(16.dp))
                Text(
                    selectedPlaylistName!!,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            if (loadingPlaylist) {
                item {
                    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }
            } else {
                itemsIndexed(selectedPlaylistSongs) { index, song ->
                    SongRow(song = song, index = index + 1) {
                        MusicPlayerManager.play(song, selectedPlaylistSongs)
                    }
                }
            }
        }

        // New songs section
        if (newSongs.isNotEmpty() && selectedPlaylistName == null) {
            item {
                Spacer(Modifier.height(16.dp))
                Text(
                    S.recommendNewSongs,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            itemsIndexed(newSongs) { index, song ->
                SongRow(song = song, index = index + 1) {
                    MusicPlayerManager.play(song, newSongs)
                }
            }
        }
    }
}

@Composable
private fun PlaylistCard(playlist: Playlist, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .width(140.dp)
            .springClick(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column {
            if (playlist.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = playlist.coverUrl,
                    contentDescription = playlist.name,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.MusicNote, null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            Text(
                playlist.name,
                modifier = Modifier.padding(8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
fun SongRow(song: Song, index: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .springClick(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Index number
        Text(
            "$index",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(28.dp)
        )

        // Cover
        if (song.coverUrl.isNotBlank()) {
            AsyncImage(
                model = song.coverUrl,
                contentDescription = null,
                modifier = Modifier
                    .size(44.dp)
                    .clip(MaestroShapes.thumbnail),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(MaestroShapes.thumbnail)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.MusicNote, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp))
            }
        }

        Spacer(Modifier.width(12.dp))

        // Song info
        Column(modifier = Modifier.weight(1f)) {
            Text(
                song.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${song.artist} - ${song.album}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp
            )
        }

        // Play button
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Filled.PlayArrow, "Play",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
