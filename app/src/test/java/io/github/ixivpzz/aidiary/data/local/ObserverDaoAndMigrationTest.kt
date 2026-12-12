package io.github.ixivpzz.aidiary.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ixivpzz.aidiary.data.local.dao.DiaryDao
import io.github.ixivpzz.aidiary.data.local.dao.ObserverDao
import io.github.ixivpzz.aidiary.data.local.dao.SourceAssetDao
import io.github.ixivpzz.aidiary.data.local.entity.DiaryEntryEntity
import io.github.ixivpzz.aidiary.data.local.entity.ObserverEntity
import io.github.ixivpzz.aidiary.data.local.entity.SourceAssetEntity
import io.github.ixivpzz.aidiary.domain.model.Observer
import java.io.File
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
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
class ObserverDaoAndMigrationTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var observerDao: ObserverDao
    private lateinit var diaryDao: DiaryDao
    private lateinit var sourceAssetDao: SourceAssetDao

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = AppDatabase.createInMemoryForTest(context)
        observerDao = database.observerDao()
        diaryDao = database.diaryDao()
        sourceAssetDao = database.sourceAssetDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `migration 1 to 2 preserves legacy diary and assets applies defaults and enables observer table`() = runTest {
        val dbFile = File(temporaryFolder.newFolder("migration_v1"), "aidiary_v1.db")
        createLegacyV1Database(dbFile)

        val migratedDb = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            dbFile.absolutePath
        )
            .addMigrations(DatabaseMigrations.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            assertLegacyDiaryAndAssetsMigrated(migratedDb.diaryDao())
            assertObserverTableWorksAfterMigration(migratedDb)
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun `observerDao observeAll and getAll order presets first then createdAt ascending`() = runTest {
        observerDao.upsertAll(
            listOf(
                sampleObserver(id = "custom_late", isPreset = 0, createdAt = TIMESTAMP_FOURTH),
                sampleObserver(id = "preset_late", isPreset = 1, createdAt = TIMESTAMP_THIRD),
                sampleObserver(id = "custom_early", isPreset = 0, createdAt = TIMESTAMP_SECOND),
                sampleObserver(id = "preset_early", isPreset = 1, createdAt = TIMESTAMP_BASE),
                sampleObserver(
                    id = "custom_deleted",
                    isPreset = 0,
                    createdAt = TIMESTAMP_BASE,
                    deletedAt = TIMESTAMP_FOURTH
                )
            )
        )

        val expectedOrder = listOf("preset_early", "preset_late", "custom_early", "custom_late")
        assertEquals(expectedOrder, observerDao.observeAll().first().map { it.id })
        assertEquals(expectedOrder, observerDao.getAll().map { it.id })
        assertNull(observerDao.getById("custom_deleted"))
        assertNull(observerDao.observeById("custom_deleted").first())

        val updated = sampleObserver(id = "custom_early", isPreset = 0, createdAt = TIMESTAMP_SECOND)
            .copy(name = "阿刺·改", addressUserAs = "阿明")
        observerDao.upsert(updated)
        assertEquals("阿刺·改", observerDao.observeById("custom_early").first()?.name)
        assertEquals("阿明", observerDao.getById("custom_early")?.addressUserAs)
    }

    @Test
    fun `softDeleteCustom only soft deletes non preset observers and leaves presets untouched`() = runTest {
        observerDao.upsertAll(
            listOf(
                sampleObserver(id = "obs_preset", isPreset = 1, createdAt = TIMESTAMP_BASE),
                sampleObserver(id = "obs_custom", isPreset = 0, createdAt = TIMESTAMP_SECOND)
            )
        )

        observerDao.softDeleteCustom(id = "obs_custom", deletedAt = TIMESTAMP_THIRD)
        observerDao.softDeleteCustom(id = "obs_preset", deletedAt = TIMESTAMP_THIRD)

        assertNull(observerDao.getById("obs_custom"))
        assertNull(observerDao.observeById("obs_custom").first())
        assertEquals(listOf("obs_preset"), observerDao.getAll().map { it.id })
        assertEquals(listOf("obs_preset"), observerDao.observeAll().first().map { it.id })
        val preset = observerDao.getById("obs_preset")
        assertNotNull(preset)
        assertNull(preset?.deletedAt)
    }

    @Test
    fun `updateTeasingDisabled toggles flag and persists cleanly`() = runTest {
        observerDao.upsert(sampleObserver(id = "obs_tease", isPreset = 0, teasingDisabled = 0))
        assertEquals(0, observerDao.getById("obs_tease")?.teasingDisabled)

        observerDao.updateTeasingDisabled(id = "obs_tease", disabled = 1)
        assertEquals(1, observerDao.observeById("obs_tease").first()?.teasingDisabled)

        observerDao.updateTeasingDisabled(id = "obs_tease", disabled = 0)
        assertEquals(0, observerDao.getById("obs_tease")?.teasingDisabled)
    }

    @Test
    fun `diaryDao clearObserverReference clears observerId while keeping body title unknowns and assets`() = runTest {
        val targetDiary = sampleDiary(
            id = "d_target",
            localDate = "2026-12-10",
            createdAt = TIMESTAMP_BASE,
            observerId = "obs_custom",
            perspective = "second",
            unknowns = "不知道你在地铁站里和谁擦肩而过。"
        )
        val otherDiary = sampleDiary(
            id = "d_other",
            localDate = "2026-12-10",
            createdAt = TIMESTAMP_SECOND,
            observerId = "obs_preset",
            perspective = "second",
            unknowns = "没有记录午休的去向。"
        )
        diaryDao.upsert(targetDiary)
        diaryDao.upsert(otherDiary)
        sourceAssetDao.upsertAll(
            listOf(sampleAsset(id = "a_target", diaryId = "d_target", hash = "hash-target"))
        )

        diaryDao.clearObserverReference("obs_custom")

        val reloadedTarget = diaryDao.getById("d_target")
        assertNotNull(reloadedTarget)
        assertNull(reloadedTarget?.entry?.observerId)
        assertEquals(targetDiary.title, reloadedTarget?.entry?.title)
        assertEquals(targetDiary.bodyMd, reloadedTarget?.entry?.bodyMd)
        assertEquals(targetDiary.unknowns, reloadedTarget?.entry?.unknowns)
        assertEquals("second", reloadedTarget?.entry?.perspective)
        assertEquals(listOf("a_target"), reloadedTarget?.assets?.map { it.id })

        assertEquals("obs_preset", diaryDao.getById("d_other")?.entry?.observerId)
    }

    @Test
    fun `diaryDao observeVersionGroup returns observer root and linked first person rewrites in order`() = runTest {
        diaryDao.upsert(
            sampleDiary(
                id = "d_root",
                localDate = "2026-12-10",
                createdAt = TIMESTAMP_BASE,
                observerId = "obs_watcher",
                perspective = "second",
                unknowns = "不知道你白天的心情。"
            )
        )
        diaryDao.upsert(
            sampleDiary(
                id = "d_rewrite_first",
                localDate = "2026-12-10",
                createdAt = TIMESTAMP_SECOND,
                observerId = null,
                perspective = "first",
                unknowns = null,
                sourceDiaryId = "d_root"
            )
        )
        diaryDao.upsert(
            sampleDiary(
                id = "d_rewrite_deleted",
                localDate = "2026-12-10",
                createdAt = TIMESTAMP_THIRD,
                deletedAt = TIMESTAMP_THIRD,
                sourceDiaryId = "d_root"
            )
        )
        diaryDao.upsert(
            sampleDiary(
                id = "d_unrelated",
                localDate = "2026-12-10",
                createdAt = TIMESTAMP_FOURTH,
                sourceDiaryId = "another_root"
            )
        )

        val versionGroup = diaryDao.observeVersionGroup("d_root").first()
        assertEquals(listOf("d_root", "d_rewrite_first"), versionGroup.map { it.entry.id })
        assertEquals("second", versionGroup[0].entry.perspective)
        assertEquals("first", versionGroup[1].entry.perspective)
        assertEquals("d_root", versionGroup[1].entry.sourceDiaryId)
    }

    private fun createLegacyV1Database(dbFile: File) {
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            V1_SCHEMA_STATEMENTS.forEach(db::execSQL)
            db.execSQL("PRAGMA user_version = 1")
            insertLegacyV1Records(db)
            assertEquals(1, db.version)
        } finally {
            db.close()
        }
    }

    private fun insertLegacyV1Records(db: SQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO diary_entry (
                id, local_date, title, body_md, mood, status, model,
                prompt_version, created_at, updated_at, deleted_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                LEGACY_DIARY_ID,
                LEGACY_LOCAL_DATE,
                "老版本雨夜日记",
                "升级前写下的第一人称日记正文。",
                "calm",
                "generated",
                "deepseek-chat",
                1,
                TIMESTAMP_BASE,
                TIMESTAMP_SECOND,
                null
            )
        )
        db.execSQL(
            """
            INSERT INTO source_asset (
                id, diary_id, kind, uri, taken_at, lat, lng,
                ocr_text, caption, importance, hash
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                LEGACY_ASSET_ID,
                LEGACY_DIARY_ID,
                "photo",
                "content://media/external/images/media/$LEGACY_ASSET_ID",
                TIMESTAMP_BASE,
                LEGACY_LAT,
                LEGACY_LNG,
                "便利店小票",
                "热关东煮照片",
                2,
                "sha256-legacy-a1"
            )
        )
    }

    private suspend fun assertLegacyDiaryAndAssetsMigrated(migratedDiaryDao: DiaryDao) {
        val migrated = checkNotNull(migratedDiaryDao.getById(LEGACY_DIARY_ID))
        val entry = migrated.entry
        assertEquals(LEGACY_DIARY_ID, entry.id)
        assertEquals(LEGACY_LOCAL_DATE, entry.localDate)
        assertEquals("老版本雨夜日记", entry.title)
        assertEquals("升级前写下的第一人称日记正文。", entry.bodyMd)
        assertEquals("calm", entry.mood)
        assertEquals("generated", entry.status)
        assertEquals("deepseek-chat", entry.model)
        assertEquals(1, entry.promptVersion)
        assertEquals(TIMESTAMP_BASE, entry.createdAt)
        assertEquals(TIMESTAMP_SECOND, entry.updatedAt)
        assertNull(entry.deletedAt)
        assertEquals("first", entry.perspective)
        assertNull(entry.observerId)
        assertNull(entry.unknowns)
        assertNull(entry.sourceDiaryId)

        assertEquals(1, migrated.assets.size)
        val asset = migrated.assets.first()
        assertEquals(LEGACY_ASSET_ID, asset.id)
        assertEquals("photo", asset.kind)
        assertEquals("便利店小票", asset.ocrText)
        assertEquals("热关东煮照片", asset.caption)
        assertEquals(2, asset.importance)
        assertEquals("sha256-legacy-a1", asset.hash)
        assertTrue(migratedDiaryDao.observeTimeline().first().any { it.entry.id == LEGACY_DIARY_ID })
    }

    private suspend fun assertObserverTableWorksAfterMigration(migratedDb: AppDatabase) {
        val migratedObserverDao = migratedDb.observerDao()
        migratedObserverDao.upsertAll(
            listOf(
                sampleObserver(
                    id = "obs_migrated_preset",
                    isPreset = 1,
                    teasingDisabled = 0,
                    addressUserAs = "你",
                    createdAt = TIMESTAMP_BASE
                ),
                sampleObserver(
                    id = "obs_migrated_custom",
                    isPreset = 0,
                    teasingDisabled = 1,
                    addressUserAs = "阿明",
                    createdAt = TIMESTAMP_SECOND
                )
            )
        )
        migratedDb.openHelper.writableDatabase.execSQL(
            """
            INSERT INTO observer (
                id, name, identity, relationship, tone, know_scope, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "obs_migrated_sql_default",
                "老门卫",
                "住在一楼的老门卫",
                "旁观",
                "平静、短句、温柔",
                DEFAULT_KNOW_SCOPE_JSON,
                TIMESTAMP_THIRD
            )
        )

        val preset = migratedObserverDao.getById("obs_migrated_preset")
        assertEquals(1, preset?.isPreset)
        assertEquals(0, preset?.teasingDisabled)
        assertEquals("你", preset?.addressUserAs)

        val custom = migratedObserverDao.getById("obs_migrated_custom")
        assertEquals(0, custom?.isPreset)
        assertEquals(1, custom?.teasingDisabled)
        assertEquals("阿明", custom?.addressUserAs)

        val sqlDefault = migratedObserverDao.getById("obs_migrated_sql_default")
        assertEquals(Observer.DEFAULT_ADDRESS_USER_AS, sqlDefault?.addressUserAs)
        assertEquals(0, sqlDefault?.isPreset)
        assertEquals(0, sqlDefault?.teasingDisabled)

        assertEquals(
            listOf("obs_migrated_preset", "obs_migrated_custom", "obs_migrated_sql_default"),
            migratedObserverDao.observeAll().first().map { it.id }
        )
    }

    private fun sampleObserver(
        id: String,
        isPreset: Int = 0,
        teasingDisabled: Int = 0,
        addressUserAs: String = Observer.DEFAULT_ADDRESS_USER_AS,
        createdAt: Long = TIMESTAMP_BASE,
        deletedAt: Long? = null
    ): ObserverEntity = ObserverEntity(
        id = id,
        name = "观测者-$id",
        identity = "一位观察日常的角色",
        relationship = "旁观",
        addressUserAs = addressUserAs,
        selfReference = "我",
        tone = "平静、克制、温和",
        focus = "天气、回家的路",
        taboo = "不评价",
        knowScope = DEFAULT_KNOW_SCOPE_JSON,
        sampleText = "你回来的时候天快黑了。",
        isPreset = isPreset,
        teasingDisabled = teasingDisabled,
        createdAt = createdAt,
        deletedAt = deletedAt
    )

    private fun sampleDiary(
        id: String,
        localDate: String,
        createdAt: Long,
        deletedAt: Long? = null,
        observerId: String? = null,
        perspective: String = "first",
        unknowns: String? = null,
        sourceDiaryId: String? = null
    ): DiaryEntryEntity = DiaryEntryEntity(
        id = id,
        localDate = localDate,
        title = "标题 $id",
        bodyMd = "今天傍晚经过便利店。",
        mood = "calm",
        status = "generated",
        model = "deepseek-chat",
        promptVersion = 1,
        createdAt = createdAt,
        updatedAt = createdAt,
        deletedAt = deletedAt,
        observerId = observerId,
        perspective = perspective,
        unknowns = unknowns,
        sourceDiaryId = sourceDiaryId
    )

    private fun sampleAsset(id: String, diaryId: String, hash: String): SourceAssetEntity = SourceAssetEntity(
        id = id,
        diaryId = diaryId,
        kind = "photo",
        uri = "content://media/external/images/media/$id",
        takenAt = TIMESTAMP_BASE,
        importance = 1,
        hash = hash
    )

    private companion object {
        const val TIMESTAMP_BASE = 1_765_000_000_000L
        const val TIMESTAMP_SECOND = 1_765_000_010_000L
        const val TIMESTAMP_THIRD = 1_765_000_020_000L
        const val TIMESTAMP_FOURTH = 1_765_000_030_000L
        const val LEGACY_DIARY_ID = "legacy_d1"
        const val LEGACY_ASSET_ID = "legacy_a1"
        const val LEGACY_LOCAL_DATE = "2026-12-01"
        const val LEGACY_LAT = 31.2304
        const val LEGACY_LNG = 121.4737
        const val DEFAULT_KNOW_SCOPE_JSON =
            """{"sources":["photo"],"time_window":"evening","places":["home"],""" +
                """"can_read_text":false,"can_identify_people":false,"memory":"today"}"""

        val V1_SCHEMA_STATEMENTS = listOf(
            """
            CREATE TABLE IF NOT EXISTS `diary_entry` (
                `id` TEXT NOT NULL, `local_date` TEXT NOT NULL, `title` TEXT, `body_md` TEXT NOT NULL,
                `mood` TEXT, `status` TEXT NOT NULL, `model` TEXT, `prompt_version` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS `index_diary_entry_local_date` ON `diary_entry` (`local_date`)",
            "CREATE INDEX IF NOT EXISTS `index_diary_entry_deleted_at` ON `diary_entry` (`deleted_at`)",
            """
            CREATE TABLE IF NOT EXISTS `source_asset` (
                `id` TEXT NOT NULL, `diary_id` TEXT NOT NULL, `kind` TEXT NOT NULL, `uri` TEXT NOT NULL,
                `taken_at` INTEGER, `lat` REAL, `lng` REAL, `ocr_text` TEXT, `caption` TEXT,
                `importance` INTEGER NOT NULL DEFAULT 0, `hash` TEXT,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`diary_id`) REFERENCES `diary_entry`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS `index_source_asset_diary_id` ON `source_asset` (`diary_id`)",
            "CREATE INDEX IF NOT EXISTS `index_source_asset_hash` ON `source_asset` (`hash`)",
            """
            CREATE TABLE IF NOT EXISTS `api_config` (
                `id` TEXT NOT NULL, `provider` TEXT NOT NULL, `base_url` TEXT NOT NULL,
                `model` TEXT NOT NULL, `key_alias` TEXT NOT NULL, `created_at` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS `job` (
                `id` TEXT NOT NULL, `type` TEXT NOT NULL, `status` TEXT NOT NULL, `payload` TEXT,
                `attempts` INTEGER NOT NULL DEFAULT 0, `last_error` TEXT, `created_at` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
            "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
            "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                "VALUES(42, 'f8b0bfffbc13275c652625699ab3ea9f')"
        )
    }
}
