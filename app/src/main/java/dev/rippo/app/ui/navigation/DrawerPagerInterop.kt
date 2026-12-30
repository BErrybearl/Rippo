package dev.rippo.app.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import dev.rippo.app.core.theme.EaseSlide
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Wave 6A：MainTabs 的「抽屉 ↔ HorizontalPager」双向过滑手势联动。
 *
 * 现状（RippoNavGraph.kt 的 MainTabs 段）：外层 `ModalNavigationDrawer` 的 `gesturesEnabled`
 * 只在 `drawerState.isOpen || pagerState.currentPage == 0` 时放行，而内层 `HorizontalPager`
 * 在第 0 页会先吞掉向右滑的手势（只剩被系统返回手势占住的极左 16dp 边缘），导致右滑拉不出
 * 抽屉。本文件不直接改 `RippoNavGraph.kt`，只提供阶段 2 可直接接线的一套 helper：
 *
 * 1. 纯决策（JVM 可单测）：[DrawerPagerOverscrollTracker] 累计 `NestedScrollConnection`
 *    交来的「未被 pager 消费的过滑余量」，按 [DRAWER_PAGER_OPEN_THRESHOLD_DP]（> 36dp）与
 *    [DRAWER_PAGER_HORIZONTAL_DOMINANCE]（|dx| > |dy| * 1.2）给出
 *    [DrawerPagerOverscrollAction.OpenDrawer] / [DrawerPagerOverscrollAction.CloseDrawer] / None。
 * 2. `NestedScrollConnection`：[rememberDrawerPagerInterop] 把上述决策接成
 *    `NestedScrollConnection`（`onPostScroll` 读 `available`，触发后 `onPreFling` 清零累计）。
 * 3. 专用修饰符：[Modifier.drawerPagerInterop] 一行挂到 `HorizontalPager` 上。
 *
 * ## 阶段 2 接线（RippoNavGraph.kt，本波不改）
 *
 * 在 `MainTabs` 的 `pagerState` / `drawerState` 处（`RippoNavGraph.kt` 约 L2436 / L2387）：
 *
 * ```kotlin
 * val drawerPagerConnection = rememberDrawerPagerInterop(
 *     drawerState = drawerState,
 *     pagerState = pagerState,
 *     drawerFromLeft = latestPrefs.state.drawerFromLeft,
 *     pageCount = visibleTabs.size,
 *     enabled = routeStack.size == 1, // 只有根 MainTabs 才联动
 * )
 * ```
 *
 * 然后给 `HorizontalPager`（约 L2620）的 `modifier` 追加
 * `.nestedScroll(drawerPagerConnection)`；或直接写
 * `Modifier.fillMaxSize().drawerPagerInterop(drawerState, pagerState, latestPrefs.state.drawerFromLeft, visibleTabs.size, enabled = routeStack.size == 1)`。
 * 另建议把 `ModalNavigationDrawer.gesturesEnabled`（约 L2470）的
 * `pagerState.currentPage == 0` 换成 [drawerPagerEdgeGesturesEnabled]：右手模式
 * （`drawerFromLeft=false`，外层 `LayoutDirection.Rtl` 镜像）的边界页是**最后一页**而不是
 * 第 0 页；若只想保留「抽屉已开 → 反向滑动关闭」的抽屉自带的收尾手势，也可直接传
 * `drawerState.isOpen`。
 *
 * 打开 / 关闭的动画时长与现有 `openDrawer` / `closeDrawer` 一致：280ms / 240ms，`EaseSlide`。
 */

/** 过滑开/关抽屉的判定结果。 */
enum class DrawerPagerOverscrollAction { None, OpenDrawer, CloseDrawer }

/** 过滑开抽屉的最小水平累计位移（dp）；严格大于才触发。 */
const val DRAWER_PAGER_OPEN_THRESHOLD_DP = 36f

/** 水平位移必须显著大于竖直位移：`|dx| > |dy| * 1.2` 才算水平过滑（斜向竖滑防误触）。 */
const val DRAWER_PAGER_HORIZONTAL_DOMINANCE = 1.2f

/** 带阻尼的拉出进度系数：`|累计 dx| * 0.5 / 36dp` 夹到 0..1（只做跟手反馈，不参与触发判定）。 */
const val DRAWER_PAGER_PULL_DAMPING = 0.5f

/** 打开抽屉的方向：`drawerFromLeft=true` 左抽屉为 +1（向右滑），右手模式（false）为 -1（向左滑）。 */
fun drawerOpenDirection(drawerFromLeft: Boolean): Float = if (drawerFromLeft) 1f else -1f

