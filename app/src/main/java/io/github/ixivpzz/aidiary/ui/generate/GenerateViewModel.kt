package io.github.ixivpzz.aidiary.ui.generate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ixivpzz.aidiary.core.media.MediaAccessLevel
import io.github.ixivpzz.aidiary.core.media.MediaPermissionHelper
import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.GenerationOutcome
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverGenerationOutcome
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.ScannedPhoto
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import io.github.ixivpzz.aidiary.domain.usecase.EnsurePresetObserversUseCase
import io.github.ixivpzz.aidiary.domain.usecase.GenerateDiaryUseCase
import io.github.ixivpzz.aidiary.domain.usecase.GenerateObserverDiaryUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ScanPhotosUseCase
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface GeneratePhase {
    data object Idle : GeneratePhase

    data object Generating : GeneratePhase

    data class Success(val diary: DiaryWithAssets, val highlights: List<String>) : GeneratePhase

    data class ParseFallback(
        val diaryId: String,
        val localDate: String,
        val editableTitle: String,
        val editableBody: String,
        val userMessage: String
    ) : GeneratePhase

    data class Error(val error: AppError, val draftDiaryId: String?) : GeneratePhase

    data class EmptyFacts(val observerName: String, val message: String) : GeneratePhase
}

sealed interface GenerateEvent {
    data class NavigateToDetail(val diaryId: String) : GenerateEvent
}

data class ObserverScopePreview(val visibleCount: Int, val droppedCount: Int, val hintMessage: String?)

data class GenerateUiState(
    val selectedDate: String,
    val groupedPhotos: Map<String, List<ScannedPhoto>> = emptyMap(),
    val deduplicatedCount: Int = 0,
    val isScanningPhotos: Boolean = false,
    val userHint: String = "",
    val mediaAccessLevel: MediaAccessLevel? = null,
    val mediaNoticeMessage: String? = null,
    val isApiConfigured: Boolean = false,
    val activeDraftId: String? = null,
    val availableObservers: List<Observer> = emptyList(),
    val selectedObserverId: String? = null,
    val selectedPlace: PlaceScope? = null,
    val showObserverPicker: Boolean = false,
    val phase: GeneratePhase = GeneratePhase.Idle
) {
    val currentDatePhotos: List<ScannedPhoto>
        get() = groupedPhotos[selectedDate].orEmpty()

    val isGenerating: Boolean
        get() = phase is GeneratePhase.Generating

    val selectedObserver: Observer?
        get() = selectedObserverId?.let { id -> availableObservers.firstOrNull { it.id == id } }
}

