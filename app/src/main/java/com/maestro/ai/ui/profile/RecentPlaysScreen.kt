package com.maestro.ai.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.ai.WeeklyReportGenerator
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.recommend.SongRow
import kotlinx.coroutines.launch

private enum class HistoryFilter { All, ThisWeek, LastWeek }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentPlaysScreen(onBack: () -> Unit, onOpenReport: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by remember { mutableStateOf(PrefsManager.loadPlayHistoryV2()) }
    var filter by remember { mutableStateOf(HistoryFilter.All) }

    var thisWeekReport by remember {
        mutableStateOf(
            PrefsManager.loadWeeklyReports()[WeeklyReportGenerator.currentWeekStart()]
        )
    }
    LaunchedEffect(Unit) {
        scope.launch {
            thisWeekReport = WeeklyReportGenerator.generate(
                context, WeeklyReportGenerator.currentWeekStart()
            )
        }
    }

    val weekStart = WeeklyReportGenerator.currentWeekStart()
    val weekEnd = weekStart + 7L * 24 * 3600 * 1000L
    val lastWeekStart = weekStart - 7L * 24 * 3600 * 1000L
    val filteredEntries: List<PlayHistoryEntry> = remember(entries, filter) {
        when (filter) {
            HistoryFilter.All -> entries
            HistoryFilter.ThisWeek -> entries.filter { !it.isLegacy && it.playedAt in weekStart until weekEnd }
            HistoryFilter.LastWeek -> entries.filter { !it.isLegacy && it.playedAt in lastWeekStart until weekStart }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.recentPlaysPageTitle) },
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
            // Weekly report entry card
            item {
                WeeklyEntryCard(thisWeekReport, weekStart, weekEnd, onOpenReport)
            }

            // Filter chips
            item {
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filter == HistoryFilter.All,
                        onClick = { filter = HistoryFilter.All },
                        label = { Text(S.filterAll, fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = filter == HistoryFilter.ThisWeek,
                        onClick = { filter = HistoryFilter.ThisWeek },
                        label = { Text(S.filterThisWeek, fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = filter == HistoryFilter.LastWeek,
                        onClick = { filter = HistoryFilter.LastWeek },
                        label = { Text(S.filterLastWeek, fontSize = 12.sp) }
                    )
                }
            }

            if (filteredEntries.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.MusicNote, null, modifier = Modifier.size(36.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                            Spacer(Modifier.height(8.dp))
                            Text(S.noHistory,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            } else {
                itemsIndexed(filteredEntries) { idx, entry ->
                    Column {
                        SongRow(song = entry.song, index = idx + 1) {
                            MusicPlayerManager.play(entry.song, filteredEntries.map { it.song })
                        }
                        Text(
                            relativeTime(entry.playedAt),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.padding(start = 80.dp, bottom = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyEntryCard(
    report: com.maestro.ai.data.model.WeeklyReport?,
    weekStart: Long,
    weekEnd: Long,
    onOpen: () -> Unit
) {
    val noData = report == null || report.totalPlays == 0
    Card(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clickable(enabled = !noData) { onOpen() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (noData) MaterialTheme.colorScheme.surfaceVariant
                             else MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(S.weeklyReport, fontWeight = FontWeight.SemiBold,
                color = if (noData) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.height(4.dp))
            if (noData) {
                Text(S.weekNoDataHint, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val r = report!!
                Text("${S.weekRange(weekStart, weekEnd)} · ${r.totalPlays}" +
                    (if (r.keyword.isNotBlank()) " · 「${r.keyword}」" else ""),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.height(8.dp))
                Text(S.viewWeeklyReport, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private fun relativeTime(playedAt: Long): String {
    if (playedAt <= 0L) return S.historyEarly
    val diff = System.currentTimeMillis() - playedAt
    val sec = diff / 1000
    val min = diff / 60_000
    val hour = diff / 3_600_000
    val day = diff / (24L * 3_600_000)
    return when {
        sec < 60 -> S.relativeJustNow
        min < 60 -> S.relativeMinutesAgo(min.toInt())
        hour < 24 -> S.relativeHoursAgo(hour.toInt())
        day < 7 -> S.relativeDaysAgo(day.toInt())
        else -> {
            val sdf = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
            sdf.format(java.util.Date(playedAt))
        }
    }
}
