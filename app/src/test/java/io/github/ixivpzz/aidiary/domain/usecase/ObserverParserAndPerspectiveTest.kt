package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.SeenFactReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObserverParserAndPerspectiveTest {
    private val parser = ObserverResponseParser()
    private val checker = PerspectiveSelfChecker()
    private val validFactIds = setOf("f1", "f2")

    @Test
    fun `parser parses clean json and strips markdown fence with surrounding prose`() {
        val cleanJson = """
            {
              "title": "雨停的楼道",
              "body_md": "你回来的时候雨已经停了。伞还是那把，骨子歪着。我没问。",
              "mood": "calm",
              "seen": [{"fact_id": "f1", "how": "楼道灯下看见你收伞"}],
              "unknowns": "不知道塑料袋里装着什么。"
            }
        """.trimIndent()

        val cleanResult = parser.parse(cleanJson, validFactIds)
        assertTrue(cleanResult.isSuccess)
        val clean = cleanResult.getOrThrow()
        assertEquals("雨停的楼道", clean.title)
        assertEquals(DiaryMood.CALM, clean.mood)
        assertEquals(listOf(SeenFactReference("f1", "楼道灯下看见你收伞")), clean.seen)
        assertEquals("不知道塑料袋里装着什么。", clean.unknowns)

        val fencedWithChatter = """
            下面是按照要求整理的观测记录：
            ```json
            {
              "title": "便利店的夜灯",
              "body_md": "你拎着关东煮经过，门口灯牌写着 {营业中}。",
              "mood": "HAPPY",
              "seen": [{"fact_id": "f2", "how": "看到便利店门口的暖光"}],
              "unknowns": "没看见你今天和谁吃了午饭。"
            }
            ```
            希望这段记录符合你的期待。
        """.trimIndent()

        val fencedResult = parser.parse(fencedWithChatter, validFactIds)
        assertTrue(fencedResult.isSuccess)
        val fenced = fencedResult.getOrThrow()
        assertEquals("便利店的夜灯", fenced.title)
        assertEquals(DiaryMood.HAPPY, fenced.mood)
        assertTrue(fenced.bodyMd.contains("{营业中}"))
        assertEquals("没看见你今天和谁吃了午饭。", fenced.unknowns)
    }

    @Test
    fun `parser strictly filters seen fact_id by validFactIds and removes fabricated ids`() {
        val raw = """
            {
              "title": "门口的一分钟",
              "body_md": "你在门前站了一会儿才拿钥匙。",
              "mood": "unknown_mood",
              "seen": [
                {"fact_id": " f1 ", "how": " 看见你站在门口 "},
                {"fact_id": "hallucinated-99", "how": "模型编造的办公室会议"},
                {"fact_id": "   ", "how": "空白 ID"},
                {"fact_id": "f1", "how": "重复引用应去重"},
                {"fact_id": "f2", "how": "看见袋子里的热饮"}
              ],
              "unknowns": "不知道你为何在门口停留。"
            }
        """.trimIndent()

        val result = parser.parse(raw, validFactIds)
        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals(DiaryMood.NEUTRAL, parsed.mood)
        assertEquals(
            listOf(
                SeenFactReference("f1", "看见你站在门口"),
                SeenFactReference("f2", "看见袋子里的热饮")
            ),
            parsed.seen
        )
    }

    @Test
    fun `parser fails strictly when unknowns is missing null or blank`() {
        val missingUnknowns = """
            {
              "title": "缺失留白",
              "body_md": "你回来的时候雨停了。",
              "mood": "calm",
              "seen": [{"fact_id": "f1", "how": "看到雨伞"}]
            }
        """.trimIndent()
        val nullUnknowns = """
            {
              "title": "空留白",
              "body_md": "你回来的时候雨停了。",
              "mood": "calm",
              "seen": [],
              "unknowns": null
            }
        """.trimIndent()
        val blankUnknowns = """
            {
              "title": "空白留白",
              "body_md": "你回来的时候雨停了。",
              "mood": "calm",
              "seen": [],
              "unknowns": "   \n  "
            }
        """.trimIndent()

        assertTrue(parser.parse(missingUnknowns, validFactIds).isFailure)
        assertTrue(parser.parse(nullUnknowns, validFactIds).isFailure)
        assertTrue(parser.parse(blankUnknowns, validFactIds).isFailure)
    }

    @Test
    fun `parser fails on empty body_md or invalid json`() {
        val blankBody = """
            {
              "title": "空正文",
              "body_md": "   \n ",
              "mood": "calm",
              "unknowns": "没看见白天发生了什么。"
            }
        """.trimIndent()
        val missingBody = """
            {
              "title": "缺正文",
              "mood": "calm",
              "unknowns": "没看见白天发生了什么。"
            }
        """.trimIndent()

        assertTrue(parser.parse(blankBody, validFactIds).isFailure)
        assertTrue(parser.parse(missingBody, validFactIds).isFailure)
        assertTrue(parser.parse("今天雨停了，但是模型没有返回 JSON。", validFactIds).isFailure)
        assertTrue(parser.parse("""{"title":"broken""", validFactIds).isFailure)
        assertTrue(parser.parse("", validFactIds).isFailure)
    }

    @Test
    fun `checker passes standard second-person watchman prose with selfRef and unknowns`() {
        val watchman = createObserver(selfReference = "我")
        val body = "你回来的时候雨已经停了。伞还是那把，骨子歪着。你手里拎着一个塑料袋，看不清是什么。我没问。"

        val result = checker.check(
            bodyMd = body,
            unknowns = "不知道塑料袋里装着什么，也没看见你白天去了哪里。",
            observer = watchman,
            perspective = Perspective.SECOND
        )

        assertTrue(result.passed)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun `checker flags first-person pronoun when observer omits selfReference or uses other selfRef`() {
        val unit07 = createObserver(id = "obs-07", name = "编号 07", selfReference = null)
        val unit07Violation = checker.check(
            bodyMd = "你于 19:05 购入关东煮。我已将此记录归档。",
            unknowns = "未记录购入原因。",
            observer = unit07,
            perspective = Perspective.SECOND
        )
        assertFalse(unit07Violation.passed)
        assertTrue(unit07Violation.violations.any { it.contains("省略自称") })

        val unit07Clean = checker.check(
            bodyMd = "你于 19:05 购入关东煮，未取汤汁。",
            unknowns = "未登记午间行程。",
            observer = unit07,
            perspective = Perspective.SECOND
        )
        assertTrue(unit07Clean.passed)

        val customSelf = createObserver(id = "obs-cat", name = "黑猫", selfReference = "本喵")
        val catViolation = checker.check(
            bodyMd = "你刚回到家，我蹲在门垫上看你换鞋。",
            unknowns = "不知道你带回来的袋子里是不是鱼干。",
            observer = customSelf,
            perspective = Perspective.SECOND
        )
        assertFalse(catViolation.passed)
        assertTrue(catViolation.violations.any { it.contains("本喵") })
    }

    @Test
    fun `checker detects user-acting first person third person missing address and blank unknowns`() {
        val watchman = createObserver(selfReference = "我")

        val slippedFirstPerson = checker.check(
            bodyMd = "雨停之后，我今天买了关东煮才慢慢走上楼，你也拎着包回来了。",
            unknowns = "没看见白天发生的事。",
            observer = watchman,
            perspective = Perspective.SECOND
        )
        assertFalse(slippedFirstPerson.passed)
        assertTrue(slippedFirstPerson.violations.any { it.contains("代替了记录对象") })

        val thirdPersonSlip = checker.check(
            bodyMd = "天黑以后，他今天回家比平时晚了半小时，你站在楼梯口停了一下。",
            unknowns = "没看见加班的内容。",
            observer = watchman,
            perspective = Perspective.SECOND
        )
        assertFalse(thirdPersonSlip.passed)
        assertTrue(thirdPersonSlip.violations.any { it.contains("他/她") })

        val missingAddress = checker.check(
            bodyMd = "天黑之后雨才停下来，门卫室的灯一直亮着。我没看见里面发生了什么。",
            unknowns = "不知道屋里什么时候开灯。",
            observer = watchman,
            perspective = Perspective.SECOND
        )
        assertFalse(missingAddress.passed)
        assertTrue(missingAddress.violations.any { it.contains("称呼「你」") })

        val missingUnknowns = checker.check(
            bodyMd = "你回来的时候雨已经停了，我没问。",
            unknowns = "   ",
            observer = watchman,
            perspective = Perspective.SECOND
        )
        assertFalse(missingUnknowns.passed)
        assertTrue(missingUnknowns.violations.any { it.contains("unknowns") })
    }

    @Test
    fun `checker ignores quoted dialogue pronouns without false positives`() {
        val watchman = createObserver(selfReference = "我")
        val bodyWithChineseQuotes = "你在楼道门口停了停，小声自言自语「我今天很累」。我没问发生了什么，只看你上了楼。"

        val chineseQuoteResult = checker.check(
            bodyMd = bodyWithChineseQuotes,
            unknowns = "不知道是什么事让你这么累。",
            observer = watchman,
            perspective = Perspective.SECOND
        )
        assertTrue(chineseQuoteResult.passed)
        assertTrue(chineseQuoteResult.violations.isEmpty())

        val unit07 = createObserver(id = "obs-07", name = "编号 07", selfReference = null)
        val unit07Quoted = checker.check(
            bodyMd = "你对着手机语音回复“我今天加班，先不回去了”。随后你走进便利店。",
            unknowns = "未采集到语音完整上下文。",
            observer = unit07,
            perspective = Perspective.SECOND
        )
        assertTrue(unit07Quoted.passed)
    }

    @Test
    fun `checker allows observer self narration with time words without false positive`() {
        val watchman = createObserver(selfReference = "我")
        val naturalWatchmanBody = "我今天在门卫室灯下看见你回来，我傍晚值班的时候还注意到你换了伞。我刚刚没问。"
        val result = checker.check(
            bodyMd = naturalWatchmanBody,
            unknowns = "没看见你白天去了哪里。",
            observer = watchman,
            perspective = Perspective.SECOND
        )
        assertTrue("Unexpected violations: ${result.violations}", result.passed)
    }

    private fun createObserver(
        id: String = "obs-watchman",
        name: String = "守夜人",
        selfReference: String? = "我"
    ): Observer = Observer(
        id = id,
        name = name,
        identity = "住在一楼的老门卫",
        relationship = ObserverRelationship.OBSERVE,
        addressUserAs = "你",
        selfReference = selfReference,
        tone = "平静、短句",
        knowScope = KnowScope(),
        createdAt = 1L
    )
}
