package dev.rippo.app

import android.os.Looper
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.detail.DetailTab
import dev.rippo.app.ui.navigation.PostDetailRouteState
import dev.rippo.app.ui.navigation.RippoFramePhase
import dev.rippo.app.ui.navigation.RippoMainShell
import dev.rippo.app.ui.navigation.RippoNavFrame
import dev.rippo.app.ui.navigation.RippoNavigatorState
import dev.rippo.app.ui.navigation.RippoRoute
import dev.rippo.app.ui.navigation.RippoRouteMotionKind
import dev.rippo.app.ui.navigation.RippoShellRender
import dev.rippo.app.ui.navigation.RouteViewModelStoreOwner
import dev.rippo.app.ui.navigation.motionKind
import dev.rippo.app.ui.navigation.rememberRippoNavigator
import dev.rippo.app.ui.navigation.rememberRippoShellState
import dev.rippo.app.ui.navigation.resolveIsUnderlay
import dev.rippo.app.ui.navigation.resolveRouteScrim
import dev.rippo.app.ui.navigation.rippoFramePhase
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * R3-5 行为回归：
 * ① RouteViewModelStoreOwner.clear() 真正触发 ViewModel.onCleared() 并取消 viewModelScope；
 * ② 路由 pop / 宿主销毁清理路由 owner 与其 UI 状态；
 * ③ 主 Tab ViewModel 通过 viewModel() 挂 Activity：切 Tab/重组/保存态恢复不重建且有状态；
 * ④ isUnderlay / routeScrim 纯函数边界（Enter/Exit/Visible、连续返回、深度组合、媒体/模态、预测性提交抑制）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RouteLifecycleAndRestorationTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---- ① RouteViewModelStoreOwner.clear() ----

    @Test
    fun routeViewModelStoreOwner_clear_triggersOnClearedAndCancelsViewModelScope() {
        val owner = RouteViewModelStoreOwner()
        val vm = ViewModelProvider(owner, routeProbeFactory())[RouteProbeViewModel::class.java]
        idleMainLooper()
        assertTrue("viewModelScope 应在创建后启动", vm.scopeStarted)
        assertEquals(0, vm.clearedCount)
        assertFalse(vm.scopeCancelled)

        owner.clear()
        idleMainLooper()

        assertEquals("clear() 必须触发 onCleared() 一次", 1, vm.clearedCount)
        assertTrue("clear() 必须取消 viewModelScope", vm.scopeCancelled)
        assertTrue(owner.isCleared)

        // 幂等：再次 clear 不重复触发 onCleared。
        owner.clear()
        idleMainLooper()
        assertEquals(1, vm.clearedCount)
    }

    // ---- ② 路由 pop / 宿主销毁清理 ----

    @Test
    fun popRoute_clearsRouteViewModelStoreAndUiState() {
        val nav = RippoNavigatorState()
        val owner = nav.ownerFor(0)
        val mainVm = ViewModelProvider(owner, routeProbeFactory())[RouteProbeViewModel::class.java]
        idleMainLooper()
        assertTrue(mainVm.scopeStarted)

        nav.pushRoute(RippoRoute.PostDetail(probePost("p1")))
        val entryId = nav.routeEntryIds.last()
        assertTrue(entryId > 0)
        nav.detailRouteStates[entryId] = PostDetailRouteState()
        val routeOwner = nav.ownerFor(entryId)
        val routeVm = ViewModelProvider(routeOwner, routeProbeFactory())[RouteProbeViewModel::class.java]
        idleMainLooper()
        assertEquals(2, nav.ownerCount())
        // 模拟该路由帧已进入 AnimatedContent 组合（真实 Compose 中由帧内 DisposableEffect 登记）。
        nav.onRouteFrameEntered(entryId)

        nav.popRoute()
        idleMainLooper()

        // R3-5：退出帧仍组合期间只标记 retiring，不 remove/clear，避免退出帧重组重建 owner/VM。
        assertEquals("退出帧未离开前不得触发 onCleared()", 0, routeVm.clearedCount)
        assertFalse(routeOwner.isCleared)
        assertTrue("退出帧未离开前保留详情 UI 状态", nav.detailRouteStates.containsKey(entryId))
        assertEquals(1, nav.routeStack.size)
        assertEquals(2, nav.ownerCount())
        assertEquals(0, mainVm.clearedCount)
        assertFalse(mainVm.scopeCancelled)

        // 退出帧离开组合后释放：触发 onCleared + 取消 scope，并移除 UI 状态；重复释放幂等。
        nav.releaseRouteOwner(entryId)
        idleMainLooper()
        assertEquals("退出帧离开后必须触发该路由 VM 的 onCleared() 一次", 1, routeVm.clearedCount)
        assertTrue("退出帧离开后必须取消该路由 VM 的 viewModelScope", routeVm.scopeCancelled)
        assertTrue(routeOwner.isCleared)
        assertFalse("释放后应移除该 entry 的详情 UI 状态", nav.detailRouteStates.containsKey(entryId))
        assertEquals("只清理被弹出 entry 的 owner，根路由 owner 仍存活", 1, nav.ownerCount())
        nav.releaseRouteOwner(entryId)
        idleMainLooper()
        assertEquals("重复 release 不得二次 onCleared", 1, routeVm.clearedCount)
    }

    @Test
    fun clearAllRouteOwners_hostDestroy_clearsEveryLiveRouteOwner() {
        val nav = RippoNavigatorState()
        val owners = mutableListOf<RouteViewModelStoreOwner>()
        val viewModels = mutableListOf<RouteProbeViewModel>()
        nav.pushRoute(RippoRoute.UserProfile(uid = "u1", screenName = "甲"))
        nav.pushRoute(RippoRoute.SuperTopicFeed(topicName = "话题"))
        listOf(0, nav.routeEntryIds[nav.routeEntryIds.lastIndex - 1], nav.routeEntryIds.last()).forEach { entryId ->
            val owner = nav.ownerFor(entryId)
            owners += owner
            viewModels += ViewModelProvider(owner, routeProbeFactory())[RouteProbeViewModel::class.java]
        }
        idleMainLooper()
        assertEquals(3, nav.ownerCount())

        nav.clearAllRouteOwners()
        idleMainLooper()

        owners.forEach { assertTrue(it.isCleared) }
        viewModels.forEach {
            assertEquals(1, it.clearedCount)
            assertTrue(it.scopeCancelled)
        }
        assertEquals(0, nav.ownerCount())
    }

    // ---- ③ 主 Tab ViewModel 生命周期与保存态恢复 ----

    @Test
    fun mainTabViewModel_reusedAcrossTabSwitchAndRecomposition_keepsState() {
        var creations = 0
        val factory = viewModelFactory {
            initializer {
                creations += 1
                MainTabProbeViewModel()
            }
        }
        var tab by mutableStateOf(0)
        var latest: MainTabProbeViewModel? = null

        composeRule.setContent {
            MainTabProbeHost(tab = tab, factory = factory) { latest = it }
        }
        composeRule.waitForIdle()
        assertEquals(1, creations)
        val first = latest
        assertNotNull(first)

        composeRule.onNodeWithTag("probe_inc").performClick()
        composeRule.waitForIdle()
        assertEquals(1, first!!.counter)

        // 模拟切换主 Tab / 父级重组：同一 Activity ViewModelStore 下 viewModel() 必须复用实例。
        composeRule.runOnIdle { tab = 1 }
        composeRule.waitForIdle()
        assertSame(first, latest)
        assertEquals(1, creations)
        assertEquals(1, latest!!.counter)

        composeRule.onNodeWithTag("probe_inc").performClick()
        composeRule.waitForIdle()
        assertEquals(2, latest!!.counter)
    }

    @Test
    fun mainTabViewModel_survivesStateRestoration_andKeepsObservableState() {
        var creations = 0
        val factory = viewModelFactory {
            initializer {
                creations += 1
                MainTabProbeViewModel()
            }
        }
        var tab by mutableStateOf(0)
        var latest: MainTabProbeViewModel? = null
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            MainTabProbeHost(tab = tab, factory = factory) { latest = it }
        }
        composeRule.waitForIdle()
        val first = latest
        assertNotNull(first)
        assertEquals(1, creations)
        composeRule.onNodeWithTag("probe_inc").performClick()
        composeRule.waitForIdle()
        assertEquals(1, first!!.counter)

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        assertSame("保存态恢复后 viewModel() 应返回原实例", first, latest)
        assertEquals("恢复不应重新调用工厂创建 VM", 1, creations)
        assertEquals("VM 内状态应跨恢复保留", 1, latest!!.counter)
    }

    @Test
    fun mainShell_stateRestoration_keepsFeedViewModelAndRestoresSelectedTab() {
        val repo = RouteLifecycleFeedRepository()
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = repo,
                    visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.MESSAGE),
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = listOf(BottomTab.HOME, BottomTab.MESSAGE),
                            startupTab = BottomTab.HOME,
                            autoHideTopBar = false,
                        )
                    ),
                )
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("post_card_p1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        val callsAfterFirstLoad = repo.timelineCalls
        assertTrue("首页应已完成首刷", callsAfterFirstLoad >= 1)

        // 切到消息再切回首页：FeedViewModel 复用，不应重新拉取时间线。
        composeRule.onNodeWithTag("bottom_tab_MESSAGE").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        composeRule.waitForIdle()
        assertEquals("切 Tab 不应重建 FeedViewModel/重拉首页", callsAfterFirstLoad, repo.timelineCalls)
        composeRule.onNodeWithTag("bottom_tab_HOME").assertIsSelected()

        // 停到消息 Tab 后模拟保存态恢复：selectedTab 恢复为 MESSAGE，FeedViewModel 仍不重建。
        composeRule.onNodeWithTag("bottom_tab_MESSAGE").performClick()
        composeRule.waitForIdle()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        assertEquals("保存态恢复不应重建 FeedViewModel", callsAfterFirstLoad, repo.timelineCalls)
        composeRule.onNodeWithTag("bottom_tab_MESSAGE").assertIsSelected()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tab_MESSAGE").assertIsDisplayed()
    }

    // ---- ④ isUnderlay / routeScrim 纯函数 ----

    @Test
    fun routeFramePhase_mapsEnterExitVisibleFromTransitionSegment() {
        assertEquals(
            RippoFramePhase.Exit,
            rippoFramePhase(EnterExitState.Visible, EnterExitState.Visible, EnterExitState.PostExit),
        )
        assertEquals(
            RippoFramePhase.Exit,
            rippoFramePhase(EnterExitState.PostExit, EnterExitState.Visible, EnterExitState.PostExit),
        )
        assertEquals(
            RippoFramePhase.Enter,
            rippoFramePhase(EnterExitState.PreEnter, EnterExitState.PreEnter, EnterExitState.Visible),
        )
        assertEquals(
            RippoFramePhase.Visible,
            rippoFramePhase(EnterExitState.Visible, EnterExitState.Visible, EnterExitState.Visible),
        )
    }

    @Test
    fun isUnderlay_derivesFromSegmentDepthAndPhase_forPushPopAndConsecutiveBack() {
        val root = navFrame(RippoRoute.MainTabs, depth = 1, generation = 0, token = 10)
        val detail = navFrame(RippoRoute.SettingsHome, depth = 2, generation = 1, token = 10)
        val favorites = navFrame(RippoRoute.Favorites, depth = 3, generation = 2, token = 10)

        // Push 1→2：退场旧底页为 underlay；进入顶页/可见顶页都不是。
        assertTrue(resolveIsUnderlay(0, 1, RippoFramePhase.Exit, root, detail))
        assertFalse(resolveIsUnderlay(1, 2, RippoFramePhase.Enter, root, detail))
        assertFalse(resolveIsUnderlay(1, 2, RippoFramePhase.Visible, root, detail))

        // Push 2→3：仅 initial 帧（gen1/depth2）在 Exit 时是 underlay；更深页无关；顶页 Enter 不是。
        val pushInitial = navFrame(RippoRoute.SettingsHome, 2, 1, 11)
        val pushTarget = navFrame(RippoRoute.Favorites, 3, 2, 11)
        assertTrue(resolveIsUnderlay(1, 2, RippoFramePhase.Exit, pushInitial, pushTarget))
        assertFalse(resolveIsUnderlay(2, 3, RippoFramePhase.Enter, pushInitial, pushTarget))
        assertFalse(resolveIsUnderlay(0, 1, RippoFramePhase.Exit, pushInitial, pushTarget))
        assertFalse(resolveIsUnderlay(1, 2, RippoFramePhase.Visible, pushInitial, pushTarget))

        // Pop 3→2：target 返回页（gen1/depth2）在 Enter/Visible 为 underlay；退场顶页不是。
        val popInitial = navFrame(RippoRoute.Favorites, 3, 2, 12)
        val popTarget = navFrame(RippoRoute.SettingsHome, 2, 1, 12)
        assertTrue(resolveIsUnderlay(1, 2, RippoFramePhase.Enter, popInitial, popTarget))
        assertTrue(resolveIsUnderlay(1, 2, RippoFramePhase.Visible, popInitial, popTarget))
        assertFalse(resolveIsUnderlay(2, 3, RippoFramePhase.Exit, popInitial, popTarget))
        assertFalse(resolveIsUnderlay(2, 3, RippoFramePhase.Enter, popInitial, popTarget))

        // 连续第二次返回：segment 变为 2→1，旧顶页（gen1/depth2）退场为前景，不再当 underlay。
        val secondPopInitial = navFrame(RippoRoute.SettingsHome, 2, 1, 13)
        val secondPopTarget = navFrame(RippoRoute.MainTabs, 1, 0, 13)
        assertTrue(resolveIsUnderlay(0, 1, RippoFramePhase.Visible, secondPopInitial, secondPopTarget))
        assertFalse(resolveIsUnderlay(1, 2, RippoFramePhase.Exit, secondPopInitial, secondPopTarget))
        assertFalse(resolveIsUnderlay(2, 3, RippoFramePhase.Exit, secondPopInitial, secondPopTarget))

        // 连续返回跨多级（4→2）：target depth2 为 underlay；退场 depth4 为前景。
        val deepInitial = navFrame(RippoRoute.Favorites, 4, 3, 14)
        val deepTarget = navFrame(RippoRoute.SettingsHome, 2, 1, 14)
        assertTrue(resolveIsUnderlay(1, 2, RippoFramePhase.Visible, deepInitial, deepTarget))
        assertFalse(resolveIsUnderlay(3, 4, RippoFramePhase.Exit, deepInitial, deepTarget))
        assertFalse(resolveIsUnderlay(2, 3, RippoFramePhase.Exit, deepInitial, deepTarget))

        // 同深度（仅 token 变化，看图器 overlay 关闭）：不产生 underlay。
        assertFalse(resolveIsUnderlay(1, 2, RippoFramePhase.Visible, pushInitial, pushInitial))
    }

    @Test
    fun routeScrim_standardOnly_peakOnUnderlay_mediaModalZero_andPredictiveCommitSuppressed() {
        val root = navFrame(RippoRoute.MainTabs, 1, 0, 20)
        val detail = navFrame(RippoRoute.SettingsHome, 2, 1, 20)
        val deeper = navFrame(RippoRoute.Favorites, 3, 2, 20)

        // MainTabs(Root) 作为底层不加遮罩（其常驻层由 mainTabsOverlayFactor 单独驱动）。
        assertEquals(
            0f,
            resolveRouteScrim(0, 1, RippoRouteMotionKind.Root, RippoFramePhase.Exit, root, detail, scrimPeak = 0.10f),
            0f,
        )
        // Standard 顶页 + Standard 底层：退场底层取峰值（浅色 0.10 / 深色 0.26）。
        val pushInitial = navFrame(RippoRoute.SettingsHome, 2, 1, 21)
        val pushTarget = navFrame(RippoRoute.Favorites, 3, 2, 21)
        assertEquals(
            RippoRouteMotionKind.Standard,
            pushInitial.route.motionKind(),
        )
        assertEquals(
            0.26f,
            resolveRouteScrim(1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Exit, pushInitial, pushTarget, scrimPeak = 0.26f),
            0f,
        )
        assertEquals(
            0.10f,
            resolveRouteScrim(1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Exit, pushInitial, pushTarget, scrimPeak = 0.10f),
            0f,
        )
        assertEquals(
            0f,
            resolveRouteScrim(2, 3, RippoRouteMotionKind.Standard, RippoFramePhase.Enter, pushInitial, pushTarget, scrimPeak = 0.26f),
            0f,
        )

        // Pop 3→2：返回页在 Enter 时峰值，Visible 后归零；退场顶页不取遮罩。
        val popInitial = navFrame(RippoRoute.Favorites, 3, 2, 22)
        val popTarget = navFrame(RippoRoute.SettingsHome, 2, 1, 22)
        assertEquals(
            0.26f,
            resolveRouteScrim(1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Enter, popInitial, popTarget, scrimPeak = 0.26f),
            0f,
        )
        assertEquals(
            0f,
            resolveRouteScrim(1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Visible, popInitial, popTarget, scrimPeak = 0.26f),
            0f,
        )
        assertEquals(
            0f,
            resolveRouteScrim(2, 3, RippoRouteMotionKind.Standard, RippoFramePhase.Exit, popInitial, popTarget, scrimPeak = 0.26f),
            0f,
        )

        // 预测性返回提交 / 看图器关闭那次 pop：通过本次 segment 的 target token 抑制，不二次播放。
        assertEquals(
            0f,
            resolveRouteScrim(
                1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Enter, popInitial, popTarget,
                predictiveCommittedGeneration = 22, scrimPeak = 0.26f,
            ),
            0f,
        )
        assertEquals(
            0f,
            resolveRouteScrim(
                1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Enter, popInitial, popTarget,
                skipExitMotionGeneration = 22, scrimPeak = 0.26f,
            ),
            0f,
        )
        assertEquals(
            0.26f,
            resolveRouteScrim(
                1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Enter, popInitial, popTarget,
                predictiveCommittedGeneration = 99, skipExitMotionGeneration = 100, scrimPeak = 0.26f,
            ),
            0f,
        )

        // Media / Modal 顶层不产生 Standard 遮罩。
        val loginTarget = navFrame(RippoRoute.Login, 2, 1, 23)
        assertEquals(
            0f,
            resolveRouteScrim(0, 1, RippoRouteMotionKind.Root, RippoFramePhase.Exit, root, loginTarget, scrimPeak = 0.26f),
            0f,
        )
        val mediaTarget = navFrame(RippoRoute.ImageViewer(emptyList(), 0, ImageViewerSource.FEED), 3, 2, 24)
        val beforeMedia = navFrame(RippoRoute.SettingsHome, 2, 1, 24)
        assertEquals(
            0f,
            resolveRouteScrim(1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Exit, beforeMedia, mediaTarget, scrimPeak = 0.26f),
            0f,
        )
        // Media 作为底层（例如从媒体页返回）：底层自身 kind 非 Standard → 0。
        assertEquals(
            0f,
            resolveRouteScrim(1, 2, RippoRouteMotionKind.Media, RippoFramePhase.Enter, mediaTarget, beforeMedia, scrimPeak = 0.26f),
            0f,
        )
        // MainTabs(Root) 作为底层 → 0。
        assertEquals(
            0f,
            resolveRouteScrim(0, 1, RippoRouteMotionKind.Root, RippoFramePhase.Enter, detail, root, scrimPeak = 0.26f),
            0f,
        )

        // 同深度 token 变化：无 underlay，无遮罩。
        assertEquals(
            0f,
            resolveRouteScrim(1, 2, RippoRouteMotionKind.Standard, RippoFramePhase.Visible, pushInitial, pushInitial, scrimPeak = 0.10f),
            0f,
        )
        // 深层无关帧不取遮罩。
        assertEquals(
            0f,
            resolveRouteScrim(0, 1, RippoRouteMotionKind.Root, RippoFramePhase.Exit, deeper, popTarget, scrimPeak = 0.10f),
            0f,
        )
    }

    // ---- 临时探针：带退出动画的 pop 不应复活/泄漏路由 owner ----

    @Test
    fun popRoute_withExitMotion_doesNotResurrectRouteOwner() {
        val appContext = org.robolectric.RuntimeEnvironment.getApplication()
        val previousScale = android.provider.Settings.Global.getFloat(
            appContext.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        android.provider.Settings.Global.putFloat(
            appContext.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        val repo = RouteLifecycleFeedRepository()
        lateinit var nav: RippoNavigatorState
        lateinit var capturedEnv: dev.rippo.app.ui.navigation.RippoRouteScope
        val prefsState = mutableStateOf(
            RippoPreferences(
                state = RippoPreferencesState(
                    visibleTabs = listOf(BottomTab.HOME),
                    startupTab = BottomTab.HOME,
                    animationSpeedScale = 1f,
                    predictiveBackEnabled = false,
                ),
            ),
        )
        composeRule.setContent {
            RippoTheme {
                nav = rememberRippoNavigator()
                val env = rememberRippoShellState(
                    nav = nav,
                    repository = repo,
                    themeMode = UiThemeMode.SYSTEM,
                    densityMode = UiDensityMode.COMPACT,
                    visibleTabs = listOf(UiBottomTab.HOME),
                    onThemeChange = {},
                    onDensityChange = {},
                    onVisibleTabsChange = {},
                    onCookieSubmitted = {},
                    container = null,
                    preferences = prefsState.value,
                )
                RippoShellRender(nav, env)
                capturedEnv = env
            }
        }
        composeRule.waitForIdle()
        assertTrue(
            "探针需要真实退出动画：routeMotionEnabled=${capturedEnv.routeMotionEnabled}, slide=${capturedEnv.slideDurationMs}",
            capturedEnv.routeMotionEnabled,
        )
        val envBeforePop = capturedEnv
        composeRule.runOnUiThread {
            nav.pushRoute(RippoRoute.PostDetail(probePost("exit_probe")))
        }
        composeRule.mainClock.advanceTimeBy(700)
        composeRule.waitForIdle()
        assertEquals("push 后应创建路由 owner", 1, nav.ownerCount())
        val poppedState = nav.detailRouteStates[1]
        assertNotNull("push 后应有详情 UI 状态", poppedState)
        val routeOwner = nav.ownerFor(1)
        val routeProbe = ViewModelProvider(routeOwner, routeProbeFactory())[RouteProbeViewModel::class.java]
        idleMainLooper()
        val createdAfterPush = nav.ownerCreatedCount

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { nav.popRoute() }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        // 退出动画期间详情页自身状态变化（真实场景：评论/页签/加载态更新）→ route body 重组。
        composeRule.runOnUiThread { poppedState!!.selectedTab.value = DetailTab.LIKES }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        // 退出动画期间壳状态变化（真实场景中 feed/preferences 等持续更新）→ 退出帧拿到新 env 后重组。
        composeRule.runOnUiThread {
            prefsState.value = prefsState.value.copy(
                state = prefsState.value.state.copy(autoHideTopBar = !prefsState.value.state.autoHideTopBar),
            )
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        assertTrue("壳状态变化应触发重组并产生新 env", capturedEnv !== envBeforePop)
        // 退出帧重组期间：ownerFor 仍返回原 owner，不新建 owner/VM；旧 owner 尚未 clear。
        assertSame("退出帧重组期间必须复用原 owner", routeOwner, nav.ownerFor(1))
        assertEquals("退出帧重组期间不得新建 owner", createdAfterPush, nav.ownerCreatedCount)
        assertEquals("退出帧重组期间 owner 尚未清理", 1, nav.ownerCount())
        assertEquals("退出帧重组期间旧 VM 尚未 onCleared", 0, routeProbe.clearedCount)
        assertFalse(routeOwner.isCleared)
        composeRule.mainClock.advanceTimeBy(1200)
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = true
        android.provider.Settings.Global.putFloat(
            appContext.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            previousScale,
        )
        assertEquals("退出动画结束后 owner 应被清理且不复活", 0, nav.ownerCount())
        assertEquals("退出帧离开组合后不得新建 owner", createdAfterPush, nav.ownerCreatedCount)
        assertEquals("退出帧离开组合后 onCleared 恰一次", 1, routeProbe.clearedCount)
        assertTrue("退出帧离开组合后旧 owner 已清理", routeOwner.isCleared)
        assertFalse("退出帧离开组合后详情 UI 状态已移除", nav.detailRouteStates.containsKey(1))
        assertEquals(
            "退出动画结束后 ownerCount 应为 0",
            0,
            nav.ownerCount(),
        )
    }

    // ---- helpers ----

    private fun idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun routeProbeFactory(): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = RouteProbeViewModel() as T
    }

    private fun probePost(id: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u_$id", screenName = "博主$id"),
        text = "正文$id",
        createdAt = "刚刚",
    )

    private fun navFrame(
        route: RippoRoute,
        depth: Int,
        generation: Int,
        token: Int = generation,
    ): RippoNavFrame = RippoNavFrame(
        route = route,
        depth = depth,
        generation = generation,
        transitionToken = token,
    )
}

/** 生命周期探针：onCleared 计数 + viewModelScope 启动/取消状态。 */
private class RouteProbeViewModel : ViewModel() {
    var clearedCount = 0
        private set
    var scopeStarted = false
        private set
    var scopeCancelled = false
        private set

    init {
        viewModelScope.launch {
            scopeStarted = true
            try {
                awaitCancellation()
            } finally {
                scopeCancelled = true
            }
        }
    }

    override fun onCleared() {
        clearedCount += 1
    }
}

/** 主 Tab ViewModel 复用探针：持有可观察状态，供切 Tab/重组/恢复测试断言。 */
private class MainTabProbeViewModel : ViewModel() {
    var counter by mutableIntStateOf(0)
        private set

    fun increment() {
        counter += 1
    }
}

@Composable
private fun MainTabProbeHost(
    tab: Int,
    factory: ViewModelProvider.Factory,
    onViewModel: (MainTabProbeViewModel) -> Unit,
) {
    val probe: MainTabProbeViewModel = viewModel(
        key = "rippo_route_test_main_tab",
        factory = factory,
    )
    onViewModel(probe)
    Column {
        Text(
            text = "tab=$tab count=${probe.counter}",
            modifier = Modifier.testTag("probe_text"),
        )
        Button(
            onClick = { probe.increment() },
            modifier = Modifier.testTag("probe_inc"),
        ) {
            Text("increment")
        }
    }
}

private class RouteLifecycleFeedRepository : FeedRepository {
    var timelineCalls = 0
        private set

    private val posts = listOf(
        UiPost(
            id = "p1",
            author = UiUser(id = "u1", screenName = "作者1"),
            text = "生命周期测试微博",
            createdAt = "1分钟前",
            source = "Android",
        )
    )

    override suspend fun getGroups(): List<UiFeedGroup> = listOf(
        UiFeedGroup(id = "all", title = "全部关注", isSystem = true),
    )

    override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> {
        timelineCalls += 1
        return posts
    }
}
