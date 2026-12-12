package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.model.TimeWindow
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractFactsUseCaseTest {
    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val targetDate = LocalDate.parse(TARGET_DATE)
    private val extractUseCase = ExtractFactsUseCase(zoneIdProvider = { shanghaiZone })
    private val filterUseCase = FilterFactsUseCase(zoneIdProvider = { shanghaiZone })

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
    fun `extract maps photo and screenshot kinds orders by takenAt and uses fallback time`() {
        val assets = listOf(
            sampleAsset(id = "a-null", kind = AssetKind.PHOTO, takenAt = null, caption = null),
            sampleAsset(
                id = "a-shot",
                kind = AssetKind.SCREENSHOT,
                takenAt = epochAt(hour = AFTERNOON_HOUR, minute = MINUTE_10),
                caption = null
            ),
            sampleAsset(
                id = "a-photo",
                kind = AssetKind.PHOTO,
                takenAt = epochAt(hour = MORNING_HOUR, minute = MINUTE_15),
                caption = "  清晨窗台的光  "
            )
        )

        val facts = extractUseCase.extract(
            localDate = TARGET_DATE,
            assets = assets,
            defaultPlace = "   "
        )

        assertEquals(listOf("f1", "f2", "f3"), facts.map { it.id })
        assertEquals(listOf("a-photo", "a-shot", "a-null"), facts.map { it.assetId })
        assertEquals(
            listOf(FactSource.PHOTO, FactSource.SCREENSHOT, FactSource.PHOTO),
            facts.map { it.source }
        )
        assertEquals(
            listOf("清晨窗台的光", "保存了一张屏幕截图", "拍下了一张照片"),
            facts.map { it.what }
        )
        assertTrue(facts.all { it.place == null })
        assertEquals(epochAt(hour = FALLBACK_HOUR, minute = 0), facts.last().time)
    }

    @Test
    fun `extract emits location fact only when both lat and lng exist`() {
        val photoTime = epochAt(hour = MORNING_WORK_HOUR, minute = MINUTE_30)
        val assets = listOf(
            sampleAsset(
                id = "a-gps",
                kind = AssetKind.PHOTO,
                takenAt = photoTime,
                lat = TEST_LAT,
                lng = TEST_LNG
            ),
            sampleAsset(
                id = "a-lat-only",
                kind = AssetKind.PHOTO,
                takenAt = photoTime + 1,
                lat = TEST_LAT,
                lng = null
            ),
            sampleAsset(
                id = "a-lng-only",
                kind = AssetKind.SCREENSHOT,
                takenAt = photoTime + 2,
                lat = null,
                lng = TEST_LNG
            )
        )

        val withoutPlace = extractUseCase.extract(localDate = TARGET_DATE, assets = assets)
        assertEquals(EXPECTED_LOCATION_FACT_COUNT, withoutPlace.size)
        assertEquals(
            listOf(FactSource.PHOTO, FactSource.LOCATION, FactSource.PHOTO, FactSource.SCREENSHOT),
            withoutPlace.map { it.source }
        )
        val locationFact = withoutPlace[1]
        assertEquals("a-gps", locationFact.assetId)
        assertEquals(photoTime, locationFact.time)
        assertEquals("31.23, 121.47", locationFact.place)
        assertEquals("位置记录（约 31.23, 121.47）", locationFact.what)

        val withPlace = extractUseCase.extract(
            localDate = TARGET_DATE,
            assets = listOf(assets.first()),
            defaultPlace = " 地铁站 "
        )
        assertEquals(2, withPlace.size)
        assertEquals("地铁站", withPlace[1].place)
        assertEquals("位置记录（约 31.23, 121.47）", withPlace[1].what)
    }

    @Test
    fun `extract folds and truncates long ocrText to 80 chars without leaking into what`() {
        val longOcr = "秘密账单：\n  项目一\t金额待核对 " + "甲".repeat(OCR_PAD_COUNT)
        val assets = listOf(
            sampleAsset(
                id = "a-long-ocr",
                kind = AssetKind.SCREENSHOT,
                takenAt = epochAt(hour = EVENING_HOUR, minute = 0),
                caption = null,
                ocrText = longOcr
            ),
            sampleAsset(
                id = "a-short-ocr",
                kind = AssetKind.PHOTO,
                takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_10),
                caption = "桌角便签",
                ocrText = "短文\n  记录"
            ),
            sampleAsset(
                id = "a-blank-ocr",
                kind = AssetKind.PHOTO,
                takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_20),
                caption = null,
                ocrText = "  \n\t "
            )
        )

        val facts = extractUseCase.extract(localDate = TARGET_DATE, assets = assets)

        assertEquals(3, facts.size)
        val longFact = facts[0]
        val ocr = longFact.ocrText
        assertNotNull(ocr)
        assertTrue(ocr!!.endsWith("…"))
        assertEquals(ExtractFactsUseCase.MAX_OCR_SUMMARY_CHARS, ocr.removeSuffix("…").length)
        assertFalse(ocr.contains("\n"))
        assertFalse(ocr.contains("\t"))
        assertTrue(ocr.startsWith("秘密账单： 项目一 金额待核对 甲"))
        assertEquals("保存了一张屏幕截图", longFact.what)
        assertFalse(longFact.what.contains("秘密"))
        assertFalse(longFact.what.contains("项目一"))

        assertEquals("短文 记录", facts[1].ocrText)
        assertEquals("桌角便签", facts[1].what)
        assertNull(facts[2].ocrText)
    }

    @Test
    fun `extract converts userHint to note fact and ignores blank hints`() {
        val facts = extractUseCase.extract(
            localDate = TARGET_DATE,
            assets = emptyList(),
            userHint = "  今天下班前把方案发给了同事\n顺便买了热美式  ",
            defaultPlace = " 公司 "
        )

        assertEquals(1, facts.size)
        val noteFact = facts.single()
        assertEquals(FactSource.NOTE, noteFact.source)
        assertEquals("公司", noteFact.place)
        assertEquals(epochAt(hour = FALLBACK_HOUR, minute = 0), noteFact.time)
        assertEquals("今天下班前把方案发给了同事 顺便买了热美式", noteFact.what)
        assertNull(noteFact.assetId)

        val longHintFacts = extractUseCase.extract(
            localDate = TARGET_DATE,
            assets = emptyList(),
            userHint = "记录\n" + "乙".repeat(LONG_HINT_PAD)
        )
        val cappedWhat = longHintFacts.single().what
        assertTrue(cappedWhat.endsWith("…"))
        assertEquals(ExtractFactsUseCase.MAX_NOTE_SUMMARY_CHARS, cappedWhat.removeSuffix("…").length)

        val blankHintFacts = extractUseCase.extract(
            localDate = TARGET_DATE,
            assets = emptyList(),
            userHint = "  \n\t  "
        )
        assertTrue(blankHintFacts.isEmpty())
    }

    @Test
    fun `extract converts historical diaries excluding target date and capping at limit`() {
        val sameDayDiary = sampleDiary(id = "d-today", date = TARGET_DATE, title = "今日草稿", body = "不应出现")
        val pastDiaries = (1..EXPECTED_HISTORY_DAY_COUNT).reversed().map { offset ->
            val pastDate = targetDate.minusDays(offset.toLong()).toString()
            when (offset) {
                1 -> sampleDiary(id = "d-$offset", date = pastDate, title = "标题$offset", body = "# 第一行重点\n第二行")
                2 -> sampleDiary(id = "d-$offset", date = pastDate, title = "夜跑", body = "夜跑")
                else -> sampleDiary(id = "d-$offset", date = pastDate, title = "标题$offset", body = "正文$offset")
            }
        }

        val facts = extractUseCase.extract(
            localDate = TARGET_DATE,
            assets = emptyList(),
            historicalDiaries = listOf(sameDayDiary) + pastDiaries
        )

        val oldestExcludedDate = targetDate.minusDays(EXPECTED_HISTORY_DAY_COUNT.toLong()).toString()
        assertEquals(ExtractFactsUseCase.MAX_HISTORICAL_DIARY_FACTS, facts.size)
        assertTrue(facts.none { it.what.contains(TARGET_DATE) || it.what.contains("今日草稿") })
        assertTrue(facts.none { it.what.contains(oldestExcludedDate) })
        assertTrue(facts.first().what.startsWith("过往记录（${targetDate.minusDays(1L)}）："))
        assertEquals("过往记录（${targetDate.minusDays(1L)}）：标题1：第一行重点", facts.first().what)
        assertEquals("过往记录（${targetDate.minusDays(2L)}）：夜跑", facts[1].what)
        assertTrue(facts.all { it.source == FactSource.PHOTO && it.place == null && it.ocrText == null })

        val blankDiary = sampleDiary(id = "d-blank", date = "2026-11-01", title = "   ", body = "  \n  ")
        val blankFacts = extractUseCase.extract(
            localDate = TARGET_DATE,
            assets = emptyList(),
            historicalDiaries = listOf(blankDiary)
        )
        assertTrue(blankFacts.isEmpty())
    }

    @Test
    fun `extract chained with filterFactsUseCase enforces three preset scopes accurately`() {
        val officePhoto = sampleAsset(
            id = "office-photo",
            kind = AssetKind.PHOTO,
            takenAt = epochAt(hour = MORNING_WORK_HOUR, minute = MINUTE_30),
            lat = TEST_LAT,
            lng = TEST_LNG,
            caption = "上午在公司开会",
            ocrText = "季度汇报PPT"
        )
        val homePhoto = sampleAsset(
            id = "home-photo",
            kind = AssetKind.PHOTO,
            takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_20),
            lat = HOME_LAT,
            lng = HOME_LNG,
            caption = "傍晚回到家门口",
            ocrText = "门牌 302"
        )
        val homeScreenshot = sampleAsset(
            id = "home-screenshot",
            kind = AssetKind.SCREENSHOT,
            takenAt = epochAt(hour = EVENING_HOUR, minute = MINUTE_35),
            caption = "晚餐采购清单",
            ocrText = "购物清单：萝卜、魔芋"
        )

        val officeFacts = extractUseCase.extract(TARGET_DATE, listOf(officePhoto), defaultPlace = "公司")
        val homeFacts = extractUseCase.extract(TARGET_DATE, listOf(homePhoto, homeScreenshot), defaultPlace = "家")
        val allDayFacts = officeFacts + homeFacts

        val watchmanFacts = filterUseCase.filter(allDayFacts, watchmanScope, TARGET_DATE)
        assertEquals(1, watchmanFacts.size)
        assertEquals("home-photo", watchmanFacts.single().assetId)
        assertEquals(FactSource.PHOTO, watchmanFacts.single().source)
        assertEquals("家", watchmanFacts.single().place)
        assertNull(watchmanFacts.single().ocrText)

        val aciFacts = filterUseCase.filter(allDayFacts, aciScope, TARGET_DATE)
        assertEquals(
            listOf(
                "office-photo" to FactSource.PHOTO,
                "home-photo" to FactSource.PHOTO,
                "home-screenshot" to FactSource.SCREENSHOT
            ),
            aciFacts.map { it.assetId to it.source }
        )
        assertEquals(listOf("季度汇报PPT", "门牌 302", "购物清单：萝卜、魔芋"), aciFacts.map { it.ocrText })

        val unit07Facts = filterUseCase.filter(allDayFacts, unit07Scope, TARGET_DATE)
        assertEquals(EXPECTED_UNIT07_COUNT, unit07Facts.size)
        assertEquals(
            listOf(
                "office-photo" to FactSource.PHOTO,
                "office-photo" to FactSource.LOCATION,
                "home-photo" to FactSource.PHOTO,
                "home-photo" to FactSource.LOCATION
            ),
            unit07Facts.map { it.assetId to it.source }
        )
        assertTrue(unit07Facts.all { it.ocrText == null })
    }

    private fun epochAt(hour: Int, minute: Int): Long = targetDate
        .atTime(LocalTime.of(hour, minute))
        .atZone(shanghaiZone)
        .toInstant()
        .toEpochMilli()

    private fun sampleAsset(
        id: String,
        kind: AssetKind,
        takenAt: Long? = null,
        lat: Double? = null,
        lng: Double? = null,
        caption: String? = null,
        ocrText: String? = null
    ): SourceAsset = SourceAsset(
        id = id,
        diaryId = "d-target",
        kind = kind,
        uri = "content://media/$id",
        takenAt = takenAt,
        lat = lat,
        lng = lng,
        ocrText = ocrText,
        caption = caption
    )

    private fun sampleDiary(id: String, date: String, title: String?, body: String): DiaryWithAssets = DiaryWithAssets(
        entry = DiaryEntry(
            id = id,
            localDate = date,
            title = title,
            bodyMd = body,
            mood = DiaryMood.CALM,
            status = DiaryStatus.GENERATED,
            model = "deepseek-chat",
            promptVersion = 1,
            createdAt = 1L,
            updatedAt = 1L
        ),
        assets = emptyList()
    )

    private companion object {
        const val TARGET_DATE = "2026-12-12"
        const val MORNING_HOUR = 9
        const val MORNING_WORK_HOUR = 10
        const val AFTERNOON_HOUR = 14
        const val FALLBACK_HOUR = 18
        const val EVENING_HOUR = 19
        const val MINUTE_10 = 10
        const val MINUTE_15 = 15
        const val MINUTE_20 = 20
        const val MINUTE_30 = 30
        const val MINUTE_35 = 35
        const val EXPECTED_LOCATION_FACT_COUNT = 4
        const val EXPECTED_UNIT07_COUNT = 4
        const val EXPECTED_HISTORY_DAY_COUNT = 11
        const val OCR_PAD_COUNT = 80
        const val LONG_HINT_PAD = 130
        const val TEST_LAT = 31.23456
        const val TEST_LNG = 121.47321
        const val HOME_LAT = 31.20111
        const val HOME_LNG = 121.43222
    }
}
