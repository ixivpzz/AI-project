package io.github.ixivpzz.aidiary.domain.repository

import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface DiaryRepository {
    fun observeTimeline(): Flow<List<DiaryWithAssets>>

    fun observeDiary(id: String): Flow<DiaryWithAssets?>

    fun observeDiariesByDate(localDate: String): Flow<List<DiaryWithAssets>> =
        observeTimeline().map { items -> items.filter { it.entry.localDate == localDate } }

    fun observeVersionGroup(diaryId: String, sourceDiaryId: String?): Flow<List<DiaryWithAssets>> {
        val rootId = sourceDiaryId ?: diaryId
        return observeTimeline().map { items ->
            items.filter { it.entry.id == rootId || it.entry.sourceDiaryId == rootId }
        }
    }

    suspend fun getDiary(id: String): DiaryWithAssets?

    suspend fun getDiaryByDate(localDate: String): DiaryWithAssets?

    suspend fun getRecentDiaries(sinceLocalDate: String): List<DiaryWithAssets> = emptyList()

    suspend fun getAllDiaries(): List<DiaryWithAssets> = emptyList()

    suspend fun upsertDiary(entry: DiaryEntry)

    suspend fun saveDiaryWithAssets(entry: DiaryEntry, assets: List<SourceAsset>)

    suspend fun deleteDiary(id: String)

    suspend fun deleteAllDiaries()
}
