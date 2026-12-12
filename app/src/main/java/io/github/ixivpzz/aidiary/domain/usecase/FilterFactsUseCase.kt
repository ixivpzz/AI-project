package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.Fact
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.TimeWindow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class FactDropReason {
    SOURCE_OUT_OF_SCOPE,
    TIME_WINDOW_OUT_OF_SCOPE,
    PLACE_OUT_OF_SCOPE,
    MEMORY_OUT_OF_SCOPE
}

data class FilteredFactsResult(
    val facts: List<Fact>,
    val totalInputCount: Int,
    val dropCounts: Map<FactDropReason, Int>
) {
    val isEmpty: Boolean
        get() = facts.isEmpty()

    val droppedCount: Int
        get() = totalInputCount - facts.size
}

/**
 * Pure Kotlin hard filter enforcing an observer's [KnowScope] strictly in code before
 * prompt construction. Out-of-scope facts never reach the model.
 */
class FilterFactsUseCase(private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault) {
    fun filter(facts: List<Fact>, knowScope: KnowScope, targetLocalDate: String): List<Fact> =
        filterDetailed(facts, knowScope, targetLocalDate).facts

    fun filterDetailed(facts: List<Fact>, knowScope: KnowScope, targetLocalDate: String): FilteredFactsResult {
        val zoneId = zoneIdProvider()
        val referenceDate = runCatching { LocalDate.parse(targetLocalDate) }
            .getOrElse { LocalDate.now(zoneId) }
        val kept = mutableListOf<Fact>()
        val dropCounts = mutableMapOf<FactDropReason, Int>()

        for (fact in facts) {
            val dropReason = evaluateDropReason(fact, knowScope, referenceDate, zoneId)
            if (dropReason != null) {
                dropCounts[dropReason] = (dropCounts[dropReason] ?: 0) + 1
            } else {
                kept += applyRedactions(fact, knowScope)
            }
        }

        return FilteredFactsResult(
            facts = kept.sortedBy { it.time },
            totalInputCount = facts.size,
            dropCounts = dropCounts.toMap()
        )
    }

    private fun evaluateDropReason(
        fact: Fact,
        knowScope: KnowScope,
        referenceDate: LocalDate,
        zoneId: ZoneId
    ): FactDropReason? {
        val zonedDateTime = Instant.ofEpochMilli(fact.time).atZone(zoneId)
        val factDate = zonedDateTime.toLocalDate()
        return when {
            fact.source !in knowScope.sources -> FactDropReason.SOURCE_OUT_OF_SCOPE
            !matchesTimeWindow(zonedDateTime.hour, knowScope.timeWindow) -> FactDropReason.TIME_WINDOW_OUT_OF_SCOPE
            !matchesPlaceScope(fact.place, knowScope.places) -> FactDropReason.PLACE_OUT_OF_SCOPE
            !matchesMemoryScope(factDate, referenceDate, knowScope.memory) -> FactDropReason.MEMORY_OUT_OF_SCOPE
            else -> null
        }
    }

    private fun applyRedactions(fact: Fact, knowScope: KnowScope): Fact {
        val redactedOcr = if (knowScope.canReadText) fact.ocrText else null
        return if (knowScope.canIdentifyPeople) {
            fact.copy(ocrText = redactedOcr)
        } else {
            val sanitizedWhat = redactPersonNames(fact.what, fact.personNames)
            val sanitizedOcr = redactedOcr?.let { redactPersonNames(it, fact.personNames) }
            fact.copy(
                what = sanitizedWhat,
                ocrText = sanitizedOcr,
                personNames = emptyList()
            )
        }
    }

    private fun redactPersonNames(text: String, personNames: List<String>): String {
        val names = personNames.map { it.trim() }.filter { it.isNotEmpty() }.sortedByDescending { it.length }
        var result = text
        for (name in names) {
            result = result.replace(name, ANONYMOUS_PERSON_ZH)
        }
        return result
    }

    companion object {
        const val ANONYMOUS_PERSON_ZH = "一个人"
        const val RECENT_MEMORY_DAYS = 7L

        private const val MORNING_START_HOUR = 5
        private const val MORNING_END_HOUR = 11
        private const val AFTERNOON_START_HOUR = 12
        private const val AFTERNOON_END_HOUR = 16
        private const val EVENING_START_HOUR = 17
        private const val EVENING_END_HOUR = 21
        private const val NIGHT_START_HOUR = 22
        private const val NIGHT_END_HOUR = 4

        private val HOME_KEYWORDS = listOf("家", "小区", "楼下", "门口", "卧室", "客厅", "厨房", "阳台", "公寓", "宿舍")
        private val COMMUTE_KEYWORDS = listOf("通勤", "地铁", "公交", "车站", "路上", "街道", "高铁", "火车", "机场", "便利店")
        private val OFFICE_KEYWORDS = listOf("公司", "办公室", "会议", "工位", "写字楼", "园区", "单位", "茶水间")

        fun matchesTimeWindow(hourOfDay: Int, window: TimeWindow): Boolean = when (window) {
            TimeWindow.ALL -> true
            TimeWindow.MORNING -> hourOfDay in MORNING_START_HOUR..MORNING_END_HOUR
            TimeWindow.AFTERNOON -> hourOfDay in AFTERNOON_START_HOUR..AFTERNOON_END_HOUR
            TimeWindow.EVENING -> hourOfDay in EVENING_START_HOUR..EVENING_END_HOUR
            TimeWindow.NIGHT -> hourOfDay >= NIGHT_START_HOUR || hourOfDay <= NIGHT_END_HOUR
        }

        fun matchesPlaceScope(rawPlace: String?, allowedPlaces: Set<PlaceScope>): Boolean =
            PlaceScope.ALL in allowedPlaces || classifyPlace(rawPlace)?.let { it in allowedPlaces } == true

        fun classifyPlace(rawPlace: String?): PlaceScope? {
            val normalized = rawPlace?.trim().orEmpty()
            if (normalized.isEmpty()) return null
            val direct = PlaceScope.fromWire(normalized)
            return when {
                direct != null -> direct
                HOME_KEYWORDS.any { normalized.contains(it, ignoreCase = true) } -> PlaceScope.HOME
                OFFICE_KEYWORDS.any { normalized.contains(it, ignoreCase = true) } -> PlaceScope.OFFICE
                COMMUTE_KEYWORDS.any { normalized.contains(it, ignoreCase = true) } -> PlaceScope.COMMUTE
                else -> null
            }
        }

        fun matchesMemoryScope(factDate: LocalDate, referenceDate: LocalDate, memory: MemoryScope): Boolean =
            when (memory) {
                MemoryScope.TODAY -> factDate == referenceDate
                MemoryScope.RECENT -> {
                    val earliest = referenceDate.minusDays(RECENT_MEMORY_DAYS)
                    !factDate.isBefore(earliest) && !factDate.isAfter(referenceDate)
                }
                MemoryScope.ALL -> !factDate.isAfter(referenceDate)
            }
    }
}
