package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.GeneratedObserverContent
import io.github.ixivpzz.aidiary.domain.model.SeenFactReference
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Parses observer JSON responses with code-fence stripping, balanced JSON extraction,
 * strict `seen.fact_id` validation against filtered facts, and mandatory non-blank `unknowns`.
 */
class ObserverResponseParser(private val json: Json = defaultJson()) {
    fun parse(rawText: String, validFactIds: Set<String>): Result<GeneratedObserverContent> {
        val candidateJson = extractJsonCandidate(rawText)
        val payloadResult = if (candidateJson == null) {
            Result.failure(IllegalArgumentException("Model output does not contain a JSON object"))
        } else {
            decodePayload(candidateJson)
        }
        return payloadResult.fold(
            onSuccess = { payload -> validateAndBuildContent(payload, validFactIds) },
            onFailure = { error -> Result.failure(error) }
        )
    }

    private fun decodePayload(candidateJson: String): Result<RawObserverPayload> = try {
        Result.success(json.decodeFromString(RawObserverPayload.serializer(), candidateJson))
    } catch (error: SerializationException) {
        Result.failure(error)
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    }

    private fun validateAndBuildContent(
        payload: RawObserverPayload,
        validFactIds: Set<String>
    ): Result<GeneratedObserverContent> {
        val bodyMd = payload.bodyMd?.trim().orEmpty()
        val unknowns = payload.unknowns?.trim().orEmpty()
        val validationError = when {
            bodyMd.isEmpty() -> "Parsed observer JSON is missing non-empty body_md"
            unknowns.isEmpty() -> "Parsed observer JSON is missing non-empty unknowns"
            else -> null
        }

        return if (validationError != null) {
            Result.failure(IllegalArgumentException(validationError))
        } else {
            val title = resolveTitle(payload.title, bodyMd)
            val mood = DiaryMood.fromWire(payload.mood) ?: DiaryMood.NEUTRAL
            val seen = filterValidSeen(payload.seen.orEmpty(), validFactIds)
            Result.success(
                GeneratedObserverContent(
                    title = title,
                    bodyMd = bodyMd,
                    mood = mood,
                    seen = seen,
                    unknowns = unknowns
                )
            )
        }
    }

    private fun extractJsonCandidate(rawText: String): String? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null
        val unfenced = codeFenceRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim()
            ?: stripDanglingFenceMarkers(trimmed)
        return extractBalancedJsonObject(unfenced) ?: unfenced.takeIf { it.startsWith('{') && it.endsWith('}') }
    }

    private fun stripDanglingFenceMarkers(text: String): String = text
        .replace(leadingFenceRegex, "")
        .replace(trailingFenceRegex, "")
        .trim()

    private fun extractBalancedJsonObject(text: String): String? {
        val startIndex = text.indexOf('{')
        if (startIndex < 0) return null
        val balancedEnd = findClosingBraceIndex(text, startIndex)
        val resolvedEnd = if (balancedEnd >= startIndex) balancedEnd else text.lastIndexOf('}')
        return if (resolvedEnd > startIndex) text.substring(startIndex, resolvedEnd + 1) else null
    }

    private fun findClosingBraceIndex(text: String, startIndex: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false

        for (idx in startIndex until text.length) {
            val ch = text[idx]
            when {
                escaped -> escaped = false
                ch == '\\' && inString -> escaped = true
                ch == '"' -> inString = !inString
                !inString && ch == '{' -> depth += 1
                !inString && ch == '}' -> {
                    depth -= 1
                    if (depth == 0) return idx
                }
            }
        }
        return -1
    }

    private fun resolveTitle(rawTitle: String?, bodyMd: String): String {
        val explicit = rawTitle?.trim()?.takeIf { it.isNotEmpty() }
        if (explicit != null) return explicit.take(MAX_TITLE_LENGTH)
        val firstLine = bodyMd.lineSequence()
            .map { line -> line.trim().trimStart('#', '*', '-', '>', ' ') }
            .firstOrNull { it.isNotEmpty() }
            ?: DEFAULT_TITLE_ZH
        return firstLine.take(MAX_TITLE_LENGTH).ifBlank { DEFAULT_TITLE_ZH }
    }

    private fun filterValidSeen(rawSeen: List<RawSeenItem>, validFactIds: Set<String>): List<SeenFactReference> =
        rawSeen
            .mapNotNull { item ->
                val factId = item.factId?.trim().orEmpty()
                if (factId.isNotEmpty() && factId in validFactIds) {
                    SeenFactReference(
                        factId = factId,
                        how = item.how?.trim().orEmpty()
                    )
                } else {
                    null
                }
            }
            .distinctBy { it.factId }

    @Serializable
    private data class RawObserverPayload(
        val title: String? = null,
        @SerialName("body_md")
        val bodyMd: String? = null,
        val mood: String? = null,
        val seen: List<RawSeenItem>? = null,
        val unknowns: String? = null
    )

    @Serializable
    private data class RawSeenItem(
        @SerialName("fact_id")
        val factId: String? = null,
        val how: String? = null
    )

    companion object {
        private const val MAX_TITLE_LENGTH = 20
        private const val DEFAULT_TITLE_ZH = "今日观测记录"

        private val codeFenceRegex = Regex(
            pattern = """```(?:json)?\s*([\s\S]*?)\s*```""",
            option = RegexOption.IGNORE_CASE
        )
        private val leadingFenceRegex = Regex("""^```(?:json)?\s*""", RegexOption.IGNORE_CASE)
        private val trailingFenceRegex = Regex("""\s*```$""")

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
