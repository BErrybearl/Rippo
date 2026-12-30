package dev.rippo.app.core.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowInsetsControllerCompat
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiThemeMode

/**
 * 系统栏图标明暗必须与背景成对：深色背景（石板灰/AMOLED）用浅色图标，
 * 浅色背景用深色图标。返回 true 表示系统栏图标应为深色（浅背景）。
 */
fun rippoSystemBarsLightAppearance(isDark: Boolean): Boolean = !isDark

/**
 * 有效字体缩放 = 系统字体缩放 × 传入缩放，再钳制到 [0.85, 2.2]。
 * 系统大字体（例如 2.0f）不得被传入的默认 1f 覆写回 1；而系统 2.0f × 传入 1.35f = 2.7f
 * 必须在上限 2.2f 处封顶。任一侧非有限值时按 1f 计（不因异常值把字号打穿）。
 */
fun rippoCompositeFontScale(systemFontScale: Float, requestedFontScale: Float): Float {
    val systemPart = if (systemFontScale.isFinite()) systemFontScale else 1f
    val requestedPart = if (requestedFontScale.isFinite()) requestedFontScale else 1f
    return rippoEffectiveFontScale(systemPart * requestedPart)
}

/**
 * 信息流密度 token 组装：在 [densityTokensFor] 基础上写入有效字号/行高倍率，
 * 并按 [rippoLineHeightFactor] 同步缩放正文行高 [RippoDensityTokens.bodyLineHeight]，
 * 使 PostCard 正文行高与 MaterialTheme 排版行高响应同一行距偏好（预览与首页一致）。
 */
fun rippoDensityTokensForTheme(
    densityMode: UiDensityMode,
    effectiveFontScale: Float,
    effectiveLineHeightMultiplier: Float,
): RippoDensityTokens {
    val base = densityTokensFor(densityMode)
    val clampedLineHeightMultiplier = rippoEffectiveLineHeightMultiplier(effectiveLineHeightMultiplier)
    return base.copy(
        fontScale = effectiveFontScale,
        lineHeightMultiplier = clampedLineHeightMultiplier,
        bodyLineHeight = base.bodyLineHeight * rippoLineHeightFactor(clampedLineHeightMultiplier),
    )
}

@Composable
fun RippoTheme(
    themeMode: UiThemeMode = UiThemeMode.SYSTEM,
    densityMode: UiDensityMode = UiDensityMode.COMPACT,
    fontScale: Float = 1f,
    lineHeightMultiplier: Float = RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER,
    accentPalette: RippoAccentPalette = RippoAccentPalette.DEFAULT,
    normalTitleBarFollowsTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val isSystemDark = isSystemInDarkTheme()
    val resolvedTheme = rippoResolvedTheme(themeMode, isSystemDark)
    // 强调色覆盖：默认Rippo 蓝与既有 token 等值（默认行为不变）；非默认色板只改强调角色。
    val tokens = rippoThemeTokensWithAccent(rippoThemeTokensFor(themeMode, isSystemDark), accentPalette)
    val colorScheme = rippoColorSchemeWithAccent(
        rippoColorSchemeFor(themeMode, isSystemDark),
        accentPalette,
        resolvedTheme,
    )
    val accentTokens = rippoAccentTokensFor(accentPalette, resolvedTheme)
    // 系统字体缩放参与叠乘（LocalDensity.current 在此读到的是系统值，尚未被本层覆盖）。
    val parentDensity = LocalDensity.current
    val effectiveFontScale = rippoCompositeFontScale(parentDensity.fontScale, fontScale)
    val effectiveLineHeightMultiplier = rippoEffectiveLineHeightMultiplier(lineHeightMultiplier)
    val densityTokens = rippoDensityTokensForTheme(
        densityMode = densityMode,
        effectiveFontScale = effectiveFontScale,
        effectiveLineHeightMultiplier = effectiveLineHeightMultiplier,
    )

    // 系统栏图标明暗与当前背景成对同步（edge-to-edge 下栏体透明，只切图标明暗）。
    val view = LocalView.current
    val context = LocalContext.current
    if (!view.isInEditMode) {
        val window = context.findActivity()?.window
        val appearanceGate = remember(window) { RippoSystemBarsAppearanceGate() }
        SideEffect {
            if (window != null) {
                val lightNavBars = rippoSystemBarsLightAppearance(tokens.isDark)
                val lightStatusBars = if (normalTitleBarFollowsTheme && !tokens.isDark) {
                    // Light mode top bar uses saturated accentTokens.titleBar with white onTitleBar.
                    false
                } else {
                    lightNavBars
                }
                // Wave 6A：只有明暗目标值真的变化才写 WindowInsetsController，
                // 避免每次重组都重刷系统窗口标志导致的微闪。
                if (appearanceGate.shouldWrite(lightStatusBars, lightNavBars)) {
                    val controller = WindowInsetsControllerCompat(window, view)
                    controller.isAppearanceLightStatusBars = lightStatusBars
                    controller.isAppearanceLightNavigationBars = lightNavBars
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalRippoDensity provides densityTokens,
        LocalRippoThemeTokens provides tokens,
        LocalRippoAccentTokens provides accentTokens,
        LocalTitleBarFollowsTheme provides normalTitleBarFollowsTheme,
        LocalDensity provides Density(
            density = parentDensity.density,
            fontScale = effectiveFontScale,
        ),
    ) {
        // tonalElevation 统一为 0.dp：容器色全部显式赋值， elevation 着色不参与混色。
        MaterialTheme(
            colorScheme = colorScheme,
            typography = rippoTypography(effectiveLineHeightMultiplier),
            content = content,
        )
    }
}

/**
 * 当前生效的强调色 token（含 titleBar / onTitleBar 标题栏配色）。
 * RippoTheme 按 `accentPalette` 提供，供「普通主题标题栏颜色跟随主题」等接线读取。
 */
val LocalRippoAccentTokens = staticCompositionLocalOf {
    rippoAccentTokensFor(RippoAccentPalette.DEFAULT, RippoResolvedTheme.LIGHT)
}

/**
 * 是否启用「普通主题标题栏颜色跟随主题」：true 且浅色模式时 [dev.rippo.app.core.designsystem.RippoTopBar]
 * 切到 [RippoAccentTokens.titleBar] 底色与高对比度 [RippoAccentTokens.onTitleBar] 前景（深色/AMOLED 维持深色底）。
 */
val LocalTitleBarFollowsTheme = staticCompositionLocalOf { false }

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * 系统栏明暗写入守卫（Wave 6A）：只有目标值真的变化才返回 true。
 *
 * 在同一个窗口实例内复用（`remember(window)`）；首次调用必为 true，之后同值跳过，
 * 目标值改变（切换主题 / 标题栏跟随开关）再写一次。纯状态、无 Context 依赖，可直接单测。
 */
internal class RippoSystemBarsAppearanceGate {
    private var lastLightStatusBars: Boolean? = null
    private var lastLightNavigationBars: Boolean? = null

    fun shouldWrite(lightStatusBars: Boolean, lightNavigationBars: Boolean): Boolean {
        if (lastLightStatusBars == lightStatusBars &&
            lastLightNavigationBars == lightNavigationBars
        ) {
            return false
        }
        lastLightStatusBars = lightStatusBars
        lastLightNavigationBars = lightNavigationBars
        return true
    }
}
