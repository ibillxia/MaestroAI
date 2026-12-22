package com.maestro.ai.ui.profile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maestro.ai.ai.WeeklyReportGenerator
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.WeeklyReport
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HistoryFilter { All, ThisWeek, LastWeek }

class RecentPlaysViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val entries: List<PlayHistoryEntry> = PrefsManager.loadPlayHistoryV2(),
        val filter: HistoryFilter = HistoryFilter.All,
        val thisWeekReport: WeeklyReport? = null,
        val weekStart: Long = WeeklyReportGenerator.currentWeekStart()
    ) {
        val weekEnd: Long get() = weekStart + 7L * 24 * 3600 * 1000L
        val filteredEntries: List<PlayHistoryEntry>
            get() = when (filter) {
                HistoryFilter.All -> entries
                HistoryFilter.ThisWeek ->
                    entries.filter { !it.isLegacy && it.playedAt in weekStart until weekEnd }
                HistoryFilter.LastWeek ->
                    entries.filter {
                        !it.isLegacy && it.playedAt in (weekStart - 7L * 24 * 3600 * 1000L) until weekStart
                    }
            }
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        val weekStart = _uiState.value.weekStart
        _uiState.update {
            it.copy(thisWeekReport = PrefsManager.loadWeeklyReports()[weekStart])
        }
        viewModelScope.launch {
            val report = WeeklyReportGenerator.generate(application, weekStart)
            _uiState.update { it.copy(thisWeekReport = report) }
        }
    }

    fun setFilter(filter: HistoryFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun playEntry(entry: PlayHistoryEntry, filtered: List<PlayHistoryEntry>) {
        MusicPlayerManager.play(entry.song, filtered.map { it.song })
    }
}
