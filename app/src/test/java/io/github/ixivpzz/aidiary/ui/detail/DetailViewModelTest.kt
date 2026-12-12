package io.github.ixivpzz.aidiary.ui.detail

import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.ui.FakeDiaryRepository
import io.github.ixivpzz.aidiary.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DetailViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `enterEditMode and saveEdits updates title mood body and status to EDITED`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val repo = FakeDiaryRepository(listOf(sampleDiary()))
        val viewModel = DetailViewModel(
            diaryId = DIARY_ID,
            diaryRepository = repo,
            clockMillis = { UPDATED_TIMESTAMP }
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals("原标题", viewModel.uiState.value.diary?.entry?.title)

        viewModel.enterEditMode()
        assertTrue(viewModel.uiState.value.isEditing)

        viewModel.updateEditBodyMd("   ")
        viewModel.saveEdits()
        assertEquals("日记正文不能为空", viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.isEditing)

        viewModel.updateEditTitle("修改后的标题")
        viewModel.updateEditMood(DiaryMood.EXCITED)
        viewModel.updateEditBodyMd("修改后的正文内容。")
        viewModel.saveEdits()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isEditing)
        val savedEntry = repo.snapshot(DIARY_ID)?.entry
        assertEquals("修改后的标题", savedEntry?.title)
        assertEquals("修改后的正文内容。", savedEntry?.bodyMd)
        assertEquals(DiaryMood.EXCITED, savedEntry?.mood)
        assertEquals(DiaryStatus.EDITED, savedEntry?.status)
        assertEquals(UPDATED_TIMESTAMP, savedEntry?.updatedAt)
    }

    @Test
    fun `confirmDelete deletes diary and emits Deleted event`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val repo = FakeDiaryRepository(listOf(sampleDiary()))
        val viewModel = DetailViewModel(
            diaryId = DIARY_ID,
            diaryRepository = repo
        )
        val events = mutableListOf<DetailEvent>()
        val collectJob = backgroundScope.launch { viewModel.events.collect { events += it } }
        advanceUntilIdle()

        viewModel.requestDelete()
        assertTrue(viewModel.uiState.value.showDeleteDialog)

        viewModel.dismissDelete()
        assertFalse(viewModel.uiState.value.showDeleteDialog)

        viewModel.requestDelete()
        viewModel.confirmDelete()
        advanceUntilIdle()

        assertNull(repo.snapshot(DIARY_ID))
        assertEquals(listOf(DetailEvent.Deleted), events)
        collectJob.cancel()
    }

    private fun sampleDiary(): DiaryWithAssets = DiaryWithAssets(
        entry = DiaryEntry(
            id = DIARY_ID,
            localDate = "2026-12-06",
            title = "原标题",
            bodyMd = "今天去公园散了步。",
            mood = DiaryMood.CALM,
            status = DiaryStatus.GENERATED,
            model = "deepseek-chat",
            promptVersion = 1,
            createdAt = INITIAL_TIMESTAMP,
            updatedAt = INITIAL_TIMESTAMP
        ),
        assets = listOf(
            SourceAsset(
                id = "a1",
                diaryId = DIARY_ID,
                kind = AssetKind.PHOTO,
                uri = "content://media/external/images/media/1",
                caption = "午后的阳光"
            )
        )
    )

    private companion object {
        const val DIARY_ID = "diary-42"
        const val INITIAL_TIMESTAMP = 1_000L
        const val UPDATED_TIMESTAMP = 2_000L
    }
}
