package dev.rippo.app.data.api

import dev.rippo.app.core.richtext.RichTextToken
import dev.rippo.app.core.richtext.WeiboEmoticonRegistry
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody

private const val DEFAULT_COMMENT_PAGE_COUNT = "20"

internal const val DEFAULT_FAVORITES_PAGE_COUNT = 20

private val FAVORITES_ARRAY_KEYS = listOf(
    "favorites", "list", "data", "statuses", "status", "items",
    "favs", "fav_list", "favorite_list", "records", "result", "list_data"
)

/**
 * 评论与互动域（自 `WeiboActionApi` 按业务域拆出，行为不变）：评论/回复评论/点赞/评论赞/收藏动作与收藏列表。
 */
class WeiboSocialApi(
    private val http: WeiboHttpExecutor,
    private val parser: WeiboDtoParser = WeiboDtoParser(),
    private val mobileBaseUrl: String = WeiboApiClient.DEFAULT_MOBILE_BASE_URL,
    private val webBaseUrl: String = WeiboApiClient.DEFAULT_WEB_BASE_URL
) {

    /**
     * Comments for [postId].
     *
     * Both sort orders use the desktop endpoint
     * `GET weibo.com/ajax/statuses/buildComments`: [CommentSort.HOT] sends
     * `flow=0` and [CommentSort.TIME] sends `flow=1`, together with
     * `is_show_bulletin=2`, `is_mix=0`, `is_reload=1`, `count`, `max_id` and
     * `max_id_type`. Replies ("楼中楼") are fetched through [fetchCommentReplies]
     * (`GET m.weibo.cn/comments/hotFlowChild`).
     */
    suspend fun fetchCommentsPage(
        postId: String,
        sort: CommentSort = CommentSort.HOT,
        maxId: String? = null,
        mid: String? = null,
        midType: Int? = null
    ): CommentsPage {
        require(postId.isNotBlank()) { "postId must not be blank" }
        val url = "$webBaseUrl/ajax/statuses/buildComments".toHttpUrl().newBuilder()
            .addQueryParameter("id", postId)
            .addQueryParameter("is_show_bulletin", "2")
            .addQueryParameter("flow", if (sort == CommentSort.HOT) "0" else "1")
            .addQueryParameter("is_mix", "0")
            .addQueryParameter("is_reload", "1")
            .addQueryParameter("count", DEFAULT_COMMENT_PAGE_COUNT)
            .addQueryParameter("max_id_type", (midType ?: 0).toString())
            .apply {
                if (!maxId.isNullOrBlank()) addQueryParameter("max_id", maxId)
            }
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        return parseCommentsPage(root, previousMaxId = maxId)
    }

    suspend fun fetchComments(
        postId: String,
        sort: CommentSort = CommentSort.HOT,
        maxId: String? = null,
        mid: String? = null
    ): List<RippoComment> = fetchCommentsPage(
        postId = postId,
        sort = sort,
        maxId = maxId,
        mid = mid
    ).comments

    /** Replies ("楼中楼") below one comment via `GET m.weibo.cn/comments/hotFlowChild`. */
    suspend fun fetchCommentReplies(
        commentId: String,
        maxId: String? = null
    ): List<RippoComment> {
        require(commentId.isNotBlank()) { "commentId must not be blank" }
        val url = "$mobileBaseUrl/comments/hotFlowChild".toHttpUrl().newBuilder()
            .addQueryParameter("cid", commentId)
            .addQueryParameter("max_id_type", "0")
            .apply {
                if (!maxId.isNullOrBlank()) addQueryParameter("max_id", maxId)
            }
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        return commentsArray(root["data"]).mapNotNull { parseComment(it, depth = 0) }
    }

    /** Top-level comment via `POST m.weibo.cn/api/comments/create`. */
    suspend fun postComment(
        postId: String,
        text: String,
        repostAlso: Boolean = false
    ): String {
        require(postId.isNotBlank()) { "postId must not be blank" }
        require(text.isNotBlank()) { "text must not be blank" }
        val st = http.requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("id", postId)
            .add("mid", postId)
            .add("content", text)
            .add("dualPost", if (repostAlso) "1" else "0")
            .add("st", st)
            .build()
        return http.parseCreatedId(http.executePost("$mobileBaseUrl/api/comments/create", form))
    }

    /**
     * Reply to an existing comment via `POST m.weibo.cn/api/comments/reply`.
     * Sends `cid=<commentId>`, `id=<postId>`, `mid=<postId>`, `content` and `st`.
     * When the parent [postId] is unknown the `id`/`mid` pair is omitted.
     */
    suspend fun replyComment(
        commentId: String,
        text: String,
        postId: String = ""
    ): String {
        require(commentId.isNotBlank()) { "commentId must not be blank" }
        require(text.isNotBlank()) { "text must not be blank" }
        val st = http.requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("cid", commentId)
            .apply {
                if (postId.isNotBlank()) {
                    add("id", postId)
                    add("mid", postId)
                }
            }
            .add("content", text)
            .add("st", st)
            .build()
        return http.parseCreatedId(http.executePost("$mobileBaseUrl/api/comments/reply", form))
    }

    /** Like/unlike via `POST m.weibo.cn/api/attitudes/{create,destroy}`. */
    suspend fun setLike(postId: String, like: Boolean) {
        require(postId.isNotBlank()) { "postId must not be blank" }
        val endpoint = if (like) "create" else "destroy"
        val st = http.requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("id", postId)
            .add("attitude", "heart")
            .add("st", st)
            .build()
        http.parseActionResponse(http.executePost("$mobileBaseUrl/api/attitudes/$endpoint", form))
    }

    /**
     * Like/unlike a comment. Tries desktop `POST weibo.com/ajax/statuses/{setLike,cancelLike}`
     * with `object_type=comment`, `Referer: https://weibo.com/`, `Origin: https://weibo.com`,
     * and `X-XSRF-TOKEN`; falls back to mobile `POST m.weibo.cn/api/attitudes/{create,destroy}`
     * with `id=<commentId>&attitude=heart&type=comment&st=<st>`.
     */
    suspend fun setCommentLike(commentId: String, liked: Boolean): Boolean {
        require(commentId.isNotBlank()) { "commentId must not be blank" }
        val webEndpoint = if (liked) "setLike" else "cancelLike"
        val desktopError: Throwable? = try {
            http.prewarmWebXsrfIfMissing()
            val body = buildJsonObject {
                put("id", commentId)
                put("object_type", "comment")
            }.toString().toRequestBody(JSON_MEDIA_TYPE)
            http.parseActionResponse(
                http.executePost(
                    url = "$webBaseUrl/ajax/statuses/$webEndpoint",
                    body = body,
                    headers = mapOf(
                        "Referer" to "${WeiboActionApi.WEB_ORIGIN}/",
                        "Origin" to WeiboActionApi.WEB_ORIGIN,
                        "X-Requested-With" to "XMLHttpRequest"
                    )
                )
            )
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            // 限频 / 风控 / 登录失效是终态失败：立即早停上抛，不再回落移动端把请求量翻倍放大风控。
            if (error.isTerminalCommentLikeFailure()) throw error
            error
        }

        val mobileEndpoint = if (liked) "create" else "destroy"
        return try {
            val st = http.requireMobileXsrfToken()
            val form = FormBody.Builder()
                .add("id", commentId)
                .add("attitude", "heart")
                .add("type", "comment")
                .add("st", st)
                .build()
            http.parseActionResponse(http.executePost("$mobileBaseUrl/api/attitudes/$mobileEndpoint", form))
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (mobileError: Throwable) {
            throw desktopError ?: mobileError
        }
    }

    /**
     * 评论点赞回落守卫：只有协议/端点级失败才允许再试第二个通道。
     * 429 限频、风控/验证码页、`ok=-100` 登录失效必须原样上抛。
     */
    private fun Throwable.isTerminalCommentLikeFailure(): Boolean =
        when (OnlineFailureKind.fromThrowable(this)) {
            OnlineFailureKind.RATE_LIMITED,
            OnlineFailureKind.RISK_OR_CAPTCHA,
            OnlineFailureKind.NEED_LOGIN -> true
            else -> false
        }

    /**
     * Favorite/unfavorite via `POST weibo.com/ajax/statuses/{createFavorites,destoryFavorites}`.
     * The `destoryFavorites` spelling is the official endpoint name. The body is
     * JSON (`{"id":"<postId>"}`) with an explicit `Referer: https://weibo.com/fav`
     * and `Origin: https://weibo.com`; when the `.weibo.com` XSRF token is still
     * missing (e.g. right after a mobile login) a `GET https://weibo.com/` warm-up
     * absorbs `Set-Cookie` before the write is attempted.
     */
    suspend fun setFavorite(postId: String, favorite: Boolean) {
        require(postId.isNotBlank()) { "postId must not be blank" }
        val endpoint = if (favorite) "createFavorites" else "destoryFavorites"
        http.prewarmWebXsrfIfMissing()
        val body = buildJsonObject { put("id", postId) }
            .toString()
            .toRequestBody(JSON_MEDIA_TYPE)
        http.parseActionResponse(
            http.executePost(
                url = "$webBaseUrl/ajax/statuses/$endpoint",
                body = body,
                headers = mapOf(
                    "Referer" to WeiboActionApi.FAVORITES_REFERER,
                    "Origin" to WeiboActionApi.WEB_ORIGIN
                )
            )
        )
    }

    /**
     * Favorites page via desktop `GET weibo.com/ajax/favorites/all_fav?page=<page>&with_total=true`
     * (with explicit `Referer: https://weibo.com/` and `X-Requested-With: XMLHttpRequest`).
     * Falls back gracefully to mobile `GET m.weibo.cn/api/favorites?page=<page>` when the desktop
     * endpoint fails or returns empty on page 1.
     */
    suspend fun fetchFavoritesPage(
        page: Int,
        count: Int = DEFAULT_FAVORITES_PAGE_COUNT
    ): FavoritesPage {
        require(page > 0) { "page must be positive" }
        require(count > 0) { "count must be positive" }

        val webUrl = "$webBaseUrl/ajax/favorites/all_fav".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("with_total", "true")
            .build()
        val webHeaders = mapOf(
            "Referer" to "${WeiboActionApi.WEB_ORIGIN}/",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )

        val desktopResult: Result<FavoritesPage> = try {
            val root = http.parseRoot(http.executeFavoritesGet(webUrl.toString(), webHeaders))
            Result.success(parseFavoritesPage(root, page = page, count = count))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }

        desktopResult.getOrNull()?.let { desktopPage ->
            val desktopTotal = desktopPage.totalCount
            if (desktopPage.posts.isNotEmpty() || desktopTotal == 0) {
                return desktopPage
            }
            // Real-device bug: desktop all_fav?with_total=true can return total_number > 0
            // (e.g. 136) with an empty posts list. Retry without with_total, then mobile
            // H5 container 230259, then legacy /api/favorites while preserving totalCount.
            if (desktopTotal != null && desktopTotal > 0 && (page - 1) * count < desktopTotal) {
                val noTotalRetry = tryFetchDesktopFavoritesWithoutTotal(page = page, count = count)
                if (noTotalRetry != null && noTotalRetry.posts.isNotEmpty()) {
                    return mergeFavoritesFallbackTotal(
                        noTotalRetry, desktopTotal, page, count, desktopPage.totalPage
                    )
                }
                val containerFallback = tryFetchMobileFavoritesContainerPage(page = page, count = count)
                if (containerFallback != null && containerFallback.posts.isNotEmpty()) {
                    return mergeFavoritesFallbackTotal(
                        containerFallback, desktopTotal, page, count, desktopPage.totalPage
                    )
                }
                val legacyFallback = tryFetchMobileFavoritesPage(page = page, count = count)
                if (legacyFallback != null && legacyFallback.posts.isNotEmpty()) {
                    return mergeFavoritesFallbackTotal(
                        legacyFallback, desktopTotal, page, count, desktopPage.totalPage
                    )
                }
                return desktopPage
            }
            if (page > 1) return desktopPage
            val fallback = tryFetchMobileFavoritesPage(page = page, count = count)
            if (fallback != null && fallback.posts.isNotEmpty()) return fallback
            if (fallback != null) {
                val containerFallback = tryFetchMobileFavoritesContainerPage(page = page, count = count)
                if (containerFallback != null && containerFallback.posts.isNotEmpty()) return containerFallback
            }
            return desktopPage
        }

        val fallback = tryFetchMobileFavoritesPage(page = page, count = count)
        if (fallback != null) {
            if (fallback.posts.isNotEmpty()) return fallback
            val containerFallback = tryFetchMobileFavoritesContainerPage(page = page, count = count)
            if (containerFallback != null && containerFallback.posts.isNotEmpty()) return containerFallback
            return fallback
        }
        throw desktopResult.exceptionOrNull()!!
    }

    /**
     * Favorites list via the desktop endpoint `GET weibo.com/ajax/favorites/all_fav`
     * (with mobile fallback). Kept for backward compatibility.
     */
    suspend fun fetchFavorites(page: Int = 1): List<RippoPost> =
        fetchFavoritesPage(page = page).posts

    private suspend fun tryFetchDesktopFavoritesWithoutTotal(page: Int, count: Int): FavoritesPage? {
        val webUrl = "$webBaseUrl/ajax/favorites/all_fav".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        val webHeaders = mapOf(
            "Referer" to "${WeiboActionApi.WEB_ORIGIN}/",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        return try {
            val root = http.parseRoot(http.executeFavoritesGet(webUrl.toString(), webHeaders))
            parseFavoritesPage(root, page = page, count = count)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun tryFetchMobileFavoritesContainerPage(page: Int, count: Int): FavoritesPage? {
        val mobileUrl = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", WeiboActionApi.FAVORITES_CONTAINER_ID)
            .addQueryParameter("page", page.toString())
            .build()
        return try {
            val root = http.parseRoot(http.executeGet(mobileUrl.toString()))
            parseFavoritesPage(root, page = page, count = count)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 合并回退页与桌面总数，修正收藏翻页过早终止：
     * - `hasMore` 优先认服务端总页数 [FavoritesPage.totalPage]（回退页优先，其次桌面页的 `total_page`）；
     * - 无 `total_page` 时用过滤前原始条目数 [FavoritesPage.rawSize] 而非过滤后的 `posts.size` 判定；
     * - [desktopTotalPage] 默认 null，保留四参旧签名调用兼容。
     */
    private fun mergeFavoritesFallbackTotal(
        fallback: FavoritesPage,
        desktopTotal: Int,
        page: Int,
        count: Int,
        desktopTotalPage: Int? = null
    ): FavoritesPage {
        val resolvedTotal = fallback.totalCount?.takeIf { it > 0 } ?: desktopTotal
        val resolvedTotalPage = fallback.totalPage?.takeIf { it > 0 }
            ?: desktopTotalPage?.takeIf { it > 0 }
        val rawSize = fallback.rawSize.coerceAtLeast(fallback.posts.size)
        val hasMore = when {
            resolvedTotalPage != null -> page < resolvedTotalPage
            resolvedTotal > 0 -> (page - 1) * count + rawSize < resolvedTotal
            else -> fallback.hasMore
        }
        return fallback.copy(
            totalCount = resolvedTotal,
            hasMore = hasMore,
            rawSize = rawSize,
            totalPage = resolvedTotalPage
        )
    }

    private suspend fun tryFetchMobileFavoritesPage(page: Int, count: Int): FavoritesPage? {
        val mobileUrl = "$mobileBaseUrl/api/favorites".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        return try {
            val root = http.parseRoot(http.executeGet(mobileUrl.toString()))
            parseFavoritesPage(root, page = page, count = count)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractFavoritesArray(obj: JsonObject): JsonArray? {
        for (key in FAVORITES_ARRAY_KEYS) {
            val value = obj[key] ?: continue
            when (value) {
                is JsonArray -> return value
                is JsonObject -> if (value.isNotEmpty() && value.keys.all { it.isNotEmpty() && it.all(Char::isDigit) }) {
                    return JsonArray(value.entries.sortedBy { it.key.toLongOrNull() ?: Long.MAX_VALUE }.map { it.value })
                }
                else -> Unit
            }
        }
        return null
    }

    private fun parseFavoritesPage(
        root: JsonObject,
        page: Int,
        count: Int
    ): FavoritesPage {
        val data = root["data"]
        val dataObj = data as? JsonObject
        val raw = when (data) {
            is JsonArray -> data
            is JsonObject -> extractFavoritesArray(data)
            else -> null
        } ?: extractFavoritesArray(root)
        val rawTotal = extractOptionalTotal(dataObj) ?: extractOptionalTotal(root)
        val totalPage = extractOptionalTotalPage(dataObj) ?: extractOptionalTotalPage(root)
        val totalCount = when {
            rawTotal == null -> null
            rawTotal > 0 -> rawTotal
            rawTotal == 0 && (raw == null || raw.isEmpty()) &&
                (dataObj?.get("cards") == null && root["cards"] == null) -> 0
            else -> null
        }
        var posts: List<RippoPost> = if (raw != null && raw.isNotEmpty()) {
            raw.mapNotNull { element ->
                val wrapper = element as? JsonObject ?: return@mapNotNull null
                val status = wrapper.objValue("status", "mblog", "weibo")
                    ?: wrapper.objValue("data")
                    ?: if (wrapper.containsKey("status") &&
                        !wrapper.hasAnyKey("idstr", "id", "mid", "mblogid", "mblog_id", "text_raw", "text")
                    ) {
                        return@mapNotNull null
                    } else {
                        wrapper
                    }
                mapPostSafely(parser, status)
            }
        } else {
            emptyList()
        }
        if (posts.isEmpty()) {
            val cardsSource = dataObj?.get("cards") ?: root["cards"] ?: data ?: root
            val mblogs = mutableListOf<JsonObject>()
            collectMblogs(cardsSource, mblogs)
            if (mblogs.isNotEmpty()) {
                posts = mblogs.mapNotNull { mapPostSafely(parser, it) }
            }
        }
        if (posts.isEmpty()) {
            return FavoritesPage(
                posts = emptyList(),
                page = page,
                totalCount = totalCount,
                hasMore = false,
                rawSize = rawSizeOf(raw, posts),
                totalPage = totalPage
            )
        }
        val rawSize = rawSizeOf(raw, posts)
        val hasMore = when {
            totalPage != null && totalPage > 0 -> page < totalPage
            totalCount != null && totalCount > 0 -> {
                val loadedUpperBound = (page - 1) * count + rawSize
                loadedUpperBound < totalCount
            }
            else -> true
        }
        return FavoritesPage(
            posts = posts,
            page = page,
            totalCount = totalCount,
            hasMore = hasMore,
            rawSize = rawSize,
            totalPage = totalPage
        )
    }

    /** 过滤/解析失败前的原始条目数：优先原始数组长度，卡片兜底路径退化为已解析条数。 */
    private fun rawSizeOf(raw: JsonArray?, posts: List<RippoPost>): Int =
        if (raw != null && raw.isNotEmpty()) raw.size else posts.size

    /** 服务端总页数（`total_page` / `totalPage`）；缺省或非正数返回 null。 */
    private fun extractOptionalTotalPage(obj: JsonObject?): Int? {
        if (obj == null) return null
        for (key in arrayOf("total_page", "totalPage")) {
            val value = obj[key] ?: continue
            primitiveInt(value)?.let { if (it > 0) return it }
        }
        return null
    }

    private fun parseCommentsPage(root: JsonObject, previousMaxId: String?): CommentsPage {
        val data = root["data"]
        val dataObj = data as? JsonObject
        val comments = commentsArray(data).mapNotNull { parseComment(it, depth = 0) }
        val nextMaxId = root.stringValue("max_id", "next_max_id").takeIf { it.isNotBlank() }
            ?: dataObj?.stringValue("max_id", "next_max_id")?.takeIf { it.isNotBlank() }
        val nextType = when {
            dataObj != null && dataObj.hasAnyKey("max_id_type") -> dataObj.intValue("max_id_type")
            root.hasAnyKey("max_id_type") -> root.intValue("max_id_type")
            else -> null
        }
        return CommentsPage(
            comments = comments,
            maxId = nextMaxId,
            maxIdType = nextType,
            hasMore = hasMoreCursor(nextMaxId, previousMaxId)
        )
    }

    private fun hasMoreCursor(cursor: String?, previous: String?): Boolean {
        if (cursor.isNullOrBlank()) return false
        if (cursor == "0" || cursor == "-1") return false
        return cursor != previous
    }

    private fun commentsArray(data: JsonElement?): JsonArray = when (data) {
        is JsonArray -> data
        is JsonObject -> data["data"] as? JsonArray
            ?: data["comments"] as? JsonArray
            ?: data["list"] as? JsonArray
            ?: data["items"] as? JsonArray
            ?: data["replies"] as? JsonArray
            ?: JsonArray(emptyList())
        else -> JsonArray(emptyList())
    }

    private fun parseComment(element: JsonElement, depth: Int): RippoComment? {
        val item = element as? JsonObject ?: return null
        val id = item.stringValue("idstr", "id", "mid")
        val textRaw = item.stringValue("text_raw")
        val textHtml = item.stringValue("text")
        WeiboEmoticonRegistry.harvestFromHtml(textHtml)
        val resolvedHtml = WeiboDtoParser.resolveInlineImageLinks(
            rawHtml = textHtml,
            plainText = textRaw.ifBlank { WeiboDtoParser.stripHtml(textHtml) },
            status = item,
        )
        val inlineLinkImage = parseCommentImage(item) ?: extractInlineImageFromHtml(resolvedHtml, id)
        val subItems = item["comments"] as? JsonArray
            ?: item["subComments"] as? JsonArray
            ?: item["sub_comments"] as? JsonArray
            ?: item["replies"] as? JsonArray
            ?: JsonArray(emptyList())
        val subComments = if (depth < 3) {
            subItems.mapNotNull { parseComment(it, depth + 1) }
        } else {
            emptyList()
        }
        return RippoComment(
            id = id,
            author = parseUser(item.objValue("user")),
            text = textRaw.ifBlank { WeiboDtoParser.stripHtml(textHtml) },
            createdAt = item.stringValue("created_at", "createdAt", "time"),
            likesCount = item.intValue("like_counts", "like_count", "likes_count", "attitudes_count"),
            isLiked = item.boolValue("liked", "isLiked", "is_liked", "is_like"),
            image = inlineLinkImage,
            subComments = subComments,
            regionName = parseCommentRegion(item),
            fanBadgeText = parseCommentFanBadge(item)
        )
    }

    private fun extractInlineImageFromHtml(html: String, commentId: String): RippoMedia? {
        if (html.isBlank() || !html.contains("<a", ignoreCase = true)) return null
        val imageUrl = WeiboRichTextParser.parse(html)
            .filterIsInstance<RichTextToken.Link>()
            .firstOrNull { WeiboRichTextParser.isDirectImageUrl(it.url) }
            ?.url
            ?: return null
        val upgraded = WeiboDtoParser.resolveUnwatermarkedImageUrl(WeiboDtoParser.upgradeHttps(imageUrl))
        val isGif = upgraded.contains(".gif", ignoreCase = true)
        return RippoMedia(
            id = "comment_link_image_${commentId.ifBlank { "0" }}",
            type = if (isGif) MediaType.GIF else MediaType.IMAGE,
            thumbnailUrl = upgraded,
            originalUrl = upgraded,
        )
    }

    /** 评论者 IP 属地：优先 region_name / ip_location，回退 comment.source 的短地域文本（过滤设备串）。 */
    private fun parseCommentRegion(item: JsonObject): String {
        val direct = item.stringValue("region_name", "ip_location", "region")
        if (direct.isNotBlank()) return WeiboDtoParser.normalizeRegionName(direct)
        val source = WeiboDtoParser.stripHtml(item.stringValue("source"))
        return regionFromCommentSource(source)
    }

    /** 可选粉丝牌文本：字段出现即取短文本（如 铁粉 / 金粉 / 钻粉），否则空。 */
    private fun parseCommentFanBadge(item: JsonObject): String {
        val direct = item.stringValue("fan_badge_text", "fan_badge", "fanBadgeText")
        if (direct.isNotBlank()) return direct.trim()
        return item.objValue("user")?.stringValue("fan_badge_text", "fan_badge")?.trim().orEmpty()
    }

    private fun parseCommentImage(item: JsonObject): RippoMedia? {
        val value = item["pic"]
            ?: item["image"]
            ?: (item["pics"] as? JsonArray)?.firstOrNull()
            ?: return null
        return parseMedia(value)
    }

    private fun parseMedia(element: JsonElement): RippoMedia? {
        if (element is JsonPrimitive) {
            val url = WeiboDtoParser.upgradeHttps(element.contentOrNull.orEmpty())
            if (url.isBlank()) return null
            val original = WeiboDtoParser.resolveUnwatermarkedImageUrl(url)
            return RippoMedia(
                id = "comment_image",
                type = if (original.contains(".gif", ignoreCase = true)) MediaType.GIF else MediaType.IMAGE,
                thumbnailUrl = url,
                originalUrl = original
            )
        }
        val item = element as? JsonObject ?: return null
        val thumbnail = listOf(item["thumbnail"], item["bmiddle"], item["url"])
            .map(::nestedUrl)
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .let(WeiboDtoParser::upgradeHttps)
        val original = listOf(
            item["largest"],
            item["original"],
            item["mw2000"],
            item["large"],
            item["mw690"],
            item["bmiddle"],
            item["thumbnail"],
            item["url"]
        )
            .map(::nestedUrl)
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .let(WeiboDtoParser::upgradeHttps)
        if (thumbnail.isBlank() && original.isBlank()) return null

        val best = listOf("largest", "original", "mw2000", "large", "mw690", "bmiddle", "thumbnail")
            .mapNotNull { item[it] as? JsonObject }
            .firstOrNull { it.intValue("width") > 0 || it.intValue("height") > 0 }
            ?: item.objValue("geo")
            ?: item
        val isGif = item.stringValue("type").equals("gif", ignoreCase = true) ||
            original.contains(".gif", ignoreCase = true)
        return RippoMedia(
            id = item.stringValue("pid", "idstr", "id").ifBlank { "comment_image" },
            type = if (isGif) MediaType.GIF else MediaType.IMAGE,
            thumbnailUrl = thumbnail.ifBlank { original },
            originalUrl = WeiboDtoParser.resolveUnwatermarkedImageUrl(original.ifBlank { thumbnail }),
            width = best.intValue("width"),
            height = best.intValue("height")
        )
    }

    // ---- parsing: users, notifications, conversations, super topics ----
}
