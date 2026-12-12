package io.github.ixivpzz.aidiary.ui.generate

import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.ScannedPhoto
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.usecase.BuildPromptUseCase

internal fun mergeGroupedPhotos(
    current: Map<String, List<ScannedPhoto>>,
    incoming: Map<String, List<ScannedPhoto>>
): Map<String, List<ScannedPhoto>> {
    val combined = LinkedHashMap<String, MutableList<ScannedPhoto>>()
    current.forEach { (date, photos) ->
        combined.getOrPut(date) { mutableListOf() }.addAll(photos)
    }
    incoming.forEach { (date, photos) ->
        combined.getOrPut(date) { mutableListOf() }.addAll(photos)
    }
    val comparator = compareBy<ScannedPhoto, Long?>(nullsLast()) { it.takenAt }.thenBy { it.uri }
    val sortedResult = LinkedHashMap<String, List<ScannedPhoto>>(combined.size)
    combined.keys.sortedDescending().forEach { date ->
        sortedResult[date] = combined.getValue(date)
            .distinctBy { it.uri }
            .sortedWith(comparator)
    }
    return sortedResult
}

internal fun resetTransientOutcome(phase: GeneratePhase): GeneratePhase = if (phase is GeneratePhase.Error ||
    phase is GeneratePhase.ParseFallback ||
    phase is GeneratePhase.EmptyFacts
) {
    GeneratePhase.Idle
} else {
    phase
}

internal fun ScannedPhoto.toSourceAsset(diaryId: String): SourceAsset = SourceAsset(
    id = id,
    diaryId = diaryId,
    kind = kind,
    uri = uri,
    takenAt = takenAt,
    lat = lat,
    lng = lng,
    ocrText = ocrText,
    hash = hash
)

internal fun fallbackEntryShell(fallback: GeneratePhase.ParseFallback, now: Long): DiaryEntry = DiaryEntry(
    id = fallback.diaryId,
    localDate = fallback.localDate,
    title = null,
    bodyMd = "",
    mood = null,
    status = DiaryStatus.DRAFT,
    model = null,
    promptVersion = BuildPromptUseCase.PROMPT_VERSION,
    createdAt = now,
    updatedAt = now
)
