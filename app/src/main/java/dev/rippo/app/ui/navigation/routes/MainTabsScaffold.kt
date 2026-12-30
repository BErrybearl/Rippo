package dev.rippo.app.ui.navigation

import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.model.mainTabLogicalKey
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.EaseSlide
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.profile.profileDisplayName
import dev.rippo.app.ui.settings.HomeTabReselectAction
import dev.rippo.app.ui.settings.SettingsCategory
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.MessageViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.launch

/**
 * R3-5：MainTabs 主壳（抽屉 + 顶/底栏 + HorizontalPager + 主 Tab 调度，从 RippoNavGraph.kt 拆出）。
 * 五个主 Tab 内容在 FeedTabRoutes.kt / DiscoverMessageProfileTabs.kt；所有状态经 RippoRouteScope 读取。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainTabsRouteBody(
    env: RippoRouteScope,
    isUnderlayPreview: Boolean = false,
) {
    with(env) {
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
            }.collectAsStateWithLifecycle(initialValue = emptyList())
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
                            UiBottomTab.HOME -> HomeFeedTab(
                                env = env,
                                contentModifier = contentModifier,
                                pageIsSettled = pageIsSettled,
                                isUnderlayPreview = isUnderlayPreview,
                                openDrawer = openDrawer,
                                navBarMode = navBarMode,
                            )
                            UiBottomTab.GROUPS -> GroupsFeedTab(
                                env = env,
                                contentModifier = contentModifier,
                                pageIsSettled = pageIsSettled,
                                isUnderlayPreview = isUnderlayPreview,
                                openDrawer = openDrawer,
                                navBarMode = navBarMode,
                            )
                            UiBottomTab.DISCOVER -> DiscoverTab(
                                env = env,
                                contentModifier = contentModifier,
                                pageIsSettled = pageIsSettled,
                                isUnderlayPreview = isUnderlayPreview,
                                openDrawer = openDrawer,
                                navBarMode = navBarMode,
                            )
                            UiBottomTab.MESSAGE -> MessageTab(
                                env = env,
                                contentModifier = contentModifier,
                                pageIsSettled = pageIsSettled,
                                isUnderlayPreview = isUnderlayPreview,
                                openDrawer = openDrawer,
                                navBarMode = navBarMode,
                            )
                            UiBottomTab.PROFILE -> ProfileTab(
                                env = env,
                                contentModifier = contentModifier,
                                pageIsSettled = pageIsSettled,
                                isUnderlayPreview = isUnderlayPreview,
                                openDrawer = openDrawer,
                                navBarMode = navBarMode,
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
