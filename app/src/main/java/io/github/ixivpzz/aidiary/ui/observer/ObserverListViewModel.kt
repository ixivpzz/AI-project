package io.github.ixivpzz.aidiary.ui.observer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import io.github.ixivpzz.aidiary.domain.usecase.EnsurePresetObserversUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ObserverListUiState(
    val isLoading: Boolean = true,
    val presetObservers: List<Observer> = emptyList(),
    val customObservers: List<Observer> = emptyList(),
    val viewingPersona: Observer? = null,
    val pendingDeleteObserver: Observer? = null,
    val isDeleting: Boolean = false,
    val feedbackMessage: String? = null,
    val isFeedbackError: Boolean = false
) {
    val allObservers: List<Observer>
        get() = presetObservers + customObservers
}

class ObserverListViewModel(
    private val observerRepository: ObserverRepository,
    private val ensurePresetObserversUseCase: EnsurePresetObserversUseCase
) : ViewModel() {
    private val _uiState = MutableStateFlow(ObserverListUiState())
    val uiState: StateFlow<ObserverListUiState> = _uiState.asStateFlow()

    init {
        loadObservers()
    }

    fun viewPersona(observer: Observer) {
        _uiState.update { it.copy(viewingPersona = observer) }
    }

    fun dismissPersona() {
        _uiState.update { it.copy(viewingPersona = null) }
    }

    fun requestDelete(observer: Observer) {
        if (observer.isPreset) {
            _uiState.update {
                it.copy(
                    pendingDeleteObserver = null,
                    feedbackMessage = PRESET_DELETE_FORBIDDEN_MSG,
                    isFeedbackError = true
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                pendingDeleteObserver = observer,
                feedbackMessage = null,
                isFeedbackError = false
            )
        }
    }

    fun dismissDelete() {
        _uiState.update { it.copy(pendingDeleteObserver = null) }
    }

    fun confirmDelete() {
        val state = _uiState.value
        val target = state.pendingDeleteObserver
        when {
            target == null || state.isDeleting -> Unit
            target.isPreset -> _uiState.update {
                it.copy(
                    pendingDeleteObserver = null,
                    feedbackMessage = PRESET_DELETE_FORBIDDEN_MSG,
                    isFeedbackError = true
                )
            }
            else -> viewModelScope.launch {
                performDelete(target.id, target.name)
            }
        }
    }

    fun deleteObserver(observerId: String) {
        if (_uiState.value.isDeleting) return
        viewModelScope.launch {
            val target = observerRepository.getById(observerId)
            when {
                target == null -> _uiState.update { it.copy(pendingDeleteObserver = null) }
                target.isPreset -> _uiState.update {
                    it.copy(
                        pendingDeleteObserver = null,
                        feedbackMessage = PRESET_DELETE_FORBIDDEN_MSG,
                        isFeedbackError = true
                    )
                }
                else -> performDelete(target.id, target.name)
            }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null, isFeedbackError = false) }
    }

    private fun loadObservers() {
        viewModelScope.launch {
            ensurePresetObserversUseCase()
            observerRepository.observeAll().collect { observers ->
                val (presets, custom) = observers.partition { it.isPreset }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        presetObservers = presets.sortedBy { it.createdAt },
                        customObservers = custom.sortedBy { it.createdAt }
                    )
                }
            }
        }
    }

    private suspend fun performDelete(observerId: String, observerName: String) {
        _uiState.update {
            it.copy(
                pendingDeleteObserver = null,
                isDeleting = true,
                feedbackMessage = null,
                isFeedbackError = false
            )
        }
        try {
            observerRepository.deleteObserver(observerId)
            _uiState.update {
                it.copy(
                    isDeleting = false,
                    feedbackMessage = "已删除观测者「$observerName」",
                    isFeedbackError = false
                )
            }
        } catch (error: IllegalArgumentException) {
            _uiState.update {
                it.copy(
                    isDeleting = false,
                    feedbackMessage = error.message ?: PRESET_DELETE_FORBIDDEN_MSG,
                    isFeedbackError = true
                )
            }
        }
    }

    private companion object {
        const val PRESET_DELETE_FORBIDDEN_MSG = "预设观测者不可删除，可复制为自定义后调整"
    }
}
