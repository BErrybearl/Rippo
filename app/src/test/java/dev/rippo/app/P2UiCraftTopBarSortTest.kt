package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.navigation.DrawerMenuCustomizeScreen
import dev.rippo.app.ui.navigation.DrawerMenuEntry
import dev.rippo.app.ui.navigation.normalizeDrawerMenuOrder
import dev.rippo.app.ui.settings.NavigationSettingsScreen
import dev.rippo.app.ui.viewmodel.FeedUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class P2UiCraftTopBarSortTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleFeedState() = FeedUiState(
        groups = listOf(
            FeedGroup(id = "following", title = "全部关注", isSystem = true),
            FeedGroup(id = "tech", title = "科技", isSystem = false),
        ),
        selectedGroupId = "following",
    )

    private fun samplePost() = RippoPost(
        id = "p1",
        author = RippoUser(
            id = "u1",
            screenName = "测试博主",
            verified = true,
            verifiedType = 0,
        ),
        text = "头栏点击热区分离测试正文",
        createdAt = "5分钟前",
        source = "微博",
        regionName = "上海",
    )

    @Test
    fun feedScreen_dualCapsuleTopBar_rendersNeutralCapsulesAndOpensGroupSheet() {
        var drawerClicks = 0
        var searchClicks = 0
        var composeClicks = 0
        var selectedGroup: String? = null

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                FeedScreen(
                    state = sampleFeedState(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = { selectedGroup = it },
                    onOpenDrawer = { drawerClicks++ },
                    onSearchClick = { searchClicks++ },
                    onComposeClick = { composeClicks++ },
                    dualCapsuleTopBar = true,
                    homeFabMode = "HIDDEN",
                    hasValidSession = true,
                )
            }
        }

        composeRule.onNodeWithTag("feed_dual_capsule_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_top_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("feed_login_button").assertDoesNotExist()

        composeRule.onNodeWithTag("feed_drawer_button").performClick()
        composeRule.onNodeWithTag("feed_search_button").performClick()
        composeRule.onNodeWithTag("feed_compose_button").performClick()
        assertEquals(1, drawerClicks)
        assertEquals(1, searchClicks)
        assertEquals(1, composeClicks)

        composeRule.onNodeWithTag("feed_group_switcher").performClick()
        composeRule.onNodeWithTag("feed_group_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_group_option_tech").performClick()
        assertEquals("tech", selectedGroup)
    }

    @Test
    fun feedScreen_dualCapsuleTopBar_deduplicatesComposeWithFabAndShowsLoginWhenSignedOut() {
        var loginClicks = 0

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.DARK) {
                FeedScreen(
                    state = sampleFeedState(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onLoginClick = { loginClicks++ },
                    dualCapsuleTopBar = true,
                    homeFabMode = "COMPOSE",
                    hasValidSession = false,
                )
            }
        }

        composeRule.onNodeWithTag("feed_dual_capsule_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_compose_button").assertDoesNotExist()
        composeRule.onNodeWithTag("feed_home_fab").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_login_button").assertIsDisplayed().performClick()
        assertEquals(1, loginClicks)
    }

    @Test
    fun navigationSettingsScreen_dualCapsuleTopBarToggleUpdatesCallback() {
        var enabled = false

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                var checked by remember { mutableStateOf(false) }
                NavigationSettingsScreen(
                    preferences = RippoPreferencesState(),
                    onVisibleTabsChange = {},
                    onStartupTabChange = {},
                    onDoubleTapHomeRefreshChange = {},
                    onAutoHideTopBarChange = {},
                    onBack = {},
                    dualCapsuleTopBar = checked,
                    onDualCapsuleTopBarChange = {
                        checked = it
                        enabled = it
                    },
                )
            }
        }

        composeRule.onNodeWithTag("navigation_settings_list")
            .performScrollToNode(hasTestTag("toggle_dual_capsule_top_bar"))
        composeRule.onNodeWithTag("toggle_dual_capsule_top_bar").performClick()
        assertTrue(enabled)

        composeRule.onNodeWithTag("toggle_dual_capsule_top_bar").performClick()
        assertFalse(enabled)
    }

    @Test
    fun drawerMenuCustomizeScreen_livePreviewUpdatesOnReorderHideAndReset() {
        var savedOrder: List<String> = emptyList()
        var savedHidden: List<String> = emptyList()

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                DrawerMenuCustomizeScreen(
                    onSave = { order, hidden ->
                        savedOrder = order
                        savedHidden = hidden
                    },
                )
            }
        }

        // Three-part layout headers & preview card exist.
        composeRule.onNodeWithTag("drawer_customize_live_preview").assertIsDisplayed()
        composeRule.onNodeWithText("实时菜单预览").assertIsDisplayed()
        composeRule.onNodeWithText("菜单排序与显隐").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_customize_preview_chip_my_profile").assertExists()
        composeRule.onNodeWithTag("drawer_customize_preview_chip_favorites").assertExists()

        // Capture initial horizontal position of the first two chips in the preview.
        val profileBeforeLeft = composeRule
            .onNodeWithTag("drawer_customize_preview_chip_my_profile", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        val favoritesBeforeLeft = composeRule
            .onNodeWithTag("drawer_customize_preview_chip_favorites", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        assertTrue(profileBeforeLeft < favoritesBeforeLeft)

        // Move "my_profile" down one slot and verify preview order flips immediately.
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_down_my_profile"))
        composeRule.onNodeWithTag("drawer_customize_down_my_profile").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_live_preview"))

        val profileAfterLeft = composeRule
            .onNodeWithTag("drawer_customize_preview_chip_my_profile", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        val favoritesAfterLeft = composeRule
            .onNodeWithTag("drawer_customize_preview_chip_favorites", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        assertTrue(favoritesAfterLeft < profileAfterLeft)

        // Hide "favorites" and verify its preview chip disappears immediately.
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_toggle_favorites"))
        composeRule.onNodeWithTag("drawer_customize_toggle_favorites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_live_preview"))
        composeRule.onNodeWithTag("drawer_customize_preview_chip_favorites", useUnmergedTree = true)
            .assertDoesNotExist()

        // Reset restores default order and brings hidden chip back.
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_reset"))
        composeRule.onNodeWithTag("drawer_customize_reset").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_customize_list")
            .performScrollToNode(hasTestTag("drawer_customize_live_preview"))

        composeRule.onNodeWithTag("drawer_customize_preview_chip_favorites", useUnmergedTree = true)
            .assertExists()
        composeRule.onNodeWithTag("drawer_customize_save").performClick()

        assertEquals(normalizeDrawerMenuOrder(emptyList()), savedOrder)
        assertTrue(savedHidden.isEmpty())
        assertEquals(DrawerMenuEntry.MY_PROFILE.id, savedOrder.first())
    }

    @Test
    fun postCardHeader_tappingAvatarOrNameOpensAuthor_whileMetaSublineOpensPost() {
        var authorClicks = 0
        var postClicks = 0

        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    onPostClick = { postClicks++ },
                    onAuthorClick = { authorClicks++ },
                )
            }
        }

        composeRule.onNodeWithTag("post_author_p1", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals(1, authorClicks)
        assertEquals(0, postClicks)

        composeRule.onNodeWithTag("post_author_name_p1", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals(2, authorClicks)
        assertEquals(0, postClicks)

        composeRule.onNodeWithTag("post_meta_p1", useUnmergedTree = true)
            .assertHasNoClickAction()
            .performClick()
        assertEquals(2, authorClicks)
        assertEquals(1, postClicks)
    }
}
