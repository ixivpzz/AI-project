package com.yourname.aidiary.domain.repository

import com.yourname.aidiary.domain.model.BackgroundJob
import com.yourname.aidiary.domain.model.JobStatus
import kotlinx.coroutines.flow.Flow

interface JobRepository {
    fun observeJobs(): Flow<List<BackgroundJob>>

    suspend fun enqueueJob(job: BackgroundJob)

    suspend fun updateJobStatus(id: String, status: JobStatus, attempts: Int, lastError: String?)

    suspend fun getJob(id: String): BackgroundJob?
}
