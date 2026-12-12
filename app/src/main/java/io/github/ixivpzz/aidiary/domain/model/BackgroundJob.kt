package io.github.ixivpzz.aidiary.domain.model

data class BackgroundJob(
    val id: String,
    val type: JobType,
    val status: JobStatus,
    val payload: String? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAt: Long
)
