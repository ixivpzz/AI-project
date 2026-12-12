package io.github.ixivpzz.aidiary.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class FactSource(val wireValue: String, val displayNameZh: String) {
    PHOTO("photo", "照片"),
    SCREENSHOT("screenshot", "截图"),
    LOCATION("location", "位置"),
    NOTE("note", "笔记"),
    CALENDAR("calendar", "日历");

    companion object {
        fun fromWire(value: String?): FactSource? =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) }
    }
}

enum class TimeWindow(val wireValue: String, val displayNameZh: String) {
    ALL("all", "全天"),
    MORNING("morning", "上午"),
    AFTERNOON("afternoon", "下午"),
    EVENING("evening", "傍晚"),
    NIGHT("night", "深夜");

    companion object {
        fun fromWire(value: String?): TimeWindow =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: ALL
    }
}

enum class PlaceScope(val wireValue: String, val displayNameZh: String) {
    HOME("home", "家"),
    COMMUTE("commute", "通勤"),
    OFFICE("office", "公司"),
    ALL("all", "全部");

    companion object {
        fun fromWire(value: String?): PlaceScope? {
            val normalized = value?.trim().orEmpty()
            return when {
                normalized.equals("home", ignoreCase = true) || normalized == "家" -> HOME
                normalized.equals("commute", ignoreCase = true) || normalized == "通勤" -> COMMUTE
                normalized.equals("office", ignoreCase = true) || normalized == "公司" -> OFFICE
                normalized.equals("all", ignoreCase = true) || normalized == "全部" -> ALL
                else -> null
            }
        }
    }
}

enum class MemoryScope(val wireValue: String, val displayNameZh: String) {
    TODAY("today", "仅今天"),
    RECENT("recent", "近七天"),
    ALL("all", "全部历史");

    companion object {
        fun fromWire(value: String?): MemoryScope =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: TODAY
    }
}

data class KnowScope(
    val sources: Set<FactSource> = setOf(FactSource.PHOTO),
    val timeWindow: TimeWindow = TimeWindow.ALL,
    val places: Set<PlaceScope> = setOf(PlaceScope.ALL),
    val canReadText: Boolean = false,
    val canIdentifyPeople: Boolean = false,
    val memory: MemoryScope = MemoryScope.TODAY
)

object KnowScopeCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    @Serializable
    private data class KnowScopeDto(
        val sources: List<String> = listOf(FactSource.PHOTO.wireValue),
        @SerialName("time_window")
        val timeWindow: String = TimeWindow.ALL.wireValue,
        val places: List<String> = listOf(PlaceScope.ALL.wireValue),
        @SerialName("can_read_text")
        val canReadText: Boolean = false,
        @SerialName("can_identify_people")
        val canIdentifyPeople: Boolean = false,
        val memory: String = MemoryScope.TODAY.wireValue
    )

    fun encode(scope: KnowScope): String {
        val dto = KnowScopeDto(
            sources = scope.sources.map { it.wireValue }.ifEmpty { listOf(FactSource.PHOTO.wireValue) },
            timeWindow = scope.timeWindow.wireValue,
            places = scope.places.map { it.wireValue }.ifEmpty { listOf(PlaceScope.ALL.wireValue) },
            canReadText = scope.canReadText,
            canIdentifyPeople = scope.canIdentifyPeople,
            memory = scope.memory.wireValue
        )
        return json.encodeToString(KnowScopeDto.serializer(), dto)
    }

    fun decode(rawJson: String?): KnowScope {
        val parsed = rawJson
            ?.takeIf { it.isNotBlank() }
            ?.let { input ->
                runCatching { json.decodeFromString(KnowScopeDto.serializer(), input) }.getOrNull()
            }
        return if (parsed == null) {
            KnowScope()
        } else {
            val sources = parsed.sources.mapNotNull(FactSource::fromWire).toSet()
            val places = parsed.places.mapNotNull(PlaceScope::fromWire).toSet()
            KnowScope(
                sources = sources.ifEmpty { setOf(FactSource.PHOTO) },
                timeWindow = TimeWindow.fromWire(parsed.timeWindow),
                places = places.ifEmpty { setOf(PlaceScope.ALL) },
                canReadText = parsed.canReadText,
                canIdentifyPeople = parsed.canIdentifyPeople,
                memory = MemoryScope.fromWire(parsed.memory)
            )
        }
    }
}
