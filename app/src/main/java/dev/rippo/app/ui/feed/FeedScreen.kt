package dev.rippo.app.ui.feed

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.designsystem.RippoScrollCollapseState
import dev.rippo.app.core.designsystem.RippoShimmerListSkeleton
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.DurationBarSettle
import dev.rippo.app.core.theme.EaseChromeEnter
import dev.rippo.app.core.theme.EaseChromeExit
import dev.rippo.app.core.theme.LocalRippoAccentTokens
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.repo.FeedRepository as DomainFeedRepository
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPageCard
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.components.PostCardActions
import dev.rippo.app.ui.components.PostCardDisplayOptions
import dev.rippo.app.ui.navigation.rippoAvatarStyleFromName
import dev.rippo.app.ui.viewmodel.FeedUiState
import dev.rippo.app.ui.viewmodel.FeedViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** 赞/藏回调的结果通道：true=请求成功（保留乐观态），false=失败（FeedScreen 回滚并提示）。 */
typealias FeedActionResult = (Boolean) -> Unit

internal const val FEED_LIKE_FAILED_MESSAGE = "点赞没有成功，已恢复原样，请稍后再试"
internal const val FEED_FAVORITE_FAILED_MESSAGE = "收藏没有成功，已恢复原样，请稍后再试"

private data class InteractionCompletion(
    val state: Boolean? = null,
    val showFailure: Boolean = false,
)

/**
 * 单帖赞/藏请求的乐观态基线追踪。
 *
 * - 本轮第一笔请求记下点击前的已确认展示态作为失败回滚基线；
 * - 全部请求结束后回落到“最高代次成功请求的目标态”，无成功则回基线；
 * - 仅最新请求失败时立即回滚并提示，旧请求的失败不覆盖新乐观态。
 */
private class InteractionAttemptTracker {
    private class Entry(val baseline: Boolean) {
        var latestAttempt = 0
        var highestSuccessAttempt = 0
        var confirmed: Boolean? = null
        val pendingTargets = mutableMapOf<Int, Boolean>()
    }

    private val entries = mutableMapOf<String, Entry>()

    fun begin(id: String, current: Boolean): Int {
        val entry = entries.getOrPut(id) { Entry(baseline = current) }
        val attempt = ++entry.latestAttempt
        entry.pendingTargets[attempt] = !current
        return attempt
    }

    fun complete(id: String, attempt: Int, success: Boolean): InteractionCompletion {
        val entry = entries[id] ?: return InteractionCompletion()
        val target = entry.pendingTargets.remove(attempt) ?: return InteractionCompletion()
        if (success && attempt > entry.highestSuccessAttempt) {
            entry.highestSuccessAttempt = attempt
            entry.confirmed = target
        }
        val failedLatest = !success && attempt == entry.latestAttempt
        if (entry.pendingTargets.isEmpty()) {
            val finalState = entry.confirmed ?: entry.baseline
            entries.remove(id)
            return InteractionCompletion(state = finalState, showFailure = failedLatest)
        }
        val rollbackState = if (failedLatest) entry.confirmed ?: entry.baseline else null
        return InteractionCompletion(state = rollbackState, showFailure = failedLatest)
    }

    /** 刷新或登录态切换时丢弃旧会话的乐观基线，避免过期回执回写。 */
    fun reset() {
        entries.clear()
    }
}

/**
 * 首页信息流（ViewModel 入口）。
 *
 * 单一订阅 [FeedViewModel.state]：刷新、分组切换、加载更多全部走 ViewModel，
 * 本文件不再持有 posts/groups 本地状态，也不再直接调用仓库——避免两处并发刷新
 * 互相递增 generation 后把界面锁死在过期空列表上。
 */
