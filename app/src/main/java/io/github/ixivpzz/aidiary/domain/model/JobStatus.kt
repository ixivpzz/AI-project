package io.github.ixivpzz.aidiary.domain.model

enum class JobStatus(val wireValue: String) {
    PENDING("pending"),
    RUNNING("running"),
    DONE("done"),
    FAILED("failed")
    ;

    companion object {
        fun fromWire(value: String?): JobStatus? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}
