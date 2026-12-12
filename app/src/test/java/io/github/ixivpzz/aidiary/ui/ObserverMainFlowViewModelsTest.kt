package io.github.ixivpzz.aidiary.ui

import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.PresetObservers
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import io.github.ixivpzz.aidiary.domain.repository.PhotoOcrReader
import io.github.ixivpzz.aidiary.domain.repository.RawPhotoMetadata
import io.github.ixivpzz.aidiary.domain.usecase.BuildObserverPromptUseCase
import io.github.ixivpzz.aidiary.domain.usecase.BuildPromptUseCase
import io.github.ixivpzz.aidiary.domain.usecase.DiaryResponseParser
import io.github.ixivpzz.aidiary.domain.usecase.EnsurePresetObserversUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ExtractFactsUseCase
import io.github.ixivpzz.aidiary.domain.usecase.FilterFactsUseCase
import io.github.ixivpzz.aidiary.domain.usecase.GenerateDiaryUseCase
import io.github.ixivpzz.aidiary.domain.usecase.GenerateObserverDiaryUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ObserverResponseParser
import io.github.ixivpzz.aidiary.domain.usecase.PerspectiveSelfChecker
import io.github.ixivpzz.aidiary.domain.usecase.RewriteDiaryOutcome
import io.github.ixivpzz.aidiary.domain.usecase.RewriteDiaryVersionUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ScanPhotosUseCase
import io.github.ixivpzz.aidiary.ui.detail.DetailEvent
import io.github.ixivpzz.aidiary.ui.detail.DetailViewModel
import io.github.ixivpzz.aidiary.ui.generate.GenerateEvent
import io.github.ixivpzz.aidiary.ui.generate.GeneratePhase
import io.github.ixivpzz.aidiary.ui.generate.GenerateViewModel
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObserverMainFlowViewModelsTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val morningMillis = LocalDate.parse(TEST_DATE)
        .atTime(MORNING_HOUR, MINUTE_30)
        .atZone(shanghaiZone)
        .toInstant()
        .toEpochMilli()
    private val eveningMillis = LocalDate.parse(TEST_DATE)
        .atTime(EVENING_HOUR, MINUTE_20)
        .atZone(shanghaiZone)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `rewriteAsFirstPerson creates linked first person diary and preserves observer original`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val original = observerDiary(id = OBS_DIARY_ID, observerId = PresetObservers.ID_WATCHMAN)
        val harness = TestHarness(
            initialDiaries = listOf(original),
            initialObservers = PresetObservers.all,
            responses = listOf(LlmResult.Success(firstPersonJson))
        )

        val outcome = harness.rewriteUseCase.rewriteAsFirstPerson(original)

        assertTrue(outcome is RewriteDiaryOutcome.Success)
        val rewritten = (outcome as RewriteDiaryOutcome.Success).rewrittenDiary
        assertEquals(Perspective.FIRST, rewritten.entry.perspective)
        assertNull(rewritten.entry.observerId)
        assertNull(rewritten.entry.unknowns)
        assertEquals(OBS_DIARY_ID, rewritten.entry.sourceDiaryId)

        val preserved = checkNotNull(harness.diaryRepo.getDiary(OBS_DIARY_ID))
        assertEquals(Perspective.SECOND, preserved.entry.perspective)
        assertEquals(PresetObservers.ID_WATCHMAN, preserved.entry.observerId)
        assertEquals(DEFAULT_UNKNOWNS, preserved.entry.unknowns)

        val versionGroup = harness.diaryRepo.observeVersionGroup(OBS_DIARY_ID, null).first()
        assertEquals(2, versionGroup.size)
        assertEquals(setOf(OBS_DIARY_ID, rewritten.entry.id), versionGroup.map { it.entry.id }.toSet())
    }

    @Test
    fun `rewriteWithObserverId unit07 seeds presets idempotently and links to same version chain`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val original = observerDiary(id = OBS_DIARY_ID, observerId = PresetObservers.ID_WATCHMAN)
        val firstPersonSibling = DiaryWithAssets(
            entry = DiaryEntry(
                id = FIRST_SIBLING_ID,
                localDate = TEST_DATE,
                title = "我自己的记录",
                bodyMd = "今天傍晚回到楼下。",
                mood = DiaryMood.CALM,
                status = DiaryStatus.GENERATED,
                model = "deepseek-chat",
                promptVersion = 1,
                createdAt = BASE_TS,
                updatedAt = BASE_TS,
                observerId = null,
                perspective = Perspective.FIRST,
                sourceDiaryId = OBS_DIARY_ID
            ),
            assets = original.assets
        )
        val harness = TestHarness(
            initialDiaries = listOf(original, firstPersonSibling),
            initialObservers = emptyList(),
            responses = listOf(LlmResult.Success(unit07Json))
        )

        val outcome = harness.rewriteUseCase.rewriteWithObserverId(firstPersonSibling, PresetObservers.ID_UNIT_07)

        assertTrue(outcome is RewriteDiaryOutcome.Success)
        val unit07Diary = (outcome as RewriteDiaryOutcome.Success).rewrittenDiary
        assertEquals(PresetObservers.ID_UNIT_07, unit07Diary.entry.observerId)
        assertEquals(Perspective.SECOND, unit07Diary.entry.perspective)
        assertEquals(OBS_DIARY_ID, unit07Diary.entry.sourceDiaryId)
        assertFalse(unit07Diary.entry.unknowns.isNullOrBlank())

        harness.ensurePresets()
        assertEquals(PRESET_COUNT, harness.observerRepo.getAll().size)
        assertNotNull(harness.observerRepo.getById(PresetObservers.ID_UNIT_07))

        val versionGroup = harness.diaryRepo.observeVersionGroup(OBS_DIARY_ID, null).first()
        assertEquals(PRESET_COUNT, versionGroup.size)
        assertEquals(
            setOf(OBS_DIARY_ID, FIRST_SIBLING_ID, unit07Diary.entry.id),
            versionGroup.map { it.entry.id }.toSet()
        )
    }

    @Test
    fun `generateViewModel defaults to null observer and generates via first person path`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val harness = TestHarness(
            initialObservers = PresetObservers.all,
            metadataByUri = mapOf(
                EVENING_URI to RawPhotoMetadata(EVENING_URI, AssetKind.PHOTO, eveningMillis, TEST_DATE, hash = "he")
            ),
            responses = listOf(LlmResult.Success(firstPersonJson))
        )
        val viewModel = harness.createGenerateViewModel()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.selectedObserverId)
        assertNull(viewModel.uiState.value.selectedObserver)
        assertEquals(PRESET_COUNT, viewModel.uiState.value.availableObservers.size)

        viewModel.onPhotosSelected(listOf(EVENING_URI))
        advanceUntilIdle()
        viewModel.generateDiary()
        advanceUntilIdle()

        val success = viewModel.uiState.value.phase as GeneratePhase.Success
        assertEquals(Perspective.FIRST, success.diary.entry.perspective)
        assertNull(success.diary.entry.observerId)
        assertNull(success.diary.entry.unknowns)
        assertEquals(1, harness.llmClient.calls.size)
        assertTrue(harness.llmClient.calls.single().systemPrompt.contains("第一人称"))
    }

    @Test
    fun `generateViewModel with watchman and daytime office photo enters EmptyFacts without llm call`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val harness = TestHarness(
            initialObservers = PresetObservers.all,
            metadataByUri = mapOf(
                MORNING_URI to RawPhotoMetadata(MORNING_URI, AssetKind.PHOTO, morningMillis, TEST_DATE, hash = "hm")
            )
        )
        val viewModel = harness.createGenerateViewModel()
        advanceUntilIdle()

        viewModel.onPhotosSelected(listOf(MORNING_URI))
        advanceUntilIdle()
        viewModel.selectObserver(PresetObservers.ID_WATCHMAN)
        viewModel.selectPlace(PlaceScope.OFFICE)
        viewModel.generateDiary()
        advanceUntilIdle()

        val phase = viewModel.uiState.value.phase
        assertTrue(phase is GeneratePhase.EmptyFacts)
        assertEquals("守夜人", (phase as GeneratePhase.EmptyFacts).observerName)
        assertTrue(phase.message.contains("守夜人"))
        assertTrue(harness.llmClient.calls.isEmpty())
    }

    @Test
    fun `generateViewModel with watchman and evening home photo succeeds and emits NavigateToDetail`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val harness = TestHarness(
            initialObservers = PresetObservers.all,
            metadataByUri = mapOf(
                EVENING_URI to RawPhotoMetadata(EVENING_URI, AssetKind.PHOTO, eveningMillis, TEST_DATE, hash = "he")
            ),
            responses = listOf(LlmResult.Success(watchmanJson))
        )
        val viewModel = harness.createGenerateViewModel()
        val events = mutableListOf<GenerateEvent>()
        val collectJob = backgroundScope.launch { viewModel.events.collect { events += it } }
        advanceUntilIdle()

        viewModel.onPhotosSelected(listOf(EVENING_URI))
        advanceUntilIdle()
        viewModel.selectObserver(PresetObservers.ID_WATCHMAN)
        viewModel.selectPlace(PlaceScope.HOME)
        viewModel.generateDiary()
        advanceUntilIdle()

        val success = viewModel.uiState.value.phase as GeneratePhase.Success
        assertEquals(PresetObservers.ID_WATCHMAN, success.diary.entry.observerId)
        assertEquals(Perspective.SECOND, success.diary.entry.perspective)
        assertEquals(DEFAULT_UNKNOWNS, success.diary.entry.unknowns)
        assertEquals(1, harness.llmClient.calls.size)
        assertEquals(listOf(GenerateEvent.NavigateToDetail(success.diary.entry.id)), events)
        collectJob.cancel()
    }

    @Test
    fun `detailViewModel loads observer diary with resolved observer attribution and versionGroup`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val original = observerDiary(id = OBS_DIARY_ID, observerId = PresetObservers.ID_WATCHMAN)
        val sibling = observerDiary(
            id = FIRST_SIBLING_ID,
            observerId = null,
            perspective = Perspective.FIRST,
            sourceDiaryId = OBS_DIARY_ID
        )
        val harness = TestHarness(
            initialDiaries = listOf(original, sibling),
            initialObservers = PresetObservers.all
        )
        val viewModel = harness.createDetailViewModel(OBS_DIARY_ID)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.isObserverDiary)
        assertEquals(PresetObservers.watchman, state.observer)
        assertEquals("守夜人", state.observerNamesById[PresetObservers.ID_WATCHMAN])
        assertEquals(setOf(OBS_DIARY_ID, FIRST_SIBLING_ID), state.versionGroup.map { it.entry.id }.toSet())
        assertFalse(state.showSensitiveDayNotice)
    }

    @Test
    fun `detailViewModel rewriteAsFirstPerson emits SwitchDiary and preserves original version`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val original = observerDiary(id = OBS_DIARY_ID, observerId = PresetObservers.ID_WATCHMAN)
        val harness = TestHarness(
            initialDiaries = listOf(original),
            initialObservers = PresetObservers.all,
            responses = listOf(LlmResult.Success(firstPersonJson))
        )
        val viewModel = harness.createDetailViewModel(OBS_DIARY_ID)
        val events = mutableListOf<DetailEvent>()
        val collectJob = backgroundScope.launch { viewModel.events.collect { events += it } }
        advanceUntilIdle()

        viewModel.rewriteAsFirstPerson()
        advanceUntilIdle()

        val switchEvent = events.single() as DetailEvent.SwitchDiary
        val newDiary = checkNotNull(harness.diaryRepo.getDiary(switchEvent.diaryId))
        assertEquals(Perspective.FIRST, newDiary.entry.perspective)
        assertNull(newDiary.entry.observerId)
        assertEquals(OBS_DIARY_ID, newDiary.entry.sourceDiaryId)
        assertNotNull(harness.diaryRepo.getDiary(OBS_DIARY_ID))
        assertEquals(2, viewModel.uiState.value.versionGroup.size)
        assertFalse(viewModel.uiState.value.isRewriting)
        assertNull(viewModel.uiState.value.rewriteErrorMessage)
        collectJob.cancel()
    }

    @Test
    fun `detailViewModel shows sensitive day notice for sad observer diary and switches to unit07`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val sadDiary = observerDiary(
            id = OBS_SAD_ID,
            observerId = PresetObservers.ID_A_CI,
            mood = DiaryMood.SAD
        )
        val harness = TestHarness(
            initialDiaries = listOf(sadDiary),
            initialObservers = PresetObservers.all,
            responses = listOf(LlmResult.Success(unit07Json))
        )
        val viewModel = harness.createDetailViewModel(OBS_SAD_ID)
        val events = mutableListOf<DetailEvent>()
        val collectJob = backgroundScope.launch { viewModel.events.collect { events += it } }
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showSensitiveDayNotice)

        viewModel.rewriteAsRecordMode()
        advanceUntilIdle()

        val switchEvent = events.single() as DetailEvent.SwitchDiary
        val unit07Diary = checkNotNull(harness.diaryRepo.getDiary(switchEvent.diaryId))
        assertEquals(PresetObservers.ID_UNIT_07, unit07Diary.entry.observerId)
        assertEquals(Perspective.SECOND, unit07Diary.entry.perspective)
        assertEquals(OBS_SAD_ID, unit07Diary.entry.sourceDiaryId)
        assertTrue(viewModel.uiState.value.sensitiveDayBannerDismissed)
        assertFalse(viewModel.uiState.value.showSensitiveDayNotice)
        assertFalse(viewModel.uiState.value.isRewriting)
        collectJob.cancel()
    }

    @Test
    fun `detailViewModel rewriteWithObserver from first person creates linked observer version and inline ocr runs`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val firstPersonDiary = observerDiary(
                id = FIRST_SIBLING_ID,
                observerId = null,
                perspective = Perspective.FIRST
            )
            val ocrCalls = mutableListOf<String>()
            val ocrReader = object : PhotoOcrReader {
                override suspend fun extractText(uri: String): String {
                    ocrCalls += uri
                    return "购物小票：关东煮 18 元"
                }
            }
            val harness = TestHarness(
                initialDiaries = listOf(firstPersonDiary),
                initialObservers = PresetObservers.all,
                responses = listOf(LlmResult.Success(watchmanJson)),
                photoOcrReader = ocrReader
            )
            val viewModel = harness.createDetailViewModel(FIRST_SIBLING_ID)
            val events = mutableListOf<DetailEvent>()
            val collectJob = backgroundScope.launch { viewModel.events.collect { events += it } }
            advanceUntilIdle()

            assertEquals(PRESET_COUNT, viewModel.uiState.value.availableObservers.size)
            viewModel.rewriteWithObserver(PresetObservers.ID_A_CI)
            advanceUntilIdle()

            val switchEvent = events.single() as DetailEvent.SwitchDiary
            val aciDiary = checkNotNull(harness.diaryRepo.getDiary(switchEvent.diaryId))
            assertEquals(PresetObservers.ID_A_CI, aciDiary.entry.observerId)
            assertEquals(Perspective.SECOND, aciDiary.entry.perspective)
            assertEquals(FIRST_SIBLING_ID, aciDiary.entry.sourceDiaryId)
            assertEquals(listOf(EVENING_URI), ocrCalls)
            assertTrue(harness.llmClient.calls.single().systemPrompt.contains("购物小票：关东煮 18 元"))
            assertNotNull(harness.diaryRepo.getDiary(FIRST_SIBLING_ID))
            collectJob.cancel()
        }

    private fun observerDiary(
        id: String,
        observerId: String?,
        mood: DiaryMood = DiaryMood.CALM,
        perspective: Perspective = Perspective.SECOND,
        sourceDiaryId: String? = null
    ): DiaryWithAssets = DiaryWithAssets(
        entry = DiaryEntry(
            id = id,
            localDate = TEST_DATE,
            title = "楼道里的雨伞",
            bodyMd = "你傍晚拎着东西回家，雨已经停了。我没问。",
            mood = mood,
            status = DiaryStatus.GENERATED,
            model = "deepseek-chat",
            promptVersion = BuildObserverPromptUseCase.OBSERVER_PROMPT_VERSION,
            createdAt = BASE_TS,
            updatedAt = BASE_TS,
            observerId = observerId,
            perspective = perspective,
            unknowns = if (perspective == Perspective.SECOND) DEFAULT_UNKNOWNS else null,
            sourceDiaryId = sourceDiaryId
        ),
        assets = listOf(
            SourceAsset(
                id = "asset-1",
                diaryId = id,
                kind = AssetKind.PHOTO,
                uri = EVENING_URI,
                takenAt = eveningMillis
            )
        )
    )

    private class TestHarness(
        initialDiaries: List<DiaryWithAssets> = emptyList(),
        initialObservers: List<Observer> = emptyList(),
        metadataByUri: Map<String, RawPhotoMetadata> = emptyMap(),
        responses: List<LlmResult<String>> = emptyList(),
        shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai"),
        photoOcrReader: PhotoOcrReader? = null
    ) {
        val diaryRepo = FakeDiaryRepository(initialDiaries)
        val observerRepo = FakeObserverRepository(initialObservers)
        val llmClient = FakeLlmClient(responses = ArrayDeque(responses))
        private val assetRepo = FakeAssetRepository()
        private val settingsRepo = FakeSettingsRepository(
            initialConfig = ApiConfig(
                id = "cfg-1",
                provider = ApiProvider.DEEPSEEK,
                baseUrl = ApiProvider.DEEPSEEK.defaultBaseUrl,
                model = ApiProvider.DEEPSEEK.defaultModel,
                keyAlias = "alias-1",
                createdAt = BASE_TS
            ),
            storedKey = "sk-test-observer-key-123456"
        )
        private var clock = BASE_TS
        private var photoSeq = 0
        private var diarySeq = 0
        private val nextClock: () -> Long = {
            clock += CLOCK_STEP_MS
            clock
        }
        private val nextDiaryId: () -> String = {
            diarySeq += 1
            "generated-diary-$diarySeq"
        }
        private val scanPhotosUseCase = ScanPhotosUseCase(
            photoMetadataReader = FakePhotoMetadataReader(metadataByUri, TEST_DATE),
            assetRepository = assetRepo,
            clockMillis = nextClock,
            idGenerator = {
                photoSeq += 1
                "photo-$photoSeq"
            },
            zoneIdProvider = { shanghaiZone }
        )
        private val generateDiaryUseCase = GenerateDiaryUseCase(
            settingsRepository = settingsRepo,
            diaryRepository = diaryRepo,
            assetRepository = assetRepo,
            imageEncoder = FakeImageEncoder(),
            llmClient = llmClient,
            buildPromptUseCase = BuildPromptUseCase { shanghaiZone },
            diaryResponseParser = DiaryResponseParser(),
            clockMillis = nextClock,
            idGenerator = nextDiaryId
        )
        private val generateObserverDiaryUseCase = GenerateObserverDiaryUseCase(
            settingsRepository = settingsRepo,
            diaryRepository = diaryRepo,
            assetRepository = assetRepo,
            imageEncoder = FakeImageEncoder(),
            llmClient = llmClient,
            extractFactsUseCase = ExtractFactsUseCase(zoneIdProvider = { shanghaiZone }),
            filterFactsUseCase = FilterFactsUseCase(zoneIdProvider = { shanghaiZone }),
            buildObserverPromptUseCase = BuildObserverPromptUseCase(zoneIdProvider = { shanghaiZone }),
            observerResponseParser = ObserverResponseParser(),
            perspectiveSelfChecker = PerspectiveSelfChecker(),
            photoOcrReader = photoOcrReader,
            clockMillis = nextClock,
            idGenerator = nextDiaryId
        )
        val ensurePresets = EnsurePresetObserversUseCase(observerRepo)
        val rewriteUseCase = RewriteDiaryVersionUseCase(
            diaryRepository = diaryRepo,
            observerRepository = observerRepo,
            generateDiaryUseCase = generateDiaryUseCase,
            generateObserverDiaryUseCase = generateObserverDiaryUseCase,
            ensurePresetObserversUseCase = ensurePresets
        )
        val createGenerateViewModel: () -> GenerateViewModel = {
            GenerateViewModel(
                initialDiaryId = null,
                scanPhotosUseCase = scanPhotosUseCase,
                generateDiaryUseCase = generateDiaryUseCase,
                diaryRepository = diaryRepo,
                settingsRepository = settingsRepo,
                todayDateProvider = { TEST_DATE },
                clockMillis = nextClock,
                observerRepository = observerRepo,
                ensurePresetObserversUseCase = ensurePresets,
                generateObserverDiaryUseCase = generateObserverDiaryUseCase
            )
        }
        val createDetailViewModel: (String) -> DetailViewModel = { targetId ->
            DetailViewModel(
                diaryId = targetId,
                diaryRepository = diaryRepo,
                clockMillis = nextClock,
                observerRepository = observerRepo,
                rewriteDiaryVersionUseCase = rewriteUseCase
            )
        }
    }

    private class FakeObserverRepository(initialObservers: List<Observer> = emptyList()) : ObserverRepository {
        private val store = MutableStateFlow(initialObservers.associateBy { it.id })

        override fun observeAll(): Flow<List<Observer>> = store.map { map ->
            map.values.sortedWith(compareByDescending<Observer> { it.isPreset }.thenBy { it.createdAt })
        }

        override fun observeById(id: String): Flow<Observer?> = store.map { it[id] }

        override suspend fun getAll(): List<Observer> =
            store.value.values.sortedWith(compareByDescending<Observer> { it.isPreset }.thenBy { it.createdAt })

        override suspend fun getById(id: String): Observer? = store.value[id]

        override suspend fun upsert(observer: Observer) {
            store.value = store.value + (observer.id to observer)
        }

        override suspend fun upsertAll(observers: List<Observer>) {
            if (observers.isEmpty()) return
            store.value = store.value + observers.associateBy { it.id }
        }

        override suspend fun setTeasingDisabled(observerId: String, disabled: Boolean) {
            val current = store.value[observerId] ?: return
            store.value = store.value + (observerId to current.copy(teasingDisabled = disabled))
        }

        override suspend fun deleteObserver(observerId: String) {
            store.value = store.value - observerId
        }
    }

    private companion object {
        const val TEST_DATE = "2026-12-12"
        const val OBS_DIARY_ID = "obs-diary-1"
        const val OBS_SAD_ID = "obs-sad-1"
        const val FIRST_SIBLING_ID = "first-sibling-2"
        const val MORNING_URI = "content://p/morning-office"
        const val EVENING_URI = "content://p/evening-home"
        const val DEFAULT_UNKNOWNS = "没看见你白天去了哪里。"
        const val BASE_TS = 1_765_000_000_000L
        const val CLOCK_STEP_MS = 1_000L
        const val MORNING_HOUR = 10
        const val EVENING_HOUR = 19
        const val MINUTE_20 = 20
        const val MINUTE_30 = 30
        const val PRESET_COUNT = 3

        val firstPersonJson = """
            {
              "title": "傍晚回家",
              "body_md": "今天傍晚走回家的路上风很轻，我按下了快门。",
              "mood": "calm",
              "highlights": ["晚归"],
              "sources": []
            }
        """.trimIndent()

        val watchmanJson = """
            {
              "title": "楼道微光",
              "body_md": "你傍晚拎着袋子回来，雨已经停了。我没问。",
              "mood": "calm",
              "seen": [{"fact_id": "f1", "how": "楼下看见你回来"}],
              "unknowns": "没看见你白天去了哪里。"
            }
        """.trimIndent()

        val unit07Json = """
            {
              "title": "归档记录 1212",
              "body_md": "19:20，你回到住处并拍摄一张照片。其余时段轨迹未登记。",
              "mood": "calm",
              "seen": [{"fact_id": "f1", "how": "19:20 照片时间戳记录"}],
              "unknowns": "当日白天工作区活动未采集。"
            }
        """.trimIndent()
    }
}
