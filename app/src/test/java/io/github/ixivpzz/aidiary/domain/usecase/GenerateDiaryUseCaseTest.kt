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
import io.github.ixivpzz.aidiary.domain.model.GenerationOutcome
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import io.github.ixivpzz.aidiary.domain.repository.LlmClient
import io.github.ixivpzz.aidiary.domain.repository.LlmCompletionRequest
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerateDiaryUseCaseTest {
    @Test
    fun `returns NOT_CONFIGURED when active config or api key missing`() = runTest {
        val llmClient = FakeLlmClient()
        val useCase = createUseCase(
            settingsRepo = fakeSettingsRepository(config = null, apiKey = null),
            llmClient = llmClient
        )

        val outcome = useCase.generate(localDate = TEST_DATE, assets = listOf(sampleAsset("a1")))

        assertTrue(outcome is GenerationOutcome.Failure)
        assertEquals(ErrorKind.NOT_CONFIGURED, (outcome as GenerationOutcome.Failure).error.kind)
        assertEquals(0, llmClient.calls.size)
    }

    @Test
    fun `normal generation saves generated diary and updates cited asset captions`() = runTest {
        val diaryStorage = linkedMapOf<String, DiaryWithAssets>()
        val captionStorage = mutableMapOf<String, String?>()
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Success(
                        """
                        {
                          "title": "冬日暖阳",
                          "body_md": "上午在街角买了一杯热美式，下午顺路拍下了湖边的夕阳。",
                          "mood": "calm",
                          "highlights": ["湖边夕阳"],
                          "sources": [
                            {"asset_id": "a1", "why": "上午买的热咖啡"},
                            {"asset_id": "fake-id", "why": "应被过滤"}
                          ]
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

        val outcome = useCase.generate(
            localDate = TEST_DATE,
            assets = listOf(sampleAsset("a1"), sampleAsset("a2"))
        )

        assertTrue(outcome is GenerationOutcome.Success)
        val success = outcome as GenerationOutcome.Success
        assertEquals(DiaryStatus.GENERATED, success.diary.entry.status)
        assertEquals("冬日暖阳", success.diary.entry.title)
        assertEquals(DiaryMood.CALM, success.diary.entry.mood)
        assertEquals("deepseek-chat", success.diary.entry.model)
        assertEquals(BuildPromptUseCase.PROMPT_VERSION, success.diary.entry.promptVersion)
        assertEquals(listOf("湖边夕阳"), success.highlights)

        val savedA1 = success.diary.assets.first { it.id == "a1" }
        val savedA2 = success.diary.assets.first { it.id == "a2" }
        assertEquals("上午买的热咖啡", savedA1.caption)
        assertEquals(null, savedA2.caption)
        assertEquals("上午买的热咖啡", captionStorage["a1"])
        assertEquals(DiaryStatus.GENERATED, diaryStorage[success.diary.entry.id]?.entry?.status)
    }

    @Test
    fun `payload too large triggers smaller recompression and retries once`() = runTest {
        val encoder = FakeImageEncoder()
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Failure(AppError(ErrorKind.PAYLOAD_TOO_LARGE), httpCode = HTTP_413),
                    LlmResult.Success(
                        """{"title":"压缩后成功","body_md":"正文内容在这里。","mood":"happy","sources":[]}"""
                    )
                )
            )
        )
        val useCase = createUseCase(imageEncoder = encoder, llmClient = llmClient)

        val outcome = useCase.generate(localDate = TEST_DATE, assets = listOf(sampleAsset("a1")))

        assertTrue(outcome is GenerationOutcome.Success)
        assertEquals(2, encoder.invocations.size)
        assertEquals(ImageEncoder.DEFAULT_MAX_LONG_EDGE_PX, encoder.invocations[0].maxLongEdgePx)
        assertEquals(RETRY_EDGE_640, encoder.invocations[1].maxLongEdgePx)
        assertEquals(RETRY_QUALITY_60, encoder.invocations[1].jpegQuality)
        assertEquals(RETRY_BUDGET_2MB, encoder.invocations[1].maxTotalPayloadBytes)
        assertEquals(2, llmClient.calls.size)
    }

    @Test
    fun `parse failure retries once with strict prompt and succeeds`() = runTest {
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Success("不是合法JSON格式的自由文本"),
                    LlmResult.Success(
                        """{"title":"重试成功","body_md":"这次严格按格式生成了正文。","mood":"neutral","sources":[]}"""
                    )
                )
            )
        )
        val useCase = createUseCase(llmClient = llmClient)

        val outcome = useCase.generate(localDate = TEST_DATE, assets = listOf(sampleAsset("a1")))

        assertTrue(outcome is GenerationOutcome.Success)
        assertEquals(2, llmClient.calls.size)
        assertTrue(llmClient.calls[0].requestJsonObject)
        assertFalse(llmClient.calls[1].requestJsonObject)
        assertTrue(llmClient.calls[1].systemPrompt.contains("格式纠偏"))
    }

    @Test
    fun `two consecutive parse failures preserve raw text in draft fallback`() = runTest {
        val diaryStorage = linkedMapOf<String, DiaryWithAssets>()
        val rawFirst = "模型第一次输出了普通段落。"
        val rawSecond = "模型第二次仍然输出纯文本日记，讲述今天的见闻。"
        val llmClient = FakeLlmClient(
            responses = ArrayDeque(
                listOf(
                    LlmResult.Success(rawFirst),
                    LlmResult.Success(rawSecond)
                )
            )
        )
        val useCase = createUseCase(
            diaryRepo = fakeDiaryRepository(diaryStorage),
            llmClient = llmClient
        )

        val outcome = useCase.generate(localDate = TEST_DATE, assets = listOf(sampleAsset("a1")))

        assertTrue(outcome is GenerationOutcome.ParseFallbackDraft)
        val fallback = outcome as GenerationOutcome.ParseFallbackDraft
        assertEquals(rawSecond, fallback.rawText)
        assertEquals("$TEST_DATE 日记草稿", fallback.diary.entry.title)
        assertEquals(rawSecond, fallback.diary.entry.bodyMd)
        assertEquals(DiaryStatus.DRAFT, fallback.diary.entry.status)
        assertEquals(ErrorKind.INVALID_FORMAT.defaultMessageZh, fallback.userMessage)

        val persisted = diaryStorage[fallback.diary.entry.id]
        assertNotNull(persisted)
        assertEquals(rawSecond, persisted?.entry?.bodyMd)
        assertEquals(1, persisted?.assets?.size)
    }

    @Test
    fun `network failure preserves draft diary and assets for retry`() = runTest {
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
            localDate = TEST_DATE,
            assets = listOf(sampleAsset("a1"), sampleAsset("a2"))
        )

        assertTrue(outcome is GenerationOutcome.Failure)
        val failure = outcome as GenerationOutcome.Failure
        assertEquals(ErrorKind.NETWORK_UNAVAILABLE, failure.error.kind)
        assertNotNull(failure.draftDiaryId)

        val savedDraft = diaryStorage[failure.draftDiaryId]
        assertNotNull(savedDraft)
        assertEquals(DiaryStatus.DRAFT, savedDraft?.entry?.status)
        assertEquals(TEST_DATE, savedDraft?.entry?.localDate)
        assertEquals(2, savedDraft?.assets?.size)
    }

    private fun createUseCase(
        settingsRepo: SettingsRepository = fakeSettingsRepository(),
        diaryRepo: DiaryRepository = fakeDiaryRepository(),
        assetRepo: AssetRepository = fakeAssetRepository(),
        imageEncoder: FakeImageEncoder = FakeImageEncoder(),
        llmClient: FakeLlmClient = FakeLlmClient()
    ): GenerateDiaryUseCase {
        var tick = INITIAL_CLOCK_MS
        var seq = 0
        return GenerateDiaryUseCase(
            settingsRepository = settingsRepo,
            diaryRepository = diaryRepo,
            assetRepository = assetRepo,
            imageEncoder = imageEncoder,
            llmClient = llmClient,
            buildPromptUseCase = BuildPromptUseCase(),
            diaryResponseParser = DiaryResponseParser(),
            clockMillis = {
                tick += CLOCK_STEP_MS
                tick
            },
            idGenerator = {
                seq += 1
                "diary-$seq"
            }
        )
    }

    private fun sampleAsset(id: String): SourceAsset = SourceAsset(
        id = id,
        diaryId = "",
        kind = AssetKind.PHOTO,
        uri = "content://media/external/images/media/$id",
        takenAt = INITIAL_CLOCK_MS
    )

    private fun fakeSettingsRepository(
        config: ApiConfig? = ApiConfig(
            id = "cfg-1",
            provider = ApiProvider.DEEPSEEK,
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat",
            keyAlias = "alias-1",
            createdAt = INITIAL_CLOCK_MS
        ),
        apiKey: String? = "sk-fake-key-1234567890"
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
        data class Invocation(val maxLongEdgePx: Int, val jpegQuality: Int, val maxTotalPayloadBytes: Int)

        val invocations = mutableListOf<Invocation>()

        override suspend fun compressForUpload(
            assets: List<SourceAsset>,
            maxCount: Int,
            maxLongEdgePx: Int,
            jpegQuality: Int,
            maxTotalPayloadBytes: Int
        ): List<CompressedImagePayload> {
            invocations += Invocation(maxLongEdgePx, jpegQuality, maxTotalPayloadBytes)
            return assets.take(maxCount).map { asset ->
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
        const val TEST_DATE = "2026-12-06"
        const val INITIAL_CLOCK_MS = 1_765_000_000_000L
        const val CLOCK_STEP_MS = 1_000L
        const val HTTP_413 = 413
        const val RETRY_EDGE_640 = 640
        const val RETRY_QUALITY_60 = 60
        const val RETRY_BUDGET_2MB = 2 * 1024 * 1024
        const val FAKE_PAYLOAD_BYTES = 4
    }
}
