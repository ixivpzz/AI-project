package com.yourname.aidiary.domain.repository

import com.yourname.aidiary.domain.model.ApiConfig
import com.yourname.aidiary.domain.model.ApiProvider
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    fun observeActiveConfig(): Flow<ApiConfig?>

    suspend fun getActiveConfig(): ApiConfig?

    suspend fun saveConfig(provider: ApiProvider, baseUrl: String, model: String, rawApiKey: String): ApiConfig

    suspend fun getDecryptedApiKey(keyAlias: String): String?

    suspend fun hasApiKey(keyAlias: String): Boolean

    suspend fun deleteAllData()
}
