package io.github.ixivpzz.aidiary.domain.model

enum class Perspective(val wireValue: String, val displayNameZh: String) {
    FIRST("first", "第一人称"),
    SECOND("second", "第二人称"),
    THIRD("third", "第三人称");

    companion object {
        fun fromWire(value: String?): Perspective =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: FIRST
    }
}