@Suppress("LongParameterList")
class GenerateViewModel(
    private val initialDiaryId: String?,
    private val scanPhotosUseCase: ScanPhotosUseCase,
    private val generateDiaryUseCase: GenerateDiaryUseCase,
    private val diaryRepository: DiaryRepository,
    private val settingsRepository: SettingsRepository,
    private val todayDateProvider: () -> String = { DateUtils.todayLocalDate() },
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val observerRepository: ObserverRepository? = null,
    private val ensurePresetObserversUseCase: EnsurePresetObserversUseCase? = null,
    private val generateObserverDiaryUseCase: GenerateObserverDiaryUseCase? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        GenerateUiState(
            selectedDate = todayDateProvider(),
            activeDraftId = initialDiaryId?.takeIf { it.isNotBlank() }
        )
    )
    val uiState: StateFlow<GenerateUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<GenerateEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<GenerateEvent> = _events.asSharedFlow()

    init {
        observeConfigStatus()
        observeObservers()
        loadDraftIfRequested()
    }

    fun onPhotosSelected(uris: List<String>) {
        if (uris.isEmpty() || _uiState.value.isGenerating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningPhotos = true) }
            try {
                val existingPhotos = _uiState.value.groupedPhotos.values.flatten()
                val existingUris = existingPhotos.map { it.uri }.toSet()
                val existingHashes = existingPhotos.mapNotNull { it.hash }.toSet()
                val trimmed = uris.map { it.trim() }.filter { it.isNotEmpty() }
                val alreadyAddedDuplicates = trimmed.count { it in existingUris }
                val freshUris = trimmed.filter { it !in existingUris }

                val result = scanPhotosUseCase.scanAndGroupByDate(
                    uris = freshUris,
                    existingHashes = existingHashes
                )
                val merged = mergeGroupedPhotos(
                    current = _uiState.value.groupedPhotos,
                    incoming = result.groupedByDate
                )
                val nextSelectedDate = result.groupedByDate.keys.firstOrNull()
                    ?: _uiState.value.selectedDate
                val totalDedup = alreadyAddedDuplicates + result.deduplicatedCount

                _uiState.update { state ->
                    state.copy(
                        selectedDate = nextSelectedDate,
                        groupedPhotos = merged,
                        deduplicatedCount = totalDedup,
                        isScanningPhotos = false,
                        phase = resetTransientOutcome(state.phase)
                    )
                }
            } finally {
                _uiState.update { it.copy(isScanningPhotos = false) }
            }
        }
    }

    fun onMediaPermissionResult(accessLevel: MediaAccessLevel, todayPhotoUris: List<String>) {
        val notice = when (accessLevel) {
            MediaAccessLevel.DENIED -> MediaPermissionHelper.deniedFallbackMessageZh()
            MediaAccessLevel.PARTIAL -> MediaPermissionHelper.partialAccessNoticeZh()
            MediaAccessLevel.FULL -> if (todayPhotoUris.isEmpty()) EMPTY_TODAY_MESSAGE_ZH else null
        }
        _uiState.update { state ->
            state.copy(
                mediaAccessLevel = accessLevel,
                mediaNoticeMessage = notice
            )
        }
        if (todayPhotoUris.isNotEmpty()) {
            onPhotosSelected(todayPhotoUris)
        }
    }

    fun selectDate(localDate: String) {
        _uiState.update { it.copy(selectedDate = localDate) }
    }

    fun removePhoto(localDate: String, photoId: String) {
        if (_uiState.value.isGenerating) return
        _uiState.update { state ->
            val updatedDay = state.groupedPhotos[localDate].orEmpty().filterNot { it.id == photoId }
            val nextGrouped = state.groupedPhotos.toMutableMap()
            if (updatedDay.isEmpty()) {
                nextGrouped.remove(localDate)
            } else {
                nextGrouped[localDate] = updatedDay
            }
            val nextDate = if (state.selectedDate == localDate && !nextGrouped.containsKey(localDate)) {
                nextGrouped.keys.firstOrNull() ?: todayDateProvider()
            } else {
                state.selectedDate
            }
            state.copy(
                selectedDate = nextDate,
                groupedPhotos = nextGrouped,
                phase = resetTransientOutcome(state.phase)
            )
        }
    }

    fun updateUserHint(hint: String) {
        _uiState.update { it.copy(userHint = hint) }
    }

    fun openObserverPicker() {
        if (_uiState.value.isGenerating) return
        _uiState.update { it.copy(showObserverPicker = true) }
    }

    fun dismissObserverPicker() {
        _uiState.update { it.copy(showObserverPicker = false) }
    }

    fun selectObserver(observerId: String?) {
        _uiState.update { state ->
            state.copy(
                selectedObserverId = observerId,
                showObserverPicker = false,
                phase = resetTransientOutcome(state.phase)
            )
        }
    }

    fun selectPlace(place: PlaceScope?) {
        _uiState.update { state ->
            state.copy(
                selectedPlace = place,
                phase = resetTransientOutcome(state.phase)
            )
        }
    }

    fun generateDiary() {
        val current = _uiState.value
        if (current.isGenerating) return
        viewModelScope.launch {
            _uiState.update { it.copy(phase = GeneratePhase.Generating) }
            val draftId = current.activeDraftId
            val assets = current.currentDatePhotos.map { photo ->
                photo.toSourceAsset(diaryId = draftId.orEmpty())
            }
            val observer = current.selectedObserver
            if (observer != null && generateObserverDiaryUseCase != null) {
                val outcome = generateObserverDiaryUseCase.generate(
                    observer = observer,
                    localDate = current.selectedDate,
                    assets = assets,
                    userHint = current.userHint.trim().ifEmpty { null },
                    defaultPlace = current.selectedPlace?.displayNameZh,
                    perspective = Perspective.SECOND,
                    existingDiaryId = draftId
                )
                handleObserverOutcome(outcome)
            } else {
                val outcome = generateDiaryUseCase.generate(
                    localDate = current.selectedDate,
                    assets = assets,
                    userHint = current.userHint.trim().ifEmpty { null },
                    existingDiaryId = draftId
                )
                handleGenerationOutcome(outcome)
            }
        }
    }

    fun updateFallbackTitle(title: String) {
        _uiState.update { state ->
            val fallback = state.phase as? GeneratePhase.ParseFallback ?: return@update state
            state.copy(phase = fallback.copy(editableTitle = title))
        }
    }

    fun updateFallbackBody(body: String) {
        _uiState.update { state ->
            val fallback = state.phase as? GeneratePhase.ParseFallback ?: return@update state
            state.copy(phase = fallback.copy(editableBody = body))
        }
    }

    fun saveFallbackDraft() {
        val fallback = _uiState.value.phase as? GeneratePhase.ParseFallback ?: return
        val trimmedBody = fallback.editableBody.trim()
        if (trimmedBody.isEmpty()) return
        viewModelScope.launch {
            val existing = diaryRepository.getDiary(fallback.diaryId)?.entry
            val now = clockMillis()
            val updatedEntry = (existing ?: fallbackEntryShell(fallback, now)).copy(
                title = fallback.editableTitle.trim().ifEmpty { null },
                bodyMd = trimmedBody,
                status = DiaryStatus.EDITED,
                updatedAt = now
            )
            diaryRepository.upsertDiary(updatedEntry)
            _events.emit(GenerateEvent.NavigateToDetail(updatedEntry.id))
        }
    }

    private fun observeConfigStatus() {
        viewModelScope.launch {
            settingsRepository.observeActiveConfig().collect { config ->
                val configured = config != null && settingsRepository.hasApiKey(config.keyAlias)
                _uiState.update { it.copy(isApiConfigured = configured) }
            }
        }
    }

    private fun observeObservers() {
        val repo = observerRepository ?: return
        viewModelScope.launch {
            ensurePresetObserversUseCase?.invoke()
            repo.observeAll().collect { observers ->
                _uiState.update { state ->
                    val validSelectedId = state.selectedObserverId?.takeIf { id ->
                        observers.any { it.id == id }
                    }
                    state.copy(
                        availableObservers = observers,
                        selectedObserverId = validSelectedId
                    )
                }
            }
        }
    }

    private fun loadDraftIfRequested() {
        val diaryId = initialDiaryId?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            val draft = diaryRepository.getDiary(diaryId) ?: return@launch
            val restoredPhotos = draft.assets.map { asset ->
                ScannedPhoto(
                    id = asset.id,
                    uri = asset.uri,
                    kind = asset.kind,
                    takenAt = asset.takenAt,
                    localDate = draft.entry.localDate,
                    lat = asset.lat,
                    lng = asset.lng,
                    ocrText = asset.ocrText,
                    hash = asset.hash
                )
            }
            val grouped = if (restoredPhotos.isEmpty()) {
                emptyMap()
            } else {
                mapOf(draft.entry.localDate to restoredPhotos)
            }
            _uiState.update { state ->
                state.copy(
                    selectedDate = draft.entry.localDate,
                    groupedPhotos = grouped,
                    activeDraftId = draft.entry.id,
                    selectedObserverId = draft.entry.observerId ?: state.selectedObserverId
                )
            }
        }
    }

    private suspend fun handleGenerationOutcome(outcome: GenerationOutcome) {
        when (outcome) {
            is GenerationOutcome.Success -> {
                _uiState.update { state ->
                    state.copy(
                        activeDraftId = outcome.diary.entry.id,
                        phase = GeneratePhase.Success(
                            diary = outcome.diary,
                            highlights = outcome.highlights
                        )
                    )
                }
                _events.emit(GenerateEvent.NavigateToDetail(outcome.diary.entry.id))
            }
            is GenerationOutcome.ParseFallbackDraft -> {
                _uiState.update { state ->
                    state.copy(
                        activeDraftId = outcome.diary.entry.id,
                        phase = GeneratePhase.ParseFallback(
                            diaryId = outcome.diary.entry.id,
                            localDate = outcome.diary.entry.localDate,
                            editableTitle = outcome.diary.entry.title.orEmpty(),
                            editableBody = outcome.rawText,
                            userMessage = outcome.userMessage
                        )
                    )
                }
            }
            is GenerationOutcome.Failure -> {
                _uiState.update { state ->
                    state.copy(
                        activeDraftId = outcome.draftDiaryId ?: state.activeDraftId,
                        phase = GeneratePhase.Error(
                            error = outcome.error,
                            draftDiaryId = outcome.draftDiaryId
                        )
                    )
                }
            }
        }
    }

    private suspend fun handleObserverOutcome(outcome: ObserverGenerationOutcome) {
        when (outcome) {
            is ObserverGenerationOutcome.Success -> {
                _uiState.update { state ->
                    state.copy(
                        activeDraftId = outcome.diary.entry.id,
                        phase = GeneratePhase.Success(
                            diary = outcome.diary,
                            highlights = emptyList()
                        )
                    )
                }
                _events.emit(GenerateEvent.NavigateToDetail(outcome.diary.entry.id))
            }
            is ObserverGenerationOutcome.EmptyFacts -> {
                _uiState.update { state ->
                    state.copy(
                        phase = GeneratePhase.EmptyFacts(
                            observerName = outcome.observer.name,
                            message = outcome.userMessage
                        )
                    )
                }
            }
            is ObserverGenerationOutcome.ParseFallbackDraft -> {
                _uiState.update { state ->
                    state.copy(
                        activeDraftId = outcome.diary.entry.id,
                        phase = GeneratePhase.ParseFallback(
                            diaryId = outcome.diary.entry.id,
                            localDate = outcome.diary.entry.localDate,
                            editableTitle = outcome.diary.entry.title.orEmpty(),
                            editableBody = outcome.rawText,
                            userMessage = outcome.userMessage
                        )
                    )
                }
            }
            is ObserverGenerationOutcome.Failure -> {
                _uiState.update { state ->
                    state.copy(
                        activeDraftId = outcome.draftDiaryId ?: state.activeDraftId,
                        phase = GeneratePhase.Error(
                            error = outcome.error,
                            draftDiaryId = outcome.draftDiaryId
                        )
                    )
                }
            }
        }
    }

    private companion object {
        const val EMPTY_TODAY_MESSAGE_ZH = "今天相册里还没有新照片，试试点「从相册选图」挑选吧"
    }
}
