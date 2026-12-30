package dev.rippo.app

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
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
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.data.local.prefs.RippoPreferencesRepository
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.data.repo.FeedRepository as DomainFeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.ThemeMode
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
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.FilterViewModel
import dev.rippo.app.ui.viewmodel.MessageViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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

    @Test
    fun invalidatePostDetailCommentsForSessionChange_skipsRetiringEntry() {
        val nav = RippoNavigatorState()
        nav.pushRoute(RippoRoute.PostDetail(probePost("stay")))
        val activeEntryId = nav.routeEntryIds.last()
        val activeState = PostDetailRouteState().apply { loadedToken = 5 }
        nav.detailRouteStates[activeEntryId] = activeState
        nav.onRouteFrameEntered(activeEntryId)

        nav.pushRoute(RippoRoute.PostDetail(probePost("retiring")))
        val retiringEntryId = nav.routeEntryIds.last()
        val retiringState = PostDetailRouteState().apply { loadedToken = 7 }
        nav.detailRouteStates[retiringEntryId] = retiringState
        nav.onRouteFrameEntered(retiringEntryId)

        // 弹出顶部详情：仍处于退出动画期间（retiring），UI 状态还在 map 中。
        nav.popRoute()
        assertTrue(nav.detailRouteStates.containsKey(retiringEntryId))

        nav.invalidatePostDetailCommentsForSessionChange()

        assertEquals("栈内存活详情应失效并递增 reloadToken", -1, activeState.loadedToken)
        assertEquals(1, activeState.commentsReloadToken.intValue)
        assertEquals("退出中详情不应被失效重拉评论", 7, retiringState.loadedToken)
        assertEquals(0, retiringState.commentsReloadToken.intValue)

        nav.onRouteFrameDisposed(retiringEntryId)
        assertFalse(nav.detailRouteStates.containsKey(retiringEntryId))
        assertTrue(nav.detailRouteStates.containsKey(activeEntryId))
    }

    @Test
    fun consecutivePops_deferEachUntilFrameDisposed_andClearEachExactlyOnce() {
        val nav = RippoNavigatorState()
        val rootVm = ViewModelProvider(nav.ownerFor(0), routeProbeFactory())[RouteProbeViewModel::class.java]

        nav.pushRoute(RippoRoute.PostDetail(probePost("a")))
        val entryA = nav.routeEntryIds.last()
        val ownerA = nav.ownerFor(entryA)
        val vmA = ViewModelProvider(ownerA, routeProbeFactory())[RouteProbeViewModel::class.java]
        nav.onRouteFrameEntered(entryA)

        nav.pushRoute(RippoRoute.UserProfile(uid = "u_b", screenName = "B"))
        val entryB = nav.routeEntryIds.last()
        val ownerB = nav.ownerFor(entryB)
        val vmB = ViewModelProvider(ownerB, routeProbeFactory())[RouteProbeViewModel::class.java]
        nav.onRouteFrameEntered(entryB)
        // B 覆盖 A 时 A 离开组合，但 A 未弹出，owner 不得清理。
        nav.onRouteFrameDisposed(entryA)
        idleMainLooper()
        assertFalse(ownerA.isCleared)
        assertEquals(0, vmA.clearedCount)

        // 连续返回：pop B 后 A 重新进入组合，在 B 退出动画完成前又 pop A。
        nav.popRoute()
        nav.onRouteFrameEntered(entryA)
        nav.popRoute()
        idleMainLooper()
        assertFalse("B 退出帧未 dispose 前不得 clear", ownerB.isCleared)
        assertFalse("A 退出帧未 dispose 前不得 clear", ownerA.isCleared)
        assertEquals(3, nav.ownerCount())

        nav.onRouteFrameDisposed(entryB)
        idleMainLooper()
        assertTrue(ownerB.isCleared)
        assertEquals(1, vmB.clearedCount)
        assertTrue(vmB.scopeCancelled)
        assertFalse(ownerA.isCleared)
        assertEquals(2, nav.ownerCount())

        nav.onRouteFrameDisposed(entryA)
        idleMainLooper()
        assertTrue(ownerA.isCleared)
        assertEquals(1, vmA.clearedCount)
        assertTrue(vmA.scopeCancelled)
        assertEquals(1, nav.ownerCount())
        assertEquals(0, rootVm.clearedCount)
    }

    @Test
    fun popRoute_imageViewerReleasesImmediately_andSkipExitMotionMarksGeneration() {
        val nav = RippoNavigatorState()

        // 看图器为透明覆盖层，即使未登记 frame 或已登记 frame，pop 均立即释放 owner。
        nav.pushRoute(RippoRoute.ImageViewer(emptyList(), 0, ImageViewerSource.FEED))
        val viewerEntry = nav.routeEntryIds.last()
        val viewerOwner = nav.ownerFor(viewerEntry)
        val viewerVm = ViewModelProvider(viewerOwner, routeProbeFactory())[RouteProbeViewModel::class.java]
        nav.onRouteFrameEntered(viewerEntry)
        nav.popRoute(skipExitMotion = true)
        idleMainLooper()
        assertEquals(nav.navGeneration, nav.skipExitMotionGeneration)
        assertTrue("ImageViewer pop 应立即清理 owner", viewerOwner.isCleared)
        assertEquals(1, viewerVm.clearedCount)
        assertTrue(viewerVm.scopeCancelled)
        assertEquals(0, nav.ownerCount())

        // 普通路由 skipExitMotion=true：记录 skipExitMotionGeneration，退出帧 dispose 后清理恰一次。
        nav.pushRoute(RippoRoute.PostDetail(probePost("skip_exit")))
        val detailEntry = nav.routeEntryIds.last()
        val detailOwner = nav.ownerFor(detailEntry)
        val detailVm = ViewModelProvider(detailOwner, routeProbeFactory())[RouteProbeViewModel::class.java]
        nav.onRouteFrameEntered(detailEntry)
        nav.popRoute(skipExitMotion = true)
        idleMainLooper()
        assertEquals(nav.navGeneration, nav.skipExitMotionGeneration)
        assertFalse(detailOwner.isCleared)
        nav.onRouteFrameDisposed(detailEntry)
        idleMainLooper()
        assertTrue(detailOwner.isCleared)
        assertEquals(1, detailVm.clearedCount)
        assertEquals(0, nav.ownerCount())
    }

    @Test
    fun predictiveBackCancel_keepsTopRouteOwnerAndUiStateAlive() {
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
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val repo = RouteLifecycleFeedRepository()
            lateinit var nav: RippoNavigatorState
            activity.setContent {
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
                        preferences = RippoPreferences(
                            state = RippoPreferencesState(
                                visibleTabs = listOf(BottomTab.HOME),
                                startupTab = BottomTab.HOME,
                                animationSpeedScale = 1f,
                                predictiveBackEnabled = true,
                                predictiveBackDirection = "BOTH",
                            ),
                        ),
                    )
                    dev.rippo.app.ui.navigation.RippoPredictiveBackEffect(nav, env)
                    RippoShellRender(nav, env)
                }
            }
            pumpMainLooper()
            nav.pushRoute(RippoRoute.PostDetail(probePost("pb_cancel")))
            repeat(50) { pumpMainLooper() }
            val entryId = nav.routeEntryIds.last()
            val routeOwner = nav.ownerFor(entryId)
            val routeProbe = ViewModelProvider(routeOwner, routeProbeFactory())[RouteProbeViewModel::class.java]
            nav.detailRouteStates[entryId] = PostDetailRouteState().apply { selectedTab.value = DetailTab.LIKES }
            pumpMainLooper()

            val dispatcher = activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(
                androidx.activity.BackEventCompat(0f, 0f, 0f, androidx.activity.BackEventCompat.EDGE_LEFT),
            )
            dispatcher.dispatchOnBackProgressed(
                androidx.activity.BackEventCompat(10f, 0f, 0.5f, androidx.activity.BackEventCompat.EDGE_LEFT),
            )
            pumpMainLooper()
            dispatcher.dispatchOnBackCancelled()
            repeat(50) { pumpMainLooper() }

            assertEquals("预测性返回取消后不得弹出路由", 2, nav.routeStack.size)
            assertEquals("预测性返回取消后 owner 数量保持 1", 1, nav.ownerCount())
            assertFalse("预测性返回取消后 owner 不得 clear", routeOwner.isCleared)
            assertEquals("预测性返回取消后 VM 不得 onCleared", 0, routeProbe.clearedCount)
            assertTrue("预测性返回取消后详情 UI 状态应保留", nav.detailRouteStates.containsKey(entryId))
            assertEquals(DetailTab.LIKES, nav.detailRouteStates[entryId]?.selectedTab?.value)
            assertEquals(-1, nav.predictiveBackTopEntryId)
            assertTrue("预测性返回取消后 underlay 应复位", nav.predictiveBackUnderlay == null)
        } finally {
            android.provider.Settings.Global.putFloat(
                appContext.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                previousScale,
            )
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun mainShell_activityRecreate_withContainerAndDefaultRepo_reusesVmsUpdatesPrefsAndPersistsFilter() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        val cookieStore = SecureCookieStore(InMemoryVaultStorage(), PlainVaultCipher()).apply {
            saveEntries(
                "100001",
                listOf(CookieEntry(name = "SUB", value = "sub_recreate", domain = ".weibo.cn", path = "/")),
            )
        }
        val prefsRepo = RecordingPreferencesRepository()
        val remoteSource = RecordingTimelineRemoteSource()
        val container = RippoContainer(context)
        container.injectLazy("database", db)
        container.injectLazy("cookieStore", cookieStore)
        container.injectLazy("preferencesRepository", prefsRepo)
        container.injectLazy("okHttpClient", offlineOkHttpClient())
        container.injectLazy(
            "feedRepository",
            DomainFeedRepository(
                remoteSource = remoteSource,
                filterEvaluator = object : PostFilterEvaluator {
                    override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean =
                        ContentFilterEngine(
                            config,
                            showRecentlyLiked = container.showRecentlyLiked,
                        ).shouldHidePost(post)
                },
                readPositionStore = object : ReadPositionStore {
                    override suspend fun saveLastReadPostId(groupId: String, postId: String) = Unit
                    override suspend fun getLastReadPostId(groupId: String): String? = null
                    override suspend fun clearLastReadPostId(groupId: String) = Unit
                },
            ),
        )

        val oldThemeChanges = mutableListOf<UiThemeMode>()
        val oldDensityChanges = mutableListOf<UiDensityMode>()
        val oldTabChanges = mutableListOf<List<UiBottomTab>>()
        val newThemeChanges = mutableListOf<UiThemeMode>()
        val newDensityChanges = mutableListOf<UiDensityMode>()
        val newTabChanges = mutableListOf<List<UiBottomTab>>()

        val initialPrefs = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.DARK,
                densityMode = DensityMode.COMFORTABLE,
                visibleTabs = listOf(BottomTab.HOME, BottomTab.MESSAGE),
                startupTab = BottomTab.HOME,
                homeTimelineCount = "50",
                autoRefreshOnLaunch = true,
                autoRefreshOnGroupSwitch = false,
                showRecentlyLiked = false,
                autoHideTopBar = false,
            ),
        )
        // 模拟 DataStore 已持久化的非默认偏好；重建首帧会先传入默认 RippoPreferences() 占位。
        prefsRepo.seedSaved(initialPrefs)
        val prefsState = mutableStateOf(initialPrefs)

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val oldActivity = controller.get()
            // 不显式传 repository，覆盖生产默认 `remember { InMemorySampleFeedRepository() }` 路径。
            oldActivity.setContent {
                RippoTheme {
                    RippoMainShell(
                        container = container,
                        preferences = prefsState.value,
                        themeMode = UiThemeMode.SYSTEM,
                        densityMode = UiDensityMode.COMPACT,
                        visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.MESSAGE),
                        onThemeChange = { oldThemeChanges += it },
                        onDensityChange = { oldDensityChanges += it },
                        onVisibleTabsChange = { oldTabChanges += it },
                    )
                }
            }
            pumpMainLooper()
            waitUntilTrue("首次组合应把 showRecentlyLiked=false 同步到容器") {
                !container.showRecentlyLiked
            }
            assertTrue("外部偏好初始同步不应回写 DataStore", prefsRepo.appliedStates.isEmpty())

            val containerKey = System.identityHashCode(container)
            val expectedKeys = setOf(
                "rippo_main_shell_holder_${containerKey}_0",
                "rippo_main_feed_${containerKey}_0",
                "rippo_main_discover_$containerKey",
                "rippo_main_message_$containerKey",
                "rippo_main_profile_${containerKey}_0",
                "rippo_main_filter_${containerKey}_0",
            )
            val keysBefore = oldActivity.viewModelStore.keys().map { it.toString() }.toSet()
            assertTrue("重建前 Activity ViewModelStore 应包含全部主 Tab key：$keysBefore", keysBefore.containsAll(expectedKeys))
            assertTrue(
                "container 非空时 VM key 不得包含默认 repository 的 identityHashCode：$keysBefore",
                keysBefore.none {
                    it.startsWith("rippo_main_") && it !in expectedKeys
                },
            )

            val holderBefore = oldActivity.viewModelStore.get("rippo_main_shell_holder_${containerKey}_0")
                as dev.rippo.app.ui.navigation.MainTabShellHolder
            val feedBefore = oldActivity.viewModelStore.get("rippo_main_feed_${containerKey}_0") as FeedViewModel
            val discoverBefore = oldActivity.viewModelStore.get("rippo_main_discover_$containerKey") as DiscoverViewModel
            val messageBefore = oldActivity.viewModelStore.get("rippo_main_message_$containerKey") as MessageViewModel
            val profileBefore = oldActivity.viewModelStore.get("rippo_main_profile_${containerKey}_0") as ProfileViewModel
            val filterBefore = oldActivity.viewModelStore.get("rippo_main_filter_${containerKey}_0") as FilterViewModel
            assertEquals(initialPrefs.state, filterBefore.state.value.preferences)

            // 真实 Activity 配置变更重建：模拟 MainActivity 首帧传入默认 RippoPreferences()（DataStore 尚未发射）。
            prefsState.value = RippoPreferences()
            controller.recreate()
            val newActivity = controller.get()
            assertNotSame("recreate() 必须产生新的 Activity 实例", oldActivity, newActivity)
            newActivity.setContent {
                RippoTheme {
                    RippoMainShell(
                        container = container,
                        preferences = prefsState.value,
                        themeMode = UiThemeMode.SYSTEM,
                        densityMode = UiDensityMode.COMPACT,
                        visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.MESSAGE),
                        onThemeChange = { newThemeChanges += it },
                        onDensityChange = { newDensityChanges += it },
                        onVisibleTabsChange = { newTabChanges += it },
                    )
                }
            }
            pumpMainLooper()

            // (a) 全部主 Tab VM 跨重建复用，且 ViewModelStore 不新增任何重复 key。
            val keysAfter = newActivity.viewModelStore.keys().map { it.toString() }.toSet()
            assertEquals("重建后 ViewModelStore key 集合不得新增/残留旧 key", keysBefore, keysAfter)
            assertSame(holderBefore, newActivity.viewModelStore.get("rippo_main_shell_holder_${containerKey}_0"))
            assertSame(feedBefore, newActivity.viewModelStore.get("rippo_main_feed_${containerKey}_0"))
            assertSame(discoverBefore, newActivity.viewModelStore.get("rippo_main_discover_$containerKey"))
            assertSame(messageBefore, newActivity.viewModelStore.get("rippo_main_message_$containerKey"))
            assertSame(profileBefore, newActivity.viewModelStore.get("rippo_main_profile_${containerKey}_0"))
            assertSame(filterBefore, newActivity.viewModelStore.get("rippo_main_filter_${containerKey}_0"))

            // (a2) 重建首帧占位默认 RippoPreferences() 不得清空用户 DataStore 偏好，也不得覆盖存活 holder / FilterViewModel。
            assertTrue("重建首帧默认占位值不得触发 applyState 覆盖 DataStore：${prefsRepo.appliedStates}", prefsRepo.appliedStates.isEmpty())
            assertEquals("重建首帧默认占位值不得覆盖 holder.preferences", initialPrefs, holderBefore.preferences)
            assertEquals("重建首帧默认占位值不得覆盖 FilterViewModel 偏好", initialPrefs.state, filterBefore.state.value.preferences)
            assertFalse("重建首帧默认占位值不得把 container.showRecentlyLiked 翻回默认 true", container.showRecentlyLiked)
            assertTrue("重建首帧默认占位值不得触发旧回调", oldThemeChanges.isEmpty() && oldDensityChanges.isEmpty() && oldTabChanges.isEmpty())
            assertTrue("重建首帧默认占位值不得触发新回调", newThemeChanges.isEmpty() && newDensityChanges.isEmpty() && newTabChanges.isEmpty())

            // (b) 重建后 DataStore/外层更新 preferences：Feed providers 与 filterEvaluator 必须实时观察到新值。
            val updatedAfterRecreate = initialPrefs.copy(
                state = initialPrefs.state.copy(
                    homeTimelineCount = "50",
                    autoRefreshOnLaunch = true,
                    autoRefreshOnGroupSwitch = true,
                    showRecentlyLiked = false,
                ),
            )
            val autoRefreshOnLaunchField = FeedViewModel::class.java
                .getDeclaredField("autoRefreshOnLaunchProvider").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val autoRefreshOnLaunchFn = autoRefreshOnLaunchField.get(feedBefore) as () -> Boolean
            val autoRefreshOnGroupSwitchField = FeedViewModel::class.java
                .getDeclaredField("autoRefreshOnGroupSwitchProvider").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val autoRefreshOnGroupSwitchFn = autoRefreshOnGroupSwitchField.get(feedBefore) as () -> Boolean

            Snapshot.withMutableSnapshot {
                prefsState.value = updatedAfterRecreate
            }
            pumpMainLooper()
            waitUntilTrue("重建后 holder.preferences 应更新为新值") {
                holderBefore.preferences == updatedAfterRecreate
            }
            assertFalse("重建后 showRecentlyLiked=false 应保持在容器", container.showRecentlyLiked)
            assertTrue("重建后 Feed autoRefreshOnLaunchProvider 应读到 holder 新值", autoRefreshOnLaunchFn())
            assertTrue("重建后 Feed autoRefreshOnGroupSwitchProvider 应读到 holder 新值", autoRefreshOnGroupSwitchFn())

            val countsBeforeRefresh = remoteSource.followingCounts.size
            feedBefore.refresh()
            waitUntilTrue("重建后 refresh() 应使用新条数 50 拉取") {
                remoteSource.followingCounts.size > countsBeforeRefresh
            }
            assertEquals("重建后 timelineCountProvider 应读到 50", 50, remoteSource.followingCounts.last())
            val likedPost = RippoPost(
                id = "liked_1",
                author = RippoUser(id = "u_liked", screenName = "赞过测试"),
                text = "正文",
                createdAt = "刚刚",
                titleText = "她赞过的微博",
            )
            waitUntilTrue("showRecentlyLiked=false 后过滤应隐藏赞过微博") {
                val items = feedBefore.state.value.items.filterIsInstance<FeedItem.Post>()
                items.isNotEmpty() && items.none { it.post.id == likedPost.id }
            }
            // 再改为 showRecentlyLiked=true 并刷新，验证实时双向生效。
            prefsState.value = updatedAfterRecreate.copy(
                state = updatedAfterRecreate.state.copy(
                    homeTimelineCount = "30",
                    showRecentlyLiked = true,
                ),
            )
            pumpMainLooper()
            waitUntilTrue("重建后 showRecentlyLiked=true 应同步到容器") {
                container.showRecentlyLiked
            }
            val countsBeforeSecondRefresh = remoteSource.followingCounts.size
            feedBefore.refresh()
            waitUntilTrue("重建后第二次 refresh() 应使用新条数 30 拉取") {
                remoteSource.followingCounts.size > countsBeforeSecondRefresh
            }
            assertEquals(30, remoteSource.followingCounts.last())
            waitUntilTrue("showRecentlyLiked=true 后赞过微博应重新可见") {
                feedBefore.state.value.items.filterIsInstance<FeedItem.Post>().any { it.post.id == likedPost.id }
            }

            // (c) 重建后触发 Filter 偏好与过滤规则持久化：holder.viewModelScope 未取消，
            // applyState / filterConfigStore.replaceAll 真实执行，且回调切到新 Activity。
            oldThemeChanges.clear()
            oldDensityChanges.clear()
            oldTabChanges.clear()
            newThemeChanges.clear()
            newDensityChanges.clear()
            newTabChanges.clear()
            val applyCountBefore = prefsRepo.appliedStates.size
            val targetPrefs = prefsState.value.state.copy(
                themeMode = ThemeMode.LIGHT,
                densityMode = DensityMode.COMPACT,
                visibleTabs = listOf(BottomTab.HOME, BottomTab.PROFILE),
            )
            filterBefore.setPreferences(targetPrefs)
            waitUntilTrue("重建后 Filter.setPreferences 必须经 holder.viewModelScope 调 applyState") {
                prefsRepo.appliedStates.size > applyCountBefore
            }
            assertEquals(targetPrefs, prefsRepo.appliedStates.last())
            assertTrue("旧 Activity 的 onThemeChange 不得再被触发", oldThemeChanges.isEmpty())
            assertTrue("旧 Activity 的 onDensityChange 不得再被触发", oldDensityChanges.isEmpty())
            assertTrue("旧 Activity 的 onVisibleTabsChange 不得再被触发", oldTabChanges.isEmpty())
            assertEquals(listOf(UiThemeMode.LIGHT), newThemeChanges)
            assertEquals(listOf(UiDensityMode.COMPACT), newDensityChanges)
            assertEquals(listOf(listOf(UiBottomTab.HOME, UiBottomTab.PROFILE)), newTabChanges)

            val updatedFilter = FilterConfig(hideAds = true, hideHotSearch = true, mutedSources = listOf("营销号"))
            filterBefore.replaceFilterConfig(updatedFilter)
            waitUntilTrue("重建后 Filter.replaceFilterConfig 必须经 holder.viewModelScope 持久化到 Room") {
                runBlocking { container.filterConfigStore.configFlow.first() == updatedFilter }
            }
        } finally {
            controller.pause().stop().destroy()
            db.close()
        }
    }

    @Test
    fun mainShell_activityRecreate_withColdUnemittedPrefsFlow_preservesSavedPrefsAndResetsWhenEmitted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        val cookieStore = SecureCookieStore(InMemoryVaultStorage(), PlainVaultCipher())
        val coldPrefsFlow = kotlinx.coroutines.flow.MutableSharedFlow<RippoPreferences>(replay = 0)
        val appliedStates = java.util.Collections.synchronizedList(mutableListOf<RippoPreferencesState>())
        val prefsRepo = RecordingPreferencesRepository(
            overrideFlow = coldPrefsFlow,
            externalAppliedStates = appliedStates,
        )
        val container = RippoContainer(context)
        container.injectLazy("database", db)
        container.injectLazy("cookieStore", cookieStore)
        container.injectLazy("preferencesRepository", prefsRepo)
        container.injectLazy("okHttpClient", offlineOkHttpClient())
        container.injectLazy(
            "feedRepository",
            DomainFeedRepository(
                remoteSource = RecordingTimelineRemoteSource(),
                filterEvaluator = object : PostFilterEvaluator {
                    override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean = false
                },
                readPositionStore = object : ReadPositionStore {
                    override suspend fun saveLastReadPostId(groupId: String, postId: String) = Unit
                    override suspend fun getLastReadPostId(groupId: String): String? = null
                    override suspend fun clearLastReadPostId(groupId: String) = Unit
                },
            ),
        )
        val savedPrefs = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.DARK,
                homeTimelineCount = "50",
                showRecentlyLiked = false,
                visibleTabs = listOf(BottomTab.HOME, BottomTab.MESSAGE),
            ),
        )
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                RippoTheme {
                    RippoMainShell(
                        container = container,
                        preferences = savedPrefs,
                        visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.MESSAGE),
                    )
                }
            }
            pumpMainLooper()
            val containerKey = System.identityHashCode(container)
            val holder = controller.get().viewModelStore.get("rippo_main_shell_holder_${containerKey}_0")
                as dev.rippo.app.ui.navigation.MainTabShellHolder
            val filter = controller.get().viewModelStore.get("rippo_main_filter_${containerKey}_0") as FilterViewModel
            assertEquals(savedPrefs, holder.preferences)
            assertEquals(savedPrefs.state, filter.state.value.preferences)

            // 模拟 Activity 重建：冷流尚未发射（repoPreferences == null），首帧传入默认占位 RippoPreferences()。
            controller.recreate()
            controller.get().setContent {
                RippoTheme {
                    RippoMainShell(
                        container = container,
                        preferences = RippoPreferences(),
                        visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.MESSAGE),
                    )
                }
            }
            pumpMainLooper()
            assertTrue("冷流首帧默认占位值不得调用 applyState", appliedStates.isEmpty())
            assertEquals("冷流首帧默认占位值不得覆盖 holder.preferences", savedPrefs, holder.preferences)
            assertEquals("冷流首帧默认占位值不得覆盖 FilterViewModel 偏好", savedPrefs.state, filter.state.value.preferences)
            assertFalse("冷流首帧默认占位值不得翻回 showRecentlyLiked=true", container.showRecentlyLiked)

            // 真正的 resetToDefaults() 由仓库流显式发射默认 RippoPreferences() 时，仍允许正常回落到默认值。
            runBlocking { coldPrefsFlow.emit(RippoPreferences()) }
            pumpMainLooper()
            waitUntilTrue("仓库显式发射默认偏好后应允许更新 holder.preferences") {
                holder.preferences == RippoPreferences()
            }
            assertEquals(RippoPreferencesState(), filter.state.value.preferences)
            assertTrue("真正的 resetToDefaults() 也不应触发回写", appliedStates.isEmpty())
        } finally {
            controller.pause().stop().destroy()
            db.close()
        }
    }

    // ---- helpers ----

    private fun idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun pumpMainLooper() {
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitUntilTrue(message: String, timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            pumpMainLooper()
            if (predicate()) return
            Thread.sleep(20)
        }
        assertTrue(message, predicate())
    }

    private fun RippoContainer.injectLazy(propertyName: String, value: Any) {
        val fields = RippoContainer::class.java.declaredFields
        val field = fields.firstOrNull { it.name == "$propertyName\$delegate" }
            ?: fields.firstOrNull {
                it.name.startsWith(propertyName) && it.name.endsWith("\$delegate")
            }
            ?: error("未找到 RippoContainer.$propertyName 的 lazy 委托字段：${fields.map { it.name }}")
        field.isAccessible = true
        field.set(this, lazyOf(value))
    }

    private fun offlineOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    """{"ok":1,"data":{"login":true,"uid":"100001","st":"test-st","list":[]}}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }
        .build()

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

private class InMemoryVaultStorage : KeyValueStorage {
    private val map = LinkedHashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun clear() { map.clear() }
}

private class PlainVaultCipher : CipherEngine {
    override fun encrypt(plain: ByteArray): ByteArray = plain
    override fun decrypt(cipher: ByteArray): ByteArray = cipher
}

private class RecordingTimelineRemoteSource : TimelineRemoteSource {
    val followingCounts = java.util.Collections.synchronizedList(mutableListOf<Int>())

    private val samplePosts = listOf(
        RippoPost(
            id = "normal_1",
            author = RippoUser(id = "u_normal", screenName = "普通博主"),
            text = "普通微博",
            createdAt = "刚刚",
        ),
        RippoPost(
            id = "liked_1",
            author = RippoUser(id = "u_liked", screenName = "赞过测试"),
            text = "正文",
            createdAt = "刚刚",
            titleText = "她赞过的微博",
        ),
    )

    override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
        followingCounts += count
        return TimelinePage(posts = samplePosts, nextMaxId = null, hasMore = false)
    }

    override suspend fun fetchGroups(): List<FeedGroup> = listOf(
        FeedGroup(DomainFeedRepository.FOLLOWING_GROUP_ID, "全部关注", isSystem = true),
    )

    override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
        TimelinePage(posts = samplePosts, nextMaxId = null, hasMore = false)
}

private class RecordingPreferencesRepository(
    overrideFlow: Flow<RippoPreferences>? = null,
    externalAppliedStates: MutableList<RippoPreferencesState>? = null,
) : RippoPreferencesRepository {
    private val flow = MutableStateFlow(RippoPreferences())
    val appliedStates: MutableList<RippoPreferencesState> =
        externalAppliedStates ?: java.util.Collections.synchronizedList(mutableListOf())
    override val preferencesFlow: Flow<RippoPreferences> = overrideFlow ?: flow

    fun seedSaved(preferences: RippoPreferences) {
        flow.value = preferences
    }

    override suspend fun applyState(state: RippoPreferencesState) {
        appliedStates += state
        flow.value = RippoPreferences(state = state)
    }

    override suspend fun resetToDefaults() { flow.value = RippoPreferences() }
    override suspend fun setThemeMode(mode: ThemeMode) = Unit
    override suspend fun setDensityMode(mode: DensityMode) = Unit
    override suspend fun setFontScale(scale: Float) = Unit
    override suspend fun setLineHeightMultiplier(multiplier: Float) = Unit
    override suspend fun setShowAbsoluteTime(enabled: Boolean) = Unit
    override suspend fun setShowSourceTail(enabled: Boolean) = Unit
    override suspend fun setVisibleTabs(tabs: List<BottomTab>) = Unit
    override suspend fun setStartupTab(tab: BottomTab) = Unit
    override suspend fun setAutoHideTopBar(enabled: Boolean) = Unit
    override suspend fun setBottomBarIconOnly(enabled: Boolean) = Unit
    override suspend fun setDoubleTapHomeRefresh(enabled: Boolean) = Unit
    override suspend fun setUnwatermarkedOriginalSave(enabled: Boolean) = Unit
    override suspend fun setAutoPlayLivePhoto(enabled: Boolean) = Unit
    override suspend fun setDefaultVideoSpeed(speed: Float) = Unit
    override suspend fun setDefaultVideoQuality(quality: String) = Unit
    override suspend fun setLongPressVideoSpeed(speed: Float) = Unit
    override suspend fun setVideoDoubleTapSeekEnabled(enabled: Boolean) = Unit
    override suspend fun setAnimationSpeedScale(scale: Float) = Unit
    override suspend fun setPredictiveBackEnabled(enabled: Boolean) = Unit
    override suspend fun setHistoryRetentionDays(days: Int) = Unit
    override suspend fun setDrawerMenuOrder(order: List<String>) = Unit
    override suspend fun setDrawerMenuHidden(hidden: List<String>) = Unit
    override suspend fun setDrawerMenuConfig(order: List<String>, hidden: Set<String>) = Unit
    override suspend fun setPreventDuplicateImageSave(enabled: Boolean) = Unit
    override suspend fun setClickImageToReturn(enabled: Boolean) = Unit
    override suspend fun setDragImageToReturn(enabled: Boolean) = Unit
    override suspend fun setPredictiveBackDirection(direction: String) = Unit
    override suspend fun setDefaultNightTheme(theme: String) = Unit
    override suspend fun setNightModeFollowSystem(enabled: Boolean) = Unit
    override suspend fun setImageAdaptNightMode(enabled: Boolean) = Unit
    override suspend fun setLikeByLongPress(enabled: Boolean) = Unit
    override suspend fun setShowRecentlyLiked(enabled: Boolean) = Unit
    override suspend fun setAutoRefreshOnLaunch(enabled: Boolean) = Unit
    override suspend fun setAutoRefreshOnGroupSwitch(enabled: Boolean) = Unit
    override suspend fun setHomeTabReselectAction(action: String) = Unit
    override suspend fun setCommentThreadDisplay(enabled: Boolean) = Unit
    override suspend fun setImageLoadQuality(quality: String) = Unit
    override suspend fun setThemeAccentPalette(palette: String) = Unit
    override suspend fun setNormalAccentFollowsTheme(enabled: Boolean) = Unit
    override suspend fun setNormalTitleBarFollowsTheme(enabled: Boolean) = Unit
    override suspend fun setNightBackground(background: String) = Unit
    override suspend fun setAutoNightEnabled(enabled: Boolean) = Unit
    override suspend fun setNightStartMinute(minute: Int) = Unit
    override suspend fun setNightEndMinute(minute: Int) = Unit
    override suspend fun setPostAvatarStyle(style: String) = Unit
    override suspend fun setPostLeftIndent(enabled: Boolean) = Unit
    override suspend fun setPostNameBold(enabled: Boolean) = Unit
    override suspend fun setPostNameFollowsTheme(enabled: Boolean) = Unit
    override suspend fun setShowRemarkWithName(enabled: Boolean) = Unit
    override suspend fun setCardStyleDivider(enabled: Boolean) = Unit
    override suspend fun setVideoPlayDefaultFullscreen(enabled: Boolean) = Unit
    override suspend fun setVideoGestureControlDisabled(enabled: Boolean) = Unit
    override suspend fun setVideoAutoCloseOnEnd(enabled: Boolean) = Unit
    override suspend fun setImageSavePath(path: String) = Unit
    override suspend fun setVideoSavePath(path: String) = Unit
    override suspend fun setUseInAppBrowser(enabled: Boolean) = Unit
    override suspend fun setUseCustomTabs(enabled: Boolean) = Unit
    override suspend fun setForceInAppBrowserNightMode(enabled: Boolean) = Unit
    override suspend fun setOptimizeInAppBrowserShortLinks(enabled: Boolean) = Unit
    override suspend fun setUploadImageQuality(quality: String) = Unit
    override suspend fun setDisplayCommentImages(display: String) = Unit
    override suspend fun setCommentThreadTimeFirst(enabled: Boolean) = Unit
    override suspend fun setHomeBackExitDirectly(enabled: Boolean) = Unit
    override suspend fun setPreloadEnabled(enabled: Boolean) = Unit
    override suspend fun setPreloadThreshold(threshold: Int) = Unit
    override suspend fun setAutoPlayMediaMode(mode: String) = Unit
    override suspend fun setPostCardStyle(enabled: Boolean) = Unit
    override suspend fun setShowPostActionButtons(enabled: Boolean) = Unit
    override suspend fun setShowPostFavoriteButton(enabled: Boolean) = Unit
    override suspend fun setShowPostNameIcons(enabled: Boolean) = Unit
    override suspend fun setNavBarMode(mode: String) = Unit
    override suspend fun setHideNavBarOnScroll(enabled: Boolean) = Unit
    override suspend fun setKeepTitleOnScroll(enabled: Boolean) = Unit
    override suspend fun setHomeFabMode(mode: String) = Unit
    override suspend fun setHideHotBlock(enabled: Boolean) = Unit
    override suspend fun setHideHotSearchBlock(enabled: Boolean) = Unit
    override suspend fun setBottomTabShowDiscover(enabled: Boolean) = Unit
    override suspend fun setBottomTabShowProfile(enabled: Boolean) = Unit
    override suspend fun setDrawerFromLeft(enabled: Boolean) = Unit
    override suspend fun setDrawerCoverStyle(style: String) = Unit
    override suspend fun setFabLeft(enabled: Boolean) = Unit
    override suspend fun setHideFrequentVisits(enabled: Boolean) = Unit
    override suspend fun setHomeTimelineCount(count: String) = Unit
    override suspend fun setImproveLargeImageQuality(enabled: Boolean) = Unit
    override suspend fun setHapticFeedbackEnabled(enabled: Boolean) = Unit
    override suspend fun setLikeFailureToastEnabled(enabled: Boolean) = Unit
    override suspend fun setDetailTabSwipeEnabled(enabled: Boolean) = Unit
    override suspend fun setQuickRepostEnabled(enabled: Boolean) = Unit
    override suspend fun setDirectMessageEnterToSend(enabled: Boolean) = Unit
    override suspend fun setBlockSubscriptionMessages(enabled: Boolean) = Unit
    override suspend fun setBadgeReminderTypes(types: String) = Unit
    override suspend fun setRecordHotSearchHistory(enabled: Boolean) = Unit
    override suspend fun setPreviewHotComments(enabled: Boolean) = Unit
    override suspend fun setPinnedGroupIds(ids: List<String>) = Unit
    override suspend fun setHotSearchHistory(history: List<String>) = Unit
    override suspend fun setIpLocationPosition(position: dev.rippo.app.domain.model.IpLocationPosition) = Unit
    override suspend fun setDetailCommentFocusOnEnter(enabled: Boolean) = Unit
    override suspend fun setDisableVideoAutoRotate(enabled: Boolean) = Unit
    override suspend fun setHideMediaTopBarByDefault(enabled: Boolean) = Unit
    override suspend fun setDualCapsuleTopBar(enabled: Boolean) = Unit
    override suspend fun setImmersiveStatusBar(enabled: Boolean) = Unit
    override suspend fun setNavBarFollowThemeColor(enabled: Boolean) = Unit
    override suspend fun setFastScrollEnabled(enabled: Boolean) = Unit
    override suspend fun setPipCloseButtonOnLeft(enabled: Boolean) = Unit
    override suspend fun setHideShareFriendList(enabled: Boolean) = Unit
}
