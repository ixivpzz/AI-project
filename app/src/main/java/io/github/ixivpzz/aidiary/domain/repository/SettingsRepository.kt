package io.github.ixivpzz.aidiary.domain.repository

import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    fun observeActiveConfig(): Flow<ApiConfig?>

    suspend fun getActiveConfig(): ApiConfig?

    suspend fun saveConfig(provider: ApiProvider, baseUrl: String, model: String, rawApiKey: String): ApiConfig

    suspend fun getDecryptedApiKey(keyAlias: String): String?

    suspend fun hasApiKey(keyAlias: String): Boolean

    suspend fun deleteAllData()
}
