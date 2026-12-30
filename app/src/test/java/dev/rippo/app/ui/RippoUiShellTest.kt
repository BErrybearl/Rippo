package dev.rippo.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.ui.auth.LoginScreen
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.navigation.RippoMainShell
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoUiShellTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mainShell_rendersFourTabs_andSupportsHidingOptionalTabs() {
        var visibleTabs by mutableStateOf(
            listOf(
                UiBottomTab.HOME,
                UiBottomTab.DISCOVER,
                UiBottomTab.MESSAGE,
                UiBottomTab.PROFILE,
            )
        )

        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    visibleTabs = visibleTabs,
                    onVisibleTabsChange = { visibleTabs = it },
                )
            }
        }

        composeRule.onNodeWithTag("bottom_tab_HOME").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_DISCOVER").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_MESSAGE").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_PROFILE").assertIsDisplayed()

        visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.PROFILE)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tab_DISCOVER").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tab_MESSAGE").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tab_HOME").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_PROFILE").assertIsDisplayed()
    }

    @Test
    fun theme_switchesBetweenLightDarkAndAmoledBlack() {
        var mode by mutableStateOf(UiThemeMode.LIGHT)
        var capturedBackground = Color.Unspecified

        composeRule.setContent {
            RippoTheme(themeMode = mode) {
                capturedBackground = MaterialTheme.colorScheme.background
            }
        }

        composeRule.waitForIdle()
        val lightBg = capturedBackground

        mode = UiThemeMode.DARK
        composeRule.waitForIdle()
        val darkBg = capturedBackground

        mode = UiThemeMode.AMOLED_BLACK
        composeRule.waitForIdle()
        val amoledBg = capturedBackground

        assertEquals(Color.Black, amoledBg)
        assert(lightBg != darkBg)
        assert(darkBg != amoledBg)
    }

    @Test
    fun density_switchesBetweenCompactStandardAndComfortable() {
        var densityMode by mutableStateOf(UiDensityMode.COMPACT)
        var avatarSize = 0.dp
        var bodyFontSize = 0.sp

        composeRule.setContent {
            RippoTheme(densityMode = densityMode) {
                val tokens = LocalRippoDensity.current
                avatarSize = tokens.avatarSize
                bodyFontSize = tokens.bodyFontSize
            }
        }

        composeRule.waitForIdle()
        assertEquals(36.dp, avatarSize)
        assertEquals(14.sp, bodyFontSize)

        densityMode = UiDensityMode.STANDARD
        composeRule.waitForIdle()
        assertEquals(40.dp, avatarSize)
        assertEquals(15.sp, bodyFontSize)

        densityMode = UiDensityMode.COMFORTABLE
        composeRule.waitForIdle()
        assertEquals(44.dp, avatarSize)
        assertEquals(16.sp, bodyFontSize)
    }

    @Test
    fun postCard_rendersContentRepostAndCounts() {
        val sample = UiPost(
            id = "p42",
            author = UiUser(id = "u1", screenName = "测试博主"),
            text = "这是一条紧凑信息流测试微博",
            createdAt = "3分钟前",
            source = "Rippo",
            retweetedPost = UiPost(
                id = "p41",
                author = UiUser(id = "u2", screenName = "原博主"),
                text = "被转发的原博正文",
                createdAt = "10分钟前",
            ),
            repostsCount = 12,
            commentsCount = 34,
            likesCount = 56,
        )

        composeRule.setContent {
            RippoTheme {
                PostCard(post = sample)
            }
        }

        composeRule.onNodeWithText("测试博主").assertIsDisplayed()
        composeRule.onNodeWithText("这是一条紧凑信息流测试微博").assertIsDisplayed()
        composeRule.onNodeWithText("@原博主：被转发的原博正文").assertIsDisplayed()
        composeRule.onNodeWithText("转发 12").assertIsDisplayed()
        composeRule.onNodeWithText("评论 34").assertIsDisplayed()
        composeRule.onNodeWithText("赞 56").assertIsDisplayed()
    }

    @Test
    fun loginScreen_manualCookieInputValidatesAndSubmits() {
        var submittedCookie: String? = null

        composeRule.setContent {
            RippoTheme {
                LoginScreen(onCookieSubmitted = { submittedCookie = it })
            }
        }

        composeRule.onNodeWithTag("login_tab_manual").performClick()
        composeRule.onNodeWithTag("login_cookie_submit").performClick()
        composeRule.onNodeWithTag("login_cookie_error").assertIsDisplayed()
        assertEquals(null, submittedCookie)

        val validCookie = "SUB=_2A25_test_cookie; SUBP=0033WrSXqP"
        composeRule.onNodeWithTag("login_cookie_input").performTextInput(validCookie)
        composeRule.onNodeWithTag("login_cookie_submit").performClick()

        assertEquals(validCookie, submittedCookie)
    }

    @Test
    fun mainShell_wiresRealDiscoverMessageProfileSettingsDetailAndComposeScreens() {
        composeRule.setContent {
            RippoTheme {
                // W5C-2：默认 3-Tab 只有 首页/分组/消息；本用例要覆盖发现与我的，显式打开全部可选栏位。
                RippoMainShell(
                    visibleTabs = listOf(
                        UiBottomTab.HOME,
                        UiBottomTab.GROUPS,
                        UiBottomTab.MESSAGE,
                        UiBottomTab.DISCOVER,
                        UiBottomTab.PROFILE,
                    )
                )
            }
        }

        // Feed -> Compose -> Back
        composeRule.onNodeWithTag("feed_compose_button").performClick()
        composeRule.onNodeWithTag("compose_editor_input").assertIsDisplayed()
        composeRule.onNodeWithTag("compose_back_button").performClick()

        // Feed -> PostDetail -> Back
        composeRule.onNodeWithTag("post_card_1001").performClick()
        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_quick_comment_input").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_back_button").performClick()

        // Discover tab -> real DiscoverScreen & SuperTopics tab switch
        composeRule.onNodeWithTag("bottom_tab_DISCOVER").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("discover_search_input").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_tab_SUPER_TOPICS").performClick()
        composeRule.onNodeWithTag("discover_super_topic_list").assertIsDisplayed()

        // Message tab -> real W5C-3 unified MessageScreen（旧 4-Tab 切换条已移除）
        composeRule.onNodeWithTag("bottom_tab_MESSAGE").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("message_topbar_title").assertIsDisplayed()
        composeRule.onNodeWithTag("message_search_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_mentions").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_comments").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_likes").assertIsDisplayed()

        // Profile tab -> Hobo「我」hub -> Drawer -> SettingsHome -> AppearanceSettings
        composeRule.onNodeWithTag("bottom_tab_PROFILE").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profile_entry_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_drawer_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_menu_settings").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_category_APPEARANCE")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        // 外观页顶部有固定样张预览，主题模式已统一收口到「设置 → 外观与黑白主题」单源入口，
        // 微博样式页保留密度等卡片设置。
        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasTestTag("row_density_mode"))
        composeRule.onNodeWithTag("row_open_theme_style").assertDoesNotExist()
        composeRule.onNodeWithTag("row_density_mode").performClick()
        composeRule.onNodeWithText("舒适").assertIsDisplayed()
    }
}
