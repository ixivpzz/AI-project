package io.github.ixivpzz.aidiary.ui

import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import io.github.ixivpzz.aidiary.domain.repository.LlmClient
import io.github.ixivpzz.aidiary.domain.repository.LlmCompletionRequest
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import io.github.ixivpzz.aidiary.domain.repository.PhotoMetadataReader
import io.github.ixivpzz.aidiary.domain.repository.RawPhotoMetadata
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeSettingsRepository(
    initialConfig: ApiConfig? = null,
    private var storedKey: String? = null,
    private val createdTimestamp: Long = DEFAULT_TIMESTAMP
) : SettingsRepository {
    private val configFlow = MutableStateFlow(initialConfig)
    var deletedAllCalled: Boolean = false
        private set

    fun setConfig(config: ApiConfig?, key: String?) {
        storedKey = key
        configFlow.value = config
    }

    override fun observeActiveConfig(): Flow<ApiConfig?> = configFlow

    override suspend fun getActiveConfig(): ApiConfig? = configFlow.value

    override suspend fun saveConfig(
        provider: ApiProvider,
        baseUrl: String,
        model: String,
        rawApiKey: String
    ): ApiConfig {
        val trimmed = rawApiKey.trim()
        if (trimmed.isNotEmpty()) {
            storedKey = trimmed
        }
        val saved = ApiConfig(
            id = "cfg-1",
            provider = provider,
            baseUrl = baseUrl.trim(),
            model = model.trim(),
            keyAlias = "alias-1",
            createdAt = createdTimestamp
        )
        configFlow.value = saved
        return saved
    }

    override suspend fun getDecryptedApiKey(keyAlias: String): String? = storedKey

    override suspend fun hasApiKey(keyAlias: String): Boolean = !storedKey.isNullOrBlank()

    override suspend fun deleteAllData() {
        deletedAllCalled = true
        storedKey = null
        configFlow.value = null
    }

    private companion object {
        const val DEFAULT_TIMESTAMP = 1_765_000_000_000L
    }
}

class FakeLlmClient(
    private val responses: ArrayDeque<LlmResult<String>> = ArrayDeque(),
    private val testResult: LlmResult<Unit> = LlmResult.Success(Unit)
) : LlmClient {
    val calls = mutableListOf<LlmCompletionRequest>()
    var lastTestedApiKey: String? = null
        private set

    override suspend fun generateCompletion(request: LlmCompletionRequest): LlmResult<String> {
        calls += request
        return if (responses.isNotEmpty()) {
            responses.removeFirst()
        } else {
            LlmResult.Failure(AppError(ErrorKind.UNKNOWN))
        }
    }

    override suspend fun testConnection(baseUrl: String, apiKey: String, model: String): LlmResult<Unit> {
        lastTestedApiKey = apiKey
        return testResult
    }
}

class FakePhotoMetadataReader(private val items: Map<String, RawPhotoMetadata>, private val fallbackDate: String) :
    PhotoMetadataReader {
    override suspend fun readMetadata(uri: String): RawPhotoMetadata =
        items[uri] ?: RawPhotoMetadata(uri, AssetKind.PHOTO, null, fallbackDate)

    override suspend fun readMetadataBatch(uris: List<String>): List<RawPhotoMetadata> = uris.map { readMetadata(it) }
}

class FakeImageEncoder : ImageEncoder {
    override suspend fun compressForUpload(
        assets: List<SourceAsset>,
        maxCount: Int,
        maxLongEdgePx: Int,
        jpegQuality: Int,
        maxTotalPayloadBytes: Int
    ): List<CompressedImagePayload> = assets.take(maxCount).map {
        CompressedImagePayload(it.id, "AQID", FAKE_PAYLOAD_BYTES)
    }

    private companion object {
        const val FAKE_PAYLOAD_BYTES = 4
    }
}
