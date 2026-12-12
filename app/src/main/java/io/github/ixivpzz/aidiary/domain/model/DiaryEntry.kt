package io.github.ixivpzz.aidiary.domain.model

data class DiaryEntry(
    val id: String,
    val localDate: String,
    val title: String?,
    val bodyMd: String,
    val mood: DiaryMood?,
    val status: DiaryStatus,
    val model: String?,
    val promptVersion: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)
