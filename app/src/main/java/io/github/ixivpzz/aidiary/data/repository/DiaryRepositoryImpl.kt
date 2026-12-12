package io.github.ixivpzz.aidiary.data.repository

import android.content.Context
import androidx.room.withTransaction
import io.github.ixivpzz.aidiary.data.local.AppDatabase
import io.github.ixivpzz.aidiary.data.local.converter.toDomain
import io.github.ixivpzz.aidiary.data.local.converter.toEntity
import io.github.ixivpzz.aidiary.data.local.dao.DiaryDao
import io.github.ixivpzz.aidiary.data.local.dao.SourceAssetDao
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class DiaryRepositoryImpl(
    private val database: AppDatabase,
    private val cacheDir: File,
    private val diaryDao: DiaryDao = database.diaryDao(),
    private val sourceAssetDao: SourceAssetDao = database.sourceAssetDao(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : DiaryRepository {
    constructor(
        context: Context,
        database: AppDatabase
    ) : this(
        database = database,
        cacheDir = context.applicationContext.cacheDir
    )

    override fun observeTimeline(): Flow<List<DiaryWithAssets>> = diaryDao.observeTimeline().map { entries ->
        entries.map { it.toDomain() }
    }

    override fun observeDiary(id: String): Flow<DiaryWithAssets?> = diaryDao.observeById(id).map { it?.toDomain() }

    override fun observeDiariesByDate(localDate: String): Flow<List<DiaryWithAssets>> =
        diaryDao.observeByDate(localDate).map { entries -> entries.map { it.toDomain() } }

    override fun observeVersionGroup(diaryId: String, sourceDiaryId: String?): Flow<List<DiaryWithAssets>> =
        diaryDao.observeVersionGroup(sourceDiaryId ?: diaryId).map { entries -> entries.map { it.toDomain() } }

    override suspend fun getDiary(id: String): DiaryWithAssets? = diaryDao.getById(id)?.toDomain()

    override suspend fun getDiaryByDate(localDate: String): DiaryWithAssets? = diaryDao.getByDate(localDate)?.toDomain()

    override suspend fun getRecentDiaries(sinceLocalDate: String): List<DiaryWithAssets> =
        diaryDao.getRecent(sinceLocalDate).map { it.toDomain() }

    override suspend fun getAllDiaries(): List<DiaryWithAssets> = diaryDao.getAllActive().map { it.toDomain() }

    override suspend fun upsertDiary(entry: DiaryEntry) {
        diaryDao.upsert(entry.toEntity())
    }

    override suspend fun saveDiaryWithAssets(entry: DiaryEntry, assets: List<SourceAsset>) {
        database.withTransaction {
            diaryDao.upsert(entry.toEntity())
            sourceAssetDao.deleteByDiaryId(entry.id)
            if (assets.isNotEmpty()) {
                val normalizedAssets = assets.map { asset ->
                    asset.copy(diaryId = entry.id).toEntity()
                }
                sourceAssetDao.upsertAll(normalizedAssets)
            }
        }
    }

    override suspend fun deleteDiary(id: String) {
        diaryDao.deleteById(id)
        withContext(ioDispatcher) {
            LocalCacheCleaner.clearDiaryCache(cacheDir = cacheDir, diaryId = id)
        }
    }

    override suspend fun deleteAllDiaries() {
        database.withTransaction {
            sourceAssetDao.deleteAll()
            diaryDao.deleteAll()
        }
        withContext(ioDispatcher) {
            LocalCacheCleaner.clearAllCache(cacheDir = cacheDir)
        }
    }
}
