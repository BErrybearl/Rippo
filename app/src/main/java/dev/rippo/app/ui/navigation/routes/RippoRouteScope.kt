package dev.rippo.app.ui.navigation

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import dev.rippo.app.core.designsystem.RippoScrollCollapseState
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.data.local.SessionStatus
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.discover.DiscoverUiState
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.media.VideoQuality
import dev.rippo.app.ui.message.MessageCallbacks
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageUiState
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.FeedUiState
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.FilterUiState
import dev.rippo.app.ui.viewmodel.FilterViewModel
import dev.rippo.app.ui.viewmodel.MessageViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import dev.rippo.app.ui.viewmodel.SessionValidityStatus
import dev.rippo.app.ui.web.ExternalBrowserLauncher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * R3-5：路由内容（routes 目录下的路由文件）与导航壳之间的显式依赖集合。
 *
 * 旧实现把全部路由内容写在 `RippoMainShell` 的局部函数里，隐式捕获 60+ 局部变量；
 * 拆分后由壳在每次组合时构建本对象，各路由内容 `with(env)` 读取同一份状态与回调，
 * 不改变既有行为与签名。可变外壳状态以 [MutableState] 传入，保证写回仍驱动重组。
 */
@Stable
internal class RippoRouteScope(
    val context: Context,
    val container: RippoContainer?,
    val scope: CoroutineScope,
    val preferences: RippoPreferences,
    val latestPrefs: RippoPreferences,
    val themeMode: UiThemeMode,
    val densityMode: UiDensityMode,
    val visibleTabs: List<UiBottomTab>,
    val onThemeChange: (UiThemeMode) -> Unit,
    val onDensityChange: (UiDensityMode) -> Unit,
    val onVisibleTabsChange: (List<UiBottomTab>) -> Unit,
    val onCookieSubmitted: (String) -> Unit,
    val sessionSnapshot: SessionSnapshot,
    val sessionStatus: SessionStatus,
    val isWifi: Boolean,
    val allowAutoPlayMedia: Boolean,
    val externalBrowserToolbarColor: Int,
    val routeMotionEnabled: Boolean,
    val routeMotionSpeedScale: Float,
    val slideDurationMs: Int,
    val sheetEnterDurationMs: Int,
    val sheetExitDurationMs: Int,
    val mediaDurationMs: Int,
    val feedViewModel: FeedViewModel,
    val discoverViewModel: DiscoverViewModel,
    val messageViewModel: MessageViewModel,
    val profileViewModel: ProfileViewModel,
    val filterViewModel: FilterViewModel,
    val feedState: FeedUiState,
    val discoverState: DiscoverUiState,
    val discoverErrorMessage: String?,
    val messageState: MessageUiState,
    val messageRefreshing: Boolean,
    val profileState: ProfileUiState,
    val profileLoading: Boolean,
    val profileSessionValidity: SessionValidityStatus,
    val profileRemovingAccountUid: String?,
    val profileErrorMessage: String?,
    val filterState: FilterUiState,
    val readLaterIds: Set<String>,
    val badgeReminderCategories: Set<MessageCategory>,
    val loadLongText: (suspend (String) -> String)?,
    val feedScrollCollapseState: RippoScrollCollapseState,
    val topBarScrollCollapseState: RippoScrollCollapseState?,
    val bottomBarScrollCollapseState: RippoScrollCollapseState?,
    val scrollToTopTriggers: SnapshotStateMap<UiBottomTab, Int>,
    val feedHomeListState: LazyListState,
    val feedGroupsListState: LazyListState,
    private val nav: RippoNavigatorState,
    private val selectedTabState: MutableState<UiBottomTab>,
    private val selectedDiscoverTabState: MutableState<DiscoverTab>,
    private val lastHomeRefreshTriggerMsState: MutableState<Long>,
    private val drawerMenuOrderState: MutableState<List<String>>,
    private val drawerMenuHiddenState: MutableState<List<String>>,
    private val drawerSaveInFlightState: MutableState<Boolean>,
    private val drawerSaveTokenState: MutableState<Int>,
    private val localVideoQualityState: MutableState<VideoQuality?>,
    private val cacheSizeTextState: MutableState<String>,
    private val showBackupDialogState: MutableState<Boolean>,
    private val backupDialogInitialJsonState: MutableState<String?>,
    private val diagnosticSummaryState: MutableState<String?>,
) {
    // ---- 路由栈 / 导航（委托 RippoNavigatorState） ----
    val routeStack get() = nav.routeStack
    val postCache get() = nav.postCache
    val detailRouteStates get() = nav.detailRouteStates
    val userProfileRouteStates get() = nav.userProfileRouteStates
    val followListRouteStates get() = nav.followListRouteStates
    val superTopicRouteStates get() = nav.superTopicRouteStates

    fun pushRoute(route: RippoRoute) = nav.pushRoute(route)
    fun popRoute(skipExitMotion: Boolean = false) = nav.popRoute(skipExitMotion)
    fun invalidatePostDetailCommentsForSessionChange() = nav.invalidatePostDetailCommentsForSessionChange()
    fun routeViewModelOwner(entryId: Int): RouteViewModelStoreOwner = nav.ownerFor(entryId)

    // ---- 可变外壳状态（与壳共用同一 MutableState） ----
    var selectedTab: UiBottomTab
        get() = selectedTabState.value
        set(value) { selectedTabState.value = value }

    var selectedDiscoverTab: DiscoverTab
        get() = selectedDiscoverTabState.value
        set(value) { selectedDiscoverTabState.value = value }

    var lastHomeRefreshTriggerMs: Long
        get() = lastHomeRefreshTriggerMsState.value
        set(value) { lastHomeRefreshTriggerMsState.value = value }

    var drawerMenuOrder: List<String>
        get() = drawerMenuOrderState.value
        set(value) { drawerMenuOrderState.value = value }

    var drawerMenuHidden: List<String>
        get() = drawerMenuHiddenState.value
        set(value) { drawerMenuHiddenState.value = value }

    var drawerSaveInFlight: Boolean
        get() = drawerSaveInFlightState.value
        set(value) { drawerSaveInFlightState.value = value }

    var drawerSaveToken: Int
        get() = drawerSaveTokenState.value
        set(value) { drawerSaveTokenState.value = value }

    var localVideoQuality: VideoQuality?
        get() = localVideoQualityState.value
        set(value) { localVideoQualityState.value = value }

    val defaultVideoQuality: VideoQuality
        get() = localVideoQuality ?: videoQualityFromName(preferences.state.defaultVideoQuality)

    var cacheSizeText: String
        get() = cacheSizeTextState.value
        set(value) { cacheSizeTextState.value = value }

    var showBackupDialog: Boolean
        get() = showBackupDialogState.value
        set(value) { showBackupDialogState.value = value }

    var backupDialogInitialJson: String?
        get() = backupDialogInitialJsonState.value
        set(value) { backupDialogInitialJsonState.value = value }

    var diagnosticSummary: String?
        get() = diagnosticSummaryState.value
        set(value) { diagnosticSummaryState.value = value }

    fun currentSessionSnapshot(): SessionSnapshot =
        container?.cookieStore?.sessionSnapshotFlow?.value ?: SessionSnapshot()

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
}
