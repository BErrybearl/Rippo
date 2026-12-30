package dev.rippo.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 6A 抽屉 ↔ HorizontalPager 过滑联动的纯决策单测：
 * 左/右抽屉方向、边界页过滑阈值、斜向竖滑防误触、中间页屏蔽、已开反滑关闭与累计模型。
 */
class DrawerPagerInteropTest {

    private val left = true
    private val right = false

    @Test
    fun constantsAndDirections_matchTheAgreedContract() {
        assertEquals(36f, DRAWER_PAGER_OPEN_THRESHOLD_DP, 0f)
        assertEquals(1.2f, DRAWER_PAGER_HORIZONTAL_DOMINANCE, 0f)
        assertEquals(0.5f, DRAWER_PAGER_PULL_DAMPING, 0f)
        assertEquals(1f, drawerOpenDirection(left), 0f)
        assertEquals(-1f, drawerOpenDirection(right), 0f)
        assertEquals(-1f, drawerCloseDirection(left), 0f)
        assertEquals(1f, drawerCloseDirection(right), 0f)
    }

    @Test
    fun leftDrawer_pageZero_rightSwipeOpens() {
        assertEquals(
            DrawerPagerOverscrollAction.OpenDrawer,
            drawerPagerOverscrollAction(
                drawerFromLeft = left,
                pageIndex = 0,
                pageCount = 4,
                drawerOpen = false,
                availableXDp = 37f,
                availableYDp = 0f,
            ),
        )
    }

    @Test
    fun rightHandMode_lastPage_leftSwipeOpens() {
        assertEquals(
            DrawerPagerOverscrollAction.OpenDrawer,
            drawerPagerOverscrollAction(
                drawerFromLeft = right,
                pageIndex = 3,
                pageCount = 4,
                drawerOpen = false,
                availableXDp = -37f,
                availableYDp = 0f,
            ),
        )
    }

    @Test
    fun drawerOpen_oppositeSwipeCloses() {
        assertEquals(
            DrawerPagerOverscrollAction.CloseDrawer,
            drawerPagerOverscrollAction(left, 0, 4, drawerOpen = true, availableXDp = -40f, availableYDp = 0f),
        )
        assertEquals(
            DrawerPagerOverscrollAction.CloseDrawer,
            drawerPagerOverscrollAction(right, 3, 4, drawerOpen = true, availableXDp = 40f, availableYDp = 0f),
        )
        // 同向（继续朝打开方向）不算关闭
        assertEquals(
            DrawerPagerOverscrollAction.None,
            drawerPagerOverscrollAction(left, 0, 4, drawerOpen = true, availableXDp = 40f, availableYDp = 0f),
        )
        // 抽屉已开时不看边界页：非边界页的反向滑动也能关闭
        assertEquals(
            DrawerPagerOverscrollAction.CloseDrawer,
            drawerPagerOverscrollAction(left, 2, 4, drawerOpen = true, availableXDp = -40f, availableYDp = 0f),
        )
        assertEquals(
            DrawerPagerOverscrollAction.CloseDrawer,
            drawerPagerOverscrollAction(right, 1, 4, drawerOpen = true, availableXDp = 40f, availableYDp = 0f),
        )
    }

