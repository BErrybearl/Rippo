package dev.rippo.app.data.api

import dev.rippo.app.core.richtext.WeiboEmoticonRegistry
import dev.rippo.app.domain.model.RippoPost
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl

private val AJ_SUCCESS_CODES = setOf("100000", "0", "200")

/**
 * 发现域（自 `WeiboActionApi` 按业务域拆出，行为不变）：热搜/搜索微博/超话/表情配置。
 */
class WeiboDiscoverApi(
    private val http: WeiboHttpExecutor,
    private val parser: WeiboDtoParser = WeiboDtoParser(),
    private val mobileBaseUrl: String = WeiboApiClient.DEFAULT_MOBILE_BASE_URL,
    private val webBaseUrl: String = WeiboApiClient.DEFAULT_WEB_BASE_URL
) {

    suspend fun fetchHotSearch(): List<HotSearchItem> {
        val root = http.parseRoot(http.executeGet("$webBaseUrl/ajax/side/hotSearch"))
        val data = root["data"]
        val realtime = arrayFrom(data, "realtime", "hot", "list")
            ?: (data as? JsonArray).orEmpty()
        val promoted = listOf("ads", "ad", "promotions", "promotion", "commercial")
            .mapNotNull { key -> (data as? JsonObject)?.get(key) as? JsonArray }
            .flatMap { it.toList() }

        return (realtime.toList() + promoted).mapIndexedNotNull { index, element ->
            val item = element as? JsonObject ?: return@mapIndexedNotNull null
            val isPromoted = isPromotedHotSearch(item)
            HotSearchItem(
                rank = item.intValue("realpos", "rank").takeIf { it > 0 } ?: (index + 1),
                title = item.stringValue("word", "title", "note", "name"),
                heatText = item.stringValue("num", "raw_hot", "heat", "hot_value"),
                badge = item.stringValue("label_name", "label", "badge", "tag"),
                isPromoted = isPromoted
            )
        }
    }

    suspend fun searchPosts(query: String, page: Int = 1): List<RippoPost> {
        require(query.isNotBlank()) { "query must not be blank" }
        require(page > 0) { "page must be positive" }
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", "100103type=1&q=$query")
            .addQueryParameter("page_type", "searchall")
            .addQueryParameter("page", page.toString())
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        val mblogs = mutableListOf<JsonObject>()
        collectMblogs(root["data"], mblogs)
        return mblogs.mapNotNull { element ->
            mapPostSafely(parser, element)
        }
    }

    /**
     * "My super topics" list via `GET m.weibo.cn/api/container/getIndex`
     * with `containerid=100803_-_followsuper`.
     */
    suspend fun fetchMySuperTopics(): List<SuperTopicSummary> {
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", WeiboActionApi.FOLLOW_SUPER_CONTAINER_ID)
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        return superTopicObjects(root["data"]).mapNotNull { element ->
            mapSuperTopic(element)
        }
    }

    /**
     * Super-topic post feed via `GET m.weibo.cn/api/container/getIndex?containerid=<containerId>`
     * (optionally `since_id=<sinceId>`); cards' `mblog` objects (or raw statuses) are mapped as posts.
     */
    suspend fun fetchSuperTopicFeed(containerId: String, sinceId: String? = null): List<RippoPost> {
        require(containerId.isNotBlank()) { "containerId must not be blank" }
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", containerId)
            .apply {
                if (!sinceId.isNullOrBlank()) addQueryParameter("since_id", sinceId)
            }
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        val mblogs = mutableListOf<JsonObject>()
        collectMblogs(root["data"], mblogs)
        return mblogs.mapNotNull { mapPostSafely(parser, it) }
    }

    /**
     * Super-topic check-in via the official desktop AJ bridge:
     * `GET weibo.com/p/aj/general/button?ajwvr=6&api=http://i.huati.weibo.com/aj/super/checkin&id=<containerId>&status=0&texta=签到&textb=已签到`.
     */
    suspend fun checkInSuperTopic(containerId: String) {
        require(containerId.isNotBlank()) { "containerId must not be blank" }
        val url = "$webBaseUrl/p/aj/general/button".toHttpUrl().newBuilder()
            .addQueryParameter("ajwvr", "6")
            .addQueryParameter("api", WeiboActionApi.SUPER_TOPIC_CHECKIN_API)
            .addQueryParameter("id", containerId)
            .addQueryParameter("status", "0")
            .addQueryParameter("texta", "签到")
            .addQueryParameter("textb", "已签到")
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        val code = root.stringValue("code")
        if (code.isNotBlank() && code !in AJ_SUCCESS_CODES) {
            val kind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, null)
            throw WeiboApiException(
                httpStatus = 200,
                message = kind.generalUserMessage,
                failureKind = kind,
                responseShape = OnlineResponseShape.JSON_OBJECT
            )
        }
    }

    /**
     * Best-effort fetch of Weibo's emoticon dictionary via `GET weibo.com/ajax/statuses/config`.
     */
    suspend fun fetchEmoticonConfig(): Int {
        val body = http.executeFavoritesGet(
            url = "$webBaseUrl/ajax/statuses/config",
            headers = mapOf(
                "Referer" to "${WeiboActionApi.WEB_ORIGIN}/",
                "X-Requested-With" to "XMLHttpRequest",
            ),
        )
        return WeiboEmoticonRegistry.registerFromConfigJson(body)
    }

    private fun isPromotedHotSearch(item: JsonObject): Boolean {
        if (item.boolValue("is_ad", "isAd", "is_promoted", "promoted")) return true
        if (item.intValue("ad_type", "promotion_type", "promotion") > 0) return true
        val kind = item.stringValue("type", "category", "item_type").lowercase()
        if (kind in setOf("ad", "ads", "promotion", "promoted", "commercial")) return true
        val badge = item.stringValue("label_name", "label", "badge", "tag")
        return badge.contains("荐") ||
            badge.contains("广告") ||
            badge.contains("推广") ||
            badge.equals("商", ignoreCase = true)
    }

    private fun mapSuperTopic(item: JsonObject): SuperTopicSummary? {
        val id = item.stringValue("containerid", "container_id", "idstr", "id", "itemid", "topic_id", "oid")
        val name = item.stringValue("topic_name", "name", "title", "page_title")
        if (id.isBlank() && name.isBlank()) return null
        val desc1 = item.stringValue("desc1", "desc", "subtitle")
        val desc2 = item.stringValue("desc2", "desc_2")
        val level = item.intValue("level_num", "level", "current_level").takeIf { it > 0 }
            ?: Regex("(?:等级|Lv\\.?|Lv)\\s*(\\d+)", RegexOption.IGNORE_CASE)
                .find(desc1)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: 1
        val memberCountText = formatMemberCount(item).ifBlank {
            Regex("(?:粉丝|成员|关注)\\s*([0-9.]+\\s*[万亿]?)")
                .find(desc2)?.groupValues?.getOrNull(1)?.trim()
                .orEmpty()
                .ifBlank { desc2 }
        }
        val checkedIn = item.boolValue(
            "is_sign", "is_sign_in", "is_checkin", "is_check_in", "is_checked", "checked_in"
        ) || item.intValue("sign_status", "checkin_status") == 1 ||
            desc1.contains("已签到") || desc1.contains("已签") || desc2.contains("已签到")
        return SuperTopicSummary(
            id = id,
            name = name,
            level = level,
            memberCountText = memberCountText,
            isCheckedIn = checkedIn
        )
    }

    private fun superTopicObjects(data: JsonElement?): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        val raw = when (data) {
            is JsonArray -> data.toList()
            is JsonObject -> {
                val cards = data["cards"] as? JsonArray
                if (cards != null) {
                    cards.toList()
                } else {
                    locateArray(
                        data,
                        preferredKeys = listOf("cards", "card_group", "cardGroup", "list", "topics", "super_topics", "items")
                    )?.toList().orEmpty()
                }
            }
            else -> emptyList()
        }
        raw.forEach { element ->
            (element as? JsonObject)?.let { addSuperTopicCandidates(it, out) }
        }
        return out
    }

    private fun addSuperTopicCandidates(item: JsonObject, output: MutableList<JsonObject>) {
        val group = item["card_group"] as? JsonArray ?: item["cardGroup"] as? JsonArray
        if (group != null) {
            group.forEach { element ->
                (element as? JsonObject)?.let { addSuperTopicCandidates(it, output) }
            }
            return
        }
        output.add(item)
    }

    private fun formatMemberCount(item: JsonObject): String {
        val raw = item.stringValue(
            "followers_count_text",
            "member_count_text",
            "fans_count_text",
            "followers_count",
            "member_count",
            "fans_count",
            "users_count"
        )
        val number = raw.toLongOrNull() ?: return raw
        return when {
            number >= 100_000_000L -> String.format("%.1f亿", number / 100_000_000.0)
            number >= 10_000L -> String.format("%.1f万", number / 10_000.0)
            else -> number.toString()
        }
    }

    // ---- parsing: actions / posts / ids ----

    private fun arrayFrom(element: JsonElement?, vararg keys: String): JsonArray? {
        val item = element as? JsonObject ?: return null
        for (key in keys) {
            val value = item[key] as? JsonArray
            if (value != null) return value
        }
        return null
    }
}
