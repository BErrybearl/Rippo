package dev.rippo.app.ui.navigation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.ui.profile.AccountSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wave 6B：MainDrawerContent 账号区只渲染真实账号；0 账号时显示干净「尚未登录账号」
 * 与登录 / 导入 Cookie 主入口，不出现 guest / 本地账户占坑行。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainDrawerContentWave6BTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyAccountsExpandedShowsCleanNotLoggedInAndPrimaryEntriesWithoutGuestRow() {
        var addCalls = 0
        var importCalls = 0
        composeRule.setContent {
            MaterialTheme {
                MainDrawerContent(
                    state = MainDrawerUiState(
                        displayName = "测试用户",
                        accounts = listOf(
                            AccountSummary("guest", "未登录用户", isActive = false),
                            AccountSummary("local", "本地账户", isActive = false),
                        ),
                    ),
                    callbacks = MainDrawerCallbacks(
                        onAddAccount = { addCalls++ },
                        onImportCookie = { importCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("drawer_account_hint", useUnmergedTree = true).assertTextContains("尚未登录账号")
        composeRule.onNodeWithTag("drawer_account_switch_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drawer_account_empty").assertIsDisplayed()
        composeRule.onNodeWithText("未登录用户").assertDoesNotExist()
        composeRule.onNodeWithText("本地账户").assertDoesNotExist()
        composeRule.onNodeWithTag("drawer_account_item_guest", useUnmergedTree = true).assertDoesNotExist()

        composeRule.onNodeWithTag("drawer_add_account").performClick()
        assertEquals(1, addCalls)
        composeRule.onNodeWithTag("drawer_account_import_cookie").performClick()
        assertEquals(1, importCalls)
    }

    @Test
    fun realAccountsAreListedAndPlaceholdersAreFilteredOut() {
        var switched: String? = null
        composeRule.setContent {
            MaterialTheme {
                MainDrawerContent(
                    state = MainDrawerUiState(
                        displayName = "测试用户",
                        accounts = listOf(
                            AccountSummary("u1", "甲", isActive = true),
                            AccountSummary("guest", "未登录用户", isActive = false),
                            AccountSummary("u2", "乙", isActive = false),
                        ),
                    ),
                    callbacks = MainDrawerCallbacks(onSwitchAccount = { switched = it }),
                )
            }
        }

        composeRule.onNodeWithTag("drawer_account_hint", useUnmergedTree = true).assertTextContains("已登录 1 / 2 个账号")
        composeRule.onNodeWithTag("drawer_account_switch_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drawer_account_item_u1").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_account_item_u2").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_account_item_guest", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("drawer_account_empty").assertDoesNotExist()

        composeRule.onNodeWithTag("drawer_account_item_u2").performClick()
        assertEquals("u2", switched)
        assertTrue(switched == "u2")
    }
}
