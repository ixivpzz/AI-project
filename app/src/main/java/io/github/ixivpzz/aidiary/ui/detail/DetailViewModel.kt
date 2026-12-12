package io.github.ixivpzz.aidiary.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface DetailEvent {
    data object Deleted : DetailEvent
}

data class DetailUiState(
    val isLoading: Boolean = true,
    val diary: DiaryWithAssets? = null,
    val isEditing: Boolean = false,
    val editTitle: String = "",
    val editBodyMd: String = "",
    val editMood: DiaryMood = DiaryMood.NEUTRAL,
    val showDeleteDialog: Boolean = false,
    val isSaving: Boolean = false,
    val isDeleting: Boolean = false,
    val errorMessage: String? = null
)

class DetailViewModel(
    private val diaryId: String,
    private val diaryRepository: DiaryRepository,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {
    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<DetailEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<DetailEvent> = _events.asSharedFlow()

    init {
        observeDiary()
    }

    fun enterEditMode() {
        val entry = _uiState.value.diary?.entry ?: return
        _uiState.update { state ->
            state.copy(
                isEditing = true,
                editTitle = entry.title.orEmpty(),
                editBodyMd = entry.bodyMd,
                editMood = entry.mood ?: DiaryMood.NEUTRAL,
                errorMessage = null
            )
        }
    }

    fun cancelEdit() {
        _uiState.update { state ->
            state.copy(
                isEditing = false,
                errorMessage = null
            )
        }
    }

    fun updateEditTitle(title: String) {
        _uiState.update { it.copy(editTitle = title, errorMessage = null) }
    }

    fun updateEditBodyMd(bodyMd: String) {
        _uiState.update { it.copy(editBodyMd = bodyMd, errorMessage = null) }
    }

    fun updateEditMood(mood: DiaryMood) {
        _uiState.update { it.copy(editMood = mood) }
    }

    fun saveEdits() {
        val state = _uiState.value
        val currentEntry = state.diary?.entry
        val trimmedBody = state.editBodyMd.trim()
        when {
            currentEntry == null || state.isSaving -> Unit
            trimmedBody.isEmpty() -> _uiState.update { it.copy(errorMessage = "日记正文不能为空") }
            else -> persistEditedDiary(currentEntry, state, trimmedBody)
        }
    }

    private fun persistEditedDiary(currentEntry: DiaryEntry, state: DetailUiState, trimmedBody: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            val updatedEntry = currentEntry.copy(
                title = state.editTitle.trim().ifEmpty { null },
                bodyMd = trimmedBody,
                mood = state.editMood,
                status = DiaryStatus.EDITED,
                updatedAt = clockMillis()
            )
            diaryRepository.upsertDiary(updatedEntry)
            _uiState.update { latest ->
                latest.copy(
                    isSaving = false,
                    isEditing = false,
                    diary = latest.diary?.copy(entry = updatedEntry)
                )
            }
        }
    }

    fun requestDelete() {
        _uiState.update { it.copy(showDeleteDialog = true) }
    }

    fun dismissDelete() {
        _uiState.update { it.copy(showDeleteDialog = false) }
    }

    fun confirmDelete() {
        if (_uiState.value.isDeleting) return
        viewModelScope.launch {
            _uiState.update { it.copy(showDeleteDialog = false, isDeleting = true) }
            diaryRepository.deleteDiary(diaryId)
            _events.emit(DetailEvent.Deleted)
        }
    }

    private fun observeDiary() {
        viewModelScope.launch {
            diaryRepository.observeDiary(diaryId).collect { diary ->
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        diary = diary
                    )
                }
            }
        }
    }
}
