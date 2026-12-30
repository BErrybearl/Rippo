package dev.rippo.app.ui.profile

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.rippo.app.core.designsystem.ImageSourceBoundsRegistry
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoNavRow
import dev.rippo.app.core.designsystem.RippoSectionDivider
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.designsystem.rippoNestedSurfaceColor
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoResolvedTheme
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.viewmodel.isPlaceholderAccountUid

/** 本地「稍后再看」条目 */
data class ReadLaterItem(
    val postId: String,
    val authorName: String,
    val excerpt: String,
    val savedAtText: String
)

/** 本地「浏览历史」条目 */
data class BrowseHistoryItem(
    val postId: String,
    val authorName: String,
    val excerpt: String,
    val viewedAtText: String
)

/** 已保存的多账号摘要 */
data class AccountSummary(
    val uid: String,
    val screenName: String,
    val isActive: Boolean,
    /** V5 Wave 6B：真实头像地址；旧调用方不传时保持空串，由 RippoAvatar 昵称首字兜底。 */
    val avatarUrl: String = "",
)

/** 我的页面子视图切换（默认主页总览，可切入本地稍后再看或浏览历史） */
enum class ProfileSubView {
    OVERVIEW,
    READ_LATER,
    BROWSE_HISTORY
}

/** V6.3 参考 Hobo「我」主页的横向药丸子标签。 */
enum class ProfileHubTab(val label: String) {
    ABOUT("关于"),
    POSTS("微博"),
    ALBUM("相册"),
    FAVORITES("收藏"),
    LIKES("赞过"),
}

/** 我的页面不可变状态 */
data class ProfileUiState(
    val currentUser: RippoUser,
    val bio: String = "",
    val followingCount: Int = 0,
    val followersCount: Int = 0,
    val favoritesCount: Int = 0,
    val draftsCount: Int = 0,
    val readLaterItems: List<ReadLaterItem> = emptyList(),
    val browseHistoryItems: List<BrowseHistoryItem> = emptyList(),
    val accounts: List<AccountSummary> = emptyList(),
    /**
     * 微博数：现有 ProfileSnapshot / 账号数据源没有该字段，默认 null。
     * 界面显示「—」占位，绝不伪造数字；数据源补齐后由调用方传入。
     */
    val weiboCount: Int? = null,
    /** V6.3：可选性别标识（"m" / "f"），空或未知时不渲染。 */
    val gender: String? = null,
    /** V6.3：可选 IP 属地 / 地区文本。 */
    val location: String = "",
    /** V6.3：本人微博列表（供「微博」与「相册」回退渲染）。 */
    val myPosts: List<RippoPost> = emptyList(),
    val isMyPostsLoading: Boolean = false,
    val myPostsError: String? = null,
    val myPostsLoaded: Boolean = false,
    /** V6.4：独立相册媒体墙（空时自动回退 extractAlbumMedia(myPosts)）。 */
    val albumMedia: List<RippoMedia> = emptyList(),
    val isAlbumLoading: Boolean = false,
    val albumError: String? = null,
    val albumLoaded: Boolean = false,
    /** V6.3：收藏列表（供「收藏」子标签内嵌渲染）。 */
    val favoritePosts: List<RippoPost> = emptyList(),
    /** V6.4：在线收藏接口返回的真实总数（null 表示未知，不伪造 0）。 */
    val favoritesTotalCount: Int? = null,
    val isFavoritesLoading: Boolean = false,
    val favoritesError: String? = null,
    val favoritesLoaded: Boolean = false,
    /** V6.3：赞过列表（供「赞过」子标签内嵌渲染）。 */
    val likedPosts: List<RippoPost> = emptyList(),
    val isLikesLoading: Boolean = false,
    val likesError: String? = null,
    val likesLoaded: Boolean = false,
)

/** 我的页面交互回调 */
data class ProfileCallbacks(
    val onOpenFollowing: () -> Unit = {},
    val onOpenFollowers: () -> Unit = {},
    val onOpenFavorites: () -> Unit = {},
    val onOpenDrafts: () -> Unit = {},
    @Deprecated("设置入口已统一收归侧边栏，本页不再渲染设置按钮或设置行")
    val onOpenSettings: () -> Unit = {},
    val onOpenPost: (String) -> Unit = {},
    val onRemoveReadLater: (String) -> Unit = {},
    val onClearHistory: () -> Unit = {},
    @Deprecated("账号切换与管理已统一收归侧边栏，本页不再渲染账号管理入口")
    val onSwitchAccount: (String) -> Unit = {},
    @Deprecated("账号添加已统一收归侧边栏")
    val onAddAccount: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    /** 非空时「稍后再看」入口走独立页（W5C-1）；为 null 时退回页内子视图（兼容旧调用）。 */
    val onOpenReadLater: (() -> Unit)? = null,
    /** 非空时「浏览历史」入口走独立页（W5C-1）；为 null 时退回页内子视图（兼容旧调用）。 */
    val onOpenHistory: (() -> Unit)? = null,
    /** V6.6：「访客记录」入口（默认空实现以便调用方渐进接线）。 */
    val onOpenVisitors: () -> Unit = {},
    /** V6.3：切到「微博/相册」「收藏」「赞过」子标签时按需拉取数据。 */
    val onLoadMyPosts: () -> Unit = {},
    val onLoadFavorites: () -> Unit = {},
    val onLoadLikes: () -> Unit = {},
    /** V6.4：独立加载/重试回调（为 null 时回退到既有 onLoad*，保持调用兼容）。 */
    val onLoadAlbum: (() -> Unit)? = null,
    val onRetryMyPosts: (() -> Unit)? = null,
    val onRetryAlbum: (() -> Unit)? = null,
    val onRetryFavorites: (() -> Unit)? = null,
    val onRetryLikes: (() -> Unit)? = null,
    val onOpenLikes: () -> Unit = {},
    val onCopyProfileLink: (String) -> Unit = {},
    val onOpenDrawer: (() -> Unit)? = null,
)

