package io.github.ixivpzz.aidiary.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.ixivpzz.aidiary.data.local.entity.DiaryEntryEntity
import io.github.ixivpzz.aidiary.data.local.entity.DiaryWithAssetsRelation
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {
    @Transaction
    @Query(
        "SELECT * FROM diary_entry WHERE deleted_at IS NULL " +
            "ORDER BY local_date DESC, created_at DESC"
    )
    fun observeTimeline(): Flow<List<DiaryWithAssetsRelation>>

    @Transaction
    @Query("SELECT * FROM diary_entry WHERE id = :id AND deleted_at IS NULL LIMIT 1")
    fun observeById(id: String): Flow<DiaryWithAssetsRelation?>

    @Transaction
    @Query("SELECT * FROM diary_entry WHERE id = :id AND deleted_at IS NULL LIMIT 1")
    suspend fun getById(id: String): DiaryWithAssetsRelation?

    @Transaction
    @Query(
        "SELECT * FROM diary_entry WHERE local_date = :localDate AND deleted_at IS NULL " +
            "ORDER BY created_at DESC LIMIT 1"
    )
    suspend fun getByDate(localDate: String): DiaryWithAssetsRelation?

    @Transaction
    @Query(
        "SELECT * FROM diary_entry WHERE local_date = :localDate AND deleted_at IS NULL " +
            "ORDER BY created_at DESC"
    )
    fun observeByDate(localDate: String): Flow<List<DiaryWithAssetsRelation>>

    @Transaction
    @Query(
        "SELECT * FROM diary_entry WHERE deleted_at IS NULL AND (id = :rootId OR source_diary_id = :rootId) " +
            "ORDER BY created_at ASC"
    )
    fun observeVersionGroup(rootId: String): Flow<List<DiaryWithAssetsRelation>>

    @Transaction
    @Query(
        "SELECT * FROM diary_entry WHERE deleted_at IS NULL AND local_date >= :sinceLocalDate " +
            "ORDER BY local_date DESC, created_at DESC"
    )
    suspend fun getRecent(sinceLocalDate: String): List<DiaryWithAssetsRelation>

    @Transaction
    @Query(
        "SELECT * FROM diary_entry WHERE deleted_at IS NULL " +
            "ORDER BY local_date DESC, created_at DESC"
    )
    suspend fun getAllActive(): List<DiaryWithAssetsRelation>

    @Upsert
    suspend fun upsert(entry: DiaryEntryEntity)

    @Query("UPDATE diary_entry SET observer_id = NULL WHERE observer_id = :observerId")
    suspend fun clearObserverReference(observerId: String)

    @Query("DELETE FROM diary_entry WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM diary_entry")
    suspend fun deleteAll()
}
