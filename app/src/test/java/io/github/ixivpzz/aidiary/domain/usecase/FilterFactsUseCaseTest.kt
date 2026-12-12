package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.Fact
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.TimeWindow
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterFactsUseCaseTest {
    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val targetDate = LocalDate.parse(TARGET_DATE)
    private val useCase = FilterFactsUseCase(zoneIdProvider = { shanghaiZone })

    private val watchmanScope = KnowScope(
        sources = setOf(FactSource.PHOTO),
        timeWindow = TimeWindow.EVENING,
        places = setOf(PlaceScope.HOME),
        canReadText = false,
        canIdentifyPeople = false,
        memory = MemoryScope.TODAY
    )

    private val aciScope = KnowScope(
        sources = setOf(FactSource.PHOTO, FactSource.SCREENSHOT),
        timeWindow = TimeWindow.ALL,
        places = setOf(PlaceScope.ALL),
        canReadText = true,
        canIdentifyPeople = false,
        memory = MemoryScope.RECENT
    )

    private val unit07Scope = KnowScope(
        sources = setOf(FactSource.PHOTO, FactSource.LOCATION),
        timeWindow = TimeWindow.ALL,
        places = setOf(PlaceScope.ALL),
        canReadText = false,
        canIdentifyPeople = true,
        memory = MemoryScope.ALL
    )

    @Test
    fun `watchman drops office place fact and reports PLACE_OUT_OF_SCOPE`() {
        val officeFact = fact(id = "f-office", place = "公司", hour = EVENING_HOUR)

        val filtered = useCase.filter(listOf(officeFact), watchmanScope, TARGET_DATE)
        assertTrue(filtered.isEmpty())

        val detailed = useCase.filterDetailed(listOf(officeFact), watchmanScope, TARGET_DATE)
        assertTrue(detailed.isEmpty)
        assertTrue(detailed.facts.isEmpty())
        assertEquals(1, detailed.totalInputCount)
        assertEquals(1, detailed.droppedCount)
        assertEquals(1, detailed.dropCounts[FactDropReason.PLACE_OUT_OF_SCOPE])

        val mixedPlaceFacts = listOf(
            fact(id = "f-null-place", place = null, hour = EVENING_HOUR),
            fact(id = "f-cafe", place = "咖啡馆", hour = EVENING_HOUR),
            fact(id = "f-community", place = "小区门口", hour = EVENING_HOUR)
        )
        val mixedResult = useCase.filterDetailed(mixedPlaceFacts, watchmanScope, TARGET_DATE)
        assertEquals(listOf("f-community"), mixedResult.facts.map { it.id })
        assertEquals(2, mixedResult.dropCounts[FactDropReason.PLACE_OUT_OF_SCOPE])
    }

    @Test
    fun `watchman keeps evening home photo and sets ocrText strictly to null`() {
        val eveningHomeFact = fact(
            id = "f-home-ocr",
            hour = EVENING_HOUR,
            minute = HALF_HOUR,
            place = "家",
            what = "傍晚回到家玄关",
            source = FactSource.PHOTO,
            ocrText = "购物清单"
        )

        val filtered = useCase.filter(listOf(eveningHomeFact), watchmanScope, TARGET_DATE)

        assertEquals(1, filtered.size)
        val kept = filtered.single()
        assertNull(kept.ocrText)
        assertEquals("f-home-ocr", kept.id)
        assertEquals("家", kept.place)
        assertEquals("傍晚回到家玄关", kept.what)
        assertEquals(FactSource.PHOTO, kept.source)
    }

    @Test
    fun `person identification keeps names for unit 07 and anonymizes for watchman and aci`() {
        val personFact = fact(
            id = "f-person",
            hour = EVENING_HOUR,
            place = "家",
            what = "和小林在楼下遇见，小林拎着热奶茶",
            source = FactSource.PHOTO,
            ocrText = "小林发来消息：到楼下了",
            personNames = listOf("小林")
        )

        val unit07Kept = useCase.filter(listOf(personFact), unit07Scope, TARGET_DATE)
        assertEquals(1, unit07Kept.size)
        assertEquals(listOf("小林"), unit07Kept.single().personNames)
        assertEquals("和小林在楼下遇见，小林拎着热奶茶", unit07Kept.single().what)
        assertNull(unit07Kept.single().ocrText)

        val watchmanKept = useCase.filter(listOf(personFact), watchmanScope, TARGET_DATE)
        assertEquals(1, watchmanKept.size)
        assertTrue(watchmanKept.single().personNames.isEmpty())
        assertEquals("和一个人在楼下遇见，一个人拎着热奶茶", watchmanKept.single().what)
        assertFalse(watchmanKept.single().what.contains("小林"))
        assertNull(watchmanKept.single().ocrText)

        val aciKept = useCase.filter(listOf(personFact), aciScope, TARGET_DATE)
        assertEquals(1, aciKept.size)
        assertTrue(aciKept.single().personNames.isEmpty())
        assertEquals("和一个人在楼下遇见，一个人拎着热奶茶", aciKept.single().what)
        assertEquals("一个人发来消息：到楼下了", aciKept.single().ocrText)
        assertFalse(aciKept.single().ocrText.orEmpty().contains("小林"))

        val overlappingFact = fact(
            id = "f-overlap",
            what = "小林今天没来",
            personNames = listOf("林", "小林")
        )
        val overlapKept = useCase.filter(listOf(overlappingFact), watchmanScope, TARGET_DATE)
        assertEquals("一个人今天没来", overlapKept.single().what)
    }

    @Test
    fun `memory scope enforces today recent seven day boundary and all history`() {
        val thirtyDaysAgo = fact(id = "f-30d", daysAgo = DAYS_OLD_HISTORY)
        val eightDaysAgo = fact(id = "f-8d", daysAgo = DAYS_OUTSIDE_RECENT)
        val sevenDaysAgo = fact(id = "f-7d", daysAgo = DAYS_RECENT_LIMIT)
        val yesterday = fact(id = "f-1d", daysAgo = 1L)
        val today = fact(id = "f-today", daysAgo = 0L)
        val tomorrow = fact(id = "f-future", daysAgo = -1L)

        val aciResult = useCase.filterDetailed(
            facts = listOf(eightDaysAgo, sevenDaysAgo, today, tomorrow),
            knowScope = aciScope,
            targetLocalDate = TARGET_DATE
        )
        assertEquals(listOf("f-7d", "f-today"), aciResult.facts.map { it.id })
        assertEquals(2, aciResult.dropCounts[FactDropReason.MEMORY_OUT_OF_SCOPE])

        val watchmanPastOnly = useCase.filterDetailed(
            facts = listOf(sevenDaysAgo, yesterday),
            knowScope = watchmanScope,
            targetLocalDate = TARGET_DATE
        )
        assertTrue(watchmanPastOnly.isEmpty)
        assertEquals(2, watchmanPastOnly.dropCounts[FactDropReason.MEMORY_OUT_OF_SCOPE])

        val watchmanMixed = useCase.filter(
            facts = listOf(sevenDaysAgo, yesterday, today),
            knowScope = watchmanScope,
            targetLocalDate = TARGET_DATE
        )
        assertEquals(listOf("f-today"), watchmanMixed.map { it.id })

        val unit07Result = useCase.filterDetailed(
            facts = listOf(thirtyDaysAgo, sevenDaysAgo, today, tomorrow),
            knowScope = unit07Scope,
            targetLocalDate = TARGET_DATE
        )
        assertEquals(listOf("f-30d", "f-7d", "f-today"), unit07Result.facts.map { it.id })
        assertEquals(1, unit07Result.dropCounts[FactDropReason.MEMORY_OUT_OF_SCOPE])
    }

    @Test
    fun `all filtered out returns empty result with accurate dimension drop counts`() {
        val inputs = listOf(
            fact(id = "f-src-1", source = FactSource.SCREENSHOT, hour = EVENING_HOUR, place = "家", daysAgo = 0L),
            fact(id = "f-src-2", source = FactSource.NOTE, hour = MORNING_SAMPLE_HOUR, place = "公司", daysAgo = 1L),
            fact(id = "f-time", source = FactSource.PHOTO, hour = MORNING_SAMPLE_HOUR, place = "家", daysAgo = 0L),
            fact(id = "f-place", source = FactSource.PHOTO, hour = EVENING_HOUR, place = "公司", daysAgo = 0L),
            fact(id = "f-memory", source = FactSource.PHOTO, hour = EVENING_HOUR, place = "家", daysAgo = 1L)
        )

        assertEquals(emptyList<Fact>(), useCase.filter(inputs, watchmanScope, TARGET_DATE))

        val detailed = useCase.filterDetailed(inputs, watchmanScope, TARGET_DATE)
        assertTrue(detailed.isEmpty)
        assertTrue(detailed.facts.isEmpty())
        assertEquals(inputs.size, detailed.totalInputCount)
        assertEquals(detailed.totalInputCount, detailed.droppedCount)
        assertEquals(
            mapOf(
                FactDropReason.SOURCE_OUT_OF_SCOPE to 2,
                FactDropReason.TIME_WINDOW_OUT_OF_SCOPE to 1,
                FactDropReason.PLACE_OUT_OF_SCOPE to 1,
                FactDropReason.MEMORY_OUT_OF_SCOPE to 1
            ),
            detailed.dropCounts
        )

        val emptyInput = useCase.filterDetailed(emptyList(), watchmanScope, TARGET_DATE)
        assertTrue(emptyInput.isEmpty)
        assertEquals(0, emptyInput.totalInputCount)
        assertEquals(0, emptyInput.droppedCount)
        assertTrue(emptyInput.dropCounts.isEmpty())
    }

    @Test
    fun `time window boundaries cover all five windows including overnight night range`() {
        for (hour in 0..MAX_HOUR_OF_DAY) {
            assertTrue(FilterFactsUseCase.matchesTimeWindow(hour, TimeWindow.ALL))
            assertEquals(
                hour in MORNING_START..MORNING_END,
                FilterFactsUseCase.matchesTimeWindow(hour, TimeWindow.MORNING)
            )
            assertEquals(
                hour in AFTERNOON_START..AFTERNOON_END,
                FilterFactsUseCase.matchesTimeWindow(hour, TimeWindow.AFTERNOON)
            )
            assertEquals(
                hour in EVENING_START..EVENING_END,
                FilterFactsUseCase.matchesTimeWindow(hour, TimeWindow.EVENING)
            )
            assertEquals(
                hour >= NIGHT_START || hour <= NIGHT_END,
                FilterFactsUseCase.matchesTimeWindow(hour, TimeWindow.NIGHT)
            )
        }

        val nightScope = KnowScope(
            sources = setOf(FactSource.PHOTO),
            timeWindow = TimeWindow.NIGHT,
            places = setOf(PlaceScope.ALL),
            memory = MemoryScope.TODAY
        )
        val boundaryFacts = listOf(
            fact(id = "h0", hour = 0, minute = 0),
            fact(id = "h4-59", hour = NIGHT_END, minute = END_OF_MINUTE),
            fact(id = "h5-00", hour = MORNING_START, minute = 0),
            fact(id = "h21-59", hour = EVENING_END, minute = END_OF_MINUTE),
            fact(id = "h22-00", hour = NIGHT_START, minute = 0),
            fact(id = "h23-59", hour = MAX_HOUR_OF_DAY, minute = END_OF_MINUTE)
        )
        val keptNight = useCase.filter(boundaryFacts, nightScope, TARGET_DATE)
        assertEquals(listOf("h0", "h4-59", "h22-00", "h23-59"), keptNight.map { it.id })
    }

    @Test
    fun `filter sorts kept facts ascending by time and classifies place keywords`() {
        val unsortedFacts = listOf(
            fact(id = "late", hour = EVENING_END, minute = MINUTE_10, place = "客厅"),
            fact(id = "early", hour = EVENING_START, minute = MORNING_START, place = "家"),
            fact(id = "mid", hour = EVENING_HOUR, minute = HALF_HOUR, place = "楼下")
        )

        val sorted = useCase.filter(unsortedFacts, watchmanScope, TARGET_DATE)
        assertEquals(listOf("early", "mid", "late"), sorted.map { it.id })

        assertEquals(PlaceScope.HOME, FilterFactsUseCase.classifyPlace("home"))
        assertEquals(PlaceScope.HOME, FilterFactsUseCase.classifyPlace("卧室阳台"))
        assertEquals(PlaceScope.COMMUTE, FilterFactsUseCase.classifyPlace("地铁站"))
        assertEquals(PlaceScope.OFFICE, FilterFactsUseCase.classifyPlace("办公室工位"))
        assertNull(FilterFactsUseCase.classifyPlace("未知森林"))
        assertTrue(FilterFactsUseCase.matchesPlaceScope("地铁站", setOf(PlaceScope.COMMUTE)))
        assertFalse(FilterFactsUseCase.matchesPlaceScope("办公室", setOf(PlaceScope.HOME)))
    }

    private fun epochMillis(daysAgo: Long = 0L, hour: Int = EVENING_HOUR, minute: Int = 0): Long = targetDate
        .minusDays(daysAgo)
        .atTime(LocalTime.of(hour, minute))
        .atZone(shanghaiZone)
        .toInstant()
        .toEpochMilli()

    private fun fact(
        id: String = "f1",
        daysAgo: Long = 0L,
        hour: Int = EVENING_HOUR,
        minute: Int = 0,
        place: String? = "家",
        what: String = "回到家里放下包",
        source: FactSource = FactSource.PHOTO,
        ocrText: String? = null,
        personNames: List<String> = emptyList(),
        assetId: String? = "a1"
    ): Fact = Fact(
        id = id,
        time = epochMillis(daysAgo = daysAgo, hour = hour, minute = minute),
        place = place,
        what = what,
        source = source,
        ocrText = ocrText,
        personNames = personNames,
        assetId = assetId
    )

    private companion object {
        const val TARGET_DATE = "2026-12-12"
        const val MORNING_START = 5
        const val MORNING_END = 11
        const val AFTERNOON_START = 12
        const val AFTERNOON_END = 16
        const val EVENING_START = 17
        const val EVENING_HOUR = 19
        const val EVENING_END = 21
        const val NIGHT_START = 22
        const val NIGHT_END = 4
        const val MAX_HOUR_OF_DAY = 23
        const val MORNING_SAMPLE_HOUR = 10
        const val MINUTE_10 = 10
        const val HALF_HOUR = 30
        const val END_OF_MINUTE = 59
        const val DAYS_RECENT_LIMIT = 7L
        const val DAYS_OUTSIDE_RECENT = 8L
        const val DAYS_OLD_HISTORY = 30L
    }
}
