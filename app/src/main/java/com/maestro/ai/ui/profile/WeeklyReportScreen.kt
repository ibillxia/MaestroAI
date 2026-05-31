package com.maestro.ai.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.ai.WeeklyReportGenerator
import com.maestro.ai.data.S
import com.maestro.ai.data.model.WeeklyReport
import com.maestro.ai.ui.profile.components.HourlyChart
import com.maestro.ai.ui.profile.components.WeeklyKeywordCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyReportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val weeks = remember { WeeklyReportGenerator.availableWeekStarts(4) }
    var selectedWeekStart by remember { mutableLongStateOf(weeks.first()) }
    var report by remember { mutableStateOf<WeeklyReport?>(null) }
    var loading by remember { mutableStateOf(true) }
    var showShareSheet by remember { mutableStateOf(false) }

    LaunchedEffect(selectedWeekStart) {
        loading = true
        scope.launch {
            report = WeeklyReportGenerator.generate(context, selectedWeekStart)
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.weeklyReportPageTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back)
                    }
                },
                actions = {
                    val current = report
                    if (current != null && current.totalPlays > 0) {
                        IconButton(onClick = { showShareSheet = true }) {
                            Icon(Icons.Filled.IosShare, S.generateShareCard)
                        }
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
            // Week chips
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(weeks) { ws ->
                        FilterChip(
                            selected = ws == selectedWeekStart,
                            onClick = { selectedWeekStart = ws },
                            label = { Text(weekChipLabel(weeks, ws), fontSize = 12.sp) }
                        )
                    }
                }
            }

            if (loading) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                return@LazyColumn
            }

            val r = report ?: return@LazyColumn

            if (r.totalPlays == 0) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(40.dp),
                        contentAlignment = Alignment.Center) {
                        Text(S.weekNoData, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                return@LazyColumn
            }

            item { WeeklyKeywordCard(r) }

            item {
                Spacer(Modifier.height(12.dp))
                ReportSection(title = S.weekTopSongs) {
                    Column {
                        r.topSongs.forEachIndexed { i, s ->
                            Text("${i + 1}. ${s.song.name} — ${s.song.artist}  · ${s.playCount}",
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 2.dp),
                                color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }

            item {
                ReportSection(title = S.weekTopArtists) {
                    Text(r.topArtists.joinToString(" · ") { "${it.artist} ${it.playCount}" },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface)
                }
            }

            if (r.topGenres.isNotEmpty()) {
                item {
                    ReportSection(title = S.weekTopGenres) {
                        val total = r.topGenres.sumOf { it.count }.coerceAtLeast(1)
                        Text(r.topGenres.joinToString(" · ") {
                            "${it.name} ${it.count * 100 / total}%"
                        }, fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            if (r.topLanguages.isNotEmpty()) {
                item {
                    ReportSection(title = S.weekTopLanguages) {
                        val total = r.topLanguages.sumOf { it.count }.coerceAtLeast(1)
                        Text(r.topLanguages.joinToString(" · ") {
                            "${it.displayName} ${it.count * 100 / total}%"
                        }, fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            if (r.newArtists.isNotEmpty()) {
                item {
                    ReportSection(title = S.weekNewArtists) {
                        Text(r.newArtists.joinToString(" · "),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            item {
                ReportSection(title = S.weekHourly) {
                    Column {
                        HourlyChart(r.hourlyDistribution)
                        Row(modifier = Modifier.fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf("0", "6", "12", "18").forEach {
                                Text(it, fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    val r = report
    if (showShareSheet && r != null) {
        ShareCardSheet(report = r, onDismiss = { showShareSheet = false })
    }
}

@Composable
private fun ReportSection(title: String, body: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            body()
        }
    }
}

private fun weekChipLabel(weeks: List<Long>, ws: Long): String =
    when (weeks.indexOf(ws)) {
        0 -> S.weekThis
        1 -> S.weekLast
        2 -> S.weekTwoAgo
        3 -> S.weekThreeAgo
        else -> "$ws"
    }
