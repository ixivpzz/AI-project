package io.github.ixivpzz.aidiary.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.ixivpzz.aidiary.data.local.entity.ObserverEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ObserverDao {
    @Query("SELECT * FROM observer WHERE deleted_at IS NULL ORDER BY is_preset DESC, created_at ASC")
    fun observeAll(): Flow<List<ObserverEntity>>

    @Query("SELECT * FROM observer WHERE id = :id AND deleted_at IS NULL LIMIT 1")
    fun observeById(id: String): Flow<ObserverEntity?>

    @Query("SELECT * FROM observer WHERE deleted_at IS NULL ORDER BY is_preset DESC, created_at ASC")
    suspend fun getAll(): List<ObserverEntity>

    @Query("SELECT * FROM observer WHERE id = :id AND deleted_at IS NULL LIMIT 1")
    suspend fun getById(id: String): ObserverEntity?

    @Upsert
    suspend fun upsert(entity: ObserverEntity)

    @Upsert
    suspend fun upsertAll(entities: List<ObserverEntity>)

    @Query("UPDATE observer SET teasing_disabled = :disabled WHERE id = :id")
    suspend fun updateTeasingDisabled(id: String, disabled: Int)

    @Query("UPDATE observer SET deleted_at = :deletedAt WHERE id = :id AND is_preset = 0")
    suspend fun softDeleteCustom(id: String, deletedAt: Long)

    @Query("DELETE FROM observer")
    suspend fun deleteAll()
}
