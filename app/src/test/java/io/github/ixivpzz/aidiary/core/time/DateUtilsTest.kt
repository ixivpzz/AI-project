package io.github.ixivpzz.aidiary.core.time

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DateUtilsTest {
    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val utcZone = ZoneOffset.UTC

    @Test
    fun `epochMillisToLocalDate respects target timezone`() {
        val instant = Instant.parse("2026-12-06T18:30:00Z").toEpochMilli()

        assertEquals("2026-12-06", DateUtils.epochMillisToLocalDate(instant, utcZone))
        assertEquals("2026-12-07", DateUtils.epochMillisToLocalDate(instant, shanghaiZone))
    }

    @Test
    fun `todayLocalDate matches ISO local date format`() {
        val today = DateUtils.todayLocalDate(shanghaiZone)
        assertTrue(Regex("""^\d{4}-\d{2}-\d{2}$""").matches(today))
    }

    @Test
    fun `formatDisplayDateZh formats date and weekday in Chinese`() {
        assertEquals("2026年12月6日 周日", DateUtils.formatDisplayDateZh("2026-12-06"))
        assertEquals("2026年1月5日 周一", DateUtils.formatDisplayDateZh("2026-01-05"))
        assertEquals("2024年2月29日 周四", DateUtils.formatDisplayDateZh("2024-02-29"))
    }

    @Test
    fun `formatDisplayDateZh falls back safely on invalid date`() {
        assertEquals("not-a-date", DateUtils.formatDisplayDateZh("not-a-date"))
        assertEquals("", DateUtils.formatDisplayDateZh(""))
    }

    @Test
    fun `formatTimeHm formats hour and minute in target timezone`() {
        val instant = Instant.parse("2026-12-06T01:05:00Z").toEpochMilli()

        assertEquals("01:05", DateUtils.formatTimeHm(instant, utcZone))
        assertEquals("09:05", DateUtils.formatTimeHm(instant, shanghaiZone))
    }

    @Test
    fun `parseExifDateTimeToEpochMillis parses standard exif format with offset`() {
        val expected = Instant.parse("2026-12-06T06:30:15Z").toEpochMilli()

        assertEquals(
            expected,
            DateUtils.parseExifDateTimeToEpochMillis(
                exifDateTime = "2026:12:06 14:30:15",
                offsetTime = "+08:00",
                zoneId = utcZone
            )
        )
        assertEquals(
            expected,
            DateUtils.parseExifDateTimeToEpochMillis(
                exifDateTime = "2026:12:06 14:30:15",
                offsetTime = "+0800",
                zoneId = utcZone
            )
        )
    }

    @Test
    fun `parseExifDateTimeToEpochMillis falls back to zoneId when offset missing or invalid`() {
        val expected = Instant.parse("2026-12-06T06:30:15Z").toEpochMilli()

        assertEquals(
            expected,
            DateUtils.parseExifDateTimeToEpochMillis(
                exifDateTime = "2026:12:06 14:30:15",
                offsetTime = null,
                zoneId = shanghaiZone
            )
        )
        assertEquals(
            expected,
            DateUtils.parseExifDateTimeToEpochMillis(
                exifDateTime = "2026-12-06 14:30:15",
                offsetTime = "   :  ",
                zoneId = shanghaiZone
            )
        )
    }

    @Test
    fun `parseExifDateTimeToEpochMillis returns null for blank or invalid exif timestamps`() {
        assertNull(DateUtils.parseExifDateTimeToEpochMillis(null))
        assertNull(DateUtils.parseExifDateTimeToEpochMillis("   "))
        assertNull(DateUtils.parseExifDateTimeToEpochMillis("0000:00:00 00:00:00"))
        assertNull(DateUtils.parseExifDateTimeToEpochMillis("invalid-timestamp"))
    }
}
