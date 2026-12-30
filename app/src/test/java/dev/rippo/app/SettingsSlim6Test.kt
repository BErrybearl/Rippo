package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.ui.settings.AccountSettingsItem
import dev.rippo.app.ui.settings.AccountSettingsScreen
import dev.rippo.app.ui.settings.AppearanceSettingsScreen
import dev.rippo.app.ui.settings.HomeTabReselectAction
import dev.rippo.app.ui.settings.MediaAndDataSettingsScreen
import dev.rippo.app.ui.settings.NavigationSettingsScreen
import dev.rippo.app.ui.settings.ReadingHabitsScreen
import dev.rippo.app.ui.settings.ReadingHabitsUiState
import dev.rippo.app.ui.settings.SettingsCategory
import dev.rippo.app.ui.settings.SettingsHomeScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * R2-5：设置中心瘦身与外观页组件收口回归（真实 Compose 渲染 + 行为断言）：
 * ① 首页 6 大类 + 2 辅助组按序呈现、9 个入口可滚动可点击、徽标干净；
 * ② 外观页删除 7 个私有重复组件并接入统一设置行/滑杆/弹窗，保留实时预览与 accentPalette；
 * ③ 首页 Tab 单击/双击行为归导航页，视频播放组归媒体页（阅读习惯不再承载）；
 * ④ 账号页单账号不再重复渲染账号行，副标题精简，「检测并刷新」文案生效。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsSlim6Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val expectedGroups: List<Pair<String, List<SettingsCategory>>> = listOf(
        "账号与安全" to listOf(SettingsCategory.ACCOUNT),
        "外观与排版" to listOf(SettingsCategory.APPEARANCE),
        "导航与手势" to listOf(SettingsCategory.NAVIGATION, SettingsCategory.BASIC),
        "信息流与互动" to listOf(SettingsCategory.READING),
        "媒体与浏览" to listOf(SettingsCategory.MEDIA),
        "过滤与净化" to listOf(SettingsCategory.FILTER),
        "数据与缓存" to listOf(SettingsCategory.DATA_CACHE),
        "关于" to listOf(SettingsCategory.ABOUT),
    )

    @Test
    fun settingsHome_rendersSixPrimaryGroupsAndTwoAuxiliaryGroupsInOrder() {
        val selected = mutableListOf<SettingsCategory>()
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                SettingsHomeScreen(
                    onBack = {},
                    onSelectCategory = { selected += it },
                    accountSummary = "已登录 · 测试账号",
                    filterSummary = "已配置 12 条屏蔽规则",
                    cacheSizeText = "12 MB",
                    preferences = RippoPreferencesState(),
                )
            }
        }

        val list = composeRule.onNodeWithTag("settings_home_list")
        expectedGroups.forEachIndexed { index, (title, categories) ->
            // 每个分组是一个 LazyColumn item：按下标滚动即可验证分组先后顺序。
            list.performScrollToIndex(index)
            composeRule.onNodeWithText(title).assertIsDisplayed()
            categories.forEach { category ->
                composeRule.onNodeWithTag("settings_category_${category.name}").assertExists()
            }
            composeRule.onAllNodesWithText("左右").assertCountEquals(0)
            composeRule.onAllNodesWithText("阅读 · 视频 · 互动").assertCountEquals(0)
        }

        // 外观分组保留主题风格快捷行，命名统一为「字体与卡片样式」。
        list.performScrollToIndex(1)
        composeRule.onNodeWithTag("settings_category_APPEARANCE").assertTextContains("字体与卡片样式")
        composeRule.onNodeWithTag("settings_row_theme_style").assertIsDisplayed()

        // 基本设置徽标不再使用无信息量的「左右」，改为「双向返回」。
        list.performScrollToIndex(2)
        composeRule.onNodeWithText("双向返回").assertIsDisplayed()
        // 单行导航行保持统一 56dp 最小行高。
        composeRule.onNodeWithTag("settings_category_BASIC").assertHeightIsEqualTo(56.dp)

        // 9 个入口均可滚动到并点击回调；顺序与 6+2 分组一致。
        val expectedOrder = expectedGroups.flatMap { it.second }
        assertEquals(9, expectedOrder.size)
        expectedOrder.forEach { category ->
            val tag = "settings_category_${category.name}"
            list.performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag).assertIsDisplayed().performClick()
        }
        assertEquals(expectedOrder, selected)
    }

    @Test
    fun settingsHome_badges_reflectPreferencesWithoutMeaninglessCopy() {
        var prefs by mutableStateOf(RippoPreferencesState())
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                SettingsHomeScreen(
                    onBack = {},
                    onSelectCategory = {},
                    preferences = prefs,
                )
            }
        }

        val list = composeRule.onNodeWithTag("settings_home_list")
        list.performScrollToNode(hasTestTag("settings_category_BASIC"))
        composeRule.onNodeWithText("双向返回").assertIsDisplayed()
        composeRule.onAllNodesWithText("左右").assertCountEquals(0)

        // 信息流与互动徽标不再堆砌「阅读 · 视频 · 互动」，而随真实偏好显示。
        list.performScrollToNode(hasTestTag("settings_category_READING"))
        composeRule.onAllNodesWithText("阅读 · 视频 · 互动").assertCountEquals(0)
        prefs = prefs.copy(likeByLongPress = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("长按赞").assertIsDisplayed()
        prefs = prefs.copy(likeByLongPress = false, quickRepostEnabled = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("快转").assertIsDisplayed()
        prefs = prefs.copy(quickRepostEnabled = false, detailTabSwipeEnabled = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Tab 横滑").assertIsDisplayed()

        list.performScrollToNode(hasTestTag("settings_category_BASIC"))
        prefs = prefs.copy(predictiveBackEnabled = false)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("已禁用").assertIsDisplayed()
        prefs = prefs.copy(predictiveBackEnabled = true, predictiveBackDirection = "RIGHT")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("向右").assertIsDisplayed()
    }

    @Test
    fun appearanceSettings_dropsPrivateDuplicateRows_andUsesUnifiedRowsWithLivePreview() {
        // 7 个私有重复组件必须已从文件类中消失（真实字节码反射，不做源码字符串断言）。
        val fileClass = Class.forName("dev.rippo.app.ui.settings.AppearanceSettingsScreenKt")
        val methodNames = fileClass.declaredMethods.map { it.name }.toSet()
        listOf(
            "AppearanceSectionCard",
            "AppearanceRowDivider",
            "AppearanceSliderRow",
            "AppearanceChoiceRow",
            "AppearanceNavRow",
            "AppearanceToggleRow",
            "AppearanceSingleChoiceDialog",
        ).forEach { legacy ->
            assertTrue("旧私有组件 $legacy 应已删除", legacy !in methodNames)
        }
        assertTrue("实时预览必须保留", "AppearanceLivePreview" in methodNames)

        var prefs by mutableStateOf(RippoPreferencesState())
        var ipPos by mutableStateOf(IpLocationPosition.HEADER_SUBLINE)
        val avatarChanges = mutableListOf<String>()
        val densityChanges = mutableListOf<DensityMode>()
        val ipChanges = mutableListOf<IpLocationPosition>()
        var absoluteChanged: Boolean? = null

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                AppearanceSettingsScreen(
                    preferences = prefs,
                    onDensityModeChange = {
                        densityChanges += it
                        prefs = prefs.copy(densityMode = it)
                    },
                    onFontScaleChange = {},
                    onLineHeightChange = {},
                    onShowAbsoluteTimeChange = { absoluteChanged = it },
                    onShowSourceTailChange = {},
                    onBack = {},
                    onPostAvatarStyleChange = {
                        avatarChanges += it
                        prefs = prefs.copy(postAvatarStyle = it)
                    },
                    ipLocationPosition = ipPos,
                    onIpLocationPositionChange = {
                        ipChanges += it
                        ipPos = it
                    },
                )
            }
        }

        composeRule.onNodeWithTag("appearance_preview").assertIsDisplayed()
        composeRule.onNodeWithText("字体与卡片样式").assertIsDisplayed()

        val list = composeRule.onNodeWithTag("appearance_settings_list")

        // 头像样式：统一单选行 + 弹窗；未选中的「圆角方形」不再内联展示。
        list.performScrollToNode(hasTestTag("row_post_avatar_style"))
        composeRule.onAllNodesWithText("圆角方形").assertCountEquals(0)
        composeRule.onNodeWithTag("row_post_avatar_style").assertHeightIsAtLeast(60.dp)
        composeRule.onNodeWithTag("row_post_avatar_style").performClick()
        composeRule.onNodeWithTag("dialog_post_avatar_style").assertIsDisplayed()
        composeRule.onNodeWithTag("dialog_option_avatar_style_1").performClick()
        assertEquals(listOf("ROUNDED"), avatarChanges)
        composeRule.onNodeWithTag("dialog_post_avatar_style").assertDoesNotExist()

        // 信息流密度：统一弹窗单选。
        list.performScrollToNode(hasTestTag("row_density_mode"))
        composeRule.onNodeWithTag("row_density_mode").performClick()
        composeRule.onNodeWithTag("dialog_density_mode").assertIsDisplayed()
        composeRule.onNodeWithTag("dialog_option_density_2").performClick()
        assertEquals(listOf(DensityMode.COMFORTABLE), densityChanges)

        // IP 属地显示位置：弹窗单选驱动回调（保留 dialog_option_ip_location_*）。
        list.performScrollToNode(hasTestTag("row_ip_location_position"))
        composeRule.onNodeWithTag("row_ip_location_position").performClick()
        composeRule.onNodeWithTag("dialog_ip_location_position").assertIsDisplayed()
        composeRule.onNodeWithTag("dialog_option_ip_location_1").performClick()
        assertEquals(listOf(IpLocationPosition.FOOTER_ABOVE), ipChanges)

        // 统一开关行：带副标题 ≥60dp、标题 15sp / 副标题 13sp，整行可点切换。
        list.performScrollToNode(hasTestTag("toggle_absolute_time"))
        composeRule.onNodeWithTag("toggle_absolute_time").assertHeightIsAtLeast(60.dp)
        assertEquals(15f, fontSizeSp("显示绝对时间"), 0.01f)
        assertEquals(13f, fontSizeSp("显示具体发布时间，关闭则显示相对时间"), 0.01f)
        composeRule.onNodeWithTag("toggle_absolute_time").performClick()
        assertEquals(true, absoluteChanged)
    }

    @Test
    fun navigationSettings_ownsHomeTabReselectRow() {
        var prefs by mutableStateOf(RippoPreferencesState())
        var reselect by mutableStateOf(HomeTabReselectAction.SCROLL_TO_TOP)
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                NavigationSettingsScreen(
                    preferences = prefs,
                    onVisibleTabsChange = {},
                    onStartupTabChange = {},
                    onDoubleTapHomeRefreshChange = {},
                    onBack = {},
                    homeTabReselectAction = reselect,
                    onHomeTabReselectActionChange = { reselect = it },
                )
            }
        }

        val list = composeRule.onNodeWithTag("navigation_settings_list")
        list.performScrollToNode(hasTestTag("row_home_tab_reselect_action"))
        composeRule.onNodeWithTag("row_home_tab_reselect_action").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_double_tap_refresh").assertExists()
        composeRule.onNodeWithTag("row_home_tab_reselect_action").performClick()
        composeRule.onNodeWithTag("dialog_home_tab_reselect_action").assertIsDisplayed()
        composeRule.onNodeWithTag("home_tab_reselect_option_REFRESH").performClick()
        assertEquals(HomeTabReselectAction.REFRESH, reselect)
        composeRule.onNodeWithTag("dialog_home_tab_reselect_action").assertDoesNotExist()
    }

    @Test
    fun readingHabits_noLongerCarriesVideoGroupOrHomeTabReselectRow() {
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                ReadingHabitsScreen(
                    state = ReadingHabitsUiState(),
                    onBack = {},
                )
            }
        }

        val list = composeRule.onNodeWithTag("reading_habits_list")
        // 原「重复点击首页 Tab 行为」所在的刷新组不再包含该行。
        list.performScrollToNode(hasTestTag("row_auto_refresh_on_group_switch"))
        composeRule.onNodeWithTag("row_home_tab_reselect_action").assertDoesNotExist()
        composeRule.onNodeWithTag("dialog_home_tab_reselect_action").assertDoesNotExist()

        // 原「视频播放」组所在位置（预览热评之后）不再包含任何视频开关。
        list.performScrollToNode(hasTestTag("row_preview_hot_comments"))
        listOf(
            "toggle_video_play_default_fullscreen",
            "toggle_video_gesture_control_disabled",
            "toggle_video_auto_close_on_end",
            "toggle_video_double_tap_seek_enabled",
            "toggle_disable_video_auto_rotate",
            "toggle_hide_media_top_bar_by_default",
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).assertDoesNotExist()
        }

        // 阅读习惯其余核心开关仍在。
        list.performScrollToNode(hasTestTag("row_badge_reminder_types"))
        composeRule.onNodeWithTag("toggle_detail_comment_focus_on_enter").assertExists()
        composeRule.onNodeWithTag("row_home_tab_reselect_action").assertDoesNotExist()
    }

    @Test
    fun mediaSettings_videoPlayGroupRendersAndInvokesCallbacks() {
        var prefs by mutableStateOf(
            RippoPreferencesState(
                videoPlayDefaultFullscreen = false,
                videoGestureControlDisabled = false,
                videoAutoCloseOnEnd = false,
                videoDoubleTapSeekEnabled = true,
                disableVideoAutoRotate = false,
                hideMediaTopBarByDefault = false,
            )
        )
        val events = linkedMapOf<String, Boolean>()
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                MediaAndDataSettingsScreen(
                    preferences = prefs,
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = {},
                    onHistoryRetentionDaysChange = {},
                    onClearCache = {},
                    onExportDiagnosticLog = {},
                    onBack = {},
                    category = SettingsCategory.MEDIA,
                    onVideoPlayDefaultFullscreenChange = {
                        events["fullscreen"] = it
                        prefs = prefs.copy(videoPlayDefaultFullscreen = it)
                    },
                    onVideoGestureControlDisabledChange = {
                        events["gesture"] = it
                        prefs = prefs.copy(videoGestureControlDisabled = it)
                    },
                    onVideoAutoCloseOnEndChange = {
                        events["autoClose"] = it
                        prefs = prefs.copy(videoAutoCloseOnEnd = it)
                    },
                    onVideoDoubleTapSeekEnabledChange = {
                        events["doubleTapSeek"] = it
                        prefs = prefs.copy(videoDoubleTapSeekEnabled = it)
                    },
                    onDisableVideoAutoRotateChange = {
                        events["autoRotate"] = it
                        prefs = prefs.copy(disableVideoAutoRotate = it)
                    },
                    onHideMediaTopBarByDefaultChange = {
                        events["hideTopBar"] = it
                        prefs = prefs.copy(hideMediaTopBarByDefault = it)
                    },
                )
            }
        }

        val list = composeRule.onNodeWithTag("media_settings_list")
        list.performScrollToNode(hasTestTag("row_video_play_default_fullscreen"))
        composeRule.onNodeWithText("视频播放").assertIsDisplayed()

        listOf(
            "toggle_video_play_default_fullscreen",
            "toggle_video_gesture_control_disabled",
            "toggle_video_auto_close_on_end",
            "toggle_video_double_tap_seek_enabled",
            "toggle_disable_video_auto_rotate",
            "toggle_hide_media_top_bar_by_default",
        ).forEach { tag ->
            list.performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag).assertIsDisplayed().performClick()
        }

        assertEquals(
            mapOf(
                "fullscreen" to true,
                "gesture" to true,
                "autoClose" to true,
                "doubleTapSeek" to false,
                "autoRotate" to true,
                "hideTopBar" to true,
            ),
            events,
        )
    }

    @Test
    fun accountSettings_singleAccountSkipsDuplicateRow_andUsesConciseCopy() {
        var checked = 0
        var refreshed = 0
        var cookieClicks = 0
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "u1", screenName = "甲", isActive = true),
                    ),
                    onBack = {},
                    onCheckSessionValidity = { checked++ },
                    onRefreshProfile = { refreshed++ },
                    onImportCookie = { cookieClicks++ },
                    onClearAllCache = {},
                    cacheSizeText = "12 MB",
                )
            }
        }

        composeRule.onNodeWithTag("account_current_card").assertIsDisplayed()
        composeRule.onNodeWithTag("account_row_u1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("account_more_u1", useUnmergedTree = true).assertDoesNotExist()

        // 「检测登录态 / 刷新信息」精简为「检测并刷新」，说明文案同步。
        composeRule.onNodeWithTag("account_verify_current").assertTextContains("检测并刷新")
        composeRule.onNodeWithText("点击「检测并刷新」确认当前会话是否有效").assertIsDisplayed()
        composeRule.onNodeWithTag("account_verify_current").performClick()
        assertEquals(1, checked)
        assertEquals(1, refreshed)

        val list = composeRule.onNodeWithTag("account_settings_list")
        list.performScrollToNode(hasTestTag("account_add_cookie_row"))
        composeRule.onNodeWithText("追加导入，不覆盖已有账号").assertIsDisplayed()
        assertTrue("手动导入 Cookie 副标题需 ≤12 字", "追加导入，不覆盖已有账号".length <= 12)
        composeRule.onNodeWithTag("account_add_cookie_row").performClick()
        assertEquals(1, cookieClicks)

        list.performScrollToNode(hasTestTag("account_clear_cache"))
        composeRule.onNodeWithText("仅清图片与临时缓存").assertIsDisplayed()
        assertTrue("清理缓存副标题需 ≤12 字", "仅清图片与临时缓存".length <= 12)
        composeRule.onNodeWithTag("account_row_u1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun accountSettings_multiAccountStillShowsRowsAndMenus() {
        var switched: String? = null
        var reauth: String? = null
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "u1", screenName = "甲", isActive = true),
                        AccountSettingsItem(uid = "u2", screenName = "乙"),
                    ),
                    onBack = {},
                    onSwitchAccount = { switched = it },
                    onReauthAccount = { reauth = it },
                )
            }
        }

        val list = composeRule.onNodeWithTag("account_settings_list")
        list.performScrollToNode(hasTestTag("account_row_u2"))
        composeRule.onNodeWithTag("account_row_u1").assertIsDisplayed()
        composeRule.onNodeWithTag("account_row_u2").assertIsDisplayed()
        composeRule.onNodeWithTag("account_active_badge_u1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("account_more_u1").performClick()
        composeRule.onNodeWithTag("account_menu_reauth_u1").assertIsDisplayed().performClick()
        assertEquals("u1", reauth)
        composeRule.onNodeWithTag("account_row_u2").performClick()
        assertEquals("u2", switched)
    }

    private fun textStyleOf(text: String): TextStyle {
        val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val gotLayout = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        assertTrue("Expected text layout result for '$text'", gotLayout == true && results.isNotEmpty())
        return results.first().layoutInput.style
    }

    private fun fontSizeSp(text: String): Float = textStyleOf(text).fontSize.value
}
