package io.github.ixivpzz.aidiary.ui.observer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.PresetObservers
import io.github.ixivpzz.aidiary.domain.model.TimeWindow
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import java.util.UUID
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ObserverEditorMode {
    CREATE,
    EDIT,
    DUPLICATE
}

sealed interface ObserverEditorEvent {
    data class Saved(val observerId: String) : ObserverEditorEvent
}

data class ObserverEditorUiState(
    val isLoading: Boolean = true,
    val mode: ObserverEditorMode = ObserverEditorMode.CREATE,
    val sourceObserverName: String? = null,
    val isMissingSource: Boolean = false,
    val name: String = "",
    val identity: String = "",
    val relationship: ObserverRelationship = ObserverRelationship.OBSERVE,
    val addressUserAs: String = Observer.DEFAULT_ADDRESS_USER_AS,
    val selfReference: String = "",
    val tone: String = "",
    val focus: String = "",
    val taboo: String = "",
    val sampleText: String = "",
    val knowScope: KnowScope = defaultEditorKnowScope(),
    val nameError: String? = null,
    val identityError: String? = null,
    val toneError: String? = null,
    val errorMessage: String? = null,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false
)

private fun defaultEditorKnowScope(): KnowScope = KnowScope(
    sources = setOf(FactSource.PHOTO, FactSource.NOTE),
    timeWindow = TimeWindow.ALL,
    places = setOf(PlaceScope.ALL),
    canReadText = false,
    canIdentifyPeople = false,
    memory = MemoryScope.TODAY
)