/** 抽屉已开时「反向滑动关闭」的方向：与打开方向相反。 */
fun drawerCloseDirection(drawerFromLeft: Boolean): Float = -drawerOpenDirection(drawerFromLeft)

/**
 * 该页是否可拉出抽屉的边界页：左抽屉 = 第 0 页（`drawerFromLeft=true`）；
 * 右手模式（`drawerFromLeft=false`）右抽屉 = 最后一页。
 */
fun isDrawerEdgePage(drawerFromLeft: Boolean, pageIndex: Int, pageCount: Int): Boolean {
    if (pageCount <= 0) return false
    return if (drawerFromLeft) pageIndex == 0 else pageIndex == pageCount - 1
}

/**
 * 阶段 2 可直接替换 `ModalNavigationDrawer.gesturesEnabled` 的边界判断：
 * 抽屉已开（可反滑关闭）或当前在对应边界页。
 */
fun drawerPagerEdgeGesturesEnabled(
    drawerFromLeft: Boolean,
    pageIndex: Int,
    pageCount: Int,
    drawerOpen: Boolean,
): Boolean = drawerOpen || isDrawerEdgePage(drawerFromLeft, pageIndex, pageCount)

/** 累计水平位移（dp）→ 0..1 的带阻尼拉出进度。 */
fun drawerPagerPullProgress(
    accumulatedDxDp: Float,
    thresholdDp: Float = DRAWER_PAGER_OPEN_THRESHOLD_DP,
): Float {
    if (thresholdDp <= 0f) return 0f
    return (abs(accumulatedDxDp) * DRAWER_PAGER_PULL_DAMPING / thresholdDp).coerceIn(0f, 1f)
}

/**
 * 抽屉过滑的累计位移判定器（纯 Kotlin 对象，可直接 JVM 单测）。
 *
 * 用法：每次 `NestedScrollConnection.onPostScroll` 收到未被 pager 消费的 `available`
 * （换算成 dp）就调用 [onPostScroll]；返回 OpenDrawer / CloseDrawer 时调用方去
 * `drawerState.animateTo(...)`，并 [reset]；手势结束（onPreFling）也 [reset]。
 *
 * 判定顺序：
 * 1. 方向必须对：抽屉已开 → 反方向（关闭）；未开 → 朝抽屉方向。
 * 2. 未开抽屉时只有边界页允许拉出：中间页左右滑只切页，绝不误弹抽屉。
 * 3. 累计 |dx| 必须 > 36dp 且 |dx| > |dy| * 1.2（斜向竖滑防误触）。
 */
class DrawerPagerOverscrollTracker(
    private val drawerFromLeft: Boolean,
    private val pageCount: Int,
    private val thresholdDp: Float = DRAWER_PAGER_OPEN_THRESHOLD_DP,
) {
    private var accumulatedX = 0f
    private var accumulatedY = 0f

    /** 当前手势已累计的带符号水平位移（dp）。 */
    val accumulatedDxDp: Float get() = accumulatedX

    /** 0..1 的带阻尼拉出进度（仅跟手预览用）。 */
    val pullProgress: Float get() = drawerPagerPullProgress(accumulatedX, thresholdDp)

    fun reset() {
        accumulatedX = 0f
        accumulatedY = 0f
    }

    fun onPostScroll(
        pageIndex: Int,
        drawerOpen: Boolean,
        availableXDp: Float,
        availableYDp: Float,
    ): DrawerPagerOverscrollAction {
        if (availableXDp == 0f && availableYDp == 0f) return DrawerPagerOverscrollAction.None

        // 方向必须是「当前该走的方向」：抽屉已开 → 反方向关闭；未开 → 朝抽屉方向。
        val direction =
            if (drawerOpen) drawerCloseDirection(drawerFromLeft) else drawerOpenDirection(drawerFromLeft)
        if (availableXDp * direction <= 0f) {
            reset()
            return DrawerPagerOverscrollAction.None
        }

        // 未开抽屉时只有边界页允许拉出：中间页左右滑只切页，绝不误弹抽屉。
        if (!drawerOpen && !isDrawerEdgePage(drawerFromLeft, pageIndex, pageCount)) {
            reset()
            return DrawerPagerOverscrollAction.None
        }

        accumulatedX += availableXDp
        accumulatedY += availableYDp

        // 斜向竖滑防误触：横向不占优就不算过滑。
        if (abs(accumulatedX) <= abs(accumulatedY) * DRAWER_PAGER_HORIZONTAL_DOMINANCE) {
            return DrawerPagerOverscrollAction.None
        }
        if (abs(accumulatedX) <= thresholdDp) return DrawerPagerOverscrollAction.None

        reset()
        return if (drawerOpen) {
            DrawerPagerOverscrollAction.CloseDrawer
        } else {
            DrawerPagerOverscrollAction.OpenDrawer
        }
    }
}

