package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.AppError
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.model.GenerationOutcome
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverGenerationOutcome
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository

sealed interface RewriteDiaryOutcome {
    data class Success(val rewrittenDiary: DiaryWithAssets) : RewriteDiaryOutcome

    data class Failure(val error: AppError, val userMessage: String = error.message) : RewriteDiaryOutcome
}

/**
 * Generates an alternate version of an existing diary (either rewriting an observer diary back
 * into first-person, or rewriting into restrained record mode) while preserving the original
 * diary untouched so the user can switch freely between versions.
 */
class RewriteDiaryVersionUseCase(
    private val diaryRepository: DiaryRepository,
    private val observerRepository: ObserverRepository,
    private val generateDiaryUseCase: GenerateDiaryUseCase,
    private val generateObserverDiaryUseCase: GenerateObserverDiaryUseCase,
    private val ensurePresetObserversUseCase: EnsurePresetObserversUseCase
) {
    suspend fun rewriteAsFirstPerson(sourceDiary: DiaryWithAssets): RewriteDiaryOutcome {
        val rootId = sourceDiary.entry.sourceDiaryId ?: sourceDiary.entry.id
        val outcome = generateDiaryUseCase.generate(
            localDate = sourceDiary.entry.localDate,
            assets = sourceDiary.assets,
            userHint = null,
            existingDiaryId = null
        )
        return when (outcome) {
            is GenerationOutcome.Success -> {
                val linkedEntry = outcome.diary.entry.copy(
                    observerId = null,
                    perspective = Perspective.FIRST,
                    unknowns = null,
                    sourceDiaryId = rootId
                )
                diaryRepository.upsertDiary(linkedEntry)
                RewriteDiaryOutcome.Success(outcome.diary.copy(entry = linkedEntry))
            }
            is GenerationOutcome.ParseFallbackDraft -> {
                val linkedEntry = outcome.diary.entry.copy(
                    observerId = null,
                    perspective = Perspective.FIRST,
                    unknowns = null,
                    sourceDiaryId = rootId
                )
                diaryRepository.upsertDiary(linkedEntry)
                RewriteDiaryOutcome.Success(outcome.diary.copy(entry = linkedEntry))
            }
            is GenerationOutcome.Failure -> RewriteDiaryOutcome.Failure(outcome.error)
        }
    }

    suspend fun rewriteWithObserverId(sourceDiary: DiaryWithAssets, targetObserverId: String): RewriteDiaryOutcome {
        ensurePresetObserversUseCase()
        val observer = observerRepository.getById(targetObserverId)
            ?: return RewriteDiaryOutcome.Failure(
                error = AppError(ErrorKind.UNKNOWN, "未找到指定的观测者"),
                userMessage = "未找到指定的观测者"
            )
        return rewriteWithObserver(sourceDiary, observer)
    }

    suspend fun rewriteWithObserver(sourceDiary: DiaryWithAssets, targetObserver: Observer): RewriteDiaryOutcome {
        val rootId = sourceDiary.entry.sourceDiaryId ?: sourceDiary.entry.id
        val outcome = generateObserverDiaryUseCase.generate(
            observer = targetObserver,
            localDate = sourceDiary.entry.localDate,
            assets = sourceDiary.assets,
            userHint = null,
            perspective = Perspective.SECOND,
            existingDiaryId = null,
            sourceDiaryId = rootId
        )
        return when (outcome) {
            is ObserverGenerationOutcome.Success -> RewriteDiaryOutcome.Success(outcome.diary)
            is ObserverGenerationOutcome.ParseFallbackDraft -> RewriteDiaryOutcome.Success(outcome.diary)
            is ObserverGenerationOutcome.EmptyFacts -> RewriteDiaryOutcome.Failure(
                error = AppError(ErrorKind.UNKNOWN, outcome.userMessage, retryable = false),
                userMessage = outcome.userMessage
            )
            is ObserverGenerationOutcome.Failure -> RewriteDiaryOutcome.Failure(outcome.error)
        }
    }
}
