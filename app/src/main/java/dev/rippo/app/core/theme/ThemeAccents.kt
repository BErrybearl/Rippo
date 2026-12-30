package dev.rippo.app.core.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * W5E-1 精选强调色板（docs/FEEDBACK_V3_PLAN.md §W5E-1）。
 *
 * 10 套全部为自选 sRGB 数值（显式排除 M3 默认紫），每套都带 Light / Dark / AMOLED
 * 三组 [RippoAccentTokens]。配色字段约定：
 * - [RippoAccentTokens.accent]：主强调（链接 / 选中态 / 主按钮底色），对卡面背景满足 AA 正文对比度；
 * - [RippoAccentTokens.onAccent]：accent 底色上的前景（文字 / 图标）；
 * - [RippoAccentTokens.accentSoft] / [RippoAccentTokens.onAccentSoft]：柔色容器及其前景；
 * - [RippoAccentTokens.titleBar] / [RippoAccentTokens.onTitleBar]：标题栏着色用的配对。
 *
 * 对比度可用 [rippoContrastRatio] / [rippoMeetsAa] 验算，[rippoAccentPaletteAaViolations]
 * 返回空列表即该色板三主题全部满足 WCAG 2.1 AA（正文 >= 4.5:1，大字号 >= 3:1）。
 */
enum class RippoAccentPalette(
    /** 持久化用稳定 id（DataStore 字符串，按此查表）。 */
    val id: String,
    /** 界面显示名称。 */
    val displayName: String,
) {
    RIPPO_BLUE("rippo_blue", "Rippo 蓝"),
    ZHIHU_BLUE("zhihu_blue", "知乎蓝"),
    TEAL_DUCK("teal_duck", "水鸭青"),
    GRASS_GREEN("grass_green", "小草绿"),
    ITO_ORANGE("ito_orange", "伊藤橙"),
    SHADOW_RED("shadow_red", "暗影红"),
    BRONZE_BROWN("bronze_brown", "古铜棕"),
    LOW_KEY_GRAY("low_key_gray", "低调灰"),
    DARK_SLATE("dark_slate", "深色石板灰"),
    PURE_BLACK_AMOLED("pure_black_amoled", "纯黑 AMOLED"),
    ;

    companion object {
        /** 默认强调色 = Rippo 蓝（与 V4 RippoLightThemeTokens.accent 同值）。 */
        val DEFAULT: RippoAccentPalette = RIPPO_BLUE

        /** V4 精简 UI 推荐的 4 套克制、色相拉开的预设强调色。 */
        val V4_CURATED_ACCENTS: List<RippoAccentPalette> = listOf(
            RIPPO_BLUE,
            TEAL_DUCK,
            ITO_ORANGE,
            LOW_KEY_GRAY,
        )
    }
}

/** 顶层常量别名：供简化版设置 UI 直接引用 V4 精选强调色（Rippo 蓝 / 松石青 / 暖琥珀 / 石墨灰）。 */
val V4_CURATED_ACCENTS: List<RippoAccentPalette> = RippoAccentPalette.V4_CURATED_ACCENTS

/** V4 精选强调色展示文案（旧 enum displayName 保留兼容）。 */
fun v4AccentDisplayName(palette: RippoAccentPalette): String = when (palette) {
    RippoAccentPalette.RIPPO_BLUE -> "Rippo 蓝"
    RippoAccentPalette.TEAL_DUCK -> "松石青"
    RippoAccentPalette.ITO_ORANGE -> "暖琥珀"
    RippoAccentPalette.LOW_KEY_GRAY -> "石墨灰"
    else -> palette.displayName
}

/** 一套强调色在某个主题（浅色 / 深色 / AMOLED）下的完整 token。 */
@Immutable
data class RippoAccentTokens(
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val titleBar: Color,
    val onTitleBar: Color,
)

/** 一套色板的浅色 / 深色 / AMOLED 三份 token。 */
@Immutable
data class RippoAccentPaletteTokens(
    val light: RippoAccentTokens,
    val dark: RippoAccentTokens,
    val amoled: RippoAccentTokens,
) {
    fun forTheme(theme: RippoResolvedTheme): RippoAccentTokens = when (theme) {
        RippoResolvedTheme.LIGHT -> light
        RippoResolvedTheme.DARK -> dark
        RippoResolvedTheme.AMOLED -> amoled
    }
}

