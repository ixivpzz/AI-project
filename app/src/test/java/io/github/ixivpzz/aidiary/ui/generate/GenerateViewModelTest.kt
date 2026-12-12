package io.github.ixivpzz.aidiary.ui.generate

import io.github.ixivpzz.aidiary.core.media.MediaAccessLevel
import io.github.ixivpzz.aidiary.core.media.MediaPermissionHelper
import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.domain.repository.RawPhotoMetadata
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import io.github.ixivpzz.aidiary.domain.usecase.BuildPromptUseCase
import io.github.ixivpzz.aidiary.domain.usecase.DiaryResponseParser
import io.github.ixivpzz.aidiary.domain.usecase.GenerateDiaryUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ScanPhotosUseCase
import io.github.ixivpzz.aidiary.ui.FakeAssetRepository
import io.github.ixivpzz.aidiary.ui.FakeDiaryRepository
import io.github.ixivpzz.aidiary.ui.FakeImageEncoder
import io.github.ixivpzz.aidiary.ui.FakeLlmClient
import io.github.ixivpzz.aidiary.ui.FakePhotoMetadataReader
import io.github.ixivpzz.aidiary.ui.FakeSettingsRepository
import io.github.ixivpzz.aidiary.ui.MainDispatcherRule
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GenerateViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `generateDiary returns NOT_CONFIGURED error without calling llm when unconfigured`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val llmClient = FakeLlmClient()
        val viewModel = createViewModel(
            settingsRepo = FakeSettingsRepository(initialConfig = null, storedKey = null),
            llmClient = llmClient
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isApiConfigured)
        viewModel.generateDiary()
        advanceUntilIdle()

        val phase = viewModel.uiState.value.phase
        assertTrue(phase is GeneratePhase.Error)
        assertEquals(ErrorKind.NOT_CONFIGURED, (phase as GeneratePhase.Error).error.kind)
        assertEquals(0, llmClient.calls.size)
    }

    @Test
    fun `onPhotosSelected groups by date descending and deduplicates across batches`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val metadata = mapOf(
            "content://p/1" to RawPhotoMetadata("content://p/1", AssetKind.PHOTO, TS_200, DATE_05, hash = "h1"),
            "content://p/2" to RawPhotoMetadata("content://p/2", AssetKind.PHOTO, TS_300, DATE_06, hash = "h2"),
            "content://p/3" to RawPhotoMetadata("content://p/3", AssetKind.SCREENSHOT, TS_100, DATE_06, hash = "h2"),
            "content://p/4" to RawPhotoMetadata("content://p/4", AssetKind.PHOTO, TS_400, DATE_06, hash = "h4")
        )
        val viewModel = createViewModel(metadataByUri = metadata)
        advanceUntilIdle()

        viewModel.onPhotosSelected(listOf("content://p/1", "content://p/2", "content://p/3"))
        advanceUntilIdle()

        assertEquals(DATE_06, viewModel.uiState.value.selectedDate)
        assertEquals(1, viewModel.uiState.value.deduplicatedCount)
        assertEquals(listOf(DATE_06, DATE_05), viewModel.uiState.value.groupedPhotos.keys.toList())
        assertEquals(1, viewModel.uiState.value.groupedPhotos.getValue(DATE_06).size)

        viewModel.onPhotosSelected(listOf("content://p/2", "content://p/4"))
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.deduplicatedCount)
        assertEquals(
            listOf("content://p/2", "content://p/4"),
            viewModel.uiState.value.groupedPhotos.getValue(DATE_06).map { it.uri }
        )

        val photoIdToRemove = viewModel.uiState.value.groupedPhotos.getValue(DATE_06).first().id
        viewModel.removePhoto(DATE_06, photoIdToRemove)
        assertEquals(listOf("content://p/4"), viewModel.uiState.value.currentDatePhotos.map { it.uri })
    }

    @Test
    fun `generateDiary emits NavigateToDetail on success`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val successJson = """
            {"title":"秋日散步","body_md":"今天走过一条安静的小巷。","mood":"calm","highlights":["安静小巷"],"sources":[]}
        """.trimIndent()
        val llmClient = FakeLlmClient(responses = ArrayDeque(listOf(LlmResult.Success(successJson))))
        val viewModel = createViewModel(
            metadataByUri = mapOf(
                "content://p/1" to RawPhotoMetadata("content://p/1", AssetKind.PHOTO, TS_100, DATE_06, hash = "h1")
            ),
            llmClient = llmClient
        )
        val events = mutableListOf<GenerateEvent>()
        val collectJob = backgroundScope.launch { viewModel.events.collect { events += it } }

        viewModel.onPhotosSelected(listOf("content://p/1"))
        advanceUntilIdle()
        viewModel.generateDiary()
        advanceUntilIdle()

        val phase = viewModel.uiState.value.phase
        assertTrue(phase is GeneratePhase.Success)
        assertEquals("diary-1", (phase as GeneratePhase.Success).diary.entry.id)
        assertEquals(listOf(GenerateEvent.NavigateToDetail("diary-1")), events)
        collectJob.cancel()
    }

    @Test
    fun `parse failure enters ParseFallback and saveFallbackDraft saves edited diary`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val diaryRepo = FakeDiaryRepository()
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Success("自由文本第一段"),
                    LlmResult.Success("自由文本保留内容")
                )
            )
        )
        val viewModel = createViewModel(
            diaryRepo = diaryRepo,
            metadataByUri = mapOf(
                "content://p/1" to RawPhotoMetadata("content://p/1", AssetKind.PHOTO, TS_100, DATE_06, hash = "h1")
            ),
            llmClient = llmClient
        )
        val events = mutableListOf<GenerateEvent>()
        val collectJob = backgroundScope.launch { viewModel.events.collect { events += it } }

        viewModel.onPhotosSelected(listOf("content://p/1"))
        advanceUntilIdle()
        viewModel.generateDiary()
        advanceUntilIdle()

        val fallback = viewModel.uiState.value.phase as GeneratePhase.ParseFallback
        assertEquals("自由文本保留内容", fallback.editableBody)

        viewModel.updateFallbackTitle("手动整理标题")
        viewModel.updateFallbackBody("手动整理后的正文。")
        viewModel.saveFallbackDraft()
        advanceUntilIdle()

        val saved = diaryRepo.getDiary(fallback.diaryId)?.entry
        assertNotNull(saved)
        assertEquals(DiaryStatus.EDITED, saved?.status)
        assertEquals("手动整理标题", saved?.title)
        assertEquals("手动整理后的正文。", saved?.bodyMd)
        assertEquals(listOf(GenerateEvent.NavigateToDetail(fallback.diaryId)), events)
        collectJob.cancel()
    }

    @Test
    fun `network failure preserves draftId and subsequent retry reuses same draft`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val diaryRepo = FakeDiaryRepository()
        val retrySuccessJson = """
            {"title":"重试成功","body_md":"重新连上后写完了。","mood":"happy","sources":[]}
        """.trimIndent()
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Failure(AppError(ErrorKind.NETWORK_UNAVAILABLE)),
                    LlmResult.Success(retrySuccessJson)
                )
            )
        )
        val viewModel = createViewModel(
            diaryRepo = diaryRepo,
            metadataByUri = mapOf(
                "content://p/1" to RawPhotoMetadata("content://p/1", AssetKind.PHOTO, TS_100, DATE_06, hash = "h1")
            ),
            llmClient = llmClient
        )

        viewModel.onPhotosSelected(listOf("content://p/1"))
        advanceUntilIdle()
        viewModel.generateDiary()
        advanceUntilIdle()

        val errorPhase = viewModel.uiState.value.phase as GeneratePhase.Error
        assertEquals(ErrorKind.NETWORK_UNAVAILABLE, errorPhase.error.kind)
        assertEquals("diary-1", errorPhase.draftDiaryId)
        assertEquals(DiaryStatus.DRAFT, diaryRepo.getDiary("diary-1")?.entry?.status)

        viewModel.generateDiary()
        advanceUntilIdle()

        val success = viewModel.uiState.value.phase as GeneratePhase.Success
        assertEquals("diary-1", success.diary.entry.id)
        assertEquals(DiaryStatus.GENERATED, diaryRepo.getDiary("diary-1")?.entry?.status)
    }

    @Test
    fun `initialDiaryId restores existing draft assets and date`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val existingDraft = DiaryWithAssets(
            entry = DiaryEntry(
                id = "draft-existing",
                localDate = DATE_05,
                title = "草稿标题",
                bodyMd = "",
                mood = DiaryMood.NEUTRAL,
                status = DiaryStatus.DRAFT,
                model = null,
                promptVersion = 1,
                createdAt = TS_100,
                updatedAt = TS_100
            ),
            assets = listOf(
                SourceAsset(
                    id = "a-draft",
                    diaryId = "draft-existing",
                    kind = AssetKind.PHOTO,
                    uri = "content://p/draft",
                    hash = "hash-draft"
                )
            )
        )
        val viewModel = createViewModel(
            initialDiaryId = "draft-existing",
            diaryRepo = FakeDiaryRepository(listOf(existingDraft))
        )
        advanceUntilIdle()

        assertEquals(DATE_05, viewModel.uiState.value.selectedDate)
        assertEquals("draft-existing", viewModel.uiState.value.activeDraftId)
        assertEquals(listOf("content://p/draft"), viewModel.uiState.value.currentDatePhotos.map { it.uri })
    }

    @Test
    fun `onMediaPermissionResult updates fallback notices and loads today photos when granted`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val viewModel = createViewModel(
            metadataByUri = mapOf(
                "content://p/today" to RawPhotoMetadata(
                    uri = "content://p/today",
                    kind = AssetKind.PHOTO,
                    takenAt = TS_100,
                    localDate = DATE_06,
                    hash = "ht"
                )
            )
        )

        viewModel.onMediaPermissionResult(MediaAccessLevel.DENIED, emptyList())
        assertEquals(MediaPermissionHelper.deniedFallbackMessageZh(), viewModel.uiState.value.mediaNoticeMessage)

        viewModel.onMediaPermissionResult(MediaAccessLevel.PARTIAL, listOf("content://p/today"))
        advanceUntilIdle()
        assertEquals(MediaPermissionHelper.partialAccessNoticeZh(), viewModel.uiState.value.mediaNoticeMessage)
        assertEquals(listOf("content://p/today"), viewModel.uiState.value.currentDatePhotos.map { it.uri })
    }

    private fun createViewModel(
        initialDiaryId: String? = null,
        diaryRepo: FakeDiaryRepository = FakeDiaryRepository(),
        settingsRepo: SettingsRepository = FakeSettingsRepository(
            initialConfig = ApiConfig(
                id = "cfg-1",
                provider = ApiProvider.DEEPSEEK,
                baseUrl = ApiProvider.DEEPSEEK.defaultBaseUrl,
                model = ApiProvider.DEEPSEEK.defaultModel,
                keyAlias = "alias-1",
                createdAt = TS_100
            ),
            storedKey = "sk-test-key-12345678"
        ),
        metadataByUri: Map<String, RawPhotoMetadata> = emptyMap(),
        llmClient: FakeLlmClient = FakeLlmClient()
    ): GenerateViewModel {
        val assetRepo = FakeAssetRepository()
        var photoSeq = 0
        var diarySeq = 0
        var clock = TS_100
        val scanPhotosUseCase = ScanPhotosUseCase(
            photoMetadataReader = FakePhotoMetadataReader(metadataByUri, DATE_06),
            assetRepository = assetRepo,
            backgroundWorkScheduler = null,
            clockMillis = { clock },
            idGenerator = {
                photoSeq += 1
                "photo-$photoSeq"
            },
            zoneIdProvider = { ZoneId.of("Asia/Shanghai") }
        )
        val generateDiaryUseCase = GenerateDiaryUseCase(
            settingsRepository = settingsRepo,
            diaryRepository = diaryRepo,
            assetRepository = assetRepo,
            imageEncoder = FakeImageEncoder(),
            llmClient = llmClient,
            buildPromptUseCase = BuildPromptUseCase { ZoneId.of("Asia/Shanghai") },
            diaryResponseParser = DiaryResponseParser(),
            clockMillis = {
                clock += TS_100
                clock
            },
            idGenerator = {
                diarySeq += 1
                "diary-$diarySeq"
            }
        )
        return GenerateViewModel(
            initialDiaryId = initialDiaryId,
            scanPhotosUseCase = scanPhotosUseCase,
            generateDiaryUseCase = generateDiaryUseCase,
            diaryRepository = diaryRepo,
            settingsRepository = settingsRepo,
            todayDateProvider = { DATE_06 },
            clockMillis = {
                clock += TS_100
                clock
            }
        )
    }

    private companion object {
        const val DATE_05 = "2026-12-05"
        const val DATE_06 = "2026-12-06"
        const val TS_100 = 100L
        const val TS_200 = 200L
        const val TS_300 = 300L
        const val TS_400 = 400L
    }
}
