package io.github.ixivpzz.aidiary.domain.repository

import io.github.ixivpzz.aidiary.domain.model.AppError

data class CompressedImagePayload(val assetId: String, val base64Jpeg: String, val sizeBytes: Int)

data class LlmCompletionRequest(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val systemPrompt: String,
    val userPrompt: String,
    val images: List<CompressedImagePayload> = emptyList(),
    val temperature: Double = DEFAULT_TEMPERATURE,
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
    val requestJsonObject: Boolean = true
) {
    companion object {
        const val DEFAULT_TEMPERATURE = 0.8
        const val DEFAULT_MAX_TOKENS = 1200
    }
}

sealed interface LlmResult<out T> {
    data class Success<T>(val value: T) : LlmResult<T>

    data class Failure(val error: AppError, val httpCode: Int? = null, val supportsJsonFormat: Boolean = true) :
        LlmResult<Nothing>
}

interface LlmClient {
    suspend fun generateCompletion(request: LlmCompletionRequest): LlmResult<String>

    suspend fun testConnection(baseUrl: String, apiKey: String, model: String): LlmResult<Unit>
}
