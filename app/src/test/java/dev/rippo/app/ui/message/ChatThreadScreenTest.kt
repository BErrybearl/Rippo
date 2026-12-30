package dev.rippo.app.ui.message

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.ChatMessage
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.ui.viewmodel.ChatThreadLoadState
import dev.rippo.app.ui.viewmodel.ChatThreadUiState
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatThreadScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun loadingStateRendersWithInputBar() {
        composeRule.setContent {
            RippoTheme {
                ChatThreadScreen(
                    state = ChatThreadUiState(peerUid = "p1", peerName = "阿七", loadState = ChatThreadLoadState.LOADING),
                    onInputChange = {},
                    onSendClick = {},
                    onRetryClick = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("chat_thread_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_thread_input_bar").assertIsDisplayed()
    }

    @Test
    fun errorStateRendersAndRetryClickInvokesCallback() {
        var retries = 0
        composeRule.setContent {
            RippoTheme {
                ChatThreadScreen(
                    state = ChatThreadUiState(
                        peerUid = "p1",
                        loadState = ChatThreadLoadState.EMPTY,
                        loadFailureKind = OnlineFailureKind.OFFLINE,
                    ),
                    onInputChange = {},
                    onSendClick = {},
                    onRetryClick = { retries++ },
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("chat_thread_error").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun emptyStateRendersWithInputBar() {
        composeRule.setContent {
            RippoTheme {
                ChatThreadScreen(
                    state = ChatThreadUiState(peerUid = "p1", loadState = ChatThreadLoadState.EMPTY),
                    onInputChange = {},
                    onSendClick = {},
                    onRetryClick = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("chat_thread_empty").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_thread_input_bar").assertIsDisplayed()
    }

    @Test
    fun bubblesAlignByFromMeAndSendInputCallbacksWork() {
        var lastInput = ""
        var sends = 0
        var backs = 0
        composeRule.setContent {
            RippoTheme {
                ChatThreadScreen(
                    state = ChatThreadUiState(
                        peerUid = "peer-a",
                        peerName = "朋友甲",
                        messages = listOf(
                            ChatMessage(id = "b-peer", text = "左边的对方气泡", fromMe = false),
                            ChatMessage(id = "b-self", text = "右边的我的气泡", fromMe = true),
                        ),
                        input = "已写好的内容",
                        loadState = ChatThreadLoadState.READY,
                    ),
                    onInputChange = { lastInput = it },
                    onSendClick = { sends++ },
                    onRetryClick = {},
                    onBack = { backs++ },
                )
            }
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val peerBounds = composeRule.onNodeWithTag("chat_bubble_b-peer").fetchSemanticsNode().boundsInRoot
        val selfBounds = composeRule.onNodeWithTag("chat_bubble_b-self").fetchSemanticsNode().boundsInRoot
        assertTrue("对方气泡应靠左", peerBounds.left - rootBounds.left < rootBounds.width * 0.2f)
        assertTrue("我的气泡应靠右", rootBounds.right - selfBounds.right < rootBounds.width * 0.2f)
        assertTrue(selfBounds.right > peerBounds.right)

        composeRule.onNodeWithTag("chat_thread_send").assertIsEnabled().performClick()
        assertEquals(1, sends)
        composeRule.onNodeWithTag("chat_thread_back").performClick()
        assertEquals(1, backs)
        // performTextInput 走 InsertTextAtCursor 会在已有文本上拼接，这里用 performTextReplacement 精确替换
        composeRule.onNodeWithTag("chat_thread_input").performTextReplacement("追加")
        assertEquals("追加", lastInput)
    }

    @Test
    fun sendButtonDisabledWhenInputIsBlank() {
        composeRule.setContent {
            RippoTheme {
                ChatThreadScreen(
                    state = ChatThreadUiState(peerUid = "p", input = "", loadState = ChatThreadLoadState.EMPTY),
                    onInputChange = {},
                    onSendClick = {},
                    onRetryClick = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("chat_thread_send").assertIsNotEnabled()
    }

    @Test
    fun inputBarKeepsSurfaceToBottomWhileAvoidingNavigationBarInset() {
        var hostView: android.view.View? = null
        var navBarPx = 0
        var rowPaddingPx = 0f
        composeRule.setContent {
            val density = LocalDensity.current
            hostView = LocalView.current
            navBarPx = with(density) { 24.dp.roundToPx() }
            rowPaddingPx = with(density) { 8.dp.toPx() }
            RippoTheme {
                ChatThreadScreen(
                    state = ChatThreadUiState(
                        peerUid = "p",
                        messages = listOf(ChatMessage(id = "m", text = "hi", fromMe = false)),
                        loadState = ChatThreadLoadState.READY,
                    ),
                    onInputChange = {},
                    onSendClick = {},
                    onRetryClick = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx))
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(hostView!!, insets)
        }
        composeRule.waitForIdle()

        val screenBottom = composeRule.onNodeWithTag("chat_thread_screen").fetchSemanticsNode().boundsInRoot.bottom
        val inputBarBottom = composeRule.onNodeWithTag("chat_thread_input_bar").fetchSemanticsNode().boundsInRoot.bottom
        val inputContentBottom = composeRule.onNodeWithTag("chat_thread_input_content").fetchSemanticsNode().boundsInRoot.bottom
        val inputFieldBounds = composeRule.onNodeWithTag("chat_thread_input").fetchSemanticsNode().boundsInRoot
        val sendButtonBounds = composeRule.onNodeWithTag("chat_thread_send").fetchSemanticsNode().boundsInRoot
        // Surface 底边铺到屏幕底部；内容区严格避让手势区（底距≈navBarPx）；输入框与发送按钮在行内垂直居中
        // 且整体高于手势区（Row 高度由更高的发送 Button 决定，输入框居中于 Row，底边高于 content 底）。
        assertTrue(abs(screenBottom - inputBarBottom) < 3f)
        assertTrue(abs((screenBottom - inputContentBottom) - navBarPx) < 4f)
        assertTrue(screenBottom - inputFieldBounds.bottom >= navBarPx + rowPaddingPx)
        assertTrue(abs(inputFieldBounds.center.y - sendButtonBounds.center.y) < 2f)
    }

    @Test
    fun routeLoadsAndSendsThroughRealWeiboActionApi() {
        val server = MockWebServer()
        server.start()
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty().substringBefore('?')
                    return when {
                        path.endsWith("/api/chat/list") -> MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody(
                                """{"ok":1,"data":{"data":[""" +
                                    """{"id":"m-1","text":"对方说你好","from_uid":"peer-7","created_at":"2026-12-27 10:00:00"},""" +
                                    """{"id":"m-2","text":"我回过的话","from_uid":"self-u","created_at":"2026-12-27 10:01:00"}""" +
                                    """]}}"""
                            )
                        path.endsWith("/api/chat/send") -> MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"ok":1,"data":{"idstr":"srv-100"}}""")
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            val baseUrl = server.url("").toString().trimEnd('/')
            val api = WeiboActionApi(
                httpClient = OkHttpClient(),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl,
                xsrfProvider = { "st-token" },
            )
            var backs = 0
            composeRule.setContent {
                RippoTheme {
                    ChatThreadRoute(
                        peerUid = "peer-7",
                        peerName = "好友七",
                        actionApi = api,
                        onBack = { backs++ },
                    )
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("chat_text_m-1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("对方说你好").assertIsDisplayed()
            composeRule.onNodeWithText("我回过的话").assertIsDisplayed()

            composeRule.onNodeWithTag("chat_thread_input").performTextInput("你好，测试发送")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("chat_thread_send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("chat_text_srv-100").fetchSemanticsNodes().isNotEmpty()
            }
            // 节点 Text 合并了 placeholder，直接断言 EditableText 已清空
            val editable = composeRule.onNodeWithTag("chat_thread_input").fetchSemanticsNode()
                .config[SemanticsProperties.EditableText].text
            assertEquals("", editable)

            val first = server.takeRequest(1, TimeUnit.SECONDS)
            val second = server.takeRequest(1, TimeUnit.SECONDS)
            assertNotNull(first)
            assertNotNull(second)
            assertTrue(first!!.requestUrl?.encodedPath.orEmpty().endsWith("/api/chat/list"))
            assertEquals("peer-7", first.requestUrl?.queryParameter("uid"))
            assertTrue(second!!.method == "POST")
            val sentBody = second.body.readUtf8()
            assertTrue("send form 应含 uid 与 st，实际=$sentBody", sentBody.contains("uid=peer-7") && sentBody.contains("st=st-token") && sentBody.contains("content="))

            composeRule.onNodeWithTag("chat_thread_back").performClick()
            assertEquals(1, backs)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun routeWithNullActionApiShowsErrorWithoutCrashing() {
        composeRule.setContent {
            RippoTheme {
                ChatThreadRoute(
                    peerUid = "peer-9",
                    peerName = "无容器",
                    actionApi = null,
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_thread_error").assertIsDisplayed()
    }
}
