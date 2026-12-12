package io.github.ixivpzz.aidiary.data.repository

import android.content.Context
import androidx.room.withTransaction
import io.github.ixivpzz.aidiary.core.crypto.KeyStoreHelper
import io.github.ixivpzz.aidiary.data.local.AppDatabase
import io.github.ixivpzz.aidiary.data.local.converter.toDomain
import io.github.ixivpzz.aidiary.data.local.converter.toEntity
import io.github.ixivpzz.aidiary.data.local.dao.ApiConfigDao
import io.github.ixivpzz.aidiary.data.local.dao.DiaryDao
import io.github.ixivpzz.aidiary.data.local.dao.JobDao
import io.github.ixivpzz.aidiary.data.local.dao.ObserverDao
import io.github.ixivpzz.aidiary.data.local.dao.SourceAssetDao
import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class SettingsRepositoryImpl(
    private val database: AppDatabase,
    private val keyStoreHelper: KeyStoreHelper,
    private val cacheDir: File,
    private val apiConfigDao: ApiConfigDao = database.apiConfigDao(),
    private val diaryDao: DiaryDao = database.diaryDao(),
    private val sourceAssetDao: SourceAssetDao = database.sourceAssetDao(),
    private val jobDao: JobDao = database.jobDao(),
    private val observerDao: ObserverDao = database.observerDao(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SettingsRepository {
    constructor(
        context: Context,
        database: AppDatabase,
        keyStoreHelper: KeyStoreHelper
    ) : this(
        database = database,
        keyStoreHelper = keyStoreHelper,
        cacheDir = context.applicationContext.cacheDir
    )

    override fun observeActiveConfig(): Flow<ApiConfig?> = apiConfigDao.observeLatest().map { it?.toDomain() }

    override suspend fun getActiveConfig(): ApiConfig? = apiConfigDao.getLatest()?.toDomain()

    override suspend fun saveConfig(
        provider: ApiProvider,
        baseUrl: String,
        model: String,
        rawApiKey: String
    ): ApiConfig {
        val normalizedBaseUrl = baseUrl.trim()
        val normalizedModel = model.trim()
        val normalizedKey = rawApiKey.trim()
        require(normalizedBaseUrl.isNotBlank()) { "API 地址不能为空" }
        require(normalizedModel.isNotBlank()) { "模型名称不能为空" }

        val existing = apiConfigDao.getLatest()
        val configId = existing?.id ?: idGenerator()
        val keyAlias = existing?.keyAlias ?: "$API_KEY_ALIAS_PREFIX$configId"

        if (normalizedKey.isNotEmpty()) {
            withContext(ioDispatcher) {
                keyStoreHelper.storeSecret(alias = keyAlias, plaintext = normalizedKey)
            }
        } else {
            val hasExistingKey = existing != null &&
                withContext(ioDispatcher) {
                    keyStoreHelper.hasSecret(existing.keyAlias)
                }
            require(hasExistingKey) { "请填写 API Key" }
        }

        val config = ApiConfig(
            id = configId,
            provider = provider,
            baseUrl = normalizedBaseUrl,
            model = normalizedModel,
            keyAlias = keyAlias,
            createdAt = clockMillis()
        )
        apiConfigDao.upsert(config.toEntity())
        return config
    }

    override suspend fun getDecryptedApiKey(keyAlias: String): String? = if (keyAlias.isBlank()) {
        null
    } else {
        withContext(ioDispatcher) {
            keyStoreHelper.readSecret(keyAlias)
        }
    }

    override suspend fun hasApiKey(keyAlias: String): Boolean = if (keyAlias.isBlank()) {
        false
    } else {
        withContext(ioDispatcher) {
            keyStoreHelper.hasSecret(keyAlias)
        }
    }

    override suspend fun deleteAllData() {
        database.withTransaction {
            sourceAssetDao.deleteAll()
            diaryDao.deleteAll()
            jobDao.deleteAll()
            apiConfigDao.deleteAll()
            observerDao.deleteAll()
        }
        withContext(ioDispatcher) {
            keyStoreHelper.clearAllSecrets()
            LocalCacheCleaner.clearAllCache(cacheDir = cacheDir)
        }
    }

    private companion object {
        const val API_KEY_ALIAS_PREFIX = "api_key_"
    }
}