/** 主题模式中文名（保留供既有调用方与单测复用）。 */
fun profileThemeModeLabel(mode: UiThemeMode): String = when (mode) {
    UiThemeMode.SYSTEM -> "跟随系统"
    UiThemeMode.LIGHT -> "浅色"
    UiThemeMode.DARK -> "深色"
    UiThemeMode.AMOLED_BLACK -> "纯黑"
}

/**
 * 一键切主题的下一档（保留供既有调用方与单测复用）。
 */
fun nextProfileThemeMode(mode: UiThemeMode, resolvedTheme: RippoResolvedTheme): UiThemeMode = when (mode) {
    UiThemeMode.LIGHT -> UiThemeMode.DARK
    UiThemeMode.DARK -> UiThemeMode.AMOLED_BLACK
    UiThemeMode.AMOLED_BLACK -> UiThemeMode.LIGHT
    UiThemeMode.SYSTEM -> when (resolvedTheme) {
        RippoResolvedTheme.LIGHT -> UiThemeMode.DARK
        RippoResolvedTheme.DARK -> UiThemeMode.AMOLED_BLACK
        RippoResolvedTheme.AMOLED -> UiThemeMode.LIGHT
    }
}

/**
 * 简介展示清洗：折叠换行/连续空白为一行，并过滤数据层遗留的工程文案。
 * 找不到可读简介时返回 null，界面直接不画简介行。
 */
fun profileDisplayBio(raw: String): String? {
    if (raw.isBlank()) return null
    val collapsed = raw.replace(Regex("\\s+"), " ").trim()
    if (collapsed.isEmpty()) return null
    if (collapsed.contains("本地加密会话已就绪") ||
        collapsed.contains("所有凭据与本地记录仅加密保存")
    ) {
        return null
    }
    return collapsed
}

/** 昵称展示清洗：去掉占位昵称里的括号工程提示。 */
fun profileDisplayName(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.startsWith("未登录（")) return "未登录"
    if (trimmed.startsWith("已登录 (")) return "已登录"
    return if (trimmed.isEmpty()) "微博用户" else trimmed
}

/** 统计条数字文案：null → 「—」占位（不伪造），>=1 万显示「N.N万」。 */
fun profileStatCountText(count: Int?): String {
    if (count == null) return "—"
    if (count <= 0) return "0"
    return when {
        count >= 10_000 -> {
            val whole = count / 10_000
            val decimal = (count % 10_000) / 1_000
            if (decimal == 0) "${whole}万" else "$whole.${decimal}万"
        }
        else -> count.toString()
    }
}

/** 是否为未登录占位态。 */
fun isProfileLoggedOut(state: ProfileUiState): Boolean {
    val uid = state.currentUser.id
    if (isPlaceholderAccountUid(uid)) return true
    val name = state.currentUser.screenName.trim()
    return name.startsWith("未登录") && state.accounts.isEmpty()
}

/** 从本人微博列表提取「相册」媒体集合（按 id/url 去重并保持发布顺序）。 */
fun extractAlbumMedia(posts: List<RippoPost>): List<RippoMedia> {
    val seen = mutableSetOf<String>()
    val result = mutableListOf<RippoMedia>()
    posts.forEach { post ->
        post.media.forEach { media ->
            val key = media.id.ifBlank { media.originalUrl.ifBlank { media.thumbnailUrl } }
            if (key.isNotBlank() && seen.add(key)) {
                result += media
            }
        }
    }
    return result
}

private fun profileLinkUrl(uid: String): String = "https://weibo.com/u/${uid.trim()}"

