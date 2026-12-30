package dev.rippo.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.ui.viewmodel.SessionValidityStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wave 6B：AccountSettingsScreen 多账号管理中心的无状态渲染 / 回调 / 确认弹窗 / 会话状态测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AccountSettingsWave6BTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyStateShowsCleanEmptyStateAndPrimaryEntriesWithoutGuestRow() {
        var loginCalls = 0
        var cookieCalls = 0
        composeRule.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "guest", screenName = "未登录用户"),
                        AccountSettingsItem(uid = " ", screenName = "本地账户"),
                        AccountSettingsItem(uid = "local", screenName = "本地用户"),
                    ),
                    onOpenLogin = { loginCalls++ },
                    onImportCookie = { cookieCalls++ },
                )
            }
        }

        composeRule.onNodeWithTag("account_empty_title").assertIsDisplayed()
        composeRule.onNodeWithText("尚未登录账号").assertIsDisplayed()
        composeRule.onNodeWithText("未登录用户").assertDoesNotExist()
        composeRule.onNodeWithText("本地账户").assertDoesNotExist()
        composeRule.onNodeWithTag("account_row_guest", useUnmergedTree = true).assertDoesNotExist()

        composeRule.onNodeWithTag("account_settings_list")
            .performScrollToNode(hasTestTag("account_add_new"))
        composeRule.onNodeWithTag("account_add_new").performClick()
        assertEquals(1, loginCalls)
        composeRule.onNodeWithTag("account_settings_list")
            .performScrollToNode(hasTestTag("account_add_cookie_row"))
        composeRule.onNodeWithTag("account_add_cookie_row").performClick()
        assertEquals(1, cookieCalls)
    }

    @Test
    fun multiAccountListRendersAndSwitchesNonCurrentOnly() {
        var switched: String? = null
        composeRule.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "u1", screenName = "甲", isActive = true),
                        AccountSettingsItem(uid = "u2", screenName = "乙"),
                        AccountSettingsItem(uid = "u3", screenName = "丙"),
                    ),
                    onSwitchAccount = { switched = it },
                )
            }
        }

        composeRule.onNodeWithTag("account_row_u1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("account_row_u2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("account_active_badge_u1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("account_active_badge_u2", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("account_uid_u2", useUnmergedTree = true)
            .assertTextContains("UID u2")
        composeRule.onNodeWithTag("account_avatar_u2", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("account_row_u2").performClick()
        assertEquals("u2", switched)
        composeRule.onNodeWithTag("account_row_u1").performClick()
        assertEquals("当前账号行不应触发切换", "u2", switched)
    }

    @Test
    fun removeAsksForConfirmationAndCancelKeepsAccount() {
        val removed = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "u1", screenName = "甲", isActive = true),
                        AccountSettingsItem(uid = "u2", screenName = "乙"),
                        AccountSettingsItem(uid = "u3", screenName = "丙"),
                    ),
                    onRemoveAccount = { removed += it },
                )
            }
        }

        composeRule.onNodeWithTag("account_more_u2").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_menu_remove_u2").performClick()
        composeRule.onNodeWithTag("account_remove_dialog").assertIsDisplayed()
        assertTrue(removed.isEmpty())
        composeRule.onNodeWithTag("account_remove_confirm").performClick()
        assertEquals(listOf("u2"), removed)
        composeRule.onNodeWithTag("account_remove_dialog").assertDoesNotExist()

        composeRule.onNodeWithTag("account_more_u3").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_menu_remove_u3").performClick()
        composeRule.onNodeWithTag("account_remove_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("account_remove_cancel").performClick()
        assertEquals(listOf("u2"), removed)
        composeRule.onNodeWithTag("account_remove_dialog").assertDoesNotExist()
    }

    @Test
    fun removalConfirmTextExplainsAutoSwitchAndLastAccountFallback() {
        val active = AccountSettingsItem(uid = "u1", screenName = "甲", isActive = true)
        val other = AccountSettingsItem(uid = "u2", screenName = "乙")
        assertTrue(
            accountRemovalConfirmText(active, listOf(active, other)).contains("自动切换到「乙」")
        )
        assertTrue(
            accountRemovalConfirmText(active, listOf(active)).contains("回到未登录状态")
        )
        assertTrue(
            accountRemovalConfirmText(other, listOf(active, other)).contains("确定移除账号「乙」")
        )
    }

    @Test
    fun sessionStatusShowsHonestLabelsAndCheckButtonFires() {
        var status by mutableStateOf(SessionValidityStatus.UNCHECKED)
        var calls = 0
        composeRule.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    accounts = listOf(AccountSettingsItem(uid = "u1", screenName = "甲", isActive = true)),
                    sessionValidity = status,
                    onCheckSessionValidity = { calls++ },
                )
            }
        }

        composeRule.onNodeWithTag("account_settings_list")
            .performScrollToNode(hasTestTag("account_session_status"))
        composeRule.onNodeWithTag("account_session_status").assertTextContains("待检测")

        composeRule.onNodeWithTag("account_settings_list")
            .performScrollToNode(hasTestTag("account_verify_current"))
        composeRule.onNodeWithTag("account_verify_current").performClick()
        assertEquals(1, calls)

        composeRule.runOnIdle { status = SessionValidityStatus.CHECKING }
        composeRule.onNodeWithTag("account_session_status").assertTextContains("检测中", substring = true)
        composeRule.onNodeWithTag("account_verify_current").assertIsNotEnabled()

        for ((value, label) in listOf(
            SessionValidityStatus.ONLINE to "登录有效",
            SessionValidityStatus.EXPIRED to "需重新验证",
            SessionValidityStatus.LOGGED_OUT to "未登录",
            SessionValidityStatus.FAILED to "需重新验证",
        )) {
            composeRule.runOnIdle { status = value }
            composeRule.onNodeWithTag("account_session_status").assertTextContains(label)
        }
    }

    @Test
    fun errorBannerAndRemovingStateAreRendered() {
        composeRule.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "u1", screenName = "甲", isActive = true),
                        AccountSettingsItem(uid = "u2", screenName = "乙"),
                    ),
                    removingAccountUid = "u2",
                    errorMessage = "移除账号失败：本地存储被占用",
                )
            }
        }

        composeRule.onNodeWithTag("account_error_message").assertIsDisplayed()
        composeRule.onNodeWithTag("account_error_message").assertTextContains("移除账号失败：本地存储被占用")
        composeRule.onNodeWithTag("account_more_u2").assertIsNotEnabled()
    }

    @Test
    fun defensiveFilterDropsPlaceholderEntriesFromMixedList() {
        composeRule.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    accounts = listOf(
                        AccountSettingsItem(uid = "u1", screenName = "甲", isActive = true),
                        AccountSettingsItem(uid = "guest", screenName = "未登录用户"),
                        AccountSettingsItem(uid = "u2", screenName = "乙"),
                        AccountSettingsItem(uid = "u3", screenName = "本地账户"),
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("account_row_u1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("account_row_u2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("account_row_guest", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("account_row_u3", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("未登录用户").assertDoesNotExist()
    }
}
