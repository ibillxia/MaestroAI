package com.maestro.ai.ui.profile

import android.content.Intent
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.maestro.ai.ai.BackendPreference
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.StoragePathUtil
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.repository.MusicRepository
import com.maestro.ai.ui.theme.springClick

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    var showApiInfo by remember { mutableStateOf(false) }
    var showApiKeyInput by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf(PrefsManager.lastFmApiKey) }
    var currentLanguage by remember { mutableStateOf(PrefsManager.language) }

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

    var hasAllFileAccess by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
            else true
        )
    }

    var backendChoice by remember { mutableStateOf(BackendPreference.from(PrefsManager.gemmaBackend)) }
    var gpuBroken by remember { mutableStateOf(Gemma4Client.isGpuMarkedBroken()) }
    var debugEnabled by remember { mutableStateOf(PrefsManager.debugMode) }
    var showSourceSettings by remember { mutableStateOf(false) }
    var wikiHostInput by remember { mutableStateOf(PrefsManager.wikipediaHost) }
    var wikiHostSaved by remember { mutableStateOf(false) }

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.settingsPageTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)
        ) {
            // ━━━ Language ━━━
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = MaterialTheme.shapes.medium,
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

            // ━━━ Debug mode ━━━
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.BugReport, null, modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(S.debugMode, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Text(S.debugModeDesc, style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = debugEnabled,
                                onCheckedChange = { debugEnabled = it; PrefsManager.debugMode = it }
                            )
                        }
                        if (debugEnabled) {
                            Text(
                                S.debugModeHint,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                            )
                        }
                    }
                }
            }

            // ━━━ Song background sources ━━━
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .springClick(onClick = { showSourceSettings = !showSourceSettings })
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Language, null, tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(S.wikiMirror, style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                Text(S.wikiMirrorDesc, style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(
                                if (showSourceSettings) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp))
                        }

                        if (showSourceSettings) {
                            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                                OutlinedTextField(
                                    value = wikiHostInput,
                                    onValueChange = { wikiHostInput = it; wikiHostSaved = false },
                                    placeholder = { Text(S.wikiMirrorPlaceholder, fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    textStyle = MaterialTheme.typography.bodySmall
                                )
                                Spacer(Modifier.height(8.dp))
                                Button(onClick = {
                                    PrefsManager.wikipediaHost = wikiHostInput
                                    // The repository caches one client per host, so the
                                    // in-memory override makes this live without a restart.
                                    MusicRepository.wikipediaHost =
                                        wikiHostInput.trim().takeIf { it.isNotBlank() }
                                    wikiHostSaved = true
                                }) { Text(S.save) }
                                if (wikiHostSaved) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(S.wikiMirrorSaved, fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(S.wikiMirrorHint, fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                            }
                        }
                    }
                }
            }

            // ━━━ Gemma 4 Model Settings ━━━
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .springClick(onClick = { showModelSettings = !showModelSettings })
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
                                // ─── Inference backend ───
                                Text(S.backendTitle, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BackendPreference.entries.forEach { pref ->
                                        FilterChip(
                                            selected = backendChoice == pref,
                                            onClick = {
                                                backendChoice = pref
                                                PrefsManager.gemmaBackend = pref.storageKey
                                            },
                                            label = {
                                                Text(
                                                    when (pref) {
                                                        BackendPreference.AUTO -> S.backendAuto
                                                        BackendPreference.GPU -> S.backendGpu
                                                        BackendPreference.CPU -> S.backendCpu
                                                    },
                                                    fontSize = 12.sp
                                                )
                                            }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    when (backendChoice) {
                                        BackendPreference.AUTO -> S.backendAutoDesc
                                        BackendPreference.GPU -> S.backendGpuDesc
                                        BackendPreference.CPU -> S.backendCpuDesc
                                    },
                                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(S.backendHint, fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))

                                if (gpuBroken) {
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                                                RoundedCornerShape(8.dp))
                                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                                    ) {
                                        Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(S.backendGpuBroken, fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.weight(1f))
                                        TextButton(onClick = {
                                            Gemma4Client.resetGpuDetection()
                                            gpuBroken = false
                                        }) { Text(S.backendRedetect, fontSize = 10.sp) }
                                    }
                                }

                                Spacer(Modifier.height(12.dp))
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f))
                                Spacer(Modifier.height(12.dp))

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

                                if (!hasAllFileAccess && customModelDir.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                            .background(Color(0xFFC62828).copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                            .springClick(onClick = {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                    val intent = Intent(
                                                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
                                                    ).apply { data = android.net.Uri.parse("package:${context.packageName}") }
                                                    manageStorageLauncher.launch(intent)
                                                }
                                            })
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

                                OutlinedTextField(
                                    value = customModelDir,
                                    onValueChange = { customModelDir = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text("/storage/emulated/0/Download/models",
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)) },
                                    textStyle = MaterialTheme.typography.bodySmall,
                                    singleLine = true,
                                    shape = MaterialTheme.shapes.small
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
                SettingsItemRow(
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
                        shape = MaterialTheme.shapes.medium,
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
                                singleLine = true, shape = MaterialTheme.shapes.small,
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
                SettingsItemRow(icon = Icons.Filled.Cloud, title = S.musicSource,
                    subtitle = "Last.fm + iTunes + Deezer", onClick = { showApiInfo = !showApiInfo })
            }

            if (showApiInfo) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        shape = MaterialTheme.shapes.medium,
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
private fun SettingsItemRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String, subtitle: String, onClick: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().springClick(onClick = onClick)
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
