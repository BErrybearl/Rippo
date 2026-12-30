package dev.rippo.app.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.theme.LocalRippoAccentTokens
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.LocalTitleBarFollowsTheme
import dev.rippo.app.core.theme.DurationBarSettle
import dev.rippo.app.core.theme.EaseSlide
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * 顶栏滚动折叠状态：单个 [NestedScrollConnection] 驱动顶栏高度，
 * Wave 2 起与底栏共用同一状态同步收起。纯逻辑（像素偏移钳制）可单测。
 *
 * Wave 5B-2 起补齐三处手感细节：
 * - 反向死区：方向反转后先吸收一段死区（收起方向 8.dp / 展开方向 12.dp）才产生位移，防抖；
 * - 水平滑动守卫：`|x| > |y|` 的横向滚动（Wave 5C HorizontalPager）直接忽略；
 * - 停滚 200ms 后自动吸附到 0f / 1f（由 [rememberRippoScrollCollapseState] 的 LaunchedEffect 驱动），
 *   且靠近列表顶部（[nearTop]）时强制展开。
 */
class RippoScrollCollapseState(
    val expandedHeight: Dp = 46.dp,
    val collapsedHeight: Dp = 0.dp,
    private val density: Density,
    /** 向「收起 / 隐藏」方向滚动时的反向死区。 */
    val collapseDeadZone: Dp = 8.dp,
    /** 向「展开 / 显示」方向滚动时的反向死区。 */
    val expandDeadZone: Dp = 12.dp,
) {
    /** 已消耗的折叠偏移（px），0 为完全展开。 */
    var collapseOffsetPx by mutableFloatStateOf(0f)
        private set

    private val collapseDeadZonePx: Float
        get() = with(density) { collapseDeadZone.toPx() }

    private val expandDeadZonePx: Float
        get() = with(density) { expandDeadZone.toPx() }

    /** 上一次滚动方向：-1 = 收起方向（负 delta），+1 = 展开方向（正 delta），0 = 无。 */
    private var lastScrollDirection: Int = 0

    /** 方向反转后累计的「尚未越过死区」的像素量。 */
    private var reverseAccumPx: Float = 0f

    /** 列表是否贴近顶部：贴顶时停滚吸附强制展开（由 nested scroll 过滚信号推断，也可外部设置）。 */
    var nearTop: Boolean = false

    /** 滚动活动版本号：每次 nested scroll 回调自增，供 LaunchedEffect 做 200ms 停滚检测。 */
    var scrollActivityVersion by mutableIntStateOf(0)
        private set

    val maxCollapsePx: Float
        get() = with(density) { (expandedHeight - collapsedHeight).toPx() }

    val currentHeightPx: Float
        get() = with(density) { expandedHeight.toPx() } - collapseOffsetPx

    @Composable
    fun currentHeight(): Dp = with(density) { currentHeightPx.toDp() }

    /** 折叠进度 0f（展开）..1f（收起）。 */
    val progress: Float
        get() {
            val max = maxCollapsePx
            return if (max <= 0f) 0f else (collapseOffsetPx / max).coerceIn(0f, 1f)
        }

    val isCollapsed: Boolean get() = progress >= 1f
    val isExpanded: Boolean get() = progress <= 0f

    /**
     * 反向死区闸门：把原始滚动 delta 折算成「真正生效的 delta」。
     * 与上次方向相同 → 原样放行；方向反转 → 先累计，未越过对应死区阈值前不产生位移。
     */
    private fun gateDeadZone(deltaPx: Float): Float {
        if (deltaPx == 0f) return 0f
        val direction = if (deltaPx < 0f) -1 else 1
        if (lastScrollDirection != 0 && direction != lastScrollDirection) {
            val threshold = if (direction < 0) collapseDeadZonePx else expandDeadZonePx
            reverseAccumPx += abs(deltaPx)
            if (reverseAccumPx <= threshold) return 0f
            val beyond = reverseAccumPx - threshold
            reverseAccumPx = 0f
            lastScrollDirection = direction
            return if (direction < 0) -beyond else beyond
        }
        lastScrollDirection = direction
        reverseAccumPx = 0f
        return deltaPx
    }

    private fun clearScrollDirection() {
        lastScrollDirection = 0
        reverseAccumPx = 0f
    }

    /** 上滑（deltaPx < 0）折叠顶栏，返回有符号实际消耗（与 NestedScroll 约定一致）。 */
    fun consumePreScrollDelta(deltaPx: Float): Float {
        if (deltaPx >= 0f) return 0f
        val gated = gateDeadZone(deltaPx)
        if (gated >= 0f) return 0f
        val consumed = gated.coerceAtLeast(-(maxCollapsePx - collapseOffsetPx))
        if (consumed == 0f) return 0f
        collapseOffsetPx = (collapseOffsetPx - consumed).coerceIn(0f, maxCollapsePx)
        nearTop = false
        return consumed
    }

    /** 下滑（deltaPx > 0）展开顶栏，返回正值实际消耗。 */
    fun consumePostScrollDelta(deltaPx: Float): Float {
        if (deltaPx <= 0f) return 0f
        val gated = gateDeadZone(deltaPx)
        if (gated <= 0f) return 0f
        val consumed = gated.coerceAtMost(collapseOffsetPx)
        if (consumed == 0f) return 0f
        collapseOffsetPx = (collapseOffsetPx - consumed).coerceIn(0f, maxCollapsePx)
        return consumed
    }

    fun reset() {
        collapseOffsetPx = 0f
        clearScrollDirection()
    }

    fun collapseFully() {
        collapseOffsetPx = maxCollapsePx
        clearScrollDirection()
    }

    /**
     * 停滚 200ms 后由 [rememberRippoScrollCollapseState] 的 LaunchedEffect 调用：
     * 中间态自动吸附到最近端点（progress < 0.5 → 展开，否则收起；[nearTop] 时强制展开）。
     * 已到端点时只清死区状态，不产生动画。
     */
    suspend fun settleAfterScrollStop() {
        val max = maxCollapsePx
        if (max <= 0f) return
        val start = collapseOffsetPx
        if (start <= 0f || start >= max) {
            clearScrollDirection()
            return
        }
        val target = if (nearTop || progress < 0.5f) 0f else max
        Animatable(start).animateTo(
            targetValue = target,
            animationSpec = tween(durationMillis = DurationBarSettle, easing = EaseSlide),
        ) { collapseOffsetPx = value }
        clearScrollDirection()
    }

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        /**
         * enterAlways：onPreScroll 同时处理两个方向——上滑立即收起，任意位置的下滑
         * 立即展开（中段滚动时顶栏已藏也必须回弹，不等滚到顶）。
         */
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // 水平滑动守卫：Wave 5C HorizontalPager 横滑（|x| > |y|）直接交给子节点，不抖动顶栏。
            if (abs(available.x) > abs(available.y)) return Offset.Zero
            scrollActivityVersion++
            val consumedY = when {
                available.y < 0f -> consumePreScrollDelta(available.y)
                available.y > 0f -> consumePostScrollDelta(available.y)
                else -> 0f
            }
            return if (consumedY != 0f) Offset(0f, consumedY) else Offset.Zero
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (abs(available.x) > abs(available.y)) return Offset.Zero
            if (consumed.y > 0f) nearTop = false
            if (available.y > 0f) nearTop = true
            if (available.y != 0f) scrollActivityVersion++
            val expanded = consumePostScrollDelta(available.y)
            return if (expanded != 0f) Offset(0f, expanded) else Offset.Zero
        }
    }
}

