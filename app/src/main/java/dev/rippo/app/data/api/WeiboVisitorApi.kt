package dev.rippo.app.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl

private val VISITOR_VIP_KEYWORDS = listOf("svip", "vip", "会员", "权限", "开通")

/**
 * 访客域（自 `WeiboActionApi` 按业务域拆出，行为不变）：在线访客记录与 VIP 权限兜底。
 */
class WeiboVisitorApi(
    private val http: WeiboHttpExecutor,
    private val mobileBaseUrl: String = WeiboApiClient.DEFAULT_MOBILE_BASE_URL,
    private val webBaseUrl: String = WeiboApiClient.DEFAULT_WEB_BASE_URL
) {

    /**
     * Queries online profile visitors defensively across desktop and mobile endpoints.
     * Never fabricates visitor rows: when Weibo returns empty or gates access for non-SVIP
     * accounts, returns an honest [VisitorFetchResult.notice] and [VisitorFetchResult.requiresVip].
     */
    suspend fun fetchProfileVisitors(uid: String): VisitorFetchResult {
        val targetUid = uid.trim()
        require(targetUid.isNotBlank()) { "uid must not be blank" }

        val webUrl = "$webBaseUrl/ajax/profile/visitors".toHttpUrl().newBuilder()
            .addQueryParameter("uid", targetUid)
            .build()
        val webHeaders = mapOf(
            "Referer" to "${WeiboActionApi.WEB_ORIGIN}/u/$targetUid",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        var detectedVipGate = false
        var firstFailure: Throwable? = null

        val desktopOutcome = try {
            val rawBody = http.executeFavoritesGet(webUrl.toString(), webHeaders)
            val root = http.parseJsonObject(rawBody)
            if (isVisitorVipGatedPayload(root, rawBody)) {
                detectedVipGate = true
                null
            } else {
                val ok = root["ok"]?.let { primitiveInt(it) }
                if (ok != null && ok != 1) {
                    firstFailure = WeiboApiException(
                        httpStatus = 200,
                        weiboOk = ok,
                        message = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok).generalUserMessage,
                        failureKind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok),
                        responseShape = OnlineResponseShape.JSON_OBJECT,
                    )
                    null
                } else {
                    parseVisitorEntries(root)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (error is WeiboApiException && error.httpStatus == 403) {
                detectedVipGate = true
            }
            firstFailure = error
            null
        }
        if (desktopOutcome != null && desktopOutcome.isNotEmpty()) {
            return VisitorFetchResult(visitors = desktopOutcome)
        }

        val mobileUrl = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", WeiboActionApi.VISITORS_CONTAINER_ID)
            .build()
        val mobileHeaders = mapOf(
            "Referer" to "${WeiboActionApi.MOBILE_ORIGIN}/u/$targetUid",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        val mobileOutcome = try {
            val rawBody = http.executeFavoritesGet(mobileUrl.toString(), mobileHeaders)
            val root = http.parseJsonObject(rawBody)
            if (isVisitorVipGatedPayload(root, rawBody)) {
                detectedVipGate = true
                null
            } else {
                val ok = root["ok"]?.let { primitiveInt(it) }
                if (ok != null && ok != 1) {
                    if (firstFailure == null) {
                        firstFailure = WeiboApiException(
                            httpStatus = 200,
                            weiboOk = ok,
                            message = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok).generalUserMessage,
                            failureKind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok),
                            responseShape = OnlineResponseShape.JSON_OBJECT,
                        )
                    }
                    null
                } else {
                    parseVisitorEntries(root)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (error is WeiboApiException && error.httpStatus == 403) {
                detectedVipGate = true
            }
            if (firstFailure == null) firstFailure = error
            null
        }
        if (mobileOutcome != null && mobileOutcome.isNotEmpty()) {
            return VisitorFetchResult(visitors = mobileOutcome)
        }

        if (detectedVipGate) {
            return VisitorFetchResult(
                visitors = emptyList(),
                notice = WeiboActionApi.VISITOR_VIP_NOTICE,
                requiresVip = true,
            )
        }
        if (firstFailure != null && desktopOutcome == null && mobileOutcome == null) {
            val kind = OnlineFailureKind.fromThrowable(firstFailure)
            val notice = when (kind) {
                OnlineFailureKind.NEED_LOGIN -> "登录状态已失效，请重新登录后再查看在线访客。"
                OnlineFailureKind.OFFLINE -> "网络连接不可用，请检查网络后重试。"
                else -> WeiboActionApi.VISITOR_UNAVAILABLE_NOTICE
            }
            return VisitorFetchResult(
                visitors = emptyList(),
                notice = notice,
                requiresVip = false,
            )
        }
        return VisitorFetchResult(
            visitors = emptyList(),
            notice = WeiboActionApi.VISITOR_EMPTY_NOTICE,
            requiresVip = false,
        )
    }

    private fun isVisitorVipGatedPayload(root: JsonObject, rawBody: String): Boolean {
        val ok = root["ok"]?.let { primitiveInt(it) }
        val dataObj = root.objValue("data")
        if (root.boolValue("need_vip", "is_vip_only", "vip_only", "require_vip") ||
            dataObj?.boolValue("need_vip", "is_vip_only", "vip_only", "require_vip") == true
        ) {
            return true
        }
        val msg = listOf(
            root.stringValue("msg", "message", "error"),
            dataObj?.stringValue("msg", "message", "error", "tips").orEmpty(),
        ).joinToString(" ").lowercase()
        val hasVipKeyword = VISITOR_VIP_KEYWORDS.any { msg.contains(it) } ||
            (ok != null && ok != 1 && VISITOR_VIP_KEYWORDS.any { rawBody.lowercase().contains(it) })
        return hasVipKeyword
    }

    private fun parseVisitorEntries(root: JsonObject): List<VisitorEntry> {
        val rawObjects = mutableListOf<JsonObject>()
        val data = root["data"]
        val directList = (data as? JsonArray)
            ?: (data as? JsonObject)?.let { obj ->
                (obj["visitors"] as? JsonArray)
                    ?: (obj["users"] as? JsonArray)
                    ?: (obj["list"] as? JsonArray)
                    ?: (obj["items"] as? JsonArray)
            }
            ?: (root["visitors"] as? JsonArray)
            ?: (root["users"] as? JsonArray)
            ?: (root["list"] as? JsonArray)
        if (directList != null) {
            directList.filterIsInstance<JsonObject>().forEach { rawObjects.add(it) }
        } else {
            val cards = (data as? JsonObject)?.get("cards") ?: root["cards"]
            collectVisitorObjects(cards, rawObjects, depth = 0)
        }
        val byKey = LinkedHashMap<String, VisitorEntry>()
        for (obj in rawObjects) {
            val userObj = obj.objValue("user") ?: obj
            val user = parseUser(userObj)
            if (user.id.isBlank() && user.screenName.isBlank()) continue
            val key = user.id.ifBlank { "name:${user.screenName.lowercase()}" }
            if (byKey.containsKey(key)) continue
            val visitedAt = obj.stringValue("visited_at", "visit_time", "last_visit_time", "created_at", "time")
                .ifBlank { if (userObj !== obj) obj.stringValue("desc1", "desc") else "" }
            val visitCount = obj.intValue("visit_count", "visitCount", "count").takeIf { it > 0 } ?: 1
            val source = obj.stringValue("source", "from")
                .ifBlank { if (userObj !== obj) obj.stringValue("desc2") else "" }
            byKey[key] = VisitorEntry(
                user = user,
                visitedAtText = WeiboDtoParser.stripHtml(visitedAt),
                visitCount = visitCount,
                source = WeiboDtoParser.stripHtml(source),
            )
        }
        return byKey.values.toList()
    }

    private fun collectVisitorObjects(
        element: JsonElement?,
        output: MutableList<JsonObject>,
        depth: Int,
    ) {
        if (element == null || depth > 6) return
        when (element) {
            is JsonArray -> element.forEach { collectVisitorObjects(it, output, depth + 1) }
            is JsonObject -> {
                if (element.objValue("user") != null) {
                    output.add(element)
                    return
                }
                val group = element["card_group"] as? JsonArray ?: element["cardGroup"] as? JsonArray
                if (group != null) {
                    collectVisitorObjects(group, output, depth + 1)
                }
                val nestedCards = element["cards"] as? JsonArray
                if (nestedCards != null) {
                    collectVisitorObjects(nestedCards, output, depth + 1)
                }
            }
            else -> Unit
        }
    }
}
