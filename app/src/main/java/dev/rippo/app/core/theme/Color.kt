package dev.rippo.app.core.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.rippo.app.core.model.UiThemeMode

/**
 * V4 语义色板（Light「白」纸感中性 / Dark「黑」沉稳石板炭灰 / AMOLED 纯黑底板 + 抬升卡片）：
 * 所有强调色仅克制用于链接、激活态与关键按钮；杜绝 Material3 默认紫色泄露。
 */
val RippoAccentBlue = Color(0xFF1677FF)

/** 已解析的实际主题（SYSTEM 已展开为浅/石板灰）。 */
enum class RippoResolvedTheme {
    LIGHT,
    DARK,
    AMOLED,
}

fun rippoResolvedTheme(mode: UiThemeMode, systemInDarkTheme: Boolean): RippoResolvedTheme =
    when (mode) {
        UiThemeMode.SYSTEM -> if (systemInDarkTheme) RippoResolvedTheme.DARK else RippoResolvedTheme.LIGHT
        UiThemeMode.LIGHT -> RippoResolvedTheme.LIGHT
        UiThemeMode.DARK -> RippoResolvedTheme.DARK
        UiThemeMode.AMOLED_BLACK -> RippoResolvedTheme.AMOLED
    }

/**
 * 业务语义 token：与 M3 ColorScheme 一一对齐另行显式给出，
 * 供卡片/转发块/顶底栏/细线/三级文字/点赞与语义徽标直接取用，避免各页面自创颜色。
 */
@Immutable
data class RippoThemeTokens(
    val resolvedTheme: RippoResolvedTheme,
    /** 画布背景（页面底色）。 */
    val canvas: Color,
    /** 卡片面（信息流卡片、设置分组卡、弹窗/底板）。 */
    val cardSurface: Color,
    /** 转发原博块 / 搜索胶囊 / 输入框内嵌底色。 */
    val repostBlockBg: Color,
    /** 按压态 / 未选中芯片 / 弱高亮背景。 */
    val surfaceHigh: Color,
    /** 全站统一顶栏、底栏与状态栏背景。 */
    val chrome: Color,
    /** 0.5dp 细分割线与极轻描边颜色。 */
    val hairline: Color,
    /** 描边按钮 / 输入框聚焦外框。 */
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val likeActiveIcon: Color,
    val likeActiveText: Color,
    val semanticGold: Color,
    val semanticBlue: Color,
    /** 是否深色（含 AMOLED），用于系统栏图标明暗配对。 */
    val isDark: Boolean,
)

val RippoLightThemeTokens = RippoThemeTokens(
    resolvedTheme = RippoResolvedTheme.LIGHT,
    canvas = Color(0xFFF2F3F5),
    cardSurface = Color(0xFFFFFFFF),
    repostBlockBg = Color(0xFFF5F6F8),
    surfaceHigh = Color(0xFFEAECEF),
    chrome = Color(0xFFFAFAFB),
    hairline = Color(0xFFE8EAEE),
    outline = Color(0xFFD0D4DC),
    textPrimary = Color(0xFF181A1F),
    textSecondary = Color(0xFF5C6370),
    textTertiary = Color(0xFF8E95A2),
    accent = Color(0xFF1677FF),
    accentSoft = Color(0xFFE8F2FF),
    likeActiveIcon = Color(0xFFE0433E),
    likeActiveText = Color(0xFFC93B3B),
    semanticGold = Color(0xFFD98A12),
    semanticBlue = Color(0xFF1A84E8),
    isDark = false,
)

val RippoDarkThemeTokens = RippoThemeTokens(
    resolvedTheme = RippoResolvedTheme.DARK,
    canvas = Color(0xFF121518),
    cardSurface = Color(0xFF1B1F24),
    repostBlockBg = Color(0xFF14181C),
    surfaceHigh = Color(0xFF242A31),
    chrome = Color(0xFF161A1E),
    hairline = Color(0xFF262C34),
    outline = Color(0xFF343C46),
    textPrimary = Color(0xFFE6EAF0),
    textSecondary = Color(0xFF9AA4B2),
    textTertiary = Color(0xFF687382),
    accent = Color(0xFF4DA3FF),
    accentSoft = Color(0xFF1A324D),
    likeActiveIcon = Color(0xFFFF6B66),
    likeActiveText = Color(0xFFFF6B66),
    semanticGold = Color(0xFFF2A93B),
    semanticBlue = Color(0xFF52A6FF),
    isDark = true,
)

