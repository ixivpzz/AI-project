package io.github.ixivpzz.aidiary.domain.model

data class ApiConfig(
    val id: String,
    val provider: ApiProvider,
    val baseUrl: String,
    val model: String,
    val keyAlias: String,
    val createdAt: Long
)