/** 标题栏默认按 accent 同源着色：titleBar = accent、onTitleBar = onAccent。 */
private fun rippoAccentTokens(
    accent: Long,
    onAccent: Long,
    accentSoft: Long,
    onAccentSoft: Long,
): RippoAccentTokens = RippoAccentTokens(
    accent = Color(accent),
    onAccent = Color(onAccent),
    accentSoft = Color(accentSoft),
    onAccentSoft = Color(onAccentSoft),
    titleBar = Color(accent),
    onTitleBar = Color(onAccent),
)

private val RIPPO_ACCENT_PALETTE_TOKENS: Map<RippoAccentPalette, RippoAccentPaletteTokens> = mapOf(
    RippoAccentPalette.RIPPO_BLUE to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFF1677FF, 0xFFFFFFFF, 0xFFE8F2FF, 0xFF181A1F),
        dark = rippoAccentTokens(0xFF4DA3FF, 0xFF0B1526, 0xFF1A324D, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFF4DA3FF, 0xFF0B1526, 0xFF162A40, 0xFFE6EAF0),
    ),
    RippoAccentPalette.ZHIHU_BLUE to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFF056DE8, 0xFFFFFFFF, 0xFFE3EEFF, 0xFF181B20),
        dark = rippoAccentTokens(0xFF66A3FF, 0xFF0B1526, 0xFF11273F, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFF66A3FF, 0xFF0B1526, 0xFF0E2136, 0xFFEAECEF),
    ),
    RippoAccentPalette.TEAL_DUCK to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFF0F9D8A, 0xFFFFFFFF, 0xFFE2F4F1, 0xFF181A1F),
        dark = rippoAccentTokens(0xFF4DD0C8, 0xFF0B1526, 0xFF10302D, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFF4DD0C8, 0xFF0B1526, 0xFF0C2523, 0xFFE6EAF0),
    ),
    RippoAccentPalette.GRASS_GREEN to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFF2E7D32, 0xFFFFFFFF, 0xFFE4F3E6, 0xFF181B20),
        dark = rippoAccentTokens(0xFF6FCF7C, 0xFF0B1526, 0xFF16301B, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFF6FCF7C, 0xFF0B1526, 0xFF112514, 0xFFEAECEF),
    ),
    RippoAccentPalette.ITO_ORANGE to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFFD98218, 0xFFFFFFFF, 0xFFFCF0E1, 0xFF181A1F),
        dark = rippoAccentTokens(0xFFFFB86B, 0xFF0B1526, 0xFF3B2A12, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFFFFB86B, 0xFF0B1526, 0xFF2B1E0C, 0xFFE6EAF0),
    ),
    RippoAccentPalette.SHADOW_RED to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFFC62828, 0xFFFFFFFF, 0xFFFBE4E4, 0xFF181B20),
        dark = rippoAccentTokens(0xFFFF8A80, 0xFF0B1526, 0xFF3D1D1D, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFFFF8A80, 0xFF0B1526, 0xFF2C1414, 0xFFEAECEF),
    ),
    RippoAccentPalette.BRONZE_BROWN to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFF8A5A2B, 0xFFFFFFFF, 0xFFF2EADD, 0xFF181B20),
        dark = rippoAccentTokens(0xFFD8A76A, 0xFF0B1526, 0xFF33291A, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFFD8A76A, 0xFF0B1526, 0xFF251D12, 0xFFEAECEF),
    ),
    RippoAccentPalette.LOW_KEY_GRAY to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFF4B5563, 0xFFFFFFFF, 0xFFEAEDF1, 0xFF181A1F),
        dark = rippoAccentTokens(0xFFA8B3C2, 0xFF0B1526, 0xFF252D37, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFFA8B3C2, 0xFF0B1526, 0xFF1B2229, 0xFFE6EAF0),
    ),
    RippoAccentPalette.DARK_SLATE to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFF475569, 0xFFFFFFFF, 0xFFE7ECF2, 0xFF181B20),
        dark = rippoAccentTokens(0xFFA6B7C9, 0xFF0B1526, 0xFF26313E, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFFA6B7C9, 0xFF0B1526, 0xFF1C252F, 0xFFEAECEF),
    ),
    RippoAccentPalette.PURE_BLACK_AMOLED to RippoAccentPaletteTokens(
        light = rippoAccentTokens(0xFF111111, 0xFFFFFFFF, 0xFFECECEC, 0xFF181B20),
        dark = rippoAccentTokens(0xFFE8E8E8, 0xFF0B1526, 0xFF2A2A2A, 0xFFE6EAF0),
        amoled = rippoAccentTokens(0xFFE8E8E8, 0xFF0B1526, 0xFF1F1F1F, 0xFFEAECEF),
    ),
)

