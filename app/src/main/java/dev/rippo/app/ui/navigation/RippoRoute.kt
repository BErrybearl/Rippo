package dev.rippo.app.ui.navigation

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import dev.rippo.app.BuildConfig
import dev.rippo.app.core.designsystem.RippoAvatarStyle
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.core.theme.EaseSlide
import dev.rippo.app.core.theme.motionDuration
import dev.rippo.app.core.theme.rippoRouteTransitionAnimated
import dev.rippo.app.data.api.HeartbeatResult
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.data.repo.RippoDraft
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.auth.AsyncCleanupGate
import dev.rippo.app.ui.compose.ComposeMediaItem
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposeUiState
import dev.rippo.app.ui.compose.ComposeVisibility
import dev.rippo.app.ui.detail.CommentImageDisplay
import dev.rippo.app.ui.detail.DetailTab
import dev.rippo.app.ui.discover.DiscoverScreen
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.media.VideoQuality
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.LocalVisitedProfileItem
import dev.rippo.app.ui.settings.AccountSettingsItem
import dev.rippo.app.ui.settings.HomeTabReselectAction
import dev.rippo.app.ui.settings.SettingsCategory
import dev.rippo.app.ui.viewmodel.DetailViewModel
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.FollowListViewModel
import dev.rippo.app.ui.viewmodel.SessionValidityOutcome
import dev.rippo.app.ui.viewmodel.SuperTopicFeedViewModel
import dev.rippo.app.ui.viewmodel.UserProfileViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException

