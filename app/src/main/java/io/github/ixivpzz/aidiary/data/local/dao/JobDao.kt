package io.github.ixivpzz.aidiary.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.ixivpzz.aidiary.data.local.entity.JobEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface JobDao {
    @Query("SELECT * FROM job ORDER BY created_at DESC")
    fun observeAll(): Flow<List<JobEntity>>

    @Query("SELECT * FROM job WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): JobEntity?

    @Upsert
    suspend fun upsert(job: JobEntity)

    @Query(
        "UPDATE job SET status = :status, attempts = :attempts, last_error = :lastError " +
            "WHERE id = :id"
    )
    suspend fun updateStatus(id: String, status: String, attempts: Int, lastError: String?)

    @Query("DELETE FROM job")
    suspend fun deleteAll()
}
