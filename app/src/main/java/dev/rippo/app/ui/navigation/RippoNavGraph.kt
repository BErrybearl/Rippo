package dev.rippo.app.ui.navigation

import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.rippo.app.BuildConfig
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.network.isWifiConnected
import dev.rippo.app.core.network.shouldAutoPlayMedia
import dev.rippo.app.core.designsystem.rememberRippoScrollCollapseState
import dev.rippo.app.core.designsystem.RippoAvatarStyle
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.InMemorySampleFeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.mainTabLogicalKey
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.core.theme.DurationImageZoom
import dev.rippo.app.core.theme.DurationSheetEnter
import dev.rippo.app.core.theme.DurationSheetExit
import dev.rippo.app.core.theme.DurationSlide
import dev.rippo.app.core.theme.DurationTabFade
import dev.rippo.app.core.theme.EaseSlide
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.SpringBackCancel
import dev.rippo.app.core.theme.rippoNavContentKey
import dev.rippo.app.core.theme.rippoRouteContentZIndex
import dev.rippo.app.core.theme.rippoRouteTransitionAnimated
import dev.rippo.app.core.theme.motionDuration
import dev.rippo.app.core.theme.rippoAccentPaletteByName
import dev.rippo.app.core.theme.routeScrimAlpha
import dev.rippo.app.core.theme.shouldApplyPredictiveBackTransform
import dev.rippo.app.core.theme.shouldResetPredictiveBackInFinally
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.data.local.SessionStatus
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.data.media.UploadQuality
import dev.rippo.app.data.repo.BackupImportResult
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.data.repo.RippoDraft
import dev.rippo.app.data.repo.FeedRepository as DomainFeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.ui.auth.LoginScreen
import dev.rippo.app.ui.auth.LoginSubmitOutcome
import dev.rippo.app.ui.auth.AsyncCleanupGate
import dev.rippo.app.data.api.WeiboLoginVerificationException
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.HeartbeatResult
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.PostEditVersion
import dev.rippo.app.ui.compose.ComposeCallbacks
import dev.rippo.app.ui.compose.ComposeMediaItem
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposePostScreen
import dev.rippo.app.ui.compose.ComposeUiState
import dev.rippo.app.ui.compose.ComposeVisibility
import dev.rippo.app.ui.detail.EditHistoryScreen
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.detail.DetailTab
import dev.rippo.app.ui.detail.CommentImageDisplay
import dev.rippo.app.ui.discover.DiscoverCallbacks
import dev.rippo.app.ui.discover.DiscoverScreen
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.feed.GroupCapsuleBar
import dev.rippo.app.ui.media.ImageViewerScreen
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.media.VideoPlayerCallbacks
import dev.rippo.app.ui.media.VideoPlayerScreen
import dev.rippo.app.ui.media.VideoPlayerUiState
import dev.rippo.app.ui.media.VideoQuality
import dev.rippo.app.ui.message.ChatThreadRoute
import dev.rippo.app.ui.message.MessageCallbacks
import dev.rippo.app.ui.message.MessageCategoryScreen
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageScreen
import dev.rippo.app.ui.profile.DraftsRoute
import dev.rippo.app.ui.profile.FavoritesRoute
import dev.rippo.app.ui.profile.FollowListRoute
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.ProfileCallbacks
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.UserProfileRoute
import dev.rippo.app.ui.profile.BrowseHistoryScreen
import dev.rippo.app.ui.profile.ReadLaterScreen
import dev.rippo.app.ui.profile.LocalVisitedProfileItem
import dev.rippo.app.ui.profile.VisitorRecordRoute
import dev.rippo.app.ui.profile.profileDisplayName
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dev.rippo.app.ui.settings.AppearanceSettingsScreen
import dev.rippo.app.ui.settings.AccountSettingsItem
import dev.rippo.app.ui.settings.AccountSettingsScreen
import dev.rippo.app.ui.settings.ChangelogScreen
import dev.rippo.app.ui.settings.BasicSettingsScreen
import dev.rippo.app.ui.settings.BasicSettingsUiState
import dev.rippo.app.ui.settings.FilterCenterScreen
import dev.rippo.app.ui.settings.HomeTabReselectAction
import dev.rippo.app.ui.settings.RippoNightBackground
import dev.rippo.app.ui.settings.MediaAndDataSettingsScreen
import dev.rippo.app.ui.settings.NavigationSettingsScreen
import dev.rippo.app.ui.settings.NightThemeOption
import dev.rippo.app.ui.settings.PredictiveBackMode
import dev.rippo.app.ui.settings.ReadingHabitsScreen
import dev.rippo.app.ui.settings.ReadingHabitsUiState
import dev.rippo.app.ui.settings.SettingsCategory
import dev.rippo.app.ui.settings.SettingsHomeScreen
import dev.rippo.app.ui.settings.ThemeStyleScreen
import dev.rippo.app.ui.settings.ThemeStyleScreenState
import dev.rippo.app.ui.topic.SuperTopicFeedRoute
import dev.rippo.app.ui.web.ExternalBrowserLauncher
import dev.rippo.app.ui.web.InAppBrowserScreen
import dev.rippo.app.ui.viewmodel.BackupUiStatus
import dev.rippo.app.ui.viewmodel.ComposeDraftStore
import dev.rippo.app.ui.viewmodel.ComposePublisher
import dev.rippo.app.ui.viewmodel.ComposeSubmitStatus
import dev.rippo.app.ui.viewmodel.ComposeViewModel
import dev.rippo.app.ui.viewmodel.DetailViewModel
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.FollowListViewModel
import dev.rippo.app.ui.viewmodel.resolveHomeTimelineCount
import dev.rippo.app.ui.viewmodel.GroupFeedPageState
import dev.rippo.app.ui.viewmodel.FilterViewModel
import dev.rippo.app.ui.viewmodel.InMemoryMessageLocalStore
import dev.rippo.app.ui.viewmodel.MessageViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import dev.rippo.app.ui.viewmodel.SessionValidityOutcome
import dev.rippo.app.ui.viewmodel.SharedPreferencesMessageLocalStore
import dev.rippo.app.ui.viewmodel.SuperTopicFeedViewModel
import dev.rippo.app.ui.viewmodel.UserProfileViewModel
import dev.rippo.app.ui.viewmodel.WeiboFollowListDataSource
import dev.rippo.app.ui.viewmodel.WeiboSuperTopicFeedDataSource
import dev.rippo.app.ui.viewmodel.WeiboUserProfileDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface RippoRoute {
    data object MainTabs : RippoRoute
    data object Login : RippoRoute
    /**
     * V5 Wave 6D：[focusComments] = 卡片评论图标入口，进入后直接定位评论区。
     * P1-4：[targetCommentId] = 通知点击入口，进入后定位并短暂高亮该评论。
     */
    data class PostDetail(
        val post: RippoPost,
        val focusComments: Boolean = false,
        val targetCommentId: String? = null,
    ) : RippoRoute
    /** P2：微博编辑记录（Myers Diff）二级页。 */
    data class EditHistory(val postId: String) : RippoRoute
    data class Compose(
        val mode: ComposeMode = ComposeMode.NEW_POST,
        val targetPost: RippoPost? = null,
        val draft: RippoDraft? = null,
    ) : RippoRoute

    data class ImageViewer(
        val mediaList: List<RippoMedia>,
        val initialIndex: Int,
        val source: ImageViewerSource,
    ) : RippoRoute

    data class VideoPlayer(
        val media: RippoMedia,
        val title: String,
    ) : RippoRoute

    data object SettingsHome : RippoRoute
    data class SettingsSection(val category: SettingsCategory) : RippoRoute
    /** W5E-1「主题风格」独立页（侧栏与设置双入口）。 */
    data object ThemeStyle : RippoRoute
    /** W5D-2「基本设置」子页。 */
    data object BasicSettings : RippoRoute
    /** W5D-2「阅读习惯」子页。 */
    data object ReadingHabits : RippoRoute
    /** W5C-3 消息分类二级页（@我 / 评论 / 赞）。 */
    data class MessageCategory(val category: dev.rippo.app.ui.message.MessageCategory) : RippoRoute
    data class DiscoverSearch(val query: String) : RippoRoute
    /** W5C-1/W5C-2：二级「发现」页（复用 DiscoverScreen + DiscoverViewModel，带返回顶栏）。 */
    data class Discover(val initialTab: DiscoverTab = DiscoverTab.HOT_SEARCH) : RippoRoute
    data object BrowseHistory : RippoRoute
    data object ReadLater : RippoRoute
    data object VisitorRecord : RippoRoute
    data object DrawerMenuCustomize : RippoRoute
    data class ChatThread(
        val peerUid: String,
        val peerName: String,
        val isGroup: Boolean = false,
    ) : RippoRoute
    data object Favorites : RippoRoute
    data object Drafts : RippoRoute
    data class UserProfile(val uid: String? = null, val screenName: String? = null) : RippoRoute
    data class FollowList(
        val uid: String,
        val screenName: String = "",
        val isFollowers: Boolean = false,
        val expectedTotalCount: Int? = null,
    ) : RippoRoute
    data class SuperTopicFeed(val containerId: String? = null, val topicName: String) : RippoRoute
    /** W5E-3 内置浏览器（外链由该页加载）。 */
    data class InAppBrowser(val url: String) : RippoRoute
    /** W5E-3 历史版本（更新日志）页。 */
    data object Changelog : RippoRoute
}

/** W5B-2 根路由过渡的页面类别：决定 Push / Pop 的过渡形态。 */
private enum class RippoRouteMotionKind { Root, Standard, Modal, Media }

private fun RippoRoute.motionKind(): RippoRouteMotionKind = when (this) {
    RippoRoute.MainTabs -> RippoRouteMotionKind.Root
    RippoRoute.Login, is RippoRoute.Compose -> RippoRouteMotionKind.Modal
    is RippoRoute.ImageViewer, is RippoRoute.VideoPlayer -> RippoRouteMotionKind.Media
    else -> RippoRouteMotionKind.Standard
}

/**
 * 根路由栈一次快照：depth 判 Push / Pop，generation 为栈项稳定 id（用于 contentKey/保存态），
 * transitionToken 每次导航递增（用于识别预测性返回提交后的那次 pop）。
 */
private data class RippoNavFrame(
    val route: RippoRoute,
    val depth: Int,
    /** 路由栈项的稳定 id：进出二级页时 contentKey 不变，保存态才能恢复；新入栈分配新 id。 */
    val generation: Int,
    /** 每次 push/pop 递增，仅用于识别预测性返回提交后的那次 pop（免二次动画）。 */
    val transitionToken: Int,
    /** depth >= 2 时根部直接覆盖层（routeStack[1]）是否为 Standard，供常驻 MainTabs 驱动视差与轻遮罩。 */
    val rootOverlayIsStandard: Boolean = false,
)

/**
 * W6E：单个详情路由项的会话状态。离开详情进图片查看器时路由项仍在栈内，回来后复用同一
 * ViewModel / 滚动位置 / 页签 / 评论加载态，避免重建后评论为空把列表位置 clamp 回顶部。
 */
private class PostDetailRouteState(
    val viewModel: DetailViewModel,
) {
    val selectedTab = mutableStateOf(DetailTab.COMMENTS)
    val commentsLoadFailure = mutableStateOf<OnlineFailureKind?>(null)
    val commentsReloadToken = mutableIntStateOf(0)
    val refreshing = mutableStateOf(false)
    /** 已完成的评论加载 token；回来时同 token 不重复请求/不切到错误态。 */
    var loadedToken: Int = -1
    val singleListState = LazyListState()
    val tabListStates: Map<DetailTab, LazyListState> =
        DetailTab.entries.associateWith { LazyListState() }
}

/** 退出博文返回用户主页 / 关注列表 / 超话时复用同一 ViewModel 与滚动状态，消除闪加载页与回顶。 */
private class UserProfileRouteState(
    val viewModel: UserProfileViewModel,
    val listState: LazyListState = LazyListState(),
)

private class FollowListRouteState(
    val viewModel: FollowListViewModel,
    val listState: LazyListState = LazyListState(),
)

private class SuperTopicRouteState(
    val viewModel: SuperTopicFeedViewModel,
    val listState: LazyListState = LazyListState(),
)

internal const val HOME_TOP_OFFSET_THRESHOLD_PX = 8
internal const val HOME_REFRESH_DEDUP_WINDOW_MS = 400L

internal data class HomeReselectPlan(
    val shouldRefresh: Boolean,
    val shouldScrollToTop: Boolean,
    val shouldResetCollapse: Boolean,
)

/**
 * 首页底栏（左1）重击决策：
 * - 不在顶部时优先平滑回顶并展开折叠栏（仅当偏好显式为 REFRESH 时顺带刷新）；
 * - 已在顶部时立即刷新；
 * - 双击手势遵循 doubleTapHomeRefresh 开关，并配合 [shouldFireDedupedRefresh] 去重。
 */
internal fun resolveHomeReselectPlan(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    homeTabReselectAction: String,
    fromDoubleTap: Boolean = false,
    doubleTapHomeRefresh: Boolean = true,
): HomeReselectPlan {
    val isAtTop = firstVisibleItemIndex == 0 &&
        firstVisibleItemScrollOffset <= HOME_TOP_OFFSET_THRESHOLD_PX
    if (fromDoubleTap) {
        return HomeReselectPlan(
            shouldRefresh = doubleTapHomeRefresh,
            shouldScrollToTop = !isAtTop,
            shouldResetCollapse = !isAtTop,
        )
    }
    return HomeReselectPlan(
        shouldRefresh = isAtTop || homeTabReselectAction == "REFRESH",
        shouldScrollToTop = !isAtTop,
        shouldResetCollapse = !isAtTop,
    )
}

internal fun shouldFireDedupedRefresh(
    lastTriggerMs: Long,
    nowMs: Long,
    windowMs: Long = HOME_REFRESH_DEDUP_WINDOW_MS,
): Boolean = lastTriggerMs <= 0L || (nowMs - lastTriggerMs) >= windowMs

/** 将各主 Tab 的回顶计数与消费端 rememberSaveable 对齐，防止重建后计数归零吞掉点击。 */
internal val SCROLL_TO_TOP_TRIGGERS_SAVER = listSaver<SnapshotStateMap<UiBottomTab, Int>, Int>(
    save = { map -> UiBottomTab.entries.map { map[it] ?: 0 } },
    restore = { saved ->
        mutableStateMapOf<UiBottomTab, Int>().apply {
            UiBottomTab.entries.forEachIndexed { index, tab ->
                val count = saved.getOrNull(index) ?: 0
                if (count > 0) put(tab, count)
            }
        }
    },
)

/** 标准二级页底层视差位移比例（占屏宽，负值 = 左移）。 */
private const val ROUTE_PARALLAX_FRACTION = -0.25f

/**
 * W5B-2 根路由过渡 ContentTransform。
 *
 * - 标准二级页 Push：新页右侧滑入，底层 -25% 视差左移（遮罩由内容层的 animateFloat 驱动
 *   0→主题峰值：浅色 0.10 / 深色 0.26）；Pop 镜像反向。
 * - 模态页：底部上滑 280ms + 淡入 / 下滑 240ms + 淡出。
 * - 媒体查看页：0.92f→1.0f 缩放 + 淡入 / 反向缩放淡出。
 * - 动效关闭（motionDuration 为 0）或预测性返回提交的 pop：EnterTransition.None / ExitTransition.None。
 */
private fun rippoNavContentTransform(
    push: Boolean,
    topKind: RippoRouteMotionKind,
    motionEnabled: Boolean,
    isPredictiveCommit: Boolean,
    skipExitMotion: Boolean,
    slideDurationMs: Int,
    sheetEnterDurationMs: Int,
    sheetExitDurationMs: Int,
    mediaDurationMs: Int,
): ContentTransform {
    if (!rippoRouteTransitionAnimated(motionEnabled, isPredictiveCommit, skipExitMotion)) {
        return EnterTransition.None togetherWith ExitTransition.None
    }
    return when (topKind) {
        RippoRouteMotionKind.Standard -> if (push) {
            slideInHorizontally(tween(slideDurationMs, easing = EaseSlide)) { it } togetherWith
                slideOutHorizontally(tween(slideDurationMs, easing = EaseSlide)) {
                    (it * ROUTE_PARALLAX_FRACTION).toInt()
                }
        } else {
            slideInHorizontally(tween(slideDurationMs, easing = EaseSlide)) {
                (it * ROUTE_PARALLAX_FRACTION).toInt()
            } togetherWith slideOutHorizontally(tween(slideDurationMs, easing = EaseSlide)) { it }
        }

        RippoRouteMotionKind.Modal -> if (push) {
            (fadeIn(tween(sheetEnterDurationMs, easing = EaseSlide)) +
                slideInVertically(tween(sheetEnterDurationMs, easing = EaseSlide)) { it }) togetherWith
                fadeOut(tween(sheetEnterDurationMs, easing = EaseSlide))
        } else {
            fadeIn(tween(sheetExitDurationMs, easing = EaseSlide)) togetherWith
                (fadeOut(tween(sheetExitDurationMs, easing = EaseSlide)) +
                    slideOutVertically(tween(sheetExitDurationMs, easing = EaseSlide)) { it })
        }

        RippoRouteMotionKind.Media -> if (push) {
            (fadeIn(tween(mediaDurationMs, easing = EaseSlide)) +
                scaleIn(tween(mediaDurationMs, easing = EaseSlide), initialScale = 0.92f)) togetherWith
                fadeOut(tween(mediaDurationMs, easing = EaseSlide))
        } else {
            // 返回页已在退场看图页下方保持完全不透明，避免从黑底/半透明淡入闪一下。
            EnterTransition.None togetherWith
                (fadeOut(tween(mediaDurationMs, easing = EaseSlide)) +
                    scaleOut(tween(mediaDurationMs, easing = EaseSlide), targetScale = 0.92f))
        }

        RippoRouteMotionKind.Root -> fadeIn(
            tween(slideDurationMs, easing = EaseSlide)
        ) togetherWith fadeOut(tween(slideDurationMs, easing = EaseSlide))
    }
}

/** 媒体点击后的统一落点：视频单开，图片/动图/实况进图集（过滤视频并校正下标）。 */
internal data class MediaOpenTarget(
    val video: RippoMedia? = null,
    val viewerList: List<RippoMedia> = emptyList(),
    val viewerIndex: Int = 0,
    val source: ImageViewerSource = ImageViewerSource.FEED,
)

internal fun resolveMediaOpenTarget(
    post: RippoPost,
    clickedList: List<RippoMedia>,
    index: Int,
): MediaOpenTarget {
    val clicked = clickedList.getOrNull(index)
    if (clicked?.type == MediaType.VIDEO) {
        return MediaOpenTarget(video = clicked)
    }
    val viewerList = clickedList.filter { it.type != MediaType.VIDEO }
    val viewerIndex = if (clicked != null) {
        viewerList.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
    } else {
        0
    }
    return MediaOpenTarget(
        viewerList = viewerList,
        viewerIndex = viewerIndex,
        source = if (post.retweetedPost != null && post.media.isEmpty()) {
            ImageViewerSource.REPOST
        } else {
            ImageViewerSource.FEED
        },
    )
}

/** 统一走 [OnlineFailureKind.fromThrowable] 归因（OnlineException/WeiboApiException/IO 等 7 类映射）。 */
internal fun onlineFailureKindOf(error: Throwable): OnlineFailureKind =
    OnlineFailureKind.fromThrowable(error)

/** pageCard 外链：仅放行 http/https（复用富文本安全链接规则，拒绝控制字符/空白/反斜杠与其他 scheme）。 */
internal fun pageCardExternalUrl(pageUrl: String): String? =
    WeiboRichTextParser.safeHttpUrlOrNull(pageUrl)

/** V6.4：直链图片（「查看图片」等）解析为看图器媒体项；非图片直链返回 null。 */
internal fun directImageMediaOrNull(link: String): RippoMedia? {
    val trimmed = link.trim()
    if (!WeiboRichTextParser.isDirectImageUrl(trimmed)) return null
    val url = when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.removePrefix(trimmed.substring(0, 7))
        else -> trimmed
    }
    val type = if (url.substringBefore('?').substringBefore('#').contains(".gif", ignoreCase = true)) {
        MediaType.GIF
    } else {
        MediaType.IMAGE
    }
    return RippoMedia(
        id = "inline_image_${url.hashCode()}",
        type = type,
        thumbnailUrl = url,
        originalUrl = url,
    )
}

/** 把 RippoPreferencesState.defaultVideoQuality 的 enum name 解析为 VideoQuality；未知值容错回退 HD。 */
internal fun videoQualityFromName(raw: String): VideoQuality =
    VideoQuality.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: VideoQuality.HD

/** 把 RippoPreferencesState.displayCommentImages 的字符串解析为 CommentImageDisplay；未知值回退 FOLLOW_POST。 */
internal fun commentImageDisplayFromName(raw: String): CommentImageDisplay =
    CommentImageDisplay.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
        ?: CommentImageDisplay.FOLLOW_POST

/** 把 RippoPreferencesState.postAvatarStyle 的字符串解析为 RippoAvatarStyle；未知值回退 CIRCLE。 */
internal fun rippoAvatarStyleFromName(raw: String): RippoAvatarStyle =
    RippoAvatarStyle.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
        ?: RippoAvatarStyle.CIRCLE

