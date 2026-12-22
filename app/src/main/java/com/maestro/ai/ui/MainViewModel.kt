package com.maestro.ai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val playerState = MusicPlayerManager.state

    private val _showFullPlayer = MutableStateFlow(false)
    val showFullPlayer: StateFlow<Boolean> = _showFullPlayer.asStateFlow()

    init {
        MusicPlayerManager.init(application)
    }

    fun setShowFullPlayer(show: Boolean) {
        _showFullPlayer.update { show }
    }
}