val RippoAmoledThemeTokens = RippoThemeTokens(
    resolvedTheme = RippoResolvedTheme.AMOLED,
    canvas = Color(0xFF000000),
    // AMOLED 仅底层画布与顶底栏压至纯黑；卡片/底板保持 #121417 抬升以维持层级。
    cardSurface = Color(0xFF121417),
    repostBlockBg = Color(0xFF0A0B0D),
    surfaceHigh = Color(0xFF1B1F24),
    chrome = Color(0xFF000000),
    hairline = Color(0xFF22262C),
    outline = Color(0xFF2E343C),
    textPrimary = Color(0xFFE6EAF0),
    textSecondary = Color(0xFF9AA4B2),
    textTertiary = Color(0xFF687382),
    accent = Color(0xFF4DA3FF),
    accentSoft = Color(0xFF162A40),
    likeActiveIcon = Color(0xFFFF6B66),
    likeActiveText = Color(0xFFFF6B66),
    semanticGold = Color(0xFFF2A93B),
    semanticBlue = Color(0xFF52A6FF),
    isDark = true,
)

fun rippoThemeTokensFor(mode: UiThemeMode, systemInDarkTheme: Boolean): RippoThemeTokens =
    when (rippoResolvedTheme(mode, systemInDarkTheme)) {
        RippoResolvedTheme.LIGHT -> RippoLightThemeTokens
        RippoResolvedTheme.DARK -> RippoDarkThemeTokens
        RippoResolvedTheme.AMOLED -> RippoAmoledThemeTokens
    }

val LocalRippoThemeTokens = staticCompositionLocalOf { RippoLightThemeTokens }

// ---------------------------------------------------------------------------
// Material3 ColorScheme：全部角色显式赋值（含 surfaceContainer 阶梯），
// 不留任何默认紫色槽位；动态色在 RippoTheme 中被 tonalElevation=0.dp 抵消为显式色。
// ---------------------------------------------------------------------------

val RippoLightColors = lightColorScheme(
    primary = RippoLightThemeTokens.accent,
    onPrimary = Color.White,
    primaryContainer = RippoLightThemeTokens.accentSoft,
    onPrimaryContainer = RippoLightThemeTokens.textPrimary,
    secondary = RippoLightThemeTokens.accent,
    onSecondary = Color.White,
    secondaryContainer = RippoLightThemeTokens.accentSoft,
    onSecondaryContainer = RippoLightThemeTokens.textPrimary,
    tertiary = RippoLightThemeTokens.accent,
    onTertiary = Color.White,
    tertiaryContainer = RippoLightThemeTokens.accentSoft,
    onTertiaryContainer = RippoLightThemeTokens.textPrimary,
    error = Color(0xFFE0433E),
    onError = Color.White,
    errorContainer = Color(0xFFFDECEC),
    onErrorContainer = Color(0xFF7A1F1F),
    background = RippoLightThemeTokens.canvas,
    onBackground = RippoLightThemeTokens.textPrimary,
    surface = RippoLightThemeTokens.cardSurface,
    onSurface = RippoLightThemeTokens.textPrimary,
    surfaceVariant = RippoLightThemeTokens.repostBlockBg,
    onSurfaceVariant = RippoLightThemeTokens.textSecondary,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = RippoLightThemeTokens.chrome,
    surfaceContainer = RippoLightThemeTokens.repostBlockBg,
    surfaceContainerHigh = RippoLightThemeTokens.surfaceHigh,
    surfaceContainerHighest = Color(0xFFE2E5EA),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = RippoLightThemeTokens.surfaceHigh,
    outline = RippoLightThemeTokens.outline,
    outlineVariant = RippoLightThemeTokens.hairline,
    inverseSurface = RippoLightThemeTokens.textPrimary,
    inverseOnSurface = Color.White,
    inversePrimary = Color(0xFF9CC2FF),
    scrim = Color(0xFF000000),
)