internal sealed interface RippoRoute {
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
internal enum class RippoRouteMotionKind { Root, Standard, Modal, Media }

internal fun RippoRoute.motionKind(): RippoRouteMotionKind = when (this) {
    RippoRoute.MainTabs -> RippoRouteMotionKind.Root
    RippoRoute.Login, is RippoRoute.Compose -> RippoRouteMotionKind.Modal
    is RippoRoute.ImageViewer, is RippoRoute.VideoPlayer -> RippoRouteMotionKind.Media
    else -> RippoRouteMotionKind.Standard
}

/**
 * 根路由栈一次快照：depth 判 Push / Pop，generation 为栈项稳定 id（用于 contentKey/保存态），
 * transitionToken 每次导航递增（用于识别预测性返回提交后的那次 pop）。
 */
internal data class RippoNavFrame(
    val route: RippoRoute,
    val depth: Int,
    /** 路由栈项的稳定 id：进出二级页时 contentKey 不变，保存态才能恢复；新入栈分配新 id。 */
    val generation: Int,
    /** 每次 push/pop 递增，仅用于识别预测性返回提交后的那次 pop（免二次动画）。 */
    val transitionToken: Int,
    /** depth >= 2 时根部直接覆盖层（routeStack[1]）是否为 Standard，供常驻 MainTabs 驱动视差与轻遮罩。 */
    val rootOverlayIsStandard: Boolean = false,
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
internal const val ROUTE_PARALLAX_FRACTION = -0.25f

/**
 * W5B-2 根路由过渡 ContentTransform。
 *
 * - 标准二级页 Push：新页右侧滑入，底层 -25% 视差左移（遮罩由内容层的 animateFloat 驱动
 *   0→主题峰值：浅色 0.10 / 深色 0.26）；Pop 镜像反向。
 * - 模态页：底部上滑 280ms + 淡入 / 下滑 240ms + 淡出。
 * - 媒体查看页：0.92f→1.0f 缩放 + 淡入 / 反向缩放淡出。
 * - 动效关闭（motionDuration 为 0）或预测性返回提交的 pop：EnterTransition.None / ExitTransition.None。
 */
internal fun rippoNavContentTransform(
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

internal fun buildRedactedDiagnosticSummary(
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
// ---------------------------------------------------------------------------
// R3-5：导航过渡纯函数。isUnderlay / routeScrim 只依赖 AnimatedContent 本次过渡的
// 帧快照（navTransition.segment 的 initial/target）与内容项自身的 EnterExitState
// 过渡（transition.segment），不再读取会在重组前被改写的 lastNavWasPush/baseDepth/
// lastNavMotionKind/navGeneration 等时序标志，连按两次返回时也能各自得到正确角色。
// ---------------------------------------------------------------------------

/** 单个路由内容项在 EnterExitState 过渡中的阶段（Enter / Exit / Visible）。 */
internal enum class RippoFramePhase { Enter, Exit, Visible }

/**
 * 从内容项自身的 `transition.segment`（initialState/targetState）与当前 EnterExitState
 * 推导阶段：向 PostExit 或已 PostExit 为退场；向 PreEnter 或仍 PreEnter 为入场；其余为可见。
 */
internal fun rippoFramePhase(
    current: EnterExitState,
    segmentInitial: EnterExitState,
    segmentTarget: EnterExitState,
): RippoFramePhase = when {
    segmentTarget == EnterExitState.PostExit || current == EnterExitState.PostExit -> RippoFramePhase.Exit
    segmentTarget == EnterExitState.PreEnter || current == EnterExitState.PreEnter -> RippoFramePhase.Enter
    else -> RippoFramePhase.Visible
}

/**
 * 判断一个内容帧在本次导航过渡中是否为「底层页」（加遮罩的一侧）：
 * - Push（target.depth > initial.depth）：退场中的旧底页（initial 帧）为底层，进入的顶页为前景；
 * - Pop（target.depth < initial.depth）：目标返回页（target 帧，进入/可见）为底层，退场的顶页为前景；
 * - 同深度/同帧（如看图器 overlay 的 token 变化）不产生底层遮罩。
 * 帧身份用稳定 generation 比对，连按两次返回（target 连续变化）时各帧仍按本次 segment 判定。
 */
internal fun resolveIsUnderlay(
    frameGeneration: Int,
    frameDepth: Int,
    framePhase: RippoFramePhase,
    initialFrame: RippoNavFrame,
    targetFrame: RippoNavFrame,
): Boolean {
    val push = targetFrame.depth > initialFrame.depth
    val pop = targetFrame.depth < initialFrame.depth
    return when {
        push -> frameGeneration == initialFrame.generation &&
            frameDepth < targetFrame.depth &&
            framePhase == RippoFramePhase.Exit
        pop -> frameGeneration == targetFrame.generation &&
            frameDepth < initialFrame.depth &&
            framePhase != RippoFramePhase.Exit
        else -> false
    }
}

/**
 * 底层页遮罩目标值：仅 Standard 顶层与 Standard 底层之间生效；Media/Modal/Root 一律 0；
 * 底层进入可见（framePhase == Visible）后归零；预测性返回提交与看图器关闭那次 pop
 * 通过本次 segment 的 target token 抑制，不再用全局 navGeneration 比对，避免二次遮罩动画。
 */
internal fun resolveRouteScrim(
    frameGeneration: Int,
    frameDepth: Int,
    frameMotionKind: RippoRouteMotionKind,
    framePhase: RippoFramePhase,
    initialFrame: RippoNavFrame,
    targetFrame: RippoNavFrame,
    predictiveCommittedGeneration: Int = -1,
    skipExitMotionGeneration: Int = -1,
    scrimPeak: Float,
): Float {
    val isUnderlay = resolveIsUnderlay(frameGeneration, frameDepth, framePhase, initialFrame, targetFrame)
    val push = targetFrame.depth > initialFrame.depth
    val topKind = if (push) targetFrame.route.motionKind() else initialFrame.route.motionKind()
    val suppressed = targetFrame.transitionToken == predictiveCommittedGeneration ||
        targetFrame.transitionToken == skipExitMotionGeneration
    return if (
        isUnderlay &&
        frameMotionKind == RippoRouteMotionKind.Standard &&
        topKind == RippoRouteMotionKind.Standard &&
        framePhase != RippoFramePhase.Visible &&
        !suppressed
    ) {
        scrimPeak
    } else {
        0f
    }
}
