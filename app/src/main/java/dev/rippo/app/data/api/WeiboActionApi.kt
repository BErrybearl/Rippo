package dev.rippo.app.data.api

import dev.rippo.app.core.richtext.RichTextToken
import dev.rippo.app.core.richtext.WeiboEmoticonRegistry
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class HotSearchItem(
    val rank: Int,
    val title: String,
    val heatText: String = "",
    val badge: String = "",
    val isPromoted: Boolean = false
)

data class SuperTopicSummary(
    val id: String,
    val name: String,
    val level: Int = 1,
    val memberCountText: String = "",
    val isCheckedIn: Boolean = false
)

data class NotificationItem(
    val id: String,
    val sender: RippoUser,
    val text: String,
    val targetExcerpt: String = "",
    val createdAt: String = "",
    val postId: String = "",
    val unread: Boolean = false,
    /** P1-4：通知指向的评论 id（评论/赞/@我 通知）；缺失为空串，绝不回退到 [postId]。 */
    val commentId: String = ""
)

/** One page of comments plus the server cursor needed for the next page. */
data class CommentsPage(
    val comments: List<RippoComment>,
    val maxId: String? = null,
    val maxIdType: Int? = null,
    val hasMore: Boolean = false
)

/**
 * One page of favorites plus optional server total count and pagination flag.
 *
 * [rawSize] 是过滤/解析失败前的服务端原始条目数（默认等于 [posts] 条数，兼容既有构造调用）；
 * [totalPage] 是服务端返回的总页数（`total_page`/`totalPage`），未知为 null。
 */
data class FavoritesPage(
    val posts: List<RippoPost>,
    val page: Int,
    val totalCount: Int? = null,
    val hasMore: Boolean = false,
    val rawSize: Int = posts.size,
    val totalPage: Int? = null
)

/** Public profile + statistics fetched from the mobile profile container. */
data class WeiboUserProfile(
    val user: RippoUser,
    val description: String = "",
    val followersCount: Int = 0,
    val followingCount: Int = 0,
    val postsCount: Int = 0,
    val location: String = "",
    val gender: String? = null,
    val following: Boolean = false,
    val followMe: Boolean = false,
)

/** Optional public profile metadata returned alongside a follow/follower row. */
data class FollowUserMeta(
    val description: String = "",
    val followersCount: Int? = null,
    val followingCount: Int? = null,
    val following: Boolean = false,
    val followMe: Boolean = false,
)

/** One online profile visitor row returned by Weibo visitor endpoints. */
data class VisitorEntry(
    val user: RippoUser,
    val visitedAtText: String = "",
    val visitCount: Int = 1,
    val source: String = "",
)

/** Result of querying Weibo's online profile visitors endpoint. */
data class VisitorFetchResult(
    val visitors: List<VisitorEntry>,
    val notice: String? = null,
    val requiresVip: Boolean = false,
)

/** One page of following/follower users plus the next page/cursor when available. */
data class FollowListPage(
    val users: List<RippoUser>,
    val nextPage: Int?,
    val hasMore: Boolean,
    val userMeta: Map<String, FollowUserMeta> = emptyMap(),
    val totalCount: Int? = null,
    val nextCursor: String? = null,
    val usedDesktop: Boolean = false
)

/** One direct-message or group-chat conversation row. */
data class ChatConversationSummary(
    val id: String,
    val user: RippoUser,
    val lastMessage: String = "",
    val updatedAt: String = "",
    val unreadCount: Int = 0,
    /** 服务端可能返回的私信置顶字段（is_top / isTop / top / pinned）；默认 false。 */
    val isPinned: Boolean = false,
    /** 是否为微博群聊会话。 */
    val isGroup: Boolean = false
)

/** One message bubble inside a 1:1 or group chat thread. */
data class ChatMessage(
    val id: String,
    val text: String,
    val fromMe: Boolean,
    val sender: RippoUser? = null,
    val createdAt: String = "",
    val senderName: String = "",
    val senderAvatarUrl: String = ""
)

/** One historical revision of an edited post, ordered newest-first. */
data class PostEditVersion(
    val versionIndex: Int,
    val text: String,
    val createdAt: String,
    val imageUrls: List<String> = emptyList()
)

/**
 * Clean-room client for Weibo comments, publishing, discovery, super topics,
 * notifications, direct messages and profile statistics.
 *
 * Every request is issued through the caller-supplied [httpClient]. Cookies, UA,
 * `Referer` (unless an endpoint explicitly pins one) and `X-XSRF-TOKEN` are
 * injected by the application's `CookieHeaderInterceptor`; this class only adds
 * endpoint-specific headers such as `Referer: https://weibo.com/fav` +
 * `Origin: https://weibo.com` for desktop favorites and copies the `.weibo.cn`
 * token into mobile write bodies as `st=` because m.weibo.cn rejects writes
 * without it. When no mobile token can be obtained the call fails closed with
 * [OnlineFailureKind.NEED_LOGIN] before any network request is sent. All failures are surfaced as
 * [WeiboApiException] carrying one of the seven [OnlineFailureKind] buckets and
 * the fixed local [OnlineFailureKind.generalUserMessage] (server text is never copied
 * into exception messages).
 */
