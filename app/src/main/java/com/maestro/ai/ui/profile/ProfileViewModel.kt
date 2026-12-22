package com.maestro.ai.ui.profile

import androidx.lifecycle.ViewModel
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.repository.LocalMusicScanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class ProfileViewModel : ViewModel() {

    data class UiState(
        val localCount: Int = 0,
        val historyCount: Int = 0
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init { refresh() }

    fun refresh() {
        _uiState.update {
            it.copy(
                localCount = LocalMusicScanner.getCachedCount(),
                historyCount = PrefsManager.loadPlayHistoryV2().size
            )
        }
    }
}
