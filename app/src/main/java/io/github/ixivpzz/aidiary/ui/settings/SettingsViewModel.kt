package io.github.ixivpzz.aidiary.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.repository.LlmClient
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import io.github.ixivpzz.aidiary.domain.usecase.EnsurePresetObserversUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val selectedProvider: ApiProvider = ApiProvider.DEEPSEEK,
    val baseUrl: String = ApiProvider.DEEPSEEK.defaultBaseUrl,
    val model: String = ApiProvider.DEEPSEEK.defaultModel,
    val apiKeyInput: String = "",
    val isApiKeyVisible: Boolean = false,
    val hasStoredKey: Boolean = false,
    val existingKeyAlias: String? = null,
    val isSaving: Boolean = false,
    val isTestingConnection: Boolean = false,
    val isDeletingAll: Boolean = false,
    val showDeleteAllDialog: Boolean = false,
    val observers: List<Observer> = emptyList(),
    val feedbackMessage: String? = null,
    val isFeedbackError: Boolean = false
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val llmClient: LlmClient,
    private val observerRepository: ObserverRepository? = null,
    private val ensurePresetObserversUseCase: EnsurePresetObserversUseCase? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var hasSeededFromConfig = false

    init {
        observeSavedConfig()
        observeObservers()
    }

    fun selectProvider(provider: ApiProvider) {
        _uiState.update { state ->
            val nextBaseUrl = resolveProviderField(provider, state.baseUrl) { it.defaultBaseUrl }
            val nextModel = resolveProviderField(provider, state.model) { it.defaultModel }
            state.copy(
                selectedProvider = provider,
                baseUrl = nextBaseUrl,
                model = nextModel,
                feedbackMessage = null
            )
        }
    }

    fun updateBaseUrl(baseUrl: String) {
        _uiState.update { it.copy(baseUrl = baseUrl, feedbackMessage = null) }
    }

    fun updateModel(model: String) {
        _uiState.update { it.copy(model = model, feedbackMessage = null) }
    }

    fun updateApiKeyInput(apiKey: String) {
        _uiState.update { it.copy(apiKeyInput = apiKey, feedbackMessage = null) }
    }

    fun toggleApiKeyVisibility() {
        _uiState.update { it.copy(isApiKeyVisible = !it.isApiKeyVisible) }
    }

    fun saveConfig() {
        val state = _uiState.value
        if (state.isSaving || state.isDeletingAll) return
        val validationError = validateForSave(state)
        if (validationError != null) {
            _uiState.update { it.copy(feedbackMessage = validationError, isFeedbackError = true) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, feedbackMessage = null) }
            persistConfigSafely(state)
        }
    }

    fun testConnection() {
        val state = _uiState.value
        if (state.isTestingConnection || state.isSaving) return
        val trimmedUrl = state.baseUrl.trim()
        val trimmedModel = state.model.trim()
        if (trimmedUrl.isEmpty() || trimmedModel.isEmpty()) {
            _uiState.update {
                it.copy(
                    feedbackMessage = ErrorKind.NOT_CONFIGURED.defaultMessageZh,
                    isFeedbackError = true
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, feedbackMessage = null) }
            val effectiveKey = resolveEffectiveApiKey(state)
            if (effectiveKey.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isTestingConnection = false,
                        feedbackMessage = "请先填写 API Key",
                        isFeedbackError = true
                    )
                }
            } else {
                val result = llmClient.testConnection(
                    baseUrl = trimmedUrl,
                    apiKey = effectiveKey,
                    model = trimmedModel
                )
                applyConnectionTestResult(result)
            }
        }
    }

    fun requestDeleteAllData() {
        _uiState.update { it.copy(showDeleteAllDialog = true) }
    }

    fun dismissDeleteAllData() {
        _uiState.update { it.copy(showDeleteAllDialog = false) }
    }

    fun confirmDeleteAllData() {
        if (_uiState.value.isDeletingAll) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showDeleteAllDialog = false,
                    isDeletingAll = true,
                    feedbackMessage = null
                )
            }
            settingsRepository.deleteAllData()
            hasSeededFromConfig = true
            _uiState.value = SettingsUiState(
                feedbackMessage = "已清除全部本地数据",
                isFeedbackError = false
            )
        }
    }

    fun setObserverTeasingDisabled(observerId: String, disabled: Boolean) {
        val repo = observerRepository ?: return
        viewModelScope.launch {
            repo.setTeasingDisabled(observerId, disabled)
        }
    }

    private fun observeObservers() {
        val repo = observerRepository ?: return
        viewModelScope.launch {
            ensurePresetObserversUseCase?.invoke()
            repo.observeAll().collect { observers ->
                val sorted = observers.sortedBy { it.relationship != ObserverRelationship.TEASE }
                _uiState.update { it.copy(observers = sorted) }
            }
        }
    }

    private fun observeSavedConfig() {
        viewModelScope.launch {
            settingsRepository.observeActiveConfig().collect { config ->
                applyObservedConfig(config)
            }
        }
    }

    private suspend fun applyObservedConfig(config: ApiConfig?) {
        val hasKey = config != null && settingsRepository.hasApiKey(config.keyAlias)
        if (!hasSeededFromConfig) {
            hasSeededFromConfig = true
            if (config != null) {
                _uiState.update { state ->
                    state.copy(
                        selectedProvider = config.provider,
                        baseUrl = config.baseUrl,
                        model = config.model,
                        hasStoredKey = hasKey,
                        existingKeyAlias = config.keyAlias
                    )
                }
                return
            }
        }
        _uiState.update { state ->
            state.copy(
                hasStoredKey = hasKey,
                existingKeyAlias = config?.keyAlias
            )
        }
    }

    private suspend fun persistConfigSafely(state: SettingsUiState) {
        try {
            val saved = settingsRepository.saveConfig(
                provider = state.selectedProvider,
                baseUrl = state.baseUrl,
                model = state.model,
                rawApiKey = state.apiKeyInput
            )
            _uiState.update { latest ->
                latest.copy(
                    isSaving = false,
                    apiKeyInput = "",
                    hasStoredKey = true,
                    existingKeyAlias = saved.keyAlias,
                    feedbackMessage = "配置已加密保存",
                    isFeedbackError = false
                )
            }
        } catch (argError: IllegalArgumentException) {
            SafeLog.w(TAG, "Invalid settings input", argError)
            _uiState.update {
                it.copy(
                    isSaving = false,
                    feedbackMessage = argError.message ?: "请检查输入的配置内容",
                    isFeedbackError = true
                )
            }
        } catch (stateError: IllegalStateException) {
            SafeLog.w(TAG, "Failed persisting encrypted settings", stateError)
            _uiState.update {
                it.copy(
                    isSaving = false,
                    feedbackMessage = "保存配置失败，请重试",
                    isFeedbackError = true
                )
            }
        }
    }

    private suspend fun resolveEffectiveApiKey(state: SettingsUiState): String {
        val typed = state.apiKeyInput.trim()
        val alias = state.existingKeyAlias
        return when {
            typed.isNotEmpty() -> typed
            alias != null -> settingsRepository.getDecryptedApiKey(alias)?.trim().orEmpty()
            else -> ""
        }
    }

    private fun applyConnectionTestResult(result: LlmResult<Unit>) {
        when (result) {
            is LlmResult.Success -> _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    feedbackMessage = "连接成功，可以开始写日记了",
                    isFeedbackError = false
                )
            }
            is LlmResult.Failure -> _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    feedbackMessage = result.error.message,
                    isFeedbackError = true
                )
            }
        }
    }

    private fun validateForSave(state: SettingsUiState): String? = when {
        state.baseUrl.isBlank() -> "请填写 API 地址"
        state.model.isBlank() -> "请填写模型名称"
        state.apiKeyInput.isBlank() && !state.hasStoredKey -> "请填写 API Key"
        else -> null
    }

    private fun resolveProviderField(
        provider: ApiProvider,
        currentValue: String,
        selector: (ApiProvider) -> String
    ): String = if (provider != ApiProvider.CUSTOM) {
        selector(provider)
    } else if (ApiProvider.entries.any { it != ApiProvider.CUSTOM && selector(it) == currentValue }) {
        ""
    } else {
        currentValue
    }

    private companion object {
        const val TAG = "SettingsViewModel"
    }
}
