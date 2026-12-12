package io.github.ixivpzz.aidiary.domain.model

data class ScannedPhoto(
    val id: String,
    val uri: String,
    val kind: AssetKind,
    val takenAt: Long? = null,
    val localDate: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val ocrText: String? = null,
    val hash: String? = null
)
