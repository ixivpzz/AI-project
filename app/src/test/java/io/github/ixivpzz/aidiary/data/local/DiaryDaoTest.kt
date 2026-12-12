package io.github.ixivpzz.aidiary.data.local

import android.os.Build
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import io.github.ixivpzz.aidiary.data.local.dao.ApiConfigDao
import io.github.ixivpzz.aidiary.data.local.dao.DiaryDao
import io.github.ixivpzz.aidiary.data.local.dao.JobDao
import io.github.ixivpzz.aidiary.data.local.dao.SourceAssetDao
import io.github.ixivpzz.aidiary.data.local.entity.ApiConfigEntity
import io.github.ixivpzz.aidiary.data.local.entity.DiaryEntryEntity
import io.github.ixivpzz.aidiary.data.local.entity.JobEntity
import io.github.ixivpzz.aidiary.data.local.entity.SourceAssetEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
class DiaryDaoTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var database: AppDatabase
    private lateinit var diaryDao: DiaryDao
    private lateinit var sourceAssetDao: SourceAssetDao
    private lateinit var apiConfigDao: ApiConfigDao
    private lateinit var jobDao: JobDao

    @Before
    fun setUp() {
        database = AppDatabase.createInMemoryForTest(ApplicationProvider.getApplicationContext())
        diaryDao = database.diaryDao()
        sourceAssetDao = database.sourceAssetDao()
        apiConfigDao = database.apiConfigDao()
        jobDao = database.jobDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `diary upsert updates entry without cascading asset deletion and respects soft delete`() = runTest {
        val entry = sampleDiary(id = "d1", localDate = "2026-12-06", createdAt = TIMESTAMP_BASE)
        val assets = listOf(
            sampleAsset(id = "a1", diaryId = "d1", hash = "hash-1"),
            sampleAsset(id = "a2", diaryId = "d1", hash = "hash-2")
        )
        diaryDao.upsert(entry)
        sourceAssetDao.upsertAll(assets)

        val updatedEntry = entry.copy(
            title = "更新后的标题",
            bodyMd = "修改后的正文内容",
            status = "edited",
            updatedAt = TIMESTAMP_SECOND
        )
        diaryDao.upsert(updatedEntry)

        val fetched = diaryDao.getById("d1")
        assertNotNull(fetched)
        assertEquals("更新后的标题", fetched?.entry?.title)
        assertEquals(2, fetched?.assets?.size)
        assertEquals("d1", diaryDao.getByDate("2026-12-06")?.entry?.id)

        diaryDao.upsert(updatedEntry.copy(deletedAt = TIMESTAMP_THIRD))
        assertNull(diaryDao.getById("d1"))
        assertNull(diaryDao.getByDate("2026-12-06"))
        assertTrue(diaryDao.observeTimeline().first().isEmpty())
    }

    @Test
    fun `observeTimeline orders by localDate descending then createdAt descending`() = runTest {
        diaryDao.upsert(sampleDiary(id = "d_old", localDate = "2026-12-04", createdAt = TIMESTAMP_BASE))
        diaryDao.upsert(sampleDiary(id = "d_mid", localDate = "2026-12-05", createdAt = TIMESTAMP_THIRD))
        diaryDao.upsert(sampleDiary(id = "d_new_early", localDate = "2026-12-06", createdAt = TIMESTAMP_BASE))
        diaryDao.upsert(sampleDiary(id = "d_new_late", localDate = "2026-12-06", createdAt = TIMESTAMP_SECOND))
        diaryDao.upsert(
            sampleDiary(
                id = "d_deleted",
                localDate = "2026-12-07",
                createdAt = TIMESTAMP_FOURTH,
                deletedAt = TIMESTAMP_FOURTH
            )
        )

        val timelineIds = diaryDao.observeTimeline().first().map { it.entry.id }
        assertEquals(listOf("d_new_late", "d_new_early", "d_mid", "d_old"), timelineIds)
    }

    @Test
    fun `deleteById triggers cascade deletion of source assets`() = runTest {
        diaryDao.upsert(sampleDiary(id = "d1", localDate = "2026-12-06", createdAt = TIMESTAMP_BASE))
        diaryDao.upsert(sampleDiary(id = "d2", localDate = "2026-12-05", createdAt = TIMESTAMP_SECOND))
        sourceAssetDao.upsertAll(
            listOf(
                sampleAsset(id = "a1", diaryId = "d1", hash = "hash-a1"),
                sampleAsset(id = "a2", diaryId = "d1", hash = "hash-a2"),
                sampleAsset(id = "a3", diaryId = "d2", hash = "hash-a3")
            )
        )

        diaryDao.deleteById("d1")

        assertNull(diaryDao.getById("d1"))
        assertTrue(sourceAssetDao.getByDiaryId("d1").isEmpty())
        assertNull(sourceAssetDao.findByHash("hash-a1"))
        assertNull(sourceAssetDao.findByHash("hash-a2"))
        assertEquals(1, sourceAssetDao.getByDiaryId("d2").size)
    }

    @Test
    fun `sourceAssetDao supports deduplication by hash and field updates`() = runTest {
        diaryDao.upsert(sampleDiary(id = "d1", localDate = "2026-12-06", createdAt = TIMESTAMP_BASE))
        sourceAssetDao.upsertAll(
            listOf(
                sampleAsset(id = "a1", diaryId = "d1", hash = "sha256-unique-1"),
                sampleAsset(id = "a2", diaryId = "d1", hash = "sha256-unique-2")
            )
        )

        sourceAssetDao.updateOcrText(assetId = "a1", ocrText = "咖啡馆收据")
        sourceAssetDao.updateCaption(assetId = "a1", caption = "记录了下午茶")

        val found = sourceAssetDao.findByHash("sha256-unique-1")
        assertNotNull(found)
        assertEquals("咖啡馆收据", found?.ocrText)
        assertEquals("记录了下午茶", found?.caption)
        assertNull(sourceAssetDao.findByHash("non-existent-hash"))

        sourceAssetDao.deleteByDiaryId("d1")
        assertTrue(sourceAssetDao.observeByDiaryId("d1").first().isEmpty())
    }

    @Test
    fun `apiConfigDao and jobDao support crud queries and status updates`() = runTest {
        val olderConfig = ApiConfigEntity(
            id = "cfg_1",
            provider = "deepseek",
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat",
            keyAlias = "alias_1",
            createdAt = TIMESTAMP_BASE
        )
        val newerConfig = ApiConfigEntity(
            id = "cfg_2",
            provider = "kimi",
            baseUrl = "https://api.moonshot.cn/v1",
            model = "moonshot-v1-8k-vision-preview",
            keyAlias = "alias_2",
            createdAt = TIMESTAMP_SECOND
        )
        apiConfigDao.upsert(olderConfig)
        apiConfigDao.upsert(newerConfig)

        assertEquals("cfg_2", apiConfigDao.getLatest()?.id)
        assertEquals("cfg_2", apiConfigDao.observeLatest().first()?.id)
        apiConfigDao.deleteAll()
        assertNull(apiConfigDao.getLatest())

        val job = JobEntity(
            id = "job_1",
            type = "ocr",
            status = "pending",
            payload = """{"diaryId":"d1"}""",
            attempts = 0,
            lastError = null,
            createdAt = TIMESTAMP_BASE
        )
        jobDao.upsert(job)
        jobDao.updateStatus(id = "job_1", status = "failed", attempts = 2, lastError = "ocr unavailable")

        val updatedJob = jobDao.getById("job_1")
        assertEquals("failed", updatedJob?.status)
        assertEquals(2, updatedJob?.attempts)
        assertEquals("ocr unavailable", updatedJob?.lastError)
        assertEquals(1, jobDao.observeAll().first().size)

        jobDao.deleteAll()
        assertTrue(jobDao.observeAll().first().isEmpty())
    }

    private fun sampleDiary(id: String, localDate: String, createdAt: Long, deletedAt: Long? = null): DiaryEntryEntity =
        DiaryEntryEntity(
            id = id,
            localDate = localDate,
            title = "标题 $id",
            bodyMd = "今天天气很好",
            mood = "calm",
            status = "generated",
            model = "deepseek-chat",
            promptVersion = 1,
            createdAt = createdAt,
            updatedAt = createdAt,
            deletedAt = deletedAt
        )

    private fun sampleAsset(id: String, diaryId: String, hash: String): SourceAssetEntity = SourceAssetEntity(
        id = id,
        diaryId = diaryId,
        kind = "photo",
        uri = "content://media/external/images/media/$id",
        takenAt = TIMESTAMP_BASE,
        lat = null,
        lng = null,
        ocrText = null,
        caption = null,
        importance = 1,
        hash = hash
    )

    private companion object {
        const val TIMESTAMP_BASE = 1_765_000_000_000L
        const val TIMESTAMP_SECOND = 1_765_000_010_000L
        const val TIMESTAMP_THIRD = 1_765_000_020_000L
        const val TIMESTAMP_FOURTH = 1_765_000_030_000L
    }
}
