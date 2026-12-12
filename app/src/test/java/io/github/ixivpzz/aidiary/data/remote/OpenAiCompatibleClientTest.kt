package io.github.ixivpzz.aidiary.data.remote

import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.LlmCompletionRequest
import io.github.ixivpzz.aidiary.domain.repository.LlmResult
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiCompatibleClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        SafeLog.customWriter = null
        server.shutdown()
    }

    @Test
    fun `normalizeChatCompletionsUrl handles provider base url variants`() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://api.deepseek.com")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("  https://api.deepseek.com/  ")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://api.deepseek.com/v1")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://api.deepseek.com/v1/")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://api.deepseek.com/v1/chat/completions/")
        )
        assertEquals(
            "https://api.moonshot.cn/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://api.moonshot.cn/v1")
        )
        assertEquals(
            "https://api.siliconflow.cn/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://api.siliconflow.cn/v1")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://openrouter.ai/api/v1")
        )
        assertEquals(
            "https://custom.example.com/v2/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://custom.example.com/v2")
        )
        assertEquals(
            "https://custom.example.com/openai/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://custom.example.com/openai/v1")
        )
        assertEquals(
            "https://v1.example.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://v1.example.com")
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `normalizeChatCompletionsUrl rejects blank url`() {
        OpenAiCompatibleClient.normalizeChatCompletionsUrl("   ")
    }

    @Test
    fun `generateCompletion sends bearer header multimodal payload and parses response`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_OK)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"{\"title\":\"晴天\"}"}}]}""")
        )
        val client = createTestClient()

        val result = client.generateCompletion(
            LlmCompletionRequest(
                baseUrl = server.url("/v1").toString(),
                apiKey = TEST_API_KEY,
                model = "deepseek-chat",
                systemPrompt = "sys",
                userPrompt = "user",
                images = listOf(CompressedImagePayload("img1", "AQID", BYTE_COUNT_3)),
                requestJsonObject = true
            )
        )

        assertTrue(result is LlmResult.Success)
        assertEquals("""{"title":"晴天"}""", (result as LlmResult.Success).value)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer $TEST_API_KEY", recorded.getHeader("Authorization"))

        val bodyJson = Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals("deepseek-chat", bodyJson["model"]?.jsonPrimitive?.content)
        assertEquals("json_object", bodyJson["response_format"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
        val userContent = bodyJson["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray
        assertEquals("text", userContent[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("image_url", userContent[1].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals(
            "data:image/jpeg;base64,AQID",
            userContent[1].jsonObject["image_url"]?.jsonObject?.get("url")?.jsonPrimitive?.content
        )
    }

    @Test
    fun `auth and quota errors fail immediately without retry`() = runTest {
        server.enqueue(MockResponse().setResponseCode(HTTP_UNAUTHORIZED).setBody("""{"error":{"message":"bad"}}"""))
        val recordedDelays = mutableListOf<Long>()
        val client = createTestClient(recordedDelays)

        val authResult = client.generateCompletion(sampleRequest())
        assertTrue(authResult is LlmResult.Failure)
        assertEquals(ErrorKind.AUTH_FAILED, (authResult as LlmResult.Failure).error.kind)
        assertEquals(HTTP_UNAUTHORIZED, authResult.httpCode)
        assertEquals(1, server.requestCount)
        assertTrue(recordedDelays.isEmpty())

        server.enqueue(MockResponse().setResponseCode(HTTP_PAYMENT_REQUIRED).setBody("{}"))
        val quota402 = client.generateCompletion(sampleRequest())
        assertEquals(ErrorKind.INSUFFICIENT_QUOTA, (quota402 as LlmResult.Failure).error.kind)
        assertEquals(2, server.requestCount)

        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_TOO_MANY_REQUESTS)
                .setBody("""{"error":{"code":"insufficient_quota","message":"quota exceeded"}}""")
        )
        val quota429 = client.generateCompletion(sampleRequest())
        assertEquals(ErrorKind.INSUFFICIENT_QUOTA, (quota429 as LlmResult.Failure).error.kind)
        assertEquals(EXPECTED_COUNT_THREE, server.requestCount)
        assertTrue(recordedDelays.isEmpty())
    }

    @Test
    fun `rate limit retries once with backoff and succeeds or returns rate limited`() = runTest {
        val delays = mutableListOf<Long>()
        val client = createTestClient(delays)

        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_TOO_MANY_REQUESTS)
                .setBody("""{"error":{"message":"slow"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_OK)
                .setBody("""{"choices":[{"message":{"content":"ok"}}]}""")
        )

        val recovered = client.generateCompletion(sampleRequest())
        assertEquals(LlmResult.Success("ok"), recovered)
        assertEquals(2, server.requestCount)
        assertEquals(1, delays.size)

        delays.clear()
        server.enqueue(MockResponse().setResponseCode(HTTP_TOO_MANY_REQUESTS).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(HTTP_TOO_MANY_REQUESTS).setBody("{}"))

        val failed = client.generateCompletion(sampleRequest())
        assertTrue(failed is LlmResult.Failure)
        assertEquals(ErrorKind.RATE_LIMITED, (failed as LlmResult.Failure).error.kind)
        assertEquals(HTTP_TOO_MANY_REQUESTS, failed.httpCode)
        assertEquals(EXPECTED_COUNT_FOUR, server.requestCount)
        assertEquals(1, delays.size)
    }

    @Test
    fun `server errors retry twice before failing`() = runTest {
        val delays = mutableListOf<Long>()
        val client = createTestClient(delays)

        server.enqueue(MockResponse().setResponseCode(HTTP_SERVER_ERROR))
        server.enqueue(MockResponse().setResponseCode(HTTP_SERVICE_UNAVAILABLE))
        server.enqueue(MockResponse().setResponseCode(HTTP_SERVER_ERROR))

        val result = client.generateCompletion(sampleRequest())
        assertTrue(result is LlmResult.Failure)
        assertEquals(ErrorKind.SERVER_ERROR, (result as LlmResult.Failure).error.kind)
        assertEquals(EXPECTED_COUNT_THREE, server.requestCount)
        assertEquals(2, delays.size)
    }

    @Test
    fun `payload too large returns 413 failure immediately for caller recompression`() = runTest {
        val client = createTestClient()
        server.enqueue(MockResponse().setResponseCode(HTTP_PAYLOAD_TOO_LARGE))

        val result = client.generateCompletion(sampleRequest())
        assertTrue(result is LlmResult.Failure)
        val failure = result as LlmResult.Failure
        assertEquals(ErrorKind.PAYLOAD_TOO_LARGE, failure.error.kind)
        assertEquals(HTTP_PAYLOAD_TOO_LARGE, failure.httpCode)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `unsupported response_format triggers fallback resend without json mode`() = runTest {
        val client = createTestClient()
        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_BAD_REQUEST)
                .setBody("""{"error":{"message":"response_format json_object is not supported"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_OK)
                .setBody("""{"choices":[{"message":{"content":"{\"body_md\":\"内容\"}"}}]}""")
        )

        val result = client.generateCompletion(sampleRequest(requestJsonObject = true))
        assertEquals(LlmResult.Success("""{"body_md":"内容"}"""), result)
        assertEquals(2, server.requestCount)

        val firstPayload = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val secondPayload = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertTrue(firstPayload.containsKey("response_format"))
        assertFalse(secondPayload.containsKey("response_format"))
    }

    @Test
    fun `testConnection sends minimal request and maps auth error`() = runTest {
        val logged = mutableListOf<String>()
        SafeLog.customWriter = { _, _, msg -> logged += msg }
        val client = createTestClient()

        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_OK)
                .setBody("""{"choices":[{"message":{"content":"Hi"}}]}""")
        )
        val okResult = client.testConnection(
            baseUrl = server.url("/").toString(),
            apiKey = TEST_API_KEY,
            model = "gpt-4o-mini"
        )
        assertTrue(okResult is LlmResult.Success)
        val req = server.takeRequest()
        assertEquals("/v1/chat/completions", req.path)
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals(TEST_MAX_TOKENS, body["max_tokens"]?.jsonPrimitive?.content?.toInt())
        assertNull(body["response_format"])
        assertEquals("hi", body["messages"]!!.jsonArray[0].jsonObject["content"]?.jsonPrimitive?.content)

        server.enqueue(MockResponse().setResponseCode(HTTP_FORBIDDEN))
        val failResult = client.testConnection(
            baseUrl = server.url("/").toString(),
            apiKey = TEST_API_KEY,
            model = "gpt-4o-mini"
        )
        assertEquals(ErrorKind.AUTH_FAILED, (failResult as LlmResult.Failure).error.kind)
        assertTrue(logged.none { it.contains(TEST_API_KEY) })
    }

    @Test
    fun `unreachable host returns network unavailable without retry`() = runTest {
        val deadServer = MockWebServer()
        deadServer.start()
        val deadUrl = deadServer.url("/v1").toString()
        deadServer.shutdown()

        val client = createTestClient()
        val result = client.generateCompletion(sampleRequest(baseUrl = deadUrl))

        assertTrue(result is LlmResult.Failure)
        assertEquals(ErrorKind.NETWORK_UNAVAILABLE, (result as LlmResult.Failure).error.kind)
    }

    @Test
    fun `text only model rejecting image_url automatically falls back to text only request`() = runTest {
        val client = createTestClient()
        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_BAD_REQUEST)
                .setBody("""{"error":{"message":"Failed to deserialize the JSON body: unknown variant 'image_url'"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(HTTP_OK)
                .setBody("""{"choices":[{"message":{"content":"{\"body_md\":\"纯文本回退成功\"}"}}]}""")
        )

        val requestWithImage = sampleRequest().copy(
            images = listOf(CompressedImagePayload("a1", "AQID", BYTE_COUNT_3))
        )
        val result = client.generateCompletion(requestWithImage)

        assertEquals(LlmResult.Success("""{"body_md":"纯文本回退成功"}"""), result)
        assertEquals(2, server.requestCount)
        val firstBody = server.takeRequest().body.readUtf8()
        val secondBody = server.takeRequest().body.readUtf8()
        assertTrue(firstBody.contains("image_url"))
        assertFalse(secondBody.contains("image_url"))
    }

    private fun createTestClient(delays: MutableList<Long> = mutableListOf()): OpenAiCompatibleClient {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
        return OpenAiCompatibleClient(
            httpClient = okHttp,
            delayFn = { ms -> delays += ms }
        )
    }

    private fun sampleRequest(
        baseUrl: String = server.url("/v1").toString(),
        requestJsonObject: Boolean = true
    ): LlmCompletionRequest = LlmCompletionRequest(
        baseUrl = baseUrl,
        apiKey = TEST_API_KEY,
        model = "deepseek-chat",
        systemPrompt = "sys",
        userPrompt = "user",
        requestJsonObject = requestJsonObject
    )

    private companion object {
        const val TEST_API_KEY = "sk-test-secret-1234567890"
        const val BYTE_COUNT_3 = 3
        const val TEST_TIMEOUT_SECONDS = 2L
        const val TEST_MAX_TOKENS = 8
        const val HTTP_OK = 200
        const val HTTP_BAD_REQUEST = 400
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_PAYMENT_REQUIRED = 402
        const val HTTP_FORBIDDEN = 403
        const val HTTP_PAYLOAD_TOO_LARGE = 413
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val HTTP_SERVER_ERROR = 500
        const val HTTP_SERVICE_UNAVAILABLE = 503
        const val EXPECTED_COUNT_THREE = 3
        const val EXPECTED_COUNT_FOUR = 4
    }
}