@Composable
fun rememberRippoScrollCollapseState(
    expandedHeight: Dp = LocalRippoDensity.current.topBarHeight,
    collapsedHeight: Dp = 0.dp,
): RippoScrollCollapseState {
    val density = LocalDensity.current
    val state = remember(expandedHeight, collapsedHeight, density) {
        RippoScrollCollapseState(expandedHeight, collapsedHeight, density)
    }
    // 停滚 200ms 后自动吸附：每次滚动活动都会打断上一次计时（collectLatest）。
    LaunchedEffect(state) {
        snapshotFlow { state.scrollActivityVersion }
            .collectLatest {
                delay(200L)
                state.settleAfterScrollStop()
            }
    }
    return state
}

/**
 * 46dp 极简顶栏（字符串标题版）：最多 3 个元素（导航图标 + 标题 + 操作区），
 * 标题位占满剩余宽度把 actions 推到右侧。传入 [scrollState] 时随滚动平滑收起：
 * 外层高度收缩 + clipToBounds 裁剪，内容以 translationY 同步上滑。
 */
@Composable
fun RippoTopBar(
    title: String,
    modifier: Modifier = Modifier,
    scrollState: RippoScrollCollapseState? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    showDivider: Boolean = true,
    containerColor: Color = LocalRippoThemeTokens.current.chrome,
    contentColor: Color = LocalRippoThemeTokens.current.textPrimary,
    applyStatusBarInsets: Boolean = false,
) {
    RippoTopBarLayout(
        modifier = modifier,
        scrollState = scrollState,
        navigationIcon = navigationIcon,
        actions = actions,
        showDivider = showDivider,
        containerColor = containerColor,
        contentColor = contentColor,
        applyStatusBarInsets = applyStatusBarInsets,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = LocalContentColor.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 自定义标题内容版：标题区自带样式（如搜索框/双行标题）时使用，
 * 布局与字符串版完全一致（满宽、actions 靠右、可选底分割线）。
 */
@Composable
fun RippoTopBar(
    titleContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: RippoScrollCollapseState? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    showDivider: Boolean = true,
    containerColor: Color = LocalRippoThemeTokens.current.chrome,
    applyStatusBarInsets: Boolean = false,
    contentColor: Color = LocalRippoThemeTokens.current.textPrimary,
) {
    RippoTopBarLayout(
        modifier = modifier,
        scrollState = scrollState,
        navigationIcon = navigationIcon,
        actions = actions,
        showDivider = showDivider,
        containerColor = containerColor,
        contentColor = contentColor,
        applyStatusBarInsets = applyStatusBarInsets,
        titleContent = titleContent,
    )
}

@Composable
private fun RippoTopBarLayout(
    modifier: Modifier,
    scrollState: RippoScrollCollapseState?,
    navigationIcon: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    showDivider: Boolean,
    containerColor: Color,
    contentColor: Color = LocalRippoThemeTokens.current.textPrimary,
    applyStatusBarInsets: Boolean,
    titleContent: @Composable () -> Unit,
) {
    val densityTokens = LocalRippoDensity.current
    val themeTokens = LocalRippoThemeTokens.current
    val accentTokens = LocalRippoAccentTokens.current
    val followsThemeBar = LocalTitleBarFollowsTheme.current &&
        !themeTokens.isDark &&
        containerColor != Color.Transparent
    val effectiveContainerColor = if (followsThemeBar) accentTokens.titleBar else containerColor
    val effectiveContentColor = if (followsThemeBar) accentTokens.onTitleBar else contentColor
    val shouldDrawDivider = showDivider && !followsThemeBar
    val expandedHeight = densityTokens.topBarHeight
    val barHeight = scrollState?.currentHeight() ?: expandedHeight

    val boxModifier = if (applyStatusBarInsets) {
        modifier
            .fillMaxWidth()
            .background(effectiveContainerColor)
            .statusBarsPadding()
            .height(barHeight)
            .clipToBounds()
    } else {
        modifier
            .fillMaxWidth()
            .height(barHeight)
            .clipToBounds()
            .background(effectiveContainerColor)
    }

    Box(modifier = boxModifier) {
        CompositionLocalProvider(LocalContentColor provides effectiveContentColor) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        // 位移与透明度全部留在 graphicsLayer 内（延迟读取，不触发每帧重组）。
                        translationY = -(scrollState?.collapseOffsetPx ?: 0f)
                        alpha = 1f - (scrollState?.progress ?: 0f)
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 底线计入 46dp 总高，展开时不被 clip 裁掉。
                        .height(expandedHeight - if (shouldDrawDivider) densityTokens.hairlineThickness else 0.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (navigationIcon != null) navigationIcon()
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        titleContent()
                    }
                    actions()
                }
                if (shouldDrawDivider) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(densityTokens.hairlineThickness)
                            .background(themeTokens.hairline)
                    )
                }
            }
        }
    }
}
