package io.github.ixivpzz.aidiary.domain.model

import io.github.ixivpzz.aidiary.domain.usecase.FilteredFactsResult

data class SeenFactReference(val factId: String, val how: String)

data class GeneratedObserverContent(
    val title: String,
    val bodyMd: String,
    val mood: DiaryMood,
    val seen: List<SeenFactReference>,
    val unknowns: String
)

data class PerspectiveCheckResult(val passed: Boolean, val violations: List<String> = emptyList())

sealed interface ObserverGenerationOutcome {
    data class Success(
        val diary: DiaryWithAssets,
        val seen: List<SeenFactReference>,
        val unknowns: String,
        val perspectiveCheck: PerspectiveCheckResult
    ) : ObserverGenerationOutcome

    data class EmptyFacts(val observer: Observer, val filterResult: FilteredFactsResult, val userMessage: String) :
        ObserverGenerationOutcome

    data class ParseFallbackDraft(val diary: DiaryWithAssets, val rawText: String, val userMessage: String) :
        ObserverGenerationOutcome

    data class Failure(val error: AppError, val draftDiaryId: String? = null) : ObserverGenerationOutcome
}
