package io.github.ixivpzz.aidiary.domain.model

enum class AssetKind(val wireValue: String) {
    PHOTO("photo"),
    SCREENSHOT("screenshot")
    ;

    companion object {
        fun fromWire(value: String?): AssetKind? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}
