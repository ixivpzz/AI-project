package io.github.ixivpzz.aidiary.data.repository

import android.content.Context
import android.os.Build
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import io.github.ixivpzz.aidiary.data.local.AppDatabase
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.KnowScopeCodec
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.model.TimeWindow
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class ObserverRepositoryTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var database: AppDatabase
    private lateinit var cacheDir: File
    private lateinit var observerRepository: ObserverRepositoryImpl
    private lateinit var diaryRepository: DiaryRepositoryImpl
    private var currentTimeMillis = BASE_TIMESTAMP

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = AppDatabase.createInMemoryForTest(context)
        cacheDir = temporaryFolder.newFolder("cache")
        observerRepository = ObserverRepositoryImpl(
            database = database,
            clockMillis = { currentTimeMillis }
        )
        diaryRepository = DiaryRepositoryImpl(
            database = database,
            cacheDir = cacheDir
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `knowScopeCodec encodes snake_case json and round trips all fields`() {
        val scope = KnowScope(
            sources = setOf(FactSource.PHOTO, FactSource.SCREENSHOT, FactSource.LOCATION),
            timeWindow = TimeWindow.EVENING,
            places = setOf(PlaceScope.HOME, PlaceScope.COMMUTE),
            canReadText = true,
            canIdentifyPeople = true,
            memory = MemoryScope.RECENT
        )

        val encoded = KnowScopeCodec.encode(scope)
        val obj = Json.parseToJsonElement(encoded).jsonObject

        assertEquals(
            setOf("sources", "time_window", "places", "can_read_text", "can_identify_people", "memory"),
            obj.keys
        )
        assertEquals(
            listOf("photo", "screenshot", "location"),
            obj["sources"]?.jsonArray?.map { it.jsonPrimitive.content }
        )
        assertEquals("evening", obj["time_window"]?.jsonPrimitive?.content)
        assertEquals(listOf("home", "commute"), obj["places"]?.jsonArray?.map { it.jsonPrimitive.content })
        assertEquals(true, obj["can_read_text"]?.jsonPrimitive?.boolean)
        assertEquals(true, obj["can_identify_people"]?.jsonPrimitive?.boolean)
        assertEquals("recent", obj["memory"]?.jsonPrimitive?.content)
        assertEquals(scope, KnowScopeCodec.decode(encoded))

        val emptyCollectionsScope = KnowScope(sources = emptySet(), places = emptySet())
        assertEquals(KnowScope(), KnowScopeCodec.decode(KnowScopeCodec.encode(emptyCollectionsScope)))
    }

    @Test
    fun `knowScopeCodec tolerates unknown fields and falls back on blank or malformed json`() {
        val tolerantRaw = """
            {
              "sources": ["SCREENSHOT", "photo", "unknown_source"],
              "time_window": "Evening",
              "places": ["家", "COMMUTE", "mars"],
              "can_read_text": true,
              "can_identify_people": false,
              "memory": "RECENT",
              "extra_version": 99,
              "future_note": "ignored"
            }
        """.trimIndent()

        val decoded = KnowScopeCodec.decode(tolerantRaw)
        assertEquals(
            KnowScope(
                sources = setOf(FactSource.SCREENSHOT, FactSource.PHOTO),
                timeWindow = TimeWindow.EVENING,
                places = setOf(PlaceScope.HOME, PlaceScope.COMMUTE),
                canReadText = true,
                canIdentifyPeople = false,
                memory = MemoryScope.RECENT
            ),
            decoded
        )

        val invalidCandidates = listOf(
            null,
            "",
            "   ",
            "{broken json",
            "[1, 2, 3]",
            """{"sources":["bad"],"places":["bad"],"time_window":"bad","memory":"bad"}"""
        )
        invalidCandidates.forEach { raw ->
            assertEquals(KnowScope(), KnowScopeCodec.decode(raw))
        }
    }

    @Test
    fun `observerRepository upsert getById and observeAll restore knowScope and all fields`() = runTest {
        val preset = sampleObserver(
            id = "obs_preset",
            name = "守夜人",
            relationship = ObserverRelationship.OBSERVE,
            isPreset = true,
            teasingDisabled = false,
            createdAt = BASE_TIMESTAMP,
            knowScope = KnowScope(
                sources = setOf(FactSource.PHOTO),
                timeWindow = TimeWindow.EVENING,
                places = setOf(PlaceScope.HOME),
                canReadText = false,
                canIdentifyPeople = false,
                memory = MemoryScope.TODAY
            )
        )
        val custom = sampleObserver(
            id = "obs_custom",
            name = "阿刺",
            relationship = ObserverRelationship.TEASE,
            addressUserAs = "阿明",
            selfReference = "本喵",
            tone = "直接、刻薄、结尾软一下",
            focus = "借口、重复习惯、截图里的字",
            taboo = "不提家人",
            sampleText = "你又买关东煮。",
            isPreset = false,
            teasingDisabled = true,
            createdAt = TIMESTAMP_SECOND,
            knowScope = KnowScope(
                sources = setOf(FactSource.PHOTO, FactSource.SCREENSHOT),
                timeWindow = TimeWindow.ALL,
                places = setOf(PlaceScope.ALL),
                canReadText = true,
                canIdentifyPeople = false,
                memory = MemoryScope.RECENT
            )
        )

        observerRepository.upsert(custom)
        observerRepository.upsert(preset)

        assertEquals(preset, observerRepository.getById("obs_preset"))
        assertEquals(custom, observerRepository.observeById("obs_custom").first())
        assertEquals(listOf("obs_preset", "obs_custom"), observerRepository.observeAll().first().map { it.id })
        assertEquals(listOf("obs_preset", "obs_custom"), observerRepository.getAll().map { it.id })
    }

    @Test
    fun `observerRepository upsertAll normalizes blank fields and supports empty list`() = runTest {
        val normalizedBlank = sampleObserver(
            id = "obs_blank_norm",
            name = "编号07",
            relationship = ObserverRelationship.RECORD,
            addressUserAs = "   ",
            selfReference = "   ",
            focus = " ",
            taboo = "",
            sampleText = "  ",
            isPreset = true,
            createdAt = TIMESTAMP_THIRD
        )

        observerRepository.upsertAll(emptyList())
        observerRepository.upsertAll(listOf(normalizedBlank))

        val fetched = checkNotNull(observerRepository.getById("obs_blank_norm"))
        assertEquals(Observer.DEFAULT_ADDRESS_USER_AS, fetched.addressUserAs)
        assertNull(fetched.selfReference)
        assertNull(fetched.focus)
        assertNull(fetched.taboo)
        assertNull(fetched.sampleText)
    }

    @Test
    fun `observerRepository setTeasingDisabled updates flag reactively`() = runTest {
        observerRepository.upsert(sampleObserver(id = "obs_tease", isPreset = false, teasingDisabled = false))
        assertFalse(checkNotNull(observerRepository.getById("obs_tease")).teasingDisabled)

        observerRepository.setTeasingDisabled("obs_tease", true)
        assertTrue(checkNotNull(observerRepository.getById("obs_tease")).teasingDisabled)
        assertTrue(checkNotNull(observerRepository.observeById("obs_tease").first()).teasingDisabled)

        observerRepository.setTeasingDisabled("obs_tease", false)
        assertFalse(checkNotNull(observerRepository.observeById("obs_tease").first()).teasingDisabled)
    }

    @Test
    fun `observerRepository deleteObserver clears observerId while keeping diary body and unknowns`() = runTest {
        val preset = sampleObserver(id = "obs_preset", isPreset = true, createdAt = BASE_TIMESTAMP)
        val custom = sampleObserver(id = "obs_custom", isPreset = false, createdAt = TIMESTAMP_SECOND)
        observerRepository.upsertAll(listOf(preset, custom))

        val customDiary = sampleDiary(
            id = "d_custom",
            localDate = "2026-12-10",
            title = "灯影下的塑料袋",
            bodyMd = "你回来的时候雨刚停，手里拎着便利店的袋子。",
            mood = DiaryMood.CALM,
            observerId = custom.id,
            perspective = Perspective.SECOND,
            unknowns = "不知道你在地铁站里和谁擦肩而过。",
            createdAt = BASE_TIMESTAMP
        )
        val presetDiary = sampleDiary(
            id = "d_preset",
            localDate = "2026-12-10",
            observerId = preset.id,
            perspective = Perspective.SECOND,
            unknowns = "不知道午休发生了什么。",
            createdAt = TIMESTAMP_SECOND
        )
        diaryRepository.saveDiaryWithAssets(
            customDiary,
            listOf(sampleAsset(id = "a_custom", diaryId = customDiary.id, hash = "hash-custom"))
        )
        diaryRepository.upsertDiary(presetDiary)

        currentTimeMillis = TIMESTAMP_THIRD
        observerRepository.deleteObserver(custom.id)
        observerRepository.deleteObserver("non_existent_observer")

        assertNull(observerRepository.getById(custom.id))
        assertEquals(listOf(preset.id), observerRepository.observeAll().first().map { it.id })
        assertEquals(listOf(preset.id), observerRepository.getAll().map { it.id })

        val preserved = checkNotNull(diaryRepository.getDiary(customDiary.id))
        assertNull(preserved.entry.observerId)
        assertEquals(customDiary.title, preserved.entry.title)
        assertEquals(customDiary.bodyMd, preserved.entry.bodyMd)
        assertEquals(customDiary.unknowns, preserved.entry.unknowns)
        assertEquals(Perspective.SECOND, preserved.entry.perspective)
        assertEquals(DiaryMood.CALM, preserved.entry.mood)
        assertEquals(listOf("a_custom"), preserved.assets.map { it.id })

        assertEquals(preset.id, diaryRepository.getDiary(presetDiary.id)?.entry?.observerId)
    }

    @Test
    fun `observerRepository deleteObserver throws for preset without deleting preset or clearing diaries`() = runTest {
        val preset = sampleObserver(id = "obs_preset", isPreset = true, createdAt = BASE_TIMESTAMP)
        observerRepository.upsert(preset)
        val presetDiary = sampleDiary(
            id = "d_preset",
            localDate = "2026-12-10",
            observerId = preset.id,
            perspective = Perspective.SECOND,
            unknowns = "不知道下午的会议内容。"
        )
        diaryRepository.upsertDiary(presetDiary)

        var thrown: IllegalArgumentException? = null
        try {
            observerRepository.deleteObserver(preset.id)
        } catch (error: IllegalArgumentException) {
            thrown = error
        }

        assertNotNull(thrown)
        assertNotNull(observerRepository.getById(preset.id))
        assertEquals(listOf(preset.id), observerRepository.observeAll().first().map { it.id })
        assertEquals(preset.id, diaryRepository.getDiary(presetDiary.id)?.entry?.observerId)
    }

    @Test
    fun `diaryRepository observeVersionGroup and observeDiariesByDate return multi version entries`() = runTest {
        val observerDiary = sampleDiary(
            id = "d_obs",
            localDate = "2026-12-10",
            observerId = "obs_watcher",
            perspective = Perspective.SECOND,
            unknowns = "不知道你午饭吃了什么。",
            sourceDiaryId = null,
            createdAt = BASE_TIMESTAMP
        )
        val firstPersonRewrite = sampleDiary(
            id = "d_first",
            localDate = "2026-12-10",
            observerId = null,
            perspective = Perspective.FIRST,
            unknowns = null,
            sourceDiaryId = "d_obs",
            createdAt = TIMESTAMP_SECOND
        )
        val sameDayIndependent = sampleDiary(
            id = "d_independent",
            localDate = "2026-12-10",
            perspective = Perspective.FIRST,
            sourceDiaryId = null,
            createdAt = TIMESTAMP_THIRD
        )
        val otherDayDiary = sampleDiary(
            id = "d_other_day",
            localDate = "2026-12-09",
            createdAt = TIMESTAMP_FOURTH
        )

        listOf(observerDiary, firstPersonRewrite, sameDayIndependent, otherDayDiary).forEach {
            diaryRepository.upsertDiary(it)
        }

        val fromRoot = diaryRepository.observeVersionGroup(diaryId = "d_obs", sourceDiaryId = null).first()
        val fromRewrite = diaryRepository.observeVersionGroup(diaryId = "d_first", sourceDiaryId = "d_obs").first()
        assertEquals(listOf("d_obs", "d_first"), fromRoot.map { it.entry.id })
        assertEquals(listOf("d_obs", "d_first"), fromRewrite.map { it.entry.id })

        val sameDay = diaryRepository.observeDiariesByDate("2026-12-10").first()
        assertEquals(listOf("d_independent", "d_first", "d_obs"), sameDay.map { it.entry.id })
    }

    @Test
    fun `diaryRepository getRecentDiaries and getAllDiaries filter seven day window and exclude deleted`() = runTest {
        val tooOld = sampleDiary(id = "d_old", localDate = "2026-12-01", createdAt = BASE_TIMESTAMP)
        val windowStart = sampleDiary(id = "d_boundary", localDate = "2026-12-04", createdAt = BASE_TIMESTAMP)
        val todayEarly = sampleDiary(id = "d_today_1", localDate = "2026-12-10", createdAt = BASE_TIMESTAMP)
        val todayLate = sampleDiary(id = "d_today_2", localDate = "2026-12-10", createdAt = TIMESTAMP_SECOND)
        val softDeleted = sampleDiary(
            id = "d_deleted",
            localDate = "2026-12-10",
            createdAt = TIMESTAMP_THIRD,
            deletedAt = TIMESTAMP_THIRD
        )

        listOf(tooOld, windowStart, todayEarly, todayLate, softDeleted).forEach {
            diaryRepository.upsertDiary(it)
        }

        val recent = diaryRepository.getRecentDiaries(sinceLocalDate = "2026-12-04")
        assertEquals(listOf("d_today_2", "d_today_1", "d_boundary"), recent.map { it.entry.id })

        val allActive = diaryRepository.getAllDiaries()
        assertEquals(listOf("d_today_2", "d_today_1", "d_boundary", "d_old"), allActive.map { it.entry.id })
    }

    private fun sampleObserver(
        id: String,
        name: String = "观测者-$id",
        relationship: ObserverRelationship = ObserverRelationship.OBSERVE,
        addressUserAs: String = Observer.DEFAULT_ADDRESS_USER_AS,
        selfReference: String? = "我",
        tone: String = "平静、短句、温柔",
        focus: String? = "天气、回家的路",
        taboo: String? = "不评价",
        sampleText: String? = "你回来的时候雨已经停了。",
        isPreset: Boolean = false,
        teasingDisabled: Boolean = false,
        createdAt: Long = BASE_TIMESTAMP,
        knowScope: KnowScope = KnowScope()
    ): Observer = Observer(
        id = id,
        name = name,
        identity = "一位安静观察日常的角色",
        relationship = relationship,
        addressUserAs = addressUserAs,
        selfReference = selfReference,
        tone = tone,
        focus = focus,
        taboo = taboo,
        knowScope = knowScope,
        sampleText = sampleText,
        isPreset = isPreset,
        teasingDisabled = teasingDisabled,
        createdAt = createdAt
    )

    private fun sampleDiary(
        id: String,
        localDate: String,
        title: String = "标题 $id",
        bodyMd: String = "今天傍晚在街角买了一杯热茶。",
        mood: DiaryMood? = DiaryMood.CALM,
        observerId: String? = null,
        perspective: Perspective = Perspective.FIRST,
        unknowns: String? = null,
        sourceDiaryId: String? = null,
        createdAt: Long = BASE_TIMESTAMP,
        deletedAt: Long? = null
    ): DiaryEntry = DiaryEntry(
        id = id,
        localDate = localDate,
        title = title,
        bodyMd = bodyMd,
        mood = mood,
        status = DiaryStatus.GENERATED,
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

    private fun sampleAsset(id: String, diaryId: String, hash: String): SourceAsset = SourceAsset(
        id = id,
        diaryId = diaryId,
        kind = AssetKind.PHOTO,
        uri = "content://media/external/images/media/$id",
        takenAt = BASE_TIMESTAMP,
        hash = hash
    )

    private companion object {
        const val BASE_TIMESTAMP = 1_765_000_000_000L
        const val TIMESTAMP_SECOND = 1_765_000_010_000L
        const val TIMESTAMP_THIRD = 1_765_000_020_000L
        const val TIMESTAMP_FOURTH = 1_765_000_030_000L
    }
}
