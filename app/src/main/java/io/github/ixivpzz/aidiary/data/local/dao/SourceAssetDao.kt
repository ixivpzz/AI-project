package io.github.ixivpzz.aidiary.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.ixivpzz.aidiary.data.local.entity.SourceAssetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceAssetDao {
    @Query("SELECT * FROM source_asset WHERE diary_id = :diaryId ORDER BY taken_at ASC, id ASC")
    fun observeByDiaryId(diaryId: String): Flow<List<SourceAssetEntity>>

    @Query("SELECT * FROM source_asset WHERE diary_id = :diaryId ORDER BY taken_at ASC, id ASC")
    suspend fun getByDiaryId(diaryId: String): List<SourceAssetEntity>

    @Upsert
    suspend fun upsertAll(assets: List<SourceAssetEntity>)

    @Query("UPDATE source_asset SET ocr_text = :ocrText WHERE id = :assetId")
    suspend fun updateOcrText(assetId: String, ocrText: String?)

    @Query("UPDATE source_asset SET caption = :caption WHERE id = :assetId")
    suspend fun updateCaption(assetId: String, caption: String?)

    @Query("SELECT * FROM source_asset WHERE hash = :hash LIMIT 1")
    suspend fun findByHash(hash: String): SourceAssetEntity?

    @Query("DELETE FROM source_asset WHERE diary_id = :diaryId")
    suspend fun deleteByDiaryId(diaryId: String)

    @Query("DELETE FROM source_asset")
    suspend fun deleteAll()
}
