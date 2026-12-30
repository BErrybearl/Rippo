package dev.rippo.app.core.designsystem

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeDensity(override val density: Float) : Density {
    override val fontScale: Float = 1f
}

class RippoScrollCollapseStateTest {

    private fun state(expanded: Dp = 46.dp, collapsed: Dp = 0.dp): RippoScrollCollapseState =
        RippoScrollCollapseState(expandedHeight = expanded, collapsedHeight = collapsed, density = FakeDensity(2f))

    @Test
    fun preScrollCollapsesUpwardAndClampsAtCollapsedHeight() {
        val state = state()
        assertEquals(92f, state.maxCollapsePx, 0f)
        assertTrue(state.isExpanded)

        val consumed = state.consumePreScrollDelta(-50f)
        assertEquals(-50f, consumed, 0f)
        assertEquals(50f, state.collapseOffsetPx, 0f)
        assertEquals(42f, state.currentHeightPx, 0f)

        val overflow = state.consumePreScrollDelta(-1000f)
        assertEquals(-42f, overflow, 0f)
        assertEquals(92f, state.collapseOffsetPx, 0f)
        assertEquals(0f, state.currentHeightPx, 0f)
        assertTrue(state.isCollapsed)
        assertEquals(1f, state.progress, 0f)
    }

    @Test
    fun preScrollIgnoresDownwardAndPostScrollExpands() {
        val state = state()
        state.collapseFully()
        assertEquals(0f, state.consumePreScrollDelta(30f), 0f)
        assertTrue(state.isCollapsed)

        val expanded = state.consumePostScrollDelta(40f)
        assertEquals(40f, expanded, 0f)
        assertEquals(52f, state.collapseOffsetPx, 0f)
        assertEquals(0f, state.consumePostScrollDelta(-10f), 0f)

        state.reset()
        assertTrue(state.isExpanded)
        assertEquals(92f, state.currentHeightPx, 0f)
    }

    @Test
    fun collapsedHeightFloorIsRespected() {
        val state = state(collapsed = 10.dp)
        state.collapseFully()
        assertEquals(72f, state.maxCollapsePx, 0f)
        assertEquals(20f, state.currentHeightPx, 0f)
        assertTrue(state.isCollapsed)
    }

    @Test
    fun nestedScrollConnectionPreScrollHandlesBothDirections() {
        val state = state()
        val consumed = state.nestedScrollConnection.onPreScroll(
            available = androidx.compose.ui.geometry.Offset(0f, -30f),
            source = androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag,
        )
        assertEquals(-30f, consumed.y, 0f)
        assertEquals(30f, state.collapseOffsetPx, 0f)

        // W5B-2 反向死区：向上显示方向 12dp = 24px（density 2）先吸收、不产生位移。
        val withinDeadZone = state.nestedScrollConnection.onPreScroll(
            available = androidx.compose.ui.geometry.Offset(0f, 20f),
            source = androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput,
        )
        assertEquals(0f, withinDeadZone.y, 0f)
        assertEquals(30f, state.collapseOffsetPx, 0f)

        // 累计 40px 越过 24px 死区 → 放行超出部分 16px；enterAlways 在 onPreScroll 即展开。
        val expanded = state.nestedScrollConnection.onPreScroll(
            available = androidx.compose.ui.geometry.Offset(0f, 20f),
            source = androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput,
        )
        assertEquals(16f, expanded.y, 0f)
        assertEquals(14f, state.collapseOffsetPx, 0f)
    }

    @Test
    fun midScrollDownwardPreScrollReboundsImmediately() {
        val state = state()
        // 中段上滑：顶栏先收起一部分。
        state.nestedScrollConnection.onPreScroll(
            available = androidx.compose.ui.geometry.Offset(0f, -60f),
            source = androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag,
        )
        assertEquals(60f, state.collapseOffsetPx, 0f)
        assertTrue(!state.isCollapsed && !state.isExpanded)

        // 不滚到顶、仅中段轻轻一下滑：先被 24px 反向死区吸收，不产生位移。
        val blocked = state.nestedScrollConnection.onPreScroll(
            available = androidx.compose.ui.geometry.Offset(0f, 20f),
            source = androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag,
        )
        assertEquals(0f, blocked.y, 0f)
        assertEquals(60f, state.collapseOffsetPx, 0f)

        // 再滑 10px（累计 30px 越过 24px 死区）→ 立刻回弹展开 6px。
        val rebound = state.nestedScrollConnection.onPreScroll(
            available = androidx.compose.ui.geometry.Offset(0f, 10f),
            source = androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag,
        )
        assertEquals(6f, rebound.y, 0f)
        assertEquals(54f, state.collapseOffsetPx, 0f)

        // 全收起时同样在 preScroll 阶段回弹（旧行为只走 onPostScroll，这里锁死新行为）。
        state.collapseFully()
        val fromCollapsed = state.nestedScrollConnection.onPreScroll(
            available = androidx.compose.ui.geometry.Offset(0f, 30f),
            source = androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput,
        )
        assertEquals(30f, fromCollapsed.y, 0f)
        assertEquals(62f, state.collapseOffsetPx, 0f)
        assertTrue(!state.isCollapsed)
    }
}
