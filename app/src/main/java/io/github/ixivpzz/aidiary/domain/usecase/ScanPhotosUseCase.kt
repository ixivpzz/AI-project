package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.ScannedPhoto
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.BackgroundWorkScheduler
import io.github.ixivpzz.aidiary.domain.repository.PhotoMetadataReader
import io.github.ixivpzz.aidiary.domain.repository.RawPhotoMetadata
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Result of scanning selected photos and grouping them by local date.
 *
 * @property groupedByDate Photos grouped by `localDate` (`yyyy-MM-dd`) in descending date order;
 *   photos within each date are ordered by `takenAt ASC` (with unknown timestamps last).
 * @property totalSelected Number of non-blank URIs provided by the caller.
 * @property deduplicatedCount Number of duplicate items skipped (matching URI or SHA-256 hash).
 */
data class ScanPhotosResult(
    val groupedByDate: Map<String, List<ScannedPhoto>>,
    val totalSelected: Int,
    val deduplicatedCount: Int
) {
    val uniqueCount: Int
        get() = groupedByDate.values.sumOf { it.size }
}

/**
 * Pure-Kotlin use case for scanning selected photo URIs, deduplicating by URI/SHA-256,
 * grouping by local date, and attaching photos to a diary entry with optional async OCR.
 */
