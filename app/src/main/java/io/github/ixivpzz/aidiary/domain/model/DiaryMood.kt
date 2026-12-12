package io.github.ixivpzz.aidiary.domain.model

enum class DiaryMood(val wireValue: String, val displayNameZh: String) {
    CALM("calm", "平静"),
    HAPPY("happy", "开心"),
    TIRED("tired", "疲惫"),
    SAD("sad", "低落"),
    EXCITED("excited", "兴奋"),
    NEUTRAL("neutral", "平常")
    ;

    companion object {
        fun fromWire(value: String?): DiaryMood? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}
