package dev.rippo.app.data.api

import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl

private const val DEFAULT_GROUP_CHAT_COUNT = "20"

private val GROUP_CHAT_TYPE_VALUES = setOf("group", "groupchat", "group_chat", "fansgroup", "fans_group")

private val GROUP_PREVIEW_PREFIXES = listOf("粉丝群：", "粉丝群:", "铁粉群：", "铁粉群:", "群聊：", "群聊:")

private val GROUP_ID_REGEX = Regex("^\\d{13,20}$")

private val GROUP_QUERY_GID_REGEX = Regex("[?&](?:gid|group_id)=(\\d+)")

private val STATUS_URL_POST_ID_REGEX = Regex("/(?:status|detail)/([A-Za-z0-9]+)")

private val STATUS_QUERY_POST_ID_REGEX = Regex("[?&](?:mid|id|mblogid)=([A-Za-z0-9]+)")

/**
 * 消息域（自 `WeiboActionApi` 按业务域拆出，行为不变）：通知/私信会话/群聊查询与发送。
 */
class WeiboMessageApi(
    private val http: WeiboHttpExecutor,
    private val mobileBaseUrl: String = WeiboApiClient.DEFAULT_MOBILE_BASE_URL,
    private val webBaseUrl: String = WeiboApiClient.DEFAULT_WEB_BASE_URL,
    private val apiBaseUrl: String = WeiboActionApi.DEFAULT_WEBIM_BASE_URL
) {

    /**
     * Notifications through the real mobile message endpoints:
     * mentions -> `/message/mentionsAt`, comments -> `/message/cmt`,
     * likes -> `/message/attitude`, conversations -> `/message/msglist`.
     */
    suspend fun fetchNotifications(tab: String, page: Int = 1): List<NotificationItem> {
        require(page > 0) { "page must be positive" }
        val endpoint = when (tab.trim().lowercase()) {
            "mention", "mentions", "at", "at_me" -> "mentionsAt"
            "comment", "comments" -> "cmt"
            "like", "likes", "praise" -> "attitude"
            "message", "messages", "msglist", "conversation", "conversations" -> "msglist"
            else -> throw IllegalArgumentException("Unsupported notification tab: $tab")
        }
        val url = "$mobileBaseUrl/message/$endpoint".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        val data = root["data"]
        return if (endpoint == "msglist") {
            msglistConversationObjects(data).map { mapConversationAsNotification(it) }
        } else {
            parseNotificationList(data).map { mapNotification(it) }
        }
    }

    /**
     * Direct-message conversation list via `GET m.weibo.cn/message/msglist?page=`
     * (the real `data[]` array of conversations).
     */
    suspend fun fetchChatList(page: Int = 1): List<ChatConversationSummary> {
        require(page > 0) { "page must be positive" }
        val url = "$mobileBaseUrl/message/msglist".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        return msglistConversationObjects(root["data"]).mapNotNull { mapConversation(it) }
    }

    /**
     * Messages exchanged with one peer via `GET m.weibo.cn/api/chat/list?uid=<peerUid>`,
     * or inside a group chat via [fetchGroupChatMessages] when [isGroup] is true.
     * [uid] is mandatory: the 1:1 endpoint returns `errno=20002` when called without it.
     */
    suspend fun fetchChatMessages(
        uid: String,
        maxId: String? = null,
        isGroup: Boolean = false,
        myUid: String? = null
    ): List<ChatMessage> {
        val normalizedUid = uid.trim()
        if (isGroup) {
            return try {
                fetchGroupChatMessages(gid = normalizedUid, maxId = maxId, myUid = myUid)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (webimError: Throwable) {
                val mobileFallback = tryFetchMobileGroupChatMessages(
                    gid = normalizedUid,
                    maxId = maxId,
                    myUid = myUid
                )
                if (mobileFallback != null) mobileFallback else throw webimError
            }
        }
        require(normalizedUid.isNotBlank()) { "uid must not be blank" }
        val url = "$mobileBaseUrl/api/chat/list".toHttpUrl().newBuilder()
            .addQueryParameter("uid", normalizedUid)
            .apply {
                if (!maxId.isNullOrBlank()) addQueryParameter("max_id", maxId)
            }
            .build()
        return try {
            val root = http.parseRoot(http.executeGet(url.toString()))
            chatMessageObjects(root["data"]).mapNotNull { mapChatMessage(it, peerUid = normalizedUid) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (dmError: WeiboApiException) {
            if (GROUP_ID_REGEX.matches(normalizedUid)) {
                val groupMessages = try {
                    fetchGroupChatMessages(gid = normalizedUid, maxId = maxId, myUid = myUid)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    tryFetchMobileGroupChatMessages(gid = normalizedUid, maxId = maxId, myUid = myUid)
                }
                if (groupMessages != null) return groupMessages
            }
            throw dmError
        }
    }

    /**
     * Group chat messages via `GET api.weibo.com/webim/groupchat/query_messages.json`
     * with `Referer: https://api.weibo.com/chat/`.
     */
    suspend fun fetchGroupChatMessages(
        gid: String,
        maxId: String? = null,
        myUid: String? = null
    ): List<ChatMessage> {
        val groupId = gid.trim()
        require(groupId.isNotBlank()) { "gid must not be blank" }
        val url = "$apiBaseUrl/webim/groupchat/query_messages.json".toHttpUrl().newBuilder()
            .addQueryParameter("id", groupId)
            .addQueryParameter("count", DEFAULT_GROUP_CHAT_COUNT)
            .addQueryParameter("convert_emoji", "1")
            .addQueryParameter("query_sender", "1")
            .addQueryParameter("source", WeiboActionApi.WEBIM_SOURCE)
            .apply {
                if (!maxId.isNullOrBlank()) addQueryParameter("max_mid", maxId)
            }
            .build()
        val root = http.parseWebImRoot(
            http.executeFavoritesGet(
                url = url.toString(),
                headers = mapOf(
                    "Referer" to WeiboActionApi.WEBIM_CHAT_REFERER,
                    "Origin" to WeiboActionApi.DEFAULT_WEBIM_BASE_URL,
                    "X-Requested-With" to "XMLHttpRequest",
                    "Accept" to JSON_ACCEPT_HEADER
                )
            )
        )
        return parseGroupChatMessages(root, myUid = myUid)
    }

    private suspend fun tryFetchMobileGroupChatMessages(
        gid: String,
        maxId: String? = null,
        myUid: String? = null
    ): List<ChatMessage>? {
        val url = "$mobileBaseUrl/api/groupchat/list".toHttpUrl().newBuilder()
            .addQueryParameter("gid", gid)
            .apply {
                if (!maxId.isNullOrBlank()) addQueryParameter("max_id", maxId)
            }
            .build()
        return try {
            val root = http.parseRoot(
                http.executeFavoritesGet(
                    url = url.toString(),
                    headers = mapOf(
                        "Referer" to "${WeiboActionApi.MOBILE_ORIGIN}/message/groupchat?gid=$gid",
                        "X-Requested-With" to "XMLHttpRequest",
                        "Accept" to JSON_ACCEPT_HEADER
                    )
                )
            )
            parseGroupChatMessages(root, myUid = myUid)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseGroupChatMessages(root: JsonObject, myUid: String?): List<ChatMessage> {
        val dataObj = root.objValue("data")
        val rawMessages = (root["messages"] as? JsonArray)
            ?: (dataObj?.get("messages") as? JsonArray)
            ?: (dataObj?.get("list") as? JsonArray)
            ?: (dataObj?.get("msg_list") as? JsonArray)
            ?: (root["list"] as? JsonArray)
            ?: (root["data"] as? JsonArray)
            ?: JsonArray(emptyList())
        val parsed = rawMessages.mapNotNull { element ->
            (element as? JsonObject)?.let { mapGroupChatMessage(it, myUid = myUid) }
        }
        return ensureChronologicalOrder(parsed)
    }

    /**
     * Send a direct message via `POST m.weibo.cn/api/chat/send`, or a group chat
     * message via [sendGroupChatMessage] when [isGroup] is true.
     */
    suspend fun sendChatMessage(uid: String, text: String, isGroup: Boolean = false): String {
        if (isGroup) return sendGroupChatMessage(gid = uid, text = text)
        require(uid.isNotBlank()) { "uid must not be blank" }
        require(text.isNotBlank()) { "text must not be blank" }
        val st = http.requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("uid", uid)
            .add("content", text)
            .add("st", st)
            .build()
        return http.parseCreatedId(http.executePost("$mobileBaseUrl/api/chat/send", form))
    }

    /**
     * Send a group chat message via `POST api.weibo.com/webim/groupchat/send_message.json`
     * with `Referer: https://api.weibo.com/chat/`.
     */
    suspend fun sendGroupChatMessage(gid: String, text: String): String {
        val groupId = gid.trim()
        require(groupId.isNotBlank()) { "gid must not be blank" }
        require(text.isNotBlank()) { "text must not be blank" }
        val form = FormBody.Builder()
            .add("id", groupId)
            .add("content", text)
            .add("media_type", "0")
            .add("source", WeiboActionApi.WEBIM_SOURCE)
            .build()
        val root = http.parseWebImRoot(
            http.executePost(
                url = "$apiBaseUrl/webim/groupchat/send_message.json",
                body = form,
                headers = mapOf("Referer" to WeiboActionApi.WEBIM_CHAT_REFERER)
            )
        )
        return when (val data = root["data"]) {
            is JsonPrimitive -> data.contentOrNull.orEmpty()
            is JsonObject -> data.stringValue("idstr", "id", "mid", "msg_id")
            else -> root.stringValue("idstr", "id", "mid", "msg_id")
        }
    }

    private fun notificationObjects(data: JsonElement?): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        collectNotificationObjects(data, out, depth = 0)
        return out
    }

    /**
     * 解析通知列表。`data` 在无内容时可能直接是布尔 `false`（OpenWeibo v0.12.2 实测的
     * 空响应形态），以及数字/字符串等标量：一律安全返回空列表，不按 PARSE_ERROR 抛错。
     */
    private fun parseNotificationList(data: JsonElement?): List<JsonObject> {
        if (data == null || data is JsonPrimitive) return emptyList()
        return notificationObjects(data)
    }

    private fun collectNotificationObjects(
        element: JsonElement?,
        output: MutableList<JsonObject>,
        depth: Int
    ) {
        if (element == null || depth > 5) return
        when (element) {
            is JsonArray -> element.forEach { collectNotificationObjects(it, output, depth + 1) }
            is JsonObject -> {
                val status = element.objValue(
                    "mblog", "status", "target_status", "source_status", "original_status",
                    "weibo", "target", "object", "attitude"
                )
                val hasSender = element.objValue("user", "sender", "source_user") != null ||
                    status?.objValue("user") != null
                val looksLikeItem = hasSender && (
                    status != null ||
                        element.hasAnyKey(
                            "text", "comment_text", "content", "message", "text_raw",
                            "target_excerpt", "idstr", "created_at", "time", "date", "unread", "read"
                        )
                    )
                if (looksLikeItem) {
                    output.add(element)
                    return
                }
                var descended = false
                for (key in listOf(
                    "list", "data", "statuses", "items", "notifications", "cards",
                    "card_group", "cardGroup", "messages"
                )) {
                    val child = element[key]
                    if (child is JsonArray) {
                        collectNotificationObjects(child, output, depth + 1)
                        descended = true
                    } else if (child is JsonObject) {
                        collectNotificationObjects(child, output, depth + 1)
                        descended = true
                    }
                }
                if (!descended) {
                    for ((key, value) in element) {
                        if (key in setOf("user", "sender", "source_user", "mblog", "status", "target", "object", "attitude")) continue
                        if (value is JsonArray || value is JsonObject) {
                            collectNotificationObjects(value, output, depth + 1)
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    private fun mapNotification(item: JsonObject): NotificationItem {
        val status = resolveNotificationStatusObject(item)
        val objectObj = item.objValue("object")
        val sender = parseUser(
            item.objValue("user", "sender", "source_user") ?: status?.objValue("user")
        )
        val html = item.stringValue("text", "comment_text", "content", "message")
        val text = html.ifBlank { status?.stringValue("text", "text_raw").orEmpty() }
        val targetExcerpt = status?.stringValue("text_raw", "text").orEmpty()
            .ifBlank { objectObj?.stringValue("text_raw", "text", "summary", "content").orEmpty() }
            .ifBlank { item.stringValue("target_excerpt", "source_text") }
        val unread = when {
            item.hasAnyKey("unread") -> item.boolValue("unread")
            item.hasAnyKey("read") -> !item.boolValue("read")
            else -> false
        }
        return NotificationItem(
            id = item.stringValue("idstr", "id", "mid"),
            sender = sender,
            text = WeiboDtoParser.stripHtml(text),
            targetExcerpt = WeiboDtoParser.stripHtml(targetExcerpt),
            createdAt = item.stringValue("created_at", "time", "date"),
            postId = notificationPostId(item, status),
            unread = unread,
            commentId = notificationCommentId(item)
        )
    }

    private fun resolveNotificationStatusObject(item: JsonObject): JsonObject? {
        item.objValue("mblog", "status", "target_status", "source_status", "original_status", "weibo")
            ?.let { return it }
        for (wrapperKey in listOf("object", "target", "attitude", "reply_comment", "comment")) {
            val wrapper = item.objValue(wrapperKey) ?: continue
            wrapper.objValue("status", "mblog", "target_status", "source_status", "original_status", "weibo")
                ?.let { return it }
        }
        val targetObj = item.objValue("target")
        if (targetObj != null && !isCommentLikeObject(targetObj)) {
            return targetObj
        }
        val objectObj = item.objValue("object")
        if (objectObj != null && !isCommentLikeObject(objectObj)) {
            return objectObj
        }
        return null
    }

    private fun isCommentLikeObject(obj: JsonObject): Boolean {
        val kind = obj.stringValue("object_type", "type", "item_type").trim().lowercase()
        return kind in setOf("comment", "reply", "sub_comment", "subcomment")
    }

    private fun notificationPostId(item: JsonObject, status: JsonObject?): String {
        status?.stringValue("idstr", "id", "mid", "mblogid", "bid")
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        for (wrapperKey in listOf("object", "target", "attitude", "reply_comment", "comment")) {
            val wrapper = item.objValue(wrapperKey) ?: continue
            wrapper.objValue("status", "mblog", "target_status", "source_status", "original_status", "weibo")
                ?.stringValue("idstr", "id", "mid", "mblogid", "bid")
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        val flat = item.stringValue(
            "status_idstr", "status_id", "statusId", "mblog_id", "mblogId", "mblogid",
            "target_id", "target_mid", "weibo_id", "post_id", "bid"
        )
        if (flat.isNotBlank()) return flat
        for (urlKey in listOf("scheme", "url", "target_url", "status_url")) {
            extractPostIdFromUrl(item.stringValue(urlKey))?.let { return it }
        }
        item.objValue("object")?.let { obj ->
            for (urlKey in listOf("scheme", "url", "target_url", "status_url")) {
                extractPostIdFromUrl(obj.stringValue(urlKey))?.let { return it }
            }
        }
        return ""
    }

    private fun extractPostIdFromUrl(rawUrl: String): String? {
        if (rawUrl.isBlank()) return null
        return STATUS_URL_POST_ID_REGEX.find(rawUrl)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
            ?: STATUS_QUERY_POST_ID_REGEX.find(rawUrl)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() }
    }

    /**
     * P1-4：从通知原始 JSON 安全提取评论 id。
     *
     * 只看显式评论字段（comment_id / cid / comment 等嵌套对象）或 `object_type=comment`
     * 的 `object` 对象，绝不读取 `mblog` / `status` / `target` 的帖子 id。
     * 缺失时返回空串，不抛异常。
     */
    private fun notificationCommentId(item: JsonObject): String {
        val direct = item.stringValue(
            "comment_id", "commentId", "comment_idstr", "commentIdstr", "cid"
        )
        if (direct.isNotBlank()) return direct
        for (key in listOf(
            "comment", "comment_info", "commentInfo", "comment_data", "commentData",
            "target_comment", "targetComment", "source_comment", "sourceComment",
            "reply_comment", "replyComment"
        )) {
            val value = item[key] ?: continue
            val candidate = when (value) {
                is JsonObject -> value.stringValue("idstr", "id", "mid", "comment_id", "commentId")
                is JsonPrimitive -> value.contentOrNull.orEmpty()
                else -> ""
            }
            if (candidate.isNotBlank()) return candidate
        }
        val objectObj = item.objValue("object")
        if (objectObj != null && isCommentLikeObject(objectObj)) {
            val candidate = objectObj.stringValue("idstr", "id", "mid", "comment_id", "commentId")
            if (candidate.isNotBlank()) return candidate
        }
        return ""
    }

    private fun chatConversationObjects(data: JsonElement?): List<JsonObject> {
        locateArray(
            data,
            preferredKeys = listOf("list", "data", "items", "conversations", "chat_list", "cards", "messages")
        )?.let { array ->
            val objects = array.filterIsInstance<JsonObject>()
            if (objects.isNotEmpty()) return objects
        }
        val out = mutableListOf<JsonObject>()
        collectConversationObjects(data, out, depth = 0)
        return out
    }

    /**
     * `GET /message/msglist` returns the conversation rows directly as `data[]`.
     * Older nested shapes (`data.list` / `data.data`) remain accepted as a fallback.
     */
    private fun msglistConversationObjects(data: JsonElement?): List<JsonObject> {
        // 空会话列表可能返回 `data: false` 等标量，直接按空列表处理。
        if (data !is JsonArray && data !is JsonObject) return emptyList()
        if (data is JsonArray) {
            val direct = data.filterIsInstance<JsonObject>()
            if (direct.isNotEmpty() || data.isEmpty()) return direct
        }
        return chatConversationObjects(data)
    }

    private fun collectConversationObjects(
        element: JsonElement?,
        output: MutableList<JsonObject>,
        depth: Int
    ) {
        if (element == null || depth > 5) return
        when (element) {
            is JsonArray -> element.forEach { collectConversationObjects(it, output, depth + 1) }
            is JsonObject -> {
                val hasPeer = element.objValue(
                    "user", "target", "to_user", "from_user", "sender", "peer",
                    "group", "group_info", "chat_group", "room"
                ) != null || element.hasAnyKey("gid", "group_id", "groupId")
                val hasMessage = element.hasAnyKey("last_message", "messages", "unread_count", "content", "text")
                if (hasPeer && hasMessage) {
                    output.add(element)
                } else {
                    element.values.forEach { collectConversationObjects(it, output, depth + 1) }
                }
            }
            else -> Unit
        }
    }

    private fun mapConversation(item: JsonObject): ChatConversationSummary? {
        val lastMessageObj = item.objValue("last_message", "lastMessage", "latest_message")
        val messages = item["messages"] as? JsonArray
        val lastMsg = lastMessageObj ?: (messages?.lastOrNull() as? JsonObject)
        val textHtml = item.stringValue("text", "content", "last_message_text")
            .ifBlank { item.stringValue("last_message") }
            .ifBlank { lastMsg?.stringValue("text", "content", "message").orEmpty() }
        val lastMessagePlain = WeiboDtoParser.stripHtml(textHtml)
        val groupObj = item.objValue("group", "group_info", "chat_group", "room")
        val senderRaw = parseUser(
            item.objValue("user", "target", "to_user", "from_user", "sender", "peer") ?: groupObj
        )
        val rawId = item.stringValue("idstr", "id", "gid", "group_id", "groupId", "session_id", "uid")
            .ifBlank { senderRaw.id }
        val schemeGid = extractGroupIdFromUrl(
            item.stringValue("scheme", "url", "chat_url", "jump_url")
                .ifBlank { lastMsg?.stringValue("scheme", "url").orEmpty() }
        )
        val isGroup = isGroupConversationObject(
            item = item,
            groupObj = groupObj,
            senderId = senderRaw.id,
            lastMessagePlain = lastMessagePlain,
            schemeGid = schemeGid
        )
        val explicitGid = item.stringValue("gid", "group_id", "groupId")
            .ifBlank { groupObj?.stringValue("gid", "group_id", "idstr", "id").orEmpty() }
            .ifBlank { schemeGid }
        val id = if (isGroup) {
            explicitGid.ifBlank { rawId }
        } else {
            rawId.ifBlank { senderRaw.id }
        }
        val resolvedScreenName = senderRaw.screenName
            .ifBlank { groupObj?.stringValue("name", "screen_name", "title", "group_name").orEmpty() }
            .ifBlank { item.stringValue("group_name", "title", "name") }
        val resolvedAvatarUrl = senderRaw.avatarUrl
            .ifBlank { extractAvatarUrl(groupObj) }
            .ifBlank { extractAvatarUrl(item) }
        val sender = senderRaw.copy(
            id = if (isGroup && explicitGid.isNotBlank()) explicitGid else senderRaw.id.ifBlank { id },
            screenName = resolvedScreenName,
            avatarUrl = resolvedAvatarUrl
        )
        val updatedAt = item.stringValue("updated_at", "created_at", "time", "date")
            .ifBlank { lastMsg?.stringValue("created_at", "time", "date").orEmpty() }
        if (id.isBlank() && sender.id.isBlank() && textHtml.isBlank()) return null
        val unreadCount = when {
            item.hasAnyKey("unread_count", "unreadCount", "unread_num", "msg_count") ->
                item.intValue("unread_count", "unreadCount", "unread_num", "msg_count")
            item.hasAnyKey("unread") -> {
                val numeric = item["unread"]?.let { primitiveInt(it) }
                when {
                    numeric != null -> numeric
                    item.boolValue("unread") -> 1
                    else -> 0
                }
            }
            else -> 0
        }
        return ChatConversationSummary(
            id = id,
            user = sender,
            lastMessage = lastMessagePlain,
            updatedAt = updatedAt,
            unreadCount = unreadCount,
            isPinned = item.boolValue("is_top", "isTop", "top", "pinned", "is_pinned") ||
                item.intValue("is_top", "isTop", "top", "pinned", "is_pinned") != 0,
            isGroup = isGroup
        )
    }

    private fun extractGroupIdFromUrl(url: String): String {
        if (url.isBlank()) return ""
        return GROUP_QUERY_GID_REGEX.find(url)?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun isGroupConversationObject(
        item: JsonObject,
        groupObj: JsonObject?,
        senderId: String,
        lastMessagePlain: String,
        schemeGid: String
    ): Boolean {
        if (groupObj != null) return true
        if (schemeGid.isNotBlank()) return true
        if (item.stringValue("gid", "group_id", "groupId").isNotBlank()) return true
        if (item.boolValue("is_group", "isGroup")) return true
        val modType = item.stringValue("mod_type", "modType").trim().lowercase()
        if (modType.contains("group")) return true
        val chatType = item.stringValue(
            "chat_type", "chatType", "session_type", "msg_type",
            "conversation_type", "dialog_type", "sub_type", "group_type"
        ).trim().lowercase()
        if (chatType in GROUP_CHAT_TYPE_VALUES || chatType.contains("group")) return true
        val typePrimitive = item["type"] as? JsonPrimitive
        if (typePrimitive != null) {
            if (typePrimitive.intOrNull == 2) return true
            val typeStr = typePrimitive.contentOrNull?.trim()?.lowercase().orEmpty()
            if (typeStr in GROUP_CHAT_TYPE_VALUES || typeStr.contains("group")) return true
        }
        val schemeUrl = item.stringValue("scheme", "url", "chat_url", "jump_url").lowercase()
        if (schemeUrl.contains("groupchat") || schemeUrl.contains("gid=") || schemeUrl.contains("group_id=")) {
            return true
        }
        val preview = lastMessagePlain.trimStart()
        if (GROUP_PREVIEW_PREFIXES.any { preview.startsWith(it) }) {
            return true
        }
        val candidateId = item.stringValue("idstr", "id", "session_id")
        if (GROUP_ID_REGEX.matches(candidateId)) return true
        if (GROUP_ID_REGEX.matches(senderId)) return true
        return false
    }

    private fun chatMessageObjects(data: JsonElement?): List<JsonObject> {
        when (data) {
            is JsonArray -> {
                val direct = data.filterIsInstance<JsonObject>()
                if (direct.isNotEmpty() || data.isEmpty()) return direct
            }
            is JsonObject -> {
                val nested = data["data"] as? JsonArray
                if (nested != null) {
                    val direct = nested.filterIsInstance<JsonObject>()
                    if (direct.isNotEmpty() || nested.isEmpty()) return direct
                }
            }
            else -> Unit
        }
        val out = mutableListOf<JsonObject>()
        collectChatMessages(data, out, depth = 0)
        return out
    }

    private fun collectChatMessages(
        element: JsonElement?,
        output: MutableList<JsonObject>,
        depth: Int
    ) {
        if (element == null || depth > 4) return
        when (element) {
            is JsonArray -> element.forEach { collectChatMessages(it, output, depth + 1) }
            is JsonObject -> {
                val hasContent = element.hasAnyKey("text", "content", "message")
                val hasSender = element.hasAnyKey(
                    "user", "from_user", "sender", "from_uid", "fromUid", "fromMe", "from_me", "is_me"
                )
                if (hasContent && hasSender) {
                    output.add(element)
                    return
                }
                for (key in listOf("data", "list", "messages", "items", "chat_list")) {
                    val child = element[key]
                    if (child is JsonArray || child is JsonObject) {
                        collectChatMessages(child, output, depth + 1)
                    }
                }
            }
            else -> Unit
        }
    }

    /**
     * Maps one message of a 1:1 thread. The peer uid is [peerUid]; when the
     * payload exposes `from_uid` (or an explicit `fromMe` flag) the bubble side
     * is derived without needing the current account's own uid.
     */
    private fun mapChatMessage(item: JsonObject, peerUid: String): ChatMessage? {
        val id = item.stringValue("idstr", "id", "mid", "msg_id")
        val html = item.stringValue("text", "content", "message")
        if (id.isBlank() && html.isBlank()) return null
        val sender = item.objValue("from_user", "sender", "user")?.let { parseUser(it) }
            ?.takeIf { it.id.isNotBlank() || it.screenName.isNotBlank() }
        val fromUid = item.stringValue("from_uid", "fromUid", "sender_id", "from_id")
        val fromMe = when {
            item.hasAnyKey("fromMe", "from_me", "is_me", "isMe", "is_sender", "isSender") ->
                item.boolValue("fromMe", "from_me", "is_me", "isMe", "is_sender", "isSender")
            fromUid.isNotBlank() && peerUid.isNotBlank() -> fromUid != peerUid
            sender?.id?.isNotBlank() == true && peerUid.isNotBlank() -> sender.id != peerUid
            else -> false
        }
        return ChatMessage(
            id = id,
            text = WeiboDtoParser.stripHtml(html),
            fromMe = fromMe,
            sender = sender,
            createdAt = item.stringValue("created_at", "createdAt", "time", "date"),
            senderName = sender?.screenName.orEmpty(),
            senderAvatarUrl = sender?.avatarUrl.orEmpty()
        )
    }

    private fun mapGroupChatMessage(item: JsonObject, myUid: String?): ChatMessage? {
        val id = item.stringValue("idstr", "id", "mid", "msg_id")
        val html = item.stringValue("content", "text", "message")
        if (id.isBlank() && html.isBlank()) return null
        val fromUserObj = item.objValue("from_user", "sender", "user")
        val fromUid = item.stringValue("from_uid", "fromUid", "sender_id", "from_id")
        val parsedSender = fromUserObj?.let { parseUser(it) }
            ?.takeIf { it.id.isNotBlank() || it.screenName.isNotBlank() }
        val senderName = parsedSender?.screenName.orEmpty()
            .ifBlank { item.stringValue("from_screen_name", "sender_name", "screen_name", "nickname") }
        val senderAvatar = parsedSender?.avatarUrl.orEmpty()
            .ifBlank { extractAvatarUrl(fromUserObj) }
            .ifBlank {
                item.stringValue("from_avatar", "sender_avatar", "avatar")
                    .trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let(WeiboDtoParser::upgradeHttps)
                    .orEmpty()
            }
        val sender = parsedSender?.copy(
            id = parsedSender.id.ifBlank { fromUid },
            screenName = senderName,
            avatarUrl = senderAvatar
        ) ?: if (fromUid.isNotBlank() || senderName.isNotBlank()) {
            RippoUser(id = fromUid, screenName = senderName, avatarUrl = senderAvatar)
        } else {
            null
        }
        val normalizedMyUid = myUid?.trim().orEmpty()
        val fromMe = when {
            item.hasAnyKey("fromMe", "from_me", "is_me", "isMe", "is_sender", "isSender") ->
                item.boolValue("fromMe", "from_me", "is_me", "isMe", "is_sender", "isSender")
            normalizedMyUid.isNotEmpty() && fromUid.isNotBlank() -> fromUid == normalizedMyUid
            normalizedMyUid.isNotEmpty() && sender?.id?.isNotBlank() == true -> sender.id == normalizedMyUid
            else -> false
        }
        return ChatMessage(
            id = id,
            text = WeiboDtoParser.stripHtml(html),
            fromMe = fromMe,
            sender = sender,
            createdAt = item.stringValue("time", "created_at", "createdAt", "date"),
            senderName = senderName,
            senderAvatarUrl = senderAvatar
        )
    }

    private fun ensureChronologicalOrder(messages: List<ChatMessage>): List<ChatMessage> {
        if (messages.size < 2) return messages
        val firstTs = messages.first().createdAt.trim().toLongOrNull()
        val lastTs = messages.last().createdAt.trim().toLongOrNull()
        if (firstTs != null && lastTs != null && firstTs > lastTs) {
            return messages.asReversed()
        }
        val firstId = messages.first().id.trim().toLongOrNull()
        val lastId = messages.last().id.trim().toLongOrNull()
        if (firstTs == null && lastTs == null && firstId != null && lastId != null && firstId > lastId) {
            return messages.asReversed()
        }
        return messages
    }

    private fun mapConversationAsNotification(item: JsonObject): NotificationItem {
        val conversation = mapConversation(item)
        return NotificationItem(
            id = conversation?.id ?: item.stringValue("idstr", "id"),
            sender = conversation?.user ?: parseUser(item.objValue("user")),
            text = conversation?.lastMessage.orEmpty(),
            createdAt = conversation?.updatedAt.orEmpty(),
            unread = (conversation?.unreadCount ?: 0) > 0 || item.boolValue("unread")
        )
    }
}