    @Test
    fun middlePage_swipeOnlyTurnsPageNeverOpensDrawer() {
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(left, 1, 4, false, 100f, 0f))
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(left, 3, 4, false, 100f, 0f))
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(right, 1, 4, false, -100f, 0f))
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(right, 0, 4, false, -100f, 0f))
    }

    @Test
    fun edgePages_matchDrawerSide() {
        assertTrue(isDrawerEdgePage(left, 0, 4))
        assertFalse(isDrawerEdgePage(left, 1, 4))
        assertFalse(isDrawerEdgePage(left, 3, 4))
        assertTrue(isDrawerEdgePage(right, 3, 4))
        assertFalse(isDrawerEdgePage(right, 0, 4))
        assertFalse(isDrawerEdgePage(left, 0, 0))
    }

    @Test
    fun singlePage_isEdgePageForBothDirections() {
        assertTrue(isDrawerEdgePage(left, 0, 1))
        assertTrue(isDrawerEdgePage(right, 0, 1))
        assertEquals(DrawerPagerOverscrollAction.OpenDrawer, drawerPagerOverscrollAction(left, 0, 1, false, 37f, 0f))
        assertEquals(DrawerPagerOverscrollAction.OpenDrawer, drawerPagerOverscrollAction(right, 0, 1, false, -37f, 0f))
    }

    @Test
    fun diagonalVerticalSwipeIsRejected() {
        // |dx| <= |dy| * 1.2 → 不算水平过滑
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(left, 0, 4, false, 40f, 40f))
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(left, 0, 4, false, 40f, 34f))
        // 刚好过 1.2 倍才放行
        assertEquals(DrawerPagerOverscrollAction.OpenDrawer, drawerPagerOverscrollAction(left, 0, 4, false, 40f, 33f))
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(right, 3, 4, false, -40f, 40f))
    }

    @Test
    fun horizontalThreshold_isStrictlyGreaterThan36Dp() {
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(left, 0, 4, false, 36f, 0f))
        assertEquals(DrawerPagerOverscrollAction.OpenDrawer, drawerPagerOverscrollAction(left, 0, 4, false, 36.1f, 0f))
        assertEquals(DrawerPagerOverscrollAction.None, drawerPagerOverscrollAction(right, 3, 4, false, -36f, 0f))
        assertEquals(DrawerPagerOverscrollAction.OpenDrawer, drawerPagerOverscrollAction(right, 3, 4, false, -36.1f, 0f))
    }

    @Test
    fun trackerAccumulatesAcrossEventsAndResetsAfterTrigger() {
        val tracker = DrawerPagerOverscrollTracker(drawerFromLeft = left, pageCount = 4)
        assertEquals(DrawerPagerOverscrollAction.None, tracker.onPostScroll(0, false, 20f, 1f))
        assertEquals(DrawerPagerOverscrollAction.None, tracker.onPostScroll(0, false, 16f, 1f)) // 36 exactly
        assertEquals(DrawerPagerOverscrollAction.OpenDrawer, tracker.onPostScroll(0, false, 0.5f, 0f))
        // 触发后清零：再来一个小位移不会立刻再触发，重新从 0 累计
        assertEquals(0f, tracker.accumulatedDxDp, 0f)
        assertEquals(DrawerPagerOverscrollAction.None, tracker.onPostScroll(0, false, 10f, 0f))
        assertEquals(10f, tracker.accumulatedDxDp, 0f)
    }

    @Test
    fun accumulatorResetsOnDirectionFlipAndOnReset() {
        val tracker = DrawerPagerOverscrollTracker(drawerFromLeft = left, pageCount = 4)
        assertEquals(DrawerPagerOverscrollAction.None, tracker.onPostScroll(0, false, 30f, 0f))
        assertEquals(30f, tracker.accumulatedDxDp, 0f)
        // 反向滑动（非打开方向）→ 清零
        assertEquals(DrawerPagerOverscrollAction.None, tracker.onPostScroll(0, false, -5f, 0f))
        assertEquals(0f, tracker.accumulatedDxDp, 0f)
        tracker.onPostScroll(0, false, 30f, 0f)
        tracker.reset()
        assertEquals(0f, tracker.accumulatedDxDp, 0f)
    }

    @Test
    fun dampedPullProgressRisesWithAccumulation() {
        val tracker = DrawerPagerOverscrollTracker(drawerFromLeft = left, pageCount = 4)
        assertEquals(0f, tracker.pullProgress, 0f)
        tracker.onPostScroll(0, false, 18f, 0f)
        assertEquals(0.25f, tracker.pullProgress, 0.0001f)
        assertEquals(1f, drawerPagerPullProgress(72f), 0f)
        assertEquals(1f, drawerPagerPullProgress(999f), 0f)
        assertEquals(0f, drawerPagerPullProgress(0f), 0f)
    }

    @Test
    fun edgeGestureEnabledHelper_coversRightHandBoundary() {
        assertTrue(drawerPagerEdgeGesturesEnabled(left, 0, 4, drawerOpen = false))
        assertFalse(drawerPagerEdgeGesturesEnabled(left, 1, 4, drawerOpen = false))
        assertTrue(drawerPagerEdgeGesturesEnabled(right, 3, 4, drawerOpen = false))
        assertFalse(drawerPagerEdgeGesturesEnabled(right, 0, 4, drawerOpen = false))
        assertTrue(drawerPagerEdgeGesturesEnabled(left, 1, 4, drawerOpen = true))
    }
}
