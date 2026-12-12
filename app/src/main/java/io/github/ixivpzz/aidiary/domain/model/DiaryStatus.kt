package io.github.ixivpzz.aidiary.domain.model

enum class DiaryStatus(val wireValue: String) {
    DRAFT("draft"),
    GENERATED("generated"),
    EDITED("edited")
    ;

    companion object {
        fun fromWire(value: String?): DiaryStatus? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}
