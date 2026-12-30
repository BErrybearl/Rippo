package dev.rippo.app.data.api

import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody

private const val DEFAULT_FOLLOW_PAGE_COUNT = 20

/**
 * 用户与关注域（自 `WeiboActionApi` 按业务域拆出，行为不变）：用户主页/关注动作/关注与粉丝列表/用户搜索/昵称解析。
 */
class WeiboUserApi(
    private val http: WeiboHttpExecutor,
    private val mobileBaseUrl: String = WeiboApiClient.DEFAULT_MOBILE_BASE_URL,
    private val webBaseUrl: String = WeiboApiClient.DEFAULT_WEB_BASE_URL
) {

    /**
     * Public profile statistics via `GET m.weibo.cn/api/container/getIndex`
     * with `type=uid&value=<uid>&containerid=100505<uid>` (`data.userInfo`).
     */
    suspend fun fetchUserProfile(uid: String): WeiboUserProfile {
        require(uid.isNotBlank()) { "uid must not be blank" }
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("type", "uid")
            .addQueryParameter("value", uid)
            .addQueryParameter("containerid", "100505$uid")
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        val info = root.objValue("data")?.objValue("userInfo")
            ?: root.objValue("userInfo")
            ?: root.objValue("data")?.objValue("user")
            ?: throw http.parseFailure()
        return WeiboUserProfile(
            user = parseUser(info),
            description = WeiboDtoParser.stripHtml(info.stringValue("description", "desc", "intro")),
            followersCount = info.intValue("followers_count", "followersCount", "fans_count", "followers"),
            followingCount = info.intValue("follow_count", "followCount", "friends_count", "following_count"),
            postsCount = info.intValue("statuses_count", "statusesCount", "weibo_count", "posts_count"),
            location = info.stringValue("location", "ip_location", "region"),
            gender = info.stringValue("gender").takeIf { it.isNotBlank() },
            following = info.boolValue("following", "is_following", "isFollowing"),
            followMe = info.boolValue("follow_me", "followMe", "is_follow_me"),
        )
    }

    /**
     * Follow or unfollow a user.
     *
     * - Follow (`follow == true`):
     *   Primary desktop `POST weibo.com/ajax/friendships/create` JSON `{"friend_uid": uid}`
     *   with `Referer: https://weibo.com/u/<uid>`, `Origin: https://weibo.com`,
     *   `X-Requested-With: XMLHttpRequest`; fallback mobile `POST m.weibo.cn/api/friendships/create`
     *   form `uid` + `st`.
     * - Unfollow (`follow == false`):
     *   Primary desktop `POST weibo.com/ajax/friendships/destroy` JSON `{"uid": uid}`;
     *   fallback mobile `POST m.weibo.cn/api/friendships/destory` (Weibo's mobile spelling)
     *   and `POST m.weibo.cn/api/friendships/destroy` form `uid` + `st`.
     */
    suspend fun setFollowUser(uid: String, follow: Boolean): Boolean {
        val targetUid = uid.trim()
        require(targetUid.isNotBlank()) { "uid must not be blank" }
        val desktopHeaders = mapOf(
            "Referer" to "${WeiboActionApi.WEB_ORIGIN}/u/$targetUid",
            "Origin" to WeiboActionApi.WEB_ORIGIN,
            "X-Requested-With" to "XMLHttpRequest",
        )
        val desktopEndpoint = if (follow) "create" else "destroy"
        val desktopBody = buildJsonObject {
            if (follow) put("friend_uid", targetUid) else put("uid", targetUid)
        }.toString().toRequestBody(JSON_MEDIA_TYPE)

        val desktopError: Throwable? = try {
            http.prewarmWebXsrfIfMissing()
            http.parseActionResponse(
                http.executePost(
                    url = "$webBaseUrl/ajax/friendships/$desktopEndpoint",
                    body = desktopBody,
                    headers = desktopHeaders,
                )
            )
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            error
        }

        val mobileEndpoints = if (follow) {
            listOf("create")
        } else {
            listOf("destory", "destroy")
        }
        var lastMobileError: Throwable? = null
        val st = try {
            http.requireMobileXsrfToken()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            throw desktopError ?: error
        }
        for (endpoint in mobileEndpoints) {
            try {
                val form = FormBody.Builder()
                    .add("uid", targetUid)
                    .add("st", st)
                    .build()
                http.parseActionResponse(http.executePost("$mobileBaseUrl/api/friendships/$endpoint", form))
                return true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                lastMobileError = error
            }
        }
        throw desktopError ?: lastMobileError ?: http.parseFailure()
    }

    /**
     * Following or followers list.
     *
     * When [preferDesktop] is true, tries the authoritative desktop endpoint first:
     * - Followers (`isFollowers == true`):
     *   `GET weibo.com/ajax/friendships/friends?relate=fans&page=<page>&uid=<uid>&type=all&newFollowerCount=0`
     * - Following (`isFollowers == false`):
     *   `GET weibo.com/ajax/friendships/friends?page=<page>&uid=<uid>`
     * and falls back cleanly to the mobile container endpoint on error or empty page 1
     * (unless the desktop payload explicitly reports `total_number == 0`).
     *
     * When [preferDesktop] is false (the default for backward compatibility), calls the
     * mobile container endpoint directly:
     * - Following (`isFollowers == false`): `containerid=231051_-_followers_-_<uid>&page=<page>`
     * - Followers (`isFollowers == true`): `containerid=231051_-_fans_-_<uid>&since_id=<cursorOrPage>`
     */
    suspend fun fetchFollowList(
        uid: String,
        isFollowers: Boolean,
        page: Int = 1,
        cursor: String? = null,
        preferDesktop: Boolean = false
    ): FollowListPage {
        val normalizedUid = uid.trim()
        require(normalizedUid.isNotBlank()) { "uid must not be blank" }
        require(page > 0) { "page must be positive" }

        if (preferDesktop) {
            return fetchFollowListDesktopFirst(
                uid = normalizedUid,
                isFollowers = isFollowers,
                page = page,
                cursor = cursor
            )
        }
        return fetchFollowListMobile(
            uid = normalizedUid,
            isFollowers = isFollowers,
            page = page,
            cursor = cursor
        )
    }

    private suspend fun fetchFollowListDesktopFirst(
        uid: String,
        isFollowers: Boolean,
        page: Int,
        cursor: String?
    ): FollowListPage {
        val urlBuilder = "$webBaseUrl/ajax/friendships/friends".toHttpUrl().newBuilder()
        if (isFollowers) {
            urlBuilder
                .addQueryParameter("relate", "fans")
                .addQueryParameter("page", page.toString())
                .addQueryParameter("uid", uid)
                .addQueryParameter("type", "all")
                .addQueryParameter("newFollowerCount", "0")
        } else {
            urlBuilder
                .addQueryParameter("page", page.toString())
                .addQueryParameter("uid", uid)
        }
        val referer = if (isFollowers) {
            "${WeiboActionApi.WEB_ORIGIN}/u/page/follow/$uid?relate=fans"
        } else {
            "${WeiboActionApi.WEB_ORIGIN}/u/page/follow/$uid"
        }
        val headers = mapOf(
            "Referer" to referer,
            "X-Requested-With" to "XMLHttpRequest"
        )
        val desktopResult: Result<FollowListPage> = try {
            val root = http.parseRoot(http.executeFavoritesGet(urlBuilder.build().toString(), headers))
            Result.success(parseDesktopFollowListPage(root, page = page))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }

        desktopResult.getOrNull()?.let { desktopPage ->
            if (desktopPage.users.isNotEmpty() || desktopPage.totalCount == 0) {
                return desktopPage
            }
            val fallbackPage = if (page > 1) 1 else page
            val fallback = tryFetchFollowListMobile(
                uid = uid,
                isFollowers = isFollowers,
                page = fallbackPage,
                cursor = if (page > 1) null else cursor
            )
            return if (fallback != null && fallback.users.isNotEmpty()) {
                fallback.copy(totalCount = fallback.totalCount ?: desktopPage.totalCount)
            } else {
                desktopPage
            }
        }

        val fallback = tryFetchFollowListMobile(
            uid = uid,
            isFollowers = isFollowers,
            page = page,
            cursor = cursor
        )
        if (fallback != null) return fallback
        throw desktopResult.exceptionOrNull()!!
    }

    private suspend fun tryFetchFollowListMobile(
        uid: String,
        isFollowers: Boolean,
        page: Int,
        cursor: String?
    ): FollowListPage? = try {
        fetchFollowListMobile(
            uid = uid,
            isFollowers = isFollowers,
            page = page,
            cursor = cursor
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }

    private suspend fun fetchFollowListMobile(
        uid: String,
        isFollowers: Boolean,
        page: Int,
        cursor: String?
    ): FollowListPage {
        val containerId = if (isFollowers) {
            "231051_-_fans_-_$uid"
        } else {
            "231051_-_followers_-_$uid"
        }
        val pageParam = if (isFollowers) "since_id" else "page"
        val pageValue = if (isFollowers && !cursor.isNullOrBlank()) cursor.trim() else page.toString()
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", containerId)
            .addQueryParameter(pageParam, pageValue)
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        return parseMobileFollowListPage(root, page = page, cursor = cursor)
    }

    private fun parseDesktopFollowListPage(
        root: JsonObject,
        page: Int
    ): FollowListPage {
        val dataObj = root.objValue("data")
        val payload = dataObj?.takeIf {
            it.hasAnyKey(
                "users",
                "list",
                "total_number",
                "totalNumber",
                "display_total_number",
                "displayTotalNumber",
                "next_cursor",
                "nextCursor"
            )
        } ?: root
        val rawUsers = (payload["users"] as? JsonArray)
            ?: (payload["list"] as? JsonArray)
            ?: (dataObj?.get("users") as? JsonArray)
            ?: (dataObj?.get("list") as? JsonArray)

        val displayTotal = extractOptionalInt(payload, "display_total_number", "displayTotalNumber")
            ?: extractOptionalInt(root, "display_total_number", "displayTotalNumber")
        val rawTotal = extractOptionalTotal(payload) ?: extractOptionalTotal(root)
        val totalCount = when {
            rawTotal != null && rawTotal > 0 -> rawTotal
            displayTotal != null && displayTotal > 0 -> displayTotal
            rawTotal == 0 &&
                (rawUsers == null || rawUsers.isEmpty()) &&
                (displayTotal == null || displayTotal == 0) -> 0
            else -> null
        }

        if (rawUsers == null || rawUsers.isEmpty()) {
            return FollowListPage(
                users = emptyList(),
                nextPage = null,
                hasMore = false,
                userMeta = emptyMap(),
                totalCount = totalCount,
                nextCursor = null,
                usedDesktop = true
            )
        }

        val usersByKey = LinkedHashMap<String, RippoUser>()
        val metaByKey = LinkedHashMap<String, FollowUserMeta>()
        rawUsers.forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val userObj = obj.objValue("user") ?: obj
            addFollowUserCandidate(userObj, if (userObj === obj) null else obj, usersByKey, metaByKey)
        }
        val users = usersByKey.values.toList()
        if (users.isEmpty()) {
            return FollowListPage(
                users = emptyList(),
                nextPage = null,
                hasMore = false,
                userMeta = emptyMap(),
                totalCount = totalCount,
                nextCursor = null,
                usedDesktop = true
            )
        }

        val hasExplicitNextCursor = payload.hasAnyKey("next_cursor", "nextCursor")
        val nextCursorElem = payload["next_cursor"] ?: payload["nextCursor"]
        val nextCursorNum = nextCursorElem?.let(::primitiveLong)
        val nextCursorBool = (nextCursorElem as? JsonPrimitive)?.booleanOrNull
        val loadedUpperBound = (page - 1) * DEFAULT_FOLLOW_PAGE_COUNT + rawUsers.size
        val hasMore = when {
            nextCursorBool == true -> true
            nextCursorNum != null && nextCursorNum > 0L -> true
            totalCount != null && totalCount > 0 -> loadedUpperBound < totalCount
            hasExplicitNextCursor && nextCursorNum == 0L -> false
            else -> true
        }
        return FollowListPage(
            users = users,
            nextPage = if (hasMore) page + 1 else null,
            hasMore = hasMore,
            userMeta = metaByKey,
            totalCount = totalCount,
            nextCursor = null,
            usedDesktop = true
        )
    }

    private fun parseMobileFollowListPage(
        root: JsonObject,
        page: Int,
        cursor: String?
    ): FollowListPage {
        val dataObj = root.objValue("data")
        val usersByKey = LinkedHashMap<String, RippoUser>()
        val metaByKey = LinkedHashMap<String, FollowUserMeta>()
        val cards = dataObj?.get("cards") as? JsonArray
        if (cards != null) {
            collectFollowCardUsers(cards, null, usersByKey, metaByKey)
        } else {
            val topGroup = dataObj?.get("card_group") as? JsonArray
                ?: dataObj?.get("cardGroup") as? JsonArray
            if (topGroup != null) {
                collectFollowCardUsers(topGroup, dataObj, usersByKey, metaByKey)
            }
        }
        val users = usersByKey.values.toList()
        val cardlistInfo = dataObj?.objValue("cardlistInfo", "cardlist_info")
        val rawTotal = extractOptionalTotal(cardlistInfo)
            ?: extractOptionalTotal(dataObj)
            ?: extractOptionalTotal(root)
        val totalCount = when {
            rawTotal == null -> null
            rawTotal > 0 -> rawTotal
            rawTotal == 0 && users.isEmpty() -> 0
            else -> null
        }
        val hasExplicitCursor = cardlistInfo != null &&
            cardlistInfo.hasAnyKey("since_id", "next_page", "nextPage")
        val rawCursor = cardlistInfo?.stringValue("since_id", "next_page", "nextPage")?.trim().orEmpty()
        val currentCursorToken = cursor?.trim()?.takeIf { it.isNotEmpty() } ?: page.toString()
        val cursorPage = rawCursor.toIntOrNull()?.takeIf { it > 0 }
        val nextPage: Int?
        val nextCursor: String?
        val hasMore: Boolean
        when {
            users.isEmpty() -> {
                nextPage = null
                nextCursor = null
                hasMore = false
            }
            hasExplicitCursor -> {
                val cursorExhausted = rawCursor.isEmpty() || rawCursor == "0" || rawCursor == "-1"
                val cursorStuck = rawCursor == currentCursorToken ||
                    (cursor.isNullOrBlank() && cursorPage != null && cursorPage == page)
                when {
                    cursorExhausted || cursorStuck -> {
                        nextPage = null
                        nextCursor = null
                        hasMore = false
                    }
                    cursorPage != null -> {
                        nextPage = cursorPage
                        nextCursor = rawCursor
                        hasMore = true
                    }
                    else -> {
                        // Opaque or 64-bit numeric cursor (e.g. Weibo mobile fans since_id).
                        nextPage = page + 1
                        nextCursor = rawCursor
                        hasMore = true
                    }
                }
            }
            totalCount != null && totalCount > 0 && page == 1 && users.size >= totalCount -> {
                nextPage = null
                nextCursor = null
                hasMore = false
            }
            else -> {
                nextPage = page + 1
                nextCursor = null
                hasMore = true
            }
        }
        return FollowListPage(
            users = users,
            nextPage = nextPage,
            hasMore = hasMore,
            userMeta = metaByKey,
            totalCount = totalCount,
            nextCursor = nextCursor,
            usedDesktop = false
        )
    }

    private fun collectFollowCardUsers(
        element: JsonElement?,
        parentCard: JsonObject?,
        usersByKey: LinkedHashMap<String, RippoUser>,
        metaByKey: LinkedHashMap<String, FollowUserMeta>,
        depth: Int = 0
    ) {
        if (element == null || depth > 6) return
        when (element) {
            is JsonArray -> element.forEach { child ->
                collectFollowCardUsers(child, parentCard, usersByKey, metaByKey, depth + 1)
            }
            is JsonObject -> {
                val userObj = element.objValue("user")
                if (userObj != null) {
                    addFollowUserCandidate(userObj, element, usersByKey, metaByKey)
                }
                val group = element["card_group"] as? JsonArray ?: element["cardGroup"] as? JsonArray
                if (group != null) {
                    collectFollowCardUsers(group, element, usersByKey, metaByKey, depth + 1)
                }
                val nestedCards = element["cards"] as? JsonArray
                if (nestedCards != null) {
                    collectFollowCardUsers(nestedCards, element, usersByKey, metaByKey, depth + 1)
                }
            }
            else -> Unit
        }
    }

    private fun extractOptionalInt(obj: JsonObject?, vararg keys: String): Int? {
        if (obj == null) return null
        for (key in keys) {
            val value = obj[key] ?: continue
            primitiveInt(value)?.let { if (it >= 0) return it }
        }
        return null
    }

    private fun primitiveLong(value: JsonElement): Long? {
        val primitive = value as? JsonPrimitive ?: return null
        val raw = primitive.contentOrNull?.trim()?.replace(",", "") ?: return null
        if (raw.isEmpty()) return null
        return raw.toLongOrNull()
    }

    /**
     * User search via `GET m.weibo.cn/api/container/getIndex`
     * (`containerid=100103type=3&q=<query>`, `page_type=searchall`), collecting every
     * `user` object from the returned cards recursively (deduplicated by id, in order).
     */
    suspend fun searchUsers(query: String): List<RippoUser> {
        val normalized = query.trim().trimStart('@').trim()
        require(normalized.isNotBlank()) { "query must not be blank" }
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", "100103type=3&q=$normalized")
            .addQueryParameter("page_type", "searchall")
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        val rawUsers = mutableListOf<JsonObject>()
        collectSearchUsers(root["data"], rawUsers)
        val byKey = LinkedHashMap<String, RippoUser>()
        rawUsers.forEach { raw ->
            val user = parseUser(raw)
            if (user.id.isBlank() && user.screenName.isBlank()) return@forEach
            val key = user.id.ifBlank { "name:${user.screenName.lowercase()}" }
            if (!byKey.containsKey(key)) byKey[key] = user
        }
        return byKey.values.toList()
    }

    /**
     * Resolves an exact (case-insensitive) screen name to its uid through [searchUsers].
     * Leading whitespace and `@` prefixes are stripped; when no candidate matches exactly
     * (or the query is blank) this returns null and never guesses a partial match.
     */
    suspend fun resolveUserUidByScreenName(screenName: String): String? {
        val normalized = screenName.trim().trimStart('@').trim()
        if (normalized.isBlank()) return null
        val match = searchUsers(normalized).firstOrNull { candidate ->
            candidate.screenName.trim().trimStart('@').trim().equals(normalized, ignoreCase = true)
        } ?: return null
        return match.id.takeIf { it.isNotBlank() }
    }

    private fun collectSearchUsers(
        element: JsonElement?,
        output: MutableList<JsonObject>,
        depth: Int = 0
    ) {
        if (element == null || depth > 6) return
        when (element) {
            is JsonArray -> element.forEach { collectSearchUsers(it, output, depth + 1) }
            is JsonObject -> {
                if (looksLikeUser(element)) {
                    output.add(element)
                    return
                }
                element.values.forEach { collectSearchUsers(it, output, depth + 1) }
            }
            else -> Unit
        }
    }

    private fun looksLikeUser(item: JsonObject): Boolean {
        if (item.hasAnyKey("card_type", "card_group", "cards", "mblog")) return false
        return item.stringValue("screen_name", "name", "nickname").isNotBlank() &&
            item.stringValue("idstr", "id", "uid").isNotBlank()
    }

    private fun addFollowUserCandidate(
        userObj: JsonObject,
        cardObj: JsonObject?,
        usersByKey: LinkedHashMap<String, RippoUser>,
        metaByKey: LinkedHashMap<String, FollowUserMeta>
    ) {
        val user = parseUser(userObj)
        if (user.id.isBlank() && user.screenName.isBlank()) return
        val key = user.id.ifBlank { "name:${user.screenName.lowercase()}" }
        if (usersByKey.containsKey(key)) return
        usersByKey[key] = user
        val rawDesc = userObj.stringValue("description", "desc", "intro")
            .ifBlank { cardObj?.stringValue("desc1", "desc").orEmpty() }
        val description = WeiboDtoParser.stripHtml(rawDesc)
        val followersCount = if (userObj.hasAnyKey("followers_count", "followersCount", "fans_count", "followers")) {
            userObj.intValue("followers_count", "followersCount", "fans_count", "followers")
        } else {
            null
        }
        val followingCount = if (userObj.hasAnyKey("follow_count", "followCount", "friends_count", "following_count")) {
            userObj.intValue("follow_count", "followCount", "friends_count", "following_count")
        } else {
            null
        }
        val hasFollowingFlag = userObj.hasAnyKey("following", "is_following", "isFollowing") ||
            (cardObj != null && cardObj.hasAnyKey("following", "is_following", "isFollowing"))
        val hasFollowMeFlag = userObj.hasAnyKey("follow_me", "followMe", "is_follow_me") ||
            (cardObj != null && cardObj.hasAnyKey("follow_me", "followMe", "is_follow_me"))
        val following = if (userObj.hasAnyKey("following", "is_following", "isFollowing")) {
            userObj.boolValue("following", "is_following", "isFollowing")
        } else {
            cardObj?.boolValue("following", "is_following", "isFollowing") == true
        }
        val followMe = if (userObj.hasAnyKey("follow_me", "followMe", "is_follow_me")) {
            userObj.boolValue("follow_me", "followMe", "is_follow_me")
        } else {
            cardObj?.boolValue("follow_me", "followMe", "is_follow_me") == true
        }
        if (description.isNotBlank() ||
            followersCount != null ||
            followingCount != null ||
            hasFollowingFlag ||
            hasFollowMeFlag
        ) {
            metaByKey[key] = FollowUserMeta(
                description = description,
                followersCount = followersCount,
                followingCount = followingCount,
                following = following,
                followMe = followMe,
            )
        }
    }
}
