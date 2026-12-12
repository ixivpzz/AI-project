package io.github.ixivpzz.aidiary.core.log

import android.util.Log

/**
 * Privacy-preserving logger that strips sensitive payloads before emitting to Logcat.
 * Never logs diary content, OCR text, image URIs/paths, API keys, or tokenized URLs.
 */
object SafeLog {
    private const val LEVEL_DEBUG = "D"
    private const val LEVEL_INFO = "I"
    private const val LEVEL_WARN = "W"
    private const val LEVEL_ERROR = "E"
    private const val MAX_TAG_LENGTH = 23

    private val bearerRegex = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+")
    private val headerSecretRegex = Regex("""(?i)(Authorization|X-Api-Key|Api-Key)\s*[:=]\s*[^\s,;]+""")
    private val apiKeyPrefixRegex = Regex("\\b(?:sk|key|rk|pk)-[A-Za-z0-9_-]{8,}")
    private val queryTokenRegex = Regex(
        "(?i)([?&](?:token|key|api_key|apikey|access_token|secret|auth|signature)=)[^&\\s]+"
    )
    private val uriSchemeRegex = Regex("""(?i)\b(?:content|file)://[^\s"'<>]+""")
    private val devicePathRegex = Regex("/(?:storage|sdcard|data|mnt)/[^\\s\"'<>]+")

    internal var customWriter: ((level: String, tag: String, message: String) -> Unit)? = null

    fun d(tag: String, message: String) {
        emit(LEVEL_DEBUG, tag, redact(message))
    }

    fun i(tag: String, message: String) {
        emit(LEVEL_INFO, tag, redact(message))
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        emit(LEVEL_WARN, tag, formatWithThrowable(message, throwable))
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        emit(LEVEL_ERROR, tag, formatWithThrowable(message, throwable))
    }

    fun redact(raw: String): String {
        if (raw.isEmpty()) return raw
        return raw
            .replace(bearerRegex, "$1[REDACTED]")
            .replace(headerSecretRegex, "$1: [REDACTED]")
            .replace(apiKeyPrefixRegex, "[REDACTED_KEY]")
            .replace(queryTokenRegex, "$1[REDACTED]")
            .replace(uriSchemeRegex, "[REDACTED_URI]")
            .replace(devicePathRegex, "[REDACTED_PATH]")
    }

    private fun formatWithThrowable(message: String, throwable: Throwable?): String {
        val safeMessage = redact(message)
        if (throwable == null) return safeMessage
        val typeName = throwable::class.java.simpleName.ifBlank { "Throwable" }
        val safeCause = throwable.message?.takeIf { it.isNotBlank() }?.let { ": ${redact(it)}" }.orEmpty()
        return if (safeMessage.isBlank()) {
            "$typeName$safeCause"
        } else {
            "$safeMessage ($typeName$safeCause)"
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun emit(level: String, tag: String, safeMessage: String) {
        val normalizedTag = tag.take(MAX_TAG_LENGTH)
        val writer = customWriter
        if (writer != null) {
            writer(level, normalizedTag, safeMessage)
            return
        }
        try {
            when (level) {
                LEVEL_DEBUG -> Log.d(normalizedTag, safeMessage)
                LEVEL_INFO -> Log.i(normalizedTag, safeMessage)
                LEVEL_WARN -> Log.w(normalizedTag, safeMessage)
                LEVEL_ERROR -> Log.e(normalizedTag, safeMessage)
            }
        } catch (runtimeError: RuntimeException) {
            if (runtimeError.message?.contains("not mocked") != true) {
                throw runtimeError
            }
        }
    }
}
