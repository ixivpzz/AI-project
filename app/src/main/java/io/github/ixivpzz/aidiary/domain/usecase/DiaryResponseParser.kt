package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.GeneratedDiaryContent
import io.github.ixivpzz.aidiary.domain.model.SourceReference
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Tolerant JSON parser for LLM diary generation outputs.
 * Strips Markdown fences/surrounding prose, normalizes title/mood, and filters out invalid asset IDs.
 */
class DiaryResponseParser(private val json: Json = defaultJson()) {
    fun parse(rawText: String, validAssetIds: Set<String>): Result<GeneratedDiaryContent> {
        val candidate = extractJsonCandidate(rawText)
            ?: return Result.failure(IllegalArgumentException("No JSON object found in model output"))
        return decodePayload(candidate).mapCatching { payload ->
            val bodyMd = payload.bodyMd?.trim().orEmpty()
            require(bodyMd.isNotEmpty()) { "Model response missing non-empty body_md" }
            buildContent(payload, bodyMd, validAssetIds)
        }
    }

    private fun decodePayload(candidate: String): Result<RawDiaryPayload> = try {
        Result.success(json.decodeFromString(RawDiaryPayload.serializer(), candidate))
    } catch (err: SerializationException) {
        Result.failure(err)
    } catch (err: IllegalArgumentException) {
        Result.failure(err)
    }

    private fun buildContent(
        payload: RawDiaryPayload,
        bodyMd: String,
        validAssetIds: Set<String>
    ): GeneratedDiaryContent {
        val title = resolveTitle(payload.title, bodyMd)
        val mood = DiaryMood.fromWire(payload.mood) ?: DiaryMood.NEUTRAL
        val highlights = payload.highlights.orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val sources = filterValidSources(payload.sources.orEmpty(), validAssetIds)
        return GeneratedDiaryContent(
            title = title,
            bodyMd = bodyMd,
            mood = mood,
            highlights = highlights,
            sources = sources
        )
    }

    private fun extractJsonCandidate(rawText: String): String? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        val unfenced = codeFenceRegex.find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.contains('{') }
            ?: stripDanglingFenceMarkers(trimmed)

        return extractBalancedJsonObject(unfenced)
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
        return if (resolvedEnd > startIndex) {
            text.substring(startIndex, resolvedEnd + 1)
        } else {
            null
        }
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
        if (explicit != null) {
            return explicit.take(MAX_TITLE_LENGTH)
        }
        val firstLine = bodyMd.lineSequence()
            .map { line -> line.trim().trimStart('#', '*', '-', '>', ' ') }
            .firstOrNull { it.isNotEmpty() }
            ?: DEFAULT_TITLE_ZH
        return firstLine.take(MAX_TITLE_LENGTH).ifBlank { DEFAULT_TITLE_ZH }
    }

    private fun filterValidSources(rawSources: List<RawSourceItem>, validAssetIds: Set<String>): List<SourceReference> =
        rawSources
            .mapNotNull { item ->
                val assetId = item.assetId?.trim().orEmpty()
                if (assetId.isNotEmpty() && assetId in validAssetIds) {
                    SourceReference(
                        assetId = assetId,
                        why = item.why?.trim().orEmpty()
                    )
                } else {
                    null
                }
            }
            .distinctBy { it.assetId }

    @Serializable
    private data class RawDiaryPayload(
        val title: String? = null,
        @SerialName("body_md")
        val bodyMd: String? = null,
        val mood: String? = null,
        val highlights: List<String>? = null,
        val sources: List<RawSourceItem>? = null
    )

    @Serializable
    private data class RawSourceItem(
        @SerialName("asset_id")
        val assetId: String? = null,
        val why: String? = null
    )

    companion object {
        private const val MAX_TITLE_LENGTH = 20
        private const val DEFAULT_TITLE_ZH = "今日随记"

        private val codeFenceRegex = Regex(
            pattern = """```(?:json)?\s*([\s\S]*?)\s*```""",
            option = RegexOption.IGNORE_CASE
        )
        private val leadingFenceRegex = Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE)
        private val trailingFenceRegex = Regex("\\s*```$")

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
