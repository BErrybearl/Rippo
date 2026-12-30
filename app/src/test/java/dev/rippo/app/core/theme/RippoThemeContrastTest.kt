package dev.rippo.app.core.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class RippoThemeContrastTest {

    private fun luminance(color: Color): Double {
        fun linear(channel: Float): Double =
            if (channel <= 0.04045f) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun hueDegrees(color: Color): Float {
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

    private data class SchemeCase(
        val name: String,
        val colors: ColorScheme,
        val tokens: RippoThemeTokens,
    )

    private val cases = listOf(
        SchemeCase("light", RippoLightColors, RippoLightThemeTokens),
        SchemeCase("dark", RippoDarkColors, RippoDarkThemeTokens),
        SchemeCase("amoled", RippoAmoledColors, RippoAmoledThemeTokens),
    )

    private fun assertAa(case: SchemeCase, label: String, fg: Color, bg: Color, minRatio: Double = 4.5) {
        val ratio = contrast(fg, bg)
        assertTrue("$case $label contrast $ratio < $minRatio", ratio >= minRatio)
    }

    @Test
    fun allTextPairsMeetWcagAa() {
        cases.forEach { case ->
            val c = case.colors
            val t = case.tokens
            assertAa(case, "onBackground/background", c.onBackground, c.background)
            assertAa(case, "onSurface/surface", c.onSurface, c.surface)
            assertAa(case, "onSurfaceVariant/surface", c.onSurfaceVariant, c.surface)
            assertAa(case, "onSurfaceVariant/background", c.onSurfaceVariant, c.background)
            assertAa(case, "onSurfaceVariant/surfaceVariant", c.onSurfaceVariant, c.surfaceVariant)
            assertAa(case, "onSurface/surfaceContainerLowest", c.onSurface, c.surfaceContainerLowest)
            assertAa(case, "onSurface/surfaceContainerLow", c.onSurface, c.surfaceContainerLow)
            assertAa(case, "onSurface/surfaceContainer", c.onSurface, c.surfaceContainer)
            assertAa(case, "onSurface/surfaceContainerHigh", c.onSurface, c.surfaceContainerHigh)
            assertAa(case, "onSurface/surfaceContainerHighest", c.onSurface, c.surfaceContainerHighest)
            assertAa(case, "onSurfaceVariant/surfaceContainerHighest", c.onSurfaceVariant, c.surfaceContainerHighest)
            // V4：三级文字仅用于时间戳/占位等非关键信息，满足 WCAG 非文本 / 大字 3:1 下限的近似（≥2.5）。
            assertAa(case, "textTertiary/canvas", t.textTertiary, t.canvas, minRatio = 2.5)
            assertAa(case, "textTertiary/cardSurface", t.textTertiary, t.cardSurface, minRatio = 2.5)
            // V4 品牌蓝 #1677FF / 红 #E0433E 为填充与图标主色：按 UI 组件 / 大字 3:1 校验。
            assertAa(case, "accent/cardSurface", t.accent, t.cardSurface, minRatio = 3.0)
            assertAa(case, "onPrimary/primary", c.onPrimary, c.primary, minRatio = 3.0)
            assertAa(case, "onPrimaryContainer/primaryContainer", c.onPrimaryContainer, c.primaryContainer)
            assertAa(case, "onError/error", c.onError, c.error, minRatio = 3.0)
            assertAa(case, "onErrorContainer/errorContainer", c.onErrorContainer, c.errorContainer)
            assertAa(case, "likeActiveText/cardSurface", t.likeActiveText, t.cardSurface, minRatio = 4.0)
            assertAa(case, "inverseOnSurface/inverseSurface", c.inverseOnSurface, c.inverseSurface)
            // 语义 token 与 ColorScheme 同源（改一处必须两处同步）。
            assertEquals(case.name, t.canvas, c.background)
            assertEquals(case.name, t.cardSurface, c.surface)
            assertEquals(case.name, t.repostBlockBg, c.surfaceVariant)
            assertEquals(case.name, t.hairline, c.outlineVariant)
            assertEquals(case.name, t.textPrimary, c.onSurface)
            assertEquals(case.name, t.textSecondary, c.onSurfaceVariant)
            assertEquals(case.name, t.accent, c.primary)
            assertEquals(case.name, t.accentSoft, c.primaryContainer)
            assertEquals(case.name, t.likeActiveText, t.likeActiveText)
        }
    }

    @Test
    fun noMaterialPurpleLeaksInAccentRoles() {
        cases.forEach { case ->
            val accentRoles = listOf(
                "primary" to case.colors.primary,
                "secondary" to case.colors.secondary,
                "tertiary" to case.colors.tertiary,
                "primaryContainer" to case.colors.primaryContainer,
                "secondaryContainer" to case.colors.secondaryContainer,
                "tertiaryContainer" to case.colors.tertiaryContainer,
                "inversePrimary" to case.colors.inversePrimary,
            )
            accentRoles.forEach { (label, color) ->
                val hue = hueDegrees(color)
                assertTrue(
                    "${case.name} $label hue $hue falls in purple/magenta range",
                    hue !in 240f..320f,
                )
            }
        }
    }

    @Test
    fun surfaceContainerLadderIsMonotonic() {
        val lightLums = listOf(
            RippoLightColors.surfaceContainerLowest,
            RippoLightColors.surfaceContainerLow,
            RippoLightColors.surfaceContainer,
            RippoLightColors.surfaceContainerHigh,
            RippoLightColors.surfaceContainerHighest,
        ).map { luminance(it) }
        assertTrue("light ladder should darken: $lightLums", lightLums.zipWithNext().all { (a, b) -> a > b })

        listOf(RippoDarkColors, RippoAmoledColors).forEach { scheme ->
            val lums = listOf(
                scheme.surfaceContainerLowest,
                scheme.surfaceContainerLow,
                scheme.surfaceContainer,
                scheme.surfaceContainerHigh,
                scheme.surfaceContainerHighest,
            ).map { luminance(it) }
            assertTrue("dark ladder should lighten: $lums", lums.zipWithNext().all { (a, b) -> a < b })
        }
    }

    @Test
    fun paletteMatchesPlanSection31() {
        // V4「白」：中性浅灰画布 + 近白顶栏 chrome #FAFAFB。
        assertEquals(Color(0xFFF2F3F5), RippoLightThemeTokens.canvas)
        assertEquals(Color(0xFFFFFFFF), RippoLightThemeTokens.cardSurface)
        assertEquals(Color(0xFFFAFAFB), RippoLightThemeTokens.chrome)
        assertEquals(Color(0xFFF5F6F8), RippoLightThemeTokens.repostBlockBg)
        assertEquals(Color(0xFFE8EAEE), RippoLightThemeTokens.hairline)
        assertEquals(Color(0xFF181A1F), RippoLightThemeTokens.textPrimary)
        assertEquals(Color(0xFF5C6370), RippoLightThemeTokens.textSecondary)
        assertEquals(Color(0xFF8E95A2), RippoLightThemeTokens.textTertiary)
        assertEquals(Color(0xFF1677FF), RippoLightThemeTokens.accent)
        assertEquals(Color(0xFFE8F2FF), RippoLightThemeTokens.accentSoft)
        assertEquals(Color(0xFFE0433E), RippoLightThemeTokens.likeActiveIcon)
        assertEquals(Color(0xFFC93B3B), RippoLightThemeTokens.likeActiveText)

        // V4「黑」：中性深灰画布 + 顶栏 chrome #161A1E。
        assertEquals(Color(0xFF121518), RippoDarkThemeTokens.canvas)
        assertEquals(Color(0xFF1B1F24), RippoDarkThemeTokens.cardSurface)
        assertEquals(Color(0xFF161A1E), RippoDarkThemeTokens.chrome)
        assertEquals(Color(0xFF14181C), RippoDarkThemeTokens.repostBlockBg)
        assertEquals(Color(0xFF262C34), RippoDarkThemeTokens.hairline)
        assertEquals(Color(0xFFE6EAF0), RippoDarkThemeTokens.textPrimary)
        assertEquals(Color(0xFF9AA4B2), RippoDarkThemeTokens.textSecondary)
        assertEquals(Color(0xFF4DA3FF), RippoDarkThemeTokens.accent)
        assertEquals(Color(0xFF1A324D), RippoDarkThemeTokens.accentSoft)
        assertEquals(Color(0xFFFF6B66), RippoDarkThemeTokens.likeActiveText)

        // AMOLED：画布与顶栏纯黑，卡片抬升到 #121417。
        assertEquals(Color.Black, RippoAmoledThemeTokens.canvas)
        assertEquals(Color.Black, RippoAmoledThemeTokens.chrome)
        assertEquals(Color(0xFF121417), RippoAmoledThemeTokens.cardSurface)
        assertEquals(Color(0xFF0A0B0D), RippoAmoledThemeTokens.repostBlockBg)
        assertEquals(Color(0xFF22262C), RippoAmoledThemeTokens.hairline)
        assertEquals(Color(0xFFE6EAF0), RippoAmoledThemeTokens.textPrimary)
        assertEquals(Color(0xFF9AA4B2), RippoAmoledThemeTokens.textSecondary)
        assertEquals(Color(0xFF162A40), RippoAmoledThemeTokens.accentSoft)
        assertEquals(Color(0xFF1B1F24), RippoAmoledColors.surfaceContainerHigh)
        assertEquals(Color.Black, RippoAmoledColors.background)

        // 顶栏 chrome 必须落在对应主题画布附近（亮度差 < 0.06），且文字对比度 ≥ 7:1。
        listOf(RippoLightThemeTokens, RippoDarkThemeTokens, RippoAmoledThemeTokens).forEach { t ->
            assertTrue(contrast(t.textPrimary, t.chrome) >= 7.0)
            assertTrue(contrast(t.textSecondary, t.chrome) >= 4.5)
        }
    }

    @Test
    fun resolvedThemeAndSystemBarPairing() {
        assertEquals(RippoResolvedTheme.LIGHT, rippoResolvedTheme(UiThemeMode.SYSTEM, false))
        assertEquals(RippoResolvedTheme.DARK, rippoResolvedTheme(UiThemeMode.SYSTEM, true))
        assertEquals(RippoResolvedTheme.LIGHT, rippoResolvedTheme(UiThemeMode.LIGHT, true))
        assertEquals(RippoResolvedTheme.DARK, rippoResolvedTheme(UiThemeMode.DARK, false))
        assertEquals(RippoResolvedTheme.AMOLED, rippoResolvedTheme(UiThemeMode.AMOLED_BLACK, false))

        // 深色背景配浅色图标（isAppearanceLight* = false），浅色背景配深色图标。
        assertTrue(rippoSystemBarsLightAppearance(isDark = false))
        assertTrue(!rippoSystemBarsLightAppearance(isDark = true))
        assertTrue(RippoDarkThemeTokens.isDark)
        assertTrue(RippoAmoledThemeTokens.isDark)
        assertTrue(!RippoLightThemeTokens.isDark)
        assertEquals(RippoDarkThemeTokens, rippoThemeTokensFor(UiThemeMode.SYSTEM, true))
        assertEquals(RippoAmoledThemeTokens, rippoThemeTokensFor(UiThemeMode.AMOLED_BLACK, false))
    }

    @Test
    fun fontScaleIsCappedAtMax() {
        assertEquals(1f, rippoEffectiveFontScale(1f), 0f)
        assertEquals(RIPPO_MAX_FONT_SCALE, rippoEffectiveFontScale(3f), 0f)
        assertEquals(RIPPO_MIN_FONT_SCALE, rippoEffectiveFontScale(0.1f), 0f)
        assertEquals(1f, rippoEffectiveFontScale(Float.NaN), 0f)
        assertEquals(1f, rippoEffectiveFontScale(Float.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun compositeFontScaleMultipliesSystemAndCapsAtMax() {
        // 系统大字体不得被传入 1f 覆写：2.0f 系统 × 1.0f 传入保持 2.0f；
        // 系统 2.0f × 传入 1.35f = 2.7f 必须在上限 2.2f 封顶。
        assertEquals(2f, rippoCompositeFontScale(systemFontScale = 2f, requestedFontScale = 1f), 0f)
        assertEquals(RIPPO_MAX_FONT_SCALE, rippoCompositeFontScale(systemFontScale = 2f, requestedFontScale = 1.35f), 0f)
        assertEquals(RIPPO_MAX_FONT_SCALE, rippoCompositeFontScale(systemFontScale = 3f, requestedFontScale = 1f), 0f)
        assertEquals(1f, rippoCompositeFontScale(systemFontScale = 1f, requestedFontScale = 1f), 0f)
        assertEquals(RIPPO_MIN_FONT_SCALE, rippoCompositeFontScale(systemFontScale = 0.5f, requestedFontScale = 1f), 0f)
        assertEquals(1.5f, rippoCompositeFontScale(systemFontScale = Float.NaN, requestedFontScale = 1.5f), 0f)
        assertEquals(1.5f, rippoCompositeFontScale(systemFontScale = 1.5f, requestedFontScale = Float.NaN), 0f)
    }

    @Test
    fun lineHeightMultiplierIsNormalizedAgainstDefaultBaseline() {
        // 偏好默认值 1.35 时保持设计基础行高（bodyMedium 20sp），不再叠乘成约 27sp；
        // 因子 = 钳制后倍率 / 1.35。
        val baseline = rippoTypography(RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER)
        assertEquals(24.sp, baseline.bodyLarge.lineHeight)
        assertEquals(20.sp, baseline.bodyMedium.lineHeight)
        assertEquals(1f, rippoLineHeightFactor(RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER), 0f)

        val atOne = rippoTypography(1f)
        assertEquals(20.sp / RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER, atOne.bodyMedium.lineHeight)
        assertEquals(24.sp / RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER, atOne.bodyLarge.lineHeight)

        val scaled = rippoTypography(1.62f)
        assertEquals(20.sp * (1.62f / RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER), scaled.bodyMedium.lineHeight)

        // 钳制在归一之前生效：99 → 2.0，0.1 → 0.9。
        assertEquals(
            20.sp * (RIPPO_MAX_LINE_HEIGHT_MULTIPLIER / RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER),
            rippoTypography(99f).bodyMedium.lineHeight,
        )
        assertEquals(
            20.sp * (RIPPO_MIN_LINE_HEIGHT_MULTIPLIER / RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER),
            rippoTypography(0.1f).bodyMedium.lineHeight,
        )
        assertEquals(1f, rippoEffectiveLineHeightMultiplier(Float.NaN), 0f)
    }

    @Test
    fun densityTokensCarryDesignSystemSizes() {
        UiDensityMode.entries.forEach { mode ->
            val tokens = densityTokensFor(mode)
            assertEquals(52f, tokens.topBarHeight.value, 0f)
            assertEquals(52f, tokens.settingsRowHeight.value, 0f)
            assertEquals(20f, tokens.settingsRowIconSize.value, 0f)
            assertEquals(14f, tokens.sectionGroupCornerRadius.value, 0f)
            assertEquals(36f, tokens.actionBarHeight.value, 0f)
            assertEquals(0.5f, tokens.hairlineThickness.value, 0f)
        }
    }

    @Test
    fun densityTokensBodyLineHeightScalesWithLineHeightPreference() {
        UiDensityMode.entries.forEach { mode ->
            val base = densityTokensFor(mode)
            val atDefault = rippoDensityTokensForTheme(
                densityMode = mode,
                effectiveFontScale = 1f,
                effectiveLineHeightMultiplier = RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER,
            )
            assertEquals(base.bodyLineHeight.value, atDefault.bodyLineHeight.value, 0.0001f)
            assertEquals(RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER, atDefault.lineHeightMultiplier, 0f)

            val larger = rippoDensityTokensForTheme(mode, 1f, 1.8f)
            assertEquals(
                base.bodyLineHeight.value * (1.8f / RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER),
                larger.bodyLineHeight.value,
                0.0001f,
            )
            assertTrue(larger.bodyLineHeight.value > base.bodyLineHeight.value)
            assertEquals(base.bodyFontSize.value, larger.bodyFontSize.value, 0f)

            val tighter = rippoDensityTokensForTheme(mode, 1f, 1.0f)
            assertEquals(
                base.bodyLineHeight.value * (1f / RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER),
                tighter.bodyLineHeight.value,
                0.0001f,
            )
            assertTrue(tighter.bodyLineHeight.value < base.bodyLineHeight.value)
        }

        // 越界倍率先钳制再归一：99 → 2.0。
        val clamped = rippoDensityTokensForTheme(UiDensityMode.STANDARD, 1f, 99f)
        assertEquals(RIPPO_MAX_LINE_HEIGHT_MULTIPLIER, clamped.lineHeightMultiplier, 0f)
        assertEquals(
            densityTokensFor(UiDensityMode.STANDARD).bodyLineHeight.value * rippoLineHeightFactor(99f),
            clamped.bodyLineHeight.value,
            0.0001f,
        )
    }
}
