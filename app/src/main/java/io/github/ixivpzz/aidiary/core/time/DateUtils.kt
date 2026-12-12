package io.github.ixivpzz.aidiary.core.time

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Pure Kotlin date and EXIF timestamp utilities backed by java.time.
 */
object DateUtils {
    private val localDateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val timeHmFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    private val exifDateTimeFormatters: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss.SSS", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME
    )

    private val compactOffsetRegex = Regex("^([+-])(\\d{2})(\\d{2})$")
    private const val ZERO_EXIF_DATE_PREFIX = "0000:00:00"
    private const val ZERO_ISO_DATE_PREFIX = "0000-00-00"

    fun epochMillisToLocalDate(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis)
            .atZone(zoneId)
            .toLocalDate()
            .format(localDateFormatter)

    fun todayLocalDate(zoneId: ZoneId = ZoneId.systemDefault()): String =
        LocalDate.now(zoneId).format(localDateFormatter)

    fun formatDisplayDateZh(localDate: String): String {
        val parsed = try {
            LocalDate.parse(localDate.trim(), localDateFormatter)
        } catch (_: DateTimeParseException) {
            return localDate
        }
        val weekday = when (parsed.dayOfWeek) {
            DayOfWeek.MONDAY -> "周一"
            DayOfWeek.TUESDAY -> "周二"
            DayOfWeek.WEDNESDAY -> "周三"
            DayOfWeek.THURSDAY -> "周四"
            DayOfWeek.FRIDAY -> "周五"
            DayOfWeek.SATURDAY -> "周六"
            DayOfWeek.SUNDAY -> "周日"
        }
        return "${parsed.year}年${parsed.monthValue}月${parsed.dayOfMonth}日 $weekday"
    }

    fun formatTimeHm(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis)
            .atZone(zoneId)
            .toLocalTime()
            .format(timeHmFormatter)

    fun parseExifDateTimeToEpochMillis(
        exifDateTime: String?,
        offsetTime: String? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val normalized = exifDateTime
            ?.trim()
            ?.takeIf { raw ->
                raw.isNotEmpty() &&
                    !raw.startsWith(ZERO_EXIF_DATE_PREFIX) &&
                    !raw.startsWith(ZERO_ISO_DATE_PREFIX)
            }
        val localDateTime = normalized?.let(::parseLocalDateTimeOrNull)
        val parsedOffset = parseOffsetOrNull(offsetTime)
        return when {
            localDateTime == null -> null
            parsedOffset != null -> localDateTime.atOffset(parsedOffset).toInstant().toEpochMilli()
            else -> localDateTime.atZone(zoneId).toInstant().toEpochMilli()
        }
    }

    private fun parseLocalDateTimeOrNull(raw: String): LocalDateTime? {
        for (formatter in exifDateTimeFormatters) {
            try {
                return LocalDateTime.parse(raw, formatter)
            } catch (_: DateTimeParseException) {
                continue
            }
        }
        return null
    }

    private fun parseOffsetOrNull(offsetTime: String?): ZoneOffset? {
        val raw = offsetTime?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = compactOffsetRegex.matchEntire(raw)?.let { match ->
            "${match.groupValues[1]}${match.groupValues[2]}:${match.groupValues[3]}"
        } ?: raw
        return try {
            ZoneOffset.of(normalized)
        } catch (_: DateTimeException) {
            null
        }
    }
}
