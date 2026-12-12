package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.PerspectiveCheckResult

/**
 * Validates that generated observer prose respects the orthogonal perspective constraints:
 * - Second-person mode addresses the user consistently and never slips into first-person diary
 *   narration where "我" stands for the user.
 * - `unknowns` is always non-blank.
 */
class PerspectiveSelfChecker {
    fun check(
        bodyMd: String,
        unknowns: String?,
        observer: Observer,
        perspective: Perspective = Perspective.SECOND
    ): PerspectiveCheckResult {
        val violations = mutableListOf<String>()
        val trimmedBody = bodyMd.trim()
        if (trimmedBody.isEmpty()) {
            violations += "正文为空"
        }
        if (unknowns.isNullOrBlank()) {
            violations += "缺少 unknowns（必须至少留一处观测者没看见的部分）"
        }
        if (perspective == Perspective.SECOND && trimmedBody.isNotEmpty()) {
            checkSecondPersonRules(trimmedBody, observer, violations)
        }
        return PerspectiveCheckResult(
            passed = violations.isEmpty(),
            violations = violations
        )
    }

    private fun checkSecondPersonRules(bodyMd: String, observer: Observer, violations: MutableList<String>) {
        val stripped = stripQuotedDialogues(bodyMd)
        val address = observer.addressUserAs.trim().ifEmpty { Observer.DEFAULT_ADDRESS_USER_AS }
        if (!stripped.contains(address)) {
            violations += "正文中未出现对记录对象的称呼「$address」"
        }

        val selfRef = observer.selfReference?.trim().orEmpty()
        if (selfRef.isEmpty()) {
            if (stripped.contains(FIRST_PERSON_PRONOUN)) {
                violations += "观测者要求省略自称，但正文出现了「我」"
            }
        } else if (selfRef == FIRST_PERSON_PRONOUN) {
            if (firstPersonUserActionRegex.containsMatchIn(stripped)) {
                violations += "正文疑似用「我」代替了记录对象（应改用「$address」）"
            }
        } else if (stripped.contains(FIRST_PERSON_PRONOUN)) {
            violations += "观测者自称为「$selfRef」，但正文出现了「我」"
        }

        if (thirdPersonUserRegex.containsMatchIn(stripped)) {
            violations += "第二人称模式中出现了「他/她」指代"
        }
    }

    private fun stripQuotedDialogues(text: String): String =
        text.replace(chineseQuotesRegex, "").replace(doubleQuotesRegex, "")

    companion object {
        private const val FIRST_PERSON_PRONOUN = "我"
        private val chineseQuotesRegex = Regex("""[「“][^」”]*[」”]""")
        private val doubleQuotesRegex = Regex(""""[^"]*"""")
        private val thirdPersonUserRegex = Regex("""(?:^|[，。！？；\s])(?:他|她)(?:今天|早上|中午|晚上|回家|去|买|吃|拍|走|坐|在|拿|拎|看)""")
        private val firstPersonUserActionRegex = Regex(
            """我(?:回家|回到|下班|上班|出门|买了|吃了|喝了|拍了|去了|坐地铁|挤地铁|走在|拎着|拿着|打开|决定|睡了)""" +
                """|我(?:今天|早上|上午|中午|下午|傍晚|晚上|深夜|刚刚|刚才)(?:回家|回到|下班|上班|出门|买|吃|喝|拍|去|坐|挤|走|拎|拿|睡|加班|开会|很累|开心|难过)"""
        )
    }
}
