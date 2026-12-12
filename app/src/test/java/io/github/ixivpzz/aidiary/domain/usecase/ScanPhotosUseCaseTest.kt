package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.ScannedPhoto
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.BackgroundWorkScheduler
import io.github.ixivpzz.aidiary.domain.repository.PhotoMetadataReader
import io.github.ixivpzz.aidiary.domain.repository.RawPhotoMetadata
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPhotosUseCaseTest {
    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val fixedNowMillis = Instant.parse("2026-12-06T08:00:00Z").toEpochMilli()

    @Test
    fun `scanAndGroupByDate sorts 10 photos by date descending and takenAt ascending`() = runTest {
        val metadataByUri = mapOf(
            "content://p/1" to meta("content://p/1", "2026-12-04", utcMillis(DATE_04, HOUR_18), "h1"),
            "content://p/2" to meta("content://p/2", "2026-12-06", utcMillis(DATE_06, HOUR_14), "h2"),
            "content://p/3" to meta("content://p/3", "2026-12-05", utcMillis(DATE_05, HOUR_12), "h3"),
            "content://p/4" to meta("content://p/4", "2026-12-06", utcMillis(DATE_06, HOUR_09), "h4"),
            "content://p/5" to meta("content://p/5", "2026-12-04", utcMillis(DATE_04, HOUR_08), "h5"),
            "content://p/6" to meta("content://p/6", "2026-12-05", utcMillis(DATE_05, HOUR_09), "h6"),
            "content://p/7" to meta("content://p/7", "2026-12-06", null, "h7"),
            "content://p/8" to meta("content://p/8", "2026-12-05", utcMillis(DATE_05, HOUR_20), "h8"),
            "content://p/9" to meta("content://p/9", "2026-12-04", utcMillis(DATE_04, HOUR_11), "h9"),
            "content://p/10" to meta("content://p/10", "2026-12-06", utcMillis(DATE_06, HOUR_11), "h10")
        )
        val useCase = createUseCase(metadataByUri = metadataByUri)

        val result = useCase.scanAndGroupByDate(metadataByUri.keys.toList())

        assertEquals(TEN_PHOTOS, result.totalSelected)
        assertEquals(0, result.deduplicatedCount)
        assertEquals(TEN_PHOTOS, result.uniqueCount)
        assertEquals(listOf("2026-12-06", "2026-12-05", "2026-12-04"), result.groupedByDate.keys.toList())

        assertEquals(
            listOf("content://p/4", "content://p/10", "content://p/2", "content://p/7"),
            result.groupedByDate.getValue("2026-12-06").map { it.uri }
        )
        assertEquals(
            listOf("content://p/6", "content://p/3", "content://p/8"),
            result.groupedByDate.getValue("2026-12-05").map { it.uri }
        )
        assertEquals(
            listOf("content://p/5", "content://p/9", "content://p/1"),
            result.groupedByDate.getValue("2026-12-04").map { it.uri }
        )
    }

    @Test
    fun `scanAndGroupByDate deduplicates matching uris and sha256 hashes`() = runTest {
        val metadataByUri = mapOf(
            "content://p/a" to meta("content://p/a", "2026-12-06", utcMillis(DATE_06, HOUR_09), "hash-dup"),
            "content://p/b" to meta("content://p/b", "2026-12-06", utcMillis(DATE_06, HOUR_11), "hash-dup"),
            "content://p/c" to meta("content://p/c", "2026-12-06", utcMillis(DATE_06, HOUR_12), "hash-existing"),
            "content://p/d" to meta("content://p/d", "2026-12-06", utcMillis(DATE_06, HOUR_14), null),
            "content://p/e" to meta("content://p/e", "2026-12-06", utcMillis(DATE_06, HOUR_15), null)
        )
        val useCase = createUseCase(metadataByUri = metadataByUri)

        val result = useCase.scanAndGroupByDate(
            uris = listOf(
                "content://p/a",
                "content://p/a",
                "content://p/b",
                "content://p/c",
                "content://p/d",
                "content://p/e"
            ),
            existingHashes = setOf("hash-existing")
        )

        assertEquals(SIX_SELECTED, result.totalSelected)
        assertEquals(THREE_DEDUPLICATED, result.deduplicatedCount)
        assertEquals(
            listOf("content://p/a", "content://p/d", "content://p/e"),
            result.groupedByDate.getValue("2026-12-06").map { it.uri }
        )
    }

    @Test
    fun `scanAndGroupByDate places photos without EXIF timestamp into today localDate`() = runTest {
        val metadataByUri = mapOf(
            "content://p/no-exif" to RawPhotoMetadata(
                uri = "content://p/no-exif",
                kind = AssetKind.SCREENSHOT,
                takenAt = null,
                localDate = "",
                hash = "hash-no-exif"
            )
        )
        val useCase = createUseCase(metadataByUri = metadataByUri)

        val result = useCase.scanAndGroupByDate(listOf("content://p/no-exif"))

        val items = result.groupedByDate["2026-12-06"]
        assertEquals(1, items?.size)
        assertNull(items?.first()?.takenAt)
        assertEquals(AssetKind.SCREENSHOT, items?.first()?.kind)
    }

    @Test
    fun `attachPhotosToDiary persists unique assets and schedules background OCR`() = runTest {
        val assetRepo = InMemoryAssetRepository()
        val scheduler = RecordingWorkScheduler()
        assetRepo.upsertAssets(
            listOf(
                SourceAsset(
                    id = "existing-same-diary",
                    diaryId = "diary-1",
                    kind = AssetKind.PHOTO,
                    uri = "content://p/already-in-diary",
                    hash = "hash-already-in-diary"
                ),
                SourceAsset(
                    id = "existing-other-diary",
                    diaryId = "diary-other",
                    kind = AssetKind.PHOTO,
                    uri = "content://p/shared-across-diaries",
                    hash = "hash-shared"
                )
            )
        )

        val useCase = ScanPhotosUseCase(
            photoMetadataReader = FakePhotoMetadataReader(emptyMap()),
            assetRepository = assetRepo,
            backgroundWorkScheduler = scheduler,
            clockMillis = { fixedNowMillis },
            idGenerator = sequentialIds(),
            zoneIdProvider = { shanghaiZone }
        )

        val candidates = listOf(
            scanned("s1", "content://p/new-1", AssetKind.PHOTO, HOUR_09, "hash-already-in-diary"),
            scanned("s2", "content://p/new-2", AssetKind.SCREENSHOT, HOUR_11, "hash-shared"),
            scanned("s3", "content://p/new-3", AssetKind.PHOTO, HOUR_12, "hash-new-3"),
            scanned("s4", "content://p/new-3-copy", AssetKind.PHOTO, HOUR_14, "hash-new-3")
        )

        val inserted = useCase.attachPhotosToDiary(
            diaryId = "diary-1",
            photos = candidates,
            triggerBackgroundOcr = true
        )

        assertEquals(listOf("s2", "s3"), inserted.map { it.id })
        assertEquals(THREE_ASSETS, assetRepo.getAssetsForDiary("diary-1").size)
        assertEquals(1, scheduler.scheduledCalls.size)
        assertEquals("diary-1", scheduler.scheduledCalls.first().first)
        assertEquals(listOf("content://p/new-2", "content://p/new-3"), scheduler.scheduledCalls.first().second)
    }

    @Test
    fun `attachPhotosToDiary degrades gracefully when scheduler is null or throws`() = runTest {
        val assetRepo = InMemoryAssetRepository()
        val samplePhoto = scanned("s-safe", "content://p/safe", AssetKind.PHOTO, HOUR_09, "hash-safe")

        val noSchedulerUseCase = ScanPhotosUseCase(
            photoMetadataReader = FakePhotoMetadataReader(emptyMap()),
            assetRepository = assetRepo,
            backgroundWorkScheduler = null,
            clockMillis = { fixedNowMillis },
            idGenerator = sequentialIds(),
            zoneIdProvider = { shanghaiZone }
        )
        val savedWithoutScheduler = noSchedulerUseCase.attachPhotosToDiary("diary-no-sched", listOf(samplePhoto))
        assertEquals(1, savedWithoutScheduler.size)

        val throwingScheduler = object : BackgroundWorkScheduler {
            override fun schedulePhotoScanAndOcr(diaryId: String, assetUris: List<String>): String =
                throw IllegalStateException("WorkManager unavailable")

            override fun cancelJob(jobId: String) = Unit
        }
        val throwingUseCase = ScanPhotosUseCase(
            photoMetadataReader = FakePhotoMetadataReader(emptyMap()),
            assetRepository = assetRepo,
            backgroundWorkScheduler = throwingScheduler,
            clockMillis = { fixedNowMillis },
            idGenerator = sequentialIds(),
            zoneIdProvider = { shanghaiZone }
        )
        val savedDespiteError = throwingUseCase.attachPhotosToDiary("diary-err-sched", listOf(samplePhoto))
        assertEquals(1, savedDespiteError.size)
        assertTrue(assetRepo.getAssetsForDiary("diary-err-sched").isNotEmpty())
    }

    private fun createUseCase(
        metadataByUri: Map<String, RawPhotoMetadata>,
        scheduler: BackgroundWorkScheduler? = null
    ): ScanPhotosUseCase = ScanPhotosUseCase(
        photoMetadataReader = FakePhotoMetadataReader(metadataByUri),
        assetRepository = InMemoryAssetRepository(),
        backgroundWorkScheduler = scheduler,
        clockMillis = { fixedNowMillis },
        idGenerator = sequentialIds(),
        zoneIdProvider = { shanghaiZone }
    )

    private fun sequentialIds(): () -> String {
        var counter = 0
        return {
            counter++
            "id-$counter"
        }
    }

    private fun meta(uri: String, localDate: String, takenAt: Long?, hash: String?): RawPhotoMetadata =
        RawPhotoMetadata(
            uri = uri,
            kind = AssetKind.PHOTO,
            takenAt = takenAt,
            localDate = localDate,
            hash = hash
        )

    private fun scanned(id: String, uri: String, kind: AssetKind, hourUtc: Int, hash: String): ScannedPhoto =
        ScannedPhoto(
            id = id,
            uri = uri,
            kind = kind,
            takenAt = utcMillis(DATE_06, hourUtc),
            localDate = "2026-12-06",
            hash = hash
        )

    private fun utcMillis(day: Int, hourUtc: Int): Long {
        val dayStr = day.toString().padStart(2, '0')
        val hourStr = hourUtc.toString().padStart(2, '0')
        return Instant.parse("2026-12-${dayStr}T$hourStr:00:00Z").toEpochMilli()
    }

    private class FakePhotoMetadataReader(private val items: Map<String, RawPhotoMetadata>) : PhotoMetadataReader {
        override suspend fun readMetadata(uri: String): RawPhotoMetadata = items[uri]
            ?: RawPhotoMetadata(uri = uri, kind = AssetKind.PHOTO, takenAt = null, localDate = "")

        override suspend fun readMetadataBatch(uris: List<String>): List<RawPhotoMetadata> =
            uris.map { uri -> readMetadata(uri) }
    }

    private class RecordingWorkScheduler : BackgroundWorkScheduler {
        val scheduledCalls = mutableListOf<Pair<String, List<String>>>()

        override fun schedulePhotoScanAndOcr(diaryId: String, assetUris: List<String>): String {
            scheduledCalls += diaryId to assetUris
            return "job-${scheduledCalls.size}"
        }

        override fun cancelJob(jobId: String) = Unit
    }

    private class InMemoryAssetRepository : AssetRepository {
        private val assetsFlow = MutableStateFlow<List<SourceAsset>>(emptyList())

        override fun observeAssetsForDiary(diaryId: String): Flow<List<SourceAsset>> =
            assetsFlow.map { items -> items.filter { it.diaryId == diaryId } }

        override suspend fun getAssetsForDiary(diaryId: String): List<SourceAsset> =
            assetsFlow.value.filter { it.diaryId == diaryId }

        override suspend fun upsertAssets(assets: List<SourceAsset>) {
            val map = assetsFlow.value.associateBy { it.id }.toMutableMap()
            assets.forEach { asset -> map[asset.id] = asset }
            assetsFlow.value = map.values.toList()
        }

        override suspend fun updateOcrText(assetId: String, ocrText: String?) {
            assetsFlow.value = assetsFlow.value.map { asset ->
                if (asset.id == assetId) asset.copy(ocrText = ocrText) else asset
            }
        }

        override suspend fun updateCaption(assetId: String, caption: String?) {
            assetsFlow.value = assetsFlow.value.map { asset ->
                if (asset.id == assetId) asset.copy(caption = caption) else asset
            }
        }

        override suspend fun findByHash(hash: String): SourceAsset? = assetsFlow.value.firstOrNull { it.hash == hash }

        override suspend fun deleteAssetsForDiary(diaryId: String) {
            assetsFlow.value = assetsFlow.value.filterNot { it.diaryId == diaryId }
        }

        override suspend fun clearLocalCache() = Unit
    }

    private companion object {
        const val TEN_PHOTOS = 10
        const val SIX_SELECTED = 6
        const val THREE_DEDUPLICATED = 3
        const val THREE_ASSETS = 3
        const val DATE_04 = 4
        const val DATE_05 = 5
        const val DATE_06 = 6
        const val HOUR_08 = 8
        const val HOUR_09 = 9
        const val HOUR_11 = 11
        const val HOUR_12 = 12
        const val HOUR_14 = 14
        const val HOUR_15 = 15
        const val HOUR_18 = 18
        const val HOUR_20 = 20
    }
}
