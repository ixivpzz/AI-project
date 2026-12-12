package io.github.ixivpzz.aidiary.core.media

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.ixivpzz.aidiary.data.worker.ScanAndOcrWorker
import io.github.ixivpzz.aidiary.data.worker.WorkManagerScheduler
import io.github.ixivpzz.aidiary.data.worker.WorkerDependenciesProvider
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.BackgroundJob
import io.github.ixivpzz.aidiary.domain.model.JobStatus
import io.github.ixivpzz.aidiary.domain.model.JobType
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.JobRepository
import io.github.ixivpzz.aidiary.domain.repository.PhotoOcrReader
import java.awt.image.BufferedImage
import java.io.File
import java.time.Instant
import java.time.ZoneId
import javax.imageio.ImageIO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

class TestWorkerApplication :
    Application(),
    WorkerDependenciesProvider {
    override lateinit var assetRepository: AssetRepository
    override lateinit var jobRepository: JobRepository
    override lateinit var photoOcrReader: PhotoOcrReader
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE], application = TestWorkerApplication::class)
class MediaAndroidComponentsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var app: TestWorkerApplication
    private lateinit var fakeAssetRepo: WorkerFakeAssetRepository
    private lateinit var fakeJobRepo: WorkerFakeJobRepository

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        fakeAssetRepo = WorkerFakeAssetRepository()
        fakeJobRepo = WorkerFakeJobRepository()
        app.assetRepository = fakeAssetRepo
        app.jobRepository = fakeJobRepo
        app.photoOcrReader = object : PhotoOcrReader {
            override suspend fun extractText(uri: String): String? = null
        }

        val config = Configuration.Builder()
            .setMinimumLoggingLevel(Log.DEBUG)
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(app, config)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.R], application = TestWorkerApplication::class)
    fun `photoPickerContract falls back to ACTION_OPEN_DOCUMENT on Android 11`() {
        assertFalse(PhotoPickerContract.isPhotoPickerAvailable(app))

        val contract = PhotoPickerContract()
        val intent = contract.createIntent(app, Unit)

        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        assertEquals(
            listOf(PhotoPickerContract.IMAGE_MIME_TYPE),
            intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()
        )
    }

    @Test
    fun `photoPickerContract keeps content uris without throwing when persistable permission fails`() {
        val uriA = Uri.parse("content://media/picker/1")
        val uriB = Uri.parse("content://media/picker/2")
        val selected = PhotoPickerContract.persistReadPermissions(
            context = app,
            uris = listOf(uriA, uriA, uriB),
            maxItems = DEFAULT_TEST_LIMIT
        )

        assertEquals(listOf("content://media/picker/1", "content://media/picker/2"), selected)
    }

    @Test
    fun `mediaPermissionHelper distinguishes partial access and returns empty when denied`() {
        assertEquals(MediaAccessLevel.DENIED, MediaPermissionHelper.checkMediaAccessLevel(app))
        assertTrue(MediaPermissionHelper.queryTodayPhotoUris(app, "2026-12-06").isEmpty())

        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        assertEquals(MediaAccessLevel.PARTIAL, MediaPermissionHelper.checkMediaAccessLevel(app))

        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES)
        assertEquals(MediaAccessLevel.FULL, MediaPermissionHelper.checkMediaAccessLevel(app))
    }

    @Test
    fun `exifReader extracts exif timestamp gps sha256 and detects screenshot without copying`() = runTest {
        val jpegFile = tempFolder.newFile("IMG_20261206_143015.jpg")
        createSampleJpegWithExif(jpegFile)

        val authority = "io.github.ixivpzz.aidiary.test.provider"
        val provider = FakeMediaContentProvider(
            files = mapOf(
                "/photo/1" to FakeMediaEntry(
                    file = jpegFile,
                    displayName = "IMG_20261206_143015.jpg",
                    relativePath = "DCIM/Camera/"
                ),
                "/shot/2" to FakeMediaEntry(
                    file = jpegFile,
                    displayName = "Screenshot_20261206.png",
                    relativePath = "Pictures/Screenshots/"
                )
            )
        )
        provider.attachInfo(
            app,
            ProviderInfo().apply {
                this.authority = authority
            }
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)

        val reader = ExifReader(
            context = app,
            clockMillis = { FALLBACK_CLOCK_MILLIS },
            zoneIdProvider = { ZoneId.of("Asia/Shanghai") }
        )

        val photoMeta = reader.readMetadata("content://$authority/photo/1")
        assertEquals(AssetKind.PHOTO, photoMeta.kind)
        assertEquals("2026-12-06", photoMeta.localDate)
        assertEquals(Instant.parse("2026-12-06T06:30:15Z").toEpochMilli(), photoMeta.takenAt)
        assertEquals(TEST_LAT, photoMeta.lat ?: 0.0, GPS_DELTA)
        assertEquals(TEST_LNG, photoMeta.lng ?: 0.0, GPS_DELTA)
        assertEquals(SHA256_LENGTH, photoMeta.hash?.length)

        val shotMeta = reader.readMetadata("content://$authority/shot/2")
        assertEquals(AssetKind.SCREENSHOT, shotMeta.kind)
        assertEquals(photoMeta.hash, shotMeta.hash)
    }

    @Test
    fun `ocrProcessor returns null safely when uri is unreadable or unavailable`() = runTest {
        val processor = OcrProcessor(context = app)

        assertNull(processor.extractText(""))
        assertNull(processor.extractText("content://io.github.ixivpzz.aidiary.missing/photo/999"))
    }

    @Test
    fun `scanAndOcrWorker updates ocr text and marks job DONE`() = runTest {
        val diaryId = "diary-1"
        val asset1 = SourceAsset(
            id = "asset-1",
            diaryId = diaryId,
            kind = AssetKind.SCREENSHOT,
            uri = "content://media/1"
        )
        val asset2 = SourceAsset(
            id = "asset-2",
            diaryId = diaryId,
            kind = AssetKind.PHOTO,
            uri = "content://media/2"
        )
        fakeAssetRepo.upsertAssets(listOf(asset1, asset2))

        app.photoOcrReader = object : PhotoOcrReader {
            override suspend fun extractText(uri: String): String? = if (uri == asset1.uri) "咖啡订单 已完成" else null
        }

        val scheduler = WorkManagerScheduler(
            context = app,
            jobRepository = fakeJobRepo,
            clockMillis = { FALLBACK_CLOCK_MILLIS },
            idGenerator = { "job-ocr-1" },
            coroutineScope = backgroundScope
        )
        val scheduledJobId = scheduler.schedulePhotoScanAndOcr(
            diaryId = diaryId,
            assetUris = listOf(asset1.uri, asset2.uri)
        )
        yield()
        assertEquals("job-ocr-1", scheduledJobId)
        assertTrue(fakeJobRepo.statusHistory(scheduledJobId).contains(JobStatus.PENDING))

        val workInfos: List<WorkInfo> = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWork(WorkManagerScheduler.uniqueWorkName(diaryId))
            .get()
        assertEquals(1, workInfos.size)
        assertTrue(workInfos.first().tags.contains(WorkManagerScheduler.WORK_TAG_OCR))
        WorkManager.getInstance(app).cancelAllWork().result.get()

        val directJobId = "job-ocr-direct"
        val worker = TestListenableWorkerBuilder.from(app, ScanAndOcrWorker::class.java)
            .setInputData(
                ScanAndOcrWorker.buildInputData(
                    jobId = directJobId,
                    diaryId = diaryId,
                    assetUris = listOf(asset1.uri, asset2.uri)
                )
            )
            .build()

        val result = worker.doWork()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals("咖啡订单 已完成", fakeAssetRepo.getAssetsForDiary(diaryId).first { it.id == "asset-1" }.ocrText)
        assertNull(fakeAssetRepo.getAssetsForDiary(diaryId).first { it.id == "asset-2" }.ocrText)
        assertEquals(JobStatus.DONE, fakeJobRepo.getJob(directJobId)?.status)
    }

    @Test
    fun `scanAndOcrWorker marks job FAILED and requests retry when OCR reader throws`() = runTest {
        val diaryId = "diary-2"
        fakeAssetRepo.upsertAssets(
            listOf(
                SourceAsset(
                    id = "asset-3",
                    diaryId = diaryId,
                    kind = AssetKind.PHOTO,
                    uri = "content://media/3"
                )
            )
        )
        app.photoOcrReader = object : PhotoOcrReader {
            override suspend fun extractText(uri: String): String? =
                throw IllegalStateException("offline model missing")
        }
        val failingWorker = TestListenableWorkerBuilder.from(app, ScanAndOcrWorker::class.java)
            .setInputData(
                ScanAndOcrWorker.buildInputData(
                    jobId = "job-ocr-fail",
                    diaryId = diaryId,
                    assetUris = listOf("content://media/3")
                )
            )
            .build()

        val retryResult = failingWorker.doWork()
        assertEquals(ListenableWorker.Result.retry(), retryResult)
        assertEquals(JobStatus.FAILED, fakeJobRepo.getJob("job-ocr-fail")?.status)
    }

    private fun createSampleJpegWithExif(targetFile: File) {
        val image = BufferedImage(SAMPLE_IMAGE_PX, SAMPLE_IMAGE_PX, BufferedImage.TYPE_INT_RGB)
        ImageIO.write(image, "jpg", targetFile)

        ExifInterface(targetFile.absolutePath).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:06 14:30:15")
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+08:00")
            setLatLong(TEST_LAT, TEST_LNG)
            saveAttributes()
        }
    }

    private data class FakeMediaEntry(val file: File, val displayName: String, val relativePath: String)

    private class FakeMediaContentProvider(private val files: Map<String, FakeMediaEntry>) : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor? {
            val entry = files[uri.path] ?: return null
            val cursor = MatrixCursor(
                arrayOf(
                    OpenableColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH
                )
            )
            cursor.addRow(arrayOf<Any>(entry.displayName, entry.relativePath))
            return cursor
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
            val entry = files[uri.path] ?: return null
            return ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
            val pfd = openFile(uri, mode) ?: return null
            return AssetFileDescriptor(pfd, 0L, AssetFileDescriptor.UNKNOWN_LENGTH)
        }

        override fun getType(uri: Uri): String = "image/jpeg"

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?
        ): Int = 0
    }

    private class WorkerFakeAssetRepository : AssetRepository {
        private val lock = Any()
        private val assetsFlow = MutableStateFlow<List<SourceAsset>>(emptyList())

        override fun observeAssetsForDiary(diaryId: String): Flow<List<SourceAsset>> =
            assetsFlow.map { items -> items.filter { it.diaryId == diaryId } }

        override suspend fun getAssetsForDiary(diaryId: String): List<SourceAsset> =
            assetsFlow.value.filter { it.diaryId == diaryId }

        override suspend fun upsertAssets(assets: List<SourceAsset>) {
            synchronized(lock) {
                val byId = assetsFlow.value.associateBy { it.id }.toMutableMap()
                assets.forEach { asset -> byId[asset.id] = asset }
                assetsFlow.value = byId.values.toList()
            }
        }

        override suspend fun updateOcrText(assetId: String, ocrText: String?) {
            synchronized(lock) {
                assetsFlow.value = assetsFlow.value.map { asset ->
                    if (asset.id == assetId) asset.copy(ocrText = ocrText) else asset
                }
            }
        }

        override suspend fun updateCaption(assetId: String, caption: String?) {
            synchronized(lock) {
                assetsFlow.value = assetsFlow.value.map { asset ->
                    if (asset.id == assetId) asset.copy(caption = caption) else asset
                }
            }
        }

        override suspend fun findByHash(hash: String): SourceAsset? = assetsFlow.value.firstOrNull { it.hash == hash }

        override suspend fun deleteAssetsForDiary(diaryId: String) {
            synchronized(lock) {
                assetsFlow.value = assetsFlow.value.filterNot { it.diaryId == diaryId }
            }
        }

        override suspend fun clearLocalCache() = Unit
    }

    private class WorkerFakeJobRepository : JobRepository {
        private val lock = Any()
        private val jobsFlow = MutableStateFlow<List<BackgroundJob>>(emptyList())
        private val history = mutableMapOf<String, MutableList<JobStatus>>()

        fun statusHistory(id: String): List<JobStatus> = synchronized(lock) {
            history[id].orEmpty().toList()
        }

        override fun observeJobs(): Flow<List<BackgroundJob>> = jobsFlow

        override suspend fun enqueueJob(job: BackgroundJob) {
            synchronized(lock) {
                history.getOrPut(job.id) { mutableListOf() }.add(job.status)
                val byId = jobsFlow.value.associateBy { it.id }.toMutableMap()
                byId[job.id] = job
                jobsFlow.value = byId.values.toList()
            }
        }

        override suspend fun updateJobStatus(id: String, status: JobStatus, attempts: Int, lastError: String?) {
            synchronized(lock) {
                val existing = jobsFlow.value.firstOrNull { it.id == id } ?: BackgroundJob(
                    id = id,
                    type = JobType.OCR,
                    status = status,
                    attempts = attempts,
                    lastError = lastError,
                    createdAt = FALLBACK_CLOCK_MILLIS
                )
                val updated = existing.copy(status = status, attempts = attempts, lastError = lastError)
                history.getOrPut(updated.id) { mutableListOf() }.add(updated.status)
                val byId = jobsFlow.value.associateBy { it.id }.toMutableMap()
                byId[updated.id] = updated
                jobsFlow.value = byId.values.toList()
            }
        }

        override suspend fun getJob(id: String): BackgroundJob? = synchronized(lock) {
            jobsFlow.value.firstOrNull { it.id == id }
        }
    }

    private companion object {
        const val DEFAULT_TEST_LIMIT = 20
        const val FALLBACK_CLOCK_MILLIS = 1796544000000L
        const val SAMPLE_IMAGE_PX = 16
        const val TEST_LAT = 31.2304
        const val TEST_LNG = 121.4737
        const val GPS_DELTA = 0.01
        const val SHA256_LENGTH = 64
    }
}
