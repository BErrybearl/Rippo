package dev.rippo.app.core.designsystem

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * 微博时间格式化：RFC-2822 / ISO-8601 / 常见服务端字符串
 * → `刚刚` / `5分钟前` / `3小时前` / `昨天 01:26` / `10-28 01:26`。
 * 纯 java.time 实现，无 Android 依赖，可在 JVM 单测中固定时钟验证；
 * 无法解析（含已是相对文案的）原样返回，调用方无需再做字符串兜底判断。
 */
object WeiboTimeFormatter {

    private val rfc2822 = DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy", Locale.ENGLISH)
    private val localDateTimePatterns = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm",
    ).map { DateTimeFormatter.ofPattern(it) }

    private val absoluteTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val absoluteMonthDayFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    private val absoluteFullFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val fullTimestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun format(
        createdAt: String,
        now: Instant = Instant.now(),
        showAbsoluteTime: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val parsed = parseToInstant(createdAt, zoneId) ?: return createdAt.trim()
        return formatInstant(parsed, now, showAbsoluteTime, zoneId)
    }

    /** 毫秒时钟版本（供测试注入固定 now 与时区）。 */
    fun format(
        createdAt: String,
        nowEpochMillis: Long,
        showAbsoluteTime: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = format(
        createdAt = createdAt,
        now = Instant.ofEpochMilli(nowEpochMillis),
        showAbsoluteTime = showAbsoluteTime,
        zoneId = zoneId,
    )

    fun formatInstant(
        created: Instant,
        now: Instant,
        showAbsoluteTime: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val createdZdt = created.atZone(zoneId)
        if (showAbsoluteTime) {
            return absoluteText(createdZdt, now.atZone(zoneId))
        }
        val diffSeconds = now.epochSecond - created.epochSecond
        return when {
            // 未来时间（时钟偏差）也归为刚刚，不出现负数文案。
            diffSeconds < 60 -> "刚刚"
            diffSeconds < 3600 -> "${diffSeconds / 60}分钟前"
            diffSeconds < 24 * 3600 && isSameDay(createdZdt, now.atZone(zoneId)) -> {
                "${diffSeconds / 3600}小时前"
            }
            else -> absoluteText(createdZdt, now.atZone(zoneId))
        }
    }

    /** 详情页精确日期时间：`yyyy-MM-dd HH:mm:ss`（无法解析时原样返回）。 */
    fun formatFullTimestamp(createdAt: String, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val parsed = parseToInstant(createdAt, zoneId) ?: return createdAt.trim()
        return parsed.atZone(zoneId).format(fullTimestampFormatter)
    }

    private fun absoluteText(created: ZonedDateTime, now: ZonedDateTime): String =
        when {
            isSameDay(created, now) -> created.format(absoluteTimeFormatter)
            isYesterday(created, now) -> "昨天 ${created.format(absoluteTimeFormatter)}"
            created.year == now.year -> created.format(absoluteMonthDayFormatter)
            else -> created.format(absoluteFullFormatter)
        }

    private fun isSameDay(a: ZonedDateTime, b: ZonedDateTime): Boolean =
        a.year == b.year && a.dayOfYear == b.dayOfYear

    private fun isYesterday(created: ZonedDateTime, now: ZonedDateTime): Boolean =
        created.toLocalDate() == now.toLocalDate().minusDays(1)

    internal fun parseToInstant(raw: String, zoneId: ZoneId): Instant? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        runCatching { return ZonedDateTime.parse(text, rfc2822).toInstant() }.let { }
        runCatching { return OffsetDateTime.parse(text).toInstant() }.let { }
        runCatching { return Instant.parse(text) }.let { }
        for (pattern in localDateTimePatterns) {
            try {
                return LocalDateTime.parse(text, pattern).atZone(zoneId).toInstant()
            } catch (_: DateTimeParseException) {
                // 尝试下一种格式
            }
        }
        // 纯数字：10 位秒 / 13 位毫秒时间戳
        val number = text.toLongOrNull()
        if (number != null) {
            return when {
                text.length >= 12 -> Instant.ofEpochMilli(number)
                text.length == 10 -> Instant.ofEpochSecond(number)
                else -> null
            }
        }
        return null
    }
}
