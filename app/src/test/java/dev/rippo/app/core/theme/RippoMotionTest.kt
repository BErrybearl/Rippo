package dev.rippo.app.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 6A 纯规则单测：浅/深色路由遮罩分级、Push/Pop 严格 Z 轴层级、
 * 稳态 contentKey 与 isPredictiveCommit 零二次动画。
 */
class RippoMotionTest {

    @Test
    fun routeScrimAlpha_lightAndDarkAreGradedFrom0p10To0p26() {
        assertEquals(0.10f, ROUTE_SCRIM_ALPHA_LIGHT, 0f)
        assertEquals(0.26f, ROUTE_SCRIM_ALPHA_DARK, 0f)
        assertEquals(0.10f, routeScrimAlpha(isDark = false), 0f)
        assertEquals(0.26f, routeScrimAlpha(isDark = true), 0f)
        assertTrue(routeScrimAlpha(isDark = false) < routeScrimAlpha(isDark = true))
        // 深色与 AMOLED 都以 isDark=true 进入同一分支（0.26f）。
        assertEquals(ROUTE_SCRIM_ALPHA_DARK, routeScrimAlpha(true), 0f)
    }

    @Test
    fun routeContentZIndex_pushPutsNewPageAboveOldPage() {
        val z = rippoRouteContentZIndex(push = true, initialDepth = 1, targetDepth = 2)
        assertEquals(2f, z, 0f)
        assertTrue(z > 1f) // 新页 depth 高于旧页
        assertEquals(5f, rippoRouteContentZIndex(push = true, initialDepth = 4, targetDepth = 5), 0f)
    }

    @Test
    fun routeContentZIndex_popKeepsExitingTopPageAboveUnderlay() {
        val z = rippoRouteContentZIndex(push = false, initialDepth = 2, targetDepth = 1)
        // 入场 target 取 targetDepth=1；退场顶页在自己入场时已记住 z=2 →
        // 退场页仍在上（不能对 Pop 取 initialState.depth，否则两者相等、target 后放置反而盖住）。
        assertEquals(1f, z, 0f)
        assertTrue(z < 2f) // Pop 的目标 zIndex 严格小于退场页 initialDepth（退场页保留入场 z）
        assertEquals(6f, rippoRouteContentZIndex(push = false, initialDepth = 7, targetDepth = 6), 0f)
    }

    @Test
    fun routeContentZIndex_alwaysUsesEnteringTargetDepth() {
        for (depth in 1..8) {
            assertEquals((depth + 1).toFloat(), rippoRouteContentZIndex(true, depth, depth + 1), 0f)
            assertEquals(depth.toFloat(), rippoRouteContentZIndex(false, depth + 1, depth), 0f)
            assertTrue(rippoRouteContentZIndex(true, depth, depth + 1) > depth.toFloat())
            // Pop：入场 target 的 z 低于退场页 initialDepth（退场页保留其入场 z）→ 退场页仍在上。
            assertTrue(rippoRouteContentZIndex(false, depth + 1, depth) < (depth + 1).toFloat())
        }
    }

    @Test
    fun routeContentZIndex_popTargetZIndexStaysBelowExitingTopPageRetainedZ() {
        val initialDepth = 4
        val targetDepth = 3
        val popZ = rippoRouteContentZIndex(push = false, initialDepth = initialDepth, targetDepth = targetDepth)
        assertEquals(3f, popZ, 0f)
        assertTrue(popZ < initialDepth.toFloat()) // 退场页保留其入场 z=initialDepth → 仍在上
    }

    @Test
    fun navContentKey_isDepthRouteSimpleNameAndGeneration() {
        assertEquals("4:SettingsHome:9", rippoNavContentKey(4, "SettingsHome", 9))
        // 仅 preferences 变动不会改变这三个字段 → 同一 key，不重建内容、不触发多余过渡。
        assertEquals(
            rippoNavContentKey(4, "SettingsHome", 9),
            rippoNavContentKey(4, "SettingsHome", 9),
        )
        assertNotEquals(
            rippoNavContentKey(4, "SettingsHome", 9),
            rippoNavContentKey(4, "SettingsHome", 10),
        )
        assertNotEquals(
            rippoNavContentKey(4, "SettingsHome", 9),
            rippoNavContentKey(4, "BasicSettings", 9),
        )
        assertNotEquals(
            rippoNavContentKey(4, "SettingsHome", 9),
            rippoNavContentKey(3, "SettingsHome", 9),
        )
    }

    @Test
    fun predictiveCommit_skipsSecondAnimation() {
        assertFalse(rippoRouteTransitionAnimated(motionEnabled = true, isPredictiveCommit = true))
        assertTrue(rippoRouteTransitionAnimated(motionEnabled = true, isPredictiveCommit = false))
        assertFalse(rippoRouteTransitionAnimated(motionEnabled = false, isPredictiveCommit = false))
        assertFalse(rippoRouteTransitionAnimated(motionEnabled = false, isPredictiveCommit = true))
    }

    @Test
    fun dragDismissSkipExitMotion_skipsSecondAnimation() {
        assertFalse(
            rippoRouteTransitionAnimated(
                motionEnabled = true,
                isPredictiveCommit = false,
                skipExitMotion = true,
            ),
        )
        assertTrue(
            rippoRouteTransitionAnimated(
                motionEnabled = true,
                isPredictiveCommit = false,
                skipExitMotion = false,
            ),
        )
    }

    @Test
    fun predictiveBackTransform_bindsOnlyToInitiatingEntryId() {
        assertTrue(shouldApplyPredictiveBackTransform(frameEntryId = 7, activeEntryId = 7))
        // pop 后返回页 entryId 不同，绝不吃退场页的 translationX。
        assertFalse(shouldApplyPredictiveBackTransform(frameEntryId = 1, activeEntryId = 7))
        // 空闲态（-1）不对任何页面应用位移。
        assertFalse(shouldApplyPredictiveBackTransform(frameEntryId = 7, activeEntryId = -1))
    }

    @Test
    fun predictiveBackFinally_onlyResetsWhenUncommitted() {
        // 已提交必须等退场页 onDispose 后复位，否则会在屏幕闪回一帧。
        assertFalse(shouldResetPredictiveBackInFinally(committed = true))
        assertTrue(shouldResetPredictiveBackInFinally(committed = false))
    }

    @Test
    fun existingMotionApiStaysCompatible() {
        assertEquals(0, motionDuration(DurationSlide, speedScale = 0f))
        assertEquals(DurationSlide, motionDuration(DurationSlide, 1f, 1f))
        assertTrue(isMotionEnabled(1f))
        assertEquals(0f, motionScaleOrZero(0f), 0f)
    }
}
