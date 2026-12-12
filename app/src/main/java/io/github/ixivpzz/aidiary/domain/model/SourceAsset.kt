package io.github.ixivpzz.aidiary.domain.model

data class SourceAsset(
    val id: String,
    val diaryId: String,
    val kind: AssetKind,
    val uri: String,
    val takenAt: Long? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val ocrText: String? = null,
    val caption: String? = null,
    val importance: Int = 0,
    val hash: String? = null
)