class WeiboActionApi(
    private val httpClient: OkHttpClient,
    private val parser: WeiboDtoParser = WeiboDtoParser(),
    private val mobileBaseUrl: String = WeiboApiClient.DEFAULT_MOBILE_BASE_URL,
    private val webBaseUrl: String = WeiboApiClient.DEFAULT_WEB_BASE_URL,
    private val json: Json = WeiboDtoParser.defaultJson,
    /** Reads the current `.weibo.cn` `XSRF-TOKEN` (may refresh via session heartbeat). */
    private val xsrfProvider: (suspend () -> String?)? = null,
    /** Reads the current `.weibo.com` `XSRF-TOKEN`; a missing token triggers a `/` prewarm GET. */
    private val webXsrfProvider: (suspend () -> String?)? = null,
    /** Base URL for `api.weibo.com` webim group chat endpoints (overridable for tests). */
    private val apiBaseUrl: String = DEFAULT_WEBIM_BASE_URL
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
        val root = parseRoot(executeGet(url.toString()))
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
        val root = parseRoot(executeGet(url.toString()))
        return commentsArray(root["data"]).mapNotNull { parseComment(it, depth = 0) }
    }

    /** New post via `POST m.weibo.cn/api/statuses/update`; returns the created id. */
    suspend fun postStatus(text: String, picIds: List<String> = emptyList()): String {
        require(text.isNotBlank() || picIds.isNotEmpty()) { "text or picIds is required" }
        val st = requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("content", text)
            .add("visible", "0")
            .apply {
                if (picIds.isNotEmpty()) add("picId", picIds.joinToString(","))
            }
            .add("st", st)
            .build()
        return parseCreatedId(executePost("$mobileBaseUrl/api/statuses/update", form))
    }

    /** Uploads one image through `POST m.weibo.cn/api/statuses/uploadPic`; returns the pic id. */
    suspend fun uploadPic(
        imageBytes: ByteArray,
        fileName: String = "upload.jpg",
        mimeType: String = "image/jpeg"
    ): String {
        require(imageBytes.isNotEmpty()) { "imageBytes must not be empty" }
        require(fileName.isNotBlank()) { "fileName must not be blank" }
        val st = requireMobileXsrfToken()
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("type", "json")
            .addFormDataPart("st", st)
            .addFormDataPart(
                "pic",
                fileName,
                imageBytes.toRequestBody(mimeType.toMediaTypeOrNull())
            )
            .build()
        return parseUploadedPicId(executePost("$mobileBaseUrl/api/statuses/uploadPic", body))
    }

    /** Repost via `POST m.weibo.cn/api/statuses/repost`. */
    suspend fun repostStatus(
        postId: String,
        text: String = "",
        commentAlso: Boolean = false
    ): String {
        require(postId.isNotBlank()) { "postId must not be blank" }
        val st = requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("id", postId)
            .add("mid", postId)
            .add("content", text)
            .add("dualPost", if (commentAlso) "1" else "0")
            .add("st", st)
            .build()
        return parseCreatedId(executePost("$mobileBaseUrl/api/statuses/repost", form))
    }

    /** Top-level comment via `POST m.weibo.cn/api/comments/create`. */
    suspend fun postComment(
        postId: String,
        text: String,
        repostAlso: Boolean = false
    ): String {
        require(postId.isNotBlank()) { "postId must not be blank" }
        require(text.isNotBlank()) { "text must not be blank" }
        val st = requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("id", postId)
            .add("mid", postId)
            .add("content", text)
            .add("dualPost", if (repostAlso) "1" else "0")
            .add("st", st)
            .build()
        return parseCreatedId(executePost("$mobileBaseUrl/api/comments/create", form))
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
        val st = requireMobileXsrfToken()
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
        return parseCreatedId(executePost("$mobileBaseUrl/api/comments/reply", form))
    }

    /** Like/unlike via `POST m.weibo.cn/api/attitudes/{create,destroy}`. */
    suspend fun setLike(postId: String, like: Boolean) {
        require(postId.isNotBlank()) { "postId must not be blank" }
        val endpoint = if (like) "create" else "destroy"
        val st = requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("id", postId)
            .add("attitude", "heart")
            .add("st", st)
            .build()
        parseActionResponse(executePost("$mobileBaseUrl/api/attitudes/$endpoint", form))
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
            prewarmWebXsrfIfMissing()
            val body = buildJsonObject {
                put("id", commentId)
                put("object_type", "comment")
            }.toString().toRequestBody(JSON_MEDIA_TYPE)
            parseActionResponse(
                executePost(
                    url = "$webBaseUrl/ajax/statuses/$webEndpoint",
                    body = body,
                    headers = mapOf(
                        "Referer" to "$WEB_ORIGIN/",
                        "Origin" to WEB_ORIGIN,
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
            val st = requireMobileXsrfToken()
            val form = FormBody.Builder()
                .add("id", commentId)
                .add("attitude", "heart")
                .add("type", "comment")
                .add("st", st)
                .build()
            parseActionResponse(executePost("$mobileBaseUrl/api/attitudes/$mobileEndpoint", form))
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
     * Fetches a single post by numeric `id`/`mid` or alphanumeric `mblogid`.
     * Tries mobile `GET m.weibo.cn/statuses/show?id=` then falls back to desktop
     * `GET weibo.com/ajax/statuses/show?id=`.
     */
    suspend fun fetchPostById(postId: String): RippoPost {
        val normalized = postId.trim()
        require(normalized.isNotBlank()) { "postId must not be blank" }
        val mobileUrl = "$mobileBaseUrl/statuses/show".toHttpUrl().newBuilder()
            .addQueryParameter("id", normalized)
            .build()
        val mobileError: Throwable? = try {
            val root = parseRoot(executeGet(mobileUrl.toString()))
            val statusObj = root.objValue("data") ?: root
            return parser.mapStatusObject(statusObj)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            error
        }

        val webUrl = "$webBaseUrl/ajax/statuses/show".toHttpUrl().newBuilder()
            .addQueryParameter("id", normalized)
            .build()
        return try {
            val root = parseRoot(
                executeFavoritesGet(
                    webUrl.toString(),
                    mapOf(
                        "Referer" to "$WEB_ORIGIN/",
                        "X-Requested-With" to "XMLHttpRequest"
                    )
                )
            )
            val statusObj = root.objValue("data") ?: root
            parser.mapStatusObject(statusObj)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (desktopError: Throwable) {
            throw mobileError ?: desktopError
        }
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
        prewarmWebXsrfIfMissing()
        val body = buildJsonObject { put("id", postId) }
            .toString()
            .toRequestBody(JSON_MEDIA_TYPE)
        parseActionResponse(
            executePost(
                url = "$webBaseUrl/ajax/statuses/$endpoint",
                body = body,
                headers = mapOf(
                    "Referer" to FAVORITES_REFERER,
                    "Origin" to WEB_ORIGIN
                )
            )
        )
    }

    /** Long-text expansion via `GET m.weibo.cn/statuses/extend?id=`; returns plain text. */
    suspend fun fetchLongText(postId: String): String {
        require(postId.isNotBlank()) { "postId must not be blank" }
        val url = "$mobileBaseUrl/statuses/extend".toHttpUrl().newBuilder()
            .addQueryParameter("id", postId)
            .build()
        val root = parseRoot(executeGet(url.toString()))
        val data = root["data"]
        val raw = when (data) {
            is JsonPrimitive -> data.contentOrNull.orEmpty()
            is JsonObject -> data.stringValue("longTextContent", "longText", "content", "text")
            else -> ""
        }.ifBlank {
            root.stringValue("longTextContent", "longText", "content", "text")
        }
        return WeiboDtoParser.stripHtml(raw)
    }

    /**
     * Edit history revisions for [postId] (ordered newest-first).
     * Tries desktop `GET weibo.com/ajax/statuses/editHistory?mid=<postId>&id=<postId>&page=1`
     * with `Referer: https://weibo.com/`, `X-Requested-With: XMLHttpRequest`, and `Accept`,
     * then falls back to mobile `GET m.weibo.cn/statuses/editHistory?id=<postId>&page=1`.
     * When both fail with non-404 errors: resolves numeric `mid` via [fetchPostById] if
     * [postId] is an alphanumeric `mblogid` (retrying desktop + mobile with `mid`), then tries
     * `m.weibo.cn/api/statuses/editHistory` and the mobile container
     * `231095_-_edithistory_-_<id>`.
     * Returns an empty list safely when the endpoint returns empty or HTTP 404.
     */
    suspend fun fetchEditHistory(postId: String): List<PostEditVersion> {
        val normalized = postId.trim()
        require(normalized.isNotBlank()) { "postId must not be blank" }

        val desktopResult = tryFetchEditHistoryDesktop(normalized)
        desktopResult.getOrNull()?.let { versions ->
            if (versions.isNotEmpty()) return versions
        }

        val mobileResult = tryFetchEditHistoryMobile(
            path = "/statuses/editHistory",
            postId = normalized,
            refererId = normalized,
        )
        mobileResult.getOrNull()?.let { return it }

        val desktopError = desktopResult.exceptionOrNull()
        val mobileError = mobileResult.exceptionOrNull()
        if (desktopError == null) {
            // Desktop returned empty and mobile failed; treat safely as empty list.
            return emptyList()
        }
        if ((desktopError as? WeiboApiException)?.httpStatus == 404 ||
            (mobileError as? WeiboApiException)?.httpStatus == 404
        ) {
            return emptyList()
        }

        // Fallback ladder only runs after both primary endpoints returned non-404 errors.
        var effectiveId = normalized
        if (!isNumericPostId(normalized)) {
            val resolvedMid = try {
                fetchPostById(normalized).mid.trim()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                ""
            }
            if (resolvedMid.isNotBlank() && resolvedMid != normalized) {
                effectiveId = resolvedMid
                val retryDesktop = tryFetchEditHistoryDesktop(effectiveId)
                retryDesktop.getOrNull()?.let { versions ->
                    if (versions.isNotEmpty()) return versions
                }
                val retryMobile = tryFetchEditHistoryMobile(
                    path = "/statuses/editHistory",
                    postId = effectiveId,
                    refererId = effectiveId,
                )
                retryMobile.getOrNull()?.let { versions ->
                    if (versions.isNotEmpty()) return versions
                }
                if (retryDesktop.getOrNull() != null || retryMobile.getOrNull() != null) {
                    return emptyList()
                }
            }
        }

        val mobileApiAlias = tryFetchEditHistoryMobile(
            path = "/api/statuses/editHistory",
            postId = effectiveId,
            refererId = effectiveId,
        )
        mobileApiAlias.getOrNull()?.let { versions ->
            if (versions.isNotEmpty()) return versions
        }
        if ((mobileApiAlias.exceptionOrNull() as? WeiboApiException)?.httpStatus == 404) {
            return emptyList()
        }

        val containerResult = tryFetchEditHistoryContainer(effectiveId)
        containerResult.getOrNull()?.let { return it }
        if ((containerResult.exceptionOrNull() as? WeiboApiException)?.httpStatus == 404) {
            return emptyList()
        }

        throw desktopError
    }

    private suspend fun tryFetchEditHistoryDesktop(postId: String): Result<List<PostEditVersion>> {
        val webUrl = "$webBaseUrl/ajax/statuses/editHistory".toHttpUrl().newBuilder()
            .addQueryParameter("mid", postId)
            .addQueryParameter("id", postId)
            .addQueryParameter("page", "1")
            .build()
        val webHeaders = mapOf(
            "Referer" to "$WEB_ORIGIN/",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        return try {
            val root = parseRoot(executeFavoritesGet(webUrl.toString(), webHeaders))
            Result.success(parseEditHistoryVersions(root))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private suspend fun tryFetchEditHistoryMobile(
        path: String,
        postId: String,
        refererId: String,
    ): Result<List<PostEditVersion>> {
        val mobileUrl = "$mobileBaseUrl$path".toHttpUrl().newBuilder()
            .addQueryParameter("id", postId)
            .addQueryParameter("page", "1")
            .build()
        val mobileHeaders = mapOf(
            "Referer" to "$MOBILE_ORIGIN/detail/$refererId",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        return try {
            val root = parseRoot(executeFavoritesGet(mobileUrl.toString(), mobileHeaders))
            Result.success(parseEditHistoryVersions(root))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private suspend fun tryFetchEditHistoryContainer(postId: String): Result<List<PostEditVersion>> {
        val containerUrl = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", "231095_-_edithistory_-_$postId")
            .build()
        val mobileHeaders = mapOf(
            "Referer" to "$MOBILE_ORIGIN/detail/$postId",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        return try {
            val root = parseRoot(executeFavoritesGet(containerUrl.toString(), mobileHeaders))
            Result.success(parseEditHistoryVersions(root))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private fun isNumericPostId(id: String): Boolean =
        id.isNotEmpty() && id.all { it in '0'..'9' }

    private fun parseEditHistoryVersions(root: JsonObject): List<PostEditVersion> {
        val data = root["data"]
        val directArray = root["statuses"] as? JsonArray
            ?: (data as? JsonArray)
            ?: (data as? JsonObject)?.let { obj ->
                obj["statuses"] as? JsonArray
                    ?: obj["list"] as? JsonArray
                    ?: obj["data"] as? JsonArray
                    ?: obj["items"] as? JsonArray
                    ?: obj["versions"] as? JsonArray
            }

        val objects: List<JsonObject> = if (directArray != null) {
            directArray.mapNotNull { entry ->
                val obj = entry as? JsonObject ?: return@mapNotNull null
                obj.objValue("mblog", "status") ?: obj
            }
        } else {
            val mblogs = mutableListOf<JsonObject>()
            val cardsSource = (data as? JsonObject)?.get("cards") ?: root["cards"]
            if (cardsSource != null) {
                collectMblogs(cardsSource, mblogs)
            }
            mblogs
        }
        if (objects.isEmpty()) return emptyList()
        val total = objects.size
        return objects.mapIndexed { index, item ->
            val explicitVersion = item.intValue("version", "version_index", "versionIndex")
            val versionIndex = if (explicitVersion > 0) explicitVersion else (total - index)
            val textRaw = item.stringValue("text_raw")
            val text = textRaw.ifBlank {
                WeiboDtoParser.stripHtml(
                    item.stringValue("text", "content", "longTextContent", "longText")
                )
            }
            val createdAt = item.stringValue("created_at", "createdAt", "edit_at", "editAt", "time")
            PostEditVersion(
                versionIndex = versionIndex,
                text = text,
                createdAt = createdAt,
                imageUrls = extractEditVersionImageUrls(item)
            )
        }
    }

    private fun extractEditVersionImageUrls(item: JsonObject): List<String> {
        val urls = ArrayList<String>()
        val picInfos = item["pic_infos"] as? JsonObject
        if (picInfos != null && picInfos.isNotEmpty()) {
            val orderedIds = (item["pic_ids"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { id -> id.isNotBlank() } }
                ?.takeIf { it.isNotEmpty() }
                ?: picInfos.keys.toList()
            for (picId in orderedIds) {
                val info = picInfos[picId] as? JsonObject ?: continue
                val url = bestImageUrlFromObject(info)
                if (url.isNotBlank()) urls.add(WeiboDtoParser.upgradeHttps(url))
            }
            if (urls.isNotEmpty()) return urls
        }

        val picsArray = item["pics"] as? JsonArray ?: item["pic_urls"] as? JsonArray
        if (picsArray != null && picsArray.isNotEmpty()) {
            for (entry in picsArray) {
                val url = when (entry) {
                    is JsonPrimitive -> entry.contentOrNull.orEmpty()
                    is JsonObject -> bestImageUrlFromObject(entry)
                    else -> ""
                }
                if (url.isNotBlank()) urls.add(WeiboDtoParser.upgradeHttps(url))
            }
            if (urls.isNotEmpty()) return urls
        }

        val single = item.stringValue("original_pic", "bmiddle_pic", "thumbnail_pic")
        if (single.isNotBlank()) urls.add(WeiboDtoParser.upgradeHttps(single))
        return urls
    }

    private fun bestImageUrlFromObject(obj: JsonObject): String = listOf(
        obj["largest"],
        obj["original"],
        obj["mw2000"],
        obj["large"],
        obj["mw690"],
        obj["bmiddle"],
        obj["thumbnail"],
        obj["url"]
    )
        .map(::nestedUrl)
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
        .ifBlank { obj.stringValue("original_pic", "bmiddle_pic", "thumbnail_pic") }

    suspend fun fetchHotSearch(): List<HotSearchItem> {
        val root = parseRoot(executeGet("$webBaseUrl/ajax/side/hotSearch"))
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
        val root = parseRoot(executeGet(url.toString()))
        val mblogs = mutableListOf<JsonObject>()
        collectMblogs(root["data"], mblogs)
        return mblogs.mapNotNull { element ->
            mapPostSafely(element)
        }
    }

    /**
     * "My super topics" list via `GET m.weibo.cn/api/container/getIndex`
     * with `containerid=100803_-_followsuper`.
     */
    suspend fun fetchMySuperTopics(): List<SuperTopicSummary> {
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", FOLLOW_SUPER_CONTAINER_ID)
            .build()
        val root = parseRoot(executeGet(url.toString()))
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
        val root = parseRoot(executeGet(url.toString()))
        val mblogs = mutableListOf<JsonObject>()
        collectMblogs(root["data"], mblogs)
        return mblogs.mapNotNull { mapPostSafely(it) }
    }

    /**
     * Super-topic check-in via the official desktop AJ bridge:
     * `GET weibo.com/p/aj/general/button?ajwvr=6&api=http://i.huati.weibo.com/aj/super/checkin&id=<containerId>&status=0&texta=签到&textb=已签到`.
     */
    suspend fun checkInSuperTopic(containerId: String) {
        require(containerId.isNotBlank()) { "containerId must not be blank" }
        val url = "$webBaseUrl/p/aj/general/button".toHttpUrl().newBuilder()
            .addQueryParameter("ajwvr", "6")
            .addQueryParameter("api", SUPER_TOPIC_CHECKIN_API)
            .addQueryParameter("id", containerId)
            .addQueryParameter("status", "0")
            .addQueryParameter("texta", "签到")
            .addQueryParameter("textb", "已签到")
            .build()
        val root = parseRoot(executeGet(url.toString()))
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
        val root = parseRoot(executeGet(url.toString()))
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
        val root = parseRoot(executeGet(url.toString()))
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
            val root = parseRoot(executeGet(url.toString()))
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
            .addQueryParameter("source", WEBIM_SOURCE)
            .apply {
                if (!maxId.isNullOrBlank()) addQueryParameter("max_mid", maxId)
            }
            .build()
        val root = parseWebImRoot(
            executeFavoritesGet(
                url = url.toString(),
                headers = mapOf(
                    "Referer" to WEBIM_CHAT_REFERER,
                    "Origin" to DEFAULT_WEBIM_BASE_URL,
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
            val root = parseRoot(
                executeFavoritesGet(
                    url = url.toString(),
                    headers = mapOf(
                        "Referer" to "$MOBILE_ORIGIN/message/groupchat?gid=$gid",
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
        val st = requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("uid", uid)
            .add("content", text)
            .add("st", st)
            .build()
        return parseCreatedId(executePost("$mobileBaseUrl/api/chat/send", form))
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
            .add("source", WEBIM_SOURCE)
            .build()
        val root = parseWebImRoot(
            executePost(
                url = "$apiBaseUrl/webim/groupchat/send_message.json",
                body = form,
                headers = mapOf("Referer" to WEBIM_CHAT_REFERER)
            )
        )
        return when (val data = root["data"]) {
            is JsonPrimitive -> data.contentOrNull.orEmpty()
            is JsonObject -> data.stringValue("idstr", "id", "mid", "msg_id")
            else -> root.stringValue("idstr", "id", "mid", "msg_id")
        }
    }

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
        val root = parseRoot(executeGet(url.toString()))
        val info = root.objValue("data")?.objValue("userInfo")
            ?: root.objValue("userInfo")
            ?: root.objValue("data")?.objValue("user")
            ?: throw parseFailure()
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
            "Referer" to "$WEB_ORIGIN/u/$targetUid",
            "Origin" to WEB_ORIGIN,
            "X-Requested-With" to "XMLHttpRequest",
        )
        val desktopEndpoint = if (follow) "create" else "destroy"
        val desktopBody = buildJsonObject {
            if (follow) put("friend_uid", targetUid) else put("uid", targetUid)
        }.toString().toRequestBody(JSON_MEDIA_TYPE)

        val desktopError: Throwable? = try {
            prewarmWebXsrfIfMissing()
            parseActionResponse(
                executePost(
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
            requireMobileXsrfToken()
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
                parseActionResponse(executePost("$mobileBaseUrl/api/friendships/$endpoint", form))
                return true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                lastMobileError = error
            }
        }
        throw desktopError ?: lastMobileError ?: parseFailure()
    }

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
            "Referer" to "$WEB_ORIGIN/u/$targetUid",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        var detectedVipGate = false
        var firstFailure: Throwable? = null

        val desktopOutcome = try {
            val rawBody = executeFavoritesGet(webUrl.toString(), webHeaders)
            val root = parseJsonObject(rawBody)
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
            .addQueryParameter("containerid", VISITORS_CONTAINER_ID)
            .build()
        val mobileHeaders = mapOf(
            "Referer" to "$MOBILE_ORIGIN/u/$targetUid",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        val mobileOutcome = try {
            val rawBody = executeFavoritesGet(mobileUrl.toString(), mobileHeaders)
            val root = parseJsonObject(rawBody)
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
                notice = VISITOR_VIP_NOTICE,
                requiresVip = true,
            )
        }
        if (firstFailure != null && desktopOutcome == null && mobileOutcome == null) {
            val kind = OnlineFailureKind.fromThrowable(firstFailure)
            val notice = when (kind) {
                OnlineFailureKind.NEED_LOGIN -> "登录状态已失效，请重新登录后再查看在线访客。"
                OnlineFailureKind.OFFLINE -> "网络连接不可用，请检查网络后重试。"
                else -> VISITOR_UNAVAILABLE_NOTICE
            }
            return VisitorFetchResult(
                visitors = emptyList(),
                notice = notice,
                requiresVip = false,
            )
        }
        return VisitorFetchResult(
            visitors = emptyList(),
            notice = VISITOR_EMPTY_NOTICE,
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

    /**
     * Fetch a user's liked posts via desktop endpoint `GET weibo.com/ajax/statuses/likelist`,
     * falling back to mobile `GET m.weibo.cn/api/container/getIndex?containerid=231093_-_selflike_-_<uid>`
     * when the desktop endpoint fails or returns empty on page 1.
     */
    suspend fun fetchLikedPosts(uid: String, page: Int = 1): List<RippoPost> {
        val normalizedUid = uid.trim()
        require(normalizedUid.isNotBlank()) { "uid must not be blank" }
        require(page > 0) { "page must be positive" }
        val webUrl = "$webBaseUrl/ajax/statuses/likelist".toHttpUrl().newBuilder()
            .addQueryParameter("uid", normalizedUid)
            .addQueryParameter("page", page.toString())
            .build()
        val webHeaders = mapOf(
            "Referer" to "$WEB_ORIGIN/u/$normalizedUid",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        val desktopResult: Result<List<RippoPost>> = try {
            val root = parseRoot(executeFavoritesGet(webUrl.toString(), webHeaders))
            val mblogs = mutableListOf<JsonObject>()
            collectMblogs(root["data"] ?: root["list"] ?: root["statuses"], mblogs)
            Result.success(mblogs.mapNotNull { mapPostSafely(it) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }

        desktopResult.getOrNull()?.let { posts ->
            if (posts.isNotEmpty() || page > 1) return posts
        }

        val mobilePosts = try {
            val mobileUrl = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
                .addQueryParameter("containerid", "231093_-_selflike_-_$normalizedUid")
                .addQueryParameter("page", page.toString())
                .build()
            val mobileHeaders = mapOf(
                "Referer" to "$MOBILE_ORIGIN/u/$normalizedUid",
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to JSON_ACCEPT_HEADER,
            )
            val root = parseRoot(executeFavoritesGet(mobileUrl.toString(), mobileHeaders))
            val mblogs = mutableListOf<JsonObject>()
            collectMblogs(root["data"] ?: root["list"] ?: root["statuses"], mblogs)
            mblogs.mapNotNull { mapPostSafely(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        if (mobilePosts != null && (mobilePosts.isNotEmpty() || desktopResult.isFailure)) {
            return mobilePosts
        }
        desktopResult.getOrNull()?.let { return it }
        throw desktopResult.exceptionOrNull()!!
    }

    /**
     * Fetches a user's album media wall via desktop
     * `GET weibo.com/ajax/profile/getImageWall?uid=<uid>&sinceid=0&has_album=true`.
     * Falls back to extracting deduplicated media from [fetchUserPosts] when the desktop
     * endpoint fails or returns empty on page 1.
     */
    suspend fun fetchUserAlbumMedia(uid: String, page: Int = 1): List<RippoMedia> {
        val normalizedUid = uid.trim()
        require(normalizedUid.isNotBlank()) { "uid must not be blank" }
        require(page > 0) { "page must be positive" }
        val webUrl = "$webBaseUrl/ajax/profile/getImageWall".toHttpUrl().newBuilder()
            .addQueryParameter("uid", normalizedUid)
            .addQueryParameter("sinceid", "0")
            .addQueryParameter("has_album", "true")
            .apply {
                if (page > 1) addQueryParameter("page", page.toString())
            }
            .build()
        val webHeaders = mapOf(
            "Referer" to "$WEB_ORIGIN/u/$normalizedUid",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        val desktopResult: Result<List<RippoMedia>> = try {
            val root = parseRoot(executeFavoritesGet(webUrl.toString(), webHeaders))
            Result.success(parseImageWallMedia(root))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }

        desktopResult.getOrNull()?.let { items ->
            if (items.isNotEmpty() || page > 1) return items
        }

        val fallbackMedia = try {
            extractAlbumMediaFromPosts(fetchUserPosts(normalizedUid))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        if (fallbackMedia != null && (fallbackMedia.isNotEmpty() || desktopResult.isFailure)) {
            return fallbackMedia
        }
        desktopResult.getOrNull()?.let { return it }
        throw desktopResult.exceptionOrNull()!!
    }

    private fun parseImageWallMedia(root: JsonObject): List<RippoMedia> {
        val dataObj = root.objValue("data")
        val rawList = dataObj?.get("list") as? JsonArray
            ?: dataObj?.get("pic_list") as? JsonArray
            ?: dataObj?.get("items") as? JsonArray
            ?: root["list"] as? JsonArray
            ?: return emptyList()
        val seen = LinkedHashSet<String>()
        val result = ArrayList<RippoMedia>(rawList.size)
        for (entry in rawList) {
            val obj = entry as? JsonObject ?: continue
            val media = parseImageWallItem(obj) ?: continue
            val dedupKey = media.id.ifBlank { media.originalUrl.ifBlank { media.thumbnailUrl } }
            if (dedupKey.isNotBlank() && seen.add(dedupKey)) {
                result.add(media)
            }
        }
        return result
    }

    private fun parseImageWallItem(item: JsonObject): RippoMedia? {
        val pid = item.stringValue("pid", "pic_id", "picId", "idstr", "id").trim()
        val typeRaw = item.stringValue("type").lowercase()
        val liveVideo = item.stringValue("video", "live_video_url", "liveVideoUrl", "videoSrc")
            .takeIf { it.isNotBlank() }
            ?.let(WeiboDtoParser::upgradeHttps)
        val explicitOrig = bestImageUrlFromObject(item)
            .takeIf { it.isNotBlank() }
            ?.let { WeiboDtoParser.resolveUnwatermarkedImageUrl(WeiboDtoParser.upgradeHttps(it)) }
        val explicitThumb = listOf(
            item["mw690"],
            item["bmiddle"],
            item["large"],
            item["thumbnail"],
            item["url"],
        )
            .map(::nestedUrl)
            .firstOrNull { it.isNotBlank() }
            ?.let(WeiboDtoParser::upgradeHttps)
        val isGif = typeRaw == "gif" || explicitOrig?.contains(".gif", ignoreCase = true) == true
        val isVideo = typeRaw == "video"
        val isLive = !liveVideo.isNullOrBlank() || typeRaw == "livephoto"

        val ext = if (isGif) "gif" else "jpg"
        val originalUrl = explicitOrig?.takeIf { it.isNotBlank() }
            ?: pid.takeIf { ALBUM_PID_REGEX.matches(it) }?.let { "https://wx1.sinaimg.cn/large/$it.$ext" }
            ?: return null
        val thumbnailUrl = explicitThumb?.takeIf { it.isNotBlank() }
            ?: pid.takeIf { ALBUM_PID_REGEX.matches(it) }?.let { "https://wx1.sinaimg.cn/mw690/$it.$ext" }
            ?: originalUrl
        return RippoMedia(
            id = pid.ifBlank { originalUrl },
            type = when {
                isVideo -> MediaType.VIDEO
                isLive -> MediaType.LIVE_PHOTO
                isGif -> MediaType.GIF
                else -> MediaType.IMAGE
            },
            thumbnailUrl = thumbnailUrl,
            originalUrl = originalUrl,
            liveVideoUrl = liveVideo,
            width = item.intValue("width"),
            height = item.intValue("height"),
        )
    }

    private fun extractAlbumMediaFromPosts(posts: List<RippoPost>): List<RippoMedia> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<RippoMedia>()
        for (post in posts) {
            for (media in post.media) {
                val key = media.id.ifBlank { media.originalUrl.ifBlank { media.thumbnailUrl } }
                if (key.isNotBlank() && seen.add(key)) {
                    result.add(media)
                }
            }
        }
        return result
    }

    /**
     * Best-effort fetch of Weibo's emoticon dictionary via `GET weibo.com/ajax/statuses/config`.
     */
    suspend fun fetchEmoticonConfig(): Int {
        val body = executeFavoritesGet(
            url = "$webBaseUrl/ajax/statuses/config",
            headers = mapOf(
                "Referer" to "$WEB_ORIGIN/",
                "X-Requested-With" to "XMLHttpRequest",
            ),
        )
        return WeiboEmoticonRegistry.registerFromConfigJson(body)
    }

    /**
     * One user's post feed via `GET m.weibo.cn/api/container/getIndex`
     * with `type=uid&value=<uid>&containerid=107603<uid>`; [sinceId] adds `since_id`.
     */
    suspend fun fetchUserPosts(uid: String, sinceId: String? = null): List<RippoPost> {
        require(uid.isNotBlank()) { "uid must not be blank" }
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("type", "uid")
            .addQueryParameter("value", uid)
            .addQueryParameter("containerid", "107603$uid")
            .apply {
                if (!sinceId.isNullOrBlank()) addQueryParameter("since_id", sinceId)
            }
            .build()
        val root = parseRoot(executeGet(url.toString()))
        val mblogs = mutableListOf<JsonObject>()
        collectMblogs(root["data"], mblogs)
        return mblogs.mapNotNull { mapPostSafely(it) }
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
            "$WEB_ORIGIN/u/page/follow/$uid?relate=fans"
        } else {
            "$WEB_ORIGIN/u/page/follow/$uid"
        }
        val headers = mapOf(
            "Referer" to referer,
            "X-Requested-With" to "XMLHttpRequest"
        )
        val desktopResult: Result<FollowListPage> = try {
            val root = parseRoot(executeFavoritesGet(urlBuilder.build().toString(), headers))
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
        val root = parseRoot(executeGet(url.toString()))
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
        val root = parseRoot(executeGet(url.toString()))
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
            "Referer" to "$WEB_ORIGIN/",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )

        val desktopResult: Result<FavoritesPage> = try {
            val root = parseRoot(executeFavoritesGet(webUrl.toString(), webHeaders))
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
            "Referer" to "$WEB_ORIGIN/",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        return try {
            val root = parseRoot(executeFavoritesGet(webUrl.toString(), webHeaders))
            parseFavoritesPage(root, page = page, count = count)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun tryFetchMobileFavoritesContainerPage(page: Int, count: Int): FavoritesPage? {
        val mobileUrl = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", FAVORITES_CONTAINER_ID)
            .addQueryParameter("page", page.toString())
            .build()
        return try {
            val root = parseRoot(executeGet(mobileUrl.toString()))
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
            val root = parseRoot(executeGet(mobileUrl.toString()))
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
                mapPostSafely(status)
            }
        } else {
            emptyList()
        }
        if (posts.isEmpty()) {
            val cardsSource = dataObj?.get("cards") ?: root["cards"] ?: data ?: root
            val mblogs = mutableListOf<JsonObject>()
            collectMblogs(cardsSource, mblogs)
            if (mblogs.isNotEmpty()) {
                posts = mblogs.mapNotNull { mapPostSafely(it) }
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

    private fun extractOptionalTotal(obj: JsonObject?): Int? {
        if (obj == null) return null
        val keys = arrayOf("total_number", "totalNumber", "total_count", "totalCount", "total")
        for (key in keys) {
            val value = obj[key] ?: continue
            primitiveInt(value)?.let { if (it >= 0) return it }
        }
        return null
    }

    /** 服务端总页数（`total_page` / `totalPage`）；缺省或非正数返回 null。 */
    private fun extractOptionalTotalPage(obj: JsonObject?): Int? {
        if (obj == null) return null
        for (key in arrayOf("total_page", "totalPage")) {
            val value = obj[key] ?: continue
            primitiveInt(value)?.let { if (it > 0) return it }
        }
        return null
    }

    private suspend fun executeFavoritesGet(
        url: String,
        headers: Map<String, String>
    ): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (name, value) -> builder.header(name, value) }
        return awaitBody(builder.build())
    }

    // ---- parsing: comments ----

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

    private fun parseUser(item: JsonObject?): RippoUser {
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

    private fun looksLikeUser(item: JsonObject): Boolean {
        if (item.hasAnyKey("card_type", "card_group", "cards", "mblog")) return false
        return item.stringValue("screen_name", "name", "nickname").isNotBlank() &&
            item.stringValue("idstr", "id", "uid").isNotBlank()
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

    private fun extractAvatarUrl(item: JsonObject?): String =
        WeiboDtoParser.pickAvatarUrl(item)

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

    private fun mapPostSafely(status: JsonObject): RippoPost? =
        runCatching { parser.mapStatusObject(status) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()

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

    private fun parseCreatedId(rawBody: String): String {
        val root = parseRoot(rawBody)
        return when (val data = root["data"]) {
            is JsonPrimitive -> data.contentOrNull.orEmpty()
            is JsonObject -> data.stringValue("idstr", "id", "mid", "comment_id", "status_id", "mblogid")
            is JsonArray -> (data.firstOrNull() as? JsonObject)
                ?.stringValue("idstr", "id", "mid", "comment_id", "status_id")
                .orEmpty()
            else -> root.stringValue("idstr", "id", "mid")
        }
    }

    private fun parseUploadedPicId(rawBody: String): String {
        val root = parseRoot(rawBody)
        return when (val data = root["data"]) {
            is JsonPrimitive -> data.contentOrNull.orEmpty()
            is JsonObject -> data.stringValue("pic_id", "picId", "pid", "idstr", "id", "mid")
            is JsonArray -> (data.firstOrNull() as? JsonObject)
                ?.stringValue("pic_id", "picId", "pid", "idstr", "id")
                .orEmpty()
            else -> root.stringValue("pic_id", "picId", "pid")
        }
    }

    private fun parseActionResponse(rawBody: String): JsonObject = parseRoot(rawBody)

    private fun parseFailure(cause: Throwable? = null): WeiboApiException =
        WeiboApiException(
            httpStatus = 200,
            message = OnlineFailureKind.PARSE_ERROR.generalUserMessage,
            failureKind = OnlineFailureKind.PARSE_ERROR,
            cause = cause,
            responseShape = OnlineResponseShape.JSON_OBJECT
        )

    private fun parseJsonObject(rawBody: String): JsonObject {
        if (rawBody.isBlank()) throw parseFailure()
        val element = try {
            json.parseToJsonElement(rawBody)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw parseFailure(cause = e)
        }
        return element as? JsonObject ?: throw parseFailure()
    }

    private fun parseRoot(rawBody: String): JsonObject {
        val root = parseJsonObject(rawBody)
        val ok = root["ok"]?.let { primitiveInt(it) }
        if (ok != null && ok != 1) {
            val kind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok)
            throw WeiboApiException(
                httpStatus = 200,
                weiboOk = ok,
                message = kind.generalUserMessage,
                failureKind = kind,
                responseShape = OnlineResponseShape.JSON_OBJECT
            )
        }
        return root
    }

    private fun parseWebImRoot(rawBody: String): JsonObject {
        val root = parseJsonObject(rawBody)
        val errorCode = root["error_code"]?.let { primitiveInt(it) }
            ?: root["errno"]?.let { primitiveInt(it) }
        if (errorCode != null && errorCode != 0) {
            val kind = when (errorCode) {
                21301, 21314, 21315, 21327, 21332, -100 -> OnlineFailureKind.NEED_LOGIN
                10022, 10023, 10024 -> OnlineFailureKind.RATE_LIMITED
                else -> OnlineFailureKind.SERVER
            }
            throw WeiboApiException(
                httpStatus = 200,
                weiboOk = errorCode,
                message = kind.generalUserMessage,
                failureKind = kind,
                responseShape = OnlineResponseShape.JSON_OBJECT
            )
        }
        val ok = root["ok"]?.let { primitiveInt(it) }
        if (ok != null && ok != 1) {
            val kind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok)
            throw WeiboApiException(
                httpStatus = 200,
                weiboOk = ok,
                message = kind.generalUserMessage,
                failureKind = kind,
                responseShape = OnlineResponseShape.JSON_OBJECT
            )
        }
        if (root.hasAnyKey("result")) {
            val resultPrimitive = root["result"] as? JsonPrimitive
            if (resultPrimitive?.booleanOrNull == false) {
                val kind = OnlineFailureKind.SERVER
                throw WeiboApiException(
                    httpStatus = 200,
                    message = kind.generalUserMessage,
                    failureKind = kind,
                    responseShape = OnlineResponseShape.JSON_OBJECT
                )
            }
        }
        return root
    }

    // ---- transport ----

    private suspend fun executeGet(url: String): String =
        awaitBody(Request.Builder().url(url).get().build())

    private suspend fun executePost(
        url: String,
        body: RequestBody,
        headers: Map<String, String> = emptyMap()
    ): String {
        val builder = Request.Builder().url(url).post(body)
        headers.forEach { (name, value) -> builder.header(name, value) }
        return awaitBody(builder.build())
    }

    /**
     * Reads the `.weibo.cn` XSRF token for mobile write requests. A missing,
     * expired or failing provider fails closed before any request is sent.
     */
    private suspend fun requireMobileXsrfToken(): String {
        val provider = xsrfProvider
        val token = if (provider == null) {
            null
        } else {
            try {
                provider()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        if (token.isNullOrBlank()) throw missingXsrfException()
        return token
    }

    private fun missingXsrfException(): WeiboApiException = WeiboApiException(
        httpStatus = -1,
        message = OnlineFailureKind.NEED_LOGIN.authUserMessage,
        failureKind = OnlineFailureKind.NEED_LOGIN,
        responseShape = OnlineResponseShape.NO_RESPONSE
    )

    /**
     * Desktop writes need a `.weibo.com` XSRF token. If the injected provider
     * reports none (fresh mobile login, cleared bucket), fetch `weibo.com/`
     * once so the interceptor absorbs its `Set-Cookie` headers.
     */
    private suspend fun prewarmWebXsrfIfMissing() {
        val provider = webXsrfProvider ?: return
        val current = try {
            provider()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (!current.isNullOrBlank()) return
        awaitDiscarding(Request.Builder().url("$webBaseUrl/").get().build())
    }

    /** Best-effort warm-up: HTTP failures/shapes are ignored, only cancellation propagates. */
    private suspend fun awaitDiscarding(request: Request) {
        suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.close()
                    if (cont.isActive) cont.resume(Unit)
                }
            })
        }
    }

    private suspend fun awaitBody(request: Request): String = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isActive) return
                val kind = OnlineFailureKind.fromThrowable(e)
                cont.resumeWithException(
                    WeiboApiException(
                        httpStatus = -1,
                        message = kind.generalUserMessage,
                        cause = e,
                        failureKind = kind,
                        responseShape = OnlineResponseShape.NO_RESPONSE
                    )
                )
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    val rawBody = try {
                        resp.body?.string().orEmpty()
                    } catch (e: IOException) {
                        if (cont.isActive) {
                            val kind = OnlineFailureKind.fromThrowable(e)
                            cont.resumeWithException(
                                WeiboApiException(
                                    httpStatus = -1,
                                    message = kind.generalUserMessage,
                                    cause = e,
                                    failureKind = kind,
                                    responseShape = OnlineResponseShape.NO_RESPONSE
                                )
                            )
                        }
                        return
                    }
                    val shape = OnlineFailureKind.detectResponseShape(
                        resp.code,
                        resp.header("Content-Type"),
                        rawBody
                    )
                    if (!resp.isSuccessful || shape == OnlineResponseShape.HTML) {
                        // Only error responses need the `ok` code; successful bodies are
                        // parsed once by the caller instead of being decoded twice here.
                        val bodyOk = if (!resp.isSuccessful && shape == OnlineResponseShape.JSON_OBJECT) {
                            runCatching {
                                val root = json.parseToJsonElement(rawBody) as? JsonObject
                                root?.get("ok")?.let { primitiveInt(it) }
                            }.getOrNull()
                        } else {
                            null
                        }
                        val kind = OnlineFailureKind.fromHttp(resp.code, shape, bodyOk)
                        // Keep the historical "HTTP <code>" prefix on non-2xx responses so
                        // existing message-based UI/tests (e.g. ExtraViewModelsTest) keep
                        // working; the body is never copied into the message.
                        val message = if (!resp.isSuccessful) {
                            "HTTP ${resp.code}：${kind.generalUserMessage}"
                        } else {
                            kind.generalUserMessage
                        }
                        if (cont.isActive) {
                            cont.resumeWithException(
                                WeiboApiException(
                                    httpStatus = resp.code,
                                    weiboOk = bodyOk,
                                    message = message,
                                    failureKind = kind,
                                    responseShape = shape
                                )
                            )
                        }
                        return
                    }
                    if (cont.isActive) {
                        cont.resume(rawBody)
                    }
                }
            }
        })
    }

    // ---- low-level JSON helpers ----

    private fun JsonObject.objValue(vararg keys: String): JsonObject? {
        for (key in keys) {
            val value = this[key] as? JsonObject
            if (value != null) return value
        }
        return null
    }

    private fun JsonObject.stringValue(vararg keys: String): String {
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

    private fun JsonObject.intValue(vararg keys: String): Int {
        for (key in keys) {
            val value = this[key] ?: continue
            primitiveInt(value)?.let { return it }
        }
        return 0
    }

    private fun JsonObject.boolValue(vararg keys: String): Boolean {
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

    private fun JsonObject.hasAnyKey(vararg keys: String): Boolean = keys.any { containsKey(it) }

    private fun primitiveInt(value: JsonElement): Int? {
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

    private fun nestedUrl(value: JsonElement?): String = when (value) {
        is JsonPrimitive -> value.contentOrNull.orEmpty()
        is JsonObject -> value.stringValue("url", "large_url", "original_url")
        else -> ""
    }

    private fun arrayFrom(element: JsonElement?, vararg keys: String): JsonArray? {
        val item = element as? JsonObject ?: return null
        for (key in keys) {
            val value = item[key] as? JsonArray
            if (value != null) return value
        }
        return null
    }

    private fun locateArray(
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

    private fun collectMblogs(element: JsonElement?, output: MutableList<JsonObject>) {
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

    private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())

    companion object {
        /** "我的超话" mobile container id. */
        const val FOLLOW_SUPER_CONTAINER_ID = "100803_-_followsuper"
        /** Mobile H5 favorites container id (`GET m.weibo.cn/api/container/getIndex?containerid=230259`). */
        const val FAVORITES_CONTAINER_ID = "230259"
        /** Mobile H5 visitors container id (`GET m.weibo.cn/api/container/getIndex?containerid=231051_-_visitors`). */
        const val VISITORS_CONTAINER_ID = "231051_-_visitors"
        const val VISITOR_VIP_NOTICE = "谁看过我需微博 SVIP / 会员权限，当前账号暂无法获取在线访客记录。"
        const val VISITOR_EMPTY_NOTICE = "暂无在线访客记录（微博通常仅对 SVIP 账号开放完整访客列表）。"
        const val VISITOR_UNAVAILABLE_NOTICE = "暂无法获取在线访客记录，微博可能限制了该接口访问（部分功能需 SVIP）。"
        private val VISITOR_VIP_KEYWORDS = listOf("svip", "vip", "会员", "权限", "开通")
        const val SUPER_TOPIC_CHECKIN_API = "http://i.huati.weibo.com/aj/super/checkin"
        const val FAVORITES_REFERER = "https://weibo.com/fav"
        const val WEB_ORIGIN = "https://weibo.com"
        const val MOBILE_ORIGIN = "https://m.weibo.cn"
        const val DEFAULT_WEBIM_BASE_URL = "https://api.weibo.com"
        const val WEBIM_CHAT_REFERER = "https://api.weibo.com/chat/"
        const val WEBIM_SOURCE = "209678993"
        const val MOBILE_XSRF_HOST = "m.weibo.cn"
        const val WEB_XSRF_HOST = "weibo.com"
        private const val JSON_ACCEPT_HEADER = "application/json, text/plain, */*"
        private val FAVORITES_ARRAY_KEYS = listOf(
            "favorites", "list", "data", "statuses", "status", "items",
            "favs", "fav_list", "favorite_list", "records", "result", "list_data"
        )
        private val ALBUM_PID_REGEX = Regex("^[A-Za-z0-9_-]{8,}$")
        private const val DEFAULT_COMMENT_PAGE_COUNT = "20"
        private const val DEFAULT_FAVORITES_PAGE_COUNT = 20
        private const val DEFAULT_FOLLOW_PAGE_COUNT = 20
        private const val DEFAULT_GROUP_CHAT_COUNT = "20"
        private val GROUP_CHAT_TYPE_VALUES = setOf("group", "groupchat", "group_chat", "fansgroup", "fans_group")
        private val GROUP_PREVIEW_PREFIXES = listOf("粉丝群：", "粉丝群:", "铁粉群：", "铁粉群:", "群聊：", "群聊:")
        private val GROUP_ID_REGEX = Regex("^\\d{13,20}$")
        private val GROUP_QUERY_GID_REGEX = Regex("[?&](?:gid|group_id)=(\\d+)")
        private val STATUS_URL_POST_ID_REGEX = Regex("/(?:status|detail)/([A-Za-z0-9]+)")
        private val STATUS_QUERY_POST_ID_REGEX = Regex("[?&](?:mid|id|mblogid)=([A-Za-z0-9]+)")
        private val AJ_SUCCESS_CODES = setOf("100000", "0", "200")
        private val FLEXIBLE_COUNT_REGEX = Regex("^(-?\\d+(?:\\.\\d+)?)\\s*([万亿wWkK]?)$")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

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
