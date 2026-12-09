package com.yourname.aidiary.domain.repository

import com.yourname.aidiary.domain.model.DiaryEntry
import com.yourname.aidiary.domain.model.DiaryWithAssets
import com.yourname.aidiary.domain.model.SourceAsset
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