/** 取某套色板的三主题 token 集合。 */
fun rippoAccentPaletteTokens(palette: RippoAccentPalette): RippoAccentPaletteTokens =
    RIPPO_ACCENT_PALETTE_TOKENS.getValue(palette)

/** 取某套色板在指定已解析主题下的 token。 */
fun rippoAccentTokensFor(
    palette: RippoAccentPalette,
    theme: RippoResolvedTheme,
): RippoAccentTokens = rippoAccentPaletteTokens(palette).forTheme(theme)

/**
 * 按持久化 name 安全解析强调色：接受 id（如 "rippo_blue"）、枚举名（如
 * "RIPPO_BLUE"）或显示名（如 "Rippo 蓝"）。空值 / 未知值返回 null。
 */
fun rippoAccentPaletteOrNull(name: String?): RippoAccentPalette? {
    val raw = name?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val lower = raw.lowercase()
    return RippoAccentPalette.entries.firstOrNull {
        it.id == lower || it.name.lowercase() == lower || it.displayName == raw
    }
}

/** 安全解析强调色（永不抛异常）：未知 / 空值回退到默认Rippo 蓝。 */
fun rippoAccentPaletteByName(name: String?): RippoAccentPalette =
    rippoAccentPaletteOrNull(name) ?: RippoAccentPalette.DEFAULT

// ---------------------------------------------------------------------------
// WCAG 2.1 AA 对比度纯函数（JVM 单测可直接调用）
// ---------------------------------------------------------------------------

/** WCAG 2.1 相对亮度（sRGB 通道先按 0.04045 阈值线性化）。 */
fun rippoRelativeLuminance(color: Color): Double =
    0.2126 * rippoLinearizeChannel(color.red) +
        0.7152 * rippoLinearizeChannel(color.green) +
        0.0722 * rippoLinearizeChannel(color.blue)