@Composable
fun FeedScreen(
    viewModel: FeedViewModel,
    scrollToTopTrigger: Int = 0,
    showSourceTail: Boolean = true,
    hasValidSession: Boolean = true,
    onSearchClick: () -> Unit = {},
    onComposeClick: () -> Unit = {},
    onLoginClick: () -> Unit = {},
    onPostClick: (RippoPost) -> Unit = {},
    onLikeClick: (RippoPost, FeedActionResult) -> Unit = { _, _ -> },
    onBookmarkClick: (RippoPost, FeedActionResult) -> Unit = { _, _ -> },
    onRepostClick: (RippoPost) -> Unit = {},
    onCommentClick: (RippoPost) -> Unit = {},
    onMediaClick: (RippoPost, List<RippoMedia>, Int) -> Unit = { _, _, _ -> },
    onPageCardClick: (RippoPost, RippoPageCard) -> Unit = { _, _ -> },
    onQuickBlockClick: ((RippoPost) -> Unit)? = null,
    onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    modifier: Modifier = Modifier,
    scrollState: RippoScrollCollapseState? = null,
    showAbsoluteTime: Boolean = false,
    onLoadLongText: (suspend (String) -> String)? = null,
    onAuthorClick: ((RippoPost) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onTopicClick: ((String) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
    onOpenDrawer: () -> Unit = {},
    readLaterIds: Set<String> = emptySet(),
    onToggleReadLater: ((RippoPost) -> Unit)? = null,
    topBarTitle: String? = null,
    showGroupSwitcher: Boolean = true,
    headerContent: (@Composable () -> Unit)? = null,
    applyStatusBarInsets: Boolean = false,
    // ---- W5E-2 微博样式进阶（默认 = 现状） ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    // ---- W5E-2 布局样式进阶（默认与 RippoPreferencesState 对齐） ----
    homeFabMode: String = "HIDDEN",
    fabLeft: Boolean = false,
    @Suppress("UNUSED_PARAMETER") hideFrequentVisits: Boolean = false,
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
    preloadEnabled: Boolean = true,
    preloadThreshold: Int = 5,
    /** W6E：路由层持有的列表滚动状态，返回首页时保持阅读位置（默认沿用内部 saved state）。 */
    externalListState: LazyListState? = null,
    // ---- P1-3a 刷新衔接 / 断档提示回调（默认 null 保持旧调用兼容） ----
    onRefreshBoundaryClick: ((FeedItem.RefreshBoundary) -> Unit)? = null,
    onGapPromptClick: ((FeedItem.GapPrompt) -> Unit)? = null,
    // ---- P2 中性双胶囊首页顶栏（默认 false 保持旧调用兼容） ----
    dualCapsuleTopBar: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FeedScreen(
        state = state,
        onRefresh = viewModel::refresh,
        onLoadMore = viewModel::loadMore,
        onSelectGroup = viewModel::selectGroup,
        onMarkRead = viewModel::markRead,
        scrollToTopTrigger = scrollToTopTrigger,
        showSourceTail = showSourceTail,
        hasValidSession = hasValidSession,
        onSearchClick = onSearchClick,
        onComposeClick = onComposeClick,
        onLoginClick = onLoginClick,
        onPostClick = onPostClick,
        onLikeClick = onLikeClick,
        onBookmarkClick = onBookmarkClick,
        onRepostClick = onRepostClick,
        onCommentClick = onCommentClick,
        onMediaClick = onMediaClick,
        onPageCardClick = onPageCardClick,
        onQuickBlockClick = onQuickBlockClick
            ?: ({ post: RippoPost -> viewModel.quickBlockUser(post.author) }),
        onRetweetedPostClick = onRetweetedPostClick,
        modifier = modifier,
        scrollState = scrollState,
        showAbsoluteTime = showAbsoluteTime,
        onLoadLongText = onLoadLongText,
        onAuthorClick = onAuthorClick,
        onMentionClick = onMentionClick,
        onTopicClick = onTopicClick,
        onLinkClick = onLinkClick,
        onOpenDrawer = onOpenDrawer,
        readLaterIds = readLaterIds,
        onToggleReadLater = onToggleReadLater,
        topBarTitle = topBarTitle,
        showGroupSwitcher = showGroupSwitcher,
        headerContent = headerContent,
        applyStatusBarInsets = applyStatusBarInsets,
        postAvatarStyle = postAvatarStyle,
        postLeftIndent = postLeftIndent,
        postNameBold = postNameBold,
        postNameFollowsTheme = postNameFollowsTheme,
        showRemarkWithName = showRemarkWithName,
        cardStyleDivider = cardStyleDivider,
        homeFabMode = homeFabMode,
        fabLeft = fabLeft,
        hideFrequentVisits = hideFrequentVisits,
        postCardStyle = postCardStyle,
        showPostActionButtons = showPostActionButtons,
        showPostFavoriteButton = showPostFavoriteButton,
        showPostNameIcons = showPostNameIcons,
        likeByLongPress = likeByLongPress,
        imageAdaptNightMode = imageAdaptNightMode,
        imageLoadQuality = imageLoadQuality,
        previewHotComments = previewHotComments,
        ipLocationPosition = ipLocationPosition,
        preloadEnabled = preloadEnabled,
        preloadThreshold = preloadThreshold,
        externalListState = externalListState,
        onRefreshBoundaryClick = onRefreshBoundaryClick,
        onGapPromptClick = onGapPromptClick ?: { item -> viewModel.fillGap(item.groupId) },
        dualCapsuleTopBar = dualCapsuleTopBar,
    )
}

/**
 * 首页信息流（纯界面入口）：只吃状态与回调，供预览与界面测试在无容器时直接渲染。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    state: FeedUiState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSelectGroup: (String) -> Unit,
    onMarkRead: (String) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    showSourceTail: Boolean = true,
    hasValidSession: Boolean = true,
    onSearchClick: () -> Unit = {},
    onComposeClick: () -> Unit = {},
    onLoginClick: () -> Unit = {},
    onPostClick: (RippoPost) -> Unit = {},
    onLikeClick: (RippoPost, FeedActionResult) -> Unit = { _, _ -> },
    onBookmarkClick: (RippoPost, FeedActionResult) -> Unit = { _, _ -> },
    onRepostClick: (RippoPost) -> Unit = {},
    onCommentClick: (RippoPost) -> Unit = {},
    onMediaClick: (RippoPost, List<RippoMedia>, Int) -> Unit = { _, _, _ -> },
    onPageCardClick: (RippoPost, RippoPageCard) -> Unit = { _, _ -> },
    onQuickBlockClick: (RippoPost) -> Unit = {},
    onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    modifier: Modifier = Modifier,
    scrollState: RippoScrollCollapseState? = null,
    showAbsoluteTime: Boolean = false,
    onLoadLongText: (suspend (String) -> String)? = null,
    onAuthorClick: ((RippoPost) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onTopicClick: ((String) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
    onOpenDrawer: () -> Unit = {},
    readLaterIds: Set<String> = emptySet(),
    onToggleReadLater: ((RippoPost) -> Unit)? = null,
    topBarTitle: String? = null,
    showGroupSwitcher: Boolean = true,
    headerContent: (@Composable () -> Unit)? = null,
    applyStatusBarInsets: Boolean = false,
    // ---- W5E-2 微博样式进阶（默认 = 现状） ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    // ---- W5E-2 布局样式进阶（默认与 RippoPreferencesState 对齐） ----
    homeFabMode: String = "HIDDEN",
    fabLeft: Boolean = false,
    @Suppress("UNUSED_PARAMETER") hideFrequentVisits: Boolean = false,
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
    preloadEnabled: Boolean = true,
    preloadThreshold: Int = 5,
    /** W6E：路由层持有的列表滚动状态，返回首页时保持阅读位置（默认沿用内部 saved state）。 */
    externalListState: LazyListState? = null,
    // ---- P1-3a 刷新衔接 / 断档提示回调（默认 null 保持旧调用兼容） ----
    onRefreshBoundaryClick: ((FeedItem.RefreshBoundary) -> Unit)? = null,
    onGapPromptClick: ((FeedItem.GapPrompt) -> Unit)? = null,
    // ---- P2 中性双胶囊首页顶栏（默认 false 保持旧调用兼容） ----
    dualCapsuleTopBar: Boolean = false,
) {
    // rememberSaveable：进详情再返回时恢复到离开前的滚动位置，不回顶。
    val defaultListState: LazyListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val listState: LazyListState = externalListState ?: defaultListState
    var groupSheetExpanded by remember { mutableStateOf(false) }
    val groupSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val fabScrollScope = rememberCoroutineScope()
    val boundaryScrollScope = rememberCoroutineScope()

    // 互动乐观覆盖：点赞/收藏先本地翻转计数与状态；host 经结果通道回传失败时恢复点击前基线并提示。
    val likeOverrides = remember { mutableStateMapOf<String, Boolean>() }
    val favoriteOverrides = remember { mutableStateMapOf<String, Boolean>() }
    val context = LocalContext.current
    val likeInteractions = remember { InteractionAttemptTracker() }
    val favoriteInteractions = remember { InteractionAttemptTracker() }
    // R3-3：头像样式字符串只在入参变化时解析一次，列表项复用同一结果（不再逐项逐帧解析）。
    val resolvedAvatarStyle = remember(postAvatarStyle) { rippoAvatarStyleFromName(postAvatarStyle) }
    // R3-3：折叠顶栏与下拉刷新的协作连接（见 FeedCollapseNestedScrollConnection 注释）。
    val collapseNestedScroll: Modifier = remember(scrollState, listState) {
        if (scrollState == null) {
            Modifier
        } else {
            Modifier.nestedScroll(FeedCollapseNestedScrollConnection(scrollState, listState))
        }
    }

    fun clearInteractionOverrides() {
        likeOverrides.clear()
        favoriteOverrides.clear()
        likeInteractions.reset()
        favoriteInteractions.reset()
    }
    // 整页刷新/换组刷新或登录态切换后，旧快照上的乐观赞藏不再可信。
    LaunchedEffect(state.refreshRequestId) {
        clearInteractionOverrides()
    }
    LaunchedEffect(hasValidSession) {
        clearInteractionOverrides()
    }

    val groups = remember(state.groups) { dedupeFeedGroups(state.groups) }
    val selectedGroup = groups.firstOrNull { it.id == state.selectedGroupId }
        ?: FeedGroup(id = state.selectedGroupId, title = "全部关注", isSystem = true)

    // 首次可见项变化时静默保存读位（经回调进 ViewModel，不直连仓库）；
    // 用 layoutInfo 的 item key 定位，错误条占位不影响映射。distinctUntilChanged 天然节流。
    val currentOnMarkRead by rememberUpdatedState(onMarkRead)
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String
        }.distinctUntilChanged().collect { key ->
            val postId = key?.removePrefix("post_")?.takeIf { key.startsWith("post_") }
            if (postId != null) {
                currentOnMarkRead(postId)
            }
        }
    }

    // 分组切换后置顶（仅变化时，初次组合/重挂载不覆盖 rememberSaveable 或 externalListState 恢复的位置）。
    var lastGroupId by rememberSaveable { mutableStateOf(state.selectedGroupId) }
    LaunchedEffect(state.selectedGroupId, state.items.isNotEmpty()) {
        if (state.selectedGroupId != lastGroupId && state.items.isNotEmpty()) {
            lastGroupId = state.selectedGroupId
            listState.scrollToItem(0)
        }
    }

    // 外部单击 Home（scrollToTopTrigger）与双击 Home（state.scrollToTopRequestId）仅在数值递增时触发一次：
    // 退出看图器/详情页重新挂载、拖拽关闭/预测性返回挂载底层预览，或 pager 切回导致 0→N 回弹时，
    // 都不得把已保存的滚动位置重新动画滚回顶部。
    // lastHandledScrollToTopTrigger 保留 rememberSaveable（与导航层持久化的 scrollToTopTriggers 配对）；
    // lastHandledScrollToTopRequestId / lastHandledRefreshRequestId 与 ViewModel 生命周期对齐用 remember，
    // 避免 Activity 重建后残留旧水位吞掉后续回顶与刷新置顶。
    var lastHandledScrollToTopTrigger by rememberSaveable { mutableIntStateOf(scrollToTopTrigger) }
    var lastHandledScrollToTopRequestId by remember(state.selectedGroupId) {
        mutableLongStateOf(state.scrollToTopRequestId)
    }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > lastHandledScrollToTopTrigger) {
            lastHandledScrollToTopTrigger = scrollToTopTrigger
            if (state.items.isNotEmpty()) {
                listState.animateScrollToItem(0)
            }
        }
    }
    LaunchedEffect(state.selectedGroupId, state.scrollToTopRequestId) {
        if (state.scrollToTopRequestId > lastHandledScrollToTopRequestId) {
            lastHandledScrollToTopRequestId = state.scrollToTopRequestId
            if (state.items.isNotEmpty()) {
                listState.animateScrollToItem(0)
            }
        }
    }
    // 刷新完成后（新微博前置插入会触发 LazyColumn key 锚定旧顶项），用 SideEffect +
    // requestScrollToItem(0, 0) 在同一帧 measure 前清掉旧首项锚定并直接置顶，消除先跳旧顶再拉起回弹；
    // 退出看图器/详情重挂载时 watermark 已与当前 refreshRequestId 一致，绝不会误回顶。
    val lastHandledRefreshRequestId = remember(state.selectedGroupId) {
        mutableLongStateOf(state.refreshRequestId)
    }
    SideEffect {
        if (!state.isRefreshing && state.refreshRequestId > lastHandledRefreshRequestId.longValue) {
            lastHandledRefreshRequestId.longValue = state.refreshRequestId
            if (state.errorMessage == null && state.items.isNotEmpty()) {
                listState.requestScrollToItem(0, 0)
            }
        }
    }

    val shouldLoadMore by remember(listState, preloadEnabled, preloadThreshold) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisibleIndex = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            feedShouldLoadMore(
                lastVisibleIndex = lastVisibleIndex,
                totalItemsCount = info.totalItemsCount,
                preloadEnabled = preloadEnabled,
                preloadThreshold = preloadThreshold,
            )
        }
    }
    // errorMessage 进 keys 且作 guard：加载更多失败后停住等用户点重试/下拉，不自动死循环重打。
    // 整页被过滤/广告导致 items 为空时不在界面判定到底：由 FeedViewModel 依据仓库 hasMore
    // 自动续翻，避免可见列表为空就没有触底入口而卡死。
    val hasGapPrompt = state.items.any { it is FeedItem.GapPrompt }
    LaunchedEffect(
        shouldLoadMore,
        state.isLoadingMore,
        state.isRefreshing,
        state.isEndReached,
        state.errorMessage,
        hasGapPrompt
    ) {
        if (
            shouldLoadMore &&
            state.items.isNotEmpty() &&
            state.errorMessage == null &&
            !state.isLoadingMore &&
            !state.isRefreshing &&
            !state.isEndReached &&
            // 断档提示在场时只走「点此补齐」的有界补拉，不让触底自动翻页绕过它。
            !hasGapPrompt
        ) {
            onLoadMore()
        }
    }

    // COMPOSE 发博 FAB 随列表滚动显隐：向下滚自动隐藏，上滑 / 回到顶部 / 滚到底停住时重现；
    // REFRESH / TOP 模式保持常驻，避免「回顶」按钮在用户最需要它时消失。
    val isComposeFabMode = homeFabMode.equals("COMPOSE", ignoreCase = true)
    var composeFabVisible by remember { mutableStateOf(true) }
    LaunchedEffect(listState, isComposeFabMode) {
        composeFabVisible = true
        if (!isComposeFabMode) return@LaunchedEffect
        var previousIndex = listState.firstVisibleItemIndex
        var previousOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.canScrollForward,
            )
        }.collect { (index, offset, canScrollForward) ->
            val scrolledDown = index > previousIndex ||
                (index == previousIndex && offset > previousOffset)
            val scrolledUp = index < previousIndex ||
                (index == previousIndex && offset < previousOffset)
            composeFabVisible = when {
                (index == 0 && offset == 0) || !canScrollForward -> true
                scrolledDown -> false
                scrolledUp -> true
                else -> composeFabVisible
            }
            previousIndex = index
            previousOffset = offset
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 折叠连接挂在根 Column，但用 FeedCollapseNestedScrollConnection 包一层：
                // Compose onPreScroll 是父优先，列表贴顶下拉时放行给内层 PullToRefreshBox 先出刷新圈；
                // 列表滚动途中下拉仍先展开顶栏，抬手停滚后由 nearTop 吸附收尾。
                .then(collapseNestedScroll)
                .testTag("feed_screen"),
        ) {
            // 46dp 极简顶栏：左分组标题位 + 右搜索/发博；已登录不常驻登录，
            // 不放手动刷新键（下拉刷新与首页双击回顶刷新仍保留）。
            // 视口目标（360×800dp 估算，离线不宣称真机达成）：静止
            // 800-42(状态栏)-46(顶栏)-74(50dp底栏+手势区)≈638dp(80%)；
            // 滚动顶底栏全收起后≈734dp(91%)。
            if (dualCapsuleTopBar) {
                FeedDualCapsuleTopBar(
                    title = if (showGroupSwitcher) selectedGroup.title else (topBarTitle ?: selectedGroup.title),
                    showGroupSwitcher = showGroupSwitcher,
                    hasValidSession = hasValidSession,
                    showComposeAction = !homeFabMode.equals("COMPOSE", ignoreCase = true),
                    scrollState = scrollState,
                    applyStatusBarInsets = applyStatusBarInsets,
                    onOpenDrawer = onOpenDrawer,
                    onOpenGroupSwitcher = { groupSheetExpanded = true },
                    onLoginClick = onLoginClick,
                    onSearchClick = onSearchClick,
                    onComposeClick = onComposeClick,
                )
            } else {
                RippoTopBar(
                    titleContent = {
                        if (showGroupSwitcher) {
                            Row(
                                modifier = Modifier
                                    // wrapContentWidth + fill=false：标题与 ▼ 紧贴成一体热区，
                                    // 不再把 ▼ 顶到搜索按钮旁；标题过长时仍由 maxLines+Ellipsis 截断。
                                    .wrapContentWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(
                                        onClickLabel = "切换分组",
                                        role = Role.Button,
                                    ) { groupSheetExpanded = true }
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                                    .testTag("feed_group_switcher"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = selectedGroup.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = LocalContentColor.current,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    imageVector = RippoIcons.ChevronDown,
                                    contentDescription = "切换分组",
                                    tint = LocalContentColor.current,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            Text(
                                text = topBarTitle ?: selectedGroup.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = LocalContentColor.current,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                                    .testTag("feed_group_title"),
                            )
                        }
                    },
                    modifier = Modifier.testTag("feed_top_bar"),
                    scrollState = scrollState,
                    applyStatusBarInsets = applyStatusBarInsets,
                    navigationIcon = {
                        IconButton(
                            onClick = onOpenDrawer,
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("feed_drawer_button"),
                        ) {
                            Icon(
                                imageVector = RippoIcons.Menu,
                                contentDescription = "打开侧边栏",
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                    actions = {
                        if (!hasValidSession) {
                            TextButton(
                                onClick = onLoginClick,
                                modifier = Modifier.testTag("feed_login_button"),
                            ) {
                                Text("登录")
                            }
                        }
                        IconButton(
                            onClick = onSearchClick,
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("feed_search_button"),
                        ) {
                            Icon(
                                imageVector = RippoIcons.Search,
                                contentDescription = "搜索",
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        if (!homeFabMode.equals("COMPOSE", ignoreCase = true)) {
                            IconButton(
                                onClick = onComposeClick,
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("feed_compose_button"),
                            ) {
                                Icon(
                                    imageVector = RippoIcons.Compose,
                                    contentDescription = "发博",
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    },
                )
            }

            if (headerContent != null) {
                headerContent()
            }

            if (groupSheetExpanded) {
                ModalBottomSheet(
                    onDismissRequest = { groupSheetExpanded = false },
                    sheetState = groupSheetState,
                    modifier = Modifier.testTag("feed_group_sheet"),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .testTag("feed_group_list"),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                    ) {
                        item(key = "group_sheet_title") {
                            Text(
                                text = "选择分组",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                        items(groups, key = { it.id }) { group ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .clickable(role = Role.Button) {
                                        groupSheetExpanded = false
                                        onSelectGroup(group.id)
                                    }
                                    .padding(horizontal = 8.dp)
                                    .testTag("feed_group_option_${group.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = group.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (group.id == selectedGroup.id) {
                                    Icon(
                                        imageVector = RippoIcons.Check,
                                        contentDescription = "当前分组",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("feed_pull_to_refresh"),
            ) {
                when {
                    state.items.isEmpty() && (state.isRefreshing || state.isLoadingMore) -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .semantics { contentDescription = "正在加载" }
                                .testTag("feed_loading"),
                        ) {
                            RippoShimmerListSkeleton(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
                                rows = 6,
                                showRank = false,
                                showHeat = false,
                            )
                        }
                    }

                    state.items.isEmpty() && (state.needsLogin || !hasValidSession) -> {
                        FeedMessageCard(
                            cardTestTag = "feed_login_card",
                            title = "登录后查看关注时间线",
                            body = if (state.needsLogin) {
                                "登录可能已过期，重新登录后就能继续刷你关注的人的最新微博。"
                            } else {
                                "登录后就能查看你关注的人的最新微博。"
                            },
                            primaryButtonTag = "feed_login_card_button",
                            primaryButtonText = "去登录",
                            onPrimaryClick = onLoginClick,
                            secondaryButtonTag = "feed_retry_button",
                            secondaryButtonText = "重试",
                            onSecondaryClick = onRefresh,
                        )
                    }

                    state.items.isEmpty() && state.errorMessage != null -> {
                        FeedMessageCard(
                            cardTestTag = "feed_error_card",
                            title = "暂时加载失败",
                            body = state.errorMessage,
                            primaryButtonTag = "feed_retry_button",
                            primaryButtonText = "重试",
                            onPrimaryClick = onRefresh,
                            secondaryButtonTag = "feed_login_card_button",
                            secondaryButtonText = "重新登录",
                            onSecondaryClick = onLoginClick,
                        )
                    }

                    state.items.isEmpty() -> {
                        FeedMessageCard(
                            cardTestTag = "feed_empty_state",
                            title = "暂时还没有新微博",
                            body = "关注的人发博后，这里会第一时间更新。",
                            primaryButtonTag = "feed_retry_button",
                            primaryButtonText = "刷新看看",
                            onPrimaryClick = onRefresh,
                        )
                    }

                    else -> {
                        val fabBottomPadding = if (isHomeFabVisible(homeFabMode)) {
                            FEED_HOME_FAB_BOTTOM_CLEARANCE
                        } else {
                            0.dp
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("feed_lazy_column"),
                            contentPadding = PaddingValues(bottom = fabBottomPadding),
                        ) {
                            if (state.errorMessage != null) {
                                item(key = "feed_error_banner") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 10.dp)
                                            .testTag("feed_error_banner"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = state.errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        val gapPromptItem = state.items
                                            .firstOrNull { it is FeedItem.GapPrompt } as? FeedItem.GapPrompt
                                        TextButton(
                                            onClick = {
                                                if (gapPromptItem != null && onGapPromptClick != null) {
                                                    onGapPromptClick(gapPromptItem)
                                                } else {
                                                    onRefresh()
                                                }
                                            },
                                            modifier = Modifier.testTag("feed_error_banner_retry"),
                                        ) {
                                            Text("重试")
                                        }
                                    }
                                }
                            }
                            items(
                                items = state.items,
                                key = { item ->
                                    when (item) {
                                        is FeedItem.Post -> "post_${item.post.id}"
                                        is FeedItem.LastReadDivider ->
                                            "last_read_${item.groupId}_${item.lastReadPostId}"
                                        is FeedItem.RefreshBoundary ->
                                            "refresh_boundary_${item.groupId}_${item.anchorPostId}"
                                        is FeedItem.GapPrompt ->
                                            "gap_prompt_${item.groupId}_${item.anchorPostId}"
                                    }
                                },
                            ) { item ->
                                when (item) {
                                    is FeedItem.Post -> {
                                        val basePost = item.post
                                        val likedNow = likeOverrides[basePost.id] ?: basePost.isLiked
                                        val favoriteNow = favoriteOverrides[basePost.id] ?: basePost.isFavorited
                                        // R3-3：赞/藏乐观态改由 DisplayOptions 覆盖原语表达，不再每帧 basePost.copy(...)。
                                        val displayOptions = PostCardDisplayOptions(
                                            showAbsoluteTime = showAbsoluteTime,
                                            showSourceTail = showSourceTail,
                                            isReadLater = basePost.id in readLaterIds,
                                            likedOverride = likeOverrides[basePost.id],
                                            favoritedOverride = favoriteOverrides[basePost.id],
                                            postLeftIndent = postLeftIndent,
                                            boldName = postNameBold,
                                            nameFollowsTheme = postNameFollowsTheme,
                                            showRemarkWithName = showRemarkWithName,
                                            cardStyleDivider = cardStyleDivider,
                                            avatarStyle = resolvedAvatarStyle,
                                            postCardStyle = postCardStyle,
                                            showPostActionButtons = showPostActionButtons,
                                            showPostFavoriteButton = showPostFavoriteButton,
                                            showPostNameIcons = showPostNameIcons,
                                            likeByLongPress = likeByLongPress,
                                            imageAdaptNightMode = imageAdaptNightMode,
                                            imageLoadQuality = imageLoadQuality,
                                            previewHotComments = previewHotComments,
                                            hotCommentPreviews = basePost.hotCommentPreviews,
                                            ipLocationPosition = ipLocationPosition,
                                        )
                                        PostCard(
                                            post = basePost,
                                            displayOptions = displayOptions,
                                            actions = PostCardActions(
                                                // FeedScreen 单一维护赞/藏乐观态与失败回滚，卡片不得再做本地翻转。
                                                externallyControlledInteractions = true,
                                                onLoadLongText = onLoadLongText,
                                                onOpenLongTextDetail = { onPostClick(basePost) },
                                                onAuthorClick = onAuthorClick?.let { handler ->
                                                    { _: RippoPost -> handler(basePost) }
                                                },
                                                onMentionClick = onMentionClick,
                                                onTopicClick = onTopicClick,
                                                onLinkClick = onLinkClick,
                                                onPostClick = { onPostClick(basePost) },
                                                onLikeClick = {
                                                    val attempt = likeInteractions.begin(basePost.id, likedNow)
                                                    likeOverrides[basePost.id] = !likedNow
                                                    // 传点击前有效快照（含乐观覆盖），让 host 的 !post.isLiked 得到本次目标值
                                                    onLikeClick(basePost.copy(isLiked = likedNow)) { success ->
                                                        val completion = likeInteractions.complete(
                                                            id = basePost.id,
                                                            attempt = attempt,
                                                            success = success,
                                                        )
                                                        completion.state?.let { likeOverrides[basePost.id] = it }
                                                        if (completion.showFailure) {
                                                            Toast.makeText(
                                                                context,
                                                                FEED_LIKE_FAILED_MESSAGE,
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                    }
                                                },
                                                onBookmarkClick = {
                                                    val attempt = favoriteInteractions.begin(basePost.id, favoriteNow)
                                                    favoriteOverrides[basePost.id] = !favoriteNow
                                                    onBookmarkClick(
                                                        basePost.copy(isFavorited = favoriteNow)
                                                    ) { success ->
                                                        val completion = favoriteInteractions.complete(
                                                            id = basePost.id,
                                                            attempt = attempt,
                                                            success = success,
                                                        )
                                                        completion.state?.let { favoriteOverrides[basePost.id] = it }
                                                        if (completion.showFailure) {
                                                            Toast.makeText(
                                                                context,
                                                                FEED_FAVORITE_FAILED_MESSAGE,
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                    }
                                                },
                                                onRepostClick = { onRepostClick(basePost) },
                                                onCommentClick = { onCommentClick(basePost) },
                                                onMediaClick = { mediaList, index ->
                                                    onMediaClick(basePost, mediaList, index)
                                                },
                                                onPageCardClick = { card -> onPageCardClick(basePost, card) },
                                                onQuickBlockClick = { onQuickBlockClick(basePost) },
                                                onRetweetedPostClick = onRetweetedPostClick,
                                                onToggleReadLater = onToggleReadLater,
                                            ),
                                        )
                                    }

                                    is FeedItem.LastReadDivider -> LastReadDividerRow(item = item)

                                    is FeedItem.RefreshBoundary -> RefreshBoundaryRow(
                                        item = item,
                                        onClick = {
                                            onRefreshBoundaryClick?.invoke(item)
                                            val boundaryIndex = state.items.indexOfFirst {
                                                it is FeedItem.RefreshBoundary &&
                                                    it.groupId == item.groupId &&
                                                    it.anchorPostId == item.anchorPostId
                                            }
                                            if (boundaryIndex >= 0) {
                                                val bannerOffset = if (state.errorMessage != null) 1 else 0
                                                boundaryScrollScope.launch {
                                                    listState.animateScrollToItem(
                                                        (boundaryIndex + 1 + bannerOffset).coerceAtLeast(0)
                                                    )
                                                }
                                            }
                                        },
                                    )

                                    is FeedItem.GapPrompt -> GapPromptRow(
                                        item = item,
                                        onClick = { onGapPromptClick?.invoke(item) },
                                    )
                                }
                            }
                            if (state.isLoadingMore) {
                                item(key = "feed_loading_more_row") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 20.dp)
                                            .testTag("feed_loading_more"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator()
                                    }
                                }
                            } else if (state.isEndReached) {
                                item(key = "feed_end_reached_row") {
                                    Text(
                                        text = "已经看到这里了",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 20.dp)
                                            .testTag("feed_end_reached"),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (isHomeFabVisible(homeFabMode)) {
            AnimatedVisibility(
                visible = !isComposeFabMode || composeFabVisible,
                enter = fadeIn(
                    animationSpec = tween(durationMillis = DurationBarSettle, easing = EaseChromeEnter),
                ) + scaleIn(
                    initialScale = 0.85f,
                    animationSpec = tween(durationMillis = DurationBarSettle, easing = EaseChromeEnter),
                ),
                exit = fadeOut(
                    animationSpec = tween(durationMillis = DurationBarSettle, easing = EaseChromeExit),
                ) + scaleOut(
                    targetScale = 0.85f,
                    animationSpec = tween(durationMillis = DurationBarSettle, easing = EaseChromeExit),
                ),
                modifier = Modifier
                    .align(if (fabLeft) Alignment.BottomStart else Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                FeedHomeFab(
                    mode = homeFabMode,
                    onComposeClick = onComposeClick,
                    onRefresh = onRefresh,
                    onScrollToTop = { fabScrollScope.launch { listState.animateScrollToItem(0) } },
                )
            }
        }
    }
}

/** 首页 FAB 可见时为信息流底部预留的滚动净空（48dp FAB + 16dp 边距 + 24dp 余量）。 */
internal val FEED_HOME_FAB_BOTTOM_CLEARANCE = 88.dp

internal fun isHomeFabVisible(mode: String): Boolean = when (mode.uppercase()) {
    "COMPOSE", "REFRESH", "TOP", "BACK_TO_TOP" -> true
    else -> false
}

/**
 * 信息流分页预读判定：开启 [preloadEnabled] 时提前 [preloadThreshold]（至少 1）条触发；
 * 关闭时维持列表尾部 2 条触发，确保正常滚动到底仍可翻页。
 */
internal fun feedShouldLoadMore(
    lastVisibleIndex: Int,
    totalItemsCount: Int,
    preloadEnabled: Boolean = true,
    preloadThreshold: Int = 5,
): Boolean {
    if (lastVisibleIndex < 0 || totalItemsCount <= 0) return false
    val offset = if (preloadEnabled) preloadThreshold.coerceAtLeast(1) else 2
    return lastVisibleIndex >= totalItemsCount - offset
}

/**
 * 按 id 去重；标题为「全部关注」的分组（哪怕服务端给了异 id）统一视为同一组，只保留第一条。
 */
internal fun dedupeFeedGroups(groups: List<FeedGroup>): List<FeedGroup> =
    groups.distinctBy { group ->
        if (group.title.trim() == "全部关注") DomainFeedRepository.FOLLOWING_GROUP_ID else group.id
    }

@Composable
private fun LastReadDividerRow(item: FeedItem.LastReadDivider) {
    FeedCenterDividerRow(
        label = item.label,
        modifier = Modifier.testTag("feed_last_read_divider"),
    )
}

/** 刷新后新旧内容衔接处的「上次刷到这里」：居中轻量灰字 + 两侧 0.5dp 细线，整行可点续看。 */
@Composable
private fun RefreshBoundaryRow(item: FeedItem.RefreshBoundary, onClick: () -> Unit) {
    FeedCenterDividerRow(
        label = item.label,
        modifier = Modifier
            .clickable(
                onClickLabel = "续看上次刷到的位置",
                role = Role.Button,
                onClick = onClick,
            )
            .testTag("feed_refresh_boundary"),
    )
}

/** 新旧内容仍有未加载空档时的轻量补拉提示：整行可点（≥48dp），点击触发有界补拉。 */
@Composable
private fun GapPromptRow(item: FeedItem.GapPrompt, onClick: () -> Unit) {
    FeedCenterDividerRow(
        label = item.label,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(
                onClickLabel = "补齐未加载微博",
                role = Role.Button,
                onClick = onClick,
            )
            .testTag("feed_gap_prompt"),
        textModifier = Modifier
            .testTag("feed_gap_fill_button")
            .padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun FeedCenterDividerRow(
    label: String,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = textModifier,
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

@Composable
private fun FeedMessageCard(
    cardTestTag: String = "feed_message_card",
    title: String,
    body: String,
    primaryButtonTag: String,
    primaryButtonText: String,
    onPrimaryClick: () -> Unit,
    secondaryButtonTag: String? = null,
    secondaryButtonText: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .testTag(cardTestTag),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("feed_message_title"),
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onPrimaryClick,
                modifier = Modifier.testTag(primaryButtonTag),
            ) {
                Text(primaryButtonText)
            }
            if (secondaryButtonTag != null && secondaryButtonText != null && onSecondaryClick != null) {
                TextButton(
                    onClick = onSecondaryClick,
                    modifier = Modifier.testTag(secondaryButtonTag),
                ) {
                    Text(secondaryButtonText)
                }
            }
        }
    }
}


/**
 * P2 中性双胶囊首页顶栏（V4 洁净室设计，零实时模糊）：
 * - 左胶囊：抽屉图标 + 分组名（可点击展开分组面板）；
 * - 右胶囊：可选登录态提示胶囊 + 搜索 +（非 COMPOSE FAB 模式下）发博图标，完整保留既有 testTag。
 */
@Composable
private fun FeedDualCapsuleTopBar(
    title: String,
    showGroupSwitcher: Boolean,
    hasValidSession: Boolean,
    showComposeAction: Boolean,
    scrollState: RippoScrollCollapseState?,
    applyStatusBarInsets: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenGroupSwitcher: () -> Unit,
    onLoginClick: () -> Unit,
    onSearchClick: () -> Unit,
    onComposeClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val densityTokens = LocalRippoDensity.current
    val expandedHeight = densityTokens.topBarHeight.coerceAtLeast(46.dp)
    val barHeight = scrollState?.currentHeight() ?: expandedHeight

    val outerModifier = if (applyStatusBarInsets) {
        Modifier
            .fillMaxWidth()
            .background(tokens.canvas)
            .statusBarsPadding()
            .height(barHeight)
            .clipToBounds()
    } else {
        Modifier
            .fillMaxWidth()
            .height(barHeight)
            .clipToBounds()
            .background(tokens.canvas)
    }

    Box(modifier = outerModifier.testTag("feed_dual_capsule_top_bar")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(expandedHeight)
                .graphicsLayer {
                    translationY = -(scrollState?.collapseOffsetPx ?: 0f)
                    alpha = 1f - (scrollState?.progress ?: 0f)
                }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(tokens.cardSurface)
                        .border(0.5.dp, tokens.hairline, CircleShape)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onOpenDrawer,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("feed_drawer_button"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.Menu,
                            contentDescription = "打开侧边栏",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (showGroupSwitcher) {
                        Row(
                            modifier = Modifier
                                .height(32.dp)
                                .clip(CircleShape)
                                .clickable(
                                    onClickLabel = "切换分组",
                                    role = Role.Button,
                                    onClick = onOpenGroupSwitcher,
                                )
                                .padding(start = 4.dp, end = 8.dp)
                                .testTag("feed_group_switcher"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = RippoIcons.ChevronDown,
                                contentDescription = "切换分组",
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(start = 4.dp, end = 10.dp)
                                .testTag("feed_group_title"),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(tokens.cardSurface)
                    .border(0.5.dp, tokens.hairline, CircleShape)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!hasValidSession) {
                    Box(
                        modifier = Modifier
                            .height(28.dp)
                            .clip(CircleShape)
                            .background(tokens.accentSoft)
                            .clickable(
                                onClickLabel = "登录",
                                role = Role.Button,
                                onClick = onLoginClick,
                            )
                            .padding(horizontal = 10.dp)
                            .testTag("feed_login_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "登录",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.accent,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                IconButton(
                    onClick = onSearchClick,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("feed_search_button"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Search,
                        contentDescription = "搜索",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (showComposeAction) {
                    IconButton(
                        onClick = onComposeClick,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("feed_compose_button"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.Compose,
                            contentDescription = "发博",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * W5E-2 首页可选 FAB（homeFabMode：COMPOSE 发微博 / REFRESH 刷新 / TOP|BACK_TO_TOP 回顶 / HIDDEN 隐藏）。
 * 默认 HIDDEN（V4 单发博入口：默认用顶栏发博图标，选 COMPOSE 时自动隐藏顶栏发博图标）；fabLeft=true 时贴左下。
 */
@Composable
private fun FeedHomeFab(
    mode: String,
    onComposeClick: () -> Unit,
    onRefresh: () -> Unit,
    onScrollToTop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val normalized = mode.uppercase()
    val action: (() -> Unit)? = when (normalized) {
        "COMPOSE" -> onComposeClick
        "REFRESH" -> onRefresh
        "TOP", "BACK_TO_TOP" -> onScrollToTop
        else -> null
    }
    if (action == null) return
    val icon = when (normalized) {
        "COMPOSE" -> RippoIcons.Compose
        "REFRESH" -> RippoIcons.Refresh
        else -> RippoIcons.ChevronDown
    }
    val description = when (normalized) {
        "COMPOSE" -> "发微博"
        "REFRESH" -> "刷新"
        else -> "回顶"
    }
    val tokens = LocalRippoThemeTokens.current
    val accentTokens = LocalRippoAccentTokens.current
    FloatingActionButton(
        onClick = action,
        modifier = modifier
            .size(48.dp)
            .testTag("feed_home_fab"),
        shape = CircleShape,
        containerColor = tokens.accent,
        contentColor = accentTokens.onAccent,
        elevation = FloatingActionButtonDefaults.elevation(
            defaultElevation = 2.dp,
            pressedElevation = 4.dp,
            focusedElevation = 2.dp,
            hoveredElevation = 3.dp,
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = if (normalized == "TOP" || normalized == "BACK_TO_TOP") {
                Modifier
                    .size(22.dp)
                    .graphicsLayer { rotationZ = 180f }
            } else {
                Modifier.size(22.dp)
            },
        )
    }
}

/**
 * R3-3：折叠顶栏与下拉刷新的嵌套滚动协作连接（挂在 FeedScreen 根 Column 的 nestedScroll 上）。
 *
 * Compose 嵌套滚动的 onPreScroll 是父优先：顶栏收起态下在列表顶部下拉时，原实现里
 * RippoScrollCollapseState 会先吃掉最多 46dp 去展开顶栏，PullToRefreshBox 只拿到余量，
 * 出现一次「先抽顶栏、再出刷新圈」的位移抢夺。
 *
 * 这里在「列表已贴顶 + 下拉（available.y > 0）」时直接放行下拉增量给内层 PullToRefreshBox，
 * 让刷新圈立即出现；同时标记 nearTop 并推进滚动活动版本，抬手停滚 200ms 后由
 * RippoScrollCollapseState 的停滚吸附把顶栏展开。列表滚动途中（未贴顶）的下拉与任何上滑折叠
 * 仍原样委托给 RippoScrollCollapseState。
 */
internal class FeedCollapseNestedScrollConnection(
    private val scrollState: RippoScrollCollapseState,
    private val listState: LazyListState,
) : NestedScrollConnection {

    private fun isListAtTop(): Boolean =
        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y > 0f && isListAtTop()) {
            scrollState.nearTop = true
            // available.y == 0 只推进 scrollActivityVersion（不产生位移），停滚后按 nearTop 吸附展开顶栏。
            scrollState.nestedScrollConnection.onPreScroll(Offset.Zero, source)
            return Offset.Zero
        }
        return scrollState.nestedScrollConnection.onPreScroll(available, source)
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = scrollState.nestedScrollConnection.onPostScroll(consumed, available, source)
}
