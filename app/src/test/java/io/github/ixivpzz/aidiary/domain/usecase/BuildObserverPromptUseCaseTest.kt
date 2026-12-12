package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.Fact
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.TimeWindow
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildObserverPromptUseCaseTest {
    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val targetDate = LocalDate.parse(TARGET_DATE)
    private val useCase = BuildObserverPromptUseCase(zoneIdProvider = { shanghaiZone })

    @Test
    fun `system prompt appends all seven sections in exact section 5 order`() {
        val observer = watchmanObserver()
        val facts = listOf(
            Fact(
                id = "f1",
                time = epochAt(hour = EVENING_HOUR, minute = MINUTE_05),
                place = "家门口",
                what = "拎着塑料袋上楼",
                source = FactSource.PHOTO,
                assetId = "a1"
            )
        )

        val bundle = useCase.build(
            observer = observer,
            filteredFacts = facts,
            targetLocalDate = TARGET_DATE,
            perspective = Perspective.SECOND
        )
        val systemPrompt = bundle.systemPrompt

        val sectionHeaders = listOf(
            "你是一个「观测者」，不是记录对象本人。",
            "【人称规则】",
            "【你是谁】",
            "【你的语气示例】",
            "【你能看见什么】",
            "【不知道的时候怎么写】",
            "【事实边界】",
            "【输出】"
        )
        val indices = sectionHeaders.map { header -> systemPrompt.indexOf(header) }
        indices.forEachIndexed { idx, position ->
            assertTrue("Missing section: ${sectionHeaders[idx]}", position >= 0)
            if (idx > 0) {
                assertTrue(
                    "Section order mismatch between ${sectionHeaders[idx - 1]} and ${sectionHeaders[idx]}",
                    indices[idx - 1] < position
                )
            }
        }

        DiaryMood.entries.forEach { mood ->
            assertTrue(systemPrompt.contains(mood.wireValue))
        }
        assertTrue(systemPrompt.contains("\"seen\""))
        assertTrue(systemPrompt.contains("\"unknowns\""))
        assertTrue(bundle.userPrompt.contains("2026年12月12日 周六"))
        assertTrue(bundle.userPrompt.contains("当前观测者：守夜人，可见事实共 1 条。"))
    }

    @Test
    fun `sample_text enters tone example section verbatim and blank sample uses fallback`() {
        val sample = "你回来的时候雨已经停了。伞还是那把，骨子歪着。你手里拎着一个塑料袋，看不清是什么。我没问。"
        val withSample = useCase.build(
            observer = watchmanObserver(sampleText = sample),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE
        ).systemPrompt

        val sampleHeaderIdx = withSample.indexOf("【你的语气示例】")
        val sampleIdx = withSample.indexOf(sample)
        val factsHeaderIdx = withSample.indexOf("【你能看见什么】")
        assertTrue(sampleHeaderIdx >= 0)
        assertTrue(sampleIdx > sampleHeaderIdx)
        assertTrue(sampleIdx < factsHeaderIdx)

        val withoutSample = useCase.build(
            observer = watchmanObserver(sampleText = "   "),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE
        ).systemPrompt
        assertTrue(withoutSample.contains("暂无示例，请严格遵循上面的身份、语气与禁忌"))
    }

    @Test
    fun `blank selfReference instructs omitting self pronoun while explicit selfReference names it`() {
        val unit07Prompt = useCase.build(
            observer = unit07Observer(selfReference = null),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE
        ).systemPrompt
        assertTrue(unit07Prompt.contains("2. 你自己不自称，直接省略主语（不要出现「我」）。"))
        assertFalse(unit07Prompt.contains("你自己称「"))

        val blankSelfPrompt = useCase.build(
            observer = unit07Observer(selfReference = "  "),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE
        ).systemPrompt
        assertTrue(blankSelfPrompt.contains("2. 你自己不自称，直接省略主语（不要出现「我」）。"))

        val watchmanPrompt = useCase.build(
            observer = watchmanObserver(selfReference = "我"),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE
        ).systemPrompt
        assertTrue(watchmanPrompt.contains("2. 你自己称「我」，或直接省略主语。"))
    }

    @Test
    fun `teasingDisabled downgrades tease relationship to companion and adds anti-tease taboo`() {
        val normalAci = useCase.build(
            observer = aciObserver(teasingDisabled = false),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE
        ).systemPrompt
        assertTrue(normalAci.contains("关系：调侃"))
        assertFalse(normalAci.contains("绝不调侃、挖苦、讽刺"))

        val softenedAci = useCase.build(
            observer = aciObserver(teasingDisabled = true),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE
        ).systemPrompt
        assertTrue(softenedAci.contains("关系：陪伴"))
        assertFalse(softenedAci.contains("关系：调侃"))
        assertTrue(softenedAci.contains("已关闭调侃，保持克制与友善"))
        assertTrue(softenedAci.contains("你绝不：不提家人，不攻击外貌，不碰收入；绝不调侃、挖苦、讽刺或居高临下地评价记录对象"))

        val noOriginalTaboo = useCase.build(
            observer = aciObserver(teasingDisabled = true, taboo = null),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE
        ).systemPrompt
        assertTrue(noOriginalTaboo.contains("你绝不：绝不调侃、挖苦、讽刺或居高临下地评价记录对象"))
    }

    @Test
    fun `formatFactsJson formats same-day HHmm cross-day MMdd HHmm and concise ocr excerpts only`() {
        val longSecretOcr = "购物小票敏感全单：" + "甲".repeat(LONG_OCR_REPEAT)
        val facts = listOf(
            Fact(
                id = "f-today",
                time = epochAt(daysAgo = 0L, hour = EVENING_HOUR, minute = MINUTE_05),
                place = "便利店",
                what = "买了关东煮，没要汤",
                source = FactSource.PHOTO,
                ocrText = null
            ),
            Fact(
                id = "f-short-ocr",
                time = epochAt(daysAgo = 0L, hour = EVENING_HOUR, minute = MINUTE_30),
                place = "门口",
                what = "拍下快递单",
                source = FactSource.SCREENSHOT,
                ocrText = "取件码 8-201"
            ),
            Fact(
                id = "f-past",
                time = epochAt(daysAgo = SEVEN_DAYS_AGO, hour = MORNING_HOUR, minute = MINUTE_30),
                place = null,
                what = "过往记录：周末出门买咖啡",
                source = FactSource.SCREENSHOT,
                ocrText = longSecretOcr
            )
        )

        val formatted = useCase.formatFactsJson(facts, TARGET_DATE)
        val array = Json.parseToJsonElement(formatted).jsonArray
        assertEquals(EXPECTED_FORMATTED_FACT_COUNT, array.size)

        val todayObj = array[0].jsonObject
        assertEquals("f-today", todayObj["id"]?.jsonPrimitive?.content)
        assertEquals("19:05", todayObj["time"]?.jsonPrimitive?.content)
        assertEquals("便利店", todayObj["place"]?.jsonPrimitive?.content)
        assertEquals("买了关东煮，没要汤", todayObj["what"]?.jsonPrimitive?.content)
        assertFalse(todayObj["what"]?.jsonPrimitive?.content.orEmpty().contains("画面文字摘录"))
        assertEquals("photo", todayObj["source"]?.jsonPrimitive?.content)

        val shortOcrObj = array[1].jsonObject
        assertEquals("19:30", shortOcrObj["time"]?.jsonPrimitive?.content)
        assertEquals("拍下快递单（画面文字摘录：取件码 8-201）", shortOcrObj["what"]?.jsonPrimitive?.content)

        val pastObj = array[2].jsonObject
        assertEquals("f-past", pastObj["id"]?.jsonPrimitive?.content)
        assertEquals("12-05 09:30", pastObj["time"]?.jsonPrimitive?.content)
        assertNull(pastObj["place"])
        val pastWhat = pastObj["what"]?.jsonPrimitive?.content.orEmpty()
        assertTrue(pastWhat.contains("画面文字摘录："))
        assertFalse(pastWhat.contains(longSecretOcr))
        val excerpt = pastWhat.substringAfter("画面文字摘录：").removeSuffix("）")
        assertEquals(ExtractFactsUseCase.MAX_OCR_SUMMARY_CHARS, excerpt.length)
        assertFalse(formatted.contains(longSecretOcr))
    }

    @Test
    fun `strictJsonRetry and perspectiveFixHint inject correction guidance into prompts`() {
        val bundle = useCase.build(
            observer = watchmanObserver(),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE,
            perspective = Perspective.SECOND,
            strictJsonRetry = true,
            perspectiveFixHint = "正文疑似用「我」代替了记录对象"
        )

        assertTrue(bundle.systemPrompt.contains("特别修正：正文疑似用「我」代替了记录对象"))
        assertTrue(bundle.systemPrompt.contains("上次返回未能通过格式或人称校验"))
        assertTrue(bundle.userPrompt.contains("再次提醒：严格输出单个合法 JSON 对象"))
    }

    @Test
    fun `voice directives user prompt persona lock attached images and temperature differ per observer`() {
        val watchmanBundle = useCase.build(
            observer = watchmanObserver(),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE,
            attachedImageCount = 2
        )
        assertTrue(watchmanBundle.systemPrompt.contains("风格执行："))
        assertTrue(watchmanBundle.systemPrompt.contains("克制短句"))
        assertTrue(watchmanBundle.systemPrompt.contains("附带了 2 张已按你可见范围筛选的照片"))
        assertTrue(watchmanBundle.systemPrompt.contains("不要读取或转述画面中的文字"))
        assertTrue(watchmanBundle.userPrompt.contains("人设锁定："))
        assertTrue(watchmanBundle.userPrompt.contains("平静、短句、偶尔温柔"))
        assertTrue(watchmanBundle.userPrompt.contains("附带 2 张"))

        val aciBundle = useCase.build(
            observer = aciObserver(teasingDisabled = false),
            filteredFacts = emptyList(),
            targetLocalDate = TARGET_DATE,
            attachedImageCount = 1
        )
        assertTrue(aciBundle.systemPrompt.contains("毒舌直球"))
        assertTrue(aciBundle.systemPrompt.contains("画面中真实可见的场景、物品、动作与清晰文字"))
        assertEquals(TEMP_TEASE, BuildObserverPromptUseCase.resolveTemperature(aciObserver(false)), TEMP_DELTA)
        assertEquals(TEMP_DEFAULT, BuildObserverPromptUseCase.resolveTemperature(aciObserver(true)), TEMP_DELTA)
        assertEquals(TEMP_RECORD, BuildObserverPromptUseCase.resolveTemperature(unit07Observer(null)), TEMP_DELTA)
    }

    private fun epochAt(daysAgo: Long = 0L, hour: Int, minute: Int): Long = targetDate
        .minusDays(daysAgo)
        .atTime(LocalTime.of(hour, minute))
        .atZone(shanghaiZone)
        .toInstant()
        .toEpochMilli()

    private fun watchmanObserver(selfReference: String? = "我", sampleText: String? = "你回来的时候雨已经停了。我没问。"): Observer =
        Observer(
            id = "obs-watchman",
            name = "守夜人",
            identity = "住在一楼的老门卫，见过你很多次，没说过几句话",
            relationship = ObserverRelationship.OBSERVE,
            addressUserAs = "你",
            selfReference = selfReference,
            tone = "平静、短句、偶尔温柔",
            focus = "天气、你回家的时间、你手上的东西",
            taboo = "不评价你的生活，不追问，不用感叹号",
            knowScope = KnowScope(
                sources = setOf(FactSource.PHOTO),
                timeWindow = TimeWindow.EVENING,
                places = setOf(PlaceScope.HOME),
                canReadText = false,
                canIdentifyPeople = false,
                memory = MemoryScope.TODAY
            ),
            sampleText = sampleText,
            isPreset = true,
            createdAt = 1L
        )

    private fun aciObserver(teasingDisabled: Boolean, taboo: String? = "不提家人，不攻击外貌，不碰收入"): Observer = Observer(
        id = "obs-aci",
        name = "阿刺",
        identity = "认识很多年的朋友，嘴上不饶人，但从不缺席",
        relationship = ObserverRelationship.TEASE,
        addressUserAs = "你",
        selfReference = "我",
        tone = "直接、刻薄、结尾会软一下",
        focus = "你的借口、重复的习惯、截图里的字",
        taboo = taboo,
        knowScope = KnowScope(
            sources = setOf(FactSource.PHOTO, FactSource.SCREENSHOT),
            timeWindow = TimeWindow.ALL,
            places = setOf(PlaceScope.ALL),
            canReadText = true,
            canIdentifyPeople = false,
            memory = MemoryScope.RECENT
        ),
        sampleText = "你又买关东煮。",
        isPreset = true,
        teasingDisabled = teasingDisabled,
        createdAt = 2L
    )

    private fun unit07Observer(selfReference: String?): Observer = Observer(
        id = "obs-07",
        name = "编号 07",
        identity = "负责归档你日常的记录程序，不参与，只登记",
        relationship = ObserverRelationship.RECORD,
        addressUserAs = "你",
        selfReference = selfReference,
        tone = "公文、冷静、零形容词",
        focus = "时间、地点、动作、频次",
        taboo = "不做情绪判断，不用比喻，不用感叹号",
        knowScope = KnowScope(
            sources = setOf(FactSource.PHOTO, FactSource.LOCATION),
            timeWindow = TimeWindow.ALL,
            places = setOf(PlaceScope.ALL),
            canReadText = false,
            canIdentifyPeople = true,
            memory = MemoryScope.ALL
        ),
        sampleText = "你于 08:12 抵达地铁站。",
        isPreset = true,
        createdAt = 3L
    )

    private companion object {
        const val TARGET_DATE = "2026-12-12"
        const val MORNING_HOUR = 9
        const val EVENING_HOUR = 19
        const val MINUTE_05 = 5
        const val MINUTE_30 = 30
        const val SEVEN_DAYS_AGO = 7L
        const val LONG_OCR_REPEAT = 120
        const val EXPECTED_FORMATTED_FACT_COUNT = 3
        const val TEMP_RECORD = 0.45
        const val TEMP_DEFAULT = 0.85
        const val TEMP_TEASE = 0.9
        const val TEMP_DELTA = 0.001
    }
}