/**
 * V6.3「我」个人主页中心（参考 Hobo 布局，V4 中性 Light/Dark/AMOLED token，零 M3 紫色）。
 *
 * - 顶部横幅 + 左上角侧栏菜单按钮（唯一「设置」入口位于侧边栏）+ 右上角搜索/复制链接菜单
 * - 重叠圆形头像 + 昵称/性别/简介/属地 + 可点击统计行（关注 / 粉丝 / 微博）
 * - 横向药丸子标签：`关于` | `微博(N)` | `相册` | `收藏` | `赞过`
 * - **本页不渲染任何设置按钮或设置分组**，设置统一收归 `MainDrawerContent`。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: ProfileUiState,
    callbacks: ProfileCallbacks = ProfileCallbacks(),
    modifier: Modifier = Modifier,
    themeMode: UiThemeMode = UiThemeMode.SYSTEM,
    onThemeModeChange: (UiThemeMode) -> Unit = {},
    onFollowingClick: () -> Unit = callbacks.onOpenFollowing,
    onFollowersClick: () -> Unit = callbacks.onOpenFollowers,
    onOpenDrawer: (() -> Unit)? = null,
    onSearchClick: (() -> Unit)? = null,
    onMediaClick: ((List<RippoMedia>, Int) -> Unit)? = null,
    onOpenPostModel: ((RippoPost) -> Unit)? = null,
    onCommentClick: ((RippoPost) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
    onLoginClick: () -> Unit = callbacks.onAddAccount,
    isRefreshing: Boolean = false,
    scrollToTopTrigger: Int = 0,
    applyStatusBarInsets: Boolean = false,
) {
    // Keep unused theme params accepted for source compatibility with existing callers.
    @Suppress("UNUSED_EXPRESSION")
    themeMode
    @Suppress("UNUSED_EXPRESSION")
    onThemeModeChange

    var subView by rememberSaveable { mutableStateOf(ProfileSubView.OVERVIEW) }
    var selectedTab by rememberSaveable { mutableStateOf(ProfileHubTab.ABOUT) }
    val overviewListState = rememberLazyListState()
    val tokens = LocalRippoThemeTokens.current
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val drawerAction = onOpenDrawer ?: callbacks.onOpenDrawer
    val loggedOut = isProfileLoggedOut(state)

    var lastHandledScrollToTopTrigger by rememberSaveable { mutableIntStateOf(scrollToTopTrigger) }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > lastHandledScrollToTopTrigger) {
            lastHandledScrollToTopTrigger = scrollToTopTrigger
            if (subView == ProfileSubView.OVERVIEW) {
                overviewListState.animateScrollToItem(0)
            }
        }
    }

    val retryMyPostsAction: () -> Unit = callbacks.onRetryMyPosts ?: callbacks.onLoadMyPosts
    val retryAlbumAction: () -> Unit =
        callbacks.onRetryAlbum ?: callbacks.onLoadAlbum ?: callbacks.onLoadMyPosts
    val retryFavoritesAction: () -> Unit = callbacks.onRetryFavorites ?: callbacks.onLoadFavorites
    val retryLikesAction: () -> Unit = callbacks.onRetryLikes ?: callbacks.onLoadLikes

    fun maybeLoadTab(tab: ProfileHubTab) {
        if (loggedOut) return
        when (tab) {
            ProfileHubTab.POSTS -> {
                if (state.myPosts.isEmpty() && !state.isMyPostsLoading && state.myPostsError == null) {
                    callbacks.onLoadMyPosts()
                }
            }
            ProfileHubTab.ALBUM -> {
                val loadAlbum = callbacks.onLoadAlbum
                if (loadAlbum != null) {
                    if (state.albumMedia.isEmpty() && !state.isAlbumLoading && state.albumError == null) {
                        loadAlbum()
                    }
                } else if (state.myPosts.isEmpty() && !state.isMyPostsLoading && state.myPostsError == null) {
                    callbacks.onLoadMyPosts()
                }
            }
            ProfileHubTab.FAVORITES -> {
                if (state.favoritePosts.isEmpty() && !state.isFavoritesLoading && state.favoritesError == null) {
                    callbacks.onLoadFavorites()
                }
            }
            ProfileHubTab.LIKES -> {
                if (state.likedPosts.isEmpty() && !state.isLikesLoading && state.likesError == null) {
                    callbacks.onLoadLikes()
                }
            }
            ProfileHubTab.ABOUT -> Unit
        }
    }

    var lastAutoLoadKey by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(selectedTab, loggedOut) {
        val key = "${selectedTab.name}:$loggedOut"
        if (lastAutoLoadKey != key) {
            lastAutoLoadKey = key
            maybeLoadTab(selectedTab)
        }
    }

    fun selectHubTab(tab: ProfileHubTab) {
        selectedTab = tab
        val key = "${tab.name}:$loggedOut"
        if (lastAutoLoadKey != key) {
            lastAutoLoadKey = key
            maybeLoadTab(tab)
        }
    }

    fun copyProfileLink() {
        val uid = state.currentUser.id.trim()
        if (uid.isBlank() || isPlaceholderAccountUid(uid)) return
        val url = profileLinkUrl(uid)
        clipboardManager.setText(AnnotatedString(url))
        callbacks.onCopyProfileLink(url)
        runCatching {
            Toast.makeText(context, "已复制主页链接", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .then(if (applyStatusBarInsets) Modifier.statusBarsPadding() else Modifier)
            .testTag("profile_root"),
    ) {
        when (subView) {
            ProfileSubView.OVERVIEW -> {
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = callbacks.onRefresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("profile_pull_to_refresh"),
                ) {
                    if (loggedOut) {
                        ProfileLoggedOutContent(
                            state = state,
                            onOpenDrawer = drawerAction,
                            onSearchClick = onSearchClick,
                            onLoginClick = onLoginClick,
                            onOpenReadLater = callbacks.onOpenReadLater
                                ?: { subView = ProfileSubView.READ_LATER },
                            onOpenHistory = callbacks.onOpenHistory
                                ?: { subView = ProfileSubView.BROWSE_HISTORY },
                            onOpenDrafts = callbacks.onOpenDrafts,
                        )
                    } else {
                        val albumMedia = if (state.albumMedia.isNotEmpty()) {
                            state.albumMedia
                        } else {
                            extractAlbumMedia(state.myPosts)
                        }
                        val resolvedFavoritesCount: Int? = state.favoritesTotalCount?.takeIf { it >= 0 }
                            ?: state.favoritesCount.takeIf { it > 0 }
                            ?: state.favoritePosts.size.takeIf { it > 0 }
                            ?: if (state.favoritesLoaded) 0 else null
                        val displayName = profileDisplayName(state.currentUser.screenName)
                        val displayBio = profileDisplayBio(state.bio)
                            ?: state.currentUser.verifiedReason
                                .takeIf { state.currentUser.verified && it.isNotBlank() }
                                ?.let(::profileDisplayBio)

                        LazyColumn(
                            state = overviewListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("profile_overview_list"),
                            contentPadding = PaddingValues(bottom = 28.dp),
                        ) {
                            item(key = "hub_header") {
                                ProfileHubHeader(
                                    user = state.currentUser,
                                    displayName = displayName,
                                    displayBio = displayBio,
                                    gender = state.gender,
                                    location = state.location,
                                    weiboCount = state.weiboCount,
                                    followingCount = state.followingCount,
                                    followersCount = state.followersCount,
                                    onOpenDrawer = drawerAction,
                                    onSearchClick = onSearchClick,
                                    onCopyLink = ::copyProfileLink,
                                    onFollowingClick = onFollowingClick,
                                    onFollowersClick = onFollowersClick,
                                    onWeiboStatClick = { selectHubTab(ProfileHubTab.POSTS) },
                                )
                            }

                            item(key = "hub_tabs") {
                                ProfileHubTabBar(
                                    selectedTab = selectedTab,
                                    onSelectTab = ::selectHubTab,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }

                            when (selectedTab) {
                                ProfileHubTab.ABOUT -> {
                                    item(key = "about_identity") {
                                        ProfileAboutIdentityCard(
                                            user = state.currentUser,
                                            displayName = displayName,
                                            displayBio = displayBio,
                                            gender = state.gender,
                                            location = state.location,
                                            modifier = Modifier.padding(
                                                horizontal = 14.dp,
                                                vertical = 6.dp,
                                            ),
                                        )
                                    }
                                    item(key = "about_features") {
                                        ProfileAboutFeaturesCard(
                                            readLaterCount = state.readLaterItems.size,
                                            historyCount = state.browseHistoryItems.size,
                                            draftsCount = state.draftsCount,
                                            onOpenVisitors = callbacks.onOpenVisitors,
                                            onOpenReadLater = callbacks.onOpenReadLater
                                                ?: { subView = ProfileSubView.READ_LATER },
                                            onOpenHistory = callbacks.onOpenHistory
                                                ?: { subView = ProfileSubView.BROWSE_HISTORY },
                                            onOpenDrafts = callbacks.onOpenDrafts,
                                            onCopyLink = ::copyProfileLink,
                                            modifier = Modifier.padding(
                                                horizontal = 14.dp,
                                                vertical = 6.dp,
                                            ),
                                        )
                                    }
                                }

                                ProfileHubTab.POSTS -> {
                                    when {
                                        state.isMyPostsLoading && state.myPosts.isEmpty() -> {
                                            item(key = "posts_loading") {
                                                ProfileTabLoading(tag = "profile_posts_loading")
                                            }
                                        }
                                        state.myPostsError != null && state.myPosts.isEmpty() -> {
                                            item(key = "posts_error") {
                                                RippoEmptyErrorState(
                                                    kind = RippoEmptyErrorStateKind.ERROR,
                                                    title = "微博加载失败",
                                                    message = state.myPostsError,
                                                    onRetryClick = retryMyPostsAction,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                                        .testTag("profile_posts_error"),
                                                )
                                            }
                                        }
                                        state.myPosts.isEmpty() -> {
                                            item(key = "posts_empty") {
                                                RippoEmptyErrorState(
                                                    kind = RippoEmptyErrorStateKind.EMPTY,
                                                    title = "暂无微博",
                                                    message = "你还没有发布微博。",
                                                    onRetryClick = retryMyPostsAction,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                                        .testTag("profile_posts_empty"),
                                                )
                                            }
                                        }
                                        else -> {
                                            itemsIndexed(
                                                items = state.myPosts,
                                                key = { index, post -> "me_post_${post.id}_${post.mid}_$index" },
                                            ) { _, post ->
                                                Box(modifier = Modifier.padding(vertical = 4.dp)) {
                                                    PostCard(
                                                        post = post,
                                                        onPostClick = { clicked ->
                                                            onOpenPostModel?.invoke(clicked)
                                                                ?: callbacks.onOpenPost(clicked.id)
                                                        },
                                                        onCommentClick = { clicked ->
                                                            onCommentClick?.invoke(clicked)
                                                                ?: onOpenPostModel?.invoke(clicked)
                                                                ?: callbacks.onOpenPost(clicked.id)
                                                        },
                                                        onMediaClick = onMediaClick,
                                                        onLinkClick = onLinkClick,
                                                        onOpenLongTextDetail = {
                                                            onOpenPostModel?.invoke(post)
                                                                ?: callbacks.onOpenPost(post.id)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                ProfileHubTab.ALBUM -> {
                                    val albumIsLoading =
                                        (state.isAlbumLoading || state.isMyPostsLoading) && albumMedia.isEmpty()
                                    val albumErrorMsg = state.albumError ?: state.myPostsError
                                    when {
                                        albumIsLoading -> {
                                            item(key = "album_loading") {
                                                ProfileTabLoading(tag = "profile_album_loading")
                                            }
                                        }
                                        albumErrorMsg != null && albumMedia.isEmpty() -> {
                                            item(key = "album_error") {
                                                RippoEmptyErrorState(
                                                    kind = RippoEmptyErrorStateKind.ERROR,
                                                    title = "相册加载失败",
                                                    message = albumErrorMsg,
                                                    onRetryClick = retryAlbumAction,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                                        .testTag("profile_album_error"),
                                                )
                                            }
                                        }
                                        albumMedia.isEmpty() -> {
                                            item(key = "album_empty") {
                                                RippoEmptyErrorState(
                                                    kind = RippoEmptyErrorStateKind.EMPTY,
                                                    title = "相册为空",
                                                    message = "发布的图片或视频会汇总在这里。",
                                                    onRetryClick = retryAlbumAction,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                                        .testTag("profile_album_empty"),
                                                )
                                            }
                                        }
                                        else -> {
                                            val rows = albumMedia.chunked(3)
                                            itemsIndexed(
                                                items = rows,
                                                key = { rowIndex, _ -> "me_album_row_$rowIndex" },
                                            ) { rowIndex, rowItems ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 1.dp)
                                                        .testTag("profile_album_row_$rowIndex"),
                                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    rowItems.forEachIndexed { colIndex, media ->
                                                        val globalIndex = rowIndex * 3 + colIndex
                                                        ProfileAlbumTile(
                                                            media = media,
                                                            onClick = { onMediaClick?.invoke(albumMedia, globalIndex) },
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .testTag("profile_album_item_$globalIndex"),
                                                        )
                                                    }
                                                    repeat(3 - rowItems.size) {
                                                        Spacer(modifier = Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                ProfileHubTab.FAVORITES -> {
                                    when {
                                        state.isFavoritesLoading && state.favoritePosts.isEmpty() -> {
                                            item(key = "favorites_loading") {
                                                ProfileTabLoading(tag = "profile_favorites_loading")
                                            }
                                        }
                                        state.favoritesError != null && state.favoritePosts.isEmpty() -> {
                                            item(key = "favorites_error") {
                                                RippoEmptyErrorState(
                                                    kind = RippoEmptyErrorStateKind.ERROR,
                                                    title = "收藏加载失败",
                                                    message = state.favoritesError,
                                                    onRetryClick = retryFavoritesAction,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                                        .testTag("profile_favorites_error"),
                                                )
                                            }
                                        }
                                        state.favoritePosts.isEmpty() -> {
                                            item(key = "favorites_empty") {
                                                val emptyMessage = when {
                                                    resolvedFavoritesCount != null && resolvedFavoritesCount > 0 ->
                                                        "共 $resolvedFavoritesCount 条收藏，可重试加载或打开完整收藏页。"
                                                    resolvedFavoritesCount == 0 && state.favoritesLoaded ->
                                                        "暂无收藏微博，可重试或打开完整收藏页。"
                                                    else ->
                                                        "可点击重试拉取收藏，或打开完整收藏页。"
                                                }
                                                Column(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                ) {
                                                    RippoEmptyErrorState(
                                                        kind = RippoEmptyErrorStateKind.EMPTY,
                                                        title = "暂无收藏内容",
                                                        message = emptyMessage,
                                                        onRetryClick = retryFavoritesAction,
                                                        retryText = "重试",
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                                            .testTag("profile_favorites_empty"),
                                                    )
                                                    TextButton(
                                                        onClick = callbacks.onOpenFavorites,
                                                        modifier = Modifier
                                                            .padding(bottom = 8.dp)
                                                            .testTag("profile_favorites_open_all"),
                                                    ) {
                                                        Text("打开完整收藏页")
                                                    }
                                                }
                                            }
                                        }
                                        else -> {
                                            itemsIndexed(
                                                items = state.favoritePosts,
                                                key = { index, post -> "me_fav_${post.id}_${post.mid}_$index" },
                                            ) { _, post ->
                                                Box(modifier = Modifier.padding(vertical = 4.dp)) {
                                                    PostCard(
                                                        post = post,
                                                        onPostClick = { clicked ->
                                                            onOpenPostModel?.invoke(clicked)
                                                                ?: callbacks.onOpenPost(clicked.id)
                                                        },
                                                        onCommentClick = { clicked ->
                                                            onCommentClick?.invoke(clicked)
                                                                ?: onOpenPostModel?.invoke(clicked)
                                                                ?: callbacks.onOpenPost(clicked.id)
                                                        },
                                                        onMediaClick = onMediaClick,
                                                        onLinkClick = onLinkClick,
                                                        onOpenLongTextDetail = {
                                                            onOpenPostModel?.invoke(post)
                                                                ?: callbacks.onOpenPost(post.id)
                                                        },
                                                    )
                                                }
                                            }
                                            item(key = "favorites_open_all") {
                                                TextButton(
                                                    onClick = callbacks.onOpenFavorites,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 6.dp)
                                                        .testTag("profile_favorites_open_all"),
                                                ) {
                                                    Text("查看全部收藏")
                                                }
                                            }
                                        }
                                    }
                                }

                                ProfileHubTab.LIKES -> {
                                    when {
                                        state.isLikesLoading && state.likedPosts.isEmpty() -> {
                                            item(key = "likes_loading") {
                                                ProfileTabLoading(tag = "profile_likes_loading")
                                            }
                                        }
                                        state.likesError != null && state.likedPosts.isEmpty() -> {
                                            item(key = "likes_error") {
                                                RippoEmptyErrorState(
                                                    kind = RippoEmptyErrorStateKind.ERROR,
                                                    title = "赞过加载失败",
                                                    message = state.likesError,
                                                    onRetryClick = retryLikesAction,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                                        .testTag("profile_likes_error"),
                                                )
                                            }
                                        }
                                        state.likedPosts.isEmpty() -> {
                                            item(key = "likes_empty") {
                                                RippoEmptyErrorState(
                                                    kind = RippoEmptyErrorStateKind.EMPTY,
                                                    title = "暂无赞过内容",
                                                    message = "你点过赞的微博会出现在这里。",
                                                    onRetryClick = {
                                                        callbacks.onOpenLikes()
                                                        retryLikesAction()
                                                    },
                                                    retryText = "刷新",
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                                        .testTag("profile_likes_empty"),
                                                )
                                            }
                                        }
                                        else -> {
                                            itemsIndexed(
                                                items = state.likedPosts,
                                                key = { index, post -> "me_like_${post.id}_${post.mid}_$index" },
                                            ) { _, post ->
                                                Box(modifier = Modifier.padding(vertical = 4.dp)) {
                                                    PostCard(
                                                        post = post,
                                                        onPostClick = { clicked ->
                                                            onOpenPostModel?.invoke(clicked)
                                                                ?: callbacks.onOpenPost(clicked.id)
                                                        },
                                                        onCommentClick = { clicked ->
                                                            onCommentClick?.invoke(clicked)
                                                                ?: onOpenPostModel?.invoke(clicked)
                                                                ?: callbacks.onOpenPost(clicked.id)
                                                        },
                                                        onMediaClick = onMediaClick,
                                                        onLinkClick = onLinkClick,
                                                        onOpenLongTextDetail = {
                                                            onOpenPostModel?.invoke(post)
                                                                ?: callbacks.onOpenPost(post.id)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ProfileSubView.READ_LATER -> {
                RippoTopBar(
                    title = "稍后再看（${state.readLaterItems.size}）",
                    modifier = Modifier.testTag("profile_subview_top_bar"),
                    applyStatusBarInsets = false,
                    navigationIcon = {
                        IconButton(
                            onClick = { subView = ProfileSubView.OVERVIEW },
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("profile_subview_back")
                        ) {
                            Icon(
                                imageVector = RippoIcons.ArrowBack,
                                contentDescription = "返回",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("profile_read_later_list")
                ) {
                    items(state.readLaterItems, key = { it.postId }) { item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { callbacks.onOpenPost(item.postId) }
                                .testTag("read_later_item_${item.postId}")
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.authorName,
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = item.excerpt,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = { callbacks.onRemoveReadLater(item.postId) },
                                modifier = Modifier.testTag("read_later_remove_${item.postId}")
                            ) {
                                Text("移除")
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }

            ProfileSubView.BROWSE_HISTORY -> {
                RippoTopBar(
                    title = "浏览历史（${state.browseHistoryItems.size}）",
                    modifier = Modifier.testTag("profile_subview_top_bar"),
                    applyStatusBarInsets = false,
                    navigationIcon = {
                        IconButton(
                            onClick = { subView = ProfileSubView.OVERVIEW },
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("profile_subview_back")
                        ) {
                            Icon(
                                imageVector = RippoIcons.ArrowBack,
                                contentDescription = "返回",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = callbacks.onClearHistory,
                            modifier = Modifier.testTag("profile_subview_action"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("清空", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("profile_history_list")
                ) {
                    items(state.browseHistoryItems, key = { it.postId }) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { callbacks.onOpenPost(item.postId) }
                                .testTag("history_item_${item.postId}")
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = item.authorName,
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = item.viewedAtText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = item.excerpt,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileHubHeader(
    user: RippoUser,
    displayName: String,
    displayBio: String?,
    gender: String?,
    location: String,
    weiboCount: Int?,
    followingCount: Int,
    followersCount: Int,
    onOpenDrawer: (() -> Unit)?,
    onSearchClick: (() -> Unit)?,
    onCopyLink: () -> Unit,
    onFollowingClick: () -> Unit,
    onFollowersClick: () -> Unit,
    onWeiboStatClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val bannerMid = if (tokens.isDark) {
        tokens.accentSoft.copy(alpha = 0.45f)
    } else {
        tokens.accentSoft.copy(alpha = 0.78f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_hub_header"),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Soft neutral gradient banner blending seamlessly from canvas below the status bar.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                tokens.canvas,
                                bannerMid,
                                tokens.canvas,
                            )
                        )
                    )
                    .testTag("profile_banner"),
            )

            // Top utility bar over banner: drawer (left) + search / more (right). NO Settings icon.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = { onOpenDrawer?.invoke() },
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(tokens.canvas.copy(alpha = 0.45f))
                        .testTag("profile_drawer_button"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Menu,
                        contentDescription = "打开侧边栏",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onSearchClick != null) {
                        IconButton(
                            onClick = onSearchClick,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(tokens.canvas.copy(alpha = 0.45f))
                                .testTag("profile_search_button"),
                        ) {
                            Icon(
                                imageVector = RippoIcons.Search,
                                contentDescription = "搜索",
                                tint = tokens.textPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onCopyLink,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(tokens.canvas.copy(alpha = 0.45f))
                            .testTag("profile_more_button"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.MoreHoriz,
                            contentDescription = "复制主页链接",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Overlapping circular avatar resting at bottom-left of banner.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp)
                    .border(3.dp, tokens.canvas, CircleShape)
                    .clip(CircleShape),
            ) {
                RippoAvatar(
                    screenName = displayName,
                    avatarUrl = user.avatarUrl,
                    size = 72.dp,
                    verified = user.verified,
                    verifiedType = user.verifiedType,
                    verifiedTypeExt = user.verifiedTypeExt,
                    modifier = Modifier.testTag("profile_avatar"),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .testTag("profile_user_name"),
                )
                val genderGlyph = when (gender?.trim()?.lowercase()) {
                    "m", "male", "男" -> "♂"
                    "f", "female", "女" -> "♀"
                    else -> null
                }
                if (genderGlyph != null) {
                    Text(
                        text = genderGlyph,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.accentSoft)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("profile_gender_badge"),
                    )
                }
            }

            if (displayBio != null) {
                Text(
                    text = displayBio,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("profile_bio"),
                )
            }

            if (location.isNotBlank()) {
                val trimmed = location.trim()
                val label = if (trimmed.startsWith("IP")) trimmed else "IP 属地：$trimmed"
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("profile_location"),
                )
            }

            // Inline Hobo-style stats row: 292 关注  11 粉丝  221 微博
            Row(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("profile_stats_row"),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileInlineStat(
                    countText = profileStatCountText(followingCount),
                    label = "关注",
                    tag = "profile_following_stat",
                    onClick = onFollowingClick,
                )
                ProfileInlineStat(
                    countText = profileStatCountText(followersCount),
                    label = "粉丝",
                    tag = "profile_followers_stat",
                    onClick = onFollowersClick,
                )
                ProfileInlineStat(
                    countText = profileStatCountText(weiboCount),
                    label = "微博",
                    tag = "profile_weibo_stat",
                    onClick = onWeiboStatClick,
                )
            }
        }
    }
}

@Composable
private fun ProfileInlineStat(
    countText: String,
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$label $countText" }
            .testTag(tag)
            .padding(vertical = 2.dp),
    ) {
        Text(
            text = countText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = tokens.textPrimary,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.textSecondary,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 1.dp),
        )
    }
}

@Composable
private fun ProfileHubTabBar(
    selectedTab: ProfileHubTab,
    onSelectTab: (ProfileHubTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .testTag("profile_hub_tab_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProfileHubTab.entries.forEach { tab ->
                val isSelected = tab == selectedTab
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                        )
                        .semantics { selected = isSelected }
                        .clickable(role = Role.Tab) { onSelectTab(tab) }
                        .testTag("profile_tab_${tab.name}")
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else tokens.textSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileAboutIdentityCard(
    user: RippoUser,
    displayName: String,
    displayBio: String?,
    gender: String?,
    location: String,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    val genderLabel = when (gender?.trim()?.lowercase()) {
        "m", "male", "男" -> "男"
        "f", "female", "女" -> "女"
        else -> null
    }
    RippoSectionGroup(modifier = modifier.testTag("profile_about_identity_card")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RippoAvatar(
                screenName = displayName,
                avatarUrl = user.avatarUrl,
                size = 52.dp,
                verified = user.verified,
                verifiedType = user.verifiedType,
                verifiedTypeExt = user.verifiedTypeExt,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (user.id.isNotBlank() && !isPlaceholderAccountUid(user.id)) {
                    Text(
                        text = "UID ${user.id}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (displayBio != null) {
                    Text(
                        text = displayBio,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                val metaParts = buildList {
                    if (location.isNotBlank()) {
                        val trimmed = location.trim()
                        add(if (trimmed.startsWith("IP")) trimmed else "IP 属地：$trimmed")
                    }
                    if (genderLabel != null) add(genderLabel)
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileAboutFeaturesCard(
    readLaterCount: Int,
    historyCount: Int,
    draftsCount: Int,
    onOpenVisitors: () -> Unit,
    onOpenReadLater: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDrafts: () -> Unit,
    onCopyLink: () -> Unit,
    modifier: Modifier = Modifier,
) {
    RippoSectionGroup(
        title = "我的工具",
        modifier = modifier.testTag("profile_features_section"),
    ) {
        RippoNavRow(
            title = "访客记录",
            icon = RippoIcons.AccountSwitch,
            onClick = onOpenVisitors,
            modifier = Modifier.testTag("profile_entry_visitors"),
        )
        RippoSectionDivider()
        RippoNavRow(
            title = "稍后再看",
            value = profileStatCountText(readLaterCount),
            icon = RippoIcons.BookmarkFilled,
            onClick = onOpenReadLater,
            modifier = Modifier.testTag("profile_entry_read_later"),
        )
        RippoSectionDivider()
        RippoNavRow(
            title = "浏览历史",
            value = profileStatCountText(historyCount),
            icon = RippoIcons.History,
            onClick = onOpenHistory,
            modifier = Modifier.testTag("profile_entry_history"),
        )
        RippoSectionDivider()
        RippoNavRow(
            title = "草稿箱",
            value = profileStatCountText(draftsCount),
            icon = RippoIcons.Drafts,
            onClick = onOpenDrafts,
            modifier = Modifier.testTag("profile_entry_drafts"),
        )
        RippoSectionDivider()
        RippoNavRow(
            title = "复制主页链接",
            onClick = onCopyLink,
            modifier = Modifier.testTag("profile_copy_link"),
        )
    }
}

@Composable
private fun ProfileAlbumTile(
    media: RippoMedia,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    val imageUrl = media.thumbnailUrl.ifBlank { media.originalUrl }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(rippoNestedSurfaceColor(tokens.resolvedTheme, MaterialTheme.colorScheme))
            .onGloballyPositioned { coords ->
                if (coords.isAttached && media.type != MediaType.VIDEO) {
                    ImageSourceBoundsRegistry.record(media, coords.boundsInRoot())
                }
            }
            .clickable(role = Role.Image, onClick = onClick),
    ) {
        if (imageUrl.isNotBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = if (media.type == MediaType.VIDEO) "视频" else "图片",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (media.type == MediaType.VIDEO) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    text = if (media.durationSec > 0) {
                        val m = media.durationSec / 60
                        val s = media.durationSec % 60
                        "%d:%02d".format(m, s)
                    } else {
                        "视频"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun ProfileTabLoading(tag: String) {
    val tokens = LocalRippoThemeTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            color = tokens.accent,
            strokeWidth = 2.dp,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun ProfileLoggedOutContent(
    state: ProfileUiState,
    onOpenDrawer: (() -> Unit)?,
    onSearchClick: (() -> Unit)?,
    onLoginClick: () -> Unit,
    onOpenReadLater: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDrafts: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("profile_logged_out_view"),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "logged_out_top_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = { onOpenDrawer?.invoke() },
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("profile_drawer_button"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Menu,
                        contentDescription = "打开侧边栏",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                if (onSearchClick != null) {
                    IconButton(
                        onClick = onSearchClick,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("profile_search_button"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.Search,
                            contentDescription = "搜索",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        item(key = "sign_in_card") {
            RippoSectionGroup(
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("profile_sign_in_card"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RippoAvatar(
                        screenName = "我",
                        size = 64.dp,
                    )
                    Text(
                        text = "登录微博",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                    Text(
                        text = "登录后查看你的主页、微博、相册、收藏与赞过",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = onLoginClick,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .testTag("profile_login_button"),
                    ) {
                        Text("去登录 / 添加账号")
                    }
                }
            }
        }

        item(key = "local_features") {
            RippoSectionGroup(
                title = "本地内容",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                RippoNavRow(
                    title = "稍后再看",
                    value = profileStatCountText(state.readLaterItems.size),
                    icon = RippoIcons.BookmarkFilled,
                    onClick = onOpenReadLater,
                    modifier = Modifier.testTag("profile_entry_read_later"),
                )
                RippoSectionDivider()
                RippoNavRow(
                    title = "浏览历史",
                    value = profileStatCountText(state.browseHistoryItems.size),
                    icon = RippoIcons.History,
                    onClick = onOpenHistory,
                    modifier = Modifier.testTag("profile_entry_history"),
                )
                RippoSectionDivider()
                RippoNavRow(
                    title = "草稿箱",
                    value = profileStatCountText(state.draftsCount),
                    icon = RippoIcons.Drafts,
                    onClick = onOpenDrafts,
                    modifier = Modifier.testTag("profile_entry_drafts"),
                )
            }
        }
    }
}
