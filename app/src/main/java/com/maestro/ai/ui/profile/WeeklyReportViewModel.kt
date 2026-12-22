package com.maestro.ai.ui.profile

import android.app.Application
import android.widget.Toast
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maestro.ai.ai.ShareCardRenderer
import com.maestro.ai.ai.WeeklyReportGenerator
import com.maestro.ai.data.S
import com.maestro.ai.data.model.WeeklyReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class WeeklyReportViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val weeks: List<Long> = WeeklyReportGenerator.availableWeekStarts(4),
        val selectedWeekStart: Long = 0L,
        val report: WeeklyReport? = null,
        val loading: Boolean = true,
        val showShareSheet: Boolean = false
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        selectWeek(_uiState.value.weeks.first())
    }

    fun selectWeek(weekStart: Long) {
        _uiState.update { it.copy(selectedWeekStart = weekStart, loading = true) }
        viewModelScope.launch {
            val report = WeeklyReportGenerator.generate(getApplication(), weekStart)
            // Ignore stale results if the user switched weeks meanwhile.
            if (_uiState.value.selectedWeekStart == weekStart) {
                _uiState.update { it.copy(report = report, loading = false) }
            }
        }
    }

    fun setShowShareSheet(show: Boolean) {
        _uiState.update { it.copy(showShareSheet = show) }
    }

    fun saveShareCard(graphicsLayer: GraphicsLayer) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            val uri = ShareCardRenderer.renderToPng(context, graphicsLayer)
            val ok = ShareCardRenderer.saveToGallery(context, uri)
            Toast.makeText(
                context,
                if (ok) S.savedToGallery else S.savedToGalleryFailed,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun shareShareCard(graphicsLayer: GraphicsLayer) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            val uri = ShareCardRenderer.renderToPng(context, graphicsLayer)
            ShareCardRenderer.launchShare(context, uri)
        }
    }
}
