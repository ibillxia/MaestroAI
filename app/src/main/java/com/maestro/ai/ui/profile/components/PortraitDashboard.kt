package com.maestro.ai.ui.profile.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.maestro.ai.data.S
import com.maestro.ai.data.model.MusicPortrait

@Composable
fun PortraitDashboard(portrait: MusicPortrait, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        OverviewCard(portrait)
        Spacer(Modifier.height(8.dp))
        LanguageCard(portrait)
        Spacer(Modifier.height(8.dp))
        GenreCard(portrait)
        Spacer(Modifier.height(8.dp))
        TopArtistsCard(portrait)
    }
}

@Composable
private fun OverviewCard(p: MusicPortrait) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            StatNumber(p.totalSongs.toString(), S.portraitTotalSongs)
            StatNumber(p.totalArtists.toString(), S.portraitTotalArtists)
            StatNumber((p.totalDurationMs / 3_600_000L).toString(), S.portraitTotalDuration)
        }
    }
}

@Composable
private fun StatNumber(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LanguageCard(p: MusicPortrait) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.portraitLanguage, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            val total = p.languageDist.sumOf { it.count }.coerceAtLeast(1)
            Row(modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.outlineVariant)
            ) {
                p.languageDist.forEachIndexed { idx, lang ->
                    val pct = lang.count.toFloat() / total
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .weight(pct)
                            .background(languageColor(idx))
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            p.languageDist.forEachIndexed { idx, lang ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(languageColor(idx)))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${lang.displayName} ${lang.count * 100 / total}% (${lang.count})",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

private val LANG_COLORS = listOf(0xFFA78BFA, 0xFF60A5FA, 0xFFF472B6, 0xFF34D399, 0xFFFBBF24)
private fun languageColor(i: Int) =
    androidx.compose.ui.graphics.Color(LANG_COLORS[i % LANG_COLORS.size])

@Composable
private fun GenreCard(p: MusicPortrait) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.portraitGenre, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val total = p.genreDist.sumOf { it.count }.coerceAtLeast(1)
            p.genreDist.forEach { g ->
                val pct = g.count * 100 / total
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(g.name, fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text("$pct%", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(pct / 100f)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopArtistsCard(p: MusicPortrait) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.portraitTopArtists, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(p.topArtists) { artist ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(64.dp)) {
                        if (artist.coverUrl.isNotBlank()) {
                            AsyncImage(
                                model = artist.coverUrl,
                                contentDescription = artist.name,
                                modifier = Modifier.size(56.dp).clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(Modifier.size(56.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.MusicNote, null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(artist.name, fontSize = 11.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text("${artist.songCount}", fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
