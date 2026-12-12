package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.SourceReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiaryResponseParserTest {
    private val parser = DiaryResponseParser()
    private val validIds = setOf("a1", "a2")

    @Test
    fun `parse decodes standard json and filters valid asset ids`() {
        val raw = """
            {
              "title": "冬日午后的咖啡",
              "body_md": "今天下午去街角的咖啡馆坐了一会儿，阳光洒在木桌上很舒服。",
              "mood": "calm",
              "highlights": ["街角咖啡馆的阳光", "难得安静的午后"],
              "sources": [
                {"asset_id": "a1", "why": "咖啡杯与阳光桌面"},
                {"asset_id": "hallucinated-id", "why": "不存在的图片"},
                {"asset_id": "a2", "why": "街景照片"}
              ]
            }
        """.trimIndent()

        val result = parser.parse(raw, validIds)

        assertTrue(result.isSuccess)
        val content = result.getOrThrow()
        assertEquals("冬日午后的咖啡", content.title)
        assertEquals(DiaryMood.CALM, content.mood)
        assertEquals(listOf("街角咖啡馆的阳光", "难得安静的午后"), content.highlights)
        assertEquals(
            listOf(
                SourceReference("a1", "咖啡杯与阳光桌面"),
                SourceReference("a2", "街景照片")
            ),
            content.sources
        )
    }

    @Test
    fun `parse strips markdown json fence and surrounding chatter`() {
        val raw = """
            好的，这是为你整理的日记：
            ```json
            {
              "title": "散步与晚风",
              "body_md": "傍晚出门走了走，路边小店的灯光亮起来，看到 {温柔} 的晚霞。",
              "mood": "HAPPY",
              "highlights": ["温柔的晚霞"],
              "sources": [{"asset_id": "a1", "why": "晚霞照片"}]
            }
            ```
            希望你喜欢！
        """.trimIndent()

        val result = parser.parse(raw, validIds)

        assertTrue(result.isSuccess)
        val content = result.getOrThrow()
        assertEquals("散步与晚风", content.title)
        assertEquals(DiaryMood.HAPPY, content.mood)
        assertTrue(content.bodyMd.contains("{温柔}"))
        assertEquals(listOf(SourceReference("a1", "晚霞照片")), content.sources)
    }

    @Test
    fun `parse extracts outermost json object when wrapped in plain prose`() {
        val raw = "以下是结果：" +
            """{"title":"微雨","body_md":"今天下了点小雨，但心里很平静。","mood":"unknown_mood","sources":[]}""" +
            " 以上供参考。"

        val result = parser.parse(raw, validIds)

        assertTrue(result.isSuccess)
        val content = result.getOrThrow()
        assertEquals("微雨", content.title)
        assertEquals(DiaryMood.NEUTRAL, content.mood)
    }

    @Test
    fun `parse falls back to truncated body first line when title missing and caps long titles`() {
        val missingTitleRaw = """
            {
              "body_md": "# 周末去公园散步看了很久的银杏树叶慢慢飘落下来\n第二段记录。",
              "mood": "calm"
            }
        """.trimIndent()

        val missingTitleResult = parser.parse(missingTitleRaw, validIds).getOrThrow()
        assertEquals(MAX_TITLE_LEN, missingTitleResult.title.length)
        assertEquals("周末去公园散步看了很久的银杏树叶慢慢飘落", missingTitleResult.title)

        val longTitleRaw = """
            {
              "title": "这是一个绝对超过二十个字数的超长日记标题需要截断",
              "body_md": "正文内容。"
            }
        """.trimIndent()
        val longTitleResult = parser.parse(longTitleRaw, validIds).getOrThrow()
        assertEquals(MAX_TITLE_LEN, longTitleResult.title.length)
    }

    @Test
    fun `parse returns failure on malformed json or blank body`() {
        assertTrue(parser.parse("今天天气不错，但模型没有返回JSON。", validIds).isFailure)
        assertTrue(parser.parse("""{"title":"空正文","body_md":"   "}""", validIds).isFailure)
        assertTrue(parser.parse("""{"title": broken""", validIds).isFailure)
        assertTrue(parser.parse("", validIds).isFailure)
    }

    private companion object {
        const val MAX_TITLE_LEN = 20
    }
}
