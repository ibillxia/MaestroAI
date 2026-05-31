package com.maestro.ai.ui.profile

import android.content.Intent
import android.os.Build
import android.os.Environment
import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.StoragePathUtil
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.repository.LocalMusicScanner
import com.maestro.ai.data.repository.MusicRepository
import com.maestro.ai.player.MusicPlayerManager
import com.maestro.ai.ui.recommend.SongRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun ProfileScreen() {
    val context = LocalContext.current
    val history by MusicPlayerManager.historySongs.collectAsState()
    val scope = rememberCoroutineScope()

    // Audio permission for local scanning
    val audioPermission = if (Build.VERSION.SDK_INT >= 33) {
        rememberPermissionState(Manifest.permission.READ_MEDIA_AUDIO)
    } else {
        rememberPermissionState(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    var showApiInfo by remember { mutableStateOf(false) }
    var showApiKeyInput by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf(PrefsManager.lastFmApiKey) }
    var currentLanguage by remember { mutableStateOf(PrefsManager.language) }

    // Local music state
    var localSongCount by remember { mutableIntStateOf(LocalMusicScanner.getCachedCount()) }
    var lastScanTime by remember { mutableLongStateOf(LocalMusicScanner.getLastScanTime()) }
    var isScanning by remember { mutableStateOf(false) }
    var showLocalSongs by remember { mutableStateOf(false) }
    var localSongs by remember { mutableStateOf(LocalMusicScanner.getCached()) }

    // ─── Model settings state (persisted via PrefsManager) ───
    var showModelSettings by remember { mutableStateOf(false) }
    var customModelDir by remember { mutableStateOf(PrefsManager.modelDir) }
    var foundModels by remember(customModelDir) {
        mutableStateOf(
            if (customModelDir.isNotBlank()) StoragePathUtil.listModelFiles(customModelDir)
            else emptyList()
        )
    }
    var modelAvailable by remember(customModelDir) {
        mutableStateOf(
            Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = customModelDir.ifBlank { null })
                || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = customModelDir.ifBlank { null })
        )
    }

    // MANAGE_EXTERNAL_STORAGE (Android 11+)
    var hasAllFileAccess by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
            else true
        )
    }

    val manageStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            hasAllFileAccess = Environment.isExternalStorageManager()
            if (customModelDir.isNotBlank()) {
                foundModels = StoragePathUtil.listModelFiles(customModelDir)
                val dir = customModelDir.ifBlank { null }
                modelAvailable = Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = dir)
                    || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = dir)
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(treeUri, takeFlags)
        val filePath = StoragePathUtil.treeUriToFilePath(treeUri)
        if (filePath != null) {
            customModelDir = filePath
            PrefsManager.modelDir = filePath
            foundModels = StoragePathUtil.listModelFiles(filePath)
            val dir = filePath
            modelAvailable = Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = dir)
                || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = dir)
        } else {
            Toast.makeText(context, "无法解析路径，请手动输入", Toast.LENGTH_SHORT).show()
        }
    }

    fun applyModelDir(path: String) {
        val trimmed = path.trim()
        customModelDir = trimmed
        PrefsManager.modelDir = trimmed
        foundModels = if (trimmed.isNotBlank()) StoragePathUtil.listModelFiles(trimmed) else emptyList()
        val dir = trimmed.ifBlank { null }
        modelAvailable = Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = dir)
            || Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = dir)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        // Header
        item {
            Text(S.profileTitle, style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp))
        }

        // User info card
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AccountCircle, null, modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("MaestroAI User", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("AI-powered music experience", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // ─── Settings section ───
        item {
            Spacer(Modifier.height(16.dp))
            Text(S.settings, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }

        // ━━━ Language ━━━
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Language, null, modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(S.language, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(
                            selected = currentLanguage == "zh",
                            onClick = { currentLanguage = "zh"; PrefsManager.language = "zh" },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) { Text("中文", fontSize = 13.sp) }
                        SegmentedButton(
                            selected = currentLanguage == "en",
                            onClick = { currentLanguage = "en"; PrefsManager.language = "en" },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) { Text("English", fontSize = 13.sp) }
                    }
                }
            }
        }

        // ━━━ Gemma 4 Model Settings ━━━
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { showModelSettings = !showModelSettings }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Memory, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(S.modelSettings, style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                if (modelAvailable) S.modelReady2 else S.modelNotFound,
                                style = MaterialTheme.typography.bodySmall, fontSize = 11.sp,
                                color = if (modelAvailable) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error
                            )
                        }
                        Icon(
                            if (showModelSettings) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }

                    if (showModelSettings) {
                        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                            Text("模型文件搜索路径 (按优先级):",
                                style = MaterialTheme.typography.bodySmall, fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text("1. 自定义目录 (下方配置)", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("2. App 内部存储: filesDir/models/", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("3. ADB 路径: /data/local/tmp/", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)

                            Spacer(Modifier.height(12.dp))

                            // 「所有文件访问」权限提示 (Android 11+)
                            if (!hasAllFileAccess && customModelDir.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                        .background(Color(0xFFC62828).copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                val intent = Intent(
                                                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
                                                ).apply { data = android.net.Uri.parse("package:${context.packageName}") }
                                                manageStorageLauncher.launch(intent)
                                            }
                                        }
                                        .padding(10.dp)
                                ) {
                                    Icon(Icons.Filled.Warning, null, tint = Color(0xFFC62828),
                                        modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(S.allFileAccessNeeded,
                                            fontSize = 11.sp, color = Color(0xFFC62828), fontWeight = FontWeight.Medium)
                                        Text(S.allFileAccessDesc,
                                            fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text("GO", fontSize = 10.sp, color = Color(0xFFC62828), fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            Text("自定义模型目录:", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(4.dp))

                            // Current path display + found models
                            if (customModelDir.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                                        .padding(10.dp)
                                ) {
                                    Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(customModelDir, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f), maxLines = 2)
                                }
                                Spacer(Modifier.height(6.dp))
                                if (foundModels.isNotEmpty()) {
                                    Text("找到 ${foundModels.size} 个模型文件:",
                                        fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                                    foundModels.forEach { file ->
                                        Text("  ${file.name} (${file.length() / 1024 / 1024}MB)",
                                            fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                } else {
                                    Text("该目录下未找到 .litertlm 模型文件",
                                        fontSize = 10.sp, color = MaterialTheme.colorScheme.error)
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            // Manual input
                            OutlinedTextField(
                                value = customModelDir,
                                onValueChange = { customModelDir = it },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("/storage/emulated/0/Download/models",
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)) },
                                textStyle = MaterialTheme.typography.bodySmall,
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp)
                            )
                            Spacer(Modifier.height(8.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { folderPickerLauncher.launch(null) },
                                    shape = RoundedCornerShape(50)) {
                                    Icon(Icons.Filled.FolderOpen, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(S.browse, fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { applyModelDir(customModelDir) },
                                    shape = RoundedCornerShape(50)) {
                                    Text(S.detectModel, fontSize = 12.sp)
                                }
                                if (customModelDir.isNotBlank()) {
                                    OutlinedButton(onClick = { applyModelDir("") },
                                        shape = RoundedCornerShape(50)) {
                                        Text(S.clear, fontSize = 12.sp)
                                    }
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Text("支持: gemma-4-E2B-it.litertlm (~2.6GB) 或 gemma-4-E4B-it.litertlm (~3.6GB)",
                                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                        }
                    }
                }
            }
        }

        // ━━━ Last.fm API Key ━━━
        item {
            SettingsItem(
                icon = Icons.Filled.Key,
                title = "Last.fm API Key",
                subtitle = if (PrefsManager.lastFmApiKey.isNotBlank())
                    "已配置 (${PrefsManager.lastFmApiKey.take(8)}...)" else "未配置 — 配置后可获取排行榜数据",
                onClick = { showApiKeyInput = !showApiKeyInput }
            )
        }

        if (showApiKeyInput) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Last.fm API Key", style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(4.dp))
                        Text("在 last.fm/api/account/create 申请免费 API Key",
                            style = MaterialTheme.typography.bodySmall, fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = apiKeyInput, onValueChange = { apiKeyInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("粘贴你的 API Key...", fontSize = 13.sp) },
                            singleLine = true, shape = RoundedCornerShape(8.dp),
                            textStyle = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val key = apiKeyInput.trim()
                                PrefsManager.lastFmApiKey = key
                                MusicRepository.lastFmApiKey = key
                                showApiKeyInput = false
                                Toast.makeText(context, "API Key 已保存", Toast.LENGTH_SHORT).show()
                            }, shape = RoundedCornerShape(50)) { Text(S.save, fontSize = 13.sp) }
                            if (PrefsManager.lastFmApiKey.isNotBlank()) {
                                OutlinedButton(onClick = {
                                    apiKeyInput = ""
                                    PrefsManager.lastFmApiKey = ""
                                    MusicRepository.lastFmApiKey = ""
                                    showApiKeyInput = false
                                }, shape = RoundedCornerShape(50)) { Text(S.clear, fontSize = 13.sp) }
                            }
                        }
                    }
                }
            }
        }

        // ━━━ API source info ━━━
        item {
            SettingsItem(icon = Icons.Filled.Cloud, title = S.musicSource,
                subtitle = "Last.fm + iTunes + Deezer", onClick = { showApiInfo = !showApiInfo })
        }

        if (showApiInfo) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("数据来源说明", style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(8.dp))
                        ApiInfoRow("排行榜/分类", "Last.fm Chart & Tag API")
                        ApiInfoRow("搜索/试听", "iTunes Search API (Apple)")
                        ApiInfoRow("备选搜索", "Deezer API")
                        ApiInfoRow("播放", "30秒试听片段 (Preview)")
                        ApiInfoRow("天气", "wttr.in (免费)")
                    }
                }
            }
        }

        // ━━━ Local Music ━━━
        item {
            Spacer(Modifier.height(16.dp))
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.LibraryMusic, null, modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(S.localMusic, style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            if (localSongCount > 0) {
                                Text("$localSongCount ${S.localSongCount}", fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        if (!audioPermission.status.isGranted) {
                            TextButton(onClick = { audioPermission.launchPermissionRequest() }) {
                                Text(S.grantAudioPermission, fontSize = 11.sp)
                            }
                        } else {
                            Button(
                                onClick = {
                                    isScanning = true
                                    scope.launch {
                                        val songs = withContext(Dispatchers.IO) {
                                            LocalMusicScanner.scan(context)
                                        }
                                        localSongs = songs
                                        localSongCount = songs.size
                                        lastScanTime = System.currentTimeMillis()
                                        isScanning = false
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                enabled = !isScanning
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
                        val timeStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                            .format(Date(lastScanTime))
                        Text("${S.lastScanTime}: $timeStr", fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                    } else if (audioPermission.status.isGranted) {
                        Spacer(Modifier.height(6.dp))
                        Text(S.neverScanned, fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                    }

                    // Show/hide local songs toggle
                    if (localSongCount > 0) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { showLocalSongs = !showLocalSongs }) {
                            Text(
                                if (showLocalSongs) {
                                    if (PrefsManager.isEnglish) "Hide local songs" else "收起本地歌曲"
                                } else {
                                    if (PrefsManager.isEnglish) "Show local songs ($localSongCount)" else "展开本地歌曲 ($localSongCount)"
                                },
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        // Local songs list
        if (showLocalSongs && localSongs.isNotEmpty()) {
            itemsIndexed(localSongs.take(100)) { index, song ->
                SongRow(song = song, index = index + 1) {
                    MusicPlayerManager.play(song, localSongs)
                }
            }
        }

        // ━━━ Recent history ━━━
        item {
            Spacer(Modifier.height(24.dp))
            Text(S.recentPlays, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }

        if (history.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.MusicNote, null, modifier = Modifier.size(36.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                        Spacer(Modifier.height(8.dp))
                        Text(S.noHistory, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                    }
                }
            }
        } else {
            itemsIndexed(history) { index, song ->
                SongRow(song = song, index = index + 1) {
                    MusicPlayerManager.play(song, history)
                }
            }
        }
    }
}

@Composable
private fun ApiInfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SettingsItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String, subtitle: String, onClick: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().clickable { onClick() }
        .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp))
    }
}
