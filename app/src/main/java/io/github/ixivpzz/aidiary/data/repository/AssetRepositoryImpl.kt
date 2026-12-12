package io.github.ixivpzz.aidiary.data.repository

import android.content.Context
import io.github.ixivpzz.aidiary.data.local.AppDatabase
import io.github.ixivpzz.aidiary.data.local.converter.toDomain
import io.github.ixivpzz.aidiary.data.local.converter.toEntity
import io.github.ixivpzz.aidiary.data.local.dao.SourceAssetDao
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class AssetRepositoryImpl(
    private val sourceAssetDao: SourceAssetDao,
    private val cacheDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AssetRepository {
    constructor(
        context: Context,
        database: AppDatabase
    ) : this(
        sourceAssetDao = database.sourceAssetDao(),
        cacheDir = context.applicationContext.cacheDir
    )

    override fun observeAssetsForDiary(diaryId: String): Flow<List<SourceAsset>> =
        sourceAssetDao.observeByDiaryId(diaryId).map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun getAssetsForDiary(diaryId: String): List<SourceAsset> =
        sourceAssetDao.getByDiaryId(diaryId).map { it.toDomain() }

    override suspend fun upsertAssets(assets: List<SourceAsset>) {
        if (assets.isNotEmpty()) {
            sourceAssetDao.upsertAll(assets.map { it.toEntity() })
        }
    }

    override suspend fun updateOcrText(assetId: String, ocrText: String?) {
        sourceAssetDao.updateOcrText(assetId = assetId, ocrText = ocrText)
    }

    override suspend fun updateCaption(assetId: String, caption: String?) {
        sourceAssetDao.updateCaption(assetId = assetId, caption = caption)
    }

    override suspend fun findByHash(hash: String): SourceAsset? = if (hash.isBlank()) {
        null
    } else {
        sourceAssetDao.findByHash(hash)?.toDomain()
    }

    override suspend fun deleteAssetsForDiary(diaryId: String) {
        sourceAssetDao.deleteByDiaryId(diaryId)
        withContext(ioDispatcher) {
            LocalCacheCleaner.clearDiaryCache(cacheDir = cacheDir, diaryId = diaryId)
        }
    }

    override suspend fun clearLocalCache() {
        withContext(ioDispatcher) {
            LocalCacheCleaner.clearAllCache(cacheDir = cacheDir)
        }
    }
}
