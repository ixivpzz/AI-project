package io.github.ixivpzz.aidiary.domain.model

import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import io.github.ixivpzz.aidiary.domain.repository.LlmCompletionRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelsTest {
    @Test
    fun `enum fromWire parsers handle case whitespace and unknown values`() {
        assertEquals(DiaryMood.HAPPY, DiaryMood.fromWire(" happy "))
        assertEquals(DiaryMood.CALM, DiaryMood.fromWire("CALM"))
        assertNull(DiaryMood.fromWire("unknown"))
        assertNull(DiaryMood.fromWire(null))

        assertEquals(DiaryStatus.DRAFT, DiaryStatus.fromWire("draft"))
        assertEquals(DiaryStatus.EDITED, DiaryStatus.fromWire("EDITED"))
        assertNull(DiaryStatus.fromWire("bad"))

        assertEquals(AssetKind.PHOTO, AssetKind.fromWire("photo"))
        assertEquals(AssetKind.SCREENSHOT, AssetKind.fromWire("SCREENSHOT"))
        assertNull(AssetKind.fromWire(""))

        assertEquals(ApiProvider.DEEPSEEK, ApiProvider.fromWire("deepseek"))
        assertEquals(ApiProvider.CUSTOM, ApiProvider.fromWire("Custom"))
        assertNull(ApiProvider.fromWire("openai"))

        assertEquals(JobType.SCAN, JobType.fromWire("scan"))
        assertEquals(JobType.OCR, JobType.fromWire("OCR"))
        assertNull(JobType.fromWire(null))

        assertEquals(JobStatus.RUNNING, JobStatus.fromWire("running"))
        assertEquals(JobStatus.FAILED, JobStatus.fromWire("FAILED"))
        assertNull(JobStatus.fromWire("other"))
    }

    @Test
    fun `appError uses Chinese copy and sensible retry defaults`() {
        val authError = AppError(ErrorKind.AUTH_FAILED)
        assertFalse(authError.retryable)
        assertEquals("API Key 无效或已过期", authError.message)

        val networkError = AppError(ErrorKind.NETWORK_UNAVAILABLE)
        assertTrue(networkError.retryable)
        assertEquals("网络不可用，请检查连接", networkError.message)

        val notConfigured = AppError(ErrorKind.NOT_CONFIGURED)
        assertFalse(notConfigured.retryable)
        assertEquals("先去设置里连接你的 AI", notConfigured.message)
    }

    @Test
    fun `contract constants match spec limits`() {
        assertEquals(EXPECTED_MAX_COUNT, ImageEncoder.DEFAULT_MAX_COUNT)
        assertEquals(EXPECTED_MAX_LONG_EDGE_PX, ImageEncoder.DEFAULT_MAX_LONG_EDGE_PX)
        assertEquals(EXPECTED_JPEG_QUALITY, ImageEncoder.DEFAULT_JPEG_QUALITY)
        assertEquals(EXPECTED_MAX_TOTAL_PAYLOAD_BYTES, ImageEncoder.DEFAULT_MAX_TOTAL_PAYLOAD_BYTES)
        assertEquals(EXPECTED_TEMPERATURE, LlmCompletionRequest.DEFAULT_TEMPERATURE, DOUBLE_DELTA)
        assertEquals(EXPECTED_MAX_TOKENS, LlmCompletionRequest.DEFAULT_MAX_TOKENS)
    }

    private companion object {
        const val EXPECTED_MAX_COUNT = 6
        const val EXPECTED_MAX_LONG_EDGE_PX = 1024
        const val EXPECTED_JPEG_QUALITY = 80
        const val EXPECTED_MAX_TOTAL_PAYLOAD_BYTES = 4 * 1024 * 1024
        const val EXPECTED_TEMPERATURE = 0.8
        const val EXPECTED_MAX_TOKENS = 1200
        const val DOUBLE_DELTA = 0.0001
    }
}
