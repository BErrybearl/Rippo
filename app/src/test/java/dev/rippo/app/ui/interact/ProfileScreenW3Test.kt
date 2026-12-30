package dev.rippo.app.ui.interact

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoResolvedTheme
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.ProfileCallbacks
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.profile.nextProfileThemeMode
import dev.rippo.app.ui.profile.profileDisplayBio
import dev.rippo.app.ui.profile.profileDisplayName
import dev.rippo.app.ui.profile.profileStatCountText
import dev.rippo.app.ui.profile.profileThemeModeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProfileScreenW3Test {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleState() = ProfileUiState(
        currentUser = RippoUser(id = "u1", screenName = "Rippo 用户"),
        bio = "普通简介",
        followingCount = 88,
        followersCount = 120,
        favoritesCount = 15,
        draftsCount = 2,
    )

    private fun scrollTo(tag: String) {
        composeRule.onNodeWithTag("profile_overview_list").performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun profileHubHeaderShowsDrawerAndSearch_andUnifiesSettingsInDrawer() {
        var drawerOpened = 0
        var searchOpened = 0

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                ProfileScreen(
                    state = sampleState(),
                    onOpenDrawer = { drawerOpened++ },
                    onSearchClick = { searchOpened++ },
                )
            }
        }

        composeRule.onNodeWithTag("profile_drawer_button").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_search_button").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_theme_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_settings_button").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_entry_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_quick_theme").assertDoesNotExist()

        composeRule.onNodeWithTag("profile_drawer_button").performClick()
        composeRule.onNodeWithTag("profile_search_button").performClick()
        assertEquals(1, drawerOpened)
        assertEquals(1, searchOpened)
    }

    @Test
    fun profileIdentityCardUsesRippoAvatar_andDropsEngineeringBio() {
        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = sampleState().copy(
                        currentUser = RippoUser(
                            id = "u1",
                            screenName = "测试用户",
                            avatarUrl = "https://example.com/avatar.jpg",
                            verified = true,
                        ),
                        bio = "本地加密会话已就绪 · UID 123"
                    )
                )
            }
        }

        composeRule.onNodeWithTag("profile_avatar").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_user_name").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_user_name").assertTextEquals("测试用户")
        composeRule.onNodeWithText("本地加密会话已就绪", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("profile_bio").assertDoesNotExist()
    }

    @Test
    fun profileBioNewlinesAreCollapsedToSingleLine() {
        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = sampleState().copy(bio = "第一行\n\n第二行\n第三行")
                )
            }
        }

        composeRule.onNodeWithTag("profile_bio").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_bio").assertTextEquals("第一行 第二行 第三行")
    }

    @Test
    fun profileStatsShowWeiboDashWhenNull_andStateValueWhenProvided() {
        var state by mutableStateOf(sampleState())
        var followingOpened = false
        var followersOpened = false

        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = state,
                    callbacks = ProfileCallbacks(
                        onOpenFollowing = { followingOpened = true },
                        onOpenFollowers = { followersOpened = true }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("profile_weibo_stat").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("微博 —").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("关注 88").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("粉丝 120").assertIsDisplayed()

        composeRule.onNodeWithTag("profile_following_stat").performClick()
        composeRule.onNodeWithTag("profile_followers_stat").performClick()
        assertTrue(followingOpened)
        assertTrue(followersOpened)

        composeRule.runOnIdle { state = state.copy(weiboCount = 1234) }
        composeRule.onNodeWithContentDescription("微博 1234").assertIsDisplayed()
    }

    @Test
    fun profileStatsStayVisibleInAmoled() {
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                ProfileScreen(state = sampleState())
            }
        }

        composeRule.onNodeWithTag("profile_weibo_stat").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("关注 88").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("粉丝 120").assertIsDisplayed()
    }

    @Test
    fun profileHubEntries_andAccountSwitcherWireCallbacks() {
        var favorites = 0
        var drafts = 0
        var drawerOpened = 0

        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = sampleState(),
                    onOpenDrawer = { drawerOpened++ },
                    callbacks = ProfileCallbacks(
                        onOpenFavorites = { favorites++ },
                        onOpenDrafts = { drafts++ },
                    )
                )
            }
        }

        composeRule.onNodeWithTag("profile_drawer_button").performClick()
        assertEquals(1, drawerOpened)

        // V6.6：重复的「我的收藏」与「账号管理」入口已移除，仅保留去重后的工具项与顶栏 5 标签
        composeRule.onNodeWithTag("profile_entry_favorites").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_quick_accounts").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_entry_settings").assertDoesNotExist()
        scrollTo("profile_entry_drafts")
        composeRule.onNodeWithTag("profile_entry_drafts").performClick()
        assertEquals(0, favorites)
        assertEquals(1, drafts)
    }

    @Test
    fun profileHelpers_themeLabelsCycleAndBioSanitizers() {
        assertEquals("跟随系统", profileThemeModeLabel(UiThemeMode.SYSTEM))
        assertEquals("浅色", profileThemeModeLabel(UiThemeMode.LIGHT))
        assertEquals("深色", profileThemeModeLabel(UiThemeMode.DARK))
        assertEquals("纯黑", profileThemeModeLabel(UiThemeMode.AMOLED_BLACK))

        assertEquals(UiThemeMode.DARK, nextProfileThemeMode(UiThemeMode.LIGHT, RippoResolvedTheme.LIGHT))
        assertEquals(UiThemeMode.AMOLED_BLACK, nextProfileThemeMode(UiThemeMode.DARK, RippoResolvedTheme.DARK))
        assertEquals(UiThemeMode.LIGHT, nextProfileThemeMode(UiThemeMode.AMOLED_BLACK, RippoResolvedTheme.AMOLED))
        assertEquals(UiThemeMode.DARK, nextProfileThemeMode(UiThemeMode.SYSTEM, RippoResolvedTheme.LIGHT))
        assertEquals(UiThemeMode.AMOLED_BLACK, nextProfileThemeMode(UiThemeMode.SYSTEM, RippoResolvedTheme.DARK))

        assertNull(profileDisplayBio("本地加密会话已就绪 · UID 123"))
        assertNull(profileDisplayBio("所有凭据与本地记录仅加密保存于设备本地"))
        assertNull(profileDisplayBio("   "))
        assertEquals("第一行 第二行", profileDisplayBio("第一行\n\n第二行"))
        assertEquals("未登录", profileDisplayName("未登录（点击右侧添加或导入 Cookie）"))
        assertEquals("已登录", profileDisplayName("已登录 (123)"))
        assertEquals("微博用户", profileDisplayName("  "))
        assertEquals("—", profileStatCountText(null))
        assertEquals("88", profileStatCountText(88))
        assertEquals("1.2万", profileStatCountText(12345))
    }
}
