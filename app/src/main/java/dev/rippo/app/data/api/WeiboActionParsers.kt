package dev.rippo.app.data.api

import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** 微博接口共享 JSON 取值与模型解析辅助（原 `WeiboActionApi` 私有成员原样迁出，同包 internal）。 */

private val FLEXIBLE_COUNT_REGEX = Regex("^(-?\\d+(?:\\.\\d+)?)\\s*([万亿wWkK]?)$")

internal fun JsonObject.objValue(vararg keys: String): JsonObject? {
    for (key in keys) {
        val value = this[key] as? JsonObject
        if (value != null) return value
    }
    return null
}

internal fun JsonObject.stringValue(vararg keys: String): String {
    for (key in keys) {
        val value = this[key] ?: continue
        val text = when (value) {
            is JsonPrimitive -> value.contentOrNull
            else -> null
        }
        if (!text.isNullOrBlank()) return text
    }
    return ""
}

internal fun JsonObject.intValue(vararg keys: String): Int {
    for (key in keys) {
        val value = this[key] ?: continue
        primitiveInt(value)?.let { return it }
    }
    return 0
}

internal fun JsonObject.boolValue(vararg keys: String): Boolean {
    for (key in keys) {
        val value = this[key] as? JsonPrimitive ?: continue
        value.booleanOrNull?.let { return it }
        value.intOrNull?.let { return it != 0 }
        val normalized = value.contentOrNull?.trim()?.lowercase()
        if (normalized in setOf("true", "1", "yes")) return true
        if (normalized in setOf("false", "0", "no")) return false
    }
    return false
}

internal fun JsonObject.hasAnyKey(vararg keys: String): Boolean = keys.any { containsKey(it) }

internal fun primitiveInt(value: JsonElement): Int? {
    val primitive = value as? JsonPrimitive ?: return null
    primitive.intOrNull?.let { return it }
    val raw = primitive.contentOrNull?.trim()?.replace(",", "") ?: return null
    if (raw.isEmpty()) return null
    raw.toIntOrNull()?.let { return it }
    val match = FLEXIBLE_COUNT_REGEX.matchEntire(raw)
        ?: return raw.toDoubleOrNull()?.toInt()
    val number = match.groupValues[1].toDoubleOrNull() ?: return null
    val multiplier = when (match.groupValues[2]) {
        "万", "w", "W" -> 10_000.0
        "亿" -> 100_000_000.0
        "k", "K" -> 1_000.0
        else -> 1.0
    }
    return (number * multiplier).toLong()
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()
}

internal fun nestedUrl(value: JsonElement?): String = when (value) {
    is JsonPrimitive -> value.contentOrNull.orEmpty()
    is JsonObject -> value.stringValue("url", "large_url", "original_url")
    else -> ""
}

internal fun locateArray(
    element: JsonElement?,
    preferredKeys: List<String>,
    depth: Int = 0
): JsonArray? {
    if (element is JsonArray) return element
    if (element !is JsonObject || depth > 3) return null
    for (key in preferredKeys) {
        val value = element[key]
        if (value is JsonArray) return value
        locateArray(value, preferredKeys, depth + 1)?.let { return it }
    }
    for ((key, value) in element) {
        if (key in preferredKeys) continue
        locateArray(value, preferredKeys, depth + 1)?.let { return it }
    }
    return null
}

internal fun collectMblogs(element: JsonElement?, output: MutableList<JsonObject>) {
    when (element) {
        is JsonArray -> element.forEach { collectMblogs(it, output) }
        is JsonObject -> {
            val mblog = element["mblog"] as? JsonObject
            if (mblog != null) {
                output.add(mblog)
                return
            }
            if (element.objValue("user") != null &&
                !element.hasAnyKey("card_type", "card_group", "cards") &&
                element.hasAnyKey("idstr", "mid", "id", "mblogid", "mblog_id") &&
                element.hasAnyKey("text_raw", "text")
            ) {
                output.add(element)
                return
            }
            element.values.forEach { collectMblogs(it, output) }
        }
        else -> Unit
    }
}

internal fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())

internal fun extractAvatarUrl(item: JsonObject?): String =
    WeiboDtoParser.pickAvatarUrl(item)

internal fun parseUser(item: JsonObject?): RippoUser {
    if (item == null) return RippoUser(id = "", screenName = "")
    val vip = WeiboDtoParser.resolveUserVip(item)
    return RippoUser(
        id = item.stringValue("idstr", "id", "uid"),
        screenName = item.stringValue("screen_name", "name", "nickname"),
        avatarUrl = extractAvatarUrl(item),
        verified = item.boolValue("verified", "is_verified") ||
            item.intValue("verified_type") > 0,
        verifiedReason = item.stringValue("verified_reason", "verified_reason_text", "verifiedReason"),
        remark = item.stringValue("remark", "remark_name"),
        verifiedType = if (item.hasAnyKey("verified_type", "verifiedType")) {
            item.intValue("verified_type", "verifiedType")
        } else {
            -1
        },
        verifiedTypeExt = item.intValue("verified_type_ext", "verifiedTypeExt"),
        mbRank = vip.mbRank,
        mbType = vip.mbType,
        svip = vip.svip,
        vvip = vip.vvip
    )
}

internal fun extractOptionalTotal(obj: JsonObject?): Int? {
    if (obj == null) return null
    val keys = arrayOf("total_number", "totalNumber", "total_count", "totalCount", "total")
    for (key in keys) {
        val value = obj[key] ?: continue
        primitiveInt(value)?.let { if (it >= 0) return it }
    }
    return null
}

internal fun mapPostSafely(parser: WeiboDtoParser, status: JsonObject): RippoPost? =
    runCatching { parser.mapStatusObject(status) }
        .onFailure { if (it is CancellationException) throw it }
        .getOrNull()


/**
 * 从评论 source 的短地域文本里提取属地：常见形如「来自 广东」「广东」；
 * 含设备/客户端字样的片段一律过滤（如「iPhone客户端」「Android客户端」）。
 */
internal fun regionFromCommentSource(source: String): String {
    val text = WeiboDtoParser.stripHtml(source).trim()
    if (text.isEmpty()) return ""
    val cleaned = text.removePrefix("来自").trim()
    val deviceHints = listOf("客户端", "iPhone", "Android", "手机", "iPad", "网页", "web", "Web")
    val region = cleaned
        .split(Regex("[\\s·,，]+"))
        .filter { it.isNotBlank() }
        .firstOrNull { token -> deviceHints.none { hint -> token.contains(hint, ignoreCase = true) } }
        .orEmpty()
    return WeiboDtoParser.normalizeRegionName(region)
}
