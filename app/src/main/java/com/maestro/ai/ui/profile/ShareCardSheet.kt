package com.maestro.ai.ui.profile

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.ai.ShareCardRenderer
import com.maestro.ai.data.S
import com.maestro.ai.data.model.WeeklyReport
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareCardSheet(report: WeeklyReport, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 16f)
                .drawWithContent {
                    graphicsLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(graphicsLayer)
                }
            ) {
                ShareCardContent(report)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val uri = ShareCardRenderer.renderToPng(context, graphicsLayer)
                            val ok = ShareCardRenderer.saveToGallery(context, uri)
                            Toast.makeText(
                                context,
                                if (ok) S.savedToGallery else S.savedToGalleryFailed,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(S.saveToGallery) }
                Button(
                    onClick = {
                        scope.launch {
                            val uri = ShareCardRenderer.renderToPng(context, graphicsLayer)
                            ShareCardRenderer.launchShare(context, uri)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(S.shareWeeklyReport) }
            }
        }
    }
}

@Composable
private fun ShareCardContent(report: WeeklyReport) {
    Box(modifier = Modifier
        .fillMaxSize()
        .background(brush = keywordGradient(report.keyword))
    ) {
        Column(modifier = Modifier.padding(28.dp).fillMaxSize()) {
            Text(S.shareCardWatermark, color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(S.shareCardLogoSubtitle, color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp)
            Text(S.weekRange(report.weekStart, report.weekEnd),
                color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)

            Spacer(Modifier.weight(0.4f))

            Text(S.weekKeyword, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            Text(
                if (report.keyword.isNotBlank()) "「${report.keyword}」" else "—",
                color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold
            )
            val hours = report.totalDurationMs / 3_600_000L
            val mins = (report.totalDurationMs / 60_000L) % 60
            Text("${report.totalPlays} · ${hours}h ${mins}m" +
                (report.deltaVsLastWeek?.let {
                    if (it.playsDeltaPct >= 0) " · ↑${it.playsDeltaPct}%"
                    else " · ↓${-it.playsDeltaPct}%"
                } ?: ""),
                color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp)

            Spacer(Modifier.height(20.dp))
            Text(S.weekTopSongs, color = Color.White.copy(alpha = 0.6f),
                fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            report.topSongs.take(3).forEachIndexed { i, s ->
                Text("${i + 1}. ${s.song.name} — ${s.song.artist}  · ${s.playCount}",
                    color = Color.White, fontSize = 12.sp)
            }

            Spacer(Modifier.height(10.dp))
            Text(S.weekTopArtists, color = Color.White.copy(alpha = 0.6f),
                fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text(report.topArtists.take(3).joinToString(" · ") { it.artist },
                color = Color.White, fontSize = 12.sp)

            if (report.topGenres.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(S.weekTopGenres, color = Color.White.copy(alpha = 0.6f),
                    fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                val total = report.topGenres.sumOf { it.count }.coerceAtLeast(1)
                Text(report.topGenres.take(3).joinToString(" · ") {
                    "${it.name} ${it.count * 100 / total}%"
                }, color = Color.White, fontSize = 12.sp)
            }

            Spacer(Modifier.weight(1f))
            Text("${S.shareCardWatermark} · ${S.shareCardLogoSubtitle}",
                color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp)
        }
    }
}

private fun keywordGradient(keyword: String): Brush {
    val k = keyword.lowercase()
    val palette = when {
        listOf("深夜","late","night","quiet","安静").any { k.contains(it) } ->
            listOf(Color(0xFF1A1A2E), Color(0xFF16213E))
        listOf("清晨","morning","sunrise").any { k.contains(it) } ->
            listOf(Color(0xFFFFB347), Color(0xFFFF7A45))
        listOf("运动","workout","激动","energetic").any { k.contains(it) } ->
            listOf(Color(0xFFFF6E7F), Color(0xFFBFE9FF))
        else -> listOf(Color(0xFFA78BFA), Color(0xFF60A5FA))
    }
    return Brush.linearGradient(palette)
}
