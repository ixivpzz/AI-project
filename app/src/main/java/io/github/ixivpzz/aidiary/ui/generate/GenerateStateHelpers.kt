package io.github.ixivpzz.aidiary.ui.generate

import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.ScannedPhoto
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.usecase.BuildPromptUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ExtractFactsUseCase
import io.github.ixivpzz.aidiary.domain.usecase.FactDropReason
import io.github.ixivpzz.aidiary.domain.usecase.FilterFactsUseCase
import io.github.ixivpzz.aidiary.domain.usecase.FilteredFactsResult

private val previewExtractor = ExtractFactsUseCase()
private val previewFilter = FilterFactsUseCase()

internal fun computeObserverScopePreview(
    observer: Observer?,
    localDate: String,
    photos: List<ScannedPhoto>,
    userHint: String,
    selectedPlace: PlaceScope?
): ObserverScopePreview? {
    val trimmedHint = userHint.trim().ifEmpty { null }
    return if (observer == null || (photos.isEmpty() && trimmedHint == null)) {
        null
    } else {
        val assets = photos.map { it.toSourceAsset(diaryId = "") }
        val extracted = previewExtractor.extract(
            localDate = localDate,
            assets = assets,
            userHint = trimmedHint,
            defaultPlace = selectedPlace?.displayNameZh
        )
        val filtered = previewFilter.filterDetailed(extracted, observer.knowScope, localDate)
        val hint = buildScopePreviewHint(observer, filtered, trimmedHint, selectedPlace)
        ObserverScopePreview(
            visibleCount = filtered.facts.size,
            droppedCount = filtered.droppedCount,
            hintMessage = hint
        )
    }
}

private fun buildScopePreviewHint(
    observer: Observer,
    filtered: FilteredFactsResult,
    trimmedHint: String?,
    selectedPlace: PlaceScope?
): String = when {
    filtered.facts.isNotEmpty() ->
        "「${observer.name}」当前可见 ${filtered.facts.size} 条素材" +
            if (filtered.droppedCount > 0) "（已按设定过滤 ${filtered.droppedCount} 条）" else ""
    PlaceScope.ALL !in observer.knowScope.places && selectedPlace == null -> {
        val needed = observer.knowScope.places.joinToString(" / ") { it.displayNameZh }
        "「${observer.name}」只看「$needed」场景，请先在下方点选场景，或切换到「阿刺」/「编号 07」"
    }
    filtered.dropCounts.maxByOrNull { it.value }?.key == FactDropReason.TIME_WINDOW_OUT_OF_SCOPE ->
        "「${observer.name}」仅在「${observer.knowScope.timeWindow.displayNameZh}」出现，当前素材时间不在范围内，可切换「阿刺」或「编号 07」"
    filtered.dropCounts.maxByOrNull { it.value }?.key == FactDropReason.SOURCE_OUT_OF_SCOPE &&
        trimmedHint != null &&
        FactSource.NOTE !in observer.knowScope.sources ->
        "「${observer.name}」不读取补充文字，请至少选择一张照片或换支持「笔记」的自定义观测者"
    else ->
        "「${observer.name}」当前可见 0 条素材，可调整场景或换一位观测者"
}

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
