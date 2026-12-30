package dev.rippo.app.ui.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.WeiboLoginFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 先验后清顺序回归（A1 Blocking-1 / NB-2）：
 * 手动路径提交时先经 onLoginCandidate 校验落盘，失败只展示分类文案、
 * 不走完成回调；成功才在清理后回调完成。夹具凭据为虚构值。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoginScreenSubmitFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val fakeCookie = "SUB=_2A25_test_cookie; SUBP=0033WrSXqP"

    @Test
    fun manualSubmit_verifyFailureShowsKindMessageWithoutCompleting() {
        var completed = false
        var legacySubmitted: String? = null
        var verifyCalls = 0

        composeRule.setContent {
            RippoTheme {
                LoginScreen(
                    onCookieSubmitted = { legacySubmitted = it },
                    onLoginCandidate = {
                        verifyCalls++
                        LoginSubmitOutcome.Failure(WeiboLoginFailureKind.RATE_LIMITED)
                    },
                    onLoginCompleted = { completed = true },
                )
            }
        }

        composeRule.onNodeWithTag("login_tab_manual").performClick()
        composeRule.onNodeWithTag("login_cookie_input").performTextInput(fakeCookie)
        composeRule.onNodeWithTag("login_cookie_submit").performClick()

        assertEquals(1, verifyCalls)
        assertFalse(completed)
        assertEquals(null, legacySubmitted)
        composeRule.onNodeWithText(WeiboLoginFailureKind.RATE_LIMITED.userMessage)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("login_cookie_retry_submit").assertIsDisplayed()
    }

    @Test
    fun manualSubmit_retryAfterFailureNowSucceedsAndCompletes() {
        var completed = false
        var verifyCalls = 0

        composeRule.setContent {
            RippoTheme {
                LoginScreen(
                    onCookieSubmitted = {},
                    onLoginCandidate = {
                        verifyCalls++
                        if (verifyCalls == 1) {
                            LoginSubmitOutcome.Failure(WeiboLoginFailureKind.NETWORK)
                        } else {
                            LoginSubmitOutcome.Success
                        }
                    },
                    onLoginCompleted = { completed = true },
                )
            }
        }

        composeRule.onNodeWithTag("login_tab_manual").performClick()
        composeRule.onNodeWithTag("login_cookie_input").performTextInput(fakeCookie)
        composeRule.onNodeWithTag("login_cookie_submit").performClick()

        assertFalse(completed)
        composeRule.onNodeWithTag("login_cookie_retry_submit").performClick()

        assertEquals(2, verifyCalls)
        assertTrue(completed)
    }

    @Test
    fun manualSubmit_verifySuccessCompletes() {
        val events = mutableListOf<String>()

        composeRule.setContent {
            RippoTheme {
                LoginScreen(
                    onCookieSubmitted = {},
                    onLoginCandidate = {
                        events += "verify"
                        LoginSubmitOutcome.Success
                    },
                    onLoginCompleted = { events += "completed" },
                )
            }
        }

        composeRule.onNodeWithTag("login_tab_manual").performClick()
        composeRule.onNodeWithTag("login_cookie_input").performTextInput(fakeCookie)
        composeRule.onNodeWithTag("login_cookie_submit").performClick()

        assertEquals(listOf("verify", "completed"), events)
    }
}
