package com.maestro.ai.ui.profile

import android.app.Application
import android.os.Build
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.StoragePathUtil
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.repository.MusicRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * ViewModel for SettingsScreen (P1 ViewModel batch).
 *
 * Owns the settings state that used to live in `remember`:
 * language, model directory (+ detected model files /
 * availability), Last.fm API key input, all-files-access flag.
 * Pure UI toggles (which card is expanded) stay in the screen.
 * Persistence still goes through PrefsManager (DataStore-backed
 * settings, encrypted API key).
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val language: String = PrefsManager.language,
        val modelDirInput: String = PrefsManager.modelDir,
        val foundModels: List<File> = emptyList(),
        val modelAvailable: Boolean = false,
        val hasAllFileAccess: Boolean = true,
        val apiKeyInput: String = PrefsManager.lastFmApiKey,
        val hasApiKey: Boolean = PrefsManager.lastFmApiKey.isNotBlank()
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        refreshAllFileAccess()
        refreshModelStatus(_uiState.value.modelDirInput)
    }

    fun setLanguage(language: String) {
        PrefsManager.language = language
        _uiState.update { it.copy(language = language) }
    }

    fun onModelDirInputChange(value: String) {
        _uiState.update { it.copy(modelDirInput = value) }
        refreshModelStatus(value)
    }

    /** Persist the model directory and re-detect model files. */
    fun applyModelDir(path: String) {
        val trimmed = path.trim()
        PrefsManager.modelDir = trimmed
        _uiState.update { it.copy(modelDirInput = trimmed) }
        refreshModelStatus(trimmed)
    }

    fun refreshAllFileAccess() {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
        _uiState.update { it.copy(hasAllFileAccess = granted) }
        if (granted) refreshModelStatus(_uiState.value.modelDirInput)
    }

    fun onApiKeyInputChange(value: String) {
        _uiState.update { it.copy(apiKeyInput = value) }
    }

    fun saveApiKey() {
        val key = _uiState.value.apiKeyInput.trim()
        PrefsManager.lastFmApiKey = key
        MusicRepository.lastFmApiKey = key
        _uiState.update { it.copy(apiKeyInput = key, hasApiKey = key.isNotBlank()) }
    }

    fun clearApiKey() {
        PrefsManager.lastFmApiKey = ""
        MusicRepository.lastFmApiKey = ""
        _uiState.update { it.copy(apiKeyInput = "", hasApiKey = false) }
    }

    private fun refreshModelStatus(dir: String) {
        val context = getApplication<Application>()
        val customDir = dir.ifBlank { null }
        _uiState.update {
            it.copy(
                foundModels = if (dir.isNotBlank()) {
                    StoragePathUtil.listModelFiles(dir)
                } else {
                    emptyList()
                },
                modelAvailable =
                    Gemma4Client.isModelAvailable(isE4B = false, context = context, customDir = customDir) ||
                        Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = customDir)
            )
        }
    }
}
