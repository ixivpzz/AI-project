package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.Fact
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverGenerationOutcome
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.PresetObservers
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import io.github.ixivpzz.aidiary.domain.repository.LlmCompletionRequest
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import io.github.ixivpzz.aidiary.ui.FakeAssetRepository
import io.github.ixivpzz.aidiary.ui.FakeDiaryRepository
import io.github.ixivpzz.aidiary.ui.FakeLlmClient
import io.github.ixivpzz.aidiary.ui.FakeSettingsRepository
import io.github.ixivpzz.aidiary.ui.MainDispatcherRule
import io.github.ixivpzz.aidiary.ui.settings.SettingsViewModel
import io.github.ixivpzz.aidiary.ui.timeline.TimelineViewModel
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObserverAcceptanceTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val targetDate = LocalDate.parse(TEST_DATE)
    private val perspectiveChecker = PerspectiveSelfChecker()

    @Test
    fun `mixed materials feed all three presets with strict scope and perspective checks`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val scenario = MixedScenario()
        val harness = AcceptanceHarness(
            initialDiaries = listOf(scenario.history5Days, scenario.history15Days),
            initialObservers = PresetObservers.all,
            responses = listOf(
                LlmResult.Success(watchmanMixedJson),
                LlmResult.Success(aciMixedJson),
                LlmResult.Success(unit07MixedJson)
            )
        )

        val watchmanOutcome = harness.generateObserverDiary.generate(
            observer = PresetObservers.watchman,
            localDate = TEST_DATE,
            assets = scenario.assets,
            explicitFacts = scenario.facts
        )
        val aciOutcome = harness.generateObserverDiary.generate(
            observer = PresetObservers.aCi,
            localDate = TEST_DATE,
            assets = scenario.assets,
            explicitFacts = scenario.facts
        )
        val unit07Outcome = harness.generateObserverDiary.generate(
            observer = PresetObservers.unit07,
            localDate = TEST_DATE,
            assets = scenario.assets,
            explicitFacts = scenario.facts
        )

        assertPresetGeneration(
            outcome = watchmanOutcome,
            observer = PresetObservers.watchman,
            encodedAssetIds = harness.imageEncoder.invocations[0],
            request = harness.llmClient.calls[0],
            expectedAssetIds = listOf(ASSET_HOME_ID),
            mustContain = WATCHMAN_MUST_CONTAIN,
            mustNotContain = WATCHMAN_FORBIDDEN
        )
        assertPresetGeneration(
            outcome = aciOutcome,
            observer = PresetObservers.aCi,
            encodedAssetIds = harness.imageEncoder.invocations[1],
            request = harness.llmClient.calls[1],
            expectedAssetIds = listOf(ASSET_OFFICE_ID, ASSET_SCREENSHOT_ID, ASSET_HOME_ID),
            mustContain = ACI_MUST_CONTAIN,
            mustNotContain = ACI_FORBIDDEN
        )
        assertPresetGeneration(
            outcome = unit07Outcome,
            observer = PresetObservers.unit07,
            encodedAssetIds = harness.imageEncoder.invocations[2],
            request = harness.llmClient.calls[2],
            expectedAssetIds = listOf(ASSET_OFFICE_ID, ASSET_HOME_ID),
            mustContain = UNIT07_MUST_CONTAIN,
            mustNotContain = UNIT07_FORBIDDEN
        )
    }

    @Test
    fun `generate without explicitFacts auto loads recent and all historical diaries by memory scope`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val scenario = MixedScenario()
        val harness = AcceptanceHarness(
            initialDiaries = listOf(scenario.history5Days, scenario.history15Days),
            initialObservers = PresetObservers.all,
            responses = listOf(
                LlmResult.Success(watchmanMixedJson),
                LlmResult.Success(aciMixedJson),
                LlmResult.Success(unit07MixedJson)
            )
        )
        val homeOnly = listOf(scenario.eveningHomePhoto)

        harness.generateObserverDiary.generate(
            observer = PresetObservers.watchman,
            localDate = TEST_DATE,
            assets = homeOnly,
            defaultPlace = "家"
        )
        harness.generateObserverDiary.generate(
            observer = PresetObservers.aCi,
            localDate = TEST_DATE,
            assets = homeOnly,
            defaultPlace = "家"
        )
        harness.generateObserverDiary.generate(
            observer = PresetObservers.unit07,
            localDate = TEST_DATE,
            assets = homeOnly,
            defaultPlace = "家"
        )

        val watchmanPrompt = harness.llmClient.calls[0].systemPrompt
        assertFalse(watchmanPrompt.contains("12-07"))
        assertFalse(watchmanPrompt.contains("11-27"))

        val aciPrompt = harness.llmClient.calls[1].systemPrompt
        assertTrue(aciPrompt.contains("12-07"))
        assertTrue(aciPrompt.contains("五天前夜跑"))
        assertFalse(aciPrompt.contains("11-27"))
        assertFalse(aciPrompt.contains("十五天前体检"))

        val unit07Prompt = harness.llmClient.calls[2].systemPrompt
        assertTrue(unit07Prompt.contains("12-07"))
        assertTrue(unit07Prompt.contains("11-27"))
        assertTrue(unit07Prompt.contains("十五天前体检"))
    }

    @Test
    fun `rewriteAsFirstPerson creates linked first person diary and preserves watchman version`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val scenario = MixedScenario()
        val harness = AcceptanceHarness(
            initialObservers = PresetObservers.all,
            responses = listOf(
                LlmResult.Success(watchmanMixedJson),
                LlmResult.Success(firstPersonRewriteJson)
            )
        )

        val generated = harness.generateObserverDiary.generate(
            observer = PresetObservers.watchman,
            localDate = TEST_DATE,
            assets = listOf(scenario.eveningHomePhoto),
            defaultPlace = "家"
        ) as ObserverGenerationOutcome.Success
        val originalId = generated.diary.entry.id

        val rewriteOutcome = harness.rewriteUseCase.rewriteAsFirstPerson(generated.diary)
        assertTrue(rewriteOutcome is RewriteDiaryOutcome.Success)
        val rewritten = (rewriteOutcome as RewriteDiaryOutcome.Success).rewrittenDiary

        assertEquals(Perspective.FIRST, rewritten.entry.perspective)
        assertNull(rewritten.entry.observerId)
        assertNull(rewritten.entry.unknowns)
        assertEquals(originalId, rewritten.entry.sourceDiaryId)
        assertTrue(harness.llmClient.calls[1].systemPrompt.contains("第一人称"))

        val preserved = checkNotNull(harness.diaryRepo.getDiary(originalId))
        assertEquals(Perspective.SECOND, preserved.entry.perspective)
        assertEquals(PresetObservers.ID_WATCHMAN, preserved.entry.observerId)
        assertEquals(generated.diary.entry.bodyMd, preserved.entry.bodyMd)
        assertEquals(generated.diary.entry.unknowns, preserved.entry.unknowns)

        val fromOriginal = harness.diaryRepo.observeVersionGroup(originalId, null).first()
        val fromRewritten = harness.diaryRepo
            .observeVersionGroup(rewritten.entry.id, rewritten.entry.sourceDiaryId)
            .first()
        val expectedIds = setOf(originalId, rewritten.entry.id)
        assertEquals(expectedIds, fromOriginal.map { it.entry.id }.toSet())
        assertEquals(expectedIds, fromRewritten.map { it.entry.id }.toSet())
    }

    @Test
    fun `sensitive day settings teasing toggle and unit07 rewrite preserve safety and originals`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val scenario = MixedScenario()
        val harness = AcceptanceHarness(
            responses = listOf(
                LlmResult.Success(aciSadJson),
                LlmResult.Success(unit07MixedJson)
            )
        )

        val settingsVm = SettingsViewModel(
            settingsRepository = harness.settingsRepo,
            llmClient = harness.llmClient,
            observerRepository = harness.observerRepo,
            ensurePresetObserversUseCase = harness.ensurePresets
        )
        advanceUntilIdle()

        val initialObservers = settingsVm.uiState.value.observers
        assertEquals(PRESET_COUNT, initialObservers.size)
        assertEquals(PresetObservers.ID_A_CI, initialObservers.first().id)
        assertEquals(ObserverRelationship.TEASE, initialObservers.first().relationship)
        assertFalse(initialObservers.first().teasingDisabled)

        settingsVm.setObserverTeasingDisabled(PresetObservers.ID_A_CI, true)
        advanceUntilIdle()

        val updatedStateAci = settingsVm.uiState.value.observers.first { it.id == PresetObservers.ID_A_CI }
        val persistedAci = checkNotNull(harness.observerRepo.getById(PresetObservers.ID_A_CI))
        assertTrue(updatedStateAci.teasingDisabled)
        assertTrue(persistedAci.teasingDisabled)

        val softenedPrompt = BuildObserverPromptUseCase(zoneIdProvider = { shanghaiZone })
            .build(
                observer = persistedAci,
                filteredFacts = emptyList(),
                targetLocalDate = TEST_DATE
            )
            .systemPrompt
        assertTrue(softenedPrompt.contains("关系：陪伴"))
        assertFalse(softenedPrompt.contains("关系：调侃"))
        assertTrue(softenedPrompt.contains("绝不调侃、挖苦、讽刺或居高临下地评价记录对象"))
        assertTrue(softenedPrompt.contains("已关闭调侃，保持克制与友善"))
        assertTrue(softenedPrompt.contains("已开启调侃限制"))

        val sadOutcome = harness.generateObserverDiary.generate(
            observer = PresetObservers.aCi,
            localDate = TEST_DATE,
            assets = listOf(scenario.eveningHomePhoto),
            defaultPlace = "家"
        ) as ObserverGenerationOutcome.Success
        assertEquals(DiaryMood.SAD, sadOutcome.diary.entry.mood)

        val rewriteOutcome = harness.rewriteUseCase.rewriteWithObserverId(
            sourceDiary = sadOutcome.diary,
            targetObserverId = PresetObservers.ID_UNIT_07
        )
        assertTrue(rewriteOutcome is RewriteDiaryOutcome.Success)
        val unit07Diary = (rewriteOutcome as RewriteDiaryOutcome.Success).rewrittenDiary
        assertEquals(PresetObservers.ID_UNIT_07, unit07Diary.entry.observerId)
        assertEquals(Perspective.SECOND, unit07Diary.entry.perspective)
        assertEquals(sadOutcome.diary.entry.id, unit07Diary.entry.sourceDiaryId)
        assertFalse(unit07Diary.entry.unknowns.isNullOrBlank())

        val preservedAci = checkNotNull(harness.diaryRepo.getDiary(sadOutcome.diary.entry.id))
        assertEquals(PresetObservers.ID_A_CI, preservedAci.entry.observerId)
        assertEquals(DiaryMood.SAD, preservedAci.entry.mood)
        assertEquals(sadOutcome.diary.entry.bodyMd, preservedAci.entry.bodyMd)
        val group = harness.diaryRepo.observeVersionGroup(sadOutcome.diary.entry.id, null).first()
        assertEquals(setOf(sadOutcome.diary.entry.id, unit07Diary.entry.id), group.map { it.entry.id }.toSet())
    }

    @Test
    fun `empty facts return reason specific Chinese hints and timeline maps observer names`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val scenario = MixedScenario()
        val customCat = PresetObservers.watchman.copy(
            id = CUSTOM_CAT_ID,
            name = "窗台黑猫",
            isPreset = false,
            createdAt = BASE_TS
        )
        val harness = AcceptanceHarness(
            initialDiaries = listOf(scenario.history5Days, scenario.history15Days),
            initialObservers = PresetObservers.all + customCat
        )

        val placeMismatch = harness.generateObserverDiary.generate(
            observer = PresetObservers.watchman,
            localDate = TEST_DATE,
            assets = listOf(scenario.eveningHomePhoto),
            defaultPlace = "公司"
        )
        assertTrue(placeMismatch is ObserverGenerationOutcome.EmptyFacts)
        val placeMessage = (placeMismatch as ObserverGenerationOutcome.EmptyFacts).userMessage
        assertTrue(placeMessage.contains("守夜人"))
        assertTrue(placeMessage.contains("地点不在可见范围内"))

        val timeMismatch = harness.generateObserverDiary.generate(
            observer = PresetObservers.watchman,
            localDate = TEST_DATE,
            assets = listOf(scenario.morningOfficePhoto),
            defaultPlace = "家"
        )
        assertTrue(timeMismatch is ObserverGenerationOutcome.EmptyFacts)
        val timeMessage = (timeMismatch as ObserverGenerationOutcome.EmptyFacts).userMessage
        assertTrue(timeMessage.contains("守夜人"))
        assertTrue(timeMessage.contains("仅在「傍晚」出现"))

        assertTrue(harness.llmClient.calls.isEmpty())
        assertTrue(harness.imageEncoder.invocations.isEmpty())

        val timelineWithObservers = TimelineViewModel(
            diaryRepository = harness.diaryRepo,
            settingsRepository = harness.settingsRepo,
            observerRepository = harness.observerRepo
        )
        advanceUntilIdle()

        val withObserverState = timelineWithObservers.uiState.value
        assertFalse(withObserverState.isLoading)
        assertEquals("守夜人", withObserverState.observerNamesById[PresetObservers.ID_WATCHMAN])
        assertEquals("阿刺", withObserverState.observerNamesById[PresetObservers.ID_A_CI])
        assertEquals("编号 07", withObserverState.observerNamesById[PresetObservers.ID_UNIT_07])
        assertEquals("窗台黑猫", withObserverState.observerNamesById[CUSTOM_CAT_ID])
        assertEquals(listOf(HISTORY_5D_DATE, HISTORY_15D_DATE), withObserverState.sections.map { it.localDate })

        val timelineWithoutObservers = TimelineViewModel(
            diaryRepository = harness.diaryRepo,
            settingsRepository = harness.settingsRepo
        )
        advanceUntilIdle()

        val compatState = timelineWithoutObservers.uiState.value
        assertFalse(compatState.isLoading)
        assertTrue(compatState.observerNamesById.isEmpty())
        assertEquals(listOf(HISTORY_5D_DATE, HISTORY_15D_DATE), compatState.sections.map { it.localDate })
    }

    private fun assertPresetGeneration(
        outcome: ObserverGenerationOutcome,
        observer: Observer,
        encodedAssetIds: List<String>,
        request: LlmCompletionRequest,
        expectedAssetIds: List<String>,
        mustContain: List<String>,
        mustNotContain: List<String>
    ) {
        assertTrue("Expected success for ${observer.name}", outcome is ObserverGenerationOutcome.Success)
        val success = outcome as ObserverGenerationOutcome.Success
        val entry = success.diary.entry

        assertEquals(expectedAssetIds, encodedAssetIds)
        assertEquals(expectedAssetIds, request.images.map { it.assetId })
        mustContain.forEach { token ->
            assertTrue("${observer.name} prompt missing: $token", request.systemPrompt.contains(token))
        }
        mustNotContain.forEach { forbidden ->
            assertFalse("${observer.name} prompt leaked: $forbidden", request.systemPrompt.contains(forbidden))
        }

        assertFalse("${observer.name} unknowns must be non-blank", entry.unknowns.isNullOrBlank())
        assertTrue(success.perspectiveCheck.passed)
        val selfCheck = perspectiveChecker.check(
            bodyMd = entry.bodyMd,
            unknowns = entry.unknowns,
            observer = observer,
            perspective = Perspective.SECOND
        )
        assertTrue("${observer.name} perspective violations: ${selfCheck.violations}", selfCheck.passed)
        assertTrue(selfCheck.violations.isEmpty())
        assertFalse(
            "${observer.name} leaked third-person pronoun",
            entry.bodyMd.contains("他") || entry.bodyMd.contains("她")
        )
        if (observer.selfReference.isNullOrBlank()) {
            assertFalse("${observer.name} must omit self pronoun", entry.bodyMd.contains("我"))
        }
    }

    private fun epochAt(daysAgo: Long = 0L, hour: Int, minute: Int): Long = targetDate
        .minusDays(daysAgo)
        .atTime(LocalTime.of(hour, minute))
        .atZone(shanghaiZone)
        .toInstant()
        .toEpochMilli()

    private inner class MixedScenario {
        val morningOfficePhoto = SourceAsset(
            id = ASSET_OFFICE_ID,
            diaryId = "",
            kind = AssetKind.PHOTO,
            uri = "content://media/office-930",
            takenAt = epochAt(hour = MORNING_HOUR, minute = MINUTE_30),
            lat = OFFICE_LAT,
            lng = OFFICE_LNG,
            ocrText = "机密季度财报：林晓汇报研发预算",
            caption = "上午在公司和林晓开项目会议"
        )
        val chatScreenshot = SourceAsset(
            id = ASSET_SCREENSHOT_ID,
            diaryId = "",
            kind = AssetKind.SCREENSHOT,
            uri = "content://media/chat-1415",
            takenAt = epochAt(hour = AFTERNOON_HOUR, minute = MINUTE_15),
            ocrText = "林晓转账 128 元，外卖账单已核对",
            caption = "午后聊天与账单截图"
        )
        val eveningHomePhoto = SourceAsset(
            id = ASSET_HOME_ID,
            diaryId = "",
            kind = AssetKind.PHOTO,
            uri = "content://media/home-1920",
            takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_20),
            lat = HOME_LAT,
            lng = HOME_LNG,
            ocrText = "门牌 302 快递柜取件码 8842",
            caption = "傍晚在家门口遇见林晓"
        )
        val history5Days = DiaryWithAssets(
            entry = DiaryEntry(
                id = "hist-5d",
                localDate = HISTORY_5D_DATE,
                title = "五天前夜跑",
                bodyMd = "傍晚和林晓沿江跑了五公里。",
                mood = DiaryMood.CALM,
                status = DiaryStatus.GENERATED,
                model = MODEL_NAME,
                promptVersion = 1,
                createdAt = BASE_TS,
                updatedAt = BASE_TS
            ),
            assets = emptyList()
        )
        val history15Days = DiaryWithAssets(
            entry = DiaryEntry(
                id = "hist-15d",
                localDate = HISTORY_15D_DATE,
                title = "十五天前体检",
                bodyMd = "一早去医院完成年度体检。",
                mood = DiaryMood.NEUTRAL,
                status = DiaryStatus.GENERATED,
                model = MODEL_NAME,
                promptVersion = 1,
                createdAt = BASE_TS - CLOCK_STEP_MS,
                updatedAt = BASE_TS - CLOCK_STEP_MS
            ),
            assets = emptyList()
        )
        val assets = listOf(morningOfficePhoto, chatScreenshot, eveningHomePhoto)
        val facts: List<Fact> = buildMixedFacts()

        private fun buildMixedFacts(): List<Fact> {
            val extractor = ExtractFactsUseCase(zoneIdProvider = { shanghaiZone })
            val combined = extractor.extract(TEST_DATE, listOf(morningOfficePhoto), defaultPlace = "公司") +
                extractor.extract(TEST_DATE, listOf(chatScreenshot), defaultPlace = "公司") +
                extractor.extract(TEST_DATE, listOf(eveningHomePhoto), defaultPlace = "家") +
                extractor.extract(
                    localDate = TEST_DATE,
                    assets = emptyList(),
                    historicalDiaries = listOf(history5Days, history15Days)
                )
            return combined.mapIndexed { idx, fact ->
                val mentionsLinXiao = fact.what.contains("林晓") || fact.ocrText.orEmpty().contains("林晓")
                fact.copy(
                    id = "mix-${idx + 1}",
                    personNames = if (mentionsLinXiao) listOf("林晓") else emptyList()
                )
            }
        }
    }

    private inner class AcceptanceHarness(
        initialDiaries: List<DiaryWithAssets> = emptyList(),
        initialObservers: List<Observer> = emptyList(),
        responses: List<LlmResult<String>> = emptyList()
    ) {
        val diaryRepo = HistoryAwareDiaryRepository(FakeDiaryRepository(initialDiaries))
        val observerRepo = AcceptanceObserverRepository(initialObservers)
        val imageEncoder = TrackingImageEncoder()
        val llmClient = FakeLlmClient(responses = ArrayDeque(responses))
        val settingsRepo = FakeSettingsRepository(
            initialConfig = ApiConfig(
                id = "cfg-accept",
                provider = ApiProvider.DEEPSEEK,
                baseUrl = ApiProvider.DEEPSEEK.defaultBaseUrl,
                model = MODEL_NAME,
                keyAlias = "alias-accept",
                createdAt = BASE_TS
            ),
            storedKey = "sk-acceptance-test-key-12345"
        )
        private val assetRepo = FakeAssetRepository()
        private var clock = BASE_TS
        private var diarySeq = 0
        private val nextClock: () -> Long = {
            clock += CLOCK_STEP_MS
            clock
        }
        private val nextDiaryId: () -> String = {
            diarySeq += 1
            "accept-diary-$diarySeq"
        }
        val ensurePresets = EnsurePresetObserversUseCase(observerRepo)
        val generateDiaryUseCase = GenerateDiaryUseCase(
            settingsRepository = settingsRepo,
            diaryRepository = diaryRepo,
            assetRepository = assetRepo,
            imageEncoder = imageEncoder,
            llmClient = llmClient,
            buildPromptUseCase = BuildPromptUseCase { shanghaiZone },
            diaryResponseParser = DiaryResponseParser(),
            clockMillis = nextClock,
            idGenerator = nextDiaryId
        )
        val generateObserverDiary = GenerateObserverDiaryUseCase(
            settingsRepository = settingsRepo,
            diaryRepository = diaryRepo,
            assetRepository = assetRepo,
            imageEncoder = imageEncoder,
            llmClient = llmClient,
            extractFactsUseCase = ExtractFactsUseCase(zoneIdProvider = { shanghaiZone }),
            filterFactsUseCase = FilterFactsUseCase(zoneIdProvider = { shanghaiZone }),
            buildObserverPromptUseCase = BuildObserverPromptUseCase(zoneIdProvider = { shanghaiZone }),
            observerResponseParser = ObserverResponseParser(),
            perspectiveSelfChecker = perspectiveChecker,
            clockMillis = nextClock,
            idGenerator = nextDiaryId
        )
        val rewriteUseCase = RewriteDiaryVersionUseCase(
            diaryRepository = diaryRepo,
            observerRepository = observerRepo,
            generateDiaryUseCase = generateDiaryUseCase,
            generateObserverDiaryUseCase = generateObserverDiary,
            ensurePresetObserversUseCase = ensurePresets
        )
    }

    private class HistoryAwareDiaryRepository(private val delegate: FakeDiaryRepository) : DiaryRepository by delegate {
        override suspend fun getRecentDiaries(sinceLocalDate: String): List<DiaryWithAssets> =
            delegate.observeTimeline().first()
                .filter { it.entry.deletedAt == null && it.entry.localDate >= sinceLocalDate }
                .sortedWith(
                    compareByDescending<DiaryWithAssets> { it.entry.localDate }
                        .thenByDescending { it.entry.createdAt }
                )

        override suspend fun getAllDiaries(): List<DiaryWithAssets> = delegate.observeTimeline().first()
            .filter { it.entry.deletedAt == null }
            .sortedWith(
                compareByDescending<DiaryWithAssets> { it.entry.localDate }
                    .thenByDescending { it.entry.createdAt }
            )
    }

    private class TrackingImageEncoder : ImageEncoder {
        val invocations = mutableListOf<List<String>>()

        override suspend fun compressForUpload(
            assets: List<SourceAsset>,
            maxCount: Int,
            maxLongEdgePx: Int,
            jpegQuality: Int,
            maxTotalPayloadBytes: Int
        ): List<CompressedImagePayload> {
            val selected = assets.take(maxCount)
            invocations += selected.map { it.id }
            return selected.map { CompressedImagePayload(it.id, "AQID", FAKE_IMAGE_BYTES) }
        }
    }

    private class AcceptanceObserverRepository(initialObservers: List<Observer> = emptyList()) : ObserverRepository {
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
        const val HISTORY_5D_DATE = "2026-12-07"
        const val HISTORY_15D_DATE = "2026-11-27"
        const val ASSET_OFFICE_ID = "asset-morning-office"
        const val ASSET_SCREENSHOT_ID = "asset-chat-screenshot"
        const val ASSET_HOME_ID = "asset-evening-home"
        const val CUSTOM_CAT_ID = "custom-cat"
        const val MODEL_NAME = "deepseek-chat"
        const val BASE_TS = 1_765_000_000_000L
        const val CLOCK_STEP_MS = 1_000L
        const val MORNING_HOUR = 9
        const val AFTERNOON_HOUR = 14
        const val EVENING_HOUR = 19
        const val MINUTE_15 = 15
        const val MINUTE_20 = 20
        const val MINUTE_30 = 30
        const val PRESET_COUNT = 3
        const val FAKE_IMAGE_BYTES = 4
        const val OFFICE_LAT = 31.23
        const val OFFICE_LNG = 121.47
        const val HOME_LAT = 31.20
        const val HOME_LNG = 121.43

        val WATCHMAN_MUST_CONTAIN = listOf("19:20", "傍晚在家门口遇见一个人", "一个人")
        val WATCHMAN_FORBIDDEN = listOf(
            "公司",
            "会议",
            "上午",
            "09:30",
            "14:15",
            "截图",
            "账单",
            "聊天",
            "机密",
            "门牌 302",
            "画面文字摘录",
            "林晓",
            "12-07",
            "五天前",
            "11-27",
            "十五天前",
            "位置记录"
        )
        val ACI_MUST_CONTAIN = listOf(
            "上午在公司和一个人开项目会议",
            "午后聊天与账单截图",
            "傍晚在家门口遇见一个人",
            "画面文字摘录：机密季度财报：一个人汇报研发预算",
            "画面文字摘录：一个人转账 128 元，外卖账单已核对",
            "画面文字摘录：门牌 302 快递柜取件码 8842",
            """"source":"screenshot"""",
            "12-07",
            "五天前夜跑",
            "一个人"
        )
        val ACI_FORBIDDEN = listOf("林晓", "11-27", "十五天前", "年度体检", "位置记录")
        val UNIT07_MUST_CONTAIN = listOf(
            "上午在公司和林晓开项目会议",
            "傍晚在家门口遇见林晓",
            "位置记录（约 31.23, 121.47）",
            "位置记录（约 31.20, 121.43）",
            """"source":"location"""",
            "12-07",
            "五天前夜跑",
            "11-27",
            "十五天前体检",
            "林晓"
        )
        val UNIT07_FORBIDDEN = listOf(
            "screenshot",
            "聊天与账单截图",
            "机密季度财报",
            "外卖账单已核对",
            "门牌 302",
            "画面文字摘录",
            "一个人"
        )

        val watchmanMixedJson = """
            {
              "title": "门口的晚风",
              "body_md": "你傍晚回到家门口时脚步停了一会，手里还拎着东西。我站在门卫室窗边看了一眼，没有打招呼。",
              "mood": "calm",
              "seen": [{"fact_id": "mix-4", "how": "门卫室灯下看见你回来"}],
              "unknowns": "没看见你白天在外面忙了什么。"
            }
        """.trimIndent()

        val aciMixedJson = """
            {
              "title": "又在对账单",
              "body_md": "你白天忙得团团转，还把账单截图存着反复对数，五天前夜跑那股狠劲怎么不用在早点休息上。算了，我看你回到家门口也算消停。",
              "mood": "tired",
              "seen": [
                {"fact_id": "mix-3", "how": "截图里的账单提醒"},
                {"fact_id": "mix-4", "how": "晚上终于回家了"}
              ],
              "unknowns": "不知道你和那位朋友最后聊了什么。"
            }
        """.trimIndent()

        val unit07MixedJson = """
            {
              "title": "1212 同行归档",
              "body_md": "09:30 你与林晓于公司区域出现；19:20 你返回住处门口，再次与林晓同框。对比 11-27 与 12-07 归档，本月同行记录上升。",
              "mood": "calm",
              "seen": [
                {"fact_id": "mix-4", "how": "19:20 住处门口影像登记"},
                {"fact_id": "mix-5", "how": "坐标归档记录"}
              ],
              "unknowns": "10:00 至 19:00 期间及屏幕文本内容未录入归档。"
            }
        """.trimIndent()

        val aciSadJson = """
            {
              "title": "有点累的夜晚",
              "body_md": "你今天整个人都蔫着，回家一路也没怎么抬头。算了，我就不多嘴调侃，先去洗个热水澡吧。",
              "mood": "sad",
              "seen": [{"fact_id": "f1", "how": "傍晚门口的状态"}],
              "unknowns": "不知道是什么事让你这么低落。"
            }
        """.trimIndent()

        val firstPersonRewriteJson = """
            {
              "title": "晚风与门灯",
              "body_md": "傍晚回到家门口时风停了，我在楼下站了一会儿才上楼。",
              "mood": "calm",
              "highlights": ["晚归"],
              "sources": []
            }
        """.trimIndent()
    }
}
