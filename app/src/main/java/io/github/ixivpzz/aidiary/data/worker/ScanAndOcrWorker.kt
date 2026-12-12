package io.github.ixivpzz.aidiary.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.domain.model.BackgroundJob
import io.github.ixivpzz.aidiary.domain.model.JobStatus
import io.github.ixivpzz.aidiary.domain.model.JobType
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.JobRepository
import io.github.ixivpzz.aidiary.domain.repository.PhotoOcrReader
import kotlinx.coroutines.CancellationException

/**
 * Provides repository and OCR dependencies to WorkManager workers via Application context
 * without requiring Hilt or reflection-based DI.
 */
interface WorkerDependenciesProvider {
    val assetRepository: AssetRepository
    val jobRepository: JobRepository
    val photoOcrReader: PhotoOcrReader
}

/**
 * Background CoroutineWorker strictly scoped to on-device photo OCR enrichment.
 */
class ScanAndOcrWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val diaryId = inputData.getString(KEY_DIARY_ID)?.trim().orEmpty()
        val jobId = inputData.getString(KEY_JOB_ID)?.trim()?.takeIf { it.isNotEmpty() } ?: id.toString()
        val deps = applicationContext as? WorkerDependenciesProvider
        if (diaryId.isEmpty() || deps == null) {
            SafeLog.w(TAG, "ScanAndOcrWorker missing diaryId or WorkerDependenciesProvider")
            return Result.failure()
        }

        val attempts = runAttemptCount + 1
        markJobRunning(deps.jobRepository, jobId, diaryId, attempts)
        return executeOcrPass(deps, jobId, diaryId, attempts)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun executeOcrPass(
        deps: WorkerDependenciesProvider,
        jobId: String,
        diaryId: String,
        attempts: Int
    ): Result = try {
        val requestedUris = inputData.getStringArray(KEY_ASSET_URIS)?.toSet().orEmpty()
        val targets = selectAssetsForOcr(
            assets = deps.assetRepository.getAssetsForDiary(diaryId),
            requestedUris = requestedUris
        )
        for (asset in targets) {
            val extracted = deps.photoOcrReader.extractText(asset.uri)
            if (!extracted.isNullOrBlank()) {
                deps.assetRepository.updateOcrText(asset.id, extracted)
            }
        }
        deps.jobRepository.updateJobStatus(
            id = jobId,
            status = JobStatus.DONE,
            attempts = attempts,
            lastError = null
        )
        Result.success()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (unexpected: Exception) {
        val safeReason = SafeLog.redact(unexpected::class.java.simpleName.ifBlank { "OcrWorkerError" })
        SafeLog.e(TAG, "ScanAndOcrWorker failed", unexpected)
        deps.jobRepository.updateJobStatus(
            id = jobId,
            status = JobStatus.FAILED,
            attempts = attempts,
            lastError = safeReason
        )
        if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
    }

    private fun selectAssetsForOcr(assets: List<SourceAsset>, requestedUris: Set<String>): List<SourceAsset> =
        assets.filter { asset ->
            asset.ocrText.isNullOrBlank() && (requestedUris.isEmpty() || asset.uri in requestedUris)
        }

    private suspend fun markJobRunning(jobRepository: JobRepository, jobId: String, diaryId: String, attempts: Int) {
        val existing = jobRepository.getJob(jobId)
        if (existing == null) {
            jobRepository.enqueueJob(
                BackgroundJob(
                    id = jobId,
                    type = JobType.OCR,
                    status = JobStatus.RUNNING,
                    payload = "diaryId=$diaryId",
                    attempts = attempts,
                    lastError = null,
                    createdAt = System.currentTimeMillis()
                )
            )
        } else {
            jobRepository.updateJobStatus(
                id = jobId,
                status = JobStatus.RUNNING,
                attempts = attempts,
                lastError = null
            )
        }
    }

    companion object {
        private const val TAG = "ScanAndOcrWorker"
        const val KEY_JOB_ID = "job_id"
        const val KEY_DIARY_ID = "diary_id"
        const val KEY_ASSET_URIS = "asset_uris"
        const val MAX_INPUT_URIS = 50
        private const val MAX_RETRY_ATTEMPTS = 2

        fun buildInputData(jobId: String, diaryId: String, assetUris: List<String>): Data {
            val builder = Data.Builder()
                .putString(KEY_JOB_ID, jobId)
                .putString(KEY_DIARY_ID, diaryId)
            if (assetUris.size <= MAX_INPUT_URIS) {
                builder.putStringArray(KEY_ASSET_URIS, assetUris.toTypedArray())
            }
            return builder.build()
        }
    }
}
