package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import java.time.ZoneId
import java.util.Locale

data class PromptBundle(val systemPrompt: String, val userPrompt: String)

/**
 * Pure Kotlin prompt builder that formats photo metadata and strict JSON output rules.
 */
class BuildPromptUseCase(private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }) {
    fun build(
        localDate: String,
        assets: List<SourceAsset>,
        userHint: String? = null,
        strictJsonRetry: Boolean = false
    ): PromptBundle {
        val systemPrompt = buildSystemPrompt(strictJsonRetry)
        val userPrompt = buildUserPrompt(
            localDate = localDate,
            assets = assets,
            userHint = userHint,
            strictJsonRetry = strictJsonRetry
        )
        return PromptBundle(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt
        )
    }

    private fun buildSystemPrompt(strictJsonRetry: Boolean): String = buildString {
        if (strictJsonRetry) {
            appendLine(
                "【格式纠偏】上一次返回未通过 JSON 解析。本次请直接以 { 开头、以 } 结尾，" +
                    "只输出单个合法 JSON 对象，绝对不要包含 Markdown 代码块围栏或任何额外说明文字。"
            )
            appendLine()
        }
        appendLine("你是一位细腻真诚的中文个人日记整理助手。请根据用户提供的当天照片与素材信息，用第一人称（「我」）撰写一篇日记。")
        appendLine()
        appendLine("写作约束：")
        appendLine("1. 语言自然真诚、有生活细节，严格使用简体中文第一人称，避免空洞鸡汤与套话。")
        appendLine("2. 严格忠于素材，不虚构照片、时间、地点、OCR 文本或用户补充中未出现的事实、人物或事件。")
        appendLine("3. 标题不超过 $MAX_TITLE_LENGTH 字；正文 body_md 控制在 $MIN_BODY_LENGTH-$MAX_BODY_LENGTH 字。")
        appendLine("4. mood 必须且只能从以下六个值中选择一个：calm, happy, tired, sad, excited, neutral。")
        appendLine("5. highlights 提供 1-3 条一句话亮点。")
        appendLine("6. sources 列出实际引用到的素材，asset_id 必须原样使用用户消息中的 asset_id，不得编造或改写。")
        appendLine("7. 只输出一个合法 JSON 对象，禁止输出 ```json 或 ``` 代码块围栏，禁止输出任何 JSON 之外的文字。")
        appendLine()
        appendLine("输出 JSON Schema：")
        append(
            """
            {
              "title": "不超过 20 字",
              "body_md": "300-800 字，第一人称",
              "mood": "calm|happy|tired|sad|excited|neutral",
              "highlights": ["一句话亮点"],
              "sources": [{"asset_id": "字符串", "why": "为什么用它"}]
            }
            """.trimIndent()
        )
    }

    private fun buildUserPrompt(
        localDate: String,
        assets: List<SourceAsset>,
        userHint: String?,
        strictJsonRetry: Boolean
    ): String = buildString {
        val displayDate = DateUtils.formatDisplayDateZh(localDate)
        val zoneId = zoneIdProvider()
        appendLine("日期：$displayDate（$localDate）")

        val sanitizedHint = userHint?.let { normalizeAndTruncate(it, MAX_USER_HINT_CHARS) }
        if (!sanitizedHint.isNullOrEmpty()) {
            appendLine("用户补充说明：$sanitizedHint")
        }

        appendLine()
        if (assets.isEmpty()) {
            appendLine("今日未附带照片素材，请仅依据日期与用户补充说明诚实记录，不要编造经历。")
        } else {
            val orderedAssets = assets.sortedWith(
                compareBy<SourceAsset> { it.takenAt ?: Long.MAX_VALUE }.thenBy { it.id }
            )
            appendLine("素材列表（共 ${orderedAssets.size} 项，请结合图片与以下元数据写作）：")
            orderedAssets.forEachIndexed { index, asset ->
                appendAssetLine(index + 1, asset, zoneId)
            }
        }

        if (strictJsonRetry) {
            appendLine()
            append("请严格只返回纯 JSON 对象（以 { 开头、以 } 结尾，不要任何 Markdown 围栏或前后说明）。")
        }
    }

    private fun StringBuilder.appendAssetLine(order: Int, asset: SourceAsset, zoneId: ZoneId) {
        val kindLabel = when (asset.kind) {
            AssetKind.PHOTO -> "照片"
            AssetKind.SCREENSHOT -> "截图"
        }
        val timeLabel = asset.takenAt?.let { DateUtils.formatTimeHm(it, zoneId) } ?: "未知"
        val locationLabel = formatCoarseLocation(asset.lat, asset.lng)
        val ocrSnippet = asset.ocrText?.let { normalizeAndTruncate(it, MAX_OCR_CHARS_PER_ASSET) }

        append("$order. asset_id=${asset.id} | 类型=$kindLabel | 拍摄时间=$timeLabel")
        if (locationLabel != null) {
            append(" | 粗略坐标=$locationLabel")
        }
        if (!ocrSnippet.isNullOrEmpty()) {
            append(" | OCR摘要=$ocrSnippet")
        }
        appendLine()
    }

    private fun formatCoarseLocation(lat: Double?, lng: Double?): String? = if (lat != null && lng != null) {
        String.format(Locale.US, "%.2f, %.2f", lat, lng)
    } else {
        null
    }

    private fun normalizeAndTruncate(raw: String, maxLength: Int): String? {
        val normalized = raw.replace(whitespaceRegex, " ").trim()
        return when {
            normalized.isEmpty() -> null
            normalized.length <= maxLength -> normalized
            else -> "${normalized.take(maxLength - 1)}…"
        }
    }

    companion object {
        const val PROMPT_VERSION = 1
        const val MAX_TITLE_LENGTH = 20
        const val MIN_BODY_LENGTH = 300
        const val MAX_BODY_LENGTH = 800
        const val MAX_OCR_CHARS_PER_ASSET = 200
        const val MAX_USER_HINT_CHARS = 500
        private val whitespaceRegex = Regex("\\s+")
    }
}