/** 单次判定便捷函数（等价于新建 tracker 喂一次 available）：单测 / 预览直接可用。 */
fun drawerPagerOverscrollAction(
    drawerFromLeft: Boolean,
    pageIndex: Int,
    pageCount: Int,
    drawerOpen: Boolean,
    availableXDp: Float,
    availableYDp: Float,
): DrawerPagerOverscrollAction =
    DrawerPagerOverscrollTracker(drawerFromLeft, pageCount)
        .onPostScroll(pageIndex, drawerOpen, availableXDp, availableYDp)

/**
 * Wave 6A：把 [DrawerPagerOverscrollTracker] 接成 `NestedScrollConnection`。
 *
 * 用法见文件头 KDoc：把返回的 connection 挂到 `HorizontalPager` 的
 * `Modifier.nestedScroll(connection)` 上即可（也可用 [drawerPagerInterop] 一行完成）。
 * `enabled=false`（如 `routeStack.size != 1`）时不消费任何位移。
 */
@Composable
fun rememberDrawerPagerInterop(
    drawerState: DrawerState,
    pagerState: PagerState,
    drawerFromLeft: Boolean,
    pageCount: Int,
    enabled: Boolean = true,
): NestedScrollConnection {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val tracker = remember(drawerFromLeft, pageCount) {
        DrawerPagerOverscrollTracker(drawerFromLeft = drawerFromLeft, pageCount = pageCount)
    }
    DisposableEffect(tracker, enabled) {
        if (!enabled) tracker.reset()
        onDispose { tracker.reset() }
    }
    val activeTargetRef = remember(drawerState) { arrayOfNulls<DrawerValue>(1) }
    return remember(drawerState, pagerState, tracker, density, enabled, scope, activeTargetRef) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!enabled || source != NestedScrollSource.UserInput) return Offset.Zero
                // Avoid relaunching or reversing drawerState.animateTo while an interop transition is already in flight.
                if (activeTargetRef[0] != null || drawerState.isAnimationRunning) {
                    tracker.reset()
                    return Offset.Zero
                }
                val dxDp = with(density) { available.x.toDp().value }
                val dyDp = with(density) { available.y.toDp().value }
                val drawerOpen = drawerState.currentValue != DrawerValue.Closed ||
                    drawerState.targetValue != DrawerValue.Closed
                return when (tracker.onPostScroll(pagerState.currentPage, drawerOpen, dxDp, dyDp)) {
                    DrawerPagerOverscrollAction.OpenDrawer -> {
                        if (drawerState.currentValue == DrawerValue.Open &&
                            drawerState.targetValue == DrawerValue.Open
                        ) {
                            return Offset.Zero
                        }
                        val target = DrawerValue.Open
                        activeTargetRef[0] = target
                        scope.launch {
                            try {
                                drawerState.animateTo(target, tween(280, easing = EaseSlide))
                            } finally {
                                if (activeTargetRef[0] == target) activeTargetRef[0] = null
                            }
                        }
                        Offset(available.x, 0f)
                    }

                    DrawerPagerOverscrollAction.CloseDrawer -> {
                        if (drawerState.currentValue == DrawerValue.Closed &&
                            drawerState.targetValue == DrawerValue.Closed
                        ) {
                            return Offset.Zero
                        }
                        val target = DrawerValue.Closed
                        activeTargetRef[0] = target
                        scope.launch {
                            try {
                                drawerState.animateTo(target, tween(240, easing = EaseSlide))
                            } finally {
                                if (activeTargetRef[0] == target) activeTargetRef[0] = null
                            }
                        }
                        Offset(available.x, 0f)
                    }

                    DrawerPagerOverscrollAction.None -> Offset.Zero
                }
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                tracker.reset()
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                tracker.reset()
                return Velocity.Zero
            }
        }
    }
}

/** 一行接入的专用修饰符：等价于 `this.nestedScroll(rememberDrawerPagerInterop(...))`。 */
@Composable
fun Modifier.drawerPagerInterop(
    drawerState: DrawerState,
    pagerState: PagerState,
    drawerFromLeft: Boolean,
    pageCount: Int,
    enabled: Boolean = true,
): Modifier = this.nestedScroll(
    rememberDrawerPagerInterop(drawerState, pagerState, drawerFromLeft, pageCount, enabled)
)
