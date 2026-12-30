package dev.rippo.app.data.api

import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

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

    private val httpExecutor: WeiboHttpExecutor = WeiboHttpExecutor(
        httpClient = httpClient,
        json = json,
        webBaseUrl = webBaseUrl,
        xsrfProvider = xsrfProvider,
        webXsrfProvider = webXsrfProvider
    )

    private val statusApi: WeiboStatusApi = WeiboStatusApi(
        http = httpExecutor,
        parser = parser,
        mobileBaseUrl = mobileBaseUrl,
        webBaseUrl = webBaseUrl
    )

    private val socialApi: WeiboSocialApi = WeiboSocialApi(
        http = httpExecutor,
        parser = parser,
        mobileBaseUrl = mobileBaseUrl,
        webBaseUrl = webBaseUrl
    )

    private val userApi: WeiboUserApi = WeiboUserApi(
        http = httpExecutor,
        mobileBaseUrl = mobileBaseUrl,
        webBaseUrl = webBaseUrl
    )

    private val visitorApi: WeiboVisitorApi = WeiboVisitorApi(
        http = httpExecutor,
        mobileBaseUrl = mobileBaseUrl,
        webBaseUrl = webBaseUrl
    )

    private val messageApi: WeiboMessageApi = WeiboMessageApi(
        http = httpExecutor,
        mobileBaseUrl = mobileBaseUrl,
        webBaseUrl = webBaseUrl,
        apiBaseUrl = apiBaseUrl
    )

    private val discoverApi: WeiboDiscoverApi = WeiboDiscoverApi(
        http = httpExecutor,
        parser = parser,
        mobileBaseUrl = mobileBaseUrl,
        webBaseUrl = webBaseUrl
    )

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
    ): CommentsPage =
        socialApi.fetchCommentsPage(postId, sort, maxId, mid, midType)

    suspend fun fetchComments(
        postId: String,
        sort: CommentSort = CommentSort.HOT,
        maxId: String? = null,
        mid: String? = null
    ): List<RippoComment> =
        socialApi.fetchComments(postId, sort, maxId, mid)

    /** Replies ("楼中楼") below one comment via `GET m.weibo.cn/comments/hotFlowChild`. */
    suspend fun fetchCommentReplies(
        commentId: String,
        maxId: String? = null
    ): List<RippoComment> =
        socialApi.fetchCommentReplies(commentId, maxId)

    /** New post via `POST m.weibo.cn/api/statuses/update`; returns the created id. */
    suspend fun postStatus(text: String, picIds: List<String> = emptyList()): String = statusApi.postStatus(text, picIds)

    /** Uploads one image through `POST m.weibo.cn/api/statuses/uploadPic`; returns the pic id. */
    suspend fun uploadPic(
        imageBytes: ByteArray,
        fileName: String = "upload.jpg",
        mimeType: String = "image/jpeg"
    ): String =
        statusApi.uploadPic(imageBytes, fileName, mimeType)

    /** Repost via `POST m.weibo.cn/api/statuses/repost`. */
    suspend fun repostStatus(
        postId: String,
        text: String = "",
        commentAlso: Boolean = false
    ): String =
        statusApi.repostStatus(postId, text, commentAlso)

    /** Top-level comment via `POST m.weibo.cn/api/comments/create`. */
    suspend fun postComment(
        postId: String,
        text: String,
        repostAlso: Boolean = false
    ): String =
        socialApi.postComment(postId, text, repostAlso)

    /**
     * Reply to an existing comment via `POST m.weibo.cn/api/comments/reply`.
     * Sends `cid=<commentId>`, `id=<postId>`, `mid=<postId>`, `content` and `st`.
     * When the parent [postId] is unknown the `id`/`mid` pair is omitted.
     */
    suspend fun replyComment(
        commentId: String,
        text: String,
        postId: String = ""
    ): String =
        socialApi.replyComment(commentId, text, postId)

    /** Like/unlike via `POST m.weibo.cn/api/attitudes/{create,destroy}`. */
    suspend fun setLike(postId: String, like: Boolean) = socialApi.setLike(postId, like)

    /**
     * Like/unlike a comment. Tries desktop `POST weibo.com/ajax/statuses/{setLike,cancelLike}`
     * with `object_type=comment`, `Referer: https://weibo.com/`, `Origin: https://weibo.com`,
     * and `X-XSRF-TOKEN`; falls back to mobile `POST m.weibo.cn/api/attitudes/{create,destroy}`
     * with `id=<commentId>&attitude=heart&type=comment&st=<st>`.
     */
    suspend fun setCommentLike(commentId: String, liked: Boolean): Boolean = socialApi.setCommentLike(commentId, liked)

    /**
     * Fetches a single post by numeric `id`/`mid` or alphanumeric `mblogid`.
     * Tries mobile `GET m.weibo.cn/statuses/show?id=` then falls back to desktop
     * `GET weibo.com/ajax/statuses/show?id=`.
     */
    suspend fun fetchPostById(postId: String): RippoPost = statusApi.fetchPostById(postId)

    /**
     * Favorite/unfavorite via `POST weibo.com/ajax/statuses/{createFavorites,destoryFavorites}`.
     * The `destoryFavorites` spelling is the official endpoint name. The body is
     * JSON (`{"id":"<postId>"}`) with an explicit `Referer: https://weibo.com/fav`
     * and `Origin: https://weibo.com`; when the `.weibo.com` XSRF token is still
     * missing (e.g. right after a mobile login) a `GET https://weibo.com/` warm-up
     * absorbs `Set-Cookie` before the write is attempted.
     */
    suspend fun setFavorite(postId: String, favorite: Boolean) = socialApi.setFavorite(postId, favorite)

    /** Long-text expansion via `GET m.weibo.cn/statuses/extend?id=`; returns plain text. */
    suspend fun fetchLongText(postId: String): String = statusApi.fetchLongText(postId)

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
    suspend fun fetchEditHistory(postId: String): List<PostEditVersion> = statusApi.fetchEditHistory(postId)

    suspend fun fetchHotSearch(): List<HotSearchItem> = discoverApi.fetchHotSearch()

    suspend fun searchPosts(query: String, page: Int = 1): List<RippoPost> = discoverApi.searchPosts(query, page)

    /**
     * "My super topics" list via `GET m.weibo.cn/api/container/getIndex`
     * with `containerid=100803_-_followsuper`.
     */
    suspend fun fetchMySuperTopics(): List<SuperTopicSummary> = discoverApi.fetchMySuperTopics()

    /**
     * Super-topic post feed via `GET m.weibo.cn/api/container/getIndex?containerid=<containerId>`
     * (optionally `since_id=<sinceId>`); cards' `mblog` objects (or raw statuses) are mapped as posts.
     */
    suspend fun fetchSuperTopicFeed(containerId: String, sinceId: String? = null): List<RippoPost> = discoverApi.fetchSuperTopicFeed(containerId, sinceId)

    /**
     * Super-topic check-in via the official desktop AJ bridge:
     * `GET weibo.com/p/aj/general/button?ajwvr=6&api=http://i.huati.weibo.com/aj/super/checkin&id=<containerId>&status=0&texta=签到&textb=已签到`.
     */
    suspend fun checkInSuperTopic(containerId: String) = discoverApi.checkInSuperTopic(containerId)

    /**
     * Notifications through the real mobile message endpoints:
     * mentions -> `/message/mentionsAt`, comments -> `/message/cmt`,
     * likes -> `/message/attitude`, conversations -> `/message/msglist`.
     */
    suspend fun fetchNotifications(tab: String, page: Int = 1): List<NotificationItem> = messageApi.fetchNotifications(tab, page)

    /**
     * Direct-message conversation list via `GET m.weibo.cn/message/msglist?page=`
     * (the real `data[]` array of conversations).
     */
    suspend fun fetchChatList(page: Int = 1): List<ChatConversationSummary> = messageApi.fetchChatList(page)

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
    ): List<ChatMessage> =
        messageApi.fetchChatMessages(uid, maxId, isGroup, myUid)

    /**
     * Group chat messages via `GET api.weibo.com/webim/groupchat/query_messages.json`
     * with `Referer: https://api.weibo.com/chat/`.
     */
    suspend fun fetchGroupChatMessages(
        gid: String,
        maxId: String? = null,
        myUid: String? = null
    ): List<ChatMessage> =
        messageApi.fetchGroupChatMessages(gid, maxId, myUid)

    /**
     * Send a direct message via `POST m.weibo.cn/api/chat/send`, or a group chat
     * message via [sendGroupChatMessage] when [isGroup] is true.
     */
    suspend fun sendChatMessage(uid: String, text: String, isGroup: Boolean = false): String = messageApi.sendChatMessage(uid, text, isGroup)

    /**
     * Send a group chat message via `POST api.weibo.com/webim/groupchat/send_message.json`
     * with `Referer: https://api.weibo.com/chat/`.
     */
    suspend fun sendGroupChatMessage(gid: String, text: String): String = messageApi.sendGroupChatMessage(gid, text)

    /**
     * Public profile statistics via `GET m.weibo.cn/api/container/getIndex`
     * with `type=uid&value=<uid>&containerid=100505<uid>` (`data.userInfo`).
     */
    suspend fun fetchUserProfile(uid: String): WeiboUserProfile = userApi.fetchUserProfile(uid)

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
    suspend fun setFollowUser(uid: String, follow: Boolean): Boolean = userApi.setFollowUser(uid, follow)

    /**
     * Queries online profile visitors defensively across desktop and mobile endpoints.
     * Never fabricates visitor rows: when Weibo returns empty or gates access for non-SVIP
     * accounts, returns an honest [VisitorFetchResult.notice] and [VisitorFetchResult.requiresVip].
     */
    suspend fun fetchProfileVisitors(uid: String): VisitorFetchResult = visitorApi.fetchProfileVisitors(uid)

    /**
     * Fetch a user's liked posts via desktop endpoint `GET weibo.com/ajax/statuses/likelist`,
     * falling back to mobile `GET m.weibo.cn/api/container/getIndex?containerid=231093_-_selflike_-_<uid>`
     * when the desktop endpoint fails or returns empty on page 1.
     */
    suspend fun fetchLikedPosts(uid: String, page: Int = 1): List<RippoPost> = statusApi.fetchLikedPosts(uid, page)

    /**
     * Fetches a user's album media wall via desktop
     * `GET weibo.com/ajax/profile/getImageWall?uid=<uid>&sinceid=0&has_album=true`.
     * Falls back to extracting deduplicated media from [fetchUserPosts] when the desktop
     * endpoint fails or returns empty on page 1.
     */
    suspend fun fetchUserAlbumMedia(uid: String, page: Int = 1): List<RippoMedia> = statusApi.fetchUserAlbumMedia(uid, page)

    /**
     * Best-effort fetch of Weibo's emoticon dictionary via `GET weibo.com/ajax/statuses/config`.
     */
    suspend fun fetchEmoticonConfig(): Int = discoverApi.fetchEmoticonConfig()

    /**
     * One user's post feed via `GET m.weibo.cn/api/container/getIndex`
     * with `type=uid&value=<uid>&containerid=107603<uid>`; [sinceId] adds `since_id`.
     */
    suspend fun fetchUserPosts(uid: String, sinceId: String? = null): List<RippoPost> = statusApi.fetchUserPosts(uid, sinceId)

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
    ): FollowListPage =
        userApi.fetchFollowList(uid, isFollowers, page, cursor, preferDesktop)

    /**
     * User search via `GET m.weibo.cn/api/container/getIndex`
     * (`containerid=100103type=3&q=<query>`, `page_type=searchall`), collecting every
     * `user` object from the returned cards recursively (deduplicated by id, in order).
     */
    suspend fun searchUsers(query: String): List<RippoUser> = userApi.searchUsers(query)

    /**
     * Resolves an exact (case-insensitive) screen name to its uid through [searchUsers].
     * Leading whitespace and `@` prefixes are stripped; when no candidate matches exactly
     * (or the query is blank) this returns null and never guesses a partial match.
     */
    suspend fun resolveUserUidByScreenName(screenName: String): String? = userApi.resolveUserUidByScreenName(screenName)

    /**
     * Favorites page via desktop `GET weibo.com/ajax/favorites/all_fav?page=<page>&with_total=true`
     * (with explicit `Referer: https://weibo.com/` and `X-Requested-With: XMLHttpRequest`).
     * Falls back gracefully to mobile `GET m.weibo.cn/api/favorites?page=<page>` when the desktop
     * endpoint fails or returns empty on page 1.
     */
    suspend fun fetchFavoritesPage(
        page: Int,
        count: Int = DEFAULT_FAVORITES_PAGE_COUNT
    ): FavoritesPage =
        socialApi.fetchFavoritesPage(page, count)

    /**
     * Favorites list via the desktop endpoint `GET weibo.com/ajax/favorites/all_fav`
     * (with mobile fallback). Kept for backward compatibility.
     */
    suspend fun fetchFavorites(page: Int = 1): List<RippoPost> = socialApi.fetchFavorites(page)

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
        const val SUPER_TOPIC_CHECKIN_API = "http://i.huati.weibo.com/aj/super/checkin"
        const val FAVORITES_REFERER = "https://weibo.com/fav"
        const val WEB_ORIGIN = "https://weibo.com"
        const val MOBILE_ORIGIN = "https://m.weibo.cn"
        const val DEFAULT_WEBIM_BASE_URL = "https://api.weibo.com"
        const val WEBIM_CHAT_REFERER = "https://api.weibo.com/chat/"
        const val WEBIM_SOURCE = "209678993"
        const val MOBILE_XSRF_HOST = "m.weibo.cn"
        const val WEB_XSRF_HOST = "weibo.com"
    }
}
