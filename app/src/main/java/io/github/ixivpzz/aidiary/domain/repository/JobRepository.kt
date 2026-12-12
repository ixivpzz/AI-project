package io.github.ixivpzz.aidiary.domain.repository

import io.github.ixivpzz.aidiary.domain.model.BackgroundJob
import io.github.ixivpzz.aidiary.domain.model.JobStatus
import kotlinx.coroutines.flow.Flow

interface JobRepository {
    fun observeJobs(): Flow<List<BackgroundJob>>

    suspend fun enqueueJob(job: BackgroundJob)

    suspend fun updateJobStatus(id: String, status: JobStatus, attempts: Int, lastError: String?)

    suspend fun getJob(id: String): BackgroundJob?
}
