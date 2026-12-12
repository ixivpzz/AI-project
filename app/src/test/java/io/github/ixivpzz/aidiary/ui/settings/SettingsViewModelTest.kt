package io.github.ixivpzz.aidiary.ui.settings

import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.ui.FakeLlmClient
import io.github.ixivpzz.aidiary.ui.FakeSettingsRepository
import io.github.ixivpzz.aidiary.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `selectProvider fills preset url and model and clears preset when switching to custom`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val viewModel = SettingsViewModel(
            settingsRepository = FakeSettingsRepository(),
            llmClient = FakeLlmClient()
        )
        advanceUntilIdle()

        assertEquals(ApiProvider.DEEPSEEK, viewModel.uiState.value.selectedProvider)
        assertEquals(ApiProvider.DEEPSEEK.defaultBaseUrl, viewModel.uiState.value.baseUrl)

        viewModel.selectProvider(ApiProvider.KIMI)
        assertEquals(ApiProvider.KIMI.defaultBaseUrl, viewModel.uiState.value.baseUrl)
        assertEquals(ApiProvider.KIMI.defaultModel, viewModel.uiState.value.model)

        viewModel.selectProvider(ApiProvider.CUSTOM)
        assertEquals("", viewModel.uiState.value.baseUrl)
        assertEquals("", viewModel.uiState.value.model)
    }

    @Test
    fun `saveConfig persists encrypted key, clears input, and allows subsequent connection test`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val settingsRepo = FakeSettingsRepository()
        val llmClient = FakeLlmClient()
        val viewModel = SettingsViewModel(settingsRepo, llmClient)
        advanceUntilIdle()

        viewModel.saveConfig()
        assertTrue(viewModel.uiState.value.isFeedbackError)
        assertEquals("请填写 API Key", viewModel.uiState.value.feedbackMessage)

        viewModel.selectProvider(ApiProvider.OPENROUTER)
        viewModel.updateApiKeyInput("sk-or-test-12345678")
        viewModel.saveConfig()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isFeedbackError)
        assertEquals("配置已加密保存", viewModel.uiState.value.feedbackMessage)
        assertEquals("", viewModel.uiState.value.apiKeyInput)
        assertTrue(viewModel.uiState.value.hasStoredKey)

        viewModel.testConnection()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isFeedbackError)
        assertEquals("连接成功，可以开始写日记了", viewModel.uiState.value.feedbackMessage)
        assertEquals("sk-or-test-12345678", llmClient.lastTestedApiKey)
    }

    @Test
    fun `testConnection reports chinese error message on failure`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val llmClient = FakeLlmClient(
            testResult = LlmResult.Failure(AppError(ErrorKind.AUTH_FAILED))
        )
        val viewModel = SettingsViewModel(FakeSettingsRepository(), llmClient)
        advanceUntilIdle()

        viewModel.updateApiKeyInput("sk-wrong-key-12345")
        viewModel.testConnection()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isFeedbackError)
        assertEquals(ErrorKind.AUTH_FAILED.defaultMessageZh, viewModel.uiState.value.feedbackMessage)
    }

    @Test
    fun `confirmDeleteAllData clears repository and resets ui state`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val settingsRepo = FakeSettingsRepository(
            initialConfig = ApiConfig(
                id = "cfg-1",
                provider = ApiProvider.SILICONFLOW,
                baseUrl = ApiProvider.SILICONFLOW.defaultBaseUrl,
                model = ApiProvider.SILICONFLOW.defaultModel,
                keyAlias = "alias-1",
                createdAt = TIMESTAMP
            ),
            storedKey = "sk-saved-key-987654"
        )
        val viewModel = SettingsViewModel(settingsRepo, FakeLlmClient())
        advanceUntilIdle()

        assertEquals(ApiProvider.SILICONFLOW, viewModel.uiState.value.selectedProvider)
        assertTrue(viewModel.uiState.value.hasStoredKey)

        viewModel.requestDeleteAllData()
        assertTrue(viewModel.uiState.value.showDeleteAllDialog)
        viewModel.confirmDeleteAllData()
        advanceUntilIdle()

        assertTrue(settingsRepo.deletedAllCalled)
        assertFalse(viewModel.uiState.value.showDeleteAllDialog)
        assertFalse(viewModel.uiState.value.hasStoredKey)
        assertEquals(ApiProvider.DEEPSEEK, viewModel.uiState.value.selectedProvider)
        assertEquals("已清除全部本地数据", viewModel.uiState.value.feedbackMessage)
    }

    private companion object {
        const val TIMESTAMP = 1_765_000_000_000L
    }
}
