package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.model.GeneratedDiaryContent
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
import java.util.UUID

/**
 * Orchestrates the full AI diary generation flow:
 * config validation, draft preservation, image compression, LLM calls with 413/format retries,
 * response parsing with raw-text draft fallback, and asset caption write-back.
 */
class GenerateDiaryUseCase(
    private val settingsRepository: SettingsRepository,
    private val diaryRepository: DiaryRepository,
    private val assetRepository: AssetRepository,
    private val imageEncoder: ImageEncoder,
    private val llmClient: LlmClient,
    private val buildPromptUseCase: BuildPromptUseCase = BuildPromptUseCase(),
    private val diaryResponseParser: DiaryResponseParser = DiaryResponseParser(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    suspend fun generate(
        localDate: String,
        assets: List<SourceAsset>,
        userHint: String? = null,
        existingDiaryId: String? = null
    ): GenerationOutcome {
        val credentials = loadCredentialsOrNull()
            ?: return GenerationOutcome.Failure(
                error = AppError(ErrorKind.NOT_CONFIGURED),
                draftDiaryId = existingDiaryId
            )

        val draftState = prepareDraft(
            localDate = localDate,
            assets = assets,
            existingDiaryId = existingDiaryId,
            modelName = credentials.config.model
        )
        val compressedImages = compressInitial(draftState.assets)
        val completionAttempt = requestCompletionWithPayloadFallback(
            credentials = credentials,
            draftState = draftState,
            userHint = userHint,
            initialImages = compressedImages
        )

        return when (val completion = completionAttempt.result) {
            is LlmResult.Failure -> GenerationOutcome.Failure(
                error = completion.error,
                draftDiaryId = draftState.entry.id
            )
            is LlmResult.Success -> resolveParsedOutcome(
                credentials = credentials,
                draftState = draftState,
                userHint = userHint,
                images = completionAttempt.imagesUsed,
                initialRawText = completion.value
            )
        }
    }

    private suspend fun loadCredentialsOrNull(): ResolvedCredentials? {
        val config = settingsRepository.getActiveConfig()
        val apiKey = config?.let { settingsRepository.getDecryptedApiKey(it.keyAlias) }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        return if (config != null && apiKey != null) {
            ResolvedCredentials(config = config, apiKey = apiKey)
        } else {
            null
        }
    }

    private suspend fun prepareDraft(
        localDate: String,
        assets: List<SourceAsset>,
        existingDiaryId: String?,
        modelName: String
    ): DiaryWithAssets {
        val existingDiary = existingDiaryId?.takeIf { it.isNotBlank() }?.let { diaryRepository.getDiary(it) }
        val diaryId = existingDiary?.entry?.id
            ?: existingDiaryId?.takeIf { it.isNotBlank() }
            ?: idGenerator()
        val effectiveAssets = if (assets.isNotEmpty()) {
            assets
        } else {
            existingDiary?.assets ?: assetRepository.getAssetsForDiary(diaryId)
        }
        val normalizedAssets = effectiveAssets.map { it.copy(diaryId = diaryId) }
        val now = clockMillis()
        val existingEntry = existingDiary?.entry
        val draftEntry = DiaryEntry(
            id = diaryId,
            localDate = localDate,
            title = existingEntry?.title ?: defaultDraftTitle(localDate),
            bodyMd = existingEntry?.bodyMd.orEmpty(),
            mood = existingEntry?.mood,
            status = DiaryStatus.DRAFT,
            model = modelName,
            promptVersion = BuildPromptUseCase.PROMPT_VERSION,
            createdAt = existingEntry?.createdAt ?: now,
            updatedAt = now,
            deletedAt = null
        )
        diaryRepository.saveDiaryWithAssets(draftEntry, normalizedAssets)
        return DiaryWithAssets(entry = draftEntry, assets = normalizedAssets)
    }

    private suspend fun compressInitial(assets: List<SourceAsset>): List<CompressedImagePayload> =
        imageEncoder.compressForUpload(
            assets = assets,
            maxCount = ImageEncoder.DEFAULT_MAX_COUNT,
            maxLongEdgePx = ImageEncoder.DEFAULT_MAX_LONG_EDGE_PX,
            jpegQuality = ImageEncoder.DEFAULT_JPEG_QUALITY,
            maxTotalPayloadBytes = ImageEncoder.DEFAULT_MAX_TOTAL_PAYLOAD_BYTES
        )

    private suspend fun compressForPayloadRetry(assets: List<SourceAsset>): List<CompressedImagePayload> =
        imageEncoder.compressForUpload(
            assets = assets,
            maxCount = ImageEncoder.DEFAULT_MAX_COUNT,
            maxLongEdgePx = RETRY_413_MAX_LONG_EDGE_PX,
            jpegQuality = RETRY_413_JPEG_QUALITY,
            maxTotalPayloadBytes = RETRY_413_MAX_PAYLOAD_BYTES
        )

    private suspend fun requestCompletionWithPayloadFallback(
        credentials: ResolvedCredentials,
        draftState: DiaryWithAssets,
        userHint: String?,
        initialImages: List<CompressedImagePayload>
    ): CompletionAttempt {
        val prompt = buildPromptUseCase.build(
            localDate = draftState.entry.localDate,
            assets = draftState.assets,
            userHint = userHint,
            strictJsonRetry = false
        )
        var imagesUsed = initialImages
        var result = llmClient.generateCompletion(
            buildCompletionRequest(
                credentials = credentials,
                prompt = prompt,
                images = imagesUsed,
                requestJsonObject = true
            )
        )
        if (result is LlmResult.Failure && result.error.kind == ErrorKind.PAYLOAD_TOO_LARGE) {
            imagesUsed = compressForPayloadRetry(draftState.assets)
            result = llmClient.generateCompletion(
                buildCompletionRequest(
                    credentials = credentials,
                    prompt = prompt,
                    images = imagesUsed,
                    requestJsonObject = result.supportsJsonFormat
                )
            )
        }
        return CompletionAttempt(result = result, imagesUsed = imagesUsed)
    }

    private suspend fun resolveParsedOutcome(
        credentials: ResolvedCredentials,
        draftState: DiaryWithAssets,
        userHint: String?,
        images: List<CompressedImagePayload>,
        initialRawText: String
    ): GenerationOutcome {
        val validAssetIds = draftState.assets.map { it.id }.toSet()
        var preservedRawText = initialRawText
        var parsed = diaryResponseParser.parse(initialRawText, validAssetIds)

        if (parsed.isFailure) {
            val retryPrompt = buildPromptUseCase.build(
                localDate = draftState.entry.localDate,
                assets = draftState.assets,
                userHint = userHint,
                strictJsonRetry = true
            )
            val retryCompletion = llmClient.generateCompletion(
                buildCompletionRequest(
                    credentials = credentials,
                    prompt = retryPrompt,
                    images = images,
                    requestJsonObject = false
                )
            )
            if (retryCompletion is LlmResult.Success) {
                val retryParsed = diaryResponseParser.parse(retryCompletion.value, validAssetIds)
                if (retryParsed.isSuccess) {
                    parsed = retryParsed
                } else {
                    preservedRawText = retryCompletion.value.ifBlank { preservedRawText }
                }
            }
        }

        val content = parsed.getOrNull()
        return if (content != null) {
            persistGeneratedSuccess(credentials.config.model, draftState, content)
        } else {
            persistFallbackDraft(draftState, preservedRawText)
        }
    }

    private suspend fun persistGeneratedSuccess(
        modelName: String,
        draftState: DiaryWithAssets,
        content: GeneratedDiaryContent
    ): GenerationOutcome.Success {
        val reasonByAssetId = content.sources
            .filter { it.why.isNotBlank() }
            .associate { it.assetId to it.why }
        val updatedAssets = draftState.assets.map { asset ->
            val reason = reasonByAssetId[asset.id]
            if (reason != null) asset.copy(caption = reason) else asset
        }
        val generatedEntry = draftState.entry.copy(
            title = content.title,
            bodyMd = content.bodyMd,
            mood = content.mood,
            status = DiaryStatus.GENERATED,
            model = modelName,
            promptVersion = BuildPromptUseCase.PROMPT_VERSION,
            updatedAt = clockMillis()
        )
        diaryRepository.saveDiaryWithAssets(generatedEntry, updatedAssets)
        reasonByAssetId.forEach { (assetId, reason) ->
            assetRepository.updateCaption(assetId, reason)
        }
        return GenerationOutcome.Success(
            diary = DiaryWithAssets(entry = generatedEntry, assets = updatedAssets),
            highlights = content.highlights
        )
    }

    private suspend fun persistFallbackDraft(
        draftState: DiaryWithAssets,
        rawText: String
    ): GenerationOutcome.ParseFallbackDraft {
        val fallbackEntry = draftState.entry.copy(
            title = defaultDraftTitle(draftState.entry.localDate),
            bodyMd = rawText,
            status = DiaryStatus.DRAFT,
            updatedAt = clockMillis()
        )
        diaryRepository.saveDiaryWithAssets(fallbackEntry, draftState.assets)
        return GenerationOutcome.ParseFallbackDraft(
            diary = DiaryWithAssets(entry = fallbackEntry, assets = draftState.assets),
            rawText = rawText,
            userMessage = ErrorKind.INVALID_FORMAT.defaultMessageZh
        )
    }

    private fun buildCompletionRequest(
        credentials: ResolvedCredentials,
        prompt: PromptBundle,
        images: List<CompressedImagePayload>,
        requestJsonObject: Boolean
    ): LlmCompletionRequest = LlmCompletionRequest(
        baseUrl = credentials.config.baseUrl,
        apiKey = credentials.apiKey,
        model = credentials.config.model,
        systemPrompt = prompt.systemPrompt,
        userPrompt = prompt.userPrompt,
        images = images,
        requestJsonObject = requestJsonObject
    )

    private fun defaultDraftTitle(localDate: String): String = "$localDate 日记草稿"

    private data class ResolvedCredentials(val config: ApiConfig, val apiKey: String)

    private data class CompletionAttempt(val result: LlmResult<String>, val imagesUsed: List<CompressedImagePayload>)

    companion object {
        private const val RETRY_413_MAX_LONG_EDGE_PX = 640
        private const val RETRY_413_JPEG_QUALITY = 60
        private const val RETRY_413_MAX_PAYLOAD_BYTES = 2 * 1024 * 1024
    }
}
