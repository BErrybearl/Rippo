package dev.rippo.app.ui.navigation

import android.os.Build
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.designsystem.rememberRippoScrollCollapseState
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.network.isWifiConnected
import dev.rippo.app.core.network.shouldAutoPlayMedia
import dev.rippo.app.core.theme.DurationImageZoom
import dev.rippo.app.core.theme.DurationSheetEnter
import dev.rippo.app.core.theme.DurationSheetExit
import dev.rippo.app.core.theme.DurationSlide
import dev.rippo.app.core.theme.DurationTabFade
import dev.rippo.app.core.theme.motionDuration
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.data.local.SessionStatus
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.media.VideoQuality
import dev.rippo.app.ui.viewmodel.FilterViewModel
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.viewmodel.resolveHomeTimelineCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * R3-5：壳层业务状态、五个主 Tab ViewModel（Activity 级 `viewModel()`）与偏好/会话副作用。
 * 返回的 [RippoRouteScope] 供路由内容与渲染层读取；导航栈/返回/预测性返回由
 * `RippoNavigator.kt` 的 [RippoNavigatorState] 持有。
 */
@Composable
internal fun rememberRippoShellState(
    nav: RippoNavigatorState,
    repository: FeedRepository,
    themeMode: UiThemeMode,
    densityMode: UiDensityMode,
    visibleTabs: List<UiBottomTab>,
    onThemeChange: (UiThemeMode) -> Unit,
    onDensityChange: (UiDensityMode) -> Unit,
    onVisibleTabsChange: (List<UiBottomTab>) -> Unit,
    onCookieSubmitted: (String) -> Unit,
    container: RippoContainer?,
    preferences: RippoPreferences,
): RippoRouteScope {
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
    val latestPrefsState = rememberUpdatedState(preferences)
    val latestPrefs by latestPrefsState
    // W5D-2：偏好 → 容器内非 Compose 组件的同步（每次偏好变化后生效）。
    LaunchedEffect(container, preferences.state.preventDuplicateImageSave) {
        container?.mediaDownloadManager?.preventDuplicateSave =
            preferences.state.preventDuplicateImageSave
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
    val selectedTabState = rememberSaveable { mutableStateOf(initialTab) }
    var selectedTab by selectedTabState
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

    // W6E：首页/分组的列表状态提升到路由内容之外，往返二级页以及预测性返回底层预览都共享同一位置。
    val feedHomeListState = rememberLazyListState()
    val feedGroupsListState = rememberLazyListState()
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

    // 分 Tab 的「回顶」触发器：持久化以匹配消费端 rememberSaveable，重建后不会归零吞点击。
    val scrollToTopTriggers = rememberSaveable(saver = SCROLL_TO_TOP_TRIGGERS_SAVER) {
        mutableStateMapOf<UiBottomTab, Int>()
    }
    val lastHomeRefreshTriggerMsState = remember { mutableLongStateOf(0L) }
    var lastHomeRefreshTriggerMs by lastHomeRefreshTriggerMsState
    val selectedDiscoverTabState = remember { mutableStateOf(DiscoverTab.HOT_SEARCH) }
    var selectedDiscoverTab by selectedDiscoverTabState
    // W5C-1 侧栏菜单顺序/显隐：DataStore 持久化值 + 本地立即生效镜像（保存后立刻重排）。
    // V6.3：保存期间忽略延迟的 DataStore 回声，且按归一化结果比对，杜绝重排闪烁/回弹。
    val drawerMenuOrderState = remember { mutableStateOf(preferences.state.drawerMenuOrder) }
    var drawerMenuOrder by drawerMenuOrderState
    val drawerMenuHiddenState = remember { mutableStateOf(preferences.state.drawerMenuHidden) }
    var drawerMenuHidden by drawerMenuHiddenState
    val drawerSaveInFlightState = remember { mutableStateOf(false) }
    var drawerSaveInFlight by drawerSaveInFlightState
    val drawerSaveTokenState = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var drawerSaveToken by drawerSaveTokenState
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
    val localVideoQualityState = remember { mutableStateOf<VideoQuality?>(null) }
    var localVideoQuality by localVideoQualityState
    val defaultVideoQuality =
        localVideoQuality ?: videoQualityFromName(preferences.state.defaultVideoQuality)
    val cacheSizeTextState = remember { mutableStateOf("0.0 MB") }
    var cacheSizeText by cacheSizeTextState
    val showBackupDialogState = remember { mutableStateOf(false) }
    var showBackupDialog by showBackupDialogState
    val backupDialogInitialJsonState = remember { mutableStateOf<String?>(null) }
    var backupDialogInitialJson by backupDialogInitialJsonState
    val diagnosticSummaryState = remember { mutableStateOf<String?>(null) }
    var diagnosticSummary by diagnosticSummaryState

    // R3-5：五个主 Tab ViewModel 通过 viewModel() 挂到 ComponentActivity，重组/切 Tab 不重建，
    // Activity 配置变更重建时由 ViewModelStore 保留；无容器预览/测试回退分支保持不变。
    val mainTabs = rememberMainTabViewModels(
        container = container,
        repository = repository,
        preferences = preferences,
        onThemeChange = onThemeChange,
        onDensityChange = onDensityChange,
        onVisibleTabsChange = onVisibleTabsChange,
    )
    val feedViewModel = mainTabs.feed
    val discoverViewModel = mainTabs.discover
    val messageViewModel = mainTabs.message
    val profileViewModel = mainTabs.profile
    val filterViewModel = mainTabs.filter
    val effectivePreferences = mainTabs.effectivePreferences

    LaunchedEffect(container, effectivePreferences.state.showRecentlyLiked) {
        container?.showRecentlyLiked = effectivePreferences.state.showRecentlyLiked
    }

    LaunchedEffect(
        discoverViewModel,
        preferences.state.hideHotBlock,
        preferences.state.recordHotSearchHistory,
    ) {
        discoverViewModel.setHideHotBlock(preferences.state.hideHotBlock)
        discoverViewModel.setRecordHotSearchHistory(preferences.state.recordHotSearchHistory)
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

    LaunchedEffect(effectivePreferences.state) {
        // R3-5：外部偏好单向同步，不触发 onPreferencesChanged 回写 DataStore（避免重建首帧覆盖用户设置）。
        filterViewModel.syncPreferencesFromExternal(effectivePreferences.state)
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

    val filterState by filterViewModel.state.collectAsStateWithLifecycle()
    val discoverState by discoverViewModel.uiState.collectAsStateWithLifecycle()
    val discoverErrorMessage by discoverViewModel.errorMessage.collectAsStateWithLifecycle()
    val messageState by messageViewModel.uiState.collectAsStateWithLifecycle()
    val messageRefreshing by messageViewModel.isRefreshing.collectAsStateWithLifecycle()
    val profileState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val profileLoading by profileViewModel.isLoading.collectAsStateWithLifecycle()
    val profileSessionValidity by profileViewModel.sessionValidity.collectAsStateWithLifecycle()
    val profileRemovingAccountUid by profileViewModel.removingAccountUid.collectAsStateWithLifecycle()
    val profileErrorMessage by profileViewModel.errorMessage.collectAsStateWithLifecycle()
    // W6E：切号成功（当前账号 uid 实际变化）后失效栈内详情评论缓存，
    // 返回同一 detail entry 时按新身份重拉评论；失败回滚不算变化。
    var lastActiveProfileUid by remember { mutableStateOf("") }
    LaunchedEffect(profileState.currentUser.id) {
        val nowUid = profileState.currentUser.id
        if (lastActiveProfileUid.isNotBlank() && nowUid.isNotBlank() &&
            nowUid != lastActiveProfileUid
        ) {
            nav.invalidatePostDetailCommentsForSessionChange()
        }
        if (nowUid.isNotBlank()) lastActiveProfileUid = nowUid
    }
    val feedState by feedViewModel.state.collectAsStateWithLifecycle()
    // W5C-1：「加入/移出稍后再看」菜单项的状态来源（profileState.readLaterItems 已由 ViewModel 汇总）。
    val readLaterIds = profileState.readLaterItems.map { it.postId }.toSet()
    LaunchedEffect(feedState.items) {
        feedState.items.filterIsInstance<FeedItem.Post>().forEach { item ->
            nav.postCache[item.post.id] = item.post
        }
    }

    return RippoRouteScope(
        context = context,
        container = container,
        scope = scope,
        preferences = preferences,
        latestPrefs = latestPrefs,
        themeMode = themeMode,
        densityMode = densityMode,
        visibleTabs = visibleTabs,
        onThemeChange = onThemeChange,
        onDensityChange = onDensityChange,
        onVisibleTabsChange = onVisibleTabsChange,
        onCookieSubmitted = onCookieSubmitted,
        sessionSnapshot = sessionSnapshot,
        sessionStatus = sessionStatus,
        isWifi = isWifi,
        allowAutoPlayMedia = allowAutoPlayMedia,
        externalBrowserToolbarColor = externalBrowserToolbarColor,
        routeMotionEnabled = routeMotionEnabled,
        routeMotionSpeedScale = routeMotionSpeedScale,
        slideDurationMs = slideDurationMs,
        sheetEnterDurationMs = sheetEnterDurationMs,
        sheetExitDurationMs = sheetExitDurationMs,
        mediaDurationMs = mediaDurationMs,
        feedViewModel = feedViewModel,
        discoverViewModel = discoverViewModel,
        messageViewModel = messageViewModel,
        profileViewModel = profileViewModel,
        filterViewModel = filterViewModel,
        feedState = feedState,
        discoverState = discoverState,
        discoverErrorMessage = discoverErrorMessage,
        messageState = messageState,
        messageRefreshing = messageRefreshing,
        profileState = profileState,
        profileLoading = profileLoading,
        profileSessionValidity = profileSessionValidity,
        profileRemovingAccountUid = profileRemovingAccountUid,
        profileErrorMessage = profileErrorMessage,
        filterState = filterState,
        readLaterIds = readLaterIds,
        badgeReminderCategories = badgeReminderCategories,
        loadLongText = loadLongText,
        feedScrollCollapseState = feedScrollCollapseState,
        topBarScrollCollapseState = topBarScrollCollapseState,
        bottomBarScrollCollapseState = bottomBarScrollCollapseState,
        scrollToTopTriggers = scrollToTopTriggers,
        feedHomeListState = feedHomeListState,
        feedGroupsListState = feedGroupsListState,
        nav = nav,
        selectedTabState = selectedTabState,
        selectedDiscoverTabState = selectedDiscoverTabState,
        lastHomeRefreshTriggerMsState = lastHomeRefreshTriggerMsState,
        drawerMenuOrderState = drawerMenuOrderState,
        drawerMenuHiddenState = drawerMenuHiddenState,
        drawerSaveInFlightState = drawerSaveInFlightState,
        drawerSaveTokenState = drawerSaveTokenState,
        localVideoQualityState = localVideoQualityState,
        cacheSizeTextState = cacheSizeTextState,
        showBackupDialogState = showBackupDialogState,
        backupDialogInitialJsonState = backupDialogInitialJsonState,
        diagnosticSummaryState = diagnosticSummaryState,
    )
}
