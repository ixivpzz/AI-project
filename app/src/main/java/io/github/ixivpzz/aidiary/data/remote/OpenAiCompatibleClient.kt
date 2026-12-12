package io.github.ixivpzz.aidiary.data.remote

import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.data.remote.dto.ChatCompletionRequest
import io.github.ixivpzz.aidiary.data.remote.dto.ChatCompletionResponse
import io.github.ixivpzz.aidiary.data.remote.dto.ChatMessage
import io.github.ixivpzz.aidiary.data.remote.dto.ContentPart
import io.github.ixivpzz.aidiary.data.remote.dto.OpenAiErrorEnvelope
import io.github.ixivpzz.aidiary.data.remote.dto.ResponseFormatDto
import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.LlmClient
import io.github.ixivpzz.aidiary.domain.repository.LlmCompletionRequest
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * OpenAI-compatible HTTP client backed by OkHttp and kotlinx.serialization.
 * Communicates strictly with the user-configured base URL and never logs secrets or payloads.
 */
class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient = defaultOkHttpClient(),
    private val json: Json = defaultJson(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val delayFn: suspend (Long) -> Unit = { millis -> delay(millis) }
) : LlmClient {
    override suspend fun generateCompletion(request: LlmCompletionRequest): LlmResult<String> = executeCompletion(
        request = request,
        requireNonBlankText = true
    )

    override suspend fun testConnection(baseUrl: String, apiKey: String, model: String): LlmResult<Unit> {
        val result = executeCompletion(
            request = LlmCompletionRequest(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
                systemPrompt = "",
                userPrompt = TEST_CONNECTION_PROMPT,
                images = emptyList(),
                temperature = OMIT_TEMPERATURE_PLACEHOLDER,
                maxTokens = TEST_CONNECTION_MAX_TOKENS,
                requestJsonObject = false
            ),
            requireNonBlankText = false,
            omitTemperature = true
        )
        return when (result) {
            is LlmResult.Success -> LlmResult.Success(Unit)
            is LlmResult.Failure -> result
        }
    }

    private suspend fun executeCompletion(
        request: LlmCompletionRequest,
        requireNonBlankText: Boolean,
        omitTemperature: Boolean = false
    ): LlmResult<String> {
        val normalizedUrl = resolveEndpointOrNull(request.baseUrl)
        val trimmedKey = request.apiKey.trim()
        val trimmedModel = request.model.trim()
        if (normalizedUrl == null || trimmedKey.isEmpty() || trimmedModel.isEmpty()) {
            return LlmResult.Failure(AppError(ErrorKind.NOT_CONFIGURED))
        }

        val retryState = RetryState(
            useJsonObject = request.requestJsonObject,
            includeImages = request.images.isNotEmpty()
        )
        var finalResult: LlmResult<String>? = null

        while (finalResult == null) {
            val effectiveImages = if (retryState.includeImages) request.images else emptyList()
            val payloadJson = encodeRequestPayload(
                request = request,
                model = trimmedModel,
                images = effectiveImages,
                useJsonObject = retryState.useJsonObject,
                omitTemperature = omitTemperature
            )
            SafeLog.d(
                TAG,
                "Dispatching LLM request images=${effectiveImages.size} jsonMode=${retryState.useJsonObject}"
            )
            when (val httpOutcome = performPost(normalizedUrl, trimmedKey, payloadJson)) {
                is HttpOutcome.NetworkFailure -> {
                    SafeLog.w(TAG, "Network failure during LLM call: ${httpOutcome.errorName}")
                    finalResult = LlmResult.Failure(AppError(ErrorKind.NETWORK_UNAVAILABLE))
                }
                is HttpOutcome.Response -> {
                    val decision = handleHttpResponse(
                        code = httpOutcome.code,
                        rawBody = httpOutcome.body,
                        requireNonBlankText = requireNonBlankText,
                        retryState = retryState
                    )
                    when (decision) {
                        is ResponseDecision.Complete -> finalResult = decision.result
                        is ResponseDecision.RetryAfter -> {
                            if (decision.delayMs > 0L) {
                                delayFn(decision.delayMs)
                            }
                        }
                    }
                }
            }
        }
        return finalResult
    }

    private fun resolveEndpointOrNull(baseUrl: String): String? = try {
        normalizeChatCompletionsUrl(baseUrl)
    } catch (err: IllegalArgumentException) {
        SafeLog.w(TAG, "Invalid configured baseUrl: ${err.javaClass.simpleName}")
        null
    }

    private fun encodeRequestPayload(
        request: LlmCompletionRequest,
        model: String,
        images: List<CompressedImagePayload>,
        useJsonObject: Boolean,
        omitTemperature: Boolean
    ): String {
        val messages = buildList {
            if (request.systemPrompt.isNotBlank()) {
                add(ChatMessage.text(ROLE_SYSTEM, request.systemPrompt))
            }
            if (images.isEmpty()) {
                add(ChatMessage.text(ROLE_USER, request.userPrompt))
            } else {
                val parts = buildList {
                    add(ContentPart.text(request.userPrompt))
                    images.forEach { image ->
                        add(ContentPart.jpegBase64(image.base64Jpeg))
                    }
                }
                add(ChatMessage.multimodal(ROLE_USER, parts, json))
            }
        }

        val dto = ChatCompletionRequest(
            model = model,
            messages = messages,
            temperature = if (omitTemperature) null else request.temperature,
            maxTokens = request.maxTokens,
            responseFormat = if (useJsonObject) ResponseFormatDto() else null
        )
        return json.encodeToString(ChatCompletionRequest.serializer(), dto)
    }

    private suspend fun performPost(endpointUrl: String, apiKey: String, payloadJson: String): HttpOutcome =
        withContext(ioDispatcher) {
            suspendCancellableCoroutine { continuation ->
                val request = Request.Builder()
                    .url(endpointUrl)
                    .header(HEADER_AUTHORIZATION, "$BEARER_PREFIX$apiKey")
                    .header(HEADER_CONTENT_TYPE, JSON_MEDIA_TYPE_VALUE)
                    .post(payloadJson.toRequestBody(jsonMediaType))
                    .build()
                val call = httpClient.newCall(request)
                continuation.invokeOnCancellation {
                    call.cancel()
                }
                call.enqueue(
                    object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (continuation.isActive) {
                                continuation.resume(HttpOutcome.NetworkFailure(e.javaClass.simpleName))
                            }
                        }

                        override fun onResponse(call: Call, response: Response) {
                            val outcome = try {
                                response.use { res ->
                                    HttpOutcome.Response(
                                        code = res.code,
                                        body = res.body?.string().orEmpty()
                                    )
                                }
                            } catch (ioError: IOException) {
                                HttpOutcome.NetworkFailure(ioError.javaClass.simpleName)
                            }
                            if (continuation.isActive) {
                                continuation.resume(outcome)
                            }
                        }
                    }
                )
            }
        }

    private fun handleHttpResponse(
        code: Int,
        rawBody: String,
        requireNonBlankText: Boolean,
        retryState: RetryState
    ): ResponseDecision {
        if (code in HTTP_OK_START..HTTP_OK_END) {
            return ResponseDecision.Complete(parseSuccessBody(code, rawBody, requireNonBlankText))
        }
        val errorSummary = extractErrorSummary(rawBody)
        SafeLog.w(TAG, "LLM HTTP failure status=$code")

        return when {
            code == HTTP_UNAUTHORIZED || code == HTTP_FORBIDDEN ->
                ResponseDecision.Complete(
                    LlmResult.Failure(
                        error = AppError(ErrorKind.AUTH_FAILED),
                        httpCode = code,
                        supportsJsonFormat = retryState.supportsJsonFormat
                    )
                )
            code == HTTP_PAYLOAD_TOO_LARGE ->
                ResponseDecision.Complete(
                    LlmResult.Failure(
                        error = AppError(ErrorKind.PAYLOAD_TOO_LARGE),
                        httpCode = code,
                        supportsJsonFormat = retryState.supportsJsonFormat
                    )
                )
            code == HTTP_PAYMENT_REQUIRED || containsAnyKeyword(errorSummary, quotaKeywords) ->
                ResponseDecision.Complete(
                    LlmResult.Failure(
                        error = AppError(ErrorKind.INSUFFICIENT_QUOTA),
                        httpCode = code,
                        supportsJsonFormat = retryState.supportsJsonFormat
                    )
                )
            code == HTTP_TOO_MANY_REQUESTS -> retryOrFail(
                code = code,
                currentRetries = retryState.rateLimitRetries,
                maxRetries = MAX_RATE_LIMIT_RETRIES,
                backoffMs = RATE_LIMIT_BACKOFF_MS,
                errorKind = ErrorKind.RATE_LIMITED,
                supportsJsonFormat = retryState.supportsJsonFormat,
                onIncrement = { retryState.rateLimitRetries += 1 }
            )
            isMultimodalFallbackEligible(code, retryState, errorSummary) -> {
                retryState.includeImages = false
                retryState.multimodalFallbackDone = true
                SafeLog.i(TAG, "Provider rejected multimodal image_url, falling back to text-only prompt")
                ResponseDecision.RetryAfter(delayMs = 0L)
            }
            isJsonFormatFallbackEligible(code, retryState, errorSummary) -> {
                retryState.useJsonObject = false
                retryState.jsonFallbackDone = true
                retryState.supportsJsonFormat = false
                SafeLog.i(TAG, "Provider rejected response_format, falling back to plain text prompt")
                ResponseDecision.RetryAfter(delayMs = 0L)
            }
            code in HTTP_SERVER_ERROR_START..HTTP_SERVER_ERROR_END -> retryOrFail(
                code = code,
                currentRetries = retryState.serverRetries,
                maxRetries = MAX_SERVER_RETRIES,
                backoffMs = SERVER_ERROR_BACKOFF_MS * (retryState.serverRetries + 1),
                errorKind = ErrorKind.SERVER_ERROR,
                supportsJsonFormat = retryState.supportsJsonFormat,
                onIncrement = { retryState.serverRetries += 1 }
            )
            else ->
                ResponseDecision.Complete(
                    LlmResult.Failure(
                        error = AppError(
                            kind = ErrorKind.UNKNOWN,
                            message = UNSUPPORTED_REQUEST_MESSAGE_ZH,
                            retryable = false
                        ),
                        httpCode = code,
                        supportsJsonFormat = retryState.supportsJsonFormat
                    )
                )
        }
    }

    private fun parseSuccessBody(code: Int, rawBody: String, requireNonBlankText: Boolean): LlmResult<String> {
        val parsed = try {
            json.decodeFromString(ChatCompletionResponse.serializer(), rawBody)
        } catch (err: SerializationException) {
            SafeLog.w(TAG, "Failed parsing LLM response envelope: ${err.javaClass.simpleName}")
            null
        } catch (err: IllegalArgumentException) {
            SafeLog.w(TAG, "Invalid LLM response payload: ${err.javaClass.simpleName}")
            null
        }
        val content = parsed?.choices?.firstOrNull()?.message?.extractText()?.trim()
        val hasValidText = !requireNonBlankText || !content.isNullOrBlank()
        val isValid = parsed != null && parsed.choices.isNotEmpty() && hasValidText
        return if (isValid) {
            LlmResult.Success(content.orEmpty())
        } else {
            LlmResult.Failure(
                error = AppError(ErrorKind.INVALID_FORMAT),
                httpCode = code
            )
        }
    }

    private fun retryOrFail(
        code: Int,
        currentRetries: Int,
        maxRetries: Int,
        backoffMs: Long,
        errorKind: ErrorKind,
        supportsJsonFormat: Boolean,
        onIncrement: () -> Unit
    ): ResponseDecision = if (currentRetries < maxRetries) {
        onIncrement()
        ResponseDecision.RetryAfter(delayMs = backoffMs)
    } else {
        ResponseDecision.Complete(
            LlmResult.Failure(
                error = AppError(errorKind),
                httpCode = code,
                supportsJsonFormat = supportsJsonFormat
            )
        )
    }

    private fun extractErrorSummary(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return try {
            json.decodeFromString(OpenAiErrorEnvelope.serializer(), rawBody).combinedSummary()
        } catch (_: SerializationException) {
            rawBody
        } catch (_: IllegalArgumentException) {
            rawBody
        }
    }

    private fun isMultimodalFallbackEligible(code: Int, retryState: RetryState, errorSummary: String): Boolean {
        val isRejectStatus = code == HTTP_BAD_REQUEST || code == HTTP_UNPROCESSABLE_ENTITY
        val canAttemptFallback = retryState.includeImages && !retryState.multimodalFallbackDone
        return isRejectStatus &&
            canAttemptFallback &&
            containsAnyKeyword(errorSummary, multimodalRejectKeywords)
    }

    private fun isJsonFormatFallbackEligible(code: Int, retryState: RetryState, errorSummary: String): Boolean {
        val isFormatRejectStatus = code == HTTP_BAD_REQUEST || code == HTTP_UNPROCESSABLE_ENTITY
        val canAttemptFallback = retryState.useJsonObject && !retryState.jsonFallbackDone
        return isFormatRejectStatus &&
            canAttemptFallback &&
            containsAnyKeyword(errorSummary, responseFormatKeywords)
    }

    private class RetryState(
        var useJsonObject: Boolean,
        var includeImages: Boolean = false,
        var jsonFallbackDone: Boolean = false,
        var multimodalFallbackDone: Boolean = false,
        var supportsJsonFormat: Boolean = true,
        var rateLimitRetries: Int = 0,
        var serverRetries: Int = 0
    )

    private sealed interface HttpOutcome {
        data class Response(val code: Int, val body: String) : HttpOutcome

        data class NetworkFailure(val errorName: String) : HttpOutcome
    }

    private sealed interface ResponseDecision {
        data class Complete(val result: LlmResult<String>) : ResponseDecision

        data class RetryAfter(val delayMs: Long) : ResponseDecision
    }

    companion object {
        private const val TAG = "OpenAiCompatibleClient"
        private const val ROLE_SYSTEM = "system"
        private const val ROLE_USER = "user"
        private const val HEADER_AUTHORIZATION = "Authorization"
        private const val BEARER_PREFIX = "Bearer "
        private const val HEADER_CONTENT_TYPE = "Content-Type"
        private const val JSON_MEDIA_TYPE_VALUE = "application/json; charset=utf-8"
        private const val TEST_CONNECTION_PROMPT = "hi"
        private const val TEST_CONNECTION_MAX_TOKENS = 8
        private const val OMIT_TEMPERATURE_PLACEHOLDER = 0.0

        private const val CONNECT_TIMEOUT_SECONDS = 20L
        private const val READ_TIMEOUT_SECONDS = 90L
        private const val WRITE_TIMEOUT_SECONDS = 60L

        private const val MAX_RATE_LIMIT_RETRIES = 1
        private const val MAX_SERVER_RETRIES = 2
        private const val RATE_LIMIT_BACKOFF_MS = 1_500L
        private const val SERVER_ERROR_BACKOFF_MS = 1_000L

        private const val HTTP_OK_START = 200
        private const val HTTP_OK_END = 299
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_PAYMENT_REQUIRED = 402
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_PAYLOAD_TOO_LARGE = 413
        private const val HTTP_UNPROCESSABLE_ENTITY = 422
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val HTTP_SERVER_ERROR_START = 500
        private const val HTTP_SERVER_ERROR_END = 599

        private const val SEGMENT_V1 = "v1"
        private const val SEGMENT_CHAT = "chat"
        private const val SEGMENT_COMPLETIONS = "completions"
        private const val UNSUPPORTED_REQUEST_MESSAGE_ZH = "当前模型不支持该请求，请检查模型设置"

        private val jsonMediaType = JSON_MEDIA_TYPE_VALUE.toMediaType()
        private val versionSegmentRegex = Regex("^v\\d+[a-z0-9._-]*$", RegexOption.IGNORE_CASE)
        private val quotaKeywords = listOf(
            "insufficient_quota",
            "quota",
            "insufficient_balance",
            "balance",
            "billing"
        )
        private val responseFormatKeywords = listOf(
            "response_format",
            "json_object",
            "json mode"
        )
        private val multimodalRejectKeywords = listOf(
            "image_url",
            "multimodal",
            "vision",
            "unknown variant",
            "expected a string",
            "does not support image",
            "invalid content type"
        )

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
            encodeDefaults = true
        }

        fun normalizeChatCompletionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            require(trimmed.isNotEmpty()) { "Base URL must not be blank" }
            val parsed = trimmed.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Invalid HTTP(S) base URL")
            val cleanSegments = parsed.pathSegments.filter { it.isNotEmpty() }
            val endsWithCompletions = cleanSegments.size >= 2 &&
                cleanSegments[cleanSegments.size - 2].equals(SEGMENT_CHAT, ignoreCase = true) &&
                cleanSegments.last().equals(SEGMENT_COMPLETIONS, ignoreCase = true)

            val targetSegments = when {
                endsWithCompletions -> cleanSegments
                cleanSegments.any { versionSegmentRegex.matches(it) } ->
                    cleanSegments + listOf(SEGMENT_CHAT, SEGMENT_COMPLETIONS)
                else ->
                    cleanSegments + listOf(SEGMENT_V1, SEGMENT_CHAT, SEGMENT_COMPLETIONS)
            }

            val builder = parsed.newBuilder()
            repeat(parsed.pathSize) {
                builder.removePathSegment(0)
            }
            targetSegments.forEach { segment ->
                builder.addPathSegment(segment)
            }
            return builder.build().toString()
        }

        internal fun containsAnyKeyword(summary: String, keywords: List<String>): Boolean {
            if (summary.isBlank()) return false
            val lowered = summary.lowercase()
            return keywords.any { lowered.contains(it) }
        }
    }
}
