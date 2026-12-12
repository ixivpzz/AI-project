package io.github.ixivpzz.aidiary.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.PresetObservers
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import io.github.ixivpzz.aidiary.domain.usecase.RewriteDiaryOutcome
import io.github.ixivpzz.aidiary.domain.usecase.RewriteDiaryVersionUseCase
import kotlinx.coroutines.Job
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

    data class SwitchDiary(val diaryId: String) : DetailEvent
}

data class DetailUiState(
    val isLoading: Boolean = true,
    val diary: DiaryWithAssets? = null,
    val observer: Observer? = null,
    val availableObservers: List<Observer> = emptyList(),
    val versionGroup: List<DiaryWithAssets> = emptyList(),
    val observerNamesById: Map<String, String> = emptyMap(),
    val showPersonaDialog: Boolean = false,
    val isRewriting: Boolean = false,
    val rewriteErrorMessage: String? = null,
    val sensitiveDayBannerDismissed: Boolean = false,
    val isEditing: Boolean = false,
    val editTitle: String = "",
    val editBodyMd: String = "",
    val editMood: DiaryMood = DiaryMood.NEUTRAL,
    val showDeleteDialog: Boolean = false,
    val isSaving: Boolean = false,
    val isDeleting: Boolean = false,
    val errorMessage: String? = null
) {
    val isObserverDiary: Boolean
        get() = diary?.entry?.let { it.perspective != Perspective.FIRST || it.observerId != null } == true

    val showSensitiveDayNotice: Boolean
        get() = !sensitiveDayBannerDismissed &&
            !isEditing &&
            diary?.entry?.mood == DiaryMood.SAD &&
            isObserverDiary &&
            diary.entry.observerId != PresetObservers.ID_UNIT_07
}

class DetailViewModel(
    private val diaryId: String,
    private val diaryRepository: DiaryRepository,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val observerRepository: ObserverRepository? = null,
    private val rewriteDiaryVersionUseCase: RewriteDiaryVersionUseCase? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<DetailEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<DetailEvent> = _events.asSharedFlow()

    private var versionGroupJob: Job? = null
    private var observedRootId: String? = null

    init {
        observeObservers()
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
            else -> viewModelScope.launch {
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

    fun openPersonaDialog() {
        if (_uiState.value.observer != null) {
            _uiState.update { it.copy(showPersonaDialog = true) }
        }
    }

    fun dismissPersonaDialog() {
        _uiState.update { it.copy(showPersonaDialog = false) }
    }

    fun dismissSensitiveDayBanner() {
        _uiState.update { it.copy(sensitiveDayBannerDismissed = true) }
    }

    fun dismissRewriteError() {
        _uiState.update { it.copy(rewriteErrorMessage = null) }
    }

    fun rewriteAsFirstPerson() {
        performRewrite(dismissSensitiveBanner = false) { rewriter, diary ->
            rewriter.rewriteAsFirstPerson(diary)
        }
    }

    fun rewriteAsRecordMode() {
        performRewrite(dismissSensitiveBanner = true) { rewriter, diary ->
            rewriter.rewriteWithObserverId(diary, PresetObservers.ID_UNIT_07)
        }
    }

    fun rewriteWithObserver(observerId: String) {
        performRewrite(dismissSensitiveBanner = false) { rewriter, diary ->
            rewriter.rewriteWithObserverId(diary, observerId)
        }
    }

    private fun performRewrite(
        dismissSensitiveBanner: Boolean,
        action: suspend (RewriteDiaryVersionUseCase, DiaryWithAssets) -> RewriteDiaryOutcome
    ) {
        val state = _uiState.value
        val currentDiary = state.diary
        val rewriter = rewriteDiaryVersionUseCase
        if (currentDiary != null && rewriter != null && !state.isRewriting) {
            viewModelScope.launch {
                _uiState.update { it.copy(isRewriting = true, rewriteErrorMessage = null) }
                when (val outcome = action(rewriter, currentDiary)) {
                    is RewriteDiaryOutcome.Success -> {
                        _uiState.update { latest ->
                            latest.copy(
                                isRewriting = false,
                                sensitiveDayBannerDismissed =
                                latest.sensitiveDayBannerDismissed || dismissSensitiveBanner
                            )
                        }
                        _events.emit(DetailEvent.SwitchDiary(outcome.rewrittenDiary.entry.id))
                    }
                    is RewriteDiaryOutcome.Failure -> {
                        _uiState.update { it.copy(isRewriting = false, rewriteErrorMessage = outcome.userMessage) }
                    }
                }
            }
        }
    }

    private fun observeObservers() {
        val repo = observerRepository ?: return
        viewModelScope.launch {
            repo.observeAll().collect { observers ->
                val namesById = observers.associate { it.id to it.name }
                _uiState.update { state ->
                    val resolvedObserver = state.diary?.entry?.observerId?.let { id ->
                        observers.firstOrNull { it.id == id }
                    }
                    state.copy(
                        observer = resolvedObserver,
                        availableObservers = observers,
                        observerNamesById = namesById
                    )
                }
            }
        }
    }

    private fun observeDiary() {
        viewModelScope.launch {
            diaryRepository.observeDiary(diaryId).collect { diary ->
                val resolvedObserver = diary?.entry?.observerId?.let { id ->
                    observerRepository?.getById(id)
                }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        diary = diary,
                        observer = resolvedObserver ?: state.observer?.takeIf { it.id == diary?.entry?.observerId }
                    )
                }
                if (diary != null) {
                    subscribeVersionGroup(diary.entry.id, diary.entry.sourceDiaryId)
                }
            }
        }
    }

    private fun subscribeVersionGroup(entryId: String, sourceDiaryId: String?) {
        val rootId = sourceDiaryId ?: entryId
        if (observedRootId == rootId && versionGroupJob != null) return
        observedRootId = rootId
        versionGroupJob?.cancel()
        versionGroupJob = viewModelScope.launch {
            diaryRepository.observeVersionGroup(entryId, sourceDiaryId).collect { versions ->
                _uiState.update { it.copy(versionGroup = versions) }
            }
        }
    }
}
