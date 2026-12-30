package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.navigation.DrawerMenuEntry
import dev.rippo.app.ui.navigation.MainDrawerCallbacks
import dev.rippo.app.ui.navigation.MainDrawerContent
import dev.rippo.app.ui.navigation.MainDrawerUiState
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.ProfileCallbacks
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.settings.AccountSettingsItem
import dev.rippo.app.ui.settings.AccountSettingsScreen
import dev.rippo.app.ui.settings.SettingsHomeScreen
import dev.rippo.app.ui.settings.accountLogoutConfirmText
import dev.rippo.app.ui.settings.accountStatusBadgeText
import dev.rippo.app.ui.viewmodel.SessionValidityStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.6 Item #2 (Share 风格多账号管理) & Item #3 (全局入口统一与去重) 回归测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V66AccountAndDedupTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun accountSettings_currentCardVerifyRefreshAndLogoutWithConfirm() {
        var validity by mutableStateOf(SessionValidityStatus.UNCHECKED)
        var verifyCalls = 0
        var refreshCalls = 0
        var logoutCalls = 0
        var clearCacheCalls = 0

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.DARK) {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "1001", screenName = "主号甲", isActive = true),
                        AccountSettingsItem(uid = "1002", screenName = "小号乙", isActive = false),
                    ),
                    sessionValidity = validity,
                    onCheckSessionValidity = { verifyCalls++ },
                    onRefreshProfile = { refreshCalls++ },
                    onLogoutCurrent = { logoutCalls++ },
                    onClearAllCache = { clearCacheCalls++ },
                    cacheSizeText = "18.4 MB",
                )
            }
        }

        // Current status card + honest status badges.
        composeRule.onNodeWithTag("account_current_card").assertIsDisplayed()
        composeRule.onNodeWithTag("account_session_status", useUnmergedTree = true)
            .assertTextContains("待检测")
        assertEquals("登录有效", accountStatusBadgeText(SessionValidityStatus.ONLINE))
        assertEquals("需重新验证", accountStatusBadgeText(SessionValidityStatus.EXPIRED))
        assertEquals("需重新验证", accountStatusBadgeText(SessionValidityStatus.FAILED))

        composeRule.onNodeWithTag("account_verify_current").performClick()
        assertEquals(1, verifyCalls)
        assertEquals(1, refreshCalls)

        composeRule.runOnIdle { validity = SessionValidityStatus.CHECKING }
        composeRule.onNodeWithTag("account_verify_current").assertIsNotEnabled()
        composeRule.onNodeWithTag("account_session_status", useUnmergedTree = true)
            .assertTextContains("检测中", substring = true)

        composeRule.runOnIdle { validity = SessionValidityStatus.ONLINE }
        composeRule.onNodeWithTag("account_session_status", useUnmergedTree = true)
            .assertTextContains("登录有效")

        composeRule.runOnIdle { validity = SessionValidityStatus.EXPIRED }
        composeRule.onNodeWithTag("account_session_status", useUnmergedTree = true)
            .assertTextContains("需重新验证")

        // Logout with confirm & cancel.
        composeRule.onNodeWithTag("account_logout_current").performClick()
        composeRule.onNodeWithTag("account_logout_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("account_logout_cancel").performClick()
        assertEquals(0, logoutCalls)

        composeRule.onNodeWithTag("account_logout_current").performClick()
        composeRule.onNodeWithTag("account_logout_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("account_logout_confirm").performClick()
        assertEquals(1, logoutCalls)

        // Optional clear cache with confirm.
        composeRule.onNodeWithTag("account_settings_list")
            .performScrollToNode(hasTestTag("account_clear_cache"))
        composeRule.onNodeWithTag("account_clear_cache").performClick()
        composeRule.onNodeWithTag("account_clear_cache_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("account_clear_cache_cancel").performClick()
        assertEquals(0, clearCacheCalls)

        composeRule.onNodeWithTag("account_clear_cache").performClick()
        composeRule.onNodeWithTag("account_clear_cache_confirm").performClick()
        assertEquals(1, clearCacheCalls)

        assertTrue(
            accountLogoutConfirmText(
                AccountSettingsItem("1001", "主号甲", isActive = true),
                listOf(AccountSettingsItem("1001", "主号甲", isActive = true)),
            ).contains("回到未登录状态")
        )
    }

    @Test
    fun accountSettings_rowMenuSupportsSwitchReauthRemoveAndFiltersPlaceholders() {
        val switched = mutableListOf<String>()
        val reauthed = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var addCalls = 0

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "1001", screenName = "主号甲", isActive = true),
                        AccountSettingsItem(uid = "guest", screenName = "未登录用户"),
                        AccountSettingsItem(uid = "local", screenName = "本地账户"),
                        AccountSettingsItem(uid = "1002", screenName = "小号乙", isActive = false),
                    ),
                    onSwitchAccount = { switched += it },
                    onReauthAccount = { reauthed += it },
                    onRemoveAccount = { removed += it },
                    onOpenLogin = { addCalls++ },
                )
            }
        }

        // Placeholder accounts never render.
        composeRule.onNodeWithTag("account_row_guest", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("account_row_local", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("未登录用户").assertDoesNotExist()
        composeRule.onNodeWithTag("account_active_badge_1001", useUnmergedTree = true)
            .assertTextContains("当前使用")

        // Tap menu on inactive account: switch.
        composeRule.onNodeWithTag("account_more_1002").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_menu_switch_1002").performClick()
        assertEquals(listOf("1002"), switched)

        // Tap menu on active account: switch hidden, reauth works.
        composeRule.onNodeWithTag("account_more_1001").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_menu_switch_1001").assertDoesNotExist()
        composeRule.onNodeWithTag("account_menu_reauth_1001").performClick()
        assertEquals(listOf("1001"), reauthed)

        // Tap menu remove -> confirm dialog -> cancel then confirm.
        composeRule.onNodeWithTag("account_more_1002").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_menu_remove_1002").performClick()
        composeRule.onNodeWithTag("account_remove_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("account_remove_cancel").performClick()
        assertEquals(emptyList<String>(), removed)

        composeRule.onNodeWithTag("account_more_1002").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_menu_remove_1002").performClick()
        composeRule.onNodeWithTag("account_remove_confirm").performClick()
        assertEquals(listOf("1002"), removed)

        // Add new account button.
        composeRule.onNodeWithTag("account_settings_list")
            .performScrollToNode(hasTestTag("account_add_new"))
        composeRule.onNodeWithTag("account_add_new").performClick()
        assertEquals(1, addCalls)
    }

    @Test
    fun profileScreen_deduplicatesAccountFavoritesAndDataCardWhileExposingVisitors() {
        var drawerOpened = 0
        var visitorsOpened = 0
        var copiedUrl: String? = null
        var followingOpened = 0

        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = ProfileUiState(
                        currentUser = RippoUser(id = "5733607042", screenName = "测试用户"),
                        followingCount = 292,
                        followersCount = 11,
                        weiboCount = 221,
                        favoritesTotalCount = 136,
                        accounts = listOf(AccountSummary("5733607042", "测试用户", isActive = true)),
                    ),
                    onOpenDrawer = { drawerOpened++ },
                    callbacks = ProfileCallbacks(
                        onOpenFollowing = { followingOpened++ },
                        onOpenVisitors = { visitorsOpened++ },
                        onCopyProfileLink = { copiedUrl = it },
                    ),
                )
            }
        }

        // Removed duplicate entries must NOT exist.
        composeRule.onNodeWithTag("profile_quick_accounts").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_entry_favorites").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_data_section").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_data_following").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_data_followers").assertDoesNotExist()
        composeRule.onNodeWithText("账号管理").assertDoesNotExist()
        composeRule.onNodeWithText("切换账号").assertDoesNotExist()
        composeRule.onNodeWithText("我的收藏").assertDoesNotExist()

        // Header drawer + clickable stats + direct copy link remain accessible.
        composeRule.onNodeWithTag("profile_drawer_button").performClick()
        assertEquals(1, drawerOpened)
        composeRule.onNodeWithContentDescription("关注 292").performClick()
        assertEquals(1, followingOpened)
        composeRule.onNodeWithTag("profile_more_button").performClick()
        assertEquals("https://weibo.com/u/5733607042", copiedUrl)

        // Personal tools card exposes Visitors.
        composeRule.onNodeWithTag("profile_overview_list")
            .performScrollToNode(hasTestTag("profile_entry_visitors"))
        composeRule.onNodeWithTag("profile_entry_visitors").performClick()
        assertEquals(1, visitorsOpened)
    }

    @Test
    fun mainDrawerContent_isSingleHomeForAccountsAndExposesVisitors() {
        var switched: String? = null
        var added = 0
        var managed = 0
        var visitors = 0

        composeRule.setContent {
            RippoTheme {
                MainDrawerContent(
                    state = MainDrawerUiState(
                        displayName = "主号甲",
                        accounts = listOf(
                            AccountSummary("1001", "主号甲", isActive = true),
                            AccountSummary("guest", "未登录用户", isActive = false),
                            AccountSummary("1002", "小号乙", isActive = false),
                        ),
                    ),
                    callbacks = MainDrawerCallbacks(
                        onSwitchAccount = { switched = it },
                        onAddAccount = { added++ },
                        onManageAccounts = { managed++ },
                        onOpenVisitors = { visitors++ },
                    ),
                )
            }
        }

        // Toggle via header name area (drawer_account_toggle).
        composeRule.onNodeWithTag("drawer_account_toggle").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drawer_account_item_1001").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_account_item_1002").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_account_item_guest", useUnmergedTree = true).assertDoesNotExist()

        composeRule.onNodeWithTag("drawer_account_item_1002").performClick()
        assertEquals("1002", switched)

        composeRule.onNodeWithTag("drawer_add_account").performClick()
        assertEquals(1, added)

        composeRule.onNodeWithTag("drawer_manage_accounts").performClick()
        assertEquals(1, managed)

        assertTrue(DrawerMenuEntry.VISITORS in DrawerMenuEntry.entries)
        composeRule.onNodeWithTag("drawer_menu_visitors").performScrollTo().performClick()
        assertEquals(1, visitors)
    }

    @Test
    fun settingsHomeScreen_consolidatesThemeModeBadgeOntoThemeStyleRow() {
        composeRule.setContent {
            RippoTheme {
                SettingsHomeScreen(
                    onBack = {},
                    onSelectCategory = {},
                    preferences = RippoPreferencesState(
                        themeMode = ThemeMode.AMOLED_BLACK,
                        densityMode = DensityMode.COMFORTABLE,
                        fontScale = 1.2f,
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("settings_home_list")
            .performScrollToNode(hasTestTag("settings_category_APPEARANCE"))
        composeRule.onNodeWithTag("settings_category_APPEARANCE")
            .assertTextContains("舒适 · 120%")

        composeRule.onNodeWithTag("settings_home_list")
            .performScrollToNode(hasTestTag("settings_row_theme_style"))
        composeRule.onNodeWithTag("settings_row_theme_style")
            .assertTextContains("纯黑 ·", substring = true)
    }
}
