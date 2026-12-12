package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.Fact
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.Perspective
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Constructs the observer prompt strictly following the section order defined in
 * AGENTS-观测者.md Section 5. Accepts ONLY facts already filtered by [FilterFactsUseCase].
 */
class BuildObserverPromptUseCase(
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
    private val json: Json = defaultJson()
) {
    fun build(
        observer: Observer,
        filteredFacts: List<Fact>,
        targetLocalDate: String,
        perspective: Perspective = Perspective.SECOND,
        strictJsonRetry: Boolean = false,
        perspectiveFixHint: String? = null
    ): PromptBundle {
        val systemPrompt = buildSystemPrompt(
            observer = observer,
            filteredFacts = filteredFacts,
            targetLocalDate = targetLocalDate,
            perspective = perspective,
            strictJsonRetry = strictJsonRetry,
            perspectiveFixHint = perspectiveFixHint
        )
        val userPrompt = buildUserPrompt(
            observer = observer,
            targetLocalDate = targetLocalDate,
            factCount = filteredFacts.size,
            strictJsonRetry = strictJsonRetry
        )
        return PromptBundle(systemPrompt = systemPrompt, userPrompt = userPrompt)
    }

    private fun buildSystemPrompt(
        observer: Observer,
        filteredFacts: List<Fact>,
        targetLocalDate: String,
        perspective: Perspective,
        strictJsonRetry: Boolean,
        perspectiveFixHint: String?
    ): String = buildString {
        appendLine("你是一个「观测者」，不是记录对象本人。")
        appendLine("你的工作是：把今天看到的东西，讲给那个人听。")
        appendLine()
        appendPerspectiveSection(observer, perspective, perspectiveFixHint)
        appendLine()
        appendIdentitySection(observer)
        appendLine()
        appendSampleSection(observer)
        appendLine()
        appendFactsSection(filteredFacts, targetLocalDate)
        appendLine()
        appendUnknownsGuidanceSection()
        appendLine()
        appendFactBoundarySection()
        appendLine()
        appendOutputSchemaSection(strictJsonRetry)
    }

    private fun StringBuilder.appendPerspectiveSection(
        observer: Observer,
        perspective: Perspective,
        perspectiveFixHint: String?
    ) {
        val address = observer.addressUserAs.trim().ifEmpty { Observer.DEFAULT_ADDRESS_USER_AS }
        val selfRef = observer.selfReference?.trim().orEmpty()
        appendLine("【人称规则】")
        when (perspective) {
            Perspective.SECOND -> {
                appendLine("1. 记录对象永远称「$address」。")
                if (selfRef.isEmpty()) {
                    appendLine("2. 你自己不自称，直接省略主语（不要出现「我」）。")
                } else {
                    appendLine("2. 你自己称「$selfRef」，或直接省略主语。")
                }
                appendLine("3. 禁止把记录对象写成「我」。")
                appendLine("4. 全篇不得用「他 / 她」指代记录对象。")
                appendLine("5. 一整篇只用一个称呼，不要中途更换。")
            }
            Perspective.THIRD -> {
                appendLine("1. 记录对象统一用第三人称（「他」或「她」或「$address」）保持一致。")
                appendLine("2. 禁止把记录对象写成「我」。")
                appendLine("3. 全篇只使用一种称呼，不要中途更换。")
            }
            Perspective.FIRST -> {
                appendLine("1. 使用第一人称「我」记录。")
                appendLine("2. 全篇保持视角一致，不要中途更换。")
            }
        }
        perspectiveFixHint?.trim()?.takeIf { it.isNotEmpty() }?.let { hint ->
            appendLine("特别修正：$hint")
        }
    }

    private fun StringBuilder.appendIdentitySection(observer: Observer) {
        val effectiveRelationship = if (observer.teasingDisabled &&
            observer.relationship == ObserverRelationship.TEASE
        ) {
            ObserverRelationship.COMPANION.displayNameZh
        } else {
            observer.relationship.displayNameZh
        }
        val effectiveTone = if (observer.teasingDisabled) {
            "${observer.tone}（已关闭调侃，保持克制与友善）"
        } else {
            observer.tone
        }
        val effectiveTaboo = buildList {
            observer.taboo?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            if (observer.teasingDisabled) {
                add("绝不调侃、挖苦、讽刺或居高临下地评价记录对象")
            }
        }.joinToString("；").ifEmpty { "不虚构事实" }

        appendLine("【你是谁】")
        appendLine("名字：${observer.name}")
        appendLine("身份：${observer.identity}")
        appendLine("关系：$effectiveRelationship")
        appendLine("语气：$effectiveTone")
        appendLine("你关注：${observer.focus?.trim().orEmpty().ifEmpty { "当天的细节" }}")
        appendLine("你绝不：$effectiveTaboo")
    }

    private fun StringBuilder.appendSampleSection(observer: Observer) {
        appendLine("【你的语气示例】")
        val sample = observer.sampleText?.trim().orEmpty()
        if (sample.isNotEmpty()) {
            appendLine(sample)
            if (observer.teasingDisabled) {
                appendLine("（已开启调侃限制：仅参考句式节奏，请保持克制温和，不要吐槽、挖苦或开玩笑。）")
            }
        } else {
            appendLine("（暂无示例，请严格遵循上面的身份、语气与禁忌。）")
        }
    }

    private fun StringBuilder.appendFactsSection(filteredFacts: List<Fact>, targetLocalDate: String) {
        appendLine("【你能看见什么】")
        appendLine("你只知道下面这些。清单之外的事，你不知道，也不许编。")
        appendLine(formatFactsJson(filteredFacts, targetLocalDate))
    }

    private fun StringBuilder.appendUnknownsGuidanceSection() {
        appendLine("【不知道的时候怎么写】")
        appendLine("可以写「我没看见」「你没说」「大概是吧」「这一段是空的」。")
        appendLine("不要用猜测填满空白。")
        appendLine("每篇至少留一处你没看见的地方。")
    }

    private fun StringBuilder.appendFactBoundarySection() {
        appendLine("【事实边界】")
        appendLine("- 只能写清单里出现的时间、地点、动作、物品。")
        appendLine("- 可以写你的感受、比喻、评价，但不能新增事件。")
        appendLine("- 清单里没有的人，不要出现；没有的地点，不要提。")
    }

    private fun StringBuilder.appendOutputSchemaSection(strictJsonRetry: Boolean) {
        appendLine("【输出】")
        if (strictJsonRetry) {
            appendLine("上次返回未能通过格式或人称校验。这一次必须只输出一个严格合法的 JSON 对象，不要包含任何解释或围栏。")
        } else {
            appendLine("只输出 JSON，不要 markdown 围栏，不要解释：")
        }
        append(
            """
            {
              "title": "不超过 20 字",
              "body_md": "300-800 字",
              "mood": "calm|happy|tired|sad|excited|neutral",
              "seen": [{"fact_id": "f1", "how": "一句话说明你怎么知道的"}],
              "unknowns": "一句你没看见的部分"
            }
            """.trimIndent()
        )
    }

    private fun buildUserPrompt(
        observer: Observer,
        targetLocalDate: String,
        factCount: Int,
        strictJsonRetry: Boolean
    ): String = buildString {
        val displayDate = DateUtils.formatDisplayDateZh(targetLocalDate)
        appendLine("目标日期：$displayDate（$targetLocalDate）")
        appendLine("当前观测者：${observer.name}，可见事实共 $factCount 条。")
        appendLine("请严格基于上述事实清单，按你的人设与人称规则写给记录对象，并务必在 unknowns 中写一句你没看见的部分。")
        if (strictJsonRetry) {
            append("再次提醒：严格输出单个合法 JSON 对象，禁止使用 ```json 围栏，且 unknowns 必须非空。")
        }
    }

    fun formatFactsJson(filteredFacts: List<Fact>, targetLocalDate: String): String {
        val zoneId = zoneIdProvider()
        val items = filteredFacts.map { fact ->
            val factDate = DateUtils.epochMillisToLocalDate(fact.time, zoneId)
            val timeHm = DateUtils.formatTimeHm(fact.time, zoneId)
            val displayTime = if (factDate == targetLocalDate) {
                timeHm
            } else {
                val monthDay = Instant.ofEpochMilli(fact.time).atZone(zoneId).toLocalDate()
                "${monthDay.monthValue.toString().padStart(
                    2,
                    '0'
                )}-${monthDay.dayOfMonth.toString().padStart(2, '0')} $timeHm"
            }
            val conciseWhat = buildFactWhatSummary(fact)
            FactPromptItem(
                id = fact.id,
                time = displayTime,
                place = fact.place?.trim()?.takeIf { it.isNotEmpty() },
                what = conciseWhat,
                source = fact.source.wireValue
            )
        }
        return json.encodeToString(ListSerializer(FactPromptItem.serializer()), items)
    }

    private fun buildFactWhatSummary(fact: Fact): String {
        val ocrSummary = fact.ocrText?.trim()?.takeIf { it.isNotEmpty() }
            ?.take(ExtractFactsUseCase.MAX_OCR_SUMMARY_CHARS)
        return if (ocrSummary != null) {
            "${fact.what}（画面文字摘录：$ocrSummary）"
        } else {
            fact.what
        }
    }

    @Serializable
    private data class FactPromptItem(
        val id: String,
        val time: String,
        val place: String? = null,
        val what: String,
        val source: String
    )

    companion object {
        const val OBSERVER_PROMPT_VERSION = 2

        fun defaultJson(): Json = Json {
            encodeDefaults = false
            explicitNulls = false
        }
    }
}
