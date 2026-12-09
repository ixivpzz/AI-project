package com.yourname.aidiary.data.repository

import com.yourname.aidiary.core.log.SafeLog
import com.yourname.aidiary.data.local.AppDatabase
import com.yourname.aidiary.data.local.converter.toDomain
import com.yourname.aidiary.data.local.converter.toEntity
import com.yourname.aidiary.data.local.dao.JobDao
import com.yourname.aidiary.domain.model.BackgroundJob
import com.yourname.aidiary.domain.model.JobStatus
import com.yourname.aidiary.domain.repository.JobRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class JobRepositoryImpl(private val jobDao: JobDao) : JobRepository {
    constructor(database: AppDatabase) : this(jobDao = database.jobDao())

    override fun observeJobs(): Flow<List<BackgroundJob>> = jobDao.observeAll().map { jobs ->
        jobs.map { it.toDomain() }
    }

    override suspend fun enqueueJob(job: BackgroundJob) {
        val sanitizedJob = job.copy(
            lastError = job.lastError?.let(SafeLog::redact)
        )
        jobDao.upsert(sanitizedJob.toEntity())
    }

    override suspend fun updateJobStatus(id: String, status: JobStatus, attempts: Int, lastError: String?) {
        jobDao.updateStatus(
            id = id,
            status = status.wireValue,
            attempts = attempts,
            lastError = lastError?.let(SafeLog::redact)
        )
    }

    override suspend fun getJob(id: String): BackgroundJob? = jobDao.getById(id)?.toDomain()
}
