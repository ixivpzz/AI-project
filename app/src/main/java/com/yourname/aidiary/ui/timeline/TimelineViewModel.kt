package com.yourname.aidiary.ui.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yourname.aidiary.core.time.DateUtils
import com.yourname.aidiary.domain.model.DiaryWithAssets
import com.yourname.aidiary.domain.repository.DiaryRepository
import com.yourname.aidiary.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class TimelineDateSection(val localDate: String, val displayDateZh: String, val diaries: List<DiaryWithAssets>)

data class TimelineUiState(
    val isLoading: Boolean = true,
    val sections: List<TimelineDateSection> = emptyList(),
    val isApiConfigured: Boolean = false
) {
    val isEmpty: Boolean
        get() = !isLoading && sections.isEmpty()
}

class TimelineViewModel(
    private val diaryRepository: DiaryRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(TimelineUiState())
    val uiState: StateFlow<TimelineUiState> = _uiState.asStateFlow()

    init {
        observeTimelineAndSettings()
    }

    private fun observeTimelineAndSettings() {
        val configuredFlow = settingsRepository.observeActiveConfig().map { config ->
            config != null && settingsRepository.hasApiKey(config.keyAlias)
        }
        viewModelScope.launch {
            combine(
                diaryRepository.observeTimeline(),
                configuredFlow
            ) { diaries, isConfigured ->
                TimelineUiState(
                    isLoading = false,
                    sections = groupByDateDescending(diaries),
                    isApiConfigured = isConfigured
                )
            }.collect { nextState ->
                _uiState.value = nextState
            }
        }
    }

    private fun groupByDateDescending(diaries: List<DiaryWithAssets>): List<TimelineDateSection> {
        if (diaries.isEmpty()) return emptyList()
        val grouped = diaries.groupBy { it.entry.localDate }
        return grouped.keys
            .sortedDescending()
            .map { date ->
                val sortedItems = grouped.getValue(date).sortedByDescending { it.entry.createdAt }
                TimelineDateSection(
                    localDate = date,
                    displayDateZh = DateUtils.formatDisplayDateZh(date),
                    diaries = sortedItems
                )
            }
    }
}
