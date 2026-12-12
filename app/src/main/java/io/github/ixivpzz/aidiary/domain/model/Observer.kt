package io.github.ixivpzz.aidiary.domain.model

enum class ObserverRelationship(val wireValue: String, val displayNameZh: String) {
    OBSERVE("旁观", "旁观"),
    COMPANION("陪伴", "陪伴"),
    TEASE("调侃", "调侃"),
    RECORD("记录", "记录");

    companion object {
        fun fromWire(value: String?): ObserverRelationship {
            val normalized = value?.trim().orEmpty()
            return when {
                normalized == OBSERVE.wireValue || normalized.equals("observe", ignoreCase = true) -> OBSERVE
                normalized == COMPANION.wireValue || normalized.equals("companion", ignoreCase = true) -> COMPANION
                normalized == TEASE.wireValue || normalized.equals("tease", ignoreCase = true) -> TEASE
                normalized == RECORD.wireValue || normalized.equals("record", ignoreCase = true) -> RECORD
                else -> OBSERVE
            }
        }
    }
}

data class Observer(
    val id: String,
    val name: String,
    val identity: String,
    val relationship: ObserverRelationship,
    val addressUserAs: String = DEFAULT_ADDRESS_USER_AS,
    val selfReference: String? = null,
    val tone: String,
    val focus: String? = null,
    val taboo: String? = null,
    val knowScope: KnowScope,
    val sampleText: String? = null,
    val isPreset: Boolean = false,
    val teasingDisabled: Boolean = false,
    val createdAt: Long,
    val deletedAt: Long? = null
) {
    companion object {
        const val DEFAULT_ADDRESS_USER_AS = "你"
    }
}
