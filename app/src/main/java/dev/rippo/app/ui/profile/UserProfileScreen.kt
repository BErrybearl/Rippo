package dev.rippo.app.ui.profile

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.designsystem.RippoShimmerBlock
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.designsystem.rememberRippoShimmerProgress
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.components.postCardVipBadge
import dev.rippo.app.ui.components.postCardVipBadgeColors
import dev.rippo.app.ui.navigation.rippoAvatarStyleFromName
import dev.rippo.app.ui.viewmodel.UserProfileDataSource
import dev.rippo.app.ui.viewmodel.UserProfileUiState
import dev.rippo.app.ui.viewmodel.UserProfileViewModel
import dev.rippo.app.ui.viewmodel.WeiboUserProfileDataSource

/** 用户主页回调集合；纯界面测试可直接注入。 */
data class UserProfileCallbacks(
    val onBack: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onRetryPosts: () -> Unit = {},
    val onOpenPost: (RippoPost) -> Unit = {},
    val onCommentClick: (RippoPost) -> Unit = {},
    val onFollowingClick: () -> Unit = {},
    val onFollowersClick: () -> Unit = {},
    val onOpenChat: (uid: String, name: String) -> Unit = { _, _ -> },
    val onSetFollow: (Boolean) -> Unit = {},
    val onClearActionMessage: () -> Unit = {},
    val onMediaClick: ((List<RippoMedia>, Int) -> Unit)? = null,
    val onLinkClick: ((String) -> Unit)? = null,
    val onLoadLongText: (suspend (String) -> String)? = null,
    val onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
)

/**
 * 用户主页路由入口（供 `RippoNavGraph` 直接调用）。
 *
 * [uid] 非空时直接加载；否则通过 [screenName] 经真实 API 精确解析 uid。
 * [actionApi] 为 null（无容器/未登录）时展示可重试错误态而不是崩溃。
 */
