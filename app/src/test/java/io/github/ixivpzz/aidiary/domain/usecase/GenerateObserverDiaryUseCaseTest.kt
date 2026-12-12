package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.model.Fact
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverGenerationOutcome
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.SeenFactReference
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.model.TimeWindow
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import io.github.ixivpzz.aidiary.domain.repository.LlmClient
import io.github.ixivpzz.aidiary.domain.repository.LlmCompletionRequest
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerateObserverDiaryUseCaseTest {
    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val targetDate = LocalDate.parse(TEST_DATE)

    private val watchman = Observer(
        id = "obs-watchman",
        name = "守夜人",
        identity = "住在一楼的老门卫，见过你很多次，没说过几句话",
        relationship = ObserverRelationship.OBSERVE,
        addressUserAs = "你",
        selfReference = "我",
        tone = "平静、短句、偶尔温柔",
        focus = "天气、你回家的时间、你手上的东西",
        taboo = "不评价你的生活，不追问，不用感叹号",
        knowScope = KnowScope(
            sources = setOf(FactSource.PHOTO),
            timeWindow = TimeWindow.EVENING,
            places = setOf(PlaceScope.HOME),
            canReadText = false,
            canIdentifyPeople = false,
            memory = MemoryScope.TODAY
        ),
        sampleText = "你回来的时候雨已经停了。伞还是那把，骨子歪着。我没问。",
        isPreset = true,
        createdAt = INITIAL_CLOCK_MS
    )

    @Test
    fun `returns NOT_CONFIGURED when active config or api key is missing`() = runTest {
        val llmClient = FakeLlmClient()
        val encoder = FakeImageEncoder()
        val diaryStorage = linkedMapOf<String, DiaryWithAssets>()
        val noConfigUseCase = createUseCase(
            settingsRepo = fakeSettingsRepository(config = null, apiKey = null),
            diaryRepo = fakeDiaryRepository(diaryStorage),
            imageEncoder = encoder,
            llmClient = llmClient
        )

        val noConfigOutcome = noConfigUseCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(sampleAsset("a1"))
        )
        assertTrue(noConfigOutcome is ObserverGenerationOutcome.Failure)
        assertEquals(ErrorKind.NOT_CONFIGURED, (noConfigOutcome as ObserverGenerationOutcome.Failure).error.kind)
        assertNull(noConfigOutcome.draftDiaryId)

        val blankKeyUseCase = createUseCase(
            settingsRepo = fakeSettingsRepository(apiKey = "   "),
            diaryRepo = fakeDiaryRepository(diaryStorage),
            imageEncoder = encoder,
            llmClient = llmClient
        )
        val blankKeyOutcome = blankKeyUseCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(sampleAsset("a1"))
        )
        assertTrue(blankKeyOutcome is ObserverGenerationOutcome.Failure)
        assertEquals(ErrorKind.NOT_CONFIGURED, (blankKeyOutcome as ObserverGenerationOutcome.Failure).error.kind)
        assertTrue(llmClient.calls.isEmpty())
        assertTrue(encoder.invocations.isEmpty())
        assertTrue(diaryStorage.isEmpty())
    }

    @Test
    fun `returns EmptyFacts with Chinese message and never calls LlmClient when all facts filtered out`() = runTest {
        val llmClient = FakeLlmClient()
        val encoder = FakeImageEncoder()
        val diaryStorage = linkedMapOf<String, DiaryWithAssets>()
        val useCase = createUseCase(
            diaryRepo = fakeDiaryRepository(diaryStorage),
            imageEncoder = encoder,
            llmClient = llmClient
        )
        val daytimeOfficePhoto = sampleAsset(
            id = "office-day-photo",
            takenAt = epochAt(hour = MORNING_HOUR, minute = MINUTE_30),
            caption = "上午在公司开季度会"
        )

        val outcome = useCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(daytimeOfficePhoto),
            defaultPlace = "公司"
        )

        assertTrue(outcome is ObserverGenerationOutcome.EmptyFacts)
        val emptyFacts = outcome as ObserverGenerationOutcome.EmptyFacts
        assertEquals("obs-watchman", emptyFacts.observer.id)
        assertTrue(emptyFacts.filterResult.isEmpty)
        assertEquals(1, emptyFacts.filterResult.droppedCount)
        assertTrue(emptyFacts.userMessage.contains("守夜人"))
        assertTrue(emptyFacts.userMessage.contains("可见范围"))

        val noAssetsOutcome = useCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = emptyList()
        )
        assertTrue(noAssetsOutcome is ObserverGenerationOutcome.EmptyFacts)
        assertTrue((noAssetsOutcome as ObserverGenerationOutcome.EmptyFacts).userMessage.contains("还没有可用的照片"))
        assertTrue(llmClient.calls.isEmpty())
        assertTrue(encoder.invocations.isEmpty())
        assertTrue(diaryStorage.isEmpty())
    }

    @Test
    fun `enforces visual and prompt boundary so daytime office photo never reaches encoder or prompt`() = runTest {
        val encoder = FakeImageEncoder()
        val okJson = """{"title":"晚归的关东煮","body_md":"你傍晚拎着关东煮回到家门口，脚步比平时慢一点。我没问。",""" +
            """"mood":"calm","seen":[{"fact_id":"f-home","how":"在楼下看见你拎着关东煮"}],""" +
            """"unknowns":"没看见你白天去了哪里。"}"""
        val llmClient = FakeLlmClient(responses = ArrayDeque(listOf(LlmResult.Success(okJson))))
        val useCase = createUseCase(imageEncoder = encoder, llmClient = llmClient)

        val dayTime = epochAt(hour = MORNING_HOUR, minute = MINUTE_30)
        val eveningTime = epochAt(hour = EVENING_HOUR, minute = MINUTE_20)
        val dayOfficePhoto = sampleAsset("asset-day-office", dayTime, "白天在公司开会", "机密季度营收报表")
        val eveningHomePhoto = sampleAsset("asset-evening-home", eveningTime, "傍晚拎着关东煮回家", "门牌 302 密码")
        val explicitFacts = listOf(
            Fact(
                id = "f-office",
                time = dayTime,
                place = "公司",
                what = "白天在公司开会讨论项目",
                source = FactSource.PHOTO,
                ocrText = "机密季度营收报表",
                assetId = "asset-day-office"
            ),
            Fact(
                id = "f-home",
                time = eveningTime,
                place = "家",
                what = "傍晚拎着关东煮回到家",
                source = FactSource.PHOTO,
                ocrText = "门牌 302 密码",
                assetId = "asset-evening-home"
            )
        )

        val outcome = useCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(dayOfficePhoto, eveningHomePhoto),
            explicitFacts = explicitFacts
        )

        assertTrue(outcome is ObserverGenerationOutcome.Success)
        assertEquals(1, encoder.invocations.size)
        assertEquals(listOf("asset-evening-home"), encoder.invocations.single().assetIds)

        val request = llmClient.calls.single()
        assertEquals(listOf("asset-evening-home"), request.images.map { it.assetId })
        assertTrue(request.systemPrompt.contains("19:20"))
        assertTrue(request.systemPrompt.contains("傍晚拎着关东煮回到家"))
        assertFalse(request.systemPrompt.contains("asset-day-office"))
        assertFalse(request.systemPrompt.contains("公司"))
        assertFalse(request.systemPrompt.contains("10:30"))
        assertFalse(request.systemPrompt.contains("机密季度营收报表"))
        assertFalse(request.systemPrompt.contains("门牌 302 密码"))
    }

    @Test
    fun `normal generation saves observer metadata and writes seen how back to asset caption`() = runTest {
        val diaryStorage = linkedMapOf<String, DiaryWithAssets>()
        val captionStorage = mutableMapOf<String, String?>()
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Success(
                        """
                        {
                          "title": "楼道里的雨伞",
                          "body_md": "你回来的时候雨已经停了。伞还是那把，手里还拎着一个塑料袋。我没问。",
                          "mood": "calm",
                          "seen": [
                            {"fact_id": "f1", "how": "楼道灯下看见你收伞"},
                            {"fact_id": "fake-fact", "how": "模型编造的事实"}
                          ],
                          "unknowns": "不知道塑料袋里装着什么。"
                        }
                        """.trimIndent()
                    )
                )
            )
        )
        val useCase = createUseCase(
            diaryRepo = fakeDiaryRepository(diaryStorage),
            assetRepo = fakeAssetRepository(captionStorage),
            llmClient = llmClient
        )
        val homePhoto1 = sampleAsset(
            id = "a1",
            takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_05),
            caption = null
        )
        val homePhoto2 = sampleAsset(
            id = "a2",
            takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_20),
            caption = null
        )

        val outcome = useCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(homePhoto1, homePhoto2),
            defaultPlace = "家",
            sourceDiaryId = "first-person-root-1"
        )

        assertTrue(outcome is ObserverGenerationOutcome.Success)
        val success = outcome as ObserverGenerationOutcome.Success
        val savedEntry = success.diary.entry
        assertEquals(DiaryStatus.GENERATED, savedEntry.status)
        assertEquals("obs-watchman", savedEntry.observerId)
        assertEquals(Perspective.SECOND, savedEntry.perspective)
        assertEquals("不知道塑料袋里装着什么。", savedEntry.unknowns)
        assertEquals("first-person-root-1", savedEntry.sourceDiaryId)
        assertEquals(DiaryMood.CALM, savedEntry.mood)
        assertEquals(BuildObserverPromptUseCase.OBSERVER_PROMPT_VERSION, savedEntry.promptVersion)
        assertTrue(success.perspectiveCheck.passed)
        assertEquals(listOf(SeenFactReference("f1", "楼道灯下看见你收伞")), success.seen)

        assertEquals("楼道灯下看见你收伞", success.diary.assets.first { it.id == "a1" }.caption)
        assertNull(success.diary.assets.first { it.id == "a2" }.caption)
        assertEquals("楼道灯下看见你收伞", captionStorage["a1"])
        assertFalse(captionStorage.containsKey("a2"))
        assertEquals(DiaryStatus.GENERATED, diaryStorage[savedEntry.id]?.entry?.status)
    }

    @Test
    fun `first-round perspective violation triggers retry with perspectiveFixHint and passes`() = runTest {
        val diaryStorage = linkedMapOf<String, DiaryWithAssets>()
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Success(
                        """
                        {
                          "title": "误用第一人称",
                          "body_md": "雨停之后，我今天买了关东煮才慢慢回到楼下，你也刚到。",
                          "mood": "calm",
                          "seen": [{"fact_id": "f1", "how": "看见门口的热气"}],
                          "unknowns": "没看见你白天在忙什么。"
                        }
                        """.trimIndent()
                    ),
                    LlmResult.Success(
                        """
                        {
                          "title": "修正后的守夜记录",
                          "body_md": "雨停之后，你拎着关东煮走回楼道，脚步比昨天轻一点。我没问。",
                          "mood": "calm",
                          "seen": [{"fact_id": "f1", "how": "看见你手里拎着热关东煮"}],
                          "unknowns": "没看见你白天在忙什么。"
                        }
                        """.trimIndent()
                    )
                )
            )
        )
        val useCase = createUseCase(
            diaryRepo = fakeDiaryRepository(diaryStorage),
            llmClient = llmClient
        )

        val outcome = useCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(sampleAsset("a1", takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_05))),
            defaultPlace = "家"
        )

        assertTrue(outcome is ObserverGenerationOutcome.Success)
        val success = outcome as ObserverGenerationOutcome.Success
        assertTrue(success.perspectiveCheck.passed)
        assertEquals("修正后的守夜记录", success.diary.entry.title)
        assertEquals(2, llmClient.calls.size)
        assertTrue(llmClient.calls[0].requestJsonObject)
        assertFalse(llmClient.calls[1].requestJsonObject)
        assertTrue(llmClient.calls[1].systemPrompt.contains("特别修正："))
        assertTrue(llmClient.calls[1].systemPrompt.contains("代替了记录对象"))
    }

    @Test
    fun `two consecutive parse failures or missing unknowns preserve raw text in draft fallback`() = runTest {
        val plainStorage = linkedMapOf<String, DiaryWithAssets>()
        val rawSecondText = "第二次模型仍然只输出散文：你回到家的时候雨已经停了。"
        val plainClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Success("第一次非 JSON 散文。"),
                    LlmResult.Success(rawSecondText)
                )
            )
        )
        val plainUseCase = createUseCase(diaryRepo = fakeDiaryRepository(plainStorage), llmClient = plainClient)
        val asset = sampleAsset("a1", takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_05))

        val plainOutcome = plainUseCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(asset),
            defaultPlace = "家"
        )
        assertTrue(plainOutcome is ObserverGenerationOutcome.ParseFallbackDraft)
        val plainFallback = plainOutcome as ObserverGenerationOutcome.ParseFallbackDraft
        assertEquals(rawSecondText, plainFallback.rawText)
        assertEquals(DiaryStatus.DRAFT, plainFallback.diary.entry.status)
        assertEquals("obs-watchman", plainFallback.diary.entry.observerId)
        assertEquals(Perspective.SECOND, plainFallback.diary.entry.perspective)
        assertEquals("$TEST_DATE 观测草稿", plainFallback.diary.entry.title)
        assertEquals(ErrorKind.INVALID_FORMAT.defaultMessageZh, plainFallback.userMessage)
        assertEquals(rawSecondText, plainStorage[plainFallback.diary.entry.id]?.entry?.bodyMd)

        val noUnknownsStorage = linkedMapOf<String, DiaryWithAssets>()
        val missingUnknownsJson = """{"title":"缺留白","body_md":"你回来的时候雨停了。","mood":"calm","seen":[]}"""
        val noUnknownsClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Success("""{"title":"一次","body_md":"你回来了。","mood":"calm"}"""),
                    LlmResult.Success(missingUnknownsJson)
                )
            )
        )
        val noUnknownsUseCase = createUseCase(
            diaryRepo = fakeDiaryRepository(noUnknownsStorage),
            llmClient = noUnknownsClient
        )

        val missingOutcome = noUnknownsUseCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(asset),
            defaultPlace = "家"
        )
        assertTrue(missingOutcome is ObserverGenerationOutcome.ParseFallbackDraft)
        val missingFallback = missingOutcome as ObserverGenerationOutcome.ParseFallbackDraft
        assertEquals(missingUnknownsJson, missingFallback.rawText)
        assertEquals(DiaryStatus.DRAFT, noUnknownsStorage[missingFallback.diary.entry.id]?.entry?.status)
    }

    @Test
    fun `payload too large triggers smaller recompression and retries once`() = runTest {
        val encoder = FakeImageEncoder()
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Failure(AppError(ErrorKind.PAYLOAD_TOO_LARGE), httpCode = HTTP_413),
                    LlmResult.Success(
                        """
                        {
                          "title": "二次压缩成功",
                          "body_md": "你拎着袋子进门，雨已经停了。我没问。",
                          "mood": "calm",
                          "seen": [],
                          "unknowns": "没看见你白天在哪忙。"
                        }
                        """.trimIndent()
                    )
                )
            )
        )
        val useCase = createUseCase(imageEncoder = encoder, llmClient = llmClient)

        val outcome = useCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(sampleAsset("a1", takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_05))),
            defaultPlace = "家"
        )

        assertTrue(outcome is ObserverGenerationOutcome.Success)
        assertEquals(2, encoder.invocations.size)
        assertEquals(ImageEncoder.DEFAULT_MAX_LONG_EDGE_PX, encoder.invocations[0].maxLongEdgePx)
        assertEquals(RETRY_EDGE_640, encoder.invocations[1].maxLongEdgePx)
        assertEquals(RETRY_QUALITY_60, encoder.invocations[1].jpegQuality)
        assertEquals(RETRY_BUDGET_2MB, encoder.invocations[1].maxTotalPayloadBytes)
        assertEquals(2, llmClient.calls.size)
    }

    @Test
    fun `network failure preserves draft diary with observer metadata and returns draftDiaryId`() = runTest {
        val diaryStorage = linkedMapOf<String, DiaryWithAssets>()
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(LlmResult.Failure(AppError(ErrorKind.NETWORK_UNAVAILABLE)))
            )
        )
        val useCase = createUseCase(
            diaryRepo = fakeDiaryRepository(diaryStorage),
            llmClient = llmClient
        )

        val outcome = useCase.generate(
            observer = watchman,
            localDate = TEST_DATE,
            assets = listOf(sampleAsset("a1", takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_05))),
            defaultPlace = "家"
        )

        assertTrue(outcome is ObserverGenerationOutcome.Failure)
        val failure = outcome as ObserverGenerationOutcome.Failure
        assertEquals(ErrorKind.NETWORK_UNAVAILABLE, failure.error.kind)
        assertNotNull(failure.draftDiaryId)

        val savedDraft = diaryStorage[failure.draftDiaryId]
        assertNotNull(savedDraft)
        assertEquals(DiaryStatus.DRAFT, savedDraft?.entry?.status)
        assertEquals(TEST_DATE, savedDraft?.entry?.localDate)
        assertEquals("obs-watchman", savedDraft?.entry?.observerId)
        assertEquals(Perspective.SECOND, savedDraft?.entry?.perspective)
        assertEquals(1, savedDraft?.assets?.size)
    }

    private fun createUseCase(
        settingsRepo: SettingsRepository = fakeSettingsRepository(),
        diaryRepo: DiaryRepository = fakeDiaryRepository(),
        assetRepo: AssetRepository = fakeAssetRepository(),
        imageEncoder: FakeImageEncoder = FakeImageEncoder(),
        llmClient: FakeLlmClient = FakeLlmClient()
    ): GenerateObserverDiaryUseCase {
        var tick = INITIAL_CLOCK_MS
        var seq = 0
        return GenerateObserverDiaryUseCase(
            settingsRepository = settingsRepo,
            diaryRepository = diaryRepo,
            assetRepository = assetRepo,
            imageEncoder = imageEncoder,
            llmClient = llmClient,
            extractFactsUseCase = ExtractFactsUseCase(zoneIdProvider = { shanghaiZone }),
            filterFactsUseCase = FilterFactsUseCase(zoneIdProvider = { shanghaiZone }),
            buildObserverPromptUseCase = BuildObserverPromptUseCase(zoneIdProvider = { shanghaiZone }),
            observerResponseParser = ObserverResponseParser(),
            perspectiveSelfChecker = PerspectiveSelfChecker(),
            clockMillis = {
                tick += CLOCK_STEP_MS
                tick
            },
            idGenerator = {
                seq += 1
                "obs-diary-$seq"
            }
        )
    }

    private fun sampleAsset(
        id: String,
        takenAt: Long = INITIAL_CLOCK_MS,
        caption: String? = null,
        ocrText: String? = null
    ): SourceAsset = SourceAsset(
        id = id,
        diaryId = "",
        kind = AssetKind.PHOTO,
        uri = "content://media/external/images/media/$id",
        takenAt = takenAt,
        ocrText = ocrText,
        caption = caption
    )

    private fun epochAt(hour: Int, minute: Int): Long = targetDate
        .atTime(LocalTime.of(hour, minute))
        .atZone(shanghaiZone)
        .toInstant()
        .toEpochMilli()

    private fun fakeSettingsRepository(
        config: ApiConfig? = ApiConfig(
            id = "cfg-1",
            provider = ApiProvider.DEEPSEEK,
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat",
            keyAlias = "alias-1",
            createdAt = INITIAL_CLOCK_MS
        ),
        apiKey: String? = "sk-fake-observer-key-123456"
    ): SettingsRepository = Proxy.newProxyInstance(
        SettingsRepository::class.java.classLoader,
        arrayOf(SettingsRepository::class.java)
    ) { _, method, _ ->
        when (method.name) {
            "observeActiveConfig" -> flowOf(config)
            "getActiveConfig" -> config
            "getDecryptedApiKey" -> apiKey
            "hasApiKey" -> !apiKey.isNullOrBlank()
            else -> Unit
        }
    } as SettingsRepository

    @Suppress("UNCHECKED_CAST")
    private fun fakeDiaryRepository(storage: MutableMap<String, DiaryWithAssets> = linkedMapOf()): DiaryRepository =
        Proxy.newProxyInstance(
            DiaryRepository::class.java.classLoader,
            arrayOf(DiaryRepository::class.java)
        ) { _, method, args ->
            when (method.name) {
                "observeTimeline" -> flowOf(storage.values.toList())
                "observeDiary" -> flowOf(storage[args?.get(0) as? String])
                "getDiary" -> storage[args?.get(0) as? String]
                "getDiaryByDate" -> storage.values.firstOrNull { it.entry.localDate == args?.get(0) as? String }
                "getRecentDiaries" -> {
                    val since = args?.get(0) as? String ?: ""
                    storage.values.filter { it.entry.localDate >= since }
                }
                "getAllDiaries" -> storage.values.toList()
                "saveDiaryWithAssets" -> {
                    val entry = args!![0] as DiaryEntry
                    val assets = args[1] as List<SourceAsset>
                    storage[entry.id] = DiaryWithAssets(entry, assets)
                    Unit
                }
                "deleteDiary" -> {
                    storage.remove(args?.get(0) as? String)
                    Unit
                }
                "deleteAllDiaries" -> {
                    storage.clear()
                    Unit
                }
                else -> Unit
            }
        } as DiaryRepository

    private fun fakeAssetRepository(captions: MutableMap<String, String?> = mutableMapOf()): AssetRepository =
        Proxy.newProxyInstance(
            AssetRepository::class.java.classLoader,
            arrayOf(AssetRepository::class.java)
        ) { _, method, args ->
            when (method.name) {
                "observeAssetsForDiary" -> flowOf(emptyList<SourceAsset>())
                "getAssetsForDiary" -> emptyList<SourceAsset>()
                "updateCaption" -> {
                    captions[args!![0] as String] = args[1] as String?
                    Unit
                }
                "findByHash" -> null
                else -> Unit
            }
        } as AssetRepository

    private class FakeImageEncoder : ImageEncoder {
        data class Invocation(
            val assetIds: List<String>,
            val maxLongEdgePx: Int,
            val jpegQuality: Int,
            val maxTotalPayloadBytes: Int
        )

        val invocations = mutableListOf<Invocation>()

        override suspend fun compressForUpload(
            assets: List<SourceAsset>,
            maxCount: Int,
            maxLongEdgePx: Int,
            jpegQuality: Int,
            maxTotalPayloadBytes: Int
        ): List<CompressedImagePayload> {
            val selected = assets.take(maxCount)
            invocations += Invocation(
                assetIds = selected.map { it.id },
                maxLongEdgePx = maxLongEdgePx,
                jpegQuality = jpegQuality,
                maxTotalPayloadBytes = maxTotalPayloadBytes
            )
            return selected.map { asset ->
                CompressedImagePayload(
                    assetId = asset.id,
                    base64Jpeg = "AQID",
                    sizeBytes = FAKE_PAYLOAD_BYTES
                )
            }
        }
    }

    private class FakeLlmClient(private val responses: ArrayDeque<LlmResult<String>> = ArrayDeque()) : LlmClient {
        val calls = mutableListOf<LlmCompletionRequest>()

        override suspend fun generateCompletion(request: LlmCompletionRequest): LlmResult<String> {
            calls += request
            return if (responses.isNotEmpty()) {
                responses.removeFirst()
            } else {
                LlmResult.Failure(AppError(ErrorKind.UNKNOWN))
            }
        }

        override suspend fun testConnection(baseUrl: String, apiKey: String, model: String): LlmResult<Unit> =
            LlmResult.Success(Unit)
    }

    private companion object {
        const val TEST_DATE = "2026-12-12"
        const val INITIAL_CLOCK_MS = 1_765_000_000_000L
        const val CLOCK_STEP_MS = 1_000L
        const val MORNING_HOUR = 10
        const val EVENING_HOUR = 19
        const val MINUTE_05 = 5
        const val MINUTE_20 = 20
        const val MINUTE_30 = 30
        const val HTTP_413 = 413
        const val RETRY_EDGE_640 = 640
        const val RETRY_QUALITY_60 = 60
        const val RETRY_BUDGET_2MB = 2 * 1024 * 1024
        const val FAKE_PAYLOAD_BYTES = 4
    }
}
