package com.maestro.ai.ui.profile.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.data.S
import com.maestro.ai.data.model.WeeklyReport

@Composable
fun WeeklyKeywordCard(report: WeeklyReport) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(S.weekKeyword, fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
            Spacer(Modifier.height(4.dp))
            Text(
                if (report.keyword.isNotBlank()) "「${report.keyword}」" else "—",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(8.dp))
            val hours = report.totalDurationMs / 3_600_000L
            val minutes = (report.totalDurationMs / 60_000L) % 60
            val deltaText = report.deltaVsLastWeek?.let {
                if (it.playsDeltaPct >= 0) S.weekDeltaUp(it.playsDeltaPct)
                else S.weekDeltaDown(it.playsDeltaPct)
            } ?: ""
            Text(
                "${report.totalPlays} · ${hours}h ${minutes}m" +
                    if (deltaText.isNotBlank()) " · $deltaText" else "",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
fun HourlyChart(hourly: List<Int>, modifier: Modifier = Modifier) {
    val maxVal = (hourly.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(modifier = modifier
        .fillMaxWidth()
        .height(60.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (h in 0 until 24) {
            val frac = (hourly.getOrNull(h) ?: 0).toFloat() / maxVal
            Box(modifier = Modifier
                .weight(1f)
                .fillMaxHeight(frac)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}