@Composable
fun UserProfileRoute(
    uid: String?,
    screenName: String?,
    actionApi: WeiboActionApi?,
    onBack: () -> Unit,
    onOpenPost: (RippoPost) -> Unit,
    onCommentClick: (RippoPost) -> Unit = {},
    onFollowingClick: () -> Unit = {},
    onFollowersClick: () -> Unit = {},
    onOpenChat: (uid: String, name: String) -> Unit = { _, _ -> },
    isSelf: Boolean = false,
    currentUid: String? = null,
    onMediaClick: ((List<RippoMedia>, Int) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
    onLoadLongText: (suspend (String) -> String)? = null,
    showAbsoluteTime: Boolean = false,
    onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    showSourceTail: Boolean = true,
    // ---- W5E-2 微博样式进阶（默认 = 现状） ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    // ---- W5D-2 / 阅读习惯（默认值与 RippoPreferencesState 对齐） ----
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    previewHotComments: Boolean = false,
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    externalViewModel: UserProfileViewModel? = null,
    externalListState: LazyListState? = null,
) {
    val scope = rememberCoroutineScope()
    val viewModel = remember(externalViewModel, uid, screenName, actionApi, scope) {
        externalViewModel ?: UserProfileViewModel(
            dataSource = actionApi?.let(::WeiboUserProfileDataSource),
            uid = uid,
            screenName = screenName,
            coroutineScope = scope,
        )
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val resolvedIsSelf = isSelf || (
        !currentUid.isNullOrBlank() &&
            currentUid.trim() == (state.profile?.user?.id ?: uid)?.trim()
        )
    UserProfileScreen(
        state = state,
        callbacks = UserProfileCallbacks(
            onBack = onBack,
            onRefresh = viewModel::refresh,
            onRetryPosts = viewModel::retryPosts,
            onOpenPost = onOpenPost,
            onCommentClick = onCommentClick,
            onFollowingClick = onFollowingClick,
            onFollowersClick = onFollowersClick,
            onOpenChat = onOpenChat,
            onSetFollow = viewModel::setFollow,
            onClearActionMessage = viewModel::clearActionMessage,
            onMediaClick = onMediaClick,
            onLinkClick = onLinkClick,
            onLoadLongText = onLoadLongText,
            onRetweetedPostClick = onRetweetedPostClick,
        ),
        isSelf = resolvedIsSelf,
        showAbsoluteTime = showAbsoluteTime,
        showSourceTail = showSourceTail,
        postAvatarStyle = postAvatarStyle,
        postLeftIndent = postLeftIndent,
        postNameBold = postNameBold,
        postNameFollowsTheme = postNameFollowsTheme,
        showRemarkWithName = showRemarkWithName,
        cardStyleDivider = cardStyleDivider,
        postCardStyle = postCardStyle,
        showPostActionButtons = showPostActionButtons,
        showPostFavoriteButton = showPostFavoriteButton,
        showPostNameIcons = showPostNameIcons,
        likeByLongPress = likeByLongPress,
        imageAdaptNightMode = imageAdaptNightMode,
        imageLoadQuality = imageLoadQuality,
        previewHotComments = previewHotComments,
        ipLocationPosition = ipLocationPosition,
        externalListState = externalListState,
    )
}

/**
 * 用户主页纯界面：真实头像/昵称/简介、微博/关注/粉丝三列统计与用户微博列表；
 * 覆盖加载、整页错误、列表空/错态和刷新态，全部颜色取自 Rippo 主题 token / 设计系统组件。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileScreen(
    state: UserProfileUiState,
    callbacks: UserProfileCallbacks = UserProfileCallbacks(),
    modifier: Modifier = Modifier,
    isSelf: Boolean = false,
    showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
    // ---- W5E-2 微博样式进阶（默认 = 现状） ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    // ---- W5D-2 / 阅读习惯（默认值与 RippoPreferencesState 对齐） ----
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    previewHotComments: Boolean = false,
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    externalListState: LazyListState? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val context = LocalContext.current
    LaunchedEffect(state.actionMessageId) {
        val message = state.actionMessage
        if (!message.isNullOrBlank()) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            callbacks.onClearActionMessage()
        }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = "用户主页",
                applyStatusBarInsets = true,
                modifier = Modifier.testTag("user_profile_top_bar"),
                navigationIcon = {
                    IconButton(
                        onClick = callbacks.onBack,
                        modifier = Modifier.testTag("user_profile_back"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = callbacks.onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("user_profile_pull_to_refresh"),
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("user_profile_body"),
        ) {
            when {
                state.isLoading && state.profile == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 18.dp)
                            .semantics { contentDescription = "正在加载" }
                            .testTag("user_profile_loading"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        UserProfileHeaderSkeleton()
                        Text(
                            text = "正在加载用户主页…",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    }
                }

                state.profile == null && state.errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.ERROR,
                            title = "无法加载用户主页",
                            message = state.errorMessage,
                            onRetryClick = callbacks.onRefresh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("user_profile_error"),
                        )
                    }
                }

                state.profile == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.EMPTY,
                            title = "暂无用户资料",
                            message = "暂时没有可展示的用户信息。",
                            onRetryClick = callbacks.onRefresh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("user_profile_empty"),
                        )
                    }
                }

                else -> {
                    UserProfileContent(
                        state = state,
                        profile = state.profile,
                        callbacks = callbacks,
                        isSelf = isSelf,
                        showAbsoluteTime = showAbsoluteTime,
                        showSourceTail = showSourceTail,
                        postAvatarStyle = postAvatarStyle,
                        postLeftIndent = postLeftIndent,
                        postNameBold = postNameBold,
                        postNameFollowsTheme = postNameFollowsTheme,
                        showRemarkWithName = showRemarkWithName,
                        cardStyleDivider = cardStyleDivider,
                        postCardStyle = postCardStyle,
                        showPostActionButtons = showPostActionButtons,
                        showPostFavoriteButton = showPostFavoriteButton,
                        showPostNameIcons = showPostNameIcons,
                        likeByLongPress = likeByLongPress,
                        imageAdaptNightMode = imageAdaptNightMode,
                        imageLoadQuality = imageLoadQuality,
                        previewHotComments = previewHotComments,
                        ipLocationPosition = ipLocationPosition,
                        externalListState = externalListState,
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun UserProfileContent(
    state: UserProfileUiState,
    profile: WeiboUserProfile,
    callbacks: UserProfileCallbacks,
    isSelf: Boolean,
    showAbsoluteTime: Boolean,
    showSourceTail: Boolean = true,
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    previewHotComments: Boolean = false,
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    externalListState: LazyListState? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val defaultListState = rememberLazyListState()
    val listState = externalListState ?: defaultListState
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("user_profile_list"),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "profile_header") {
            UserProfileHeader(
                profile = profile,
                isSelf = isSelf,
                isUpdatingFollow = state.isUpdatingFollow,
                onFollowingClick = callbacks.onFollowingClick,
                onFollowersClick = callbacks.onFollowersClick,
                onOpenChat = callbacks.onOpenChat,
                onSetFollow = callbacks.onSetFollow,
                modifier = Modifier
                    .padding(horizontal = 14.dp)
                    .testTag("user_profile_header"),
            )
        }

        item(key = "posts_header") {
            Text(
                text = "TA 的微博",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                modifier = Modifier
                    .padding(horizontal = 14.dp)
                    .testTag("user_profile_posts_header"),
            )
        }

        when {
            state.postsErrorMessage != null -> {
                item(key = "posts_error") {
                    RippoEmptyErrorState(
                        kind = RippoEmptyErrorStateKind.ERROR,
                        title = "微博加载失败",
                        message = state.postsErrorMessage,
                        onRetryClick = callbacks.onRetryPosts,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .testTag("user_profile_posts_error"),
                    )
                }
            }

            state.posts.isEmpty() && (state.isPostsLoading || state.isLoading || state.isRefreshing) -> {
                item(key = "posts_loading") {
                    UserProfilePostsSkeleton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .semantics { contentDescription = "正在加载" }
                            .testTag("user_profile_posts_loading"),
                    )
                }
            }

            state.posts.isEmpty() -> {
                item(key = "posts_empty") {
                    RippoEmptyErrorState(
                        kind = RippoEmptyErrorStateKind.EMPTY,
                        title = "暂无微博",
                        message = "TA 还没有发布微博。",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .testTag("user_profile_posts_empty"),
                    )
                }
            }

            else -> {
                itemsIndexed(
                    items = state.posts,
                    key = { index, post ->
                        "user_profile_post_${post.id}_${post.mid}_$index"
                    },
                ) { index, post ->
                    val postKey = post.id.ifBlank { post.mid.ifBlank { "index_$index" } }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("user_profile_post_$postKey"),
                    ) {
                        PostCard(
                            post = post,
                            modifier = Modifier.fillMaxWidth(),
                            showAbsoluteTime = showAbsoluteTime,
                            showSourceTail = showSourceTail,
                            onPostClick = { callbacks.onOpenPost(it) },
                            onCommentClick = { callbacks.onCommentClick(it) },
                            onMediaClick = callbacks.onMediaClick,
                            onLinkClick = callbacks.onLinkClick,
                            onLoadLongText = callbacks.onLoadLongText,
                            onOpenLongTextDetail = { callbacks.onOpenPost(post) },
                            onRetweetedPostClick = callbacks.onRetweetedPostClick,
                            postLeftIndent = postLeftIndent,
                            boldName = postNameBold,
                            nameFollowsTheme = postNameFollowsTheme,
                            showRemarkWithName = showRemarkWithName,
                            cardStyleDivider = cardStyleDivider,
                            avatarStyle = rippoAvatarStyleFromName(postAvatarStyle),
                            postCardStyle = postCardStyle,
                            showPostActionButtons = showPostActionButtons,
                            showPostFavoriteButton = showPostFavoriteButton,
                            showPostNameIcons = showPostNameIcons,
                            likeByLongPress = likeByLongPress,
                            imageAdaptNightMode = imageAdaptNightMode,
                            imageLoadQuality = imageLoadQuality,
                            previewHotComments = previewHotComments,
                            ipLocationPosition = ipLocationPosition,
                            hotCommentPreviews = post.hotCommentPreviews,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserProfileHeader(
    profile: WeiboUserProfile,
    isSelf: Boolean,
    isUpdatingFollow: Boolean,
    onFollowingClick: () -> Unit,
    onFollowersClick: () -> Unit,
    onOpenChat: (uid: String, name: String) -> Unit,
    onSetFollow: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val user = profile.user
    val displayName = user.remark.ifBlank { user.screenName }.ifBlank { "微博用户" }
    val vipBadge = postCardVipBadge(user.mbType, user.mbRank, user.svip, user.vvip)
    val bio = userProfileBioText(profile.description)
    var showUnfollowConfirm by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    RippoSectionGroup(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RippoAvatar(
                    screenName = displayName,
                    avatarUrl = user.avatarUrl,
                    size = 64.dp,
                    verified = user.verified,
                    verifiedType = user.verifiedType,
                    verifiedTypeExt = user.verifiedTypeExt,
                    modifier = Modifier.testTag("user_profile_avatar"),
                )
                Spacer(modifier = Modifier.weight(1f))
                if (!isSelf) {
                    UserProfileActionRow(
                        following = profile.following,
                        followMe = profile.followMe,
                        isUpdatingFollow = isUpdatingFollow,
                        showMoreMenu = showMoreMenu,
                        onOpenChat = { onOpenChat(user.id, displayName) },
                        onFollowClick = {
                            if (profile.following) {
                                showUnfollowConfirm = true
                            } else {
                                onSetFollow(true)
                            }
                        },
                        onToggleMoreMenu = { showMoreMenu = it },
                        onRequestUnfollow = {
                            showMoreMenu = false
                            showUnfollowConfirm = true
                        },
                        onCopyProfileUrl = {
                            showMoreMenu = false
                            val url = if (user.id.isNotBlank()) {
                                "https://weibo.com/u/${user.id}"
                            } else {
                                "https://weibo.com"
                            }
                            clipboard.setText(AnnotatedString(url))
                            Toast.makeText(context, "已复制主页链接", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "$displayName，$bio" },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("user_profile_name"),
                    )
                    if (vipBadge != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        UserProfileVipBadge(label = vipBadge)
                    }
                }
                if (profile.location.isNotBlank()) {
                    val trimmedLocation = profile.location.trim()
                    val locationLabel = if (
                        trimmedLocation.startsWith("发布于") ||
                        trimmedLocation.startsWith("IP 属地") ||
                        trimmedLocation.startsWith("IP属地")
                    ) {
                        trimmedLocation
                    } else {
                        "IP 属地：$trimmedLocation"
                    }
                    Text(
                        text = locationLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .testTag("user_profile_location"),
                    )
                }
                if (user.verifiedReason.isNotBlank()) {
                    Text(
                        text = user.verifiedReason,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .testTag("user_profile_verified_reason"),
                    )
                }
            }

            Text(
                text = bio,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .testTag("user_profile_bio"),
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 统计块平铺在头卡内（顶部分隔线 + 无独立灰色圆角底），不再「画布 → 白卡 → 灰卡」三层嵌套。
            HorizontalDivider(
                thickness = 0.5.dp,
                color = tokens.hairline,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("user_profile_stats")
                    .padding(vertical = 2.dp),
            ) {
                UserProfileStatCell(
                    label = "微博",
                    countText = profileStatCountText(profile.postsCount),
                    tag = "user_profile_stat_posts",
                )
                UserProfileStatCell(
                    label = "关注",
                    countText = profileStatCountText(profile.followingCount),
                    tag = "user_profile_stat_following",
                    onClick = onFollowingClick,
                )
                UserProfileStatCell(
                    label = "粉丝",
                    countText = profileStatCountText(profile.followersCount),
                    tag = "user_profile_stat_followers",
                    onClick = onFollowersClick,
                )
            }
        }
    }

    if (showUnfollowConfirm) {
        AlertDialog(
            onDismissRequest = { showUnfollowConfirm = false },
            containerColor = tokens.cardSurface,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = { Text("取消关注") },
            text = { Text("确定不再关注 $displayName 吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnfollowConfirm = false
                        onSetFollow(false)
                    },
                    modifier = Modifier.testTag("user_profile_unfollow_confirm"),
                ) {
                    Text("取消关注", color = tokens.likeActiveText)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showUnfollowConfirm = false },
                    modifier = Modifier.testTag("user_profile_unfollow_cancel"),
                ) {
                    Text("再想想", color = tokens.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun UserProfileActionRow(
    following: Boolean,
    followMe: Boolean,
    isUpdatingFollow: Boolean,
    showMoreMenu: Boolean,
    onOpenChat: () -> Unit,
    onFollowClick: () -> Unit,
    onToggleMoreMenu: (Boolean) -> Unit,
    onRequestUnfollow: () -> Unit,
    onCopyProfileUrl: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val followLabel = when {
        following && followMe -> "互相关注"
        following -> "已关注"
        else -> "+ 关注"
    }
    val pillBg = if (following) tokens.surfaceHigh else tokens.accent
    val pillFg = if (following) tokens.textPrimary else Color.White
    val pillBorder = if (following) BorderStroke(0.5.dp, tokens.outline) else null

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = tokens.surfaceHigh,
            border = BorderStroke(0.5.dp, tokens.outline),
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onOpenChat)
                .testTag("user_profile_dm_button"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = RippoIcons.Message,
                    contentDescription = "发私信",
                    tint = tokens.textPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Box {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = pillBg,
                border = pillBorder,
            ) {
                Row(
                    modifier = Modifier.height(36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clickable(
                                enabled = !isUpdatingFollow,
                                role = Role.Button,
                                onClick = onFollowClick,
                            )
                            .testTag("user_profile_follow_button")
                            .padding(start = 14.dp, end = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isUpdatingFollow) {
                            CircularProgressIndicator(
                                color = pillFg,
                                strokeWidth = 1.8.dp,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Text(
                                text = followLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = pillFg,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    VerticalDivider(
                        modifier = Modifier.height(18.dp),
                        thickness = 0.5.dp,
                        color = if (following) tokens.outline else Color.White.copy(alpha = 0.35f),
                    )

                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .width(30.dp)
                            .clickable(role = Role.Button) { onToggleMoreMenu(true) }
                            .testTag("user_profile_follow_more"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = RippoIcons.ChevronDown,
                            contentDescription = "更多操作",
                            tint = pillFg,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            DropdownMenu(
                expanded = showMoreMenu,
                onDismissRequest = { onToggleMoreMenu(false) },
                containerColor = tokens.cardSurface,
            ) {
                if (following) {
                    DropdownMenuItem(
                        text = { Text("取消关注", color = tokens.likeActiveText) },
                        onClick = onRequestUnfollow,
                        modifier = Modifier.testTag("user_profile_more_unfollow"),
                    )
                }
                DropdownMenuItem(
                    text = { Text("复制主页链接", color = tokens.textPrimary) },
                    onClick = onCopyProfileUrl,
                    modifier = Modifier.testTag("user_profile_more_copy_link"),
                )
            }
        }
    }
}

@Composable
private fun UserProfileVipBadge(label: String) {
    val tokens = LocalRippoThemeTokens.current
    // 全站唯一 VIP 胶囊配色：与 PostCard 共用 postCardVipBadgeColors（柔和底色 + 细描边，浅/深色随主题派生）。
    val colors = postCardVipBadgeColors(label, tokens.isDark)
    val shape = RoundedCornerShape(3.dp)
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = colors.foreground,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(shape)
            .background(colors.background)
            .border(0.5.dp, colors.border, shape)
            .padding(horizontal = 4.dp, vertical = 1.dp)
            .testTag("user_profile_vip_badge"),
    )
}

/** 用户主页整页首帧加载的骨架：头像圆 + 标题/副标题行 + 简介两行 + 三列统计占位。 */
@Composable
private fun UserProfileHeaderSkeleton(modifier: Modifier = Modifier) {
    val progress = rememberRippoShimmerProgress()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RippoShimmerBlock(
                modifier = Modifier.size(64.dp),
                cornerRadius = 32.dp,
                progress = progress,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                RippoShimmerBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.52f)
                        .height(18.dp),
                    progress = progress,
                )
                Spacer(modifier = Modifier.height(8.dp))
                RippoShimmerBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.34f)
                        .height(12.dp),
                    progress = progress,
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        RippoShimmerBlock(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp),
            progress = progress,
        )
        Spacer(modifier = Modifier.height(8.dp))
        RippoShimmerBlock(
            modifier = Modifier
                .fillMaxWidth(0.78f)
                .height(12.dp),
            progress = progress,
        )
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            repeat(3) {
                RippoShimmerBlock(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp),
                    cornerRadius = 6.dp,
                    progress = progress,
                )
            }
        }
    }
}

