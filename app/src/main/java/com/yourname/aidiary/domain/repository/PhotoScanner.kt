package com.yourname.aidiary.domain.repository

import com.yourname.aidiary.domain.model.AssetKind

data class RawPhotoMetadata(
    val uri: String,
    val kind: AssetKind,
    val takenAt: Long?,
    val localDate: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val hash: String? = null
)

interface PhotoMetadataReader {
    suspend fun readMetadata(uri: String): RawPhotoMetadata

    suspend fun readMetadataBatch(uris: List<String>): List<RawPhotoMetadata>
}

interface PhotoOcrReader {
    suspend fun extractText(uri: String): String?
}

interface BackgroundWorkScheduler {
    fun schedulePhotoScanAndOcr(diaryId: String, assetUris: List<String>): String

    fun cancelJob(jobId: String)
}
