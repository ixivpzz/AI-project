package io.github.ixivpzz.aidiary.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.ixivpzz.aidiary.data.local.entity.ApiConfigEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ApiConfigDao {
    @Query("SELECT * FROM api_config ORDER BY created_at DESC LIMIT 1")
    fun observeLatest(): Flow<ApiConfigEntity?>

    @Query("SELECT * FROM api_config ORDER BY created_at DESC LIMIT 1")
    suspend fun getLatest(): ApiConfigEntity?

    @Upsert
    suspend fun upsert(config: ApiConfigEntity)

    @Query("DELETE FROM api_config")
    suspend fun deleteAll()
}