val RippoDarkColors = darkColorScheme(
    primary = RippoDarkThemeTokens.accent,
    onPrimary = Color(0xFF0B1526),
    primaryContainer = RippoDarkThemeTokens.accentSoft,
    onPrimaryContainer = RippoDarkThemeTokens.textPrimary,
    secondary = RippoDarkThemeTokens.accent,
    onSecondary = Color(0xFF0B1526),
    secondaryContainer = RippoDarkThemeTokens.accentSoft,
    onSecondaryContainer = RippoDarkThemeTokens.textPrimary,
    tertiary = RippoDarkThemeTokens.accent,
    onTertiary = Color(0xFF0B1526),
    tertiaryContainer = RippoDarkThemeTokens.accentSoft,
    onTertiaryContainer = RippoDarkThemeTokens.textPrimary,
    error = Color(0xFFFF6B66),
    onError = Color(0xFF3A0D0D),
    errorContainer = Color(0xFF4A2222),
    onErrorContainer = Color(0xFFFFDAD6),
    background = RippoDarkThemeTokens.canvas,
    onBackground = RippoDarkThemeTokens.textPrimary,
    surface = RippoDarkThemeTokens.cardSurface,
    onSurface = RippoDarkThemeTokens.textPrimary,
    surfaceVariant = RippoDarkThemeTokens.repostBlockBg,
    onSurfaceVariant = RippoDarkThemeTokens.textSecondary,
    surfaceContainerLowest = Color(0xFF0E1114),
    surfaceContainerLow = RippoDarkThemeTokens.chrome,
    surfaceContainer = RippoDarkThemeTokens.cardSurface,
    surfaceContainerHigh = RippoDarkThemeTokens.surfaceHigh,
    surfaceContainerHighest = Color(0xFF2C333B),
    surfaceBright = RippoDarkThemeTokens.surfaceHigh,
    surfaceDim = Color(0xFF0E1114),
    outline = RippoDarkThemeTokens.outline,
    outlineVariant = RippoDarkThemeTokens.hairline,
    inverseSurface = RippoDarkThemeTokens.textPrimary,
    inverseOnSurface = RippoDarkThemeTokens.canvas,
    inversePrimary = Color(0xFF1677FF),
    scrim = Color(0xFF000000),
)

val RippoAmoledColors = darkColorScheme(
    primary = RippoAmoledThemeTokens.accent,
    onPrimary = Color(0xFF0B1526),
    primaryContainer = RippoAmoledThemeTokens.accentSoft,
    onPrimaryContainer = RippoAmoledThemeTokens.textPrimary,
    secondary = RippoAmoledThemeTokens.accent,
    onSecondary = Color(0xFF0B1526),
    secondaryContainer = RippoAmoledThemeTokens.accentSoft,
    onSecondaryContainer = RippoAmoledThemeTokens.textPrimary,
    tertiary = RippoAmoledThemeTokens.accent,
    onTertiary = Color(0xFF0B1526),
    tertiaryContainer = RippoAmoledThemeTokens.accentSoft,
    onTertiaryContainer = RippoAmoledThemeTokens.textPrimary,
    error = Color(0xFFFF6B66),
    onError = Color(0xFF3A0D0D),
    errorContainer = Color(0xFF4A2222),
    onErrorContainer = Color(0xFFFFDAD6),
    background = RippoAmoledThemeTokens.canvas,
    onBackground = RippoAmoledThemeTokens.textPrimary,
    surface = RippoAmoledThemeTokens.cardSurface,
    onSurface = RippoAmoledThemeTokens.textPrimary,
    surfaceVariant = RippoAmoledThemeTokens.repostBlockBg,
    onSurfaceVariant = RippoAmoledThemeTokens.textSecondary,
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF07080A),
    surfaceContainer = RippoAmoledThemeTokens.cardSurface,
    surfaceContainerHigh = RippoAmoledThemeTokens.surfaceHigh,
    surfaceContainerHighest = Color(0xFF22262C),
    surfaceBright = RippoAmoledThemeTokens.surfaceHigh,
    surfaceDim = Color(0xFF000000),
    outline = RippoAmoledThemeTokens.outline,
    outlineVariant = RippoAmoledThemeTokens.hairline,
    inverseSurface = RippoAmoledThemeTokens.textPrimary,
    inverseOnSurface = Color(0xFF000000),
    inversePrimary = Color(0xFF1677FF),
    scrim = Color(0xFF000000),
)

fun rippoColorSchemeFor(mode: UiThemeMode, systemInDarkTheme: Boolean) =
    when (rippoResolvedTheme(mode, systemInDarkTheme)) {
        RippoResolvedTheme.LIGHT -> RippoLightColors
        RippoResolvedTheme.DARK -> RippoDarkColors
        RippoResolvedTheme.AMOLED -> RippoAmoledColors
    }
