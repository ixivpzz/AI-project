package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.Fact
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Converts local source assets, optional user note, and historical diary summaries into
 * structured atomic [Fact] items. Keeps OCR summaries compact and never stuffs raw walls of text
 * into [Fact.what].
 */
class ExtractFactsUseCase(private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault) {
    fun extract(
        localDate: String,
        assets: List<SourceAsset>,
        userHint: String? = null,
        defaultPlace: String? = null,
        historicalDiaries: List<DiaryWithAssets> = emptyList()
    ): List<Fact> {
        val zoneId = zoneIdProvider()
        val fallbackDayMillis = defaultDayMillis(localDate, zoneId)
        val facts = mutableListOf<Fact>()
        var nextIndex = 1

        assets.sortedBy { it.takenAt ?: Long.MAX_VALUE }.forEach { asset ->
            val factTime = asset.takenAt ?: fallbackDayMillis
            val source = when (asset.kind) {
                AssetKind.PHOTO -> FactSource.PHOTO
                AssetKind.SCREENSHOT -> FactSource.SCREENSHOT
            }
            val ocrSummary = sanitizeCompactText(asset.ocrText, MAX_OCR_SUMMARY_CHARS)
            val description = buildAssetDescription(asset, source)
            facts += Fact(
                id = "f${nextIndex++}",
                time = factTime,
                place = defaultPlace?.trim()?.takeIf { it.isNotEmpty() },
                what = description,
                source = source,
                ocrText = ocrSummary,
                assetId = asset.id
            )

            if (asset.lat != null && asset.lng != null) {
                val formattedCoords = String.format(Locale.US, "%.2f, %.2f", asset.lat, asset.lng)
                facts += Fact(
                    id = "f${nextIndex++}",
                    time = factTime,
                    place = defaultPlace?.trim()?.takeIf { it.isNotEmpty() } ?: formattedCoords,
                    what = "位置记录（约 $formattedCoords）",
                    source = FactSource.LOCATION,
                    assetId = asset.id
                )
            }
        }

        val cleanedHint = sanitizeCompactText(userHint, MAX_NOTE_SUMMARY_CHARS)
        if (cleanedHint != null) {
            facts += Fact(
                id = "f${nextIndex++}",
                time = fallbackDayMillis,
                place = defaultPlace?.trim()?.takeIf { it.isNotEmpty() },
                what = cleanedHint,
                source = FactSource.NOTE
            )
        }

        historicalDiaries
            .filter { it.entry.localDate != localDate }
            .sortedByDescending { it.entry.localDate }
            .take(MAX_HISTORICAL_DIARY_FACTS)
            .forEach { past ->
                val summary = buildHistoricalSummary(past)
                if (summary != null) {
                    facts += Fact(
                        id = "f${nextIndex++}",
                        time = defaultDayMillis(past.entry.localDate, zoneId),
                        place = null,
                        what = summary,
                        source = FactSource.PHOTO
                    )
                }
            }

        return facts
    }

    private fun buildAssetDescription(asset: SourceAsset, source: FactSource): String {
        val caption = sanitizeCompactText(asset.caption, MAX_CAPTION_CHARS)
        return when {
            caption != null -> caption
            source == FactSource.SCREENSHOT -> "保存了一张屏幕截图"
            else -> "拍下了一张照片"
        }
    }

    private fun buildHistoricalSummary(diary: DiaryWithAssets): String? {
        val title = sanitizeCompactText(diary.entry.title, MAX_CAPTION_CHARS)
        val firstLine = diary.entry.bodyMd
            .lineSequence()
            .map { it.trim().trimStart('#', '*', '-', '>', ' ') }
            .firstOrNull { it.isNotEmpty() }
            ?.let { sanitizeCompactText(it, MAX_HISTORY_EXCERPT_CHARS) }
        val combined = listOfNotNull(title, firstLine).distinct().joinToString("：")
        return combined.takeIf { it.isNotBlank() }?.let { "过往记录（${diary.entry.localDate}）：$it" }
    }

    private fun defaultDayMillis(localDate: String, zoneId: ZoneId): Long {
        val parsed = runCatching { LocalDate.parse(localDate) }.getOrElse { LocalDate.now(zoneId) }
        return parsed.atTime(LocalTime.of(DEFAULT_FALLBACK_HOUR, 0)).atZone(zoneId).toInstant().toEpochMilli()
    }

    private fun sanitizeCompactText(raw: String?, maxChars: Int): String? {
        val collapsed = raw?.replace(whitespaceRegex, " ")?.trim().orEmpty()
        return when {
            collapsed.isEmpty() -> null
            collapsed.length <= maxChars -> collapsed
            else -> collapsed.take(maxChars).trimEnd() + "…"
        }
    }

    companion object {
        const val MAX_OCR_SUMMARY_CHARS = 80
        const val MAX_NOTE_SUMMARY_CHARS = 120
        const val MAX_CAPTION_CHARS = 60
        const val MAX_HISTORY_EXCERPT_CHARS = 60
        const val MAX_HISTORICAL_DIARY_FACTS = 10
        private const val DEFAULT_FALLBACK_HOUR = 18
        private val whitespaceRegex = Regex("""\s+""")
    }
}
