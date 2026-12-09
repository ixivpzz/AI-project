package com.yourname.aidiary.domain.repository

import com.yourname.aidiary.domain.model.SourceAsset
import kotlinx.coroutines.flow.Flow

interface AssetRepository {
    fun observeAssetsForDiary(diaryId: String): Flow<List<SourceAsset>>

    suspend fun getAssetsForDiary(diaryId: String): List<SourceAsset>

    suspend fun upsertAssets(assets: List<SourceAsset>)

    suspend fun updateOcrText(assetId: String, ocrText: String?)

    suspend fun updateCaption(assetId: String, caption: String?)

    suspend fun findByHash(hash: String): SourceAsset?

    suspend fun deleteAssetsForDiary(diaryId: String)

    suspend fun clearLocalCache()
}