private fun rippoLinearizeChannel(channel: Float): Double {
    val c = channel.coerceIn(0f, 1f).toDouble()
    return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

/** WCAG 2.1 对比度，范围 1.0..21.0。 */
fun rippoContrastRatio(foreground: Color, background: Color): Double {
    val a = rippoRelativeLuminance(foreground)
    val b = rippoRelativeLuminance(background)
    return (max(a, b) + 0.05) / (min(a, b) + 0.05)
}

const val RIPPO_AA_NORMAL_TEXT_CONTRAST: Double = 4.5
const val RIPPO_AA_LARGE_TEXT_CONTRAST: Double = 3.0

/** WCAG 2.1 AA：正文 >= 4.5:1，大字号（>= 18pt / 14pt 粗体）>= 3:1。 */
fun rippoMeetsAa(
    foreground: Color,
    background: Color,
    largeText: Boolean = false,
): Boolean = rippoContrastRatio(foreground, background) >=
    if (largeText) RIPPO_AA_LARGE_TEXT_CONTRAST else RIPPO_AA_NORMAL_TEXT_CONTRAST

/**
 * 检查一套色板在 Light / Dark / AMOLED 三主题下的全部关键配对是否通过 WCAG 2.1 AA。
 * 返回空列表 = 全过；否则每条是 "palette/theme/pair: contrast=..." 说明。
 */
fun rippoAccentPaletteAaViolations(palette: RippoAccentPalette): List<String> {
    val violations = mutableListOf<String>()
    RippoResolvedTheme.entries.forEach { theme ->
        val tokens = rippoAccentTokensFor(palette, theme)
        val surface = when (theme) {
            RippoResolvedTheme.LIGHT -> RippoLightThemeTokens.cardSurface
            RippoResolvedTheme.DARK -> RippoDarkThemeTokens.cardSurface
            RippoResolvedTheme.AMOLED -> RippoAmoledThemeTokens.cardSurface
        }
        val canvas = when (theme) {
            RippoResolvedTheme.LIGHT -> RippoLightThemeTokens.canvas
            RippoResolvedTheme.DARK -> RippoDarkThemeTokens.canvas
            RippoResolvedTheme.AMOLED -> RippoAmoledThemeTokens.canvas
        }
        fun requireAa(label: String, fg: Color, bg: Color, largeText: Boolean = false) {
            if (!rippoMeetsAa(fg, bg, largeText)) {
                val ratio = String.format(java.util.Locale.US, "%.2f", rippoContrastRatio(fg, bg))
                violations += "${palette.id}/${theme.name.lowercase()}/$label: contrast=$ratio"
            }
        }
        requireAa("accent/cardSurface", tokens.accent, surface)
        requireAa("onAccent/accent", tokens.onAccent, tokens.accent)
        requireAa("onAccentSoft/accentSoft", tokens.onAccentSoft, tokens.accentSoft)
        requireAa("onTitleBar/titleBar", tokens.onTitleBar, tokens.titleBar)
        // accent 作为大字号文字落在页面画布上也要 >= 3:1。
        requireAa("accent/canvas(large)", tokens.accent, canvas, largeText = true)
    }
    return violations
}

/** 色相角（度，0..360）。用于断言强调色不落入 M3 默认紫的色相区间。 */
fun rippoHueDegrees(color: Color): Float {
    val r = color.red
    val g = color.green
    val b = color.blue
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    if (delta == 0f) return 0f
    val hue = when (maxC) {
        r -> ((g - b) / delta) % 6f
        g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    }
    return ((hue * 60f) + 360f) % 360f
}

/** true 表示色相落在紫 / 品红禁区（240°–320°），即 M3 默认紫泄漏。 */
fun rippoIsPurpleHue(color: Color): Boolean = rippoHueDegrees(color) in 240f..320f

/** 一套色板三主题 accent 的紫色泄漏检查：返回空列表 = 无泄漏。 */
fun rippoAccentPalettePurpleViolations(palette: RippoAccentPalette): List<String> =
    RippoResolvedTheme.entries.mapNotNull { theme ->
        val accent = rippoAccentTokensFor(palette, theme).accent
        if (rippoIsPurpleHue(accent)) {
            "${palette.id}/${theme.name.lowercase()}/accent: hue=${rippoHueDegrees(accent)}"
        } else {
            null
        }
    }

// ---------------------------------------------------------------------------
// 把强调色覆盖写回既有主题 token / M3 ColorScheme
// ---------------------------------------------------------------------------

/**
 * 用选定色板覆盖 [RippoThemeTokens] 的强调色字段（其余语义色不动）。
 * 默认Rippo 蓝覆盖后与现有浅 / 深 / AMOLED token 完全等值。
 */
fun rippoThemeTokensWithAccent(
    tokens: RippoThemeTokens,
    palette: RippoAccentPalette,
): RippoThemeTokens {
    val accent = rippoAccentTokensFor(palette, tokens.resolvedTheme)
    return tokens.copy(accent = accent.accent, accentSoft = accent.accentSoft)
}

/** 用选定色板覆盖 M3 [ColorScheme] 的全部强调色角色（primary/secondary/tertiary 系列）。 */
fun rippoColorSchemeWithAccent(
    scheme: ColorScheme,
    palette: RippoAccentPalette,
    resolvedTheme: RippoResolvedTheme,
): ColorScheme {
    val tokens = rippoAccentTokensFor(palette, resolvedTheme)
    return scheme.copy(
        primary = tokens.accent,
        onPrimary = tokens.onAccent,
        primaryContainer = tokens.accentSoft,
        onPrimaryContainer = tokens.onAccentSoft,
        secondary = tokens.accent,
        onSecondary = tokens.onAccent,
        secondaryContainer = tokens.accentSoft,
        onSecondaryContainer = tokens.onAccentSoft,
        tertiary = tokens.accent,
        onTertiary = tokens.onAccent,
        tertiaryContainer = tokens.accentSoft,
        onTertiaryContainer = tokens.onAccentSoft,
    )
}
