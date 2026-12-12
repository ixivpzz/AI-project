package io.github.ixivpzz.aidiary.core.log

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeLogTest {
    @After
    fun tearDown() {
        SafeLog.customWriter = null
    }

    @Test
    fun `redact strips bearer tokens and api keys`() {
        val input = "Authorization: Bearer abc123.def456 header with sk-1234567890abcdef and key-abcd1234efgh"
        val redacted = SafeLog.redact(input)

        assertFalse(redacted.contains("abc123.def456"))
        assertFalse(redacted.contains("sk-1234567890abcdef"))
        assertFalse(redacted.contains("key-abcd1234efgh"))
        assertTrue(redacted.contains("[REDACTED]"))
        assertTrue(redacted.contains("[REDACTED_KEY]"))
    }

    @Test
    fun `redact strips content uris file paths and tokenized urls`() {
        val input = "Failed reading content://media/external/images/media/42 and /storage/emulated/0/DCIM/a.jpg " +
            "from https://example.com/v1?api_key=secret999&model=gpt"
        val redacted = SafeLog.redact(input)

        assertFalse(redacted.contains("media/external"))
        assertFalse(redacted.contains("DCIM/a.jpg"))
        assertFalse(redacted.contains("secret999"))
        assertTrue(redacted.contains("[REDACTED_URI]"))
        assertTrue(redacted.contains("[REDACTED_PATH]"))
        assertTrue(redacted.contains("api_key=[REDACTED]"))
    }

    @Test
    fun `e redacts both message and throwable message`() {
        val recorded = mutableListOf<Triple<String, String, String>>()
        SafeLog.customWriter = { level, tag, message ->
            recorded += Triple(level, tag, message)
        }

        SafeLog.e(
            tag = "VeryLongTagNameExceedingTwentyThreeChars",
            message = "Request failed for content://media/1",
            throwable = IllegalStateException("Bearer secret-token-value")
        )

        assertEquals(1, recorded.size)
        val (level, tag, message) = recorded.first()
        assertEquals("E", level)
        assertEquals(EXPECTED_MAX_TAG_LENGTH, tag.length)
        assertFalse(message.contains("content://"))
        assertFalse(message.contains("secret-token-value"))
        assertTrue(message.contains("IllegalStateException"))
    }

    private companion object {
        const val EXPECTED_MAX_TAG_LENGTH = 23
    }
}
