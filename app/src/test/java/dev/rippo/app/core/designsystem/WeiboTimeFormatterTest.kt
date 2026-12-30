package dev.rippo.app.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class WeiboTimeFormatterTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    // 2024-10-28 12:00:00（Asia/Shanghai）
    private val now: Instant = Instant.parse("2024-10-28T04:00:00Z")

    private fun format(raw: String, absolute: Boolean = false): String =
        WeiboTimeFormatter.format(raw, now, showAbsoluteTime = absolute, zoneId = zone)

    @Test
    fun rfc2822RecentTimesBecomeRelative() {
        assertEquals("刚刚", format("Mon Oct 28 11:59:40 +0800 2024"))
        assertEquals("5分钟前", format("Mon Oct 28 11:55:00 +0800 2024"))
        assertEquals("59分钟前", format("Mon Oct 28 11:01:00 +0800 2024"))
        assertEquals("2小时前", format("Mon Oct 28 10:00:00 +0800 2024"))
    }

    @Test
    fun yesterdayAndOlderBecomeAbsolute() {
        assertEquals("昨天 01:26", format("Sun Oct 27 01:26:00 +0800 2024"))
        assertEquals("10-20 01:26", format("Sun Oct 20 01:26:00 +0800 2024"))
        assertEquals("2023-05-01 08:00", format("Mon May 01 08:00:00 +0800 2023"))
    }

    @Test
    fun isoAndLocalFormatsParse() {
        assertEquals("1小时前", format("2024-10-28T11:00:00+08:00"))
        assertEquals("01:26", format("2024-10-28T01:26:00+08:00", absolute = true))
        assertEquals("09:05", format("2024-10-28T09:05:00+08:00", absolute = true))
        assertEquals("1小时前", format("2024-10-28 11:00:00"))
        assertEquals("昨天 23:59", format("2024-10-27 23:59:00"))
    }

    @Test
    fun showAbsoluteTimeUsesClockTimeForToday() {
        assertEquals("11:55", format("Mon Oct 28 11:55:00 +0800 2024", absolute = true))
        assertEquals("昨天 01:26", format("Sun Oct 27 01:26:00 +0800 2024", absolute = true))
    }

    @Test
    fun unparseableAndRelativeTextPassThrough() {
        assertEquals("5分钟前", format("5分钟前"))
        assertEquals("刚刚", format("刚刚"))
        assertEquals("", format(""))
        assertEquals("未知时间", format("未知时间"))
    }

    @Test
    fun futureTimeAndEpochInputs() {
        assertEquals("刚刚", format("Mon Oct 28 12:05:00 +0800 2024"))
        val epochMillis = now.toEpochMilli() - 10 * 60_000L
        assertEquals("10分钟前", WeiboTimeFormatter.format("$epochMillis", nowEpochMillis = now.toEpochMilli(), zoneId = zone))
        val epochSeconds = (now.epochSecond - 3 * 3600).toString()
        assertEquals("3小时前", format(epochSeconds))
    }

    @Test
    fun formatFullTimestampReturnsExactDateTimeAndPassesThroughUnparseable() {
        assertEquals(
            "2024-10-28 11:55:00",
            WeiboTimeFormatter.formatFullTimestamp("Mon Oct 28 11:55:00 +0800 2024", zone)
        )
        assertEquals(
            "2024-10-28 01:26:00",
            WeiboTimeFormatter.formatFullTimestamp("2024-10-28T01:26:00+08:00", zone)
        )
        assertEquals(
            "2024-10-28 09:05:00",
            WeiboTimeFormatter.formatFullTimestamp("2024-10-28 09:05:00", zone)
        )
        assertEquals("5分钟前", WeiboTimeFormatter.formatFullTimestamp("5分钟前", zone))
        assertEquals("", WeiboTimeFormatter.formatFullTimestamp("", zone))
    }
}