/** 用户主页微博列表加载中的骨架：两条「头像 + 三行文本」占位。 */
@Composable
private fun UserProfilePostsSkeleton(modifier: Modifier = Modifier) {
    val progress = rememberRippoShimmerProgress()
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(2) {
            Row(modifier = Modifier.fillMaxWidth()) {
                RippoShimmerBlock(
                    modifier = Modifier.size(34.dp),
                    cornerRadius = 17.dp,
                    progress = progress,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    RippoShimmerBlock(
                        modifier = Modifier
                            .fillMaxWidth(0.34f)
                            .height(12.dp),
                        progress = progress,
                    )
                    Spacer(modifier = Modifier.height(7.dp))
                    RippoShimmerBlock(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(11.dp),
                        progress = progress,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    RippoShimmerBlock(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .height(11.dp),
                        progress = progress,
                    )
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.UserProfileStatCell(
    label: String,
    countText: String,
    tag: String,
    onClick: (() -> Unit)? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .weight(1f)
            .let {
                if (onClick != null) {
                    it.clickable(role = Role.Button, onClick = onClick)
                } else {
                    it
                }
            }
            .semantics { contentDescription = "$label $countText" }
            .testTag(tag)
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = countText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = tokens.textPrimary,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textSecondary,
        )
    }
}

/** 简介空白折叠 + 空简介兜底；不展示任何工程占位文案。 */
fun userProfileBioText(raw: String): String {
    val collapsed = raw.replace(Regex("\\s+"), " ").trim()
    return collapsed.ifBlank { "还没有填写简介" }
}
