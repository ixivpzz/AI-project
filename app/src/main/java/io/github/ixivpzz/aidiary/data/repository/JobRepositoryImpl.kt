package io.github.ixivpzz.aidiary.data.repository

import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.data.local.AppDatabase
import io.github.ixivpzz.aidiary.data.local.converter.toDomain
import io.github.ixivpzz.aidiary.data.local.converter.toEntity
import io.github.ixivpzz.aidiary.data.local.dao.JobDao
import io.github.ixivpzz.aidiary.domain.model.BackgroundJob
import io.github.ixivpzz.aidiary.domain.model.JobStatus
import io.github.ixivpzz.aidiary.domain.repository.JobRepository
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
