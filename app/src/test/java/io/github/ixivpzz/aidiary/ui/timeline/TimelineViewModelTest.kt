package io.github.ixivpzz.aidiary.ui.timeline

import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.ui.FakeDiaryRepository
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
class TimelineViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `emits empty unconfigured state when no diaries and no api config`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val diaryRepo = FakeDiaryRepository()
        val settingsRepo = FakeSettingsRepository()
        val viewModel = TimelineViewModel(diaryRepo, settingsRepo)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.isEmpty)
        assertFalse(state.isApiConfigured)
        assertTrue(state.sections.isEmpty())
    }

    @Test
    fun `groups diaries by localDate descending and sorts each day by createdAt descending`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val diaryRepo = FakeDiaryRepository(
            listOf(
                sampleDiary(id = "d-old", localDate = DATE_EARLIER, createdAt = TS_100),
                sampleDiary(id = "d-late-morning", localDate = DATE_LATER, createdAt = TS_200),
                sampleDiary(id = "d-late-evening", localDate = DATE_LATER, createdAt = TS_300)
            )
        )
        val settingsRepo = FakeSettingsRepository(
            initialConfig = sampleConfig(),
            storedKey = "sk-test-123456"
        )

        val viewModel = TimelineViewModel(diaryRepo, settingsRepo)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isEmpty)
        assertTrue(state.isApiConfigured)
        assertEquals(listOf(DATE_LATER, DATE_EARLIER), state.sections.map { it.localDate })
        assertEquals(
            DateUtils.formatDisplayDateZh(DATE_LATER),
            state.sections.first().displayDateZh
        )
        assertEquals(
            listOf("d-late-evening", "d-late-morning"),
            state.sections.first().diaries.map { it.entry.id }
        )
    }

    @Test
    fun `updates configured flag reactively when api config or key changes`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val diaryRepo = FakeDiaryRepository()
        val settingsRepo = FakeSettingsRepository()
        val viewModel = TimelineViewModel(diaryRepo, settingsRepo)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isApiConfigured)

        settingsRepo.setConfig(sampleConfig(), key = null)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isApiConfigured)

        settingsRepo.setConfig(sampleConfig(createdAt = TS_200), key = "sk-valid-key-123")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isApiConfigured)
    }

    private fun sampleDiary(id: String, localDate: String, createdAt: Long): DiaryWithAssets = DiaryWithAssets(
        entry = DiaryEntry(
            id = id,
            localDate = localDate,
            title = "日记 $id",
            bodyMd = "今天记录了一些日常。",
            mood = DiaryMood.CALM,
            status = DiaryStatus.GENERATED,
            model = "deepseek-chat",
            promptVersion = 1,
            createdAt = createdAt,
            updatedAt = createdAt
        ),
        assets = listOf(
            SourceAsset(
                id = "asset-$id",
                diaryId = id,
                kind = AssetKind.PHOTO,
                uri = "content://media/external/images/media/$id"
            )
        )
    )

    private fun sampleConfig(createdAt: Long = TS_100): ApiConfig = ApiConfig(
        id = "cfg-1",
        provider = ApiProvider.DEEPSEEK,
        baseUrl = ApiProvider.DEEPSEEK.defaultBaseUrl,
        model = ApiProvider.DEEPSEEK.defaultModel,
        keyAlias = "alias-1",
        createdAt = createdAt
    )

    private companion object {
        const val DATE_EARLIER = "2026-12-04"
        const val DATE_LATER = "2026-12-06"
        const val TS_100 = 100L
        const val TS_200 = 200L
        const val TS_300 = 300L
    }
}
