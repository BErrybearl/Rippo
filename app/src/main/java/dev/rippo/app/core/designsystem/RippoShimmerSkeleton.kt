package dev.rippo.app.core.designsystem

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.theme.RippoThemeTokens
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/**
 * P1-3b 轻量中性色扫光骨架屏组件（无新依赖、零模糊、零 M3 紫）。
 *
 * 做法：`drawBehind` 画一块中性底色 + 一条水平线性渐变高亮带，刷光位置由
 * `rememberInfiniteTransition` + `animateFloat` 的 0→1 进度驱动（只平移，不模糊）。
 * 颜色全部取 [LocalRippoThemeTokens] 的中性 token：底色 `surfaceHigh`，高亮带浅色取
 * `cardSurface`、深色/AMOLED 取 `outline`，不使用任何高饱和色或紫色。
 */

/** 一次刷光周期（毫秒）。 */
const val RippoShimmerPeriodMillis = 1200

/** 刷光带宽度占骨架块宽度的比例。 */
const val RippoShimmerBandFraction = 0.42f

/** 通用骨架块 testTag（发现页等调用方统一断言）。 */
const val RippoShimmerBlockTestTag = "discover_skeleton_block"

/**
 * 纯函数：刷光带左边界相对块宽的位置。
 * progress=0 时带子在块左缘外，progress=1 时完全滑出右缘，循环形成「轻扫」。
 */
fun rippoShimmerBandStart(progress: Float, bandFraction: Float = RippoShimmerBandFraction): Float {
    val p = progress.coerceIn(0f, 1f)
    return -bandFraction + (1f + bandFraction) * p
}

/** 纯函数：刷光带高亮色。浅色用 cardSurface（白），深色/AMOLED 用亮一阶的 outline 中性灰。 */
fun rippoShimmerHighlightColor(tokens: RippoThemeTokens): Color =
    if (tokens.isDark) tokens.outline else tokens.cardSurface

/**
 * 纯函数：标题占位宽度比例（0.5..0.82 循环错落），避免整屏等长骨架块显得呆板；
 * 负数索引也安全回绕。
 */
fun rippoSkeletonTitleFraction(rowIndex: Int): Float {
    val pattern = floatArrayOf(0.62f, 0.78f, 0.5f, 0.7f, 0.56f, 0.82f, 0.6f, 0.74f, 0.52f, 0.68f)
    val index = ((rowIndex % pattern.size) + pattern.size) % pattern.size
    return pattern[index]
}

/**
 * 安全读取系统 `Settings.Global.ANIMATOR_DURATION_SCALE`：
 * 若为 0f（系统「移除动画」或关闭动画缩放）返回 false；读取异常时默认返回 true。
 */
fun isRippoShimmerSystemMotionEnabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) != 0f
}.getOrDefault(true)

/**
 * 统一的无限刷光进度（0→1 线性循环）。
 * 一个骨架列表只建一个实例，通过 `progress` 传给所有 [RippoShimmerBlock] 复用，避免 N 个无限动画。
 *
 * 当 [motionEnabled] 为 false 或系统关闭动画缩放（`ANIMATOR_DURATION_SCALE == 0f`）时，
 * 直接返回静态 `0f` 且不启动 `rememberInfiniteTransition`，渲染静止的中性色占位条。
 */
@Composable
fun rememberRippoShimmerProgress(motionEnabled: Boolean = true): Float {
    val context = LocalContext.current
    val effectiveMotion = motionEnabled && remember(context) { isRippoShimmerSystemMotionEnabled(context) }
    if (!effectiveMotion) return 0f
    val transition = rememberInfiniteTransition(label = "rippo_shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = RippoShimmerPeriodMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rippo_shimmer_progress"
    )
    return progress
}

/**
 * 单个中性色骨架块：圆角底 + 水平线性渐变刷光（drawBehind，零模糊）。
 *
 * @param progress 0..1 的刷光进度；同一列表内多个块应共享 [rememberRippoShimmerProgress] 的返回值，
 * 省略且 [motionEnabled] 为 true 时自动建一个；[motionEnabled] 为 false 时渲染静态中性占位块。
 */
@Composable
fun RippoShimmerBlock(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    progress: Float = Float.NaN,
    motionEnabled: Boolean = true,
) {
    val resolvedProgress = when {
        !motionEnabled -> 0f
        !progress.isNaN() -> progress
        else -> rememberRippoShimmerProgress(motionEnabled = true)
    }
    val tokens = LocalRippoThemeTokens.current
    val base = tokens.surfaceHigh
    val highlight = rippoShimmerHighlightColor(tokens)
    Box(
        modifier = modifier
            .testTag(RippoShimmerBlockTestTag)
            .clip(RoundedCornerShape(cornerRadius))
            .drawBehind {
                drawRect(color = base)
                val band = size.width * RippoShimmerBandFraction
                if (band <= 0f) return@drawBehind
                val start = size.width * rippoShimmerBandStart(resolvedProgress)
                if (start + band <= 0f || start >= size.width) return@drawBehind
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(base, highlight, base),
                        start = Offset(start, 0f),
                        end = Offset(start + band, 0f)
                    ),
                    topLeft = Offset(start, 0f),
                    size = Size(band, size.height)
                )
            }
    )
}

/**
 * 通用「热搜/排行」样式的骨架列表：每行 = 可选序号占位 + 标题占位 + 可选热度占位。
 * 一种有限行数（默认 10 行）的轻量占位，供首帧加载且无缓存时替换空白/空态。
 */
@Composable
fun RippoShimmerListSkeleton(
    modifier: Modifier = Modifier,
    rows: Int = 10,
    showRank: Boolean = true,
    showHeat: Boolean = true,
    motionEnabled: Boolean = true,
) {
    val progress = rememberRippoShimmerProgress(motionEnabled = motionEnabled)
    Column(modifier = modifier.fillMaxWidth()) {
        repeat(rows) { index ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(horizontal = 14.dp)
            ) {
                if (showRank) {
                    Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
                        RippoShimmerBlock(
                            modifier = Modifier.size(14.dp),
                            progress = progress
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Box(modifier = Modifier.weight(1f)) {
                    RippoShimmerBlock(
                        modifier = Modifier
                            .fillMaxWidth(rippoSkeletonTitleFraction(index))
                            .height(13.dp),
                        progress = progress
                    )
                }
                if (showHeat) {
                    Spacer(modifier = Modifier.width(12.dp))
                    RippoShimmerBlock(
                        modifier = Modifier
                            .width(36.dp)
                            .height(11.dp),
                        progress = progress
                    )
                }
            }
        }
    }
}
