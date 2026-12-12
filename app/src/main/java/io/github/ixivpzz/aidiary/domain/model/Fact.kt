package io.github.ixivpzz.aidiary.domain.model

/**
 * Structured atomic fact extracted from local photos, locations, notes, or historical memory.
 * Filtered purely in code by [io.github.ixivpzz.aidiary.domain.usecase.FilterFactsUseCase]
 * before any prompt is constructed.
 */
data class Fact(
    val id: String,
    val time: Long,
    val place: String?,
    val what: String,
    val source: FactSource,
    val ocrText: String? = null,
    val personNames: List<String> = emptyList(),
    val assetId: String? = null
)
