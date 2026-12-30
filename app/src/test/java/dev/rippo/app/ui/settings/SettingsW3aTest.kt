package dev.rippo.app.ui.settings

import android.view.View
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.navigation.toUiDensityMode
import dev.rippo.app.ui.navigation.toUiThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * W3-3a 回归：Share 式 3 组设置首页 + 外观页顶部实时 PostCard 样张。
 * 独立文件，不动 SettingsScreensTest.kt（W3-3b 并行改其 Navigation/Media 两块）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsW3aTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsHome_threeGroupsLiveBadgesAndAllSevenCategoriesReachable() {
        val selected = mutableListOf<SettingsCategory>()
        val prefs = mutableStateOf(
            RippoPreferencesState(
                themeMode = ThemeMode.AMOLED_BLACK,
                densityMode = DensityMode.COMFORTABLE,
                fontScale = 1.2f,
                bottomBarIconOnly = true,
                unwatermarkedOriginalSave = false,
                autoPlayLivePhoto = false,
                defaultVideoSpeed = 1.5f,
            )
        )
        composeRule.setContent {
            RippoTheme {
                SettingsHomeScreen(
                    onBack = {},
                    onSelectCategory = { selected.add(it) },
                    filterSummary = "已配置 12 条屏蔽规则",
                    cacheSizeText = "12 MB",
                    preferences = prefs.value,
                )
            }
        }
        val list = composeRule.onNodeWithTag("settings_home_list")

        // 三组标题：滚到各组首个分类后应已组合在树中（W5D-1 统一后的新标题）。
        list.performScrollToNode(hasTestTag("settings_category_APPEARANCE"))
        composeRule.onNodeWithText("字体与卡片样式").assertExists()
        list.performScrollToNode(hasTestTag("settings_category_FILTER"))
        composeRule.onNodeWithText("内容过滤与屏蔽").assertExists()
        // 过滤徽标精简为「N 条规则」，不挤断左侧标题「内容过滤与屏蔽」。
        composeRule.onNodeWithText("12 条规则").assertIsDisplayed()
        composeRule.onNodeWithText("内容过滤与屏蔽").assertIsDisplayed()
        assertEquals("12 条规则", shortFilterRuleBadge("已配置 12 条屏蔽规则"))
        assertEquals("0 条规则", shortFilterRuleBadge("未配置屏蔽规则"))
        assertEquals("0 条规则", shortFilterRuleBadge(""))
        list.performScrollToNode(hasTestTag("settings_category_ACCOUNT"))
        composeRule.onNodeWithText("账号与安全").assertExists()

        SettingsCategory.entries.forEach { category ->
            val tag = "settings_category_${category.name}"
            list.performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag).assertIsDisplayed()
        }

        // 右侧实时状态值徽标（V6.6 主题模式单源收口到「外观与黑白主题」行）
        list.performScrollToNode(hasTestTag("settings_row_theme_style"))
        composeRule.onNodeWithText("纯黑 ·", substring = true).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("settings_category_APPEARANCE"))
        composeRule.onNodeWithText("舒适 · 120%", substring = true).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("settings_category_NAVIGATION"))
        composeRule.onNodeWithText("3 标签 · 仅图标", substring = true).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("settings_category_MEDIA"))
        composeRule.onNodeWithText("压缩图 · 静态 · 1.5x", substring = true).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("settings_category_DATA_CACHE"))
        composeRule.onNodeWithText("缓存 12 MB", substring = true).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("settings_category_ABOUT"))
        composeRule.onNodeWithText("v0.1.0", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag("settings_category_ABOUT").performClick()
        assertEquals(listOf(SettingsCategory.ABOUT), selected)
    }

    @Test
    fun appearancePreview_isFixedAndReactsToSourceTailAndIconOnlyBar() {
        val prefs = mutableStateOf(
            RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                densityMode = DensityMode.COMPACT,
                showSourceTail = true,
                bottomBarIconOnly = false,
            )
        )
        setAppearanceContent(prefs)

        composeRule.onNodeWithTag("appearance_preview").assertIsDisplayed()
        composeRule.onNodeWithText("来自 Rippo 客户端", substring = true).assertIsDisplayed()
        // V4：样张只保留真实 PostCard，不再画假底栏（避免与真实底栏混淆）。
        composeRule.onNodeWithTag("rippo_bottom_bar").assertDoesNotExist()

        // 关闭来源小尾巴：预览卡片的来源随即消失（预览直接吃当前 preferences）。
        prefs.value = prefs.value.copy(showSourceTail = false)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("来自 Rippo 客户端", substring = true).assertDoesNotExist()

        // 底栏仅图标偏好不再影响样张（仍无假底栏），来源小尾巴仍随偏好显示。
        prefs.value = prefs.value.copy(showSourceTail = true, bottomBarIconOnly = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("来自 Rippo 客户端", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("rippo_bottom_bar").assertDoesNotExist()

        // 切纯黑主题后样张仍在（列表滚动后预览保持固定），外观页不再重复放置「外观与黑白主题」行。
        prefs.value = prefs.value.copy(themeMode = ThemeMode.AMOLED_BLACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("row_open_theme_style").assertDoesNotExist()
        composeRule.onNodeWithTag("appearance_preview").assertIsDisplayed()
    }

    @Test
    fun appearancePreview_bottomBar_doesNotApplyNavigationBarInsets() {
        val prefs = mutableStateOf(
            RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                densityMode = DensityMode.COMPACT,
                bottomBarIconOnly = false,
            )
        )
        var hostView: View? = null
        var density: Density? = null
        setAppearanceContent(prefs) { view, currentDensity ->
            hostView = view
            density = currentDensity
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            val navigationBarPx = with(density!!) { 24.dp.roundToPx() }
            val insets = WindowInsetsCompat.Builder()
                .setInsets(
                    WindowInsetsCompat.Type.navigationBars(),
                    Insets.of(0, 0, 0, navigationBarPx),
                )
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(hostView!!, insets)
        }
        composeRule.waitForIdle()

        // V4：预览不再含假底栏，因此不会吃到导航栏 inset；预览本体仍可见。
        composeRule.onNodeWithTag("rippo_bottom_bar").assertDoesNotExist()
        prefs.value = prefs.value.copy(bottomBarIconOnly = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rippo_bottom_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("appearance_preview").assertIsDisplayed()
    }

    /**
     * 三轴增长断言依赖真实文字排版：Robolectric 默认 LEGACY 图形模式下 ShadowPaint
     * 的 measureText 固定按字符数 1px/字 返回、字体度量恒为 ascent=-28/descent=7，
     * 与 fontSize/fontScale/lineHeight 无关（样张正文恒为单行、行高不随字号变化），
     * 卡片高度不会随字号/行距变化；这不是生产预览的缺陷。此用例改用 NATIVE
     * 图形模式走真实 Skia 文字度量，才能对样张卡片高度做严格增长断言。
     */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun appearancePreview_growsWithFontScaleLineHeightAndDensity() {
        val prefs = mutableStateOf(
            RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                densityMode = DensityMode.COMPACT,
                fontScale = 1.0f,
                lineHeightMultiplier = 1.35f,
            )
        )
        setAppearanceContent(prefs)

        val cardTag = "post_card_appearance_preview"
        fun cardHeight(): Float =
            composeRule.onNodeWithTag(cardTag).fetchSemanticsNode().boundsInRoot.height

        val base = cardHeight()
        assertTrue("样张卡片应有高度", base > 0f)

        prefs.value = prefs.value.copy(fontScale = 1.35f)
        composeRule.waitForIdle()
        val afterFont = cardHeight()
        assertTrue("字号放大应使样张变高：$base -> $afterFont", afterFont > base)

        prefs.value = prefs.value.copy(lineHeightMultiplier = 1.65f)
        composeRule.waitForIdle()
        val afterLineHeight = cardHeight()
        assertTrue(
            "行高放大应使样张变高：$afterFont -> $afterLineHeight",
            afterLineHeight > afterFont,
        )

        prefs.value = prefs.value.copy(densityMode = DensityMode.COMFORTABLE)
        composeRule.waitForIdle()
        val afterDensity = cardHeight()
        assertTrue(
            "舒适密度（更大内边距/字号）应使样张变高：$afterLineHeight -> $afterDensity",
            afterDensity > afterLineHeight,
        )
    }

    private fun setAppearanceContent(
        state: androidx.compose.runtime.MutableState<RippoPreferencesState>,
        onHost: (View, Density) -> Unit = { _, _ -> },
    ) {
        composeRule.setContent {
            val p = state.value
            onHost(LocalView.current, LocalDensity.current)
            // 与生产一致：外层 RippoTheme 按当前偏好设置主题/字号/行高。
            RippoTheme(
                themeMode = p.themeMode.toUiThemeMode(),
                densityMode = p.densityMode.toUiDensityMode(),
                fontScale = p.fontScale,
                lineHeightMultiplier = p.lineHeightMultiplier,
            ) {
                AppearanceSettingsScreen(
                    preferences = p,
                    onThemeModeChange = { state.value = state.value.copy(themeMode = it) },
                    onDensityModeChange = { state.value = state.value.copy(densityMode = it) },
                    onFontScaleChange = { state.value = state.value.copy(fontScale = it) },
                    onLineHeightChange = { state.value = state.value.copy(lineHeightMultiplier = it) },
                    onShowAbsoluteTimeChange = { state.value = state.value.copy(showAbsoluteTime = it) },
                    onShowSourceTailChange = { state.value = state.value.copy(showSourceTail = it) },
                    onBack = {},
                )
            }
        }
    }
}
