package dev.rippo.app

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SwitchColors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.designsystem.RippoNavRow
import dev.rippo.app.core.designsystem.RippoSegmentedRow
import dev.rippo.app.core.designsystem.RippoSettingsRowMinHeight
import dev.rippo.app.core.designsystem.RippoSettingsRowSubtitleMinHeight
import dev.rippo.app.core.designsystem.RippoSettingsSubtitleFontSize
import dev.rippo.app.core.designsystem.RippoSettingsTitleFontSize
import dev.rippo.app.core.designsystem.RippoSliderRow
import dev.rippo.app.core.designsystem.RippoToggleRow
import dev.rippo.app.core.designsystem.rippoSettingsSwitchColors
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.RippoAccentPalette
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.core.theme.RippoThemeTokens
import dev.rippo.app.ui.settings.SettingsNavRow
import dev.rippo.app.ui.settings.SettingsRowMinHeight
import dev.rippo.app.ui.settings.SettingsRowSubtitleMinHeight
import dev.rippo.app.ui.settings.SettingsSubtitleFontSize
import dev.rippo.app.ui.settings.SettingsTitleFontSize
import dev.rippo.app.ui.settings.SettingsToggleRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * R2-1：设置行统一视觉标准回归（真实 Compose 渲染 + 主题令牌，不做源码字符串断言）。
 * 标准：单行 56dp / 带副标题 60dp；标题 15sp / 副标题 13sp；开关使用 V4 主题化 Switch 配色；
 * RippoNavRow/RippoToggleRow/RippoSegmentedRow/RippoSliderRow 与设置页旧 API 共用同一实现。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsRowUnifyTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun navRow_usesUnifiedHeightsTypography_andKeepsClickBehavior() {
        var clicks = 0
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                Column {
                    RippoNavRow(
                        title = "单行导航",
                        modifier = Modifier.testTag("nav_single"),
                        onClick = { clicks++ },
                    )
                    RippoNavRow(
                        title = "带副标题导航",
                        subtitle = "副标题说明",
                        value = "实时值",
                        modifier = Modifier.testTag("nav_subtitle"),
                        onClick = { clicks++ },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("nav_single").assertHeightIsEqualTo(56.dp)
        // Robolectric 虚拟字体度量比 lineHeight 高，副标题行实际由文字撑高；60dp 是最小行高。
        composeRule.onNodeWithTag("nav_subtitle").assertHeightIsAtLeast(60.dp)
        composeRule.onNodeWithText("实时值").assertIsDisplayed()

        assertEquals(15f, fontSizeSp("单行导航"), 0.01f)
        assertEquals(13f, fontSizeSp("副标题说明"), 0.01f)
        assertEquals(21f, lineHeightSp("单行导航"), 0.01f)
        assertEquals(18f, lineHeightSp("副标题说明"), 0.01f)

        composeRule.onNodeWithTag("nav_single").performClick()
        assertEquals(1, clicks)
        composeRule.onNodeWithText("带副标题导航").performClick()
        assertEquals(2, clicks)
    }

    @Test
    fun toggleRow_usesUnifiedHeights_andV4ThemeSwitchColors() {
        var checked by mutableStateOf(false)
        var lightTokens: RippoThemeTokens? = null
        var lightColors: SwitchColors? = null
        var accentTokens: RippoThemeTokens? = null
        var accentColors: SwitchColors? = null
        var darkTokens: RippoThemeTokens? = null
        var darkColors: SwitchColors? = null

        composeRule.setContent {
            Column {
                RippoTheme(themeMode = UiThemeMode.LIGHT) {
                    lightTokens = LocalRippoThemeTokens.current
                    lightColors = rippoSettingsSwitchColors()
                    RippoToggleRow(
                        title = "单行开关",
                        checked = checked,
                        onCheckedChange = { checked = it },
                        modifier = Modifier.testTag("toggle_single"),
                        switchTestTag = "toggle_switch",
                    )
                    RippoToggleRow(
                        title = "带副标题开关",
                        subtitle = "开关副标题",
                        checked = true,
                        onCheckedChange = {},
                        modifier = Modifier.testTag("toggle_subtitle"),
                    )
                }
                RippoTheme(
                    themeMode = UiThemeMode.LIGHT,
                    accentPalette = RippoAccentPalette.BRONZE_BROWN,
                ) {
                    accentTokens = LocalRippoThemeTokens.current
                    accentColors = rippoSettingsSwitchColors()
                }
                RippoTheme(themeMode = UiThemeMode.DARK) {
                    darkTokens = LocalRippoThemeTokens.current
                    darkColors = rippoSettingsSwitchColors()
                }
            }
        }

        composeRule.onNodeWithTag("toggle_single").assertHeightIsEqualTo(56.dp)
        composeRule.onNodeWithTag("toggle_subtitle").assertHeightIsAtLeast(60.dp)
        assertEquals(15f, fontSizeSp("单行开关"), 0.01f)
        assertEquals(15f, fontSizeSp("带副标题开关"), 0.01f)
        assertEquals(13f, fontSizeSp("开关副标题"), 0.01f)

        val tokens = requireNotNull(lightTokens)
        val colors = requireNotNull(lightColors)
        assertEquals("开启轨道应为主题强调色", tokens.accent, colors.checkedTrackColor)
        assertEquals("浅色开启态缩略图应为白色", Color.White, colors.checkedThumbColor)
        assertEquals("关闭轨道应为 surfaceHigh", tokens.surfaceHigh, colors.uncheckedTrackColor)
        assertEquals("关闭描边应为 outline", tokens.outline, colors.uncheckedBorderColor)
        assertEquals("关闭缩略图应为 textSecondary", tokens.textSecondary, colors.uncheckedThumbColor)
        assertNotEquals("不得回退到 M3 默认紫色", Color(0xFF6750A4), colors.checkedTrackColor)

        val accentPaletteTokens = requireNotNull(accentTokens)
        val accentPaletteColors = requireNotNull(accentColors)
        assertEquals(accentPaletteTokens.accent, accentPaletteColors.checkedTrackColor)
        assertNotEquals("换强调色板后开关轨道应跟随", tokens.accent, accentPaletteColors.checkedTrackColor)

        val darkThemeTokens = requireNotNull(darkTokens)
        val darkSwitchColors = requireNotNull(darkColors)
        assertEquals("深色开启态缩略图应为深墨色", Color(0xFF0B1526), darkSwitchColors.checkedThumbColor)
        assertEquals(darkThemeTokens.accent, darkSwitchColors.checkedTrackColor)
        assertEquals(darkThemeTokens.surfaceHigh, darkSwitchColors.uncheckedTrackColor)

        composeRule.onNodeWithTag("toggle_single").performClick()
        assertTrue(checked)
        composeRule.onNodeWithTag("toggle_switch").performClick()
        assertFalse(checked)
    }

    @Test
    fun legacySettingsRows_delegateToUnifiedStandard_andPreserveSignatures() {
        var navClicks = 0
        var checked by mutableStateOf(false)
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                Column {
                    SettingsNavRow(
                        title = "旧导航单行",
                        modifier = Modifier.testTag("legacy_nav_single"),
                        onClick = { navClicks++ },
                    )
                    SettingsNavRow(
                        title = "旧导航带副标题",
                        subtitle = "旧副标题",
                        value = "旧值",
                        showChevron = false,
                        modifier = Modifier.testTag("legacy_nav_subtitle"),
                        onClick = { navClicks++ },
                    )
                    SettingsToggleRow(
                        title = "旧开关单行",
                        checked = false,
                        onCheckedChange = {},
                        modifier = Modifier.testTag("legacy_toggle_single"),
                    )
                    SettingsToggleRow(
                        title = "旧开关带副标题",
                        subtitle = "旧开关副标题",
                        checked = checked,
                        onCheckedChange = { checked = it },
                        modifier = Modifier.testTag("legacy_toggle"),
                        switchTestTag = "legacy_switch",
                    )
                }
            }
        }

        // 旧常量仍是统一标准，未迁移页面读取到的值不会漂移。
        assertEquals(RippoSettingsRowMinHeight, SettingsRowMinHeight)
        assertEquals(RippoSettingsRowSubtitleMinHeight, SettingsRowSubtitleMinHeight)
        assertEquals(RippoSettingsTitleFontSize, SettingsTitleFontSize)
        assertEquals(RippoSettingsSubtitleFontSize, SettingsSubtitleFontSize)
        assertEquals(56.dp, SettingsRowMinHeight)
        assertEquals(60.dp, SettingsRowSubtitleMinHeight)
        assertEquals(15.sp, SettingsTitleFontSize)
        assertEquals(13.sp, SettingsSubtitleFontSize)

        composeRule.onNodeWithTag("legacy_nav_single").assertHeightIsEqualTo(56.dp)
        composeRule.onNodeWithTag("legacy_nav_subtitle").assertHeightIsAtLeast(60.dp)
        composeRule.onNodeWithTag("legacy_toggle_single").assertHeightIsEqualTo(56.dp)
        composeRule.onNodeWithTag("legacy_toggle").assertHeightIsAtLeast(60.dp)
        composeRule.onNodeWithText("旧值").assertIsDisplayed()

        assertEquals(15f, fontSizeSp("旧导航单行"), 0.01f)
        assertEquals(15f, fontSizeSp("旧导航带副标题"), 0.01f)
        assertEquals(13f, fontSizeSp("旧副标题"), 0.01f)
        assertEquals(15f, fontSizeSp("旧开关单行"), 0.01f)
        assertEquals(15f, fontSizeSp("旧开关带副标题"), 0.01f)
        assertEquals(13f, fontSizeSp("旧开关副标题"), 0.01f)

        composeRule.onNodeWithTag("legacy_nav_single").performClick()
        assertEquals(1, navClicks)
        composeRule.onNodeWithTag("legacy_nav_subtitle").performClick()
        assertEquals(2, navClicks)
        composeRule.onNodeWithTag("legacy_toggle").performClick()
        assertTrue(checked)
        composeRule.onNodeWithTag("legacy_switch").performClick()
        assertFalse(checked)
    }

    @Test
    fun segmentedAndSliderRows_shareUnifiedTitleAndValueStyle() {
        var selected by mutableIntStateOf(0)
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                Column {
                    RippoSegmentedRow(
                        title = "分段标题",
                        options = listOf("紧凑", "标准"),
                        selectedIndex = selected,
                        onSelect = { selected = it },
                        modifier = Modifier.testTag("seg_row"),
                    )
                    RippoSliderRow(
                        title = "滑杆标题",
                        value = 0.5f,
                        onValueChange = {},
                        valueText = "50%",
                        modifier = Modifier.testTag("slider_row"),
                    )
                }
            }
        }

        composeRule.onNodeWithTag("seg_row").assertHeightIsEqualTo(56.dp)
        composeRule.onNodeWithTag("slider_row").assertHeightIsAtLeast(56.dp)
        assertEquals(15f, fontSizeSp("分段标题"), 0.01f)
        assertEquals(21f, lineHeightSp("分段标题"), 0.01f)
        assertEquals(15f, fontSizeSp("滑杆标题"), 0.01f)
        assertEquals(21f, lineHeightSp("滑杆标题"), 0.01f)
        assertEquals(13f, fontSizeSp("50%"), 0.01f)
        assertEquals(18f, lineHeightSp("50%"), 0.01f)

        composeRule.onNodeWithText("标准").performClick()
        assertEquals(1, selected)
    }

    private fun textStyleOf(text: String): TextStyle {
        val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val gotLayout = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        assertTrue("Expected text layout result for '$text'", gotLayout == true && results.isNotEmpty())
        return results.first().layoutInput.style
    }

    private fun fontSizeSp(text: String): Float = textStyleOf(text).fontSize.value

    private fun lineHeightSp(text: String): Float = textStyleOf(text).lineHeight.value
}
