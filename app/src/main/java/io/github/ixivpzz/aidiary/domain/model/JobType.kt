package io.github.ixivpzz.aidiary.domain.model

enum class JobType(val wireValue: String) {
    SCAN("scan"),
    OCR("ocr"),
    GENERATE("generate")
    ;

    companion object {
        fun fromWire(value: String?): JobType? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}