class ScanPhotosUseCase(
    private val photoMetadataReader: PhotoMetadataReader,
    private val assetRepository: AssetRepository,
    private val backgroundWorkScheduler: BackgroundWorkScheduler? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault
) {
    suspend fun scanAndGroupByDate(uris: List<String>, existingHashes: Set<String> = emptySet()): ScanPhotosResult {
        val normalizedUris = uris.map { it.trim() }.filter { it.isNotEmpty() }
        val totalSelected = normalizedUris.size
        if (totalSelected == 0) {
            return ScanPhotosResult(
                groupedByDate = emptyMap(),
                totalSelected = 0,
                deduplicatedCount = 0
            )
        }

        val uniqueUris = LinkedHashSet<String>()
        var duplicateCount = 0
        for (uri in normalizedUris) {
            if (!uniqueUris.add(uri)) {
                duplicateCount++
            }
        }

        val metadataList = photoMetadataReader.readMetadataBatch(uniqueUris.toList())
        val seenHashes = existingHashes.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toHashSet()
        val zoneId = zoneIdProvider()
        val scannedPhotos = mutableListOf<ScannedPhoto>()

        for (raw in metadataList) {
            val normalizedHash = raw.hash?.trim()?.takeIf { it.isNotEmpty() }
            if (normalizedHash != null && !seenHashes.add(normalizedHash)) {
                duplicateCount++
            } else {
                scannedPhotos += raw.toScannedPhoto(normalizedHash, zoneId)
            }
        }

        return ScanPhotosResult(
            groupedByDate = groupAndSortByDate(scannedPhotos),
            totalSelected = totalSelected,
            deduplicatedCount = duplicateCount
        )
    }

    /**
     * Persists [photos] as [SourceAsset] rows under [diaryId], skipping duplicates that
     * already share the same URI or SHA-256 hash in the same diary, and optionally triggers
     * asynchronous on-device OCR. Returns the newly inserted assets.
     */
    suspend fun attachPhotosToDiary(
        diaryId: String,
        photos: List<ScannedPhoto>,
        triggerBackgroundOcr: Boolean = true
    ): List<SourceAsset> {
        val trimmedDiaryId = diaryId.trim()
        require(trimmedDiaryId.isNotEmpty()) { "diaryId must not be blank" }
        val assetsToInsert = if (photos.isEmpty()) {
            emptyList()
        } else {
            collectNewAssets(trimmedDiaryId, photos)
        }
        if (assetsToInsert.isNotEmpty()) {
            assetRepository.upsertAssets(assetsToInsert)
            if (triggerBackgroundOcr) {
                triggerOcrSafely(trimmedDiaryId, assetsToInsert)
            }
        }
        return assetsToInsert
    }

    private suspend fun collectNewAssets(diaryId: String, photos: List<ScannedPhoto>): List<SourceAsset> {
        val existingForDiary = assetRepository.getAssetsForDiary(diaryId)
        val seenUris = existingForDiary.map { it.uri }.toHashSet()
        val seenHashes = existingForDiary
            .mapNotNull { it.hash?.trim()?.takeIf(String::isNotEmpty) }
            .toHashSet()
        val assetsToInsert = mutableListOf<SourceAsset>()
        for (photo in photos) {
            if (shouldInsertPhoto(diaryId, photo, seenUris, seenHashes)) {
                assetsToInsert += photo.toSourceAsset(diaryId)
            }
        }
        return assetsToInsert
    }

    private suspend fun shouldInsertPhoto(
        diaryId: String,
        photo: ScannedPhoto,
        seenUris: MutableSet<String>,
        seenHashes: MutableSet<String>
    ): Boolean {
        val normalizedUri = photo.uri.trim()
        if (normalizedUri.isEmpty() || normalizedUri in seenUris) {
            return false
        }
        val normalizedHash = photo.hash?.trim()?.takeIf { it.isNotEmpty() }
        val hashConflict = normalizedHash != null && isHashConflicting(diaryId, normalizedHash, seenHashes)
        if (!hashConflict) {
            seenUris += normalizedUri
            if (normalizedHash != null) {
                seenHashes += normalizedHash
            }
        }
        return !hashConflict
    }

    private suspend fun isHashConflicting(
        diaryId: String,
        normalizedHash: String,
        seenHashes: MutableSet<String>
    ): Boolean {
        if (normalizedHash in seenHashes) {
            return true
        }
        val existingByHash = assetRepository.findByHash(normalizedHash)
        val isConflict = existingByHash != null && existingByHash.diaryId == diaryId
        if (isConflict) {
            seenHashes += normalizedHash
        }
        return isConflict
    }

    @Suppress("TooGenericExceptionCaught")
    private fun triggerOcrSafely(diaryId: String, insertedAssets: List<SourceAsset>) {
        val scheduler = backgroundWorkScheduler ?: return
        val urisPendingOcr = insertedAssets
            .filter { it.ocrText.isNullOrBlank() }
            .map { it.uri }
        if (urisPendingOcr.isEmpty()) return
        try {
            scheduler.schedulePhotoScanAndOcr(
                diaryId = diaryId,
                assetUris = urisPendingOcr
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Graceful degradation: background OCR scheduling failure must never break photo attachment.
        }
    }

    private fun RawPhotoMetadata.toScannedPhoto(normalizedHash: String?, zoneId: ZoneId): ScannedPhoto {
        val resolvedDate = localDate.trim().takeIf { it.isNotEmpty() }
            ?: DateUtils.epochMillisToLocalDate(takenAt ?: clockMillis(), zoneId)
        return ScannedPhoto(
            id = idGenerator(),
            uri = uri,
            kind = kind,
            takenAt = takenAt,
            localDate = resolvedDate,
            lat = lat,
            lng = lng,
            ocrText = null,
            hash = normalizedHash
        )
    }

    private fun ScannedPhoto.toSourceAsset(diaryId: String): SourceAsset = SourceAsset(
        id = id.trim().ifEmpty { idGenerator() },
        diaryId = diaryId,
        kind = kind,
        uri = uri.trim(),
        takenAt = takenAt,
        lat = lat,
        lng = lng,
        ocrText = ocrText,
        caption = null,
        importance = 0,
        hash = hash?.trim()?.takeIf { it.isNotEmpty() }
    )

    private fun groupAndSortByDate(photos: List<ScannedPhoto>): Map<String, List<ScannedPhoto>> {
        val grouped = photos.groupBy { it.localDate }
        val sortedDates = grouped.keys.sortedDescending()
        val itemComparator = compareBy<ScannedPhoto, Long?>(nullsLast()) { it.takenAt }.thenBy { it.uri }
        val orderedMap = LinkedHashMap<String, List<ScannedPhoto>>(sortedDates.size)
        for (date in sortedDates) {
            orderedMap[date] = grouped.getValue(date).sortedWith(itemComparator)
        }
        return orderedMap
    }
}