@Composable
fun RippoMainShell(
    repository: FeedRepository = remember { InMemorySampleFeedRepository() },
    themeMode: UiThemeMode = UiThemeMode.SYSTEM,
    densityMode: UiDensityMode = UiDensityMode.COMPACT,
    visibleTabs: List<UiBottomTab> = listOf(
        UiBottomTab.HOME,
        UiBottomTab.GROUPS,
        UiBottomTab.MESSAGE,
    ),
    onThemeChange: (UiThemeMode) -> Unit = {},
    onDensityChange: (UiDensityMode) -> Unit = {},
    onVisibleTabsChange: (List<UiBottomTab>) -> Unit = {},
    onCookieSubmitted: (String) -> Unit = {},
    container: RippoContainer? = null,
    preferences: RippoPreferences = RippoPreferences(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // R1-6：会话状态唯一读口 —— 组合只读内存快照（不再每次组合/点击穿透 AndroidKeyStore）；
    // 事件回调里用 currentSessionSnapshot() 取实时值，避免点击闭包持有过期快照。
    val cookieStore = container?.cookieStore
    val sessionFlow = remember(cookieStore) {
        cookieStore?.sessionSnapshotFlow ?: MutableStateFlow(SessionSnapshot())
    }
    val sessionSnapshot by sessionFlow.collectAsStateWithLifecycle()
    // 显式读取加载结果（已缓存，不重复解密）：区分「从未登录/已退出」与「本地凭据解密失败」。
    val sessionStatus = cookieStore?.sessionStatus() ?: SessionStatus.ABSENT
    fun currentSessionSnapshot(): SessionSnapshot =
        cookieStore?.sessionSnapshotFlow?.value ?: SessionSnapshot()
    var isWifi by remember(context) { mutableStateOf(isWifiConnected(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isWifi = isWifiConnected(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val allowAutoPlayMedia = shouldAutoPlayMedia(preferences.state.autoPlayMediaMode, isWifi)
    val externalBrowserToolbarColor = MaterialTheme.colorScheme.surface.toArgb()
    val scope = rememberCoroutineScope()
    val latestPrefs by rememberUpdatedState(preferences)
    // W5D-2：偏好 → 容器内非 Compose 组件的同步（每次偏好变化后生效）。
    LaunchedEffect(container, preferences.state.preventDuplicateImageSave) {
        container?.mediaDownloadManager?.preventDuplicateSave =
            preferences.state.preventDuplicateImageSave
    }
    LaunchedEffect(container, preferences.state.showRecentlyLiked) {
        container?.showRecentlyLiked = preferences.state.showRecentlyLiked
    }
    // W5E-3：图片 / 视频保存相对路径 → MediaDownloadManager。
    LaunchedEffect(container, preferences.state.imageSavePath, preferences.state.videoSavePath) {
        container?.mediaDownloadManager?.updateSavePaths(
            preferences.state.imageSavePath,
            preferences.state.videoSavePath,
        )
    }
    // 顶栏与底栏共用同一折叠状态：Feed 列表滚动时同步收起、反向滚动同步回弹。
    // keepTitleOnScroll=true 时顶栏不接滚动折叠；hideNavBarOnScroll=false 时底栏不接滚动折叠。
    // 兼容旧偏好：若 autoHideTopBar=false，则两栏仍保持常驻展开。
    val feedScrollCollapseState = rememberRippoScrollCollapseState()
    val topBarScrollCollapseState =
        if (latestPrefs.state.autoHideTopBar && !latestPrefs.state.keepTitleOnScroll) {
            feedScrollCollapseState
        } else {
            null
        }
    val bottomBarScrollCollapseState =
        if (latestPrefs.state.autoHideTopBar && latestPrefs.state.hideNavBarOnScroll) {
            feedScrollCollapseState
        } else {
            null
        }

    val initialTab = remember(visibleTabs) {
        val preferred = preferences.state.startupTab.toUiBottomTab()
        if (preferred in visibleTabs) preferred else visibleTabs.firstOrNull() ?: UiBottomTab.HOME
    }
    // W5C-2：当前主 Tab 用 rememberSaveable 持久化（UiBottomTab 枚举即逻辑 key，不依赖页下标）。
    var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
    LaunchedEffect(visibleTabs) {
        if (selectedTab !in visibleTabs) {
            selectedTab = visibleTabs.firstOrNull() ?: UiBottomTab.HOME
        }
    }
    // 离开首页或关闭自动隐藏时复位：其它标签页底栏必须可达，不能被首页折叠状态藏住。
    LaunchedEffect(selectedTab, topBarScrollCollapseState, bottomBarScrollCollapseState) {
        if (selectedTab != UiBottomTab.HOME ||
            (topBarScrollCollapseState == null && bottomBarScrollCollapseState == null)
        ) {
            feedScrollCollapseState.reset()
        }
    }

    val routeStack = remember { mutableStateListOf<RippoRoute>(RippoRoute.MainTabs) }
    // W6E：每个栈项一个稳定 entryId（MainTabs=0，新 push 递增），与过渡 token 分离。
    // 返回栈内已有页面时 contentKey 不变，AnimatedContent 才能复用保存态；新页面仍用新 key。
    val routeEntryIds = remember { mutableStateListOf(0) }
    var nextRouteEntryId by remember { mutableIntStateOf(1) }
    val currentRoute = routeStack.lastOrNull() ?: RippoRoute.MainTabs
    // V6.6 #6：将栈顶 ImageViewer 从 navFrame / AnimatedContent 剥离为透明覆盖层，
    // 打开/关闭看图器永不触发底层 MainTabs/PostDetail 卸载重建，零黑闪播放 190/180ms 缩放动画。
    val activeImageViewerRoute = routeStack.lastOrNull() as? RippoRoute.ImageViewer
    val activeImageViewerEntryId =
        if (activeImageViewerRoute != null) routeEntryIds.lastOrNull() ?: -1 else -1
    val baseStackEndIndex =
        if (activeImageViewerRoute != null) routeStack.lastIndex else routeStack.size
    val baseCurrentRoute = routeStack.getOrNull(baseStackEndIndex - 1) ?: RippoRoute.MainTabs
    val baseEntryId = routeEntryIds.getOrNull(baseStackEndIndex - 1) ?: 0
    val baseDepth = baseStackEndIndex.coerceAtLeast(1)
    // 进详情/登录等页面时路由子树会整体离开组合；按 entryId 用 SaveableStateHolder 保缓存
    // rememberSaveable（滚动位置、草稿等），返回同一栈项时恢复；pop 时清理被移除项。
    val saveableStateHolder = rememberSaveableStateHolder()
    val detailRouteStates = remember { mutableMapOf<Int, PostDetailRouteState>() }
    val userProfileRouteStates = remember { mutableMapOf<Int, UserProfileRouteState>() }
    val followListRouteStates = remember { mutableMapOf<Int, FollowListRouteState>() }
    val superTopicRouteStates = remember { mutableMapOf<Int, SuperTopicRouteState>() }
    // W6E：首页/分组的列表状态提升到路由内容之外，往返二级页以及预测性返回底层预览都共享同一位置。
    val feedHomeListState = rememberLazyListState()
    val feedGroupsListState = rememberLazyListState()
    // W5B-2：routeStack 仍是唯一的内存路由源。navGeneration 每次 push/pop 递增作为过渡 token，
    // lastNavWasPush 供过渡 Spec 判 Push / Pop。
    var navGeneration by remember { mutableIntStateOf(0) }
    var lastNavWasPush by remember { mutableStateOf(true) }
    var lastNavMotionKind by remember { mutableStateOf(RippoRouteMotionKind.Root) }
    var predictiveCommittedGeneration by remember { mutableIntStateOf(-1) }
    var skipExitMotionGeneration by remember { mutableIntStateOf(-1) }
    fun pushRoute(route: RippoRoute) {
        lastNavWasPush = true
        lastNavMotionKind = route.motionKind()
        val entryId = nextRouteEntryId
        nextRouteEntryId += 1
        routeStack.add(route)
        routeEntryIds.add(entryId)
        navGeneration += 1
    }

    fun popRoute(skipExitMotion: Boolean = false) {
        if (routeStack.size > 1) {
            lastNavWasPush = false
            lastNavMotionKind = routeStack.last().motionKind()
            val poppedEntryId = routeEntryIds.removeAt(routeEntryIds.lastIndex)
            routeStack.removeAt(routeStack.lastIndex)
            detailRouteStates.remove(poppedEntryId)
            userProfileRouteStates.remove(poppedEntryId)
            followListRouteStates.remove(poppedEntryId)
            superTopicRouteStates.remove(poppedEntryId)
            saveableStateHolder.removeState(poppedEntryId)
            val nextGeneration = navGeneration + 1
            if (skipExitMotion) {
                skipExitMotionGeneration = nextGeneration
            }
            navGeneration = nextGeneration
        }
    }

    // W6E：登录成功/切换账号会改变评论权限与可见评论；让栈内详情缓存失效，
    // 返回同一 detail entry 时自动重拉评论并清掉旧 NEED_LOGIN 等错误态。
    // 普通看图/二级页返回不调用，保持已加载结果与阅读位置不动。
    fun invalidatePostDetailCommentsForSessionChange() {
        detailRouteStates.values.forEach { state ->
            state.loadedToken = -1
            state.commentsReloadToken.intValue = state.commentsReloadToken.intValue + 1
            state.commentsLoadFailure.value = null
        }
    }

    // 全站动效速度缩放 × 系统 ANIMATOR_DURATION_SCALE：motionDuration 返回 0 = 关闭动效，
    // 此时过渡直接 EnterTransition.None / ExitTransition.None（绝不把 0 传给 tween）。
    val routeMotionSpeedScale = preferences.state.animationSpeedScale
    val routeSystemAnimationScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
    }
    val slideDurationMs = motionDuration(DurationSlide, routeMotionSpeedScale, routeSystemAnimationScale)
    val tabFadeDurationMs = motionDuration(DurationTabFade, routeMotionSpeedScale, routeSystemAnimationScale)
    val sheetEnterDurationMs = motionDuration(DurationSheetEnter, routeMotionSpeedScale, routeSystemAnimationScale)
    val sheetExitDurationMs = motionDuration(DurationSheetExit, routeMotionSpeedScale, routeSystemAnimationScale)
    val mediaDurationMs = motionDuration(DurationImageZoom, routeMotionSpeedScale, routeSystemAnimationScale)
    val routeMotionEnabled = slideDurationMs > 0

    // W5B-2 预测性返回（Android 14+）：event.progress 只写进 graphicsLayer（不重组）——
    // 顶页右移 + 底层 -25% 视差回位 + 遮罩衰减；取消用 SpringBackCancel 回位，
    // 提交从当前进度续播到 1f 后 pop（该次 pop 的 AnimatedContent 过渡返回 None，免二次播放）。
    val predictiveBackProgress = remember { Animatable(0f) }
    var predictiveBackUnderlay by remember { mutableStateOf<RippoNavFrame?>(null) }
    var dragDismissUnderlay by remember { mutableStateOf<RippoNavFrame?>(null) }
    var predictiveBackTopEntryId by remember { mutableIntStateOf(-1) }
    val predictiveBackEnabled = preferences.state.predictiveBackEnabled
    val predictiveBackDirection = preferences.state.predictiveBackDirection.trim().uppercase()
    val predictiveBackActive = baseStackEndIndex > 1 &&
        activeImageViewerRoute == null &&
        predictiveBackEnabled &&
        predictiveBackDirection != "DISABLED" &&
        routeMotionEnabled
    PredictiveBackHandler(enabled = predictiveBackActive) { progressFlow ->
        val exitingEntryId = routeEntryIds.lastOrNull() ?: -1
        val underlayIndex = routeStack.lastIndex - 1
        var committed = false
        predictiveBackProgress.snapTo(0f)
        predictiveBackTopEntryId = exitingEntryId
        predictiveBackUnderlay = routeStack.getOrNull(underlayIndex)?.let { underlayRoute ->
            RippoNavFrame(
                route = underlayRoute,
                depth = underlayIndex + 1,
                generation = routeEntryIds.getOrElse(underlayIndex) { 0 },
                transitionToken = navGeneration,
            )
        }
        var edgeBlocked = false
        try {
            progressFlow.collect { event ->
                val isBlockedEdge = predictiveBackDirection == "RIGHT" &&
                    event.swipeEdge == BackEventCompat.EDGE_RIGHT
                if (isBlockedEdge) {
                    edgeBlocked = true
                    predictiveBackProgress.snapTo(0f)
                    return@collect
                }
                edgeBlocked = false
                predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            if (edgeBlocked) {
                withContext(NonCancellable) { predictiveBackProgress.snapTo(0f) }
                return@PredictiveBackHandler
            }
            // 手势提交：从当前进度平滑续播到退场终点后再 pop。
            predictiveBackProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = slideDurationMs.coerceAtLeast(1),
                    easing = EaseSlide,
                ),
            )
            // 预览层不用 provider，提交时与 popRoute 同步撤掉，避免与目标页抢列表状态/语义节点。
            // 保持 predictiveBackTopEntryId 与 progress=1f 直到退场页 onDispose，绝不提前 snapTo(0f) 闪回。
            committed = true
            predictiveBackUnderlay = null
            if (routeStack.size > 1) {
                predictiveCommittedGeneration = navGeneration + 1
                popRoute()
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                predictiveBackProgress.animateTo(0f, SpringBackCancel)
            }
            throw cancelled
        } finally {
            if (shouldResetPredictiveBackInFinally(committed)) {
                predictiveBackUnderlay = null
                if (predictiveBackTopEntryId == exitingEntryId) {
                    predictiveBackTopEntryId = -1
                }
                withContext(NonCancellable) { predictiveBackProgress.snapTo(0f) }
            }
        }
    }

    BackHandler(enabled = baseStackEndIndex > 1 && activeImageViewerRoute == null && !predictiveBackActive) {
        popRoute()
    }

    // 分 Tab 的「回顶」触发器：持久化以匹配消费端 rememberSaveable，重建后不会归零吞点击。
    val scrollToTopTriggers = rememberSaveable(saver = SCROLL_TO_TOP_TRIGGERS_SAVER) {
        mutableStateMapOf<UiBottomTab, Int>()
    }
    var lastHomeRefreshTriggerMs by remember { mutableLongStateOf(0L) }
    var selectedDiscoverTab by remember { mutableStateOf(DiscoverTab.HOT_SEARCH) }
    // W5C-1 侧栏菜单顺序/显隐：DataStore 持久化值 + 本地立即生效镜像（保存后立刻重排）。
    // V6.3：保存期间忽略延迟的 DataStore 回声，且按归一化结果比对，杜绝重排闪烁/回弹。
    var drawerMenuOrder by remember { mutableStateOf(preferences.state.drawerMenuOrder) }
    var drawerMenuHidden by remember { mutableStateOf(preferences.state.drawerMenuHidden) }
    var drawerSaveInFlight by remember { mutableStateOf(false) }
    var drawerSaveToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(preferences.state.drawerMenuOrder, preferences.state.drawerMenuHidden) {
        if (!drawerSaveInFlight) {
            val incomingOrder = normalizeDrawerMenuOrder(preferences.state.drawerMenuOrder)
            val incomingHidden = normalizeDrawerMenuHidden(preferences.state.drawerMenuHidden)
            if (incomingOrder != normalizeDrawerMenuOrder(drawerMenuOrder)) {
                drawerMenuOrder = incomingOrder
            }
            if (incomingHidden != normalizeDrawerMenuHidden(drawerMenuHidden)) {
                drawerMenuHidden = incomingHidden
            }
        }
    }
    // 默认视频画质已持久化到 RippoPreferences.defaultVideoQuality；无容器（预览/测试）
    // 时用本地状态兜底，容器场景直接读偏好（onCycleVideoQuality 写回仓库）。
    var localVideoQuality by remember { mutableStateOf<VideoQuality?>(null) }
    val defaultVideoQuality =
        localVideoQuality ?: videoQualityFromName(preferences.state.defaultVideoQuality)
    var cacheSizeText by remember { mutableStateOf("0.0 MB") }
    var showBackupDialog by remember { mutableStateOf(false) }
    var backupDialogInitialJson by remember { mutableStateOf<String?>(null) }
    var diagnosticSummary by remember { mutableStateOf<String?>(null) }
    // 首页单一数据源：FeedViewModel 独占刷新入口。无容器（预览/测试）时用内存版
    // TimelineRemoteSource 适配旧的 FeedRepository，保证同一条 FeedScreen 接线仍可工作。
    val feedViewModel = remember(container, repository) {
        FeedViewModel(
            repository = container?.feedRepository ?: DomainFeedRepository(
                remoteSource = SampleTimelineRemoteSource(repository),
                filterEvaluator = object : PostFilterEvaluator {
                    override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean =
                        ContentFilterEngine(
                            config,
                            showRecentlyLiked = latestPrefs.state.showRecentlyLiked,
                        ).shouldHidePost(post)
                },
                readPositionStore = InMemoryReadPositionStore(),
            ),
            // 首刷门禁：与 MainActivity 冷启统一走 refreshSessionHeartbeat（未登录直接返回
            // null、不空发请求；force=false 命中 8 分钟缓存即返回，心跳内部单飞互斥）。
            // 无容器预览/测试时跳过。
            sessionReadyGate = {
                container?.refreshSessionHeartbeat(force = false)
            },
            // §W5E-3「首页加载微博时的条数」：每次拉流时读当前偏好（AUTO / 20 / 30 / 50）。
            timelineCountProvider = {
                resolveHomeTimelineCount(latestPrefs.state.homeTimelineCount)
            },
            autoRefreshOnLaunchProvider = {
                latestPrefs.state.autoRefreshOnLaunch
            },
            autoRefreshOnGroupSwitchProvider = {
                latestPrefs.state.autoRefreshOnGroupSwitch
            },
        )
    }
    val postCache = remember { mutableMapOf<String, RippoPost>() }

    val discoverViewModel = remember(container) {
        DiscoverViewModel(
            dataSource = if (container != null) {
                WeiboDiscoverDataSource(container.weiboActionApi, container.cookieStore)
            } else {
                FallbackDiscoverDataSource()
            },
            initialHideHotBlock = latestPrefs.state.hideHotBlock,
            initialRecordHotSearchHistory = latestPrefs.state.recordHotSearchHistory,
            initialHotSearchHistory = latestPrefs.state.hotSearchHistory,
        )
    }
    LaunchedEffect(
        discoverViewModel,
        preferences.state.hideHotBlock,
        preferences.state.recordHotSearchHistory,
    ) {
        discoverViewModel.setHideHotBlock(preferences.state.hideHotBlock)
        discoverViewModel.setRecordHotSearchHistory(preferences.state.recordHotSearchHistory)
    }

    val messageViewModel = remember(container) {
        MessageViewModel(
            dataSource = if (container != null) {
                WeiboMessageDataSource(container.weiboActionApi, container.cookieStore)
            } else {
                FallbackMessageDataSource()
            },
            localStore = if (container != null) {
                SharedPreferencesMessageLocalStore(container.appContext)
            } else {
                InMemoryMessageLocalStore()
            },
        )
    }

    val badgeReminderCategories = remember(preferences.state.badgeReminderTypes) {
        preferences.state.badgeReminderTypes
            .split(',')
            .mapNotNull { token -> runCatching { MessageCategory.valueOf(token.trim().uppercase()) }.getOrNull() }
            .toSet()
    }
    // W5E-3b：消息相关偏好 → MessageViewModel（私信回车发送 / 屏蔽订阅类私信 / 数字红点提醒类型）。
    LaunchedEffect(
        container,
        latestPrefs.state.directMessageEnterToSend,
        latestPrefs.state.blockSubscriptionMessages,
        badgeReminderCategories,
    ) {
        messageViewModel.setEnterToSendEnabled(latestPrefs.state.directMessageEnterToSend)
        messageViewModel.setBlockSubscriptionMessages(latestPrefs.state.blockSubscriptionMessages)
        messageViewModel.setBadgeReminderCategories(badgeReminderCategories)
    }

    val loadLongText: (suspend (String) -> String)? = remember(container) {
        longTextLoaderOf(container?.weiboActionApi)
    }

    val profileViewModelHolder = remember { arrayOfNulls<ProfileViewModel>(1) }
    val profileViewModel = remember(container) {
        // Wave 6B：当前登录态有效性检查映射。无会话 → 未登录；心跳成功 → 在线；
        // 仅 NEED_LOGIN 判过期；网络/风控/服务异常等一律 FAILED（不据此自动登出）。
        val sessionValidityChecker: (suspend () -> SessionValidityOutcome)? = container?.let { activeContainer ->
            val checker: suspend () -> SessionValidityOutcome = {
                sessionValidityOutcomeFromHeartbeat(
                    activeContainer.refreshSessionHeartbeat(force = true)
                )
            }
            checker
        }
        ProfileViewModel(
            dataSource = if (container != null) {
                RoomProfileDataSource(
                    accountRegistry = container.accountRegistry,
                    cookieStore = container.cookieStore,
                    profileFetcher = container.weiboActionApi::fetchUserProfile,
                    userPostsFetcher = { uid -> container.weiboActionApi.fetchUserPosts(uid) },
                    albumMediaFetcher = { uid -> container.weiboActionApi.fetchUserAlbumMedia(uid) },
                    favoritesFetcher = { container.weiboActionApi.fetchFavorites(page = 1) },
                    favoritesPageFetcher = { container.weiboActionApi.fetchFavoritesPage(page = 1) },
                    likesFetcher = { uid -> container.weiboActionApi.fetchLikedPosts(uid, page = 1) },
                )
            } else {
                FallbackProfileDataSource()
            },
            localStore = if (container != null) {
                RoomProfileLocalStore(container.readLaterStore, container.browseHistoryStore)
            } else {
                FallbackProfileLocalStore()
            },
            onAccountSwitched = {
                runAfterAccountSwitched(
                    refreshHeartbeat = {
                        container?.refreshSessionHeartbeat(force = true)
                    },
                    onFeedRefresh = { feedViewModel.reloadAfterLogin() },
                    onProfileRefresh = { profileViewModelHolder[0]?.refresh() },
                    onDiscoverRefresh = { discoverViewModel.refresh() },
                    onMessageRefresh = { messageViewModel.refresh() },
                )
            },
            // 移除账号后只刷新依赖账号的流、发现、消息；不回调 Profile 自身 refresh，避免循环。
            onAccountRemoved = { _ ->
                runAfterAccountRemoved(
                    onFeedRefresh = { feedViewModel.reloadAfterLogin() },
                    onDiscoverRefresh = { discoverViewModel.refresh() },
                    onMessageRefresh = { messageViewModel.refresh() },
                )
            },
            sessionValidityChecker = sessionValidityChecker,
        )
    }
    profileViewModelHolder[0] = profileViewModel

    val filterViewModel = remember(container) {
        FilterViewModel(
            initialPreferences = preferences.state,
            backupCoordinator = container?.backupCoordinator ?: dev.rippo.app.data.repo.FilterBackupCoordinator(),
            onPreferencesChanged = { newPrefs ->
                onThemeChange(newPrefs.themeMode.toUiThemeMode())
                onDensityChange(newPrefs.densityMode.toUiDensityMode())
                onVisibleTabsChange(newPrefs.visibleTabs.map { it.toUiBottomTab() })
                if (container != null) {
                    scope.launch { container.preferencesRepository.applyState(newPrefs) }
                }
            },
            onFilterConfigChanged = { newConfig ->
                feedViewModel.updateFilterConfig(newConfig)
                discoverViewModel.setHideHotSearch(newConfig.hideHotSearch)
                if (container != null) {
                    scope.launch { container.filterConfigStore.replaceAll(newConfig) }
                }
            },
        )
    }

    LaunchedEffect(preferences.state) {
        filterViewModel.setPreferences(preferences.state)
    }

    LaunchedEffect(container) {
        if (container != null) {
            cacheSizeText = computeCacheSizeLabel(context)
            container.filterConfigStore.configFlow.collectLatest { storedConfig ->
                filterViewModel.replaceFilterConfig(storedConfig)
                feedViewModel.updateFilterConfig(storedConfig)
                discoverViewModel.setHideHotSearch(storedConfig.hideHotSearch)
            }
        }
    }

    // V6.3：启动时异步预拉取微博表情映射表（静默尽力而为，不阻塞首屏）。
    LaunchedEffect(container) {
        val actionApi = container?.weiboActionApi ?: return@LaunchedEffect
        try {
            actionApi.fetchEmoticonConfig()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // 忽略：表情仍会从 HTML 标签实时收割。
        }
    }

    val filterState by filterViewModel.state.collectAsState()
    val discoverState by discoverViewModel.uiState.collectAsState()
    val discoverErrorMessage by discoverViewModel.errorMessage.collectAsState()
    val messageState by messageViewModel.uiState.collectAsState()
    val messageRefreshing by messageViewModel.isRefreshing.collectAsState()
    val profileState by profileViewModel.uiState.collectAsState()
    val profileLoading by profileViewModel.isLoading.collectAsState()
    val profileSessionValidity by profileViewModel.sessionValidity.collectAsState()
    val profileRemovingAccountUid by profileViewModel.removingAccountUid.collectAsState()
    val profileErrorMessage by profileViewModel.errorMessage.collectAsState()
    // W6E：切号成功（当前账号 uid 实际变化）后失效栈内详情评论缓存，
    // 返回同一 detail entry 时按新身份重拉评论；失败回滚不算变化。
    var lastActiveProfileUid by remember { mutableStateOf("") }
    LaunchedEffect(profileState.currentUser.id) {
        val nowUid = profileState.currentUser.id
        if (lastActiveProfileUid.isNotBlank() && nowUid.isNotBlank() &&
            nowUid != lastActiveProfileUid
        ) {
            invalidatePostDetailCommentsForSessionChange()
        }
        if (nowUid.isNotBlank()) lastActiveProfileUid = nowUid
    }
    val feedState by feedViewModel.state.collectAsState()
    // W5C-1：「加入/移出稍后再看」菜单项的状态来源（profileState.readLaterItems 已由 ViewModel 汇总）。
    val readLaterIds = profileState.readLaterItems.map { it.postId }.toSet()
    LaunchedEffect(feedState.items) {
        feedState.items.filterIsInstance<FeedItem.Post>().forEach { item ->
            postCache[item.post.id] = item.post
        }
    }

    /** 稍后再看真实写入：RoomReadLaterStore.toggle 后刷新个人页状态（readLaterIds 随之更新）。 */
    fun toggleReadLater(post: RippoPost) {
        val store = container?.readLaterStore ?: return
        val uid = draftsAccountUid(currentSessionSnapshot().uid, profileState.currentUser.id)
        scope.launch {
            store.toggle(post, uid)
            profileViewModel.refresh()
        }
    }

    fun openPostById(postId: String, targetCommentId: String? = null) {
        val cached = postCache[postId]
        if (cached != null) {
            pushRoute(RippoRoute.PostDetail(cached, targetCommentId = targetCommentId))
            return
        }
        val readLaterMatch = profileState.readLaterItems.firstOrNull { it.postId == postId }
        val historyMatch = profileState.browseHistoryItems.firstOrNull { it.postId == postId }
        val placeholderPost = RippoPost(
            id = postId,
            author = dev.rippo.app.domain.model.RippoUser(
                id = "",
                screenName = readLaterMatch?.authorName
                    ?: historyMatch?.authorName
                    ?: "微博用户",
            ),
            text = readLaterMatch?.excerpt
                ?: historyMatch?.excerpt
                ?: "微博正文 #$postId",
            createdAt = readLaterMatch?.savedAtText
                ?: historyMatch?.viewedAtText
                ?: "",
        )
        pushRoute(RippoRoute.PostDetail(placeholderPost, targetCommentId = targetCommentId))
    }

    /** 转发原博统一入口：已删除/不可查看的原博不压栈，仅以轻提示告知。 */
    fun openPostDetail(target: RippoPost) {
        if (!target.isNavigable) {
            Toast.makeText(context, "原微博已删除或不可查看", Toast.LENGTH_SHORT).show()
            return
        }
        postCache[target.id] = target
        pushRoute(RippoRoute.PostDetail(target))
    }

    /** W5E-3 外链统一入口：按偏好走内置浏览器 / 外部浏览器（可选 Custom Tabs），打不开回退内置浏览器。 */
    fun openExternalUrl(url: String) {
        if (preferences.state.useInAppBrowser) {
            pushRoute(RippoRoute.InAppBrowser(url))
            return
        }
        val opened = ExternalBrowserLauncher.open(
            context = context,
            url = url,
            useCustomTabs = preferences.state.useCustomTabs,
            toolbarColor = externalBrowserToolbarColor,
        )
        if (!opened) pushRoute(RippoRoute.InAppBrowser(url))
    }

    /** V6.4 富文本链接统一入口：图片直链直达看图器，其余外链沿用浏览器路由。 */
    fun openRichLink(link: String, source: ImageViewerSource = ImageViewerSource.FEED) {
        val directMedia = directImageMediaOrNull(link)
        if (directMedia != null) {
            pushRoute(
                RippoRoute.ImageViewer(
                    mediaList = listOf(directMedia),
                    initialIndex = 0,
                    source = source,
                )
            )
            return
        }
        pageCardExternalUrl(link)?.let { url -> openExternalUrl(url) }
    }

    /** W5E-1「主题风格」独立页：state 由偏好映射，7 个写回回调 + onBack。 */
    @Composable
    fun ThemeStyleRouteBody() {
        ThemeStyleScreen(
            state = ThemeStyleScreenState(
                accentPalette = rippoAccentPaletteByName(preferences.state.themeAccentPalette),
                normalAccentFollowsTheme = preferences.state.normalAccentFollowsTheme,
                normalTitleBarFollowsTheme = preferences.state.normalTitleBarFollowsTheme,
                nightBackground = RippoNightBackground.fromId(preferences.state.nightBackground),
                autoNightEnabled = preferences.state.autoNightEnabled,
                nightStartMinute = preferences.state.nightStartMinute,
                nightEndMinute = preferences.state.nightEndMinute,
            ),
            themeMode = preferences.state.themeMode,
            onThemeModeChange = { mode ->
                onThemeChange(mode.toUiThemeMode())
                if (container != null) {
                    scope.launch {
                        container.preferencesRepository.setThemeMode(mode)
                        container.preferencesRepository.setNightModeFollowSystem(mode == ThemeMode.SYSTEM)
                    }
                }
            },
            onAccentPaletteSelect = { palette ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setThemeAccentPalette(palette.id) }
                }
            },
            onNormalAccentFollowsThemeChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNormalAccentFollowsTheme(enabled) }
                }
            },
            onNormalTitleBarFollowsThemeChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNormalTitleBarFollowsTheme(enabled) }
                }
            },
            onNightBackgroundChange = { background ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNightBackground(background.id) }
                }
            },
            onAutoNightEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setAutoNightEnabled(enabled) }
                }
            },
            onNightStartChange = { minute ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNightStartMinute(minute) }
                }
            },
            onNightEndChange = { minute ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNightEndMinute(minute) }
                }
            },
            onBack = { popRoute() },
        )
    }

    /** W5D-2「基本设置」子页：state 由偏好映射，回调写回仓库。 */
    @Composable
    fun BasicSettingsRouteBody() {
        BasicSettingsScreen(
            state = BasicSettingsUiState(
                predictiveBackMode = when {
                    !preferences.state.predictiveBackEnabled ||
                        preferences.state.predictiveBackDirection.equals("DISABLED", ignoreCase = true) ->
                        PredictiveBackMode.DISABLED
                    preferences.state.predictiveBackDirection == "BOTH" -> PredictiveBackMode.BOTH
                    else -> PredictiveBackMode.RIGHT
                },
                preventDuplicateImageSave = preferences.state.preventDuplicateImageSave,
                clickImageToReturn = preferences.state.clickImageToReturn,
                dragImageToReturn = preferences.state.dragImageToReturn,
                imageCacheSizeText = cacheSizeText,
                homeBackExitDirectly = preferences.state.homeBackExitDirectly,
                imageSavePath = preferences.state.imageSavePath,
                videoSavePath = preferences.state.videoSavePath,
                useInAppBrowser = preferences.state.useInAppBrowser,
                useCustomTabs = preferences.state.useCustomTabs,
                forceInAppBrowserNightMode = preferences.state.forceInAppBrowserNightMode,
                optimizeInAppBrowserShortLinks = preferences.state.optimizeInAppBrowserShortLinks,
            ),
            onBack = { popRoute() },
            onPredictiveBackModeChange = { mode ->
                if (container != null) {
                    scope.launch {
                        when (mode) {
                            PredictiveBackMode.DISABLED -> {
                                container.preferencesRepository.setPredictiveBackEnabled(false)
                                container.preferencesRepository.setPredictiveBackDirection("DISABLED")
                            }

                            PredictiveBackMode.RIGHT -> {
                                container.preferencesRepository.setPredictiveBackEnabled(true)
                                container.preferencesRepository.setPredictiveBackDirection("RIGHT")
                            }

                            PredictiveBackMode.BOTH -> {
                                container.preferencesRepository.setPredictiveBackEnabled(true)
                                container.preferencesRepository.setPredictiveBackDirection("BOTH")
                            }
                        }
                    }
                }
            },
            onPreventDuplicateImageSaveChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setPreventDuplicateImageSave(enabled) }
                }
            },
            onClickImageToReturnChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setClickImageToReturn(enabled) }
                }
            },
            onDragImageToReturnChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDragImageToReturn(enabled) }
                }
            },
            onClearImageCache = {
                scope.launch {
                    clearAppCacheDir(context)
                    cacheSizeText = computeCacheSizeLabel(context)
                }
            },
            onHomeBackExitDirectlyChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setHomeBackExitDirectly(enabled) }
                }
            },
            onImageSavePathChange = { path ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setImageSavePath(path) }
                }
            },
            onVideoSavePathChange = { path ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setVideoSavePath(path) }
                }
            },
            onUseInAppBrowserChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setUseInAppBrowser(enabled) }
                }
            },
            onUseCustomTabsChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setUseCustomTabs(enabled) }
                }
            },
            onForceInAppBrowserNightModeChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setForceInAppBrowserNightMode(enabled) }
                }
            },
            onOptimizeInAppBrowserShortLinksChange = { enabled ->
                if (container != null) {
                    scope.launch {
                        container.preferencesRepository.setOptimizeInAppBrowserShortLinks(enabled)
                    }
                }
            },
        )
    }

    /** W5D-2「阅读习惯」子页：state 由偏好映射，回调写回仓库。 */
    @Composable
    fun ReadingHabitsRouteBody() {
        ReadingHabitsScreen(
            state = ReadingHabitsUiState(
                defaultNightTheme = if (preferences.state.defaultNightTheme == "AMOLED_BLACK") {
                    NightThemeOption.AMOLED_BLACK
                } else {
                    NightThemeOption.DARK_SLATE
                },
                nightModeFollowSystem = preferences.state.nightModeFollowSystem,
                imageAdaptNightMode = preferences.state.imageAdaptNightMode,
                likeByLongPress = preferences.state.likeByLongPress,
                showRecentlyLiked = preferences.state.showRecentlyLiked,
                autoRefreshOnLaunch = preferences.state.autoRefreshOnLaunch,
                autoRefreshOnGroupSwitch = preferences.state.autoRefreshOnGroupSwitch,
                homeTabReselectAction = if (preferences.state.homeTabReselectAction == "REFRESH") {
                    HomeTabReselectAction.REFRESH
                } else {
                    HomeTabReselectAction.SCROLL_TO_TOP
                },
                commentThreadDisplay = preferences.state.commentThreadDisplay,
                videoPlayDefaultFullscreen = preferences.state.videoPlayDefaultFullscreen,
                videoGestureControlDisabled = preferences.state.videoGestureControlDisabled,
                videoAutoCloseOnEnd = preferences.state.videoAutoCloseOnEnd,
                videoDoubleTapSeekEnabled = preferences.state.videoDoubleTapSeekEnabled,
                hapticFeedbackEnabled = preferences.state.hapticFeedbackEnabled,
                likeFailureToastEnabled = preferences.state.likeFailureToastEnabled,
                commentThreadTimeFirst = preferences.state.commentThreadTimeFirst,
                detailTabSwipeEnabled = preferences.state.detailTabSwipeEnabled,
                detailCommentFocusOnEnter = preferences.state.detailCommentFocusOnEnter,
                quickRepostEnabled = preferences.state.quickRepostEnabled,
                directMessageEnterToSend = preferences.state.directMessageEnterToSend,
                blockSubscriptionMessages = preferences.state.blockSubscriptionMessages,
                badgeReminderTypes = preferences.state.badgeReminderTypes,
            ),
            onBack = { popRoute() },
            onOpenThemeStyle = { pushRoute(RippoRoute.ThemeStyle) },
            onDefaultNightThemeChange = { option ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDefaultNightTheme(option.name) }
                }
            },
            onNightModeFollowSystemChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNightModeFollowSystem(enabled) }
                }
            },
            onImageAdaptNightModeChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setImageAdaptNightMode(enabled) }
                }
            },
            onLikeByLongPressChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setLikeByLongPress(enabled) }
                }
            },
            onShowRecentlyLikedChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setShowRecentlyLiked(enabled) }
                }
            },
            onAutoRefreshOnLaunchChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setAutoRefreshOnLaunch(enabled) }
                }
            },
            onAutoRefreshOnGroupSwitchChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setAutoRefreshOnGroupSwitch(enabled) }
                }
            },
            onHomeTabReselectActionChange = { action ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setHomeTabReselectAction(action.name) }
                }
            },
            onCommentThreadDisplayChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setCommentThreadDisplay(enabled) }
                }
            },
            onVideoPlayDefaultFullscreenChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setVideoPlayDefaultFullscreen(enabled) }
                }
            },
            onVideoGestureControlDisabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setVideoGestureControlDisabled(enabled) }
                }
            },
            onVideoAutoCloseOnEndChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setVideoAutoCloseOnEnd(enabled) }
                }
            },
            onVideoDoubleTapSeekEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setVideoDoubleTapSeekEnabled(enabled) }
                }
            },
            onHapticFeedbackEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setHapticFeedbackEnabled(enabled) }
                }
            },
            onLikeFailureToastEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setLikeFailureToastEnabled(enabled) }
                }
            },
            onCommentThreadTimeFirstChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setCommentThreadTimeFirst(enabled) }
                }
            },
            onDetailTabSwipeEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDetailTabSwipeEnabled(enabled) }
                }
            },
            onDetailCommentFocusOnEnterChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDetailCommentFocusOnEnter(enabled) }
                }
            },
            onQuickRepostEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setQuickRepostEnabled(enabled) }
                }
            },
            onDirectMessageEnterToSendChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDirectMessageEnterToSend(enabled) }
                }
            },
            onBlockSubscriptionMessagesChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setBlockSubscriptionMessages(enabled) }
                }
            },
            onBadgeReminderTypesChange = { types ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setBadgeReminderTypes(types) }
                }
            },
            recordHotSearchHistory = preferences.state.recordHotSearchHistory,
            onRecordHotSearchHistoryChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setRecordHotSearchHistory(enabled) }
                }
            },
            previewHotComments = preferences.state.previewHotComments,
            onPreviewHotCommentsChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setPreviewHotComments(enabled) }
                }
            },
            disableVideoAutoRotate = preferences.state.disableVideoAutoRotate,
            onDisableVideoAutoRotateChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDisableVideoAutoRotate(enabled) }
                }
            },
            hideMediaTopBarByDefault = preferences.state.hideMediaTopBarByDefault,
            onHideMediaTopBarByDefaultChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setHideMediaTopBarByDefault(enabled) }
                }
            },
        )
    }

    /** W5C-3 消息页 / 消息分类二级页共用回调集合。 */
    fun buildMessageCallbacks(): MessageCallbacks = MessageCallbacks(
        onSelectTab = { messageViewModel.selectTab(it) },
        onConversationClick = { conversation ->
            pushRoute(
                RippoRoute.ChatThread(
                    peerUid = if (conversation.isGroup) {
                        conversation.id
                    } else {
                        conversation.peer.id.ifBlank { conversation.id }
                    },
                    peerName = conversation.peer.screenName,
                    isGroup = conversation.isGroup,
                )
            )
        },
        onMentionClick = { item ->
            if (item.postId.isNotBlank()) {
                openPostById(item.postId, item.commentId.ifBlank { null })
            } else {
                Toast.makeText(context, "无法定位原微博", Toast.LENGTH_SHORT).show()
            }
        },
        onCommentClick = { item ->
            if (item.postId.isNotBlank()) {
                openPostById(item.postId, item.commentId.ifBlank { null })
            } else {
                Toast.makeText(context, "无法定位原微博", Toast.LENGTH_SHORT).show()
            }
        },
        onLikeClick = { item ->
            if (item.postId.isNotBlank()) {
                openPostById(item.postId, item.commentId.ifBlank { null })
            } else {
                Toast.makeText(context, "无法定位原微博", Toast.LENGTH_SHORT).show()
            }
        },
        onRetryLoad = { messageViewModel.refresh() },
        onLoginClick = { pushRoute(RippoRoute.Login) },
        onRefresh = { messageViewModel.refresh() },
        onSearchQueryChange = { messageViewModel.setSearchQuery(it) },
        onClearUnread = { messageViewModel.clearAllUnread() },
        onCategoryClick = { category -> pushRoute(RippoRoute.MessageCategory(category)) },
        onTogglePinConversation = { conversation ->
            messageViewModel.togglePinnedConversation(conversation.id)
        },
        onMarkCategoryRead = { category -> messageViewModel.markCategoryRead(category) },
    )

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun RippoRouteBody(
        route: RippoRoute,
        routeEntryId: Int,
        isUnderlayPreview: Boolean = false,
    ) {
        when (route) {
        RippoRoute.Login -> {
            // 新契约（#198）：LoginScreen 先调 onLoginCandidate 做先验后存；
            // 失败返回 Failure(kind) 由登录页展示 kind.userMessage 且不清理 WebView；
            // 成功才由登录页跑清理门禁，清理完成经 onLoginCompleted 离页。无容器走旧路径。
            val loginCandidate: (suspend (String) -> LoginSubmitOutcome)? = container?.let { activeContainer ->
                { cookie ->
                    val failureKind = try {
                        activeContainer.saveLoginSession(cookie)
                        null
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (error: WeiboLoginVerificationException) {
                        error.kind
                    }
                    if (failureKind != null) {
                        LoginSubmitOutcome.Failure(failureKind)
                    } else {
                        invalidatePostDetailCommentsForSessionChange()
                        onCookieSubmitted(cookie)
                        feedViewModel.reloadAfterLogin()
                        discoverViewModel.refresh()
                        messageViewModel.refresh()
                        profileViewModel.refresh()
                        LoginSubmitOutcome.Success
                    }
                }
            }
            LoginScreen(
                onLoginCandidate = loginCandidate,
                onLoginCompleted = { popRoute() },
                onCookieSubmitted = { cookie ->
                    onCookieSubmitted(cookie)
                    // 仅旧路径（onLoginCandidate==null，无容器预览/测试）到达这里：
                    // 登录页已跑完清理门禁，通知外层并离页。新契约路径的外层通知在
                    // onLoginCandidate 成功分支内发出，失败不冒报。
                    invalidatePostDetailCommentsForSessionChange()
                    popRoute()
                },
                onCancel = { popRoute() },
            )
        }

        is RippoRoute.PostDetail -> {
            // 按路由栈项缓存详情会话：进图片查看器不重建 ViewModel/不丢评论与滚动位置；
            // pop 该详情项时由 popRoute 清理，新入栈的同帖子详情拿到全新会话。
            val detailRouteState = remember(routeEntryId, container) {
                detailRouteStates.getOrPut(routeEntryId) {
                    PostDetailRouteState(
                        DetailViewModel(
                            initialPost = route.post,
                            initialFilterConfig = filterState.filterConfig,
                            interactionGateway = container?.let {
                                WeiboPostInteractionGateway(it.weiboActionApi)
                            },
                        )
                    )
                }
            }
            val detailViewModel = detailRouteState.viewModel
            val detailState by detailViewModel.state.collectAsState()
            val detailTab = detailRouteState.selectedTab.value
            val commentsLoadFailure = detailRouteState.commentsLoadFailure.value
            val commentsReloadToken = detailRouteState.commentsReloadToken.intValue
            val detailRefreshing = detailRouteState.refreshing.value

            LaunchedEffect(filterState.filterConfig) {
                detailViewModel.updateFilterConfig(filterState.filterConfig)
            }

            LaunchedEffect(route.post.id, container, commentsReloadToken) {
                if (detailRouteState.loadedToken == commentsReloadToken) return@LaunchedEffect
                if (commentsReloadToken > 0) detailRouteState.refreshing.value = true
                try {
                    if (container != null) {
                        val session = currentSessionSnapshot()
                        val uid = session.uid ?: "guest"
                        runCatching { container.browseHistoryStore.record(route.post, uid) }.let { }
                        if (session.hasValidSession) {
                            detailViewModel.loadPostIfPlaceholder(route.post.id)
                            detailRouteState.commentsLoadFailure.value = null
                            try {
                                val comments = container.weiboActionApi.fetchComments(
                                    postId = route.post.id,
                                    sort = detailState.commentSort,
                                )
                                detailViewModel.updateComments(comments)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                detailRouteState.commentsLoadFailure.value =
                                    onlineFailureKindOf(error)
                            }
                        }
                    }
                    detailRouteState.loadedToken = commentsReloadToken
                } finally {
                    detailRouteState.refreshing.value = false
                }
            }

            PostDetailScreen(
                state = PostDetailUiState(
                    post = detailState.post,
                    comments = detailState.comments,
                    commentSort = detailState.commentSort,
                    isSubmittingComment = detailState.isSubmittingComment,
                    selectedTab = detailTab,
                    loadFailure = commentsLoadFailure,
                    isRefreshing = detailRefreshing,
                    commentsReloadToken = commentsReloadToken,
                    likeErrorMessage = detailState.errorMessage?.takeIf { it.startsWith("点赞失败") },
                    targetCommentId = route.targetCommentId,
                ),
                callbacks = PostDetailCallbacks(
                    onBack = { popRoute() },
                    onSelectTab = { detailRouteState.selectedTab.value = it },
                    onChangeCommentSort = { sort ->
                        detailViewModel.setCommentSort(sort)
                        if (container != null && currentSessionSnapshot().hasValidSession) {
                            scope.launch {
                                detailRouteState.commentsLoadFailure.value = null
                                try {
                                    val comments = container.weiboActionApi.fetchComments(
                                        postId = route.post.id,
                                        sort = sort,
                                    )
                                    detailViewModel.updateComments(comments)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    detailRouteState.commentsLoadFailure.value =
                                        onlineFailureKindOf(error)
                                }
                            }
                        }
                    },
                    onPostMediaClick = { mediaList, index ->
                        val target = resolveMediaOpenTarget(detailState.post, mediaList, index)
                        val video = target.video
                        if (video != null) {
                            pushRoute(
                                RippoRoute.VideoPlayer(
                                    media = video,
                                    title = detailState.post.author.screenName,
                                )
                            )
                        } else {
                            pushRoute(
                                RippoRoute.ImageViewer(
                                    mediaList = target.viewerList,
                                    initialIndex = target.viewerIndex,
                                    source = target.source,
                                )
                            )
                        }
                    },
                    onCommentMediaClick = { media ->
                        pushRoute(
                            RippoRoute.ImageViewer(
                                mediaList = listOf(media),
                                initialIndex = 0,
                                source = ImageViewerSource.COMMENT,
                            )
                        )
                    },
                    onSubmitComment = { text, alsoRepost ->
                        detailViewModel.submitComment(text = text, alsoRepost = alsoRepost)
                        true
                    },
                    onRetryLoad = {
                        detailRouteState.commentsReloadToken.intValue =
                            detailRouteState.commentsReloadToken.intValue + 1
                    },
                    onRefresh = {
                        detailRouteState.commentsReloadToken.intValue =
                            detailRouteState.commentsReloadToken.intValue + 1
                    },
                    onLoginClick = { pushRoute(RippoRoute.Login) },
                    onToggleLike = { detailViewModel.toggleLike() },
                    onToggleFavorite = { detailViewModel.toggleFavorite() },
                    onToggleCommentLike = { comment -> detailViewModel.toggleCommentLike(comment) },
                    onUserClick = { user ->
                        pushRoute(
                            RippoRoute.UserProfile(
                                uid = user.id.takeIf { it.isNotBlank() },
                                screenName = user.screenName,
                            )
                        )
                    },
                    onMentionClick = { rawName ->
                        val cleanName = cleanMentionScreenNameForRoute(rawName)
                        if (cleanName.isNotEmpty()) {
                            pushRoute(RippoRoute.UserProfile(uid = null, screenName = cleanName))
                        }
                    },
                    onTopicClick = { rawTopic ->
                        val cleanTopic = cleanTopicNameForRoute(rawTopic)
                        if (cleanTopic.isNotEmpty()) {
                            pushRoute(RippoRoute.SuperTopicFeed(containerId = null, topicName = cleanTopic))
                        }
                    },
                    onLinkClick = { link ->
                        openRichLink(link, ImageViewerSource.FEED)
                    },
                    onRetweetedPostClick = { origin -> openPostDetail(origin) },
                    isReadLater = route.post.id in readLaterIds,
                    onToggleReadLater = { toggleReadLater(detailState.post) },
                    onQuickRepost = { post ->
                        scope.launch {
                            val ok = runCatching {
                                container?.weiboActionApi?.repostStatus(post.id, text = "")
                            }.getOrNull() != null
                            Toast.makeText(
                                context,
                                if (ok) "已快转" else "快转失败，请稍后重试",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                ),
                showAbsoluteTime = preferences.state.showAbsoluteTime,
                showSourceTail = preferences.state.showSourceTail,
                onLoadLongText = loadLongText,
                commentImageDisplay = commentImageDisplayFromName(preferences.state.displayCommentImages),
                isWifi = isWifi,
                preferTimeSortedSubComments = preferences.state.commentThreadTimeFirst,
                enableTabSwipe = preferences.state.detailTabSwipeEnabled,
                likeFailureToastEnabled = preferences.state.likeFailureToastEnabled,
                quickRepostEnabled = preferences.state.quickRepostEnabled,
                commentThreadDisplay = preferences.state.commentThreadDisplay,
                likeByLongPress = preferences.state.likeByLongPress,
                imageAdaptNightMode = preferences.state.imageAdaptNightMode,
                imageLoadQuality = preferences.state.imageLoadQuality,
                // V5 Wave 6D：卡片评论图标直达评论区；开关进一步决定是否自动聚焦输入框并唤起键盘。
                focusCommentsOnEnter = route.focusComments,
                autoFocusCommentInputOnEnter =
                    route.focusComments && preferences.state.detailCommentFocusOnEnter,
                externalListState = detailRouteState.singleListState,
                externalTabListStates = detailRouteState.tabListStates,
                ipLocationPosition = preferences.state.ipLocationPosition.name,
                showPostNameIcons = preferences.state.showPostNameIcons,
                onOpenEditHistory = { pushRoute(RippoRoute.EditHistory(detailState.post.id)) },
            )
        }

        is RippoRoute.EditHistory -> {
            var versions by remember(route.postId, container) {
                mutableStateOf<List<PostEditVersion>>(emptyList())
            }
            var isLoading by remember(route.postId, container) { mutableStateOf(true) }
            var errorMessage by remember(route.postId, container) { mutableStateOf<String?>(null) }
            var reloadToken by remember(route.postId, container) { mutableIntStateOf(0) }

            LaunchedEffect(route.postId, container, reloadToken) {
                val api = container?.weiboActionApi
                if (api == null) {
                    isLoading = false
                    errorMessage = "当前环境无法加载编辑记录"
                    return@LaunchedEffect
                }
                isLoading = true
                errorMessage = null
                try {
                    versions = api.fetchEditHistory(route.postId)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    errorMessage = onlineFailureKindOf(error).userMessage
                } finally {
                    isLoading = false
                }
            }

            EditHistoryScreen(
                versions = versions,
                isLoading = isLoading,
                errorMessage = errorMessage,
                onBack = { popRoute() },
                onRetry = { reloadToken += 1 },
            )
        }

        is RippoRoute.Compose -> {
            val composeTargetPostId = composeTargetPostIdFor(route.targetPost, route.draft)
            val composeViewModel = remember(route, container) {
                ComposeViewModel(
                    draftStore = container?.let {
                        RoomComposeDraftStore(it.draftStore, it.cookieStore, composeTargetPostId)
                    } ?: ComposeDraftStore {},
                    publisher = container?.let {
                        WeiboComposePublisher(
                            it.weiboActionApi,
                            composeTargetPostId,
                            contentResolver = context.contentResolver,
                        )
                    } ?: ComposePublisher {},
                    initialState = composeDraftInitialState(route.mode, route.targetPost, route.draft),
                    uploadQualityProvider = {
                        UploadQuality.fromStoredValue(latestPrefs.state.uploadImageQuality)
                    },
                )
            }
            val composeState by composeViewModel.uiState.collectAsState()
            val submitStatus by composeViewModel.submitStatus.collectAsState()

            val mediaPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9),
            ) { uris ->
                uris.forEachIndexed { index, uri ->
                    composeViewModel.addMedia(
                        ComposeMediaItem(
                            id = uri.toString(),
                            label = "图片 ${composeState.selectedMedia.size + index + 1}",
                        )
                    )
                }
            }

            LaunchedEffect(submitStatus) {
                if (submitStatus is ComposeSubmitStatus.Success) {
                    val publishedDraftId = route.draft?.id
                    if (container != null && publishedDraftId != null && publishedDraftId > 0L) {
                        scope.launch {
                            try {
                                container.draftStore.delete(publishedDraftId)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Exception) {
                                // 发布已成功：草稿清理失败不回滚发布，草稿箱 Flow 下次手动删除即可。
                            }
                        }
                    }
                    feedViewModel.refresh()
                    popRoute()
                }
            }

            ComposePostScreen(
                state = composeState,
                callbacks = ComposeCallbacks(
                    onBack = { popRoute() },
                    onTextChange = { composeViewModel.updateText(it) },
                    onAddMediaClick = {
                        mediaPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onRemoveMedia = { composeViewModel.removeMedia(it) },
                    onVisibilityChange = { composeViewModel.setVisibility(it) },
                    onAlsoCommentChange = { composeViewModel.setAlsoComment(it) },
                    onAlsoRepostChange = { composeViewModel.setAlsoRepost(it) },
                    onPublish = { _, _ -> composeViewModel.submit() },
                ),
                submitErrorMessage = (submitStatus as? ComposeSubmitStatus.Failed)?.message,
            )
        }

        is RippoRoute.ImageViewer -> {
            // V6.6 #6：ImageViewer 由顶层透明覆盖宿主直接挂载在 AnimatedContent 之上，此处不会进入。
            Unit
        }

        is RippoRoute.VideoPlayer -> {
            VideoPlayerScreen(
                state = VideoPlayerUiState(
                    media = route.media,
                    title = route.title,
                    selectedQuality = defaultVideoQuality,
                    playbackSpeed = preferences.state.defaultVideoSpeed,
                ),
                callbacks = VideoPlayerCallbacks(
                    onBack = { popRoute() },
                    onSpeedChanged = { speed ->
                        if (container != null) {
                            scope.launch { container.preferencesRepository.setDefaultVideoSpeed(speed) }
                        }
                    },
                    onDownloadClick = { media, _ ->
                        if (container != null) {
                            scope.launch {
                                container.mediaDownloadManager
                                    .downloadSingle(
                                        media = media,
                                        preferUnwatermarked = preferences.state.unwatermarkedOriginalSave,
                                    )
                                    .collect {}
                            }
                        }
                    },
                ),
                longPressBoostSpeed = preferences.state.longPressVideoSpeed,
                doubleTapSeekEnabled = preferences.state.videoDoubleTapSeekEnabled,
                startFullscreen = preferences.state.videoPlayDefaultFullscreen,
                gesturesEnabled = !preferences.state.videoGestureControlDisabled,
                autoCloseOnEnd = preferences.state.videoAutoCloseOnEnd,
                hapticFeedbackEnabled = preferences.state.hapticFeedbackEnabled,
                disableAutoRotate = preferences.state.disableVideoAutoRotate,
                hideTopBarByDefault = preferences.state.hideMediaTopBarByDefault,
            )
        }

        is RippoRoute.DiscoverSearch -> {
            DiscoverSearchResultsScreen(
                query = route.query,
                actionApi = container?.weiboActionApi,
                hasValidSession = sessionSnapshot.hasValidSession,
                showSourceTail = preferences.state.showSourceTail,
                showAbsoluteTime = preferences.state.showAbsoluteTime,
                postAvatarStyle = preferences.state.postAvatarStyle,
                postLeftIndent = preferences.state.postLeftIndent,
                postNameBold = preferences.state.postNameBold,
                postNameFollowsTheme = preferences.state.postNameFollowsTheme,
                showRemarkWithName = preferences.state.showRemarkWithName,
                cardStyleDivider = preferences.state.cardStyleDivider,
                postCardStyle = preferences.state.postCardStyle,
                showPostActionButtons = preferences.state.showPostActionButtons,
                showPostFavoriteButton = preferences.state.showPostFavoriteButton,
                showPostNameIcons = preferences.state.showPostNameIcons,
                likeByLongPress = preferences.state.likeByLongPress,
                imageAdaptNightMode = preferences.state.imageAdaptNightMode,
                imageLoadQuality = preferences.state.imageLoadQuality,
                previewHotComments = preferences.state.previewHotComments,
                ipLocationPosition = preferences.state.ipLocationPosition,
                onBack = { popRoute() },
                onPostClick = { post ->
                    postCache[post.id] = post
                    pushRoute(RippoRoute.PostDetail(post))
                },
                onCommentClick = { post ->
                    pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                },
                onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                onRetweetedPostClick = { target -> openPostDetail(target) },
            )
        }

        is RippoRoute.Discover -> {
            // W5C-1/W5C-2：二级「发现」页复用 DiscoverScreen + DiscoverViewModel，顶部带返回键。
            var routeDiscoverTab by remember(route) { mutableStateOf(route.initialTab) }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .testTag("discover_route_screen")
            ) {
                DiscoverScreen(
                    onBack = ::popRoute,
                    applyStatusBarInsets = true,
                    state = discoverState.copy(
                        selectedTab = if (latestPrefs.state.hideHotBlock) DiscoverTab.SUPER_TOPICS else routeDiscoverTab,
                        hideHotSearch = discoverState.hideHotSearch || latestPrefs.state.hideHotSearchBlock,
                        hideHotBlock = latestPrefs.state.hideHotBlock,
                        recordHotSearchHistory = latestPrefs.state.recordHotSearchHistory,
                    ),
                    callbacks = DiscoverCallbacks(
                        onSearchQueryChange = { discoverViewModel.updateSearchQuery(it) },
                        onSearchSubmit = { query ->
                            val clean = query.trim()
                            if (clean.isNotEmpty()) {
                                discoverViewModel.recordHotSearchItem(clean)
                                if (container != null) {
                                    scope.launch {
                                        container.preferencesRepository.setHotSearchHistory(
                                            discoverViewModel.uiState.value.hotSearchHistory
                                        )
                                    }
                                }
                                discoverViewModel.submitSearch()
                                pushRoute(RippoRoute.DiscoverSearch(clean))
                            }
                        },
                        onSelectTab = {
                            routeDiscoverTab = it
                            discoverViewModel.selectTab(it)
                        },
                        onToggleHidePromoted = { discoverViewModel.setHidePromoted(it) },
                        onHotSearchClick = { item ->
                            discoverViewModel.recordHotSearchItem(item.title)
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHotSearchHistory(
                                        discoverViewModel.uiState.value.hotSearchHistory
                                    )
                                }
                            }
                            pushRoute(RippoRoute.DiscoverSearch(item.title))
                        },
                        onSuperTopicClick = { item ->
                            pushRoute(
                                RippoRoute.SuperTopicFeed(
                                    containerId = item.id.takeIf { it.isNotBlank() },
                                    topicName = item.name,
                                )
                            )
                        },
                        onCheckInSuperTopic = { topicId -> discoverViewModel.checkInSuperTopic(topicId) },
                        onRefresh = { discoverViewModel.refresh() },
                    ),
                    hideHotBlock = latestPrefs.state.hideHotBlock,
                    recordHotSearchHistory = latestPrefs.state.recordHotSearchHistory,
                    hotSearchHistory = discoverState.hotSearchHistory,
                    motionEnabled = routeMotionEnabled,
                    errorMessage = discoverErrorMessage,
                    onRecordHotSearchItem = { term ->
                        discoverViewModel.recordHotSearchItem(term)
                        if (container != null) {
                            scope.launch {
                                container.preferencesRepository.setHotSearchHistory(
                                    discoverViewModel.uiState.value.hotSearchHistory
                                )
                            }
                        }
                    },
                    onClearHotSearchHistory = {
                        discoverViewModel.clearHotSearchHistory()
                        if (container != null) {
                            scope.launch { container.preferencesRepository.setHotSearchHistory(emptyList()) }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        RippoRoute.BrowseHistory -> {
            BrowseHistoryScreen(
                items = profileState.browseHistoryItems,
                onBack = { popRoute() },
                onOpenPost = { postId -> openPostById(postId) },
                onClearHistory = { profileViewModel.clearBrowseHistory() },
            )
        }

        RippoRoute.ReadLater -> {
            ReadLaterScreen(
                items = profileState.readLaterItems,
                onBack = { popRoute() },
                onOpenPost = { postId -> openPostById(postId) },
                onRemoveReadLater = { postId -> profileViewModel.removeReadLater(postId) },
            )
        }

        RippoRoute.VisitorRecord -> {
            val myUid = sessionSnapshot.uid?.takeIf { it.isNotBlank() }
                ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
                ?: ""
            val historyUid = myUid.ifBlank { "guest" }
            val historyEntries by remember(container, historyUid) {
                if (container != null) {
                    container.browseHistoryStore.observe(historyUid, limit = 200)
                } else {
                    kotlinx.coroutines.flow.emptyFlow()
                }
            }.collectAsState(initial = emptyList())
            var dismissedVisitorUids by rememberSaveable { mutableStateOf(emptyList<String>()) }
            var clearedVisitors by rememberSaveable { mutableStateOf(false) }
            val visitedProfiles = remember(historyEntries, dismissedVisitorUids, clearedVisitors) {
                aggregateVisitedProfilesFromHistory(
                    entries = historyEntries,
                    dismissedUids = dismissedVisitorUids.toSet(),
                    clearedAll = clearedVisitors,
                )
            }
            VisitorRecordRoute(
                myUid = myUid,
                actionApi = container?.weiboActionApi,
                visitedProfiles = visitedProfiles,
                onBack = { popRoute() },
                onOpenUser = { uid, name ->
                    if (uid.isNotBlank()) {
                        pushRoute(RippoRoute.UserProfile(uid = uid, screenName = name))
                    }
                },
                onRemoveVisited = { uid ->
                    dismissedVisitorUids = (dismissedVisitorUids + uid).distinct()
                },
                onClearVisited = {
                    clearedVisitors = true
                    dismissedVisitorUids = emptyList()
                },
            )
        }

        RippoRoute.DrawerMenuCustomize -> {
            DrawerMenuCustomizeScreen(
                order = drawerMenuOrder,
                hidden = drawerMenuHidden,
                onBack = { popRoute() },
                onSave = { order, hidden ->
                    val normalizedOrder = normalizeDrawerMenuOrder(order)
                    val normalizedHidden = normalizeDrawerMenuHidden(hidden)
                    drawerMenuOrder = normalizedOrder
                    drawerMenuHidden = normalizedHidden
                    if (container != null) {
                        val saveToken = ++drawerSaveToken
                        drawerSaveInFlight = true
                        scope.launch {
                            try {
                                container.preferencesRepository.setDrawerMenuConfig(
                                    order = normalizedOrder,
                                    hidden = normalizedHidden.toSet(),
                                )
                            } finally {
                                if (drawerSaveToken == saveToken) {
                                    drawerSaveInFlight = false
                                }
                            }
                        }
                    }
                    popRoute()
                },
            )
        }

        is RippoRoute.ChatThread -> {
            ChatThreadRoute(
                peerUid = route.peerUid,
                peerName = route.peerName,
                actionApi = container?.weiboActionApi,
                onBack = { popRoute() },
                enterToSendEnabled = preferences.state.directMessageEnterToSend,
                isGroup = route.isGroup,
                myUidProvider = { currentSessionSnapshot().uid },
            )
        }

        RippoRoute.Favorites -> {
            FavoritesRoute(
                actionApi = container?.weiboActionApi,
                onBack = { popRoute() },
                onOpenPost = { post ->
                    postCache[post.id] = post
                    pushRoute(RippoRoute.PostDetail(post))
                },
                onRetweetedPostClick = { target -> openPostDetail(target) },
                showSourceTail = preferences.state.showSourceTail,
                showAbsoluteTime = preferences.state.showAbsoluteTime,
                postCardStyle = preferences.state.postCardStyle,
                showPostActionButtons = preferences.state.showPostActionButtons,
                showPostFavoriteButton = preferences.state.showPostFavoriteButton,
                showPostNameIcons = preferences.state.showPostNameIcons,
                likeByLongPress = preferences.state.likeByLongPress,
                imageAdaptNightMode = preferences.state.imageAdaptNightMode,
                imageLoadQuality = preferences.state.imageLoadQuality,
                postAvatarStyle = preferences.state.postAvatarStyle,
                postLeftIndent = preferences.state.postLeftIndent,
                postNameBold = preferences.state.postNameBold,
                postNameFollowsTheme = preferences.state.postNameFollowsTheme,
                showRemarkWithName = preferences.state.showRemarkWithName,
                cardStyleDivider = preferences.state.cardStyleDivider,
            )
        }

        RippoRoute.Drafts -> {
            DraftsRoute(
                accountUid = draftsAccountUid(sessionSnapshot.uid, profileState.currentUser.id),
                draftStore = container?.draftStore,
                onBack = { popRoute() },
                onContinueDraft = { draft ->
                    pushRoute(
                        RippoRoute.Compose(
                            mode = draftModeToComposeMode(draft.mode),
                            draft = draft,
                        )
                    )
                },
            )
        }

        is RippoRoute.UserProfile -> {
            val userProfileRouteState = remember(routeEntryId, container) {
                userProfileRouteStates.getOrPut(routeEntryId) {
                    UserProfileRouteState(
                        viewModel = UserProfileViewModel(
                            dataSource = container?.weiboActionApi?.let(::WeiboUserProfileDataSource),
                            uid = route.uid,
                            screenName = route.screenName,
                            coroutineScope = scope,
                        ),
                    )
                }
            }
            val currentActiveUid = sessionSnapshot.uid?.takeIf { it.isNotBlank() }
                ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
            UserProfileRoute(
                uid = route.uid,
                screenName = route.screenName,
                actionApi = container?.weiboActionApi,
                onBack = { popRoute() },
                onOpenPost = { post ->
                    postCache[post.id] = post
                    pushRoute(RippoRoute.PostDetail(post))
                },
                onCommentClick = { post ->
                    pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                },
                onFollowingClick = {
                    val targetUid = route.uid?.trim().orEmpty()
                    if (targetUid.isNotEmpty()) {
                        pushRoute(
                            RippoRoute.FollowList(
                                uid = targetUid,
                                screenName = route.screenName.orEmpty(),
                                isFollowers = false,
                            )
                        )
                    }
                },
                onFollowersClick = {
                    val targetUid = route.uid?.trim().orEmpty()
                    if (targetUid.isNotEmpty()) {
                        pushRoute(
                            RippoRoute.FollowList(
                                uid = targetUid,
                                screenName = route.screenName.orEmpty(),
                                isFollowers = true,
                            )
                        )
                    }
                },
                onOpenChat = { targetUid, targetName ->
                    if (targetUid.isNotBlank()) {
                        pushRoute(RippoRoute.ChatThread(peerUid = targetUid, peerName = targetName))
                    }
                },
                currentUid = currentActiveUid,
                onMediaClick = { mediaList, index ->
                    val safeIndex = index.coerceIn(0, (mediaList.size - 1).coerceAtLeast(0))
                    val clicked = mediaList.getOrNull(safeIndex)
                    if (clicked != null && clicked.type == MediaType.VIDEO) {
                        pushRoute(RippoRoute.VideoPlayer(media = clicked, title = route.screenName.orEmpty()))
                    } else {
                        val images = mediaList.filter { it.type != MediaType.VIDEO }
                        if (images.isNotEmpty()) {
                            val imgIndex = clicked?.let { c -> images.indexOfFirst { it.id == c.id }.coerceAtLeast(0) } ?: 0
                            pushRoute(
                                RippoRoute.ImageViewer(
                                    mediaList = images,
                                    initialIndex = imgIndex,
                                    source = ImageViewerSource.FEED,
                                )
                            )
                        }
                    }
                },
                onLoadLongText = loadLongText,
                showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                showSourceTail = latestPrefs.state.showSourceTail,
                postAvatarStyle = latestPrefs.state.postAvatarStyle,
                postLeftIndent = latestPrefs.state.postLeftIndent,
                postNameBold = latestPrefs.state.postNameBold,
                postNameFollowsTheme = latestPrefs.state.postNameFollowsTheme,
                showRemarkWithName = latestPrefs.state.showRemarkWithName,
                cardStyleDivider = latestPrefs.state.cardStyleDivider,
                postCardStyle = latestPrefs.state.postCardStyle,
                showPostActionButtons = latestPrefs.state.showPostActionButtons,
                showPostFavoriteButton = latestPrefs.state.showPostFavoriteButton,
                showPostNameIcons = latestPrefs.state.showPostNameIcons,
                likeByLongPress = latestPrefs.state.likeByLongPress,
                imageAdaptNightMode = latestPrefs.state.imageAdaptNightMode,
                imageLoadQuality = latestPrefs.state.imageLoadQuality,
                previewHotComments = latestPrefs.state.previewHotComments,
                ipLocationPosition = latestPrefs.state.ipLocationPosition,
                onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                onRetweetedPostClick = { target -> openPostDetail(target) },
                externalViewModel = userProfileRouteState.viewModel,
                externalListState = userProfileRouteState.listState,
            )
        }

        is RippoRoute.FollowList -> {
            val followListRouteState = remember(routeEntryId, container) {
                followListRouteStates.getOrPut(routeEntryId) {
                    FollowListRouteState(
                        viewModel = FollowListViewModel(
                            uid = route.uid,
                            isFollowers = route.isFollowers,
                            dataSource = container?.weiboActionApi?.let(::WeiboFollowListDataSource),
                            coroutineScope = scope,
                            expectedTotalCount = route.expectedTotalCount,
                        ),
                    )
                }
            }
            FollowListRoute(
                uid = route.uid,
                screenName = route.screenName,
                isFollowers = route.isFollowers,
                actionApi = container?.weiboActionApi,
                expectedTotalCount = route.expectedTotalCount,
                onBack = { popRoute() },
                onOpenUser = { user ->
                    pushRoute(
                        RippoRoute.UserProfile(
                            uid = user.id.takeIf { it.isNotBlank() },
                            screenName = user.screenName,
                        )
                    )
                },
                onLoginClick = { pushRoute(RippoRoute.Login) },
                externalViewModel = followListRouteState.viewModel,
                externalListState = followListRouteState.listState,
            )
        }

        is RippoRoute.SuperTopicFeed -> {
            val superTopicRouteState = remember(routeEntryId, container) {
                superTopicRouteStates.getOrPut(routeEntryId) {
                    SuperTopicRouteState(
                        viewModel = SuperTopicFeedViewModel(
                            dataSource = container?.weiboActionApi?.let(::WeiboSuperTopicFeedDataSource),
                            containerId = route.containerId,
                            topicName = route.topicName,
                            coroutineScope = scope,
                        ),
                    )
                }
            }
            SuperTopicFeedRoute(
                containerId = route.containerId,
                topicName = route.topicName,
                actionApi = container?.weiboActionApi,
                onBack = { popRoute() },
                onOpenPost = { post ->
                    postCache[post.id] = post
                    pushRoute(RippoRoute.PostDetail(post))
                },
                onCommentClick = { post ->
                    pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                },
                onMediaClick = { mediaList, index ->
                    val safeIndex = index.coerceIn(0, (mediaList.size - 1).coerceAtLeast(0))
                    val clicked = mediaList.getOrNull(safeIndex)
                    if (clicked != null && clicked.type == MediaType.VIDEO) {
                        pushRoute(RippoRoute.VideoPlayer(media = clicked, title = route.topicName))
                    } else {
                        val images = mediaList.filter { it.type != MediaType.VIDEO }
                        if (images.isNotEmpty()) {
                            val imgIndex = clicked?.let { c -> images.indexOfFirst { it.id == c.id }.coerceAtLeast(0) } ?: 0
                            pushRoute(
                                RippoRoute.ImageViewer(
                                    mediaList = images,
                                    initialIndex = imgIndex,
                                    source = ImageViewerSource.FEED,
                                )
                            )
                        }
                    }
                },
                onLoadLongText = loadLongText,
                showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                showSourceTail = latestPrefs.state.showSourceTail,
                postAvatarStyle = latestPrefs.state.postAvatarStyle,
                postLeftIndent = latestPrefs.state.postLeftIndent,
                postNameBold = latestPrefs.state.postNameBold,
                postNameFollowsTheme = latestPrefs.state.postNameFollowsTheme,
                showRemarkWithName = latestPrefs.state.showRemarkWithName,
                cardStyleDivider = latestPrefs.state.cardStyleDivider,
                postCardStyle = latestPrefs.state.postCardStyle,
                showPostActionButtons = latestPrefs.state.showPostActionButtons,
                showPostFavoriteButton = latestPrefs.state.showPostFavoriteButton,
                showPostNameIcons = latestPrefs.state.showPostNameIcons,
                likeByLongPress = latestPrefs.state.likeByLongPress,
                imageAdaptNightMode = latestPrefs.state.imageAdaptNightMode,
                imageLoadQuality = latestPrefs.state.imageLoadQuality,
                previewHotComments = latestPrefs.state.previewHotComments,
                ipLocationPosition = latestPrefs.state.ipLocationPosition,
                onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                onRetweetedPostClick = { target -> openPostDetail(target) },
                externalViewModel = superTopicRouteState.viewModel,
                externalListState = superTopicRouteState.listState,
            )
        }

        is RippoRoute.InAppBrowser -> {
            InAppBrowserScreen(
                url = route.url,
                onBack = { popRoute() },
                forceNightMode = preferences.state.forceInAppBrowserNightMode,
                optimizeShortLinks = preferences.state.optimizeInAppBrowserShortLinks,
            )
        }

        RippoRoute.Changelog -> {
            ChangelogScreen(onBack = { popRoute() })
        }

        RippoRoute.SettingsHome -> {
            val activeRulesCount = filterState.filterConfig.keywords.count { it.enabled } +
                filterState.filterConfig.mutedUsers.count { it.enabled } +
                filterState.filterConfig.mutedTopics.size +
                filterState.filterConfig.mutedSources.size
            SettingsHomeScreen(
                onBack = { popRoute() },
                onSelectCategory = { category ->
                    pushRoute(RippoRoute.SettingsSection(category))
                },
                accountSummary = if (sessionSnapshot.hasValidSession) {
                    "已登录 ${profileState.currentUser.screenName} · 本机加密隔离保存"
                } else {
                    "未登录 · 凭据仅保存于本地加密存储"
                },
                filterSummary = "已配置 $activeRulesCount 条屏蔽规则",
                cacheSizeText = cacheSizeText,
                preferences = preferences.state,
                versionName = "v${BuildConfig.VERSION_NAME}",
                onOpenThemeStyle = { pushRoute(RippoRoute.ThemeStyle) },
            )
        }

        is RippoRoute.SettingsSection -> {
            when (route.category) {
                SettingsCategory.ACCOUNT -> {
                    AccountSettingsScreen(
                        accounts = profileAccountsToSettingsItems(profileState.accounts),
                        onOpenLogin = { pushRoute(RippoRoute.Login) },
                        onImportCookie = { pushRoute(RippoRoute.Login) },
                        onSwitchAccount = { uid -> profileViewModel.switchAccount(uid) },
                        onRemoveAccount = { uid -> profileViewModel.removeAccount(uid) },
                        onReauthAccount = { _ -> pushRoute(RippoRoute.Login) },
                        onLogoutCurrent = {
                            profileState.currentUser.id
                                .takeIf { it.isNotBlank() }
                                ?.let { profileViewModel.removeAccount(it) }
                        },
                        onRefreshProfile = { profileViewModel.refresh() },
                        onClearAllCache = {
                            scope.launch {
                                clearAppCacheDir(context)
                                cacheSizeText = computeCacheSizeLabel(context)
                            }
                        },
                        cacheSizeText = cacheSizeText,
                        sessionValidity = profileSessionValidity,
                        onCheckSessionValidity = { profileViewModel.checkSessionValidity() },
                        removingAccountUid = profileRemovingAccountUid,
                        errorMessage = profileErrorMessage,
                        onDismissError = { profileViewModel.clearError() },
                        onBack = { popRoute() },
                    )
                }

                SettingsCategory.BASIC -> BasicSettingsRouteBody()

                SettingsCategory.READING -> ReadingHabitsRouteBody()

                SettingsCategory.APPEARANCE -> {
                    AppearanceSettingsScreen(
                        preferences = preferences.state.copy(
                            themeMode = themeMode.toDomainThemeMode(),
                            densityMode = densityMode.toDomainDensityMode(),
                        ),
                        ipLocationPosition = preferences.state.ipLocationPosition,
                        onIpLocationPositionChange = { position ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setIpLocationPosition(position)
                                }
                            }
                        },
                        onThemeModeChange = { mode ->
                            onThemeChange(mode.toUiThemeMode())
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setThemeMode(mode) }
                            }
                        },
                        onDensityModeChange = { mode ->
                            onDensityChange(mode.toUiDensityMode())
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDensityMode(mode) }
                            }
                        },
                        onFontScaleChange = { scale ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setFontScale(scale) }
                            }
                        },
                        onLineHeightChange = { multiplier ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setLineHeightMultiplier(multiplier)
                                }
                            }
                        },
                        onShowAbsoluteTimeChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setShowAbsoluteTime(enabled) }
                            }
                        },
                        onShowSourceTailChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setShowSourceTail(enabled) }
                            }
                        },
                        onPostCardStyleChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostCardStyle(enabled) }
                            }
                        },
                        onShowPostActionButtonsChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setShowPostActionButtons(enabled)
                                }
                            }
                        },
                        onShowPostFavoriteButtonChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setShowPostFavoriteButton(enabled)
                                }
                            }
                        },
                        onShowPostNameIconsChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setShowPostNameIcons(enabled) }
                            }
                        },
                        onOpenThemeStyle = { pushRoute(RippoRoute.ThemeStyle) },
                        onPostAvatarStyleChange = { style ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostAvatarStyle(style) }
                            }
                        },
                        onPostLeftIndentChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostLeftIndent(enabled) }
                            }
                        },
                        onPostNameBoldChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostNameBold(enabled) }
                            }
                        },
                        onPostNameFollowsThemeChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostNameFollowsTheme(enabled) }
                            }
                        },
                        onShowRemarkWithNameChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setShowRemarkWithName(enabled) }
                            }
                        },
                        onCardStyleDividerChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setCardStyleDivider(enabled) }
                            }
                        },
                        onBack = { popRoute() },
                    )
                }

                SettingsCategory.NAVIGATION -> {
                    NavigationSettingsScreen(
                        preferences = preferences.state.copy(
                            visibleTabs = visibleTabs.map { it.toDomainBottomTab() },
                        ),
                        onVisibleTabsChange = { tabs ->
                            onVisibleTabsChange(tabs.map { it.toUiBottomTab() })
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setVisibleTabs(tabs) }
                            }
                        },
                        onStartupTabChange = { tab ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setStartupTab(tab) }
                            }
                        },
                        onDoubleTapHomeRefreshChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setDoubleTapHomeRefresh(enabled)
                                }
                            }
                        },
                        onAutoHideTopBarChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setAutoHideTopBar(enabled) }
                            }
                        },
                        onBottomBarIconOnlyChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setBottomBarIconOnly(enabled)
                                }
                            }
                        },
                        onNavBarModeChange = { mode ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setNavBarMode(mode) }
                            }
                        },
                        onHideNavBarOnScrollChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHideNavBarOnScroll(enabled)
                                }
                            }
                        },
                        onKeepTitleOnScrollChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setKeepTitleOnScroll(enabled)
                                }
                            }
                        },
                        onHomeFabModeChange = { mode ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHomeFabMode(mode) }
                            }
                        },
                        onHideHotBlockChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHideHotBlock(enabled) }
                            }
                        },
                        onHideHotSearchBlockChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHideHotSearchBlock(enabled)
                                }
                            }
                        },
                        onBottomTabShowDiscoverChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setBottomTabShowDiscover(enabled)
                                }
                            }
                        },
                        onBottomTabShowProfileChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setBottomTabShowProfile(enabled)
                                }
                            }
                        },
                        onDrawerFromLeftChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDrawerFromLeft(enabled) }
                            }
                        },
                        onFabLeftChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setFabLeft(enabled) }
                            }
                        },
                        onDrawerCoverStyleChange = { style ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDrawerCoverStyle(style) }
                            }
                        },
                        onHideFrequentVisitsChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHideFrequentVisits(enabled) }
                            }
                        },
                        onOpenDrawerMenuCustomize = { pushRoute(RippoRoute.DrawerMenuCustomize) },
                        dualCapsuleTopBar = preferences.state.dualCapsuleTopBar,
                        onDualCapsuleTopBarChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDualCapsuleTopBar(enabled) }
                            }
                        },
                        immersiveStatusBar = preferences.state.immersiveStatusBar,
                        onImmersiveStatusBarChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setImmersiveStatusBar(enabled) }
                            }
                        },
                        navBarFollowThemeColor = preferences.state.navBarFollowThemeColor,
                        onNavBarFollowThemeColorChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setNavBarFollowThemeColor(enabled) }
                            }
                        },
                        fastScrollEnabled = preferences.state.fastScrollEnabled,
                        onFastScrollEnabledChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setFastScrollEnabled(enabled) }
                            }
                        },
                        pipCloseButtonOnLeft = preferences.state.pipCloseButtonOnLeft,
                        onPipCloseButtonOnLeftChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPipCloseButtonOnLeft(enabled) }
                            }
                        },
                        hideShareFriendList = preferences.state.hideShareFriendList,
                        onHideShareFriendListChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHideShareFriendList(enabled) }
                            }
                        },
                        onBack = { popRoute() },
                    )
                }

                SettingsCategory.FILTER -> {
                    FilterCenterScreen(
                        filterConfig = filterState.filterConfig,
                        onHideAdsChange = { filterViewModel.setHideAds(it) },
                        onHideHotSearchChange = { filterViewModel.setHideHotSearch(it) },
                        onHideRecommendationsChange = { filterViewModel.setHideRecommendations(it) },
                        onAddKeyword = { filterViewModel.addKeyword(it) },
                        onToggleKeyword = { text, enabled -> filterViewModel.toggleKeyword(text, enabled) },
                        onRemoveKeyword = { filterViewModel.removeKeyword(it) },
                        onAddMutedUser = { filterViewModel.addMutedUser(it) },
                        onToggleMutedUser = { uid, enabled -> filterViewModel.toggleMutedUser(uid, enabled) },
                        onRemoveMutedUser = { filterViewModel.removeMutedUser(it) },
                        onAddMutedTopic = { filterViewModel.addMutedTopic(it) },
                        onRemoveMutedTopic = { filterViewModel.removeMutedTopic(it) },
                        onAddMutedSource = { filterViewModel.addMutedSource(it) },
                        onRemoveMutedSource = { filterViewModel.removeMutedSource(it) },
                        onExportJson = {
                            backupDialogInitialJson = filterViewModel.exportJson()
                            showBackupDialog = true
                        },
                        onImportJson = {
                            backupDialogInitialJson = null
                            showBackupDialog = true
                        },
                        onOpenPrivacyUrl = { _, url ->
                            pushRoute(RippoRoute.InAppBrowser(url))
                        },
                        onBack = { popRoute() },
                    )
                }

                SettingsCategory.MEDIA,
                SettingsCategory.DATA_CACHE,
                SettingsCategory.ABOUT,
                -> {
                    MediaAndDataSettingsScreen(
                        preferences = preferences.state,
                        onUnwatermarkedOriginalSaveChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setUnwatermarkedOriginalSave(enabled)
                                }
                            }
                        },
                        onAutoPlayLivePhotoChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setAutoPlayLivePhoto(enabled)
                                }
                            }
                        },
                        onDefaultVideoSpeedChange = { speed ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setDefaultVideoSpeed(speed)
                                }
                            }
                        },
                        onPreloadEnabledChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPreloadEnabled(enabled) }
                            }
                        },
                        onPreloadThresholdChange = { threshold ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setPreloadThreshold(threshold)
                                }
                            }
                        },
                        onAutoPlayMediaModeChange = { mode ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setAutoPlayMediaMode(mode) }
                            }
                        },
                        onImageLoadQualityChange = { quality ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setImageLoadQuality(quality) }
                            }
                        },
                        onLongPressVideoSpeedChange = { speed ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setLongPressVideoSpeed(speed)
                                }
                            }
                        },
                        onHomeTimelineCountChange = { count ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHomeTimelineCount(count)
                                }
                            }
                        },
                        onDisplayCommentImagesChange = { display ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setDisplayCommentImages(display)
                                }
                            }
                        },
                        onUploadImageQualityChange = { quality ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setUploadImageQuality(quality)
                                }
                            }
                        },
                        onImproveLargeImageQualityChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setImproveLargeImageQuality(enabled)
                                }
                            }
                        },
                        onOpenChangelog = { pushRoute(RippoRoute.Changelog) },
                        onHistoryRetentionDaysChange = { days ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHistoryRetentionDays(days)
                                    if (days > 0) {
                                        container.browseHistoryStore.pruneExpired(days)
                                    }
                                }
                            }
                        },
                        onClearCache = {
                            scope.launch {
                                clearAppCacheDir(context)
                                cacheSizeText = computeCacheSizeLabel(context)
                            }
                        },
                        onExportDiagnosticLog = {
                            diagnosticSummary = buildRedactedDiagnosticSummary(
                                preferences = preferences,
                                filterConfig = filterState.filterConfig,
                                hasValidSession = currentSessionSnapshot().hasValidSession,
                                cacheSizeText = cacheSizeText,
                            )
                        },
                        onBack = { popRoute() },
                        defaultVideoQualityLabel = defaultVideoQuality.label,
                        onDefaultVideoQualityChange = { name ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDefaultVideoQuality(name) }
                            } else {
                                localVideoQuality = videoQualityFromName(name)
                            }
                        },
                        onCycleVideoQuality = {
                            val entries = VideoQuality.entries
                            val next = entries[(defaultVideoQuality.ordinal + 1) % entries.size]
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDefaultVideoQuality(next.name) }
                            } else {
                                localVideoQuality = next
                            }
                        },
                        cacheSizeText = cacheSizeText,
                        appVersion = BuildConfig.VERSION_NAME,
                        screenTitle = route.category.title,
                        category = route.category,
                    )
                }
            }
        }

        RippoRoute.ThemeStyle -> ThemeStyleRouteBody()

        RippoRoute.BasicSettings -> BasicSettingsRouteBody()

        RippoRoute.ReadingHabits -> ReadingHabitsRouteBody()

        is RippoRoute.MessageCategory -> {
            MessageCategoryScreen(
                category = route.category,
                state = messageState,
                callbacks = buildMessageCallbacks(),
                isRefreshing = messageRefreshing,
                showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                onBack = { popRoute() },
            )
        }

        RippoRoute.MainTabs -> {
            val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
            val drawerIsNightMode = themeMode == UiThemeMode.DARK || themeMode == UiThemeMode.AMOLED_BLACK
            val drawerUid = sessionSnapshot.uid?.takeIf { it.isNotBlank() }
                ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
                ?: ""
            val historyUid = drawerUid.ifBlank { "guest" }
            val historyEntries by remember(container, historyUid) {
                if (container != null) {
                    container.browseHistoryStore.observe(historyUid, limit = 50)
                } else {
                    kotlinx.coroutines.flow.emptyFlow()
                }
            }.collectAsState(initial = emptyList())
            val frequentVisits = remember(historyEntries, latestPrefs.state.hideFrequentVisits) {
                if (latestPrefs.state.hideFrequentVisits) {
                    emptyList()
                } else {
                    historyEntries
                        .asSequence()
                        .map { it.post.author }
                        .filter { it.id.isNotBlank() }
                        .distinctBy { it.id }
                        .take(6)
                        .map { author ->
                            DrawerFrequentVisit(
                                uid = author.id,
                                screenName = author.remark.ifBlank { author.screenName }.ifBlank { "微博用户" },
                            )
                        }
                        .toList()
                }
            }
            val openDrawer: () -> Unit = {
                scope.launch {
                    drawerState.animateTo(DrawerValue.Open, tween(280, easing = EaseSlide))
                }
            }
            val closeDrawer: () -> Unit = {
                scope.launch {
                    drawerState.animateTo(DrawerValue.Closed, tween(240, easing = EaseSlide))
                }
            }
            fun drawerNavigate(route: RippoRoute) {
                // V6.6 #4：立刻取消抽屉开启动画并 snap 关闭，避免 push 后在半开状态被保存、回退时闪现打开的抽屉。
                pushRoute(route)
                scope.launch { drawerState.snapTo(DrawerValue.Closed) }
            }
            LaunchedEffect(routeStack.size) {
                if (
                    routeStack.size > 1 &&
                    (drawerState.currentValue != DrawerValue.Closed ||
                        drawerState.targetValue != DrawerValue.Closed)
                ) {
                    drawerState.snapTo(DrawerValue.Closed)
                }
            }

            // W5C-2：主功能区 HorizontalPager。页序跟随 visibleTabs（逻辑 key: home/groups/
            // message/discover/profile），按逻辑 key 持久化当前页，避免动态增删页时错跳。
            val initialMainPage = remember {
                visibleTabs.indexOf(selectedTab).coerceAtLeast(0)
            }
            val pagerState = rememberPagerState(
                initialPage = initialMainPage,
                pageCount = { visibleTabs.size },
            )
            // V6.6 #4：按逻辑 key（而非易变的页下标）记录已访问主 Tab，并预置首屏当前 Tab，
            // 避免切换/增删 Tab 或回退时出现空白帧或误将旧下标映射为其他页面。
            val visitedMainTabKeys = remember {
                mutableStateListOf<String>().apply {
                    visibleTabs.getOrNull(initialMainPage)?.mainTabLogicalKey?.let(::add)
                }
            }
            var settledVisibleTabs by remember { mutableStateOf(visibleTabs) }
            var lastSettledTab by remember { mutableStateOf<UiBottomTab?>(null) }
            // 横滑落稳 → 回写 selectedTab（底栏高亮实时同步）；visibleTabs 变化时先对齐目标页再允许回写。
            LaunchedEffect(pagerState.settledPage, visibleTabs) {
                if (visibleTabs != settledVisibleTabs) {
                    val target = visibleTabs.indexOf(selectedTab).coerceAtLeast(0)
                    settledVisibleTabs = visibleTabs
                    visibleTabs.getOrNull(target)?.mainTabLogicalKey?.let { key ->
                        if (key !in visitedMainTabKeys) visitedMainTabKeys.add(key)
                    }
                    if (pagerState.currentPage != target) {
                        pagerState.scrollToPage(target)
                    }
                    lastSettledTab = visibleTabs.getOrNull(target)
                    return@LaunchedEffect
                }
                val settledTab = visibleTabs.getOrNull(pagerState.settledPage) ?: return@LaunchedEffect
                if (settledTab.mainTabLogicalKey !in visitedMainTabKeys) {
                    visitedMainTabKeys.add(settledTab.mainTabLogicalKey)
                }
                if (selectedTab != settledTab) selectedTab = settledTab
                // 手势守卫 3：仅在真正切换了主 Tab 时展开顶/底栏，避免同页重挂/回退误触复位。
                if (lastSettledTab != null && lastSettledTab != settledTab && !isUnderlayPreview) {
                    feedScrollCollapseState.reset()
                }
                lastSettledTab = settledTab
            }

            // W5C-1：MainTabs 外层 ModalNavigationDrawer（宽 ~78% 上限 300dp、280ms 开 / 240ms 关、遮罩 0.45f）。
            // W5C-2 手势守卫 1：仅 `routeStack.size == 1` 且（抽屉已开 或 pager 当前第 0 页）时允许
            // 右滑拉出侧栏；第 1+ 页（分组 / 消息）右滑必定流畅切回左侧主页面。
            // W5E-2b：drawerFromLeft=false 时把外层布局方向镜像为 Rtl，ModalNavigationDrawer
            // 自动把抽屉换到右侧；主内容区再还原 Ltr，正文方向不受影响。
            val drawerLayoutDirection =
                if (latestPrefs.state.drawerFromLeft) LayoutDirection.Ltr else LayoutDirection.Rtl
            CompositionLocalProvider(LocalLayoutDirection provides drawerLayoutDirection) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = routeStack.size == 1 &&
                    drawerPagerEdgeGesturesEnabled(
                        latestPrefs.state.drawerFromLeft,
                        pagerState.currentPage,
                        visibleTabs.size,
                        drawerState.isOpen,
                    ),
                scrimColor = Color.Black.copy(alpha = 0.45f),
                drawerContent = {
                    ModalDrawerSheet(
                        drawerState = drawerState,
                        modifier = Modifier
                            .fillMaxWidth(0.78f)
                            .widthIn(max = 300.dp),
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                        drawerContentColor = MaterialTheme.colorScheme.onSurface,
                        drawerTonalElevation = 0.dp,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        MainDrawerContent(
                            state = MainDrawerUiState(
                                displayName = profileDisplayName(profileState.currentUser.screenName),
                                avatarUrl = profileState.currentUser.avatarUrl,
                                accounts = profileState.accounts,
                                menuOrder = drawerMenuOrder,
                                menuHidden = drawerMenuHidden,
                                isNightMode = drawerIsNightMode,
                                frequentVisits = frequentVisits,
                            ),
                            callbacks = MainDrawerCallbacks(
                                onOpenMyProfile = {
                                    if (drawerUid.isNotBlank()) {
                                        drawerNavigate(
                                            RippoRoute.UserProfile(
                                                uid = drawerUid,
                                                screenName = profileState.currentUser.screenName,
                                            )
                                        )
                                    } else {
                                        drawerNavigate(RippoRoute.Login)
                                    }
                                },
                                onOpenFavorites = { drawerNavigate(RippoRoute.Favorites) },
                                onOpenFollowing = {
                                    if (drawerUid.isNotBlank()) {
                                        drawerNavigate(
                                            RippoRoute.FollowList(
                                                uid = drawerUid,
                                                screenName = profileState.currentUser.screenName,
                                                isFollowers = false,
                                                expectedTotalCount = profileState.followingCount.takeIf { it > 0 },
                                            )
                                        )
                                    } else {
                                        drawerNavigate(RippoRoute.Login)
                                    }
                                },
                                onOpenSuperTopics = {
                                    drawerNavigate(RippoRoute.Discover(DiscoverTab.SUPER_TOPICS))
                                },
                                onOpenHotSearch = {
                                    drawerNavigate(RippoRoute.Discover(DiscoverTab.HOT_SEARCH))
                                },
                                onOpenVisitors = { drawerNavigate(RippoRoute.VisitorRecord) },
                                onOpenBrowseHistory = { drawerNavigate(RippoRoute.BrowseHistory) },
                                onOpenReadLater = { drawerNavigate(RippoRoute.ReadLater) },
                                onOpenContentFilter = {
                                    drawerNavigate(RippoRoute.SettingsSection(SettingsCategory.FILTER))
                                },
                                onOpenDrafts = { drawerNavigate(RippoRoute.Drafts) },
                                onOpenThemeStyle = {
                                    drawerNavigate(RippoRoute.ThemeStyle)
                                },
                                onNightModeChange = { dark ->
                                    val target = when {
                                        !dark -> UiThemeMode.LIGHT
                                        latestPrefs.state.nightBackground.trim().equals("AMOLED", ignoreCase = true) ->
                                            UiThemeMode.AMOLED_BLACK
                                        else -> UiThemeMode.DARK
                                    }
                                    onThemeChange(target)
                                    if (container != null) {
                                        scope.launch {
                                            container.preferencesRepository.setNightModeFollowSystem(false)
                                        }
                                    }
                                },
                                onOpenSettings = { drawerNavigate(RippoRoute.SettingsHome) },
                                onSwitchAccount = { uid -> profileViewModel.switchAccount(uid) },
                                onAddAccount = { drawerNavigate(RippoRoute.Login) },
                                onImportCookie = { drawerNavigate(RippoRoute.Login) },
                                onManageAccounts = {
                                    drawerNavigate(RippoRoute.SettingsSection(SettingsCategory.ACCOUNT))
                                },
                                onOpenMenuCustomize = { drawerNavigate(RippoRoute.DrawerMenuCustomize) },
                                onOpenFrequentVisit = { uid ->
                                    val name = frequentVisits.firstOrNull { it.uid == uid }?.screenName
                                    drawerNavigate(RippoRoute.UserProfile(uid = uid, screenName = name))
                                },
                            ),
                            coverStyle = latestPrefs.state.drawerCoverStyle,
                            drawerFromLeft = latestPrefs.state.drawerFromLeft,
                            hideFrequentVisits = latestPrefs.state.hideFrequentVisits,
                        )
                    }
                },
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    val navBarMode = RippoNavBarMode.fromKey(latestPrefs.state.navBarMode)
                    val handleTabSelected: (UiBottomTab) -> Unit = { tab ->
                        selectedTab = tab
                        if (tab.mainTabLogicalKey !in visitedMainTabKeys) {
                            visitedMainTabKeys.add(tab.mainTabLogicalKey)
                        }
                        val target = visibleTabs.indexOf(tab)
                        if (target >= 0) {
                            scope.launch { pagerState.animateScrollToPage(target) }
                        }
                    }
                    fun triggerHomeRefreshOnce() {
                        val nowMs = android.os.SystemClock.uptimeMillis()
                        if (shouldFireDedupedRefresh(lastHomeRefreshTriggerMs, nowMs)) {
                            lastHomeRefreshTriggerMs = nowMs
                            feedViewModel.refresh()
                        }
                    }
                    val handleHomeDoubleTap: () -> Unit = {
                        val plan = resolveHomeReselectPlan(
                            firstVisibleItemIndex = feedHomeListState.firstVisibleItemIndex,
                            firstVisibleItemScrollOffset = feedHomeListState.firstVisibleItemScrollOffset,
                            homeTabReselectAction = latestPrefs.state.homeTabReselectAction,
                            fromDoubleTap = true,
                            doubleTapHomeRefresh = latestPrefs.state.doubleTapHomeRefresh,
                        )
                        if (plan.shouldResetCollapse) {
                            feedScrollCollapseState.reset()
                        }
                        if (plan.shouldScrollToTop) {
                            scrollToTopTriggers[UiBottomTab.HOME] =
                                (scrollToTopTriggers[UiBottomTab.HOME] ?: 0) + 1
                        }
                        if (plan.shouldRefresh) {
                            triggerHomeRefreshOnce()
                        }
                    }
                    val handleActiveTabReselected: (UiBottomTab) -> Unit = { tab ->
                        when (tab) {
                            UiBottomTab.HOME -> {
                                val plan = resolveHomeReselectPlan(
                                    firstVisibleItemIndex = feedHomeListState.firstVisibleItemIndex,
                                    firstVisibleItemScrollOffset = feedHomeListState.firstVisibleItemScrollOffset,
                                    homeTabReselectAction = latestPrefs.state.homeTabReselectAction,
                                )
                                if (plan.shouldResetCollapse) {
                                    feedScrollCollapseState.reset()
                                }
                                if (plan.shouldScrollToTop) {
                                    scrollToTopTriggers[UiBottomTab.HOME] =
                                        (scrollToTopTriggers[UiBottomTab.HOME] ?: 0) + 1
                                }
                                if (plan.shouldRefresh) {
                                    triggerHomeRefreshOnce()
                                }
                            }
                            UiBottomTab.GROUPS -> {
                                feedScrollCollapseState.reset()
                                feedViewModel.refreshGroupsPage()
                                scrollToTopTriggers[tab] = (scrollToTopTriggers[tab] ?: 0) + 1
                            }
                            UiBottomTab.DISCOVER -> {
                                feedScrollCollapseState.reset()
                                discoverViewModel.refresh()
                                scrollToTopTriggers[tab] = (scrollToTopTriggers[tab] ?: 0) + 1
                            }
                            UiBottomTab.MESSAGE -> {
                                feedScrollCollapseState.reset()
                                messageViewModel.refresh()
                                scrollToTopTriggers[tab] = (scrollToTopTriggers[tab] ?: 0) + 1
                            }
                            UiBottomTab.PROFILE -> {
                                feedScrollCollapseState.reset()
                                profileViewModel.refresh(refreshActiveTab = true)
                                scrollToTopTriggers[tab] = (scrollToTopTriggers[tab] ?: 0) + 1
                            }
                        }
                    }
                    Scaffold(
                    // Exclude statusBars so each top-level tab paints its own status-bar backdrop
                    // seamlessly matching its RippoTopBar (and canvas on Discover). Bottom inset is
                    // handled by RippoBottomBar itself when visible.
                    contentWindowInsets = if (navBarMode == RippoNavBarMode.BOTTOM) {
                        WindowInsets(0)
                    } else {
                        WindowInsets.navigationBars
                    },
                    topBar = {
                        if (navBarMode == RippoNavBarMode.TOP) {
                            RippoTopNavBar(
                                visibleTabs = visibleTabs,
                                selectedTab = selectedTab,
                                onTabSelected = handleTabSelected,
                                onHomeDoubleTap = handleHomeDoubleTap,
                                onActiveTabReselected = handleActiveTabReselected,
                                iconOnly = latestPrefs.state.bottomBarIconOnly,
                                scrollState = bottomBarScrollCollapseState,
                                visible = true,
                                motionEnabled = routeMotionEnabled,
                                followThemeColor = latestPrefs.state.navBarFollowThemeColor,
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                    },
                    bottomBar = {
                        if (navBarMode == RippoNavBarMode.BOTTOM) {
                            RippoBottomBar(
                                visibleTabs = visibleTabs,
                                selectedTab = selectedTab,
                                onTabSelected = handleTabSelected,
                                onHomeDoubleTap = handleHomeDoubleTap,
                                onActiveTabReselected = handleActiveTabReselected,
                                iconOnly = latestPrefs.state.bottomBarIconOnly,
                                scrollState = bottomBarScrollCollapseState,
                                navBarMode = RippoNavBarMode.BOTTOM,
                                visible = true,
                                motionEnabled = routeMotionEnabled,
                                followThemeColor = latestPrefs.state.navBarFollowThemeColor,
                            )
                        }
                    },
                ) { innerPadding ->
                    val contentModifier = Modifier.padding(innerPadding)
                    // W5C-2：主区 HorizontalPager 横滑切换（beyondViewportPageCount=1，逻辑 key）。
                    // W6E：MainTabs 作为栈项由外层按 entryId 的 SaveableStateProvider 保存，
                    // 首页/分组列表状态另由路由层提升持有，退出图片查看器返回仍保持阅读位置。
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        key = { pageIndex ->
                            visibleTabs.getOrNull(pageIndex)?.mainTabLogicalKey ?: "page_$pageIndex"
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .drawerPagerInterop(
                                drawerState,
                                pagerState,
                                latestPrefs.state.drawerFromLeft,
                                visibleTabs.size,
                                enabled = routeStack.size == 1,
                            ),
                    ) { pageIndex ->
                        // 首次滑入前只占位不组合（懒加载 + 避免相邻页重复的语义节点）。
                        val pageKey = visibleTabs.getOrNull(pageIndex)?.mainTabLogicalKey
                        if (
                            pagerState.currentPage == pageIndex ||
                            pagerState.targetPage == pageIndex ||
                            (pageKey != null && pageKey in visitedMainTabKeys)
                        ) {
                        // W5C-2 手势守卫 2：回顶等副作用只对 settledPage 生效。
                        val pageIsSettled = pagerState.settledPage == pageIndex
                        val tab = visibleTabs.getOrNull(pageIndex) ?: return@HorizontalPager
                        when (tab) {
                        UiBottomTab.HOME -> FeedScreen(
                            viewModel = feedViewModel,
                            externalListState = feedHomeListState,
                            homeFabMode = latestPrefs.state.homeFabMode,
                            fabLeft = latestPrefs.state.fabLeft,
                            hideFrequentVisits = latestPrefs.state.hideFrequentVisits,
                            scrollToTopTrigger = if (!isUnderlayPreview && pageIsSettled) {
                                scrollToTopTriggers[UiBottomTab.HOME] ?: 0
                            } else {
                                0
                            },
                            showSourceTail = latestPrefs.state.showSourceTail,
                            showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                            postAvatarStyle = latestPrefs.state.postAvatarStyle,
                            postLeftIndent = latestPrefs.state.postLeftIndent,
                            postNameBold = latestPrefs.state.postNameBold,
                            postNameFollowsTheme = latestPrefs.state.postNameFollowsTheme,
                            showRemarkWithName = latestPrefs.state.showRemarkWithName,
                            cardStyleDivider = latestPrefs.state.cardStyleDivider,
                            postCardStyle = latestPrefs.state.postCardStyle,
                            showPostActionButtons = latestPrefs.state.showPostActionButtons,
                            showPostFavoriteButton = latestPrefs.state.showPostFavoriteButton,
                            showPostNameIcons = latestPrefs.state.showPostNameIcons,
                            likeByLongPress = latestPrefs.state.likeByLongPress,
                            imageAdaptNightMode = latestPrefs.state.imageAdaptNightMode,
                            imageLoadQuality = latestPrefs.state.imageLoadQuality,
                            previewHotComments = latestPrefs.state.previewHotComments,
                            ipLocationPosition = latestPrefs.state.ipLocationPosition,
                            preloadEnabled = latestPrefs.state.preloadEnabled,
                            preloadThreshold = latestPrefs.state.preloadThreshold,
                            hasValidSession = if (container != null) sessionSnapshot.hasValidSession else true,
                            onOpenDrawer = openDrawer,
                            readLaterIds = readLaterIds,
                            onToggleReadLater = { post -> toggleReadLater(post) },
                            // W5C-2：首页顶栏 🔍 直达二级「发现」页（初始热搜 tab），不再依赖是否启用 DISCOVER 底栏。
                            onSearchClick = { pushRoute(RippoRoute.Discover(DiscoverTab.HOT_SEARCH)) },
                            onComposeClick = { pushRoute(RippoRoute.Compose()) },
                            onLoginClick = { pushRoute(RippoRoute.Login) },
                            onPostClick = { domainPost ->
                                postCache[domainPost.id] = domainPost
                                pushRoute(RippoRoute.PostDetail(domainPost))
                            },
                            onLikeClick = { post, onResult ->
                                if (container != null && currentSessionSnapshot().hasValidSession) {
                                    scope.launch {
                                        try {
                                            WeiboPostInteractionGateway(container.weiboActionApi)
                                                .setLiked(post.id, !post.isLiked)
                                            onResult(true)
                                        } catch (error: CancellationException) {
                                            throw error
                                        } catch (error: Exception) {
                                            onResult(false)
                                        }
                                    }
                                } else {
                                    onResult(false)
                                }
                            },
                            onBookmarkClick = { post, onResult ->
                                if (container != null && currentSessionSnapshot().hasValidSession) {
                                    scope.launch {
                                        try {
                                            WeiboPostInteractionGateway(container.weiboActionApi)
                                                .setFavorited(post.id, !post.isFavorited)
                                            onResult(true)
                                        } catch (error: CancellationException) {
                                            throw error
                                        } catch (error: Exception) {
                                            onResult(false)
                                        }
                                    }
                                } else {
                                    onResult(false)
                                }
                            },
                            onRepostClick = { post ->
                                pushRoute(RippoRoute.Compose(ComposeMode.REPOST, post))
                            },
                            onCommentClick = { post ->
                                pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                            },
                            onMediaClick = { post, mediaList, index ->
                                val target = resolveMediaOpenTarget(post, mediaList, index)
                                val video = target.video
                                if (video != null) {
                                    pushRoute(
                                        RippoRoute.VideoPlayer(
                                            media = video,
                                            title = post.author.screenName,
                                        )
                                    )
                                } else {
                                    pushRoute(
                                        RippoRoute.ImageViewer(
                                            mediaList = target.viewerList,
                                            initialIndex = target.viewerIndex,
                                            source = target.source,
                                        )
                                    )
                                }
                            },
                            onPageCardClick = { _, card ->
                                pageCardExternalUrl(card.pageUrl)?.let { url -> openExternalUrl(url) }
                            },
                            modifier = contentModifier,
                            scrollState = topBarScrollCollapseState,
                            applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                            onLoadLongText = loadLongText,
                            onAuthorClick = { post ->
                                pushRoute(
                                    RippoRoute.UserProfile(
                                        uid = post.author.id.takeIf { it.isNotBlank() },
                                        screenName = post.author.screenName,
                                    )
                                )
                            },
                            onMentionClick = { rawName ->
                                val cleanName = cleanMentionScreenNameForRoute(rawName)
                                if (cleanName.isNotEmpty()) {
                                    pushRoute(RippoRoute.UserProfile(uid = null, screenName = cleanName))
                                }
                            },
                            onTopicClick = { rawTopic ->
                                val cleanTopic = cleanTopicNameForRoute(rawTopic)
                                if (cleanTopic.isNotEmpty()) {
                                    pushRoute(RippoRoute.SuperTopicFeed(containerId = null, topicName = cleanTopic))
                                }
                            },
                            onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                            onRetweetedPostClick = { target -> openPostDetail(target) },
                            dualCapsuleTopBar = latestPrefs.state.dualCapsuleTopBar,
                        )

                        UiBottomTab.GROUPS -> {
                            val groupsPageGroupId = feedState.groupsPageSelectedGroupId
                                .takeIf { it.isNotBlank() }
                                ?: feedState.groups.firstOrNull { it.id != DomainFeedRepository.FOLLOWING_GROUP_ID }?.id
                                ?: DomainFeedRepository.FOLLOWING_GROUP_ID
                            val groupsPage = feedState.groupPages[groupsPageGroupId] ?: GroupFeedPageState()
                            val groupsPageState = feedState.copy(
                                selectedGroupId = groupsPageGroupId,
                                items = groupsPage.items,
                                isRefreshing = groupsPage.isRefreshing,
                                isLoadingMore = groupsPage.isLoadingMore,
                                errorMessage = groupsPage.errorMessage,
                                needsLogin = groupsPage.needsLogin,
                                isEndReached = groupsPage.isEndReached,
                                scrollToTopRequestId = groupsPage.scrollToTopRequestId,
                                refreshRequestId = groupsPage.refreshRequestId
                            )
                            val groupsPageSettled = pagerState.settledPage == pageIndex
                            // 首次滑入才懒加载（beyondViewportPageCount=1 会预组合相邻页，不能只看组合）。
                            LaunchedEffect(groupsPageSettled, groupsPageGroupId, isUnderlayPreview) {
                                if (!isUnderlayPreview && groupsPageSettled) {
                                    feedViewModel.ensureGroupLoaded(groupsPageGroupId)
                                }
                            }
                            FeedScreen(
                                state = groupsPageState,
                                externalListState = feedGroupsListState,
                                onRefresh = { feedViewModel.refreshGroup(groupsPageGroupId) },
                                onLoadMore = { feedViewModel.loadMoreGroup(groupsPageGroupId) },
                                onSelectGroup = {},
                                onMarkRead = { postId -> feedViewModel.markRead(groupsPageGroupId, postId) },
                                onGapPromptClick = { feedViewModel.fillGap(groupsPageGroupId) },
                                scrollToTopTrigger = if (!isUnderlayPreview && groupsPageSettled) {
                                    scrollToTopTriggers[UiBottomTab.GROUPS] ?: 0
                                } else {
                                    0
                                },
                                showSourceTail = latestPrefs.state.showSourceTail,
                                showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                                postAvatarStyle = latestPrefs.state.postAvatarStyle,
                                postLeftIndent = latestPrefs.state.postLeftIndent,
                                postNameBold = latestPrefs.state.postNameBold,
                                postNameFollowsTheme = latestPrefs.state.postNameFollowsTheme,
                                showRemarkWithName = latestPrefs.state.showRemarkWithName,
                                cardStyleDivider = latestPrefs.state.cardStyleDivider,
                                postCardStyle = latestPrefs.state.postCardStyle,
                                showPostActionButtons = latestPrefs.state.showPostActionButtons,
                                showPostFavoriteButton = latestPrefs.state.showPostFavoriteButton,
                                showPostNameIcons = latestPrefs.state.showPostNameIcons,
                                likeByLongPress = latestPrefs.state.likeByLongPress,
                                imageAdaptNightMode = latestPrefs.state.imageAdaptNightMode,
                                imageLoadQuality = latestPrefs.state.imageLoadQuality,
                                previewHotComments = latestPrefs.state.previewHotComments,
                                ipLocationPosition = latestPrefs.state.ipLocationPosition,
                                preloadEnabled = latestPrefs.state.preloadEnabled,
                                preloadThreshold = latestPrefs.state.preloadThreshold,
                                hasValidSession = if (container != null) sessionSnapshot.hasValidSession else true,
                                onOpenDrawer = openDrawer,
                                readLaterIds = readLaterIds,
                                onToggleReadLater = { post -> toggleReadLater(post) },
                                onSearchClick = { pushRoute(RippoRoute.Discover(DiscoverTab.HOT_SEARCH)) },
                                onComposeClick = { pushRoute(RippoRoute.Compose()) },
                                onLoginClick = { pushRoute(RippoRoute.Login) },
                                onPostClick = { domainPost ->
                                    postCache[domainPost.id] = domainPost
                                    pushRoute(RippoRoute.PostDetail(domainPost))
                                },
                                onLikeClick = { post, onResult ->
                                    if (container != null && currentSessionSnapshot().hasValidSession) {
                                        scope.launch {
                                            try {
                                                WeiboPostInteractionGateway(container.weiboActionApi)
                                                    .setLiked(post.id, !post.isLiked)
                                                onResult(true)
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                onResult(false)
                                            }
                                        }
                                    } else {
                                        onResult(false)
                                    }
                                },
                                onBookmarkClick = { post, onResult ->
                                    if (container != null && currentSessionSnapshot().hasValidSession) {
                                        scope.launch {
                                            try {
                                                WeiboPostInteractionGateway(container.weiboActionApi)
                                                    .setFavorited(post.id, !post.isFavorited)
                                                onResult(true)
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                onResult(false)
                                            }
                                        }
                                    } else {
                                        onResult(false)
                                    }
                                },
                                onRepostClick = { post ->
                                    pushRoute(RippoRoute.Compose(ComposeMode.REPOST, post))
                                },
                                onCommentClick = { post ->
                                    pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                                },
                                onMediaClick = { post, mediaList, index ->
                                    val target = resolveMediaOpenTarget(post, mediaList, index)
                                    val video = target.video
                                    if (video != null) {
                                        pushRoute(
                                            RippoRoute.VideoPlayer(
                                                media = video,
                                                title = post.author.screenName,
                                            )
                                        )
                                    } else {
                                        pushRoute(
                                            RippoRoute.ImageViewer(
                                                mediaList = target.viewerList,
                                                initialIndex = target.viewerIndex,
                                                source = target.source,
                                            )
                                        )
                                    }
                                },
                                onPageCardClick = { _, card ->
                                    pageCardExternalUrl(card.pageUrl)?.let { url -> openExternalUrl(url) }
                                },
                                onQuickBlockClick = { post -> feedViewModel.quickBlockUser(post.author) },
                                onRetweetedPostClick = { target -> openPostDetail(target) },
                                modifier = contentModifier,
                                scrollState = topBarScrollCollapseState,
                                applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                                onLoadLongText = loadLongText,
                                onAuthorClick = { post ->
                                    pushRoute(
                                        RippoRoute.UserProfile(
                                            uid = post.author.id.takeIf { it.isNotBlank() },
                                            screenName = post.author.screenName,
                                        )
                                    )
                                },
                                onMentionClick = { rawName ->
                                    val cleanName = cleanMentionScreenNameForRoute(rawName)
                                    if (cleanName.isNotEmpty()) {
                                        pushRoute(RippoRoute.UserProfile(uid = null, screenName = cleanName))
                                    }
                                },
                                onTopicClick = { rawTopic ->
                                    val cleanTopic = cleanTopicNameForRoute(rawTopic)
                                    if (cleanTopic.isNotEmpty()) {
                                        pushRoute(RippoRoute.SuperTopicFeed(containerId = null, topicName = cleanTopic))
                                    }
                                },
                                onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                                topBarTitle = "分组",
                                showGroupSwitcher = false,
                                headerContent = {
                                    GroupCapsuleBar(
                                        groups = feedState.groups,
                                        selectedGroupId = groupsPageGroupId,
                                        onSelectGroup = { gid -> feedViewModel.selectGroupsPageGroup(gid) },
                                        friendsGroupId = feedState.friendsGroupId,
                                        pinnedGroupIds = latestPrefs.state.pinnedGroupIds,
                                        onTogglePinGroup = { gid ->
                                            val current = latestPrefs.state.pinnedGroupIds
                                            val next = if (gid in current) {
                                                current.filterNot { it == gid }
                                            } else {
                                                (current + gid).distinct()
                                            }
                                            if (container != null) {
                                                scope.launch {
                                                    container.preferencesRepository.setPinnedGroupIds(next)
                                                }
                                            }
                                            val pinned = gid in next
                                            Toast.makeText(
                                                context,
                                                if (pinned) "已置顶分组" else "已取消置顶",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                    )
                                },
                            )
                        }

                        UiBottomTab.DISCOVER -> DiscoverScreen(
                            state = discoverState.copy(
                                selectedTab = if (latestPrefs.state.hideHotBlock) {
                                    DiscoverTab.SUPER_TOPICS
                                } else {
                                    selectedDiscoverTab
                                },
                                hideHotSearch = discoverState.hideHotSearch || latestPrefs.state.hideHotSearchBlock,
                                hideHotBlock = latestPrefs.state.hideHotBlock,
                                recordHotSearchHistory = latestPrefs.state.recordHotSearchHistory,
                            ),
                            callbacks = DiscoverCallbacks(
                                onSearchQueryChange = { discoverViewModel.updateSearchQuery(it) },
                                onSearchSubmit = { query ->
                                    val clean = query.trim()
                                    if (clean.isNotEmpty()) {
                                        discoverViewModel.recordHotSearchItem(clean)
                                        if (container != null) {
                                            scope.launch {
                                                container.preferencesRepository.setHotSearchHistory(
                                                    discoverViewModel.uiState.value.hotSearchHistory
                                                )
                                            }
                                        }
                                        discoverViewModel.submitSearch()
                                        pushRoute(RippoRoute.DiscoverSearch(clean))
                                    }
                                },
                                onSelectTab = { tab ->
                                    selectedDiscoverTab = tab
                                    discoverViewModel.selectTab(tab)
                                },
                                onToggleHidePromoted = { hidden ->
                                    discoverViewModel.setHidePromoted(hidden)
                                },
                                onHotSearchClick = { item ->
                                    discoverViewModel.recordHotSearchItem(item.title)
                                    if (container != null) {
                                        scope.launch {
                                            container.preferencesRepository.setHotSearchHistory(
                                                discoverViewModel.uiState.value.hotSearchHistory
                                            )
                                        }
                                    }
                                    pushRoute(RippoRoute.DiscoverSearch(item.title))
                                },
                                onSuperTopicClick = { item ->
                                    pushRoute(
                                        RippoRoute.SuperTopicFeed(
                                            containerId = item.id.takeIf { it.isNotBlank() },
                                            topicName = item.name,
                                        )
                                    )
                                },
                                onCheckInSuperTopic = { topicId ->
                                    discoverViewModel.checkInSuperTopic(topicId)
                                },
                                onRefresh = { discoverViewModel.refresh() },
                            ),
                            hideHotBlock = latestPrefs.state.hideHotBlock,
                            recordHotSearchHistory = latestPrefs.state.recordHotSearchHistory,
                            hotSearchHistory = discoverState.hotSearchHistory,
                            motionEnabled = routeMotionEnabled,
                            errorMessage = discoverErrorMessage,
                            onRecordHotSearchItem = { term ->
                                discoverViewModel.recordHotSearchItem(term)
                                if (container != null) {
                                    scope.launch {
                                        container.preferencesRepository.setHotSearchHistory(
                                            discoverViewModel.uiState.value.hotSearchHistory
                                        )
                                    }
                                }
                            },
                            onClearHotSearchHistory = {
                                discoverViewModel.clearHotSearchHistory()
                                if (container != null) {
                                    scope.launch {
                                        container.preferencesRepository.setHotSearchHistory(emptyList())
                                    }
                                }
                            },
                            scrollToTopTrigger = if (!isUnderlayPreview && pageIsSettled) {
                                scrollToTopTriggers[UiBottomTab.DISCOVER] ?: 0
                            } else {
                                0
                            },
                            onOpenDrawer = openDrawer,
                            applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                            modifier = contentModifier,
                        )

                        UiBottomTab.MESSAGE -> MessageScreen(
                            state = messageState,
                            callbacks = buildMessageCallbacks(),
                            isRefreshing = messageRefreshing,
                            scrollToTopTrigger = if (!isUnderlayPreview && pageIsSettled) {
                                scrollToTopTriggers[UiBottomTab.MESSAGE] ?: 0
                            } else {
                                0
                            },
                            showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                            showSourceTail = latestPrefs.state.showSourceTail,
                            onOpenDrawer = openDrawer,
                            onSearchClick = { pushRoute(RippoRoute.Discover(DiscoverTab.HOT_SEARCH)) },
                            badgeReminderCategories = badgeReminderCategories,
                            applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                            modifier = contentModifier,
                        )

                        UiBottomTab.PROFILE -> ProfileScreen(
                            state = profileState,
                            callbacks = ProfileCallbacks(
                                onOpenFollowing = {
                                    val currentUid = sessionSnapshot.uid
                                        ?.takeIf { it.isNotBlank() }
                                        ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
                                        ?: ""
                                    if (currentUid.isNotBlank()) {
                                        pushRoute(
                                            RippoRoute.FollowList(
                                                uid = currentUid,
                                                screenName = profileState.currentUser.screenName,
                                                isFollowers = false,
                                                expectedTotalCount = profileState.followingCount.takeIf { it > 0 },
                                            )
                                        )
                                    } else {
                                        pushRoute(RippoRoute.Login)
                                    }
                                },
                                onOpenFollowers = {
                                    val currentUid = sessionSnapshot.uid
                                        ?.takeIf { it.isNotBlank() }
                                        ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
                                        ?: ""
                                    if (currentUid.isNotBlank()) {
                                        pushRoute(
                                            RippoRoute.FollowList(
                                                uid = currentUid,
                                                screenName = profileState.currentUser.screenName,
                                                isFollowers = true,
                                                expectedTotalCount = profileState.followersCount.takeIf { it > 0 },
                                            )
                                        )
                                    } else {
                                        pushRoute(RippoRoute.Login)
                                    }
                                },
                                onOpenFavorites = { pushRoute(RippoRoute.Favorites) },
                                onOpenReadLater = { pushRoute(RippoRoute.ReadLater) },
                                onOpenHistory = { pushRoute(RippoRoute.BrowseHistory) },
                                onOpenVisitors = { pushRoute(RippoRoute.VisitorRecord) },
                                onOpenDrafts = { pushRoute(RippoRoute.Drafts) },
                                onOpenPost = { postId -> openPostById(postId) },
                                onRemoveReadLater = { postId -> profileViewModel.removeReadLater(postId) },
                                onClearHistory = { profileViewModel.clearBrowseHistory() },
                                onSwitchAccount = { uid -> profileViewModel.switchAccount(uid) },
                                onAddAccount = { pushRoute(RippoRoute.Login) },
                                onRefresh = { profileViewModel.refresh() },
                                onOpenDrawer = openDrawer,
                                onLoadMyPosts = { profileViewModel.loadMyPosts() },
                                onLoadAlbum = { profileViewModel.loadAlbum() },
                                onLoadFavorites = { profileViewModel.loadFavorites() },
                                onLoadLikes = { profileViewModel.loadLikes() },
                                onRetryMyPosts = { profileViewModel.loadMyPosts(force = true) },
                                onRetryAlbum = { profileViewModel.loadAlbum(force = true) },
                                onRetryFavorites = { profileViewModel.loadFavorites(force = true) },
                                onRetryLikes = { profileViewModel.loadLikes(force = true) },
                            ),
                            onOpenDrawer = openDrawer,
                            onSearchClick = { pushRoute(RippoRoute.Discover(DiscoverTab.HOT_SEARCH)) },
                            onOpenPostModel = { post ->
                                postCache[post.id] = post
                                pushRoute(RippoRoute.PostDetail(post))
                            },
                            onCommentClick = { post ->
                                pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                            },
                            onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                            onMediaClick = { mediaList, index ->
                                val safeIndex = index.coerceIn(0, (mediaList.size - 1).coerceAtLeast(0))
                                val clicked = mediaList.getOrNull(safeIndex)
                                if (clicked != null && clicked.type == MediaType.VIDEO) {
                                    pushRoute(
                                        RippoRoute.VideoPlayer(
                                            media = clicked,
                                            title = profileState.currentUser.screenName,
                                        )
                                    )
                                } else {
                                    val images = mediaList.filter { it.type != MediaType.VIDEO }
                                    if (images.isNotEmpty()) {
                                        val imgIndex = clicked?.let { c ->
                                            images.indexOfFirst { it.id == c.id }.coerceAtLeast(0)
                                        } ?: 0
                                        pushRoute(
                                            RippoRoute.ImageViewer(
                                                mediaList = images,
                                                initialIndex = imgIndex,
                                                source = ImageViewerSource.FEED,
                                            )
                                        )
                                    }
                                }
                            },
                            isRefreshing = profileLoading,
                            scrollToTopTrigger = if (!isUnderlayPreview && pageIsSettled) {
                                scrollToTopTriggers[UiBottomTab.PROFILE] ?: 0
                            } else {
                                0
                            },
                            applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                            modifier = contentModifier,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeChange,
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

    val navFrame = RippoNavFrame(
        route = baseCurrentRoute,
        depth = baseDepth,
        generation = baseEntryId,
        transitionToken = if (activeImageViewerRoute != null) navGeneration - 1 else navGeneration,
        rootOverlayIsStandard = baseStackEndIndex >= 2 &&
            routeStack.getOrNull(1)?.motionKind() == RippoRouteMotionKind.Standard,
    )
    // Wave 6A：路由遮罩按主题明暗分级（浅色 0.10 / 深色 0.26），避免浅色切页黑闪。
    val routeScrimPeak = routeScrimAlpha(LocalRippoThemeTokens.current.isDark)
    // V6.6 #4：将 MainTabs 作为常驻底层保留在组合树内（不再随 push/pop 卸载重建），
    // 确保从「关注/粉丝/个人主页/收藏/设置/详情」回退时第 0 帧即呈现原 Tab、子页签、滚动位置与已关闭的抽屉，
    // 彻底消除重挂闪烁、误跳首页以及预测性返回松手后的状态跳变。
    val navTransition = updateTransition(
        targetState = navFrame,
        label = "RippoNavRouteTransition",
    )
    val isNavTransitionRunning = navTransition.currentState != navTransition.targetState
    val isPredictiveBackToMainTabs = predictiveBackUnderlay?.route == RippoRoute.MainTabs
    val isDragDismissToMainTabs = dragDismissUnderlay?.route == RippoRoute.MainTabs
    val mainTabsActiveInForeground =
        baseStackEndIndex == 1 ||
            (isNavTransitionRunning &&
                (navTransition.currentState.route == RippoRoute.MainTabs ||
                    navTransition.targetState.route == RippoRoute.MainTabs)) ||
            isPredictiveBackToMainTabs ||
            isDragDismissToMainTabs
    val mainTabsOverlayFactor = navTransition.animateFloat(
        transitionSpec = {
            val isStandardEdge =
                (initialState.depth == 1 && targetState.depth == 2 &&
                    targetState.route.motionKind() == RippoRouteMotionKind.Standard) ||
                    (initialState.depth == 2 && targetState.depth == 1 &&
                        initialState.route.motionKind() == RippoRouteMotionKind.Standard)
            val animated = isStandardEdge && rippoRouteTransitionAnimated(
                motionEnabled = routeMotionEnabled,
                isPredictiveCommit =
                    targetState.transitionToken == predictiveCommittedGeneration,
                skipExitMotion =
                    targetState.transitionToken == skipExitMotionGeneration,
            )
            if (animated) {
                tween(durationMillis = slideDurationMs.coerceAtLeast(1), easing = EaseSlide)
            } else {
                snap()
            }
        },
        label = "RippoMainTabsOverlayFactor",
    ) { frame ->
        if (frame.depth >= 2 && frame.rootOverlayIsStandard) 1f else 0f
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(LocalRippoThemeTokens.current.canvas)
    ) {
        // V6.6 #4：常驻 MainTabs 底层。仅在根路由显示、根部过渡、预测性返回或拖拽关闭看图器时可见；
        // 被二级页完全覆盖且静止时设 alpha=0f 并清空语义，零过度绘制、零无障碍/测试节点泄漏。
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (baseStackEndIndex > 1 || activeImageViewerRoute != null) {
                        Modifier.clearAndSetSemantics {}
                    } else {
                        Modifier
                    }
                )
                .graphicsLayer {
                    alpha = if (mainTabsActiveInForeground) 1f else 0f
                    val underProgress = when {
                        isPredictiveBackToMainTabs -> 1f - predictiveBackProgress.value
                        isDragDismissToMainTabs -> 0f
                        else -> mainTabsOverlayFactor.value
                    }
                    translationX = ROUTE_PARALLAX_FRACTION * size.width * underProgress
                }
        ) {
            saveableStateHolder.SaveableStateProvider(0) {
                RippoRouteBody(RippoRoute.MainTabs, 0)
            }
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = when {
                            isPredictiveBackToMainTabs ->
                                routeScrimPeak * (1f - predictiveBackProgress.value)
                            isDragDismissToMainTabs -> 0f
                            else -> routeScrimPeak * mainTabsOverlayFactor.value
                        }
                    }
                    .background(Color.Black)
            )
        }

        // 拖拽看图器关闭期间的底层页预览：底层为 MainTabs 时直接透出常驻层，不重复挂载；
        // 其余二级页不挂 SaveableStateProvider，复用已提升状态让退场始终透出真实内容。
        if (predictiveBackUnderlay == null) {
            dragDismissUnderlay?.takeIf { it.route != RippoRoute.MainTabs }?.let { underlay ->
                Box(Modifier.fillMaxSize()) {
                    RippoRouteBody(underlay.route, underlay.generation, isUnderlayPreview = true)
                }
            }
        }

        // 预测性返回手势期间的底层页预览：底层为 MainTabs 时直接驱动常驻层，不重复挂载；
        // 其余二级页仅在手势进行时组合，随 progress 从 -25% 视差回位。
        predictiveBackUnderlay?.takeIf { it.route != RippoRoute.MainTabs }?.let { underlay ->
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = ROUTE_PARALLAX_FRACTION *
                            size.width * (1f - predictiveBackProgress.value)
                    }
            ) {
                // W6E：底层预览不注册 SaveableStateProvider，避免与目标页抢同一 entryId；
                // 首页/分组的列表状态由路由层提升，预览仍显示离开前位置。
                RippoRouteBody(underlay.route, underlay.generation, isUnderlayPreview = true)
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { alpha = routeScrimPeak * (1f - predictiveBackProgress.value) }
                        .background(Color.Black)
                )
            }
        }

        navTransition.AnimatedContent(
            contentKey = {
                rippoNavContentKey(it.depth, it.route::class.simpleName.orEmpty(), it.generation)
            },
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val push = targetState.depth > initialState.depth
                val topKind = if (push) {
                    targetState.route.motionKind()
                } else {
                    initialState.route.motionKind()
                }
                rippoNavContentTransform(
                    push = push,
                    topKind = topKind,
                    motionEnabled = routeMotionEnabled,
                    isPredictiveCommit =
                        targetState.transitionToken == predictiveCommittedGeneration,
                    skipExitMotion =
                        targetState.transitionToken == skipExitMotionGeneration,
                    slideDurationMs = slideDurationMs,
                    sheetEnterDurationMs = sheetEnterDurationMs,
                    sheetExitDurationMs = sheetExitDurationMs,
                    mediaDurationMs = mediaDurationMs,
                ).apply {
                    targetContentZIndex = rippoRouteContentZIndex(
                        push = push,
                        initialDepth = initialState.depth,
                        targetDepth = targetState.depth,
                    )
                }
            },
        ) { frame ->
            if (frame.route == RippoRoute.MainTabs) {
                // MainTabs 已由常驻底层承载，此处仅保留透明占位槽以维持 AnimatedContent 的 depth/key 过渡契约。
                Box(Modifier.fillMaxSize())
            } else {
                // 底层 = Push 时被留在身后的旧页 / Pop 时将要回到的前一页：只给它加遮罩。
                val isUnderlay = if (lastNavWasPush) {
                    frame.depth < baseDepth
                } else {
                    frame.depth == baseDepth
                }
                val routeScrim = transition.animateFloat(
                    transitionSpec = {
                        tween(durationMillis = slideDurationMs.coerceAtLeast(1), easing = EaseSlide)
                    },
                    label = "RippoNavRouteScrim",
                ) { state ->
                    if (
                        lastNavMotionKind == RippoRouteMotionKind.Standard &&
                        frame.route.motionKind() == RippoRouteMotionKind.Standard &&
                        isUnderlay &&
                        state != EnterExitState.Visible &&
                        navGeneration != predictiveCommittedGeneration &&
                        navGeneration != skipExitMotionGeneration
                    ) {
                        routeScrimPeak
                    } else {
                        0f
                    }
                }
                DisposableEffect(frame.generation) {
                    onDispose {
                        if (frame.generation == predictiveBackTopEntryId) {
                            predictiveBackTopEntryId = -1
                            scope.launch {
                                if (predictiveBackTopEntryId == -1) {
                                    predictiveBackProgress.snapTo(0f)
                                }
                            }
                        }
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (activeImageViewerRoute != null) {
                                Modifier.clearAndSetSemantics {}
                            } else {
                                Modifier
                            }
                        )
                        .graphicsLayer {
                            // 预测性返回：位移仅锁定到发起手势的那一帧，避免 pop 后返回页或退场页闪回。
                            if (shouldApplyPredictiveBackTransform(frame.generation, predictiveBackTopEntryId)) {
                                translationX = predictiveBackProgress.value * size.width
                            }
                        }
                ) {
                    saveableStateHolder.SaveableStateProvider(frame.generation) {
                        RippoRouteBody(frame.route, frame.generation)
                    }
                    Box(
                        Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = routeScrim.value }
                            .background(Color.Black)
                    )
                }
            }
        }

        // V6.6 #6：ImageViewer 透明覆盖宿主，直接叠加在常驻 MainTabs / 二级页之上；
        // 关闭时立即 pop（skipExitMotion = true），由查看器自身按 RippoMotion 时长播放缩放回源图动效，零黑闪。
        activeImageViewerRoute?.let { viewerRoute ->
            key(activeImageViewerEntryId) {
                ImageViewerScreen(
                    mediaList = viewerRoute.mediaList,
                    initialIndex = viewerRoute.initialIndex,
                    source = viewerRoute.source,
                    autoPlayLivePhoto = preferences.state.autoPlayLivePhoto && allowAutoPlayMedia,
                    clickToReturnEnabled = preferences.state.clickImageToReturn,
                    dragToReturnEnabled = preferences.state.dragImageToReturn,
                    downloadManager = container?.mediaDownloadManager,
                    preferUnwatermarked = preferences.state.unwatermarkedOriginalSave,
                    highQualityDecode = preferences.state.improveLargeImageQuality,
                    hideTopBarByDefault = preferences.state.hideMediaTopBarByDefault,
                    hapticFeedbackEnabled = preferences.state.hapticFeedbackEnabled,
                    motionEnabled = routeMotionEnabled,
                    motionSpeedScale = routeMotionSpeedScale,
                    useOverlayHost = true,
                    onDismiss = { popRoute(skipExitMotion = true) },
                    onDragDismissed = { popRoute(skipExitMotion = true) },
                )
            }
        }

        // R1-6：凭据解密失败不是「退出登录」，不得静默当游客；给出可操作的重登提示条。
        // 已在登录页时收起，避免遮挡登录表单；重新登录写入新记录后会话状态变化，提示条自动消失。
        if (sessionStatus == SessionStatus.DECRYPT_FAILED && baseCurrentRoute != RippoRoute.Login) {
            SessionDecryptFailedBanner(
                onRelogin = { pushRoute(RippoRoute.Login) },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }

    if (showBackupDialog) {
        val statusText = when (val status = filterState.backupStatus) {
            is BackupUiStatus.Exported -> "已导出（${status.exportedAt}）"
            is BackupUiStatus.ImportApplied -> "导入成功（${status.mode.name}）"
            is BackupUiStatus.Failed -> "失败：${status.reason}"
            BackupUiStatus.Idle -> null
        }
        FilterBackupDialog(
            initialExportJson = backupDialogInitialJson,
            statusMessage = statusText,
            onDismiss = { showBackupDialog = false },
            onImport = { rawJson, mode ->
                val result = filterViewModel.importJson(rawJson, mode)
                if (result is BackupImportResult.Success) {
                    showBackupDialog = false
                }
            },
        )
    }

    diagnosticSummary?.let { summary ->
        DiagnosticLogDialog(
            summaryText = summary,
            onDismiss = { diagnosticSummary = null },
        )
    }
}

/**
 * R1-6：本地加密会话记录解密/解析失败（例如系统备份恢复后 AndroidKeyStore 密钥失效）时的常驻提示条。
 * 与「未登录」区分开，文案说明原因并提供「重新登录」直达既有登录路由。
 */
@Composable
private fun SessionDecryptFailedBanner(
    onRelogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("session_decrypt_failed_banner"),
        shape = RoundedCornerShape(14.dp),
        color = tokens.cardSurface,
        contentColor = tokens.textPrimary,
        border = BorderStroke(0.5.dp, tokens.semanticGold),
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = RippoIcons.Warning,
                contentDescription = null,
                tint = tokens.semanticGold,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "登录凭据无法读取",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "本机保存的加密凭据解密失败，请重新登录以恢复账号。",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                )
            }
            TextButton(
                onClick = onRelogin,
                modifier = Modifier.testTag("session_decrypt_failed_relogin"),
            ) {
                Text(
                    text = "重新登录",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.accent,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun buildRedactedDiagnosticSummary(
    preferences: RippoPreferences,
    filterConfig: FilterConfig,
    hasValidSession: Boolean,
    cacheSizeText: String,
): String {
    return buildString {
        appendLine("Rippo 诊断摘要 [已自动脱敏]")
        appendLine("版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("系统: Android SDK ${Build.VERSION.SDK_INT}")
        appendLine("主题: ${preferences.state.themeMode} · 密度: ${preferences.state.densityMode}")
        appendLine("会话状态: ${if (hasValidSession) "已建立加密会话 (凭据已隐藏)" else "未登录"}")
        appendLine(
            "过滤规则: 关键词=${filterConfig.keywords.size}, 用户=${filterConfig.mutedUsers.size}, " +
                "话题=${filterConfig.mutedTopics.size}, 来源=${filterConfig.mutedSources.size}"
        )
        appendLine("本地缓存: $cacheSizeText")
    }
}

/**
 * 长文加载器：有容器时走 `GET statuses/extend?id=`（[WeiboActionApi.fetchLongText]），
 * 无容器（预览/测试）返回 null，由 UI 保留本地展开行为。
 */
internal fun longTextLoaderOf(actionApi: WeiboActionApi?): (suspend (String) -> String)? =
    if (actionApi == null) {
        null
    } else {
        { postId -> actionApi.fetchLongText(postId) }
    }

internal fun draftModeToComposeMode(mode: DraftMode): ComposeMode = when (mode) {
    DraftMode.POST -> ComposeMode.NEW_POST
    DraftMode.REPOST -> ComposeMode.REPOST
    DraftMode.COMMENT -> ComposeMode.COMMENT
}

internal fun draftVisibilityToComposeVisibility(raw: String): ComposeVisibility = when (raw.trim().lowercase()) {
    "friends" -> ComposeVisibility.FRIENDS
    "self" -> ComposeVisibility.SELF
    else -> ComposeVisibility.PUBLIC
}

/** 草稿或新发布共用的初始 ComposeUiState：draft 为 null 时与旧行为完全一致。 */
internal fun composeDraftInitialState(
    routeMode: ComposeMode,
    targetPost: RippoPost?,
    draft: RippoDraft?,
): ComposeUiState = ComposeUiState(
    mode = draft?.let { draftModeToComposeMode(it.mode) } ?: routeMode,
    text = draft?.text.orEmpty(),
    targetPreview = targetPost?.let { "@${it.author.screenName}: ${it.text}" },
    selectedMedia = draft?.imageUris?.mapIndexed { index, uri ->
        ComposeMediaItem(id = uri, label = "图片 ${index + 1}")
    }.orEmpty(),
    visibility = draft?.let { draftVisibilityToComposeVisibility(it.visibility) }
        ?: ComposeVisibility.PUBLIC,
)

internal fun composeTargetPostIdFor(targetPost: RippoPost?, draft: RippoDraft?): String? =
    targetPost?.id ?: draft?.targetPostId

internal fun cleanMentionScreenNameForRoute(raw: String): String =
    raw.trim().trimStart('@').trim()

internal fun cleanTopicNameForRoute(raw: String): String =
    raw.trim().trim('#').trim()

/** 草稿箱观察的账号 uid：优先 Cookie 会话 uid，回退个人页当前 uid，再回退 "guest"（与 RoomComposeDraftStore 一致）。 */
internal fun draftsAccountUid(cookieUid: String?, profileUserId: String): String =
    cookieUid?.takeIf { it.isNotBlank() } ?: profileUserId.takeIf { it.isNotBlank() } ?: "guest"

/**
 * Wave 6B：把心跳结果映射为账号设置页展示的「检查当前登录态有效性」结论。
 *
 * - 无结果（无有效本地会话）→ LOGGED_OUT；
 * - 心跳成功 → ONLINE；
 * - 仅 NEED_LOGIN 视为登录态已过期 → EXPIRED；
 * - 网络/风控/限流/服务异常/解析失败等 → FAILED（不能据此判定登录态失效）。
 */
internal fun sessionValidityOutcomeFromHeartbeat(result: HeartbeatResult?): SessionValidityOutcome =
    when {
        result == null -> SessionValidityOutcome.LOGGED_OUT
        result.success -> SessionValidityOutcome.ONLINE
        result.failureKind == OnlineFailureKind.NEED_LOGIN -> SessionValidityOutcome.EXPIRED
        else -> SessionValidityOutcome.FAILED
    }

/** Wave 6B：Profile 页账号摘要 → 账号设置页条目（保留头像，供 RippoAvatar 展示真实头像）。 */
internal fun profileAccountsToSettingsItems(accounts: List<AccountSummary>): List<AccountSettingsItem> =
    accounts.map { account ->
        AccountSettingsItem(
            uid = account.uid,
            screenName = account.screenName,
            avatarUrl = account.avatarUrl,
            isActive = account.isActive,
        )
    }

/** V6.6：将本地浏览历史按作者聚合为「我看过谁」访客列表（去重、计数、按最近时间倒序）。 */
internal fun aggregateVisitedProfilesFromHistory(
    entries: List<dev.rippo.app.data.repo.BrowseHistoryEntry>,
    dismissedUids: Set<String> = emptySet(),
    clearedAll: Boolean = false,
    limit: Int = 50,
): List<LocalVisitedProfileItem> {
    if (clearedAll || entries.isEmpty()) return emptyList()
    val formatter = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
    return entries
        .filter { entry ->
            val uid = entry.post.author.id
            uid.isNotBlank() && uid !in dismissedUids
        }
        .groupBy { it.post.author.id }
        .entries
        .map { (uid, authorEntries) ->
            val latest = authorEntries.maxByOrNull { it.viewedAtMillis } ?: authorEntries.first()
            val author = latest.post.author
            val formattedTime = if (latest.viewedAtMillis > 0L) {
                formatter.format(Date(latest.viewedAtMillis))
            } else {
                ""
            }
            LocalVisitedProfileItem(
                uid = uid,
                screenName = author.remark.ifBlank { author.screenName }.ifBlank { "微博用户" },
                avatarUrl = author.avatarUrl,
                visitCount = authorEntries.size,
                lastVisitedText = formattedTime,
                verified = author.verified,
            ) to latest.viewedAtMillis
        }
        .sortedByDescending { it.second }
        .take(limit)
        .map { it.first }
}

/**
 * 多账号切换完成后的顺序收口：先强制心跳校验刷新会话凭据，再刷新 feed/profile/discover/message 四主 Tab；
 * 纯顺序函数便于单测验证顺序与无自引用死锁。
 */
internal suspend fun runAfterAccountSwitched(
    refreshHeartbeat: suspend () -> Unit,
    onFeedRefresh: () -> Unit,
    onProfileRefresh: () -> Unit,
    onDiscoverRefresh: () -> Unit,
    onMessageRefresh: () -> Unit,
) {
    refreshHeartbeat()
    onFeedRefresh()
    onProfileRefresh()
    onDiscoverRefresh()
    onMessageRefresh()
}

/**
 * Wave 6B：移除账号成功后的刷新收口：只刷新依赖当前登录态的 feed / discover / message，
 * 不回调 Profile 自身刷新（避免与移除编排形成循环）。
 */
internal suspend fun runAfterAccountRemoved(
    onFeedRefresh: () -> Unit,
    onDiscoverRefresh: () -> Unit,
    onMessageRefresh: () -> Unit,
) {
    onFeedRefresh()
    onDiscoverRefresh()
    onMessageRefresh()
}

/**
 * 会话清理成功后同步刷新首页、个人页、发现与消息四个分区；
 * 有容器（completeLogout 的 onCleared）与无容器（container==null 直接退出）分支共用。
 */
internal fun refreshAfterSessionCleared(
    onFeedRefresh: () -> Unit,
    onProfileRefresh: () -> Unit,
    onDiscoverRefresh: () -> Unit,
    onMessageRefresh: () -> Unit,
) {
    onFeedRefresh()
    onProfileRefresh()
    onDiscoverRefresh()
    onMessageRefresh()
}

/**
 * 退出登录收口（在 [AsyncCleanupGate] 成功后执行）：
 * 先清本地加密会话，再同步清个人页活跃账号标记，最后刷新页面并离页。
 * 门禁未通过（超时/清理抛异常）时返回 false，且不触碰会话与账号，调用方保留重试态。
 * 活跃账号标记清理失败不阻断退出：Cookie 已清，个人页按无有效会话隐藏资料。
 * [kotlinx.coroutines.CancellationException] 原样上抛。
 */
internal suspend fun completeLogout(
    cleanupGate: AsyncCleanupGate,
    clearSession: () -> Unit,
    clearActiveAccount: suspend () -> Unit,
    onCleared: () -> Unit,
): Boolean {
    if (!cleanupGate.run()) return false
    clearSession()
    try {
        clearActiveAccount()
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (_: Exception) {
        // 标记清理失败不阻断已成功的退出。
    }
    onCleared()
    return true
}

/**
 * 无容器（预览/界面测试）路径的内存时间线源：把旧的 core [FeedRepository] 适配成
 * [TimelineRemoteSource]，让 [FeedViewModel] 与真实容器走同一条单订阅接线。
 * 旧接口用 `all` 表示全部关注，这里统一映射到 `following` 并给样本微博补上可排序的递减时间戳。
 */
private class SampleTimelineRemoteSource(
    private val sampleRepository: FeedRepository,
) : TimelineRemoteSource {

    override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
        if (maxId != null) return TimelinePage(posts = emptyList(), nextMaxId = null, hasMore = false)
        return samplePage(sampleRepository.getTimeline(groupId = LEGACY_ALL_GROUP_ID))
    }

    override suspend fun fetchGroups(): List<FeedGroup> =
        sampleRepository.getGroups().map { group ->
            FeedGroup(
                id = mapGroupId(group.id),
                title = group.title,
                isSystem = group.isSystem,
            )
        }

    override suspend fun fetchGroupTimeline(
        groupId: String,
        maxId: String?,
        count: Int,
    ): TimelinePage {
        if (maxId != null) return TimelinePage(posts = emptyList(), nextMaxId = null, hasMore = false)
        val legacyGroupId = if (groupId == DomainFeedRepository.FOLLOWING_GROUP_ID) {
            LEGACY_ALL_GROUP_ID
        } else {
            groupId
        }
        return samplePage(sampleRepository.getTimeline(groupId = legacyGroupId))
    }

    private fun samplePage(posts: List<dev.rippo.app.core.model.UiPost>): TimelinePage =
        TimelinePage(
            posts = posts.mapIndexed { index, uiPost ->
                uiPost.toRippoPost().copy(createdAt = sampleTimestamp(index))
            },
            nextMaxId = null,
            hasMore = false,
        )

    private fun mapGroupId(groupId: String): String =
        if (groupId == LEGACY_ALL_GROUP_ID) DomainFeedRepository.FOLLOWING_GROUP_ID else groupId

    private fun sampleTimestamp(index: Int): String {
        val base = java.time.Instant.parse(SAMPLE_BASE_INSTANT)
        return base.minusSeconds(index * 60L).toString()
    }

    private companion object {
        const val LEGACY_ALL_GROUP_ID = "all"
        const val SAMPLE_BASE_INSTANT = "2026-12-24T12:00:00Z"
    }
}

private class InMemoryReadPositionStore : ReadPositionStore {
    private val positions = mutableMapOf<String, String>()

    override suspend fun saveLastReadPostId(groupId: String, postId: String) {
        positions[groupId] = postId
    }

    override suspend fun getLastReadPostId(groupId: String): String? = positions[groupId]

    override suspend fun clearLastReadPostId(groupId: String) {
        positions.remove(groupId)
    }
}
