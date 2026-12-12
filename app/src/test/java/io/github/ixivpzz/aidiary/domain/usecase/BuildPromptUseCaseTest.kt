package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildPromptUseCaseTest {
    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val useCase = BuildPromptUseCase(zoneIdProvider = { shanghaiZone })

    @Test
    fun `build produces schema instructions mood options and formatted metadata`() {
        val longOcr = "咖啡馆小票".repeat(OCR_REPEAT_COUNT)
        val assets = listOf(
            SourceAsset(
                id = "asset-2",
                diaryId = "d1",
                kind = AssetKind.SCREENSHOT,
                uri = "content://media/2",
                takenAt = Instant.parse("2026-12-06T06:15:00Z").toEpochMilli(),
                lat = null,
                lng = null,
                ocrText = longOcr
            ),
            SourceAsset(
                id = "asset-1",
                diaryId = "d1",
                kind = AssetKind.PHOTO,
                uri = "content://media/1",
                takenAt = Instant.parse("2026-12-06T01:30:00Z").toEpochMilli(),
                lat = TEST_LAT,
                lng = TEST_LNG,
                ocrText = "早安\n咖啡"
            )
        )

        val bundle = useCase.build(
            localDate = "2026-12-06",
            assets = assets,
            userHint = "今天和老朋友散步",
            strictJsonRetry = false
        )

        assertTrue(bundle.systemPrompt.contains("\"title\""))
        assertTrue(bundle.systemPrompt.contains("\"body_md\""))
        assertTrue(bundle.systemPrompt.contains("\"highlights\""))
        assertTrue(bundle.systemPrompt.contains("\"sources\""))
        DiaryMood.entries.forEach { mood ->
            assertTrue(bundle.systemPrompt.contains(mood.wireValue))
        }

        assertTrue(bundle.userPrompt.contains("2026年12月6日 周日"))
        assertTrue(bundle.userPrompt.contains("asset_id=asset-1"))
        assertTrue(bundle.userPrompt.contains("类型=照片"))
        assertTrue(bundle.userPrompt.contains("拍摄时间=09:30"))
        assertTrue(bundle.userPrompt.contains("31.23, 121.47"))
        assertTrue(bundle.userPrompt.contains("OCR摘要=早安 咖啡"))

        assertTrue(bundle.userPrompt.contains("asset_id=asset-2"))
        assertTrue(bundle.userPrompt.contains("类型=截图"))
        assertTrue(bundle.userPrompt.contains("拍摄时间=14:15"))
        assertTrue(bundle.userPrompt.contains("今天和老朋友散步"))
        assertFalse(bundle.userPrompt.contains(longOcr))
        assertTrue(bundle.userPrompt.contains("…"))

        val indexAsset1 = bundle.userPrompt.indexOf("asset_id=asset-1")
        val indexAsset2 = bundle.userPrompt.indexOf("asset_id=asset-2")
        assertTrue(indexAsset1 < indexAsset2)
    }

    @Test
    fun `strictJsonRetry adds explicit json-only correction instructions`() {
        val normalBundle = useCase.build(localDate = "2026-12-06", assets = emptyList(), strictJsonRetry = false)
        val retryBundle = useCase.build(localDate = "2026-12-06", assets = emptyList(), strictJsonRetry = true)

        assertFalse(normalBundle.systemPrompt.contains("格式纠偏"))
        assertTrue(retryBundle.systemPrompt.contains("格式纠偏"))
        assertTrue(retryBundle.userPrompt.contains("纯 JSON 对象"))
        assertTrue(retryBundle.userPrompt.contains("今日未附带照片素材"))
    }

    private companion object {
        const val OCR_REPEAT_COUNT = 80
        const val TEST_LAT = 31.23456
        const val TEST_LNG = 121.47321
    }
}
