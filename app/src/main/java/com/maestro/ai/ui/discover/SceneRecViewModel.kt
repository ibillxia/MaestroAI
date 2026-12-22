package com.maestro.ai.ui.discover

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maestro.ai.ai.AudioAnalyzer
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.LocationWeatherHelper
import com.maestro.ai.ai.SceneMusicRecommender
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Scene recommendation state/logic. Camera preview binding and
 * permission launchers stay in the screen; the analysis loop,
 * model client and results live here so they survive rotation.
 */
class SceneRecViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val isAnalyzing: Boolean = false,
        val sceneText: String = "",
        val sceneMood: String = "",
        val sceneKeywords: List<String> = emptyList(),
        val recommendedSongs: List<Song> = emptyList(),
        val isModelLoading: Boolean = false,
        val isSceneProcessing: Boolean = false,
        val statusText: String = S.tapToStart,
        val errorText: String? = null,
        val locationWeatherText: String = "",
        val currentCity: String = "",
        val currentWeather: String = "",
        val manualQuery: String = "",
        val showManualInput: Boolean = false,
        val modelAvailable: Boolean = false
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val gemmaClient = Gemma4Client()
    private val audioAnalyzer = AudioAnalyzer(application)
    private val locationWeatherHelper = LocationWeatherHelper(application)
    private val recommender = SceneMusicRecommender()

    @Volatile
    private var latestBitmap: Bitmap? = null
    private var analyzeJob: Job? = null

    init {
        val dir = PrefsManager.modelDir.ifBlank { null }
        _uiState.update {
            it.copy(
                modelAvailable =
                    Gemma4Client.isModelAvailable(isE4B = false, context = application, customDir = dir) ||
                        Gemma4Client.isModelAvailable(isE4B = true, context = application, customDir = dir)
            )
        }
    }

    fun onNewBitmap(bitmap: Bitmap) {
        latestBitmap?.takeIf { !it.isRecycled }?.recycle()
        latestBitmap = bitmap
    }

    fun refreshLocationWeather() {
        viewModelScope.launch {
            val info = locationWeatherHelper.getLocationWeather()
            if (info != null) {
                _uiState.update {
                    it.copy(currentCity = info.city, currentWeather = info.weather,
                        locationWeatherText = info.description)
                }
            }
        }
    }

    fun toggleManualInput() {
        _uiState.update { it.copy(showManualInput = !it.showManualInput) }
    }

    fun onManualQueryChange(value: String) {
        _uiState.update { it.copy(manualQuery = value) }
    }

    fun searchManual() {
        val query = _uiState.value.manualQuery
        if (query.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSceneProcessing = true, statusText = S.searching) }
            val result = recommender.recommendFromText(query)
            _uiState.update {
                it.copy(sceneText = result.scene, sceneKeywords = result.keywords,
                    recommendedSongs = result.songs, isSceneProcessing = false,
                    statusText = S.foundSongs(result.songs.size))
            }
        }
    }

    fun startAnalysis(audioGranted: Boolean, locationGranted: Boolean) {
        if (!_uiState.value.modelAvailable) {
            _uiState.update { it.copy(showManualInput = true, statusText = S.noModelHint) }
            return
        }
        val context = getApplication<Application>()
        _uiState.update {
            it.copy(isAnalyzing = true, isModelLoading = true,
                statusText = S.modelLoading, errorText = null)
        }
        viewModelScope.launch {
            try {
                val dir = PrefsManager.modelDir.ifBlank { null }
                val useFull = Gemma4Client.isModelAvailable(isE4B = true, context = context, customDir = dir)
                gemmaClient.initModel(context = context, useFull = useFull, customModelDir = dir,
                    isEnglish = PrefsManager.isEnglish)
                _uiState.update { it.copy(isModelLoading = false, statusText = S.modelReady) }

                if (locationGranted) refreshLocationWeather()

                analyzeJob = viewModelScope.launch {
                    while (isActive && _uiState.value.isAnalyzing) {
                        val bitmap = latestBitmap
                        if (bitmap != null && !bitmap.isRecycled) {
                            _uiState.update { it.copy(isSceneProcessing = true) }
                            val audioCtx = try {
                                if (audioGranted) audioAnalyzer.analyze() else null
                            } catch (e: Exception) { null }

                            try {
                                val result = gemmaClient.analyzeScene(
                                    bitmap, audioCtx?.description,
                                    _uiState.value.locationWeatherText.ifBlank { null })
                                val sceneResult = recommender.recommend(result)
                                _uiState.update {
                                    it.copy(sceneText = sceneResult.scene, sceneMood = sceneResult.mood,
                                        sceneKeywords = sceneResult.keywords,
                                        recommendedSongs = sceneResult.songs,
                                        statusText = if (sceneResult.songs.isNotEmpty())
                                            S.foundSongs(sceneResult.songs.size) else S.searching)
                                }
                            } catch (e: Exception) {
                                Log.e("Discover", "Analysis error: ${e.message}")
                                _uiState.update {
                                    it.copy(statusText = "分析出错: ${e.message?.take(30)}")
                                }
                            }
                            _uiState.update { it.copy(isSceneProcessing = false) }
                        }
                        delay(5000)
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isModelLoading = false, isAnalyzing = false, errorText = e.message,
                        statusText = "模型加载失败: ${e.message?.take(40)}")
                }
            }
        }
    }

    fun stopAnalysis() {
        _uiState.update { it.copy(isAnalyzing = false, statusText = S.analysisStopped) }
        analyzeJob?.cancel()
        analyzeJob = null
        viewModelScope.launch { gemmaClient.releaseSafely() }
    }

    fun play(song: Song, playlist: List<Song>) = MusicPlayerManager.play(song, playlist)

    override fun onCleared() {
        analyzeJob?.cancel()
        gemmaClient.releaseIfIdle()
    }
}
