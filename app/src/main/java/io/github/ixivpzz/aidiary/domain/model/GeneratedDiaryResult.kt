package io.github.ixivpzz.aidiary.domain.model

data class SourceReference(val assetId: String, val why: String)

data class GeneratedDiaryContent(
    val title: String,
    val bodyMd: String,
    val mood: DiaryMood,
    val highlights: List<String>,
    val sources: List<SourceReference>
)

sealed interface GenerationOutcome {
    data class Success(val diary: DiaryWithAssets, val highlights: List<String>) : GenerationOutcome

    data class ParseFallbackDraft(val diary: DiaryWithAssets, val rawText: String, val userMessage: String) :
        GenerationOutcome

    data class Failure(val error: AppError, val draftDiaryId: String? = null) : GenerationOutcome
}
