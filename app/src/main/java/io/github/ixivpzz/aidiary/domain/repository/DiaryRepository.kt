package io.github.ixivpzz.aidiary.domain.repository

import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import kotlinx.coroutines.flow.Flow

interface DiaryRepository {
    fun observeTimeline(): Flow<List<DiaryWithAssets>>

    fun observeDiary(id: String): Flow<DiaryWithAssets?>

    suspend fun getDiary(id: String): DiaryWithAssets?

    suspend fun getDiaryByDate(localDate: String): DiaryWithAssets?

    suspend fun upsertDiary(entry: DiaryEntry)

    suspend fun saveDiaryWithAssets(entry: DiaryEntry, assets: List<SourceAsset>)

    suspend fun deleteDiary(id: String)

    suspend fun deleteAllDiaries()
}
