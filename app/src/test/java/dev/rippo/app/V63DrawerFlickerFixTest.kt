package dev.rippo.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.ui.navigation.DRAWER_MENU_PERSIST_DEBOUNCE_MS
import dev.rippo.app.ui.navigation.DrawerMenuCustomizeScreen
import dev.rippo.app.ui.navigation.DrawerMenuCustomizeState
import dev.rippo.app.ui.navigation.DrawerMenuEntry
import dev.rippo.app.ui.navigation.MainDrawerContent
import dev.rippo.app.ui.navigation.MainDrawerUiState
import dev.rippo.app.ui.navigation.moveDrawerMenuEntryById
import dev.rippo.app.ui.navigation.normalizeDrawerMenuOrder
import dev.rippo.app.ui.navigation.rememberDrawerPagerInterop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.3 Item #1 回归测试：侧边栏调整排序/显隐闪动与回弹修复。
 * 覆盖：
 * - 乐观本地状态 + 单调 revision：连续上移/下移/显隐/重置单帧生效，延迟旧值回显零回弹；
 * - 实时预览与排序列表同步，锁定项始终不可隐藏；
 * - 稳定 key（DrawerMenuCustomizeScreen + MainDrawerContent）防 Switch 错位闪烁；
 * - DrawerPagerInterop 过渡进行中忽略重复/反向过滑，避免动画重启抖动。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V63DrawerFlickerFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun editState_ignoresStaleExternalEchoesUntilMatchingValueArrives() {
        val initial = normalizeDrawerMenuOrder(emptyList())
        val state = DrawerMenuCustomizeState(initialOrder = emptyList(), initialHidden = emptyList())

        // 尚未本地编辑时，异步加载的新初始值可以正常同步。
        val loadedOrder = moveDrawerMenuEntryById(initial, DrawerMenuEntry.SETTINGS.id, -1)
        state.syncFromExternal(loadedOrder, listOf(DrawerMenuEntry.FAVORITES.id))
        assertEquals(loadedOrder, state.workingOrder)
        assertEquals(setOf(DrawerMenuEntry.FAVORITES.id), state.hiddenIds)
        assertFalse(state.isOrderDirty)
        assertFalse(state.isHiddenDirty)

        // 本地连续两次上移 + 切换显隐。
        state.moveById(DrawerMenuEntry.MY_PROFILE.id, 1)
        state.moveById(DrawerMenuEntry.MY_PROFILE.id, 1)
        state.setVisible(DrawerMenuEntry.BROWSE_HISTORY.id, false)
        val expectedOrder = state.workingOrder
        val expectedHidden = state.hiddenIds
        assertEquals(2, expectedOrder.indexOf(DrawerMenuEntry.MY_PROFILE.id))
        assertTrue(state.isOrderDirty)
        assertTrue(state.isHiddenDirty)
        assertEquals(2L, state.orderRevision)
        assertEquals(1L, state.hiddenRevision)

        // 模拟 DataStore 延迟回显更早的旧值与空列表 → 不得回弹。
        state.syncFromExternal(emptyList(), emptyList())
        assertEquals(expectedOrder, state.workingOrder)
        assertEquals(expectedHidden, state.hiddenIds)
        assertTrue(state.isOrderDirty)
        assertTrue(state.isHiddenDirty)

        state.syncFromExternal(loadedOrder, listOf(DrawerMenuEntry.FAVORITES.id))
        assertEquals(expectedOrder, state.workingOrder)
        assertEquals(expectedHidden, state.hiddenIds)

        // 匹配当前本地状态的回显到达 → 清除脏标记。
        state.syncFromExternal(expectedOrder, expectedHidden.toList())
        assertFalse(state.isOrderDirty)
        assertFalse(state.isHiddenDirty)
    }

    @Test
    fun editState_moveByIdAndLockedEntryProtectionRemainMonotonic() {
        val state = DrawerMenuCustomizeState(initialOrder = emptyList(), initialHidden = emptyList())

        // 对同一 id 连续下移 3 次（不依赖外部快照 index）。
        repeat(3) { state.moveById(DrawerMenuEntry.MY_PROFILE.id, 1) }
        assertEquals(3, state.workingOrder.indexOf(DrawerMenuEntry.MY_PROFILE.id))

        // 锁定项不能被隐藏。
        state.setVisible(DrawerMenuEntry.SETTINGS.id, false)
        assertFalse(DrawerMenuEntry.SETTINGS.id in state.hiddenIds)
        assertTrue(state.canonicalHiddenList().isEmpty())

        // 越界移动不递增 revision。
        val revBefore = state.orderRevision
        state.moveById(DrawerMenuEntry.FAVORITES.id, -1)
        assertEquals(revBefore, state.orderRevision)

        // 恢复默认后隐藏集合清空、顺序回默认且仅递增一次。
        state.setVisible(DrawerMenuEntry.FAVORITES.id, false)
        state.resetToDefault()
        assertEquals(normalizeDrawerMenuOrder(emptyList()), state.workingOrder)
        assertTrue(state.hiddenIds.isEmpty())
        assertEquals(DrawerMenuEntry.MY_PROFILE.id, state.workingOrder.first())
    }

    @Test
    fun customizeScreen_rapidEditsSurviveStaleAsyncEchoAndDebounceCallbacks() {
        val initialOrder = normalizeDrawerMenuOrder(emptyList())
        var externalOrder by mutableStateOf(initialOrder)
        var externalHidden by mutableStateOf(emptyList<String>())
        val emittedOrders = mutableListOf<List<String>>()
        val emittedHiddens = mutableListOf<List<String>>()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                DrawerMenuCustomizeScreen(
                    order = externalOrder,
                    hidden = externalHidden,
                    onOrderChange = { emittedOrders.add(it) },
                    onHiddenIdsChange = { emittedHiddens.add(it) },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        // 连续两次下移 "my_profile" 并隐藏 "favorites"。
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_down_my_profile"))
        composeRule.onNodeWithTag("drawer_customize_down_my_profile").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_customize_down_my_profile").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_toggle_favorites"))
        composeRule.onNodeWithTag("drawer_customize_toggle_favorites").assertIsOn()
        composeRule.onNodeWithTag("drawer_customize_toggle_favorites").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("drawer_customize_toggle_favorites").assertIsOff()

        // 在防抖窗口内注入过期的异步偏好回显（新 List 实例但内容为旧值）。
        externalOrder = initialOrder.toList()
        externalHidden = listOf()
        composeRule.mainClock.advanceTimeByFrame()

        // 开关与预览芯片不得闪回。
        composeRule.onNodeWithTag("drawer_customize_toggle_favorites").assertIsOff()
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_live_preview"))
        composeRule.onNodeWithTag("drawer_customize_preview_chip_favorites", useUnmergedTree = true)
            .assertDoesNotExist()
        val followingBounds = composeRule
            .onNodeWithTag("drawer_customize_preview_chip_following", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val profileBounds = composeRule
            .onNodeWithTag("drawer_customize_preview_chip_my_profile", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected 'following' ($followingBounds) before 'my_profile' ($profileBounds) after 2 down taps",
            followingBounds.top < profileBounds.top - 1f ||
                (kotlin.math.abs(followingBounds.top - profileBounds.top) <= 1f &&
                    followingBounds.left < profileBounds.left),
        )

        // 推进超过防抖时长后，两次下移合并为 1 次回调，且为最终顺序。
        composeRule.mainClock.advanceTimeBy(DRAWER_MENU_PERSIST_DEBOUNCE_MS + 40L)
        assertEquals(1, emittedOrders.size)
        assertEquals(2, emittedOrders.last().indexOf(DrawerMenuEntry.MY_PROFILE.id))
        assertEquals(1, emittedHiddens.size)
        assertEquals(listOf(DrawerMenuEntry.FAVORITES.id), emittedHiddens.last())

        // 再次注入过期旧值仍不回弹。
        externalOrder = moveDrawerMenuEntryById(initialOrder, DrawerMenuEntry.MY_PROFILE.id, 1)
        externalHidden = emptyList()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("drawer_customize_preview_chip_favorites", useUnmergedTree = true)
            .assertDoesNotExist()
        val profileBoundsAfterEcho = composeRule
            .onNodeWithTag("drawer_customize_preview_chip_my_profile", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val followingBoundsAfterEcho = composeRule
            .onNodeWithTag("drawer_customize_preview_chip_following", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected 'following' ($followingBoundsAfterEcho) before 'my_profile' ($profileBoundsAfterEcho) after stale echo",
            followingBoundsAfterEcho.top < profileBoundsAfterEcho.top - 1f ||
                (kotlin.math.abs(followingBoundsAfterEcho.top - profileBoundsAfterEcho.top) <= 1f &&
                    followingBoundsAfterEcho.left < profileBoundsAfterEcho.left),
        )
    }

    @Test
    fun customizeScreen_reorderingHiddenItemPreservesSwitchIdentity() {
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                DrawerMenuCustomizeScreen(
                    hidden = listOf(DrawerMenuEntry.FAVORITES.id),
                )
            }
        }

        // 初始：my_profile ON，favorites OFF。
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_toggle_favorites"))
        composeRule.onNodeWithTag("drawer_customize_toggle_my_profile").assertIsOn()
        composeRule.onNodeWithTag("drawer_customize_toggle_favorites").assertIsOff()

        // 交换位置后：my_profile 仍 ON，favorites 仍 OFF。
        composeRule.onNodeWithTag("drawer_customize_up_favorites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_customize_toggle_my_profile").assertIsOn()
        composeRule.onNodeWithTag("drawer_customize_toggle_favorites").assertIsOff()
    }

    @Test
    fun mainDrawerContent_reorderingMenuKeepsStableRowsAndNightModeSwitchState() {
        var order by mutableStateOf(normalizeDrawerMenuOrder(emptyList()))
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.DARK) {
                MainDrawerContent(
                    state = MainDrawerUiState(
                        displayName = "测试用户",
                        menuOrder = order,
                        isNightMode = true,
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("drawer_night_mode_switch").performScrollTo().assertIsOn()

        // 将夜间模式移动到顶部。
        order = listOf(DrawerMenuEntry.NIGHT_MODE.id) +
            order.filterNot { it == DrawerMenuEntry.NIGHT_MODE.id }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drawer_night_mode_switch").performScrollTo().assertIsOn()
        val nightTop = composeRule.onNodeWithTag("drawer_menu_night_mode")
            .fetchSemanticsNode().boundsInRoot.top
        val profileTop = composeRule.onNodeWithTag("drawer_menu_my_profile")
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue("Expected night_mode ($nightTop) above my_profile ($profileTop)", nightTop < profileTop)
    }

    @Test
    fun drawerPagerInterop_ignoresCompetingOverscrollWhileTransitionInFlight() {
        var connection: NestedScrollConnection? = null
        var drawerStateRef: DrawerState? = null
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
            drawerStateRef = drawerState
            connection = rememberDrawerPagerInterop(
                drawerState = drawerState,
                pagerState = pagerState,
                drawerFromLeft = true,
                pageCount = 4,
                enabled = true,
            )
            androidx.compose.material3.ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = { androidx.compose.material3.ModalDrawerSheet {} },
            ) {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.fillMaxSize()
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        val conn = requireNotNull(connection)
        val drawerState = requireNotNull(drawerStateRef)

        // 首次触发打开抽屉 → 应消费位移。
        val firstOpen = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(300f, 0f),
            source = NestedScrollSource.UserInput,
        )
        assertTrue(firstOpen.x > 0f)

        // 动画未结束前，反向或重复过滑均不得抢占/重启动画。
        val competingClose = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(-300f, 0f),
            source = NestedScrollSource.UserInput,
        )
        assertEquals(Offset.Zero, competingClose)

        val duplicateOpen = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(300f, 0f),
            source = NestedScrollSource.UserInput,
        )
        assertEquals(Offset.Zero, duplicateOpen)

        // 放行动画结束后，抽屉稳定在 Open。
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(DrawerValue.Open, drawerState.currentValue)
        assertEquals(DrawerValue.Open, drawerState.targetValue)
    }
}
