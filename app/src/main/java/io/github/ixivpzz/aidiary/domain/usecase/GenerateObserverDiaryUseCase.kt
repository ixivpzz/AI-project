package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.model.Fact
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.GeneratedObserverContent
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverGenerationOutcome
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import io.github.ixivpzz.aidiary.domain.repository.LlmClient
import io.github.ixivpzz.aidiary.domain.repository.LlmCompletionRequest
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.domain.repository.PhotoOcrReader
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Pure Kotlin orchestrator for Observer-mode diary generation.
 * Never alters first-person [GenerateDiaryUseCase]. Enforces hard fact filtering AND image
 * attachment scoping before any LLM call.
 */
@Suppress("LongParameterList")
class GenerateObserverDiaryUseCase(
    private val settingsRepository: SettingsRepository,
    private val diaryRepository: DiaryRepository,
    private val assetRepository: AssetRepository,
    private val imageEncoder: ImageEncoder,
    private val llmClient: LlmClient,
    private val extractFactsUseCase: ExtractFactsUseCase = ExtractFactsUseCase(),
    private val filterFactsUseCase: FilterFactsUseCase = FilterFactsUseCase(),
    private val buildObserverPromptUseCase: BuildObserverPromptUseCase = BuildObserverPromptUseCase(),
    private val observerResponseParser: ObserverResponseParser = ObserverResponseParser(),
    private val perspectiveSelfChecker: PerspectiveSelfChecker = PerspectiveSelfChecker(),
    private val photoOcrReader: PhotoOcrReader? = null,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    suspend fun generate(
        observer: Observer,
        localDate: String,
        assets: List<SourceAsset>,
        userHint: String? = null,
        defaultPlace: String? = null,
        perspective: Perspective = Perspective.SECOND,
        existingDiaryId: String? = null,
        sourceDiaryId: String? = null,
        explicitFacts: List<Fact>? = null
    ): ObserverGenerationOutcome {
        val credentials = resolveCredentials()
        return if (credentials == null) {
            ObserverGenerationOutcome.Failure(AppError(ErrorKind.NOT_CONFIGURED))
        } else {
            generateWithCredentials(
                credentials = credentials,
                observer = observer,
                localDate = localDate,
                assets = assets,
                userHint = userHint,
                defaultPlace = defaultPlace,
                perspective = perspective,
                existingDiaryId = existingDiaryId,
                sourceDiaryId = sourceDiaryId,
                explicitFacts = explicitFacts
            )
        }
    }

    @Suppress("LongParameterList")
    private suspend fun generateWithCredentials(
        credentials: ResolvedCredentials,
        observer: Observer,
        localDate: String,
        assets: List<SourceAsset>,
        userHint: String?,
        defaultPlace: String?,
        perspective: Perspective,
        existingDiaryId: String?,
        sourceDiaryId: String?,
        explicitFacts: List<Fact>?
    ): ObserverGenerationOutcome {
        val preparedAssets = if (explicitFacts == null && observer.knowScope.canReadText) {
            enrichOcrIfAllowed(assets)
        } else {
            assets
        }
        val candidateFacts = explicitFacts ?: buildCandidateFacts(
            observer = observer,
            localDate = localDate,
            assets = preparedAssets,
            userHint = userHint,
            defaultPlace = defaultPlace
        )
        val filtered = filterFactsUseCase.filterDetailed(
            facts = candidateFacts,
            knowScope = observer.knowScope,
            targetLocalDate = localDate
        )
        if (filtered.isEmpty) {
            return ObserverGenerationOutcome.EmptyFacts(
                observer = observer,
                filterResult = filtered,
                userMessage = buildEmptyFactsMessage(observer, filtered)
            )
        }

        val diaryId = existingDiaryId?.takeIf { it.isNotBlank() } ?: idGenerator()
        val existingEntry = existingDiaryId?.let { diaryRepository.getDiary(it)?.entry }
        val normalizedAssets = preparedAssets.map { it.copy(diaryId = diaryId) }
        val draftEntry = persistDraftBeforeRequest(
            diaryId = diaryId,
            localDate = localDate,
            observer = observer,
            perspective = perspective,
            model = credentials.config.model,
            existingEntry = existingEntry,
            sourceDiaryId = sourceDiaryId,
            normalizedAssets = normalizedAssets
        )
        return dispatchObserverGeneration(
            credentials = credentials,
            observer = observer,
            perspective = perspective,
            filteredFacts = filtered.facts,
            localDate = localDate,
            draftEntry = draftEntry,
            normalizedAssets = normalizedAssets
        )
    }

    @Suppress("LongParameterList")
    private suspend fun dispatchObserverGeneration(
        credentials: ResolvedCredentials,
        observer: Observer,
        perspective: Perspective,
        filteredFacts: List<Fact>,
        localDate: String,
        draftEntry: DiaryEntry,
        normalizedAssets: List<SourceAsset>
    ): ObserverGenerationOutcome {
        val scopedAssets = scopeVisualAssetsToFilteredFacts(normalizedAssets, filteredFacts)
        val initialImages = encodeVisualAssets(scopedAssets, compressed = false)
        val temperature = BuildObserverPromptUseCase.resolveTemperature(observer)
        val initialPrompt = buildObserverPromptUseCase.build(
            observer = observer,
            filteredFacts = filteredFacts,
            targetLocalDate = localDate,
            perspective = perspective,
            attachedImageCount = initialImages.size
        )
        val firstResponse = executeWithPayloadRetry(
            credentials = credentials,
            prompt = initialPrompt,
            scopedAssets = scopedAssets,
            initialImages = initialImages,
            temperature = temperature,
            requestJsonObject = true
        )
        return when (firstResponse) {
            is LlmResult.Failure -> ObserverGenerationOutcome.Failure(
                error = firstResponse.error,
                draftDiaryId = draftEntry.id
            )
            is LlmResult.Success -> finalizeOrRetryOutput(
                firstRawText = firstResponse.value,
                credentials = credentials,
                observer = observer,
                perspective = perspective,
                filteredFacts = filteredFacts,
                localDate = localDate,
                scopedAssets = scopedAssets,
                initialImages = initialImages,
                temperature = temperature,
                draftEntry = draftEntry,
                normalizedAssets = normalizedAssets
            )
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun enrichOcrIfAllowed(assets: List<SourceAsset>): List<SourceAsset> {
        val reader = photoOcrReader ?: return assets
        return assets.map { asset ->
            if (!asset.ocrText.isNullOrBlank() || asset.uri.isBlank()) {
                asset
            } else {
                val extracted = try {
                    reader.extractText(asset.uri)?.trim()?.takeIf { it.isNotEmpty() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (extracted != null) asset.copy(ocrText = extracted) else asset
            }
        }
    }

    private suspend fun buildCandidateFacts(
        observer: Observer,
        localDate: String,
        assets: List<SourceAsset>,
        userHint: String?,
        defaultPlace: String?
    ): List<Fact> {
        val historical = when (observer.knowScope.memory) {
            MemoryScope.TODAY -> emptyList()
            MemoryScope.RECENT -> {
                val since = runCatching { LocalDate.parse(localDate).minusDays(FilterFactsUseCase.RECENT_MEMORY_DAYS) }
                    .map { it.toString() }
                    .getOrDefault(localDate)
                diaryRepository.getRecentDiaries(since)
            }
            MemoryScope.ALL -> diaryRepository.getAllDiaries()
        }
        return extractFactsUseCase.extract(
            localDate = localDate,
            assets = assets,
            userHint = userHint,
            defaultPlace = defaultPlace,
            historicalDiaries = historical
        )
    }

    private fun scopeVisualAssetsToFilteredFacts(
        normalizedAssets: List<SourceAsset>,
        filteredFacts: List<Fact>
    ): List<SourceAsset> {
        val allowedVisualIds = filteredFacts
            .filter { it.source == FactSource.PHOTO || it.source == FactSource.SCREENSHOT }
            .mapNotNull { it.assetId }
            .toSet()
        return normalizedAssets.filter { it.id in allowedVisualIds }
    }

    private suspend fun encodeVisualAssets(
        scopedAssets: List<SourceAsset>,
        compressed: Boolean
    ): List<CompressedImagePayload> = when {
        scopedAssets.isEmpty() -> emptyList()
        compressed -> imageEncoder.compressForUpload(
            assets = scopedAssets,
            maxCount = ImageEncoder.DEFAULT_MAX_COUNT,
            maxLongEdgePx = RETRY_MAX_LONG_EDGE_PX,
            jpegQuality = RETRY_JPEG_QUALITY,
            maxTotalPayloadBytes = RETRY_MAX_PAYLOAD_BYTES
        )
        else -> imageEncoder.compressForUpload(assets = scopedAssets)
    }

    private suspend fun resolveCredentials(): ResolvedCredentials? {
        val config = settingsRepository.getActiveConfig() ?: return null
        val apiKey = settingsRepository.getDecryptedApiKey(config.keyAlias)?.trim().orEmpty()
        return if (apiKey.isEmpty()) null else ResolvedCredentials(config, apiKey)
    }

    @Suppress("LongParameterList")
    private suspend fun persistDraftBeforeRequest(
        diaryId: String,
        localDate: String,
        observer: Observer,
        perspective: Perspective,
        model: String,
        existingEntry: DiaryEntry?,
        sourceDiaryId: String?,
        normalizedAssets: List<SourceAsset>
    ): DiaryEntry {
        val now = clockMillis()
        val draftEntry = DiaryEntry(
            id = diaryId,
            localDate = localDate,
            title = existingEntry?.title,
            bodyMd = existingEntry?.bodyMd.orEmpty(),
            mood = existingEntry?.mood,
            status = DiaryStatus.DRAFT,
            model = model,
            promptVersion = BuildObserverPromptUseCase.OBSERVER_PROMPT_VERSION,
            createdAt = existingEntry?.createdAt ?: now,
            updatedAt = now,
            observerId = observer.id,
            perspective = perspective,
            unknowns = existingEntry?.unknowns,
            sourceDiaryId = sourceDiaryId ?: existingEntry?.sourceDiaryId
        )
        diaryRepository.saveDiaryWithAssets(draftEntry, normalizedAssets)
        return draftEntry
    }

    @Suppress("LongParameterList")
    private suspend fun executeWithPayloadRetry(
        credentials: ResolvedCredentials,
        prompt: PromptBundle,
        scopedAssets: List<SourceAsset>,
        initialImages: List<CompressedImagePayload>,
        temperature: Double,
        requestJsonObject: Boolean
    ): LlmResult<String> {
        val firstResult = llmClient.generateCompletion(
            buildRequest(credentials, prompt, initialImages, temperature, requestJsonObject)
        )
        val shouldCompressRetry = firstResult is LlmResult.Failure &&
            (firstResult.httpCode == HTTP_PAYLOAD_TOO_LARGE || firstResult.error.kind == ErrorKind.PAYLOAD_TOO_LARGE) &&
            scopedAssets.isNotEmpty()
        return if (!shouldCompressRetry) {
            firstResult
        } else {
            val smallerImages = encodeVisualAssets(scopedAssets, compressed = true)
            llmClient.generateCompletion(
                buildRequest(credentials, prompt, smallerImages, temperature, requestJsonObject)
            )
        }
    }

    @Suppress("LongParameterList")
    private suspend fun finalizeOrRetryOutput(
        firstRawText: String,
        credentials: ResolvedCredentials,
        observer: Observer,
        perspective: Perspective,
        filteredFacts: List<Fact>,
        localDate: String,
        scopedAssets: List<SourceAsset>,
        initialImages: List<CompressedImagePayload>,
        temperature: Double,
        draftEntry: DiaryEntry,
        normalizedAssets: List<SourceAsset>
    ): ObserverGenerationOutcome {
        val validFactIds = filteredFacts.map { it.id }.toSet()
        val firstEval = evaluateCandidate(firstRawText, validFactIds, observer, perspective)
        if (firstEval is EvaluatedCandidate.Valid) {
            return persistSuccess(firstEval.content, firstEval.check, filteredFacts, draftEntry, normalizedAssets)
        }

        val retryHint = (firstEval as? EvaluatedCandidate.PerspectiveFailed)?.violations?.joinToString("；")
        val retryPrompt = buildObserverPromptUseCase.build(
            observer = observer,
            filteredFacts = filteredFacts,
            targetLocalDate = localDate,
            perspective = perspective,
            strictJsonRetry = true,
            perspectiveFixHint = retryHint,
            attachedImageCount = initialImages.size
        )
        val retryResult = executeWithPayloadRetry(
            credentials = credentials,
            prompt = retryPrompt,
            scopedAssets = scopedAssets,
            initialImages = initialImages,
            temperature = temperature,
            requestJsonObject = false
        )

        return resolveRetryOutcome(
            firstRawText = firstRawText,
            firstEval = firstEval,
            retryResult = retryResult,
            validFactIds = validFactIds,
            observer = observer,
            perspective = perspective,
            filteredFacts = filteredFacts,
            draftEntry = draftEntry,
            normalizedAssets = normalizedAssets
        )
    }

    @Suppress("LongParameterList")
    private suspend fun resolveRetryOutcome(
        firstRawText: String,
        firstEval: EvaluatedCandidate,
        retryResult: LlmResult<String>,
        validFactIds: Set<String>,
        observer: Observer,
        perspective: Perspective,
        filteredFacts: List<Fact>,
        draftEntry: DiaryEntry,
        normalizedAssets: List<SourceAsset>
    ): ObserverGenerationOutcome {
        val retryRawText = (retryResult as? LlmResult.Success)?.value
        val secondEval = retryRawText?.let { evaluateCandidate(it, validFactIds, observer, perspective) }

        return when {
            secondEval is EvaluatedCandidate.Valid -> persistSuccess(
                secondEval.content,
                secondEval.check,
                filteredFacts,
                draftEntry,
                normalizedAssets
            )
            secondEval is EvaluatedCandidate.PerspectiveFailed -> persistSuccess(
                secondEval.content,
                secondEval.check,
                filteredFacts,
                draftEntry,
                normalizedAssets
            )
            firstEval is EvaluatedCandidate.PerspectiveFailed -> persistSuccess(
                firstEval.content,
                firstEval.check,
                filteredFacts,
                draftEntry,
                normalizedAssets
            )
            else -> persistParseFallbackDraft(
                rawText = retryRawText?.takeIf { it.isNotBlank() } ?: firstRawText,
                draftEntry = draftEntry,
                normalizedAssets = normalizedAssets
            )
        }
    }

    private fun evaluateCandidate(
        rawText: String,
        validFactIds: Set<String>,
        observer: Observer,
        perspective: Perspective
    ): EvaluatedCandidate {
        val parsed = observerResponseParser.parse(rawText, validFactIds).getOrNull()
            ?: return EvaluatedCandidate.ParseFailed
        val check = perspectiveSelfChecker.check(
            bodyMd = parsed.bodyMd,
            unknowns = parsed.unknowns,
            observer = observer,
            perspective = perspective
        )
        return if (check.passed) {
            EvaluatedCandidate.Valid(parsed, check)
        } else {
            EvaluatedCandidate.PerspectiveFailed(parsed, check, check.violations)
        }
    }

    private suspend fun persistSuccess(
        content: GeneratedObserverContent,
        check: io.github.ixivpzz.aidiary.domain.model.PerspectiveCheckResult,
        filteredFacts: List<Fact>,
        draftEntry: DiaryEntry,
        normalizedAssets: List<SourceAsset>
    ): ObserverGenerationOutcome.Success {
        val factById = filteredFacts.associateBy { it.id }
        val howByAssetId = content.seen
            .mapNotNull { ref ->
                val assetId = factById[ref.factId]?.assetId
                val how = ref.how.trim()
                if (assetId != null && how.isNotEmpty()) assetId to how else null
            }
            .toMap()
        val updatedAssets = normalizedAssets.map { asset ->
            val caption = howByAssetId[asset.id]
            if (caption != null) asset.copy(caption = caption) else asset
        }
        val finalEntry = draftEntry.copy(
            title = content.title,
            bodyMd = content.bodyMd,
            mood = content.mood,
            status = DiaryStatus.GENERATED,
            unknowns = content.unknowns,
            updatedAt = clockMillis()
        )
        diaryRepository.saveDiaryWithAssets(finalEntry, updatedAssets)
        howByAssetId.forEach { (assetId, caption) ->
            assetRepository.updateCaption(assetId, caption)
        }
        return ObserverGenerationOutcome.Success(
            diary = DiaryWithAssets(entry = finalEntry, assets = updatedAssets),
            seen = content.seen,
            unknowns = content.unknowns,
            perspectiveCheck = check
        )
    }

    private suspend fun persistParseFallbackDraft(
        rawText: String,
        draftEntry: DiaryEntry,
        normalizedAssets: List<SourceAsset>
    ): ObserverGenerationOutcome.ParseFallbackDraft {
        val preserved = rawText.trim()
        val fallbackEntry = draftEntry.copy(
            title = draftEntry.title?.takeIf { it.isNotBlank() } ?: "${draftEntry.localDate} 观测草稿",
            bodyMd = preserved,
            mood = draftEntry.mood ?: DiaryMood.NEUTRAL,
            status = DiaryStatus.DRAFT,
            updatedAt = clockMillis()
        )
        diaryRepository.saveDiaryWithAssets(fallbackEntry, normalizedAssets)
        return ObserverGenerationOutcome.ParseFallbackDraft(
            diary = DiaryWithAssets(entry = fallbackEntry, assets = normalizedAssets),
            rawText = preserved,
            userMessage = ErrorKind.INVALID_FORMAT.defaultMessageZh
        )
    }

    private fun buildRequest(
        credentials: ResolvedCredentials,
        prompt: PromptBundle,
        images: List<CompressedImagePayload>,
        temperature: Double,
        requestJsonObject: Boolean
    ): LlmCompletionRequest = LlmCompletionRequest(
        baseUrl = credentials.config.baseUrl,
        apiKey = credentials.apiKey,
        model = credentials.config.model,
        systemPrompt = prompt.systemPrompt,
        userPrompt = prompt.userPrompt,
        images = images,
        temperature = temperature,
        requestJsonObject = requestJsonObject
    )

    private fun buildEmptyFactsMessage(observer: Observer, filtered: FilteredFactsResult): String {
        if (filtered.totalInputCount == 0) {
            return "还没有可用的照片或记录，请先选择照片后再让「${observer.name}」来写。"
        }
        val reasonHint = when (filtered.dropCounts.maxByOrNull { it.value }?.key) {
            FactDropReason.PLACE_OUT_OF_SCOPE -> "，地点不在可见范围内，可在上方标注今日场景"
            FactDropReason.TIME_WINDOW_OUT_OF_SCOPE ->
                "，TA 仅在「${observer.knowScope.timeWindow.displayNameZh}」出现"
            FactDropReason.SOURCE_OUT_OF_SCOPE -> "，素材类型不在可见范围内"
            FactDropReason.MEMORY_OUT_OF_SCOPE -> "，日期超出记忆范围"
            null -> ""
        }
        return "「${observer.name}」在它的可见范围内没看到今天的素材（已过滤 ${filtered.droppedCount} 条$reasonHint），可以换一位观测者或切回第一人称。"
    }

    private data class ResolvedCredentials(val config: ApiConfig, val apiKey: String)

    private sealed interface EvaluatedCandidate {
        data class Valid(
            val content: GeneratedObserverContent,
            val check: io.github.ixivpzz.aidiary.domain.model.PerspectiveCheckResult
        ) : EvaluatedCandidate

        data class PerspectiveFailed(
            val content: GeneratedObserverContent,
            val check: io.github.ixivpzz.aidiary.domain.model.PerspectiveCheckResult,
            val violations: List<String>
        ) : EvaluatedCandidate

        data object ParseFailed : EvaluatedCandidate
    }

    private companion object {
        const val HTTP_PAYLOAD_TOO_LARGE = 413
        const val RETRY_MAX_LONG_EDGE_PX = 640
        const val RETRY_JPEG_QUALITY = 60
        const val RETRY_MAX_PAYLOAD_BYTES = 2 * 1024 * 1024
    }
}