class ObserverEditorViewModel(
    private val observerId: String?,
    private val copyFromId: String?,
    private val observerRepository: ObserverRepository,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) : ViewModel() {
    private val _uiState = MutableStateFlow(ObserverEditorUiState())
    val uiState: StateFlow<ObserverEditorUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ObserverEditorEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<ObserverEditorEvent> = _events.asSharedFlow()

    private var editingCustomObserver: Observer? = null
    private var preparedNewObserverId: String? = null
    private var inheritedTeasingDisabled: Boolean = false

    init {
        loadInitialObserver()
    }

    fun updateName(value: String) {
        _uiState.update { it.copy(name = value, nameError = null, errorMessage = null) }
    }

    fun updateIdentity(value: String) {
        _uiState.update { it.copy(identity = value, identityError = null, errorMessage = null) }
    }

    fun selectRelationship(relationship: ObserverRelationship) {
        _uiState.update { it.copy(relationship = relationship) }
    }

    fun updateAddressUserAs(value: String) {
        _uiState.update { it.copy(addressUserAs = value) }
    }

    fun updateSelfReference(value: String) {
        _uiState.update { it.copy(selfReference = value) }
    }

    fun updateTone(value: String) {
        _uiState.update { it.copy(tone = value, toneError = null, errorMessage = null) }
    }

    fun updateFocus(value: String) {
        _uiState.update { it.copy(focus = value) }
    }

    fun updateTaboo(value: String) {
        _uiState.update { it.copy(taboo = value) }
    }

    fun updateSampleText(value: String) {
        _uiState.update { it.copy(sampleText = value) }
    }

    fun toggleFactSource(source: FactSource) {
        _uiState.update { state ->
            val current = state.knowScope.sources
            val next = if (source in current) {
                if (current.size > 1) current - source else current
            } else {
                current + source
            }
            state.copy(knowScope = state.knowScope.copy(sources = next))
        }
    }

    fun selectTimeWindow(timeWindow: TimeWindow) {
        _uiState.update { state ->
            state.copy(knowScope = state.knowScope.copy(timeWindow = timeWindow))
        }
    }

    fun togglePlaceScope(place: PlaceScope) {
        _uiState.update { state ->
            val current = state.knowScope.places
            val next = when {
                place == PlaceScope.ALL -> setOf(PlaceScope.ALL)
                place in current -> {
                    val remaining = (current - PlaceScope.ALL) - place
                    if (remaining.isNotEmpty()) remaining else current
                }
                else -> (current - PlaceScope.ALL) + place
            }
            state.copy(knowScope = state.knowScope.copy(places = next))
        }
    }

    fun updateCanReadText(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(knowScope = state.knowScope.copy(canReadText = enabled))
        }
    }

    fun updateCanIdentifyPeople(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(knowScope = state.knowScope.copy(canIdentifyPeople = enabled))
        }
    }

    fun selectMemoryScope(memory: MemoryScope) {
        _uiState.update { state ->
            state.copy(knowScope = state.knowScope.copy(memory = memory))
        }
    }

    fun save() {
        val state = _uiState.value
        if (state.isLoading || state.isSaving || state.isMissingSource) return

        val nameError = if (state.name.trim().isEmpty()) "请填写观测者名字" else null
        val identityError = if (state.identity.trim().isEmpty()) "请填写一句话身份" else null
        val toneError = if (state.tone.trim().isEmpty()) "请填写语气关键词（如：平静、短句、偶尔温柔）" else null
        val firstError = listOfNotNull(nameError, identityError, toneError).firstOrNull()
        if (firstError != null) {
            _uiState.update {
                it.copy(
                    nameError = nameError,
                    identityError = identityError,
                    toneError = toneError,
                    errorMessage = firstError
                )
            }
            return
        }

        val existing = editingCustomObserver
        val targetId = if (state.mode == ObserverEditorMode.EDIT && existing != null) {
            existing.id
        } else {
            preparedNewObserverId ?: idGenerator()
        }
        val observerToSave = Observer(
            id = targetId,
            name = state.name.trim(),
            identity = state.identity.trim(),
            relationship = state.relationship,
            addressUserAs = state.addressUserAs.trim().ifEmpty { Observer.DEFAULT_ADDRESS_USER_AS },
            selfReference = state.selfReference.trim().ifEmpty { null },
            tone = state.tone.trim(),
            focus = state.focus.trim().ifEmpty { null },
            taboo = state.taboo.trim().ifEmpty { null },
            knowScope = normalizeKnowScope(state.knowScope),
            sampleText = state.sampleText.trim().ifEmpty { null },
            isPreset = false,
            teasingDisabled = existing?.teasingDisabled ?: inheritedTeasingDisabled,
            createdAt = existing?.createdAt ?: clockMillis(),
            deletedAt = null
        )

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            observerRepository.upsert(observerToSave)
            _uiState.update { it.copy(isSaving = false, isSaved = true) }
            _events.emit(ObserverEditorEvent.Saved(observerToSave.id))
        }
    }

    private fun loadInitialObserver() {
        val targetId = observerId?.takeIf { it.isNotBlank() }
        val sourceCopyId = copyFromId?.takeIf { it.isNotBlank() }
        if (targetId == null && sourceCopyId == null) {
            _uiState.update { it.copy(isLoading = false, mode = ObserverEditorMode.CREATE) }
            return
        }

        viewModelScope.launch {
            val lookupId = targetId ?: sourceCopyId.orEmpty()
            val loaded = observerRepository.getById(lookupId)
                ?: PresetObservers.all.firstOrNull { it.id == lookupId }
            if (loaded == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isMissingSource = true,
                        errorMessage = if (targetId != null) "未找到要编辑的观测者" else "未找到要复制的观测者"
                    )
                }
                return@launch
            }

            val shouldDuplicate = targetId == null || loaded.isPreset
            val mode = if (shouldDuplicate) ObserverEditorMode.DUPLICATE else ObserverEditorMode.EDIT
            val formModel = if (shouldDuplicate) {
                PresetObservers.duplicateAsCustom(
                    source = loaded,
                    newId = idGenerator(),
                    nowMillis = clockMillis()
                ).also { duplicated ->
                    editingCustomObserver = null
                    preparedNewObserverId = duplicated.id
                    inheritedTeasingDisabled = duplicated.teasingDisabled
                }
            } else {
                editingCustomObserver = loaded
                preparedNewObserverId = null
                inheritedTeasingDisabled = loaded.teasingDisabled
                loaded
            }
            val normalizedScope = normalizeKnowScope(formModel.knowScope)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    mode = mode,
                    sourceObserverName = if (shouldDuplicate) loaded.name else null,
                    name = formModel.name,
                    identity = formModel.identity,
                    relationship = formModel.relationship,
                    addressUserAs = formModel.addressUserAs,
                    selfReference = formModel.selfReference.orEmpty(),
                    tone = formModel.tone,
                    focus = formModel.focus.orEmpty(),
                    taboo = formModel.taboo.orEmpty(),
                    sampleText = formModel.sampleText.orEmpty(),
                    knowScope = normalizedScope
                )
            }
        }
    }
}
