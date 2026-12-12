package io.github.ixivpzz.aidiary.data.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.domain.model.BackgroundJob
import io.github.ixivpzz.aidiary.domain.model.JobStatus
import io.github.ixivpzz.aidiary.domain.model.JobType
import io.github.ixivpzz.aidiary.domain.repository.BackgroundWorkScheduler
import io.github.ixivpzz.aidiary.domain.repository.JobRepository
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Schedules one-time background WorkManager jobs for photo OCR enrichment and records
 * tracking entries in [JobRepository]. Never used for periodic or exact-time reminders.
 */
class WorkManagerScheduler(
    private val context: Context,
    private val jobRepository: JobRepository,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : BackgroundWorkScheduler {
    override fun schedulePhotoScanAndOcr(diaryId: String, assetUris: List<String>): String {
        val trimmedDiaryId = diaryId.trim()
        if (trimmedDiaryId.isEmpty() || assetUris.isEmpty()) {
            return ""
        }
        val jobId = idGenerator()
        val request = OneTimeWorkRequestBuilder<ScanAndOcrWorker>()
            .setInputData(
                ScanAndOcrWorker.buildInputData(
                    jobId = jobId,
                    diaryId = trimmedDiaryId,
                    assetUris = assetUris
                )
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                DEFAULT_BACKOFF_SECONDS,
                TimeUnit.SECONDS
            )
            .addTag(WORK_TAG_OCR)
            .addTag(jobTag(jobId))
            .build()

        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (jobRepository.getJob(jobId) == null) {
                jobRepository.enqueueJob(
                    BackgroundJob(
                        id = jobId,
                        type = JobType.OCR,
                        status = JobStatus.PENDING,
                        payload = "diaryId=$trimmedDiaryId,count=${assetUris.size}",
                        attempts = 0,
                        lastError = null,
                        createdAt = clockMillis()
                    )
                )
            }
        }

        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueWorkName(trimmedDiaryId),
            ExistingWorkPolicy.REPLACE,
            request
        )
        SafeLog.d(TAG, "Enqueued one-time OCR job for ${assetUris.size} asset(s)")
        return jobId
    }

    override fun cancelJob(jobId: String) {
        val trimmedJobId = jobId.trim()
        if (trimmedJobId.isEmpty()) return
        WorkManager.getInstance(context).cancelAllWorkByTag(jobTag(trimmedJobId))
        coroutineScope.launch {
            val existing = jobRepository.getJob(trimmedJobId) ?: return@launch
            if (existing.status == JobStatus.PENDING || existing.status == JobStatus.RUNNING) {
                jobRepository.updateJobStatus(
                    id = trimmedJobId,
                    status = JobStatus.FAILED,
                    attempts = existing.attempts,
                    lastError = "cancelled"
                )
            }
        }
    }

    companion object {
        private const val TAG = "WorkManagerScheduler"
        const val WORK_TAG_OCR = "aidiary_ocr_work"
        private const val DEFAULT_BACKOFF_SECONDS = 30L

        fun uniqueWorkName(diaryId: String): String = "ocr_$diaryId"

        fun jobTag(jobId: String): String = "job_$jobId"
    }
}
