package dev.rippo.app.ui.navigation

import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboApiException
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.ui.viewmodel.MessageViewModel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeiboMessageDataSourceTest {

    @Test
    fun loadKeepsSuccessfulSublistsWhenIndividualEndpointsFail() = runBlocking {
        val fixture = startFixture()
        try {
            // 第一次：mentions 失败，comment / like 成功
            fixture.failTabs.value = setOf("mentions")
            val partial = fixture.dataSource.load()
            assertTrue(partial.mentions.isEmpty())
            assertEquals(listOf("comment-1"), partial.comments.map { it.id })
            assertEquals(listOf("like-1"), partial.likes.map { it.id })
            assertEquals(0, partial.unreadCounts.mentions)
            assertEquals(1, partial.unreadCounts.comments)
            assertEquals(1, partial.unreadCounts.likes)
            assertTrue(partial.comments.single().isUnread)

            // 第二次：like 失败，mentions / comment 成功，互不拖累
            fixture.failTabs.value = setOf("like")
            val partial2 = fixture.dataSource.load()
            assertEquals(listOf("mentions-1"), partial2.mentions.map { it.id })
            assertEquals(listOf("comment-1"), partial2.comments.map { it.id })
            assertTrue(partial2.likes.isEmpty())
            assertEquals(1, partial2.unreadCounts.mentions)
            assertEquals(0, partial2.unreadCounts.likes)
        } finally {
            fixture.server.shutdown()
        }
    }

    @Test
    fun loadThrowsWhenAllThreeEndpointsFail() = runBlocking {
        val fixture = startFixture()
        try {
            fixture.failTabs.value = setOf("mentions", "comment", "like")
            val error = runCatching { fixture.dataSource.load() }.exceptionOrNull()
            assertTrue("三路全失败应抛异常，实际=$error", error is WeiboApiException)
            assertEquals(500, (error as WeiboApiException).httpStatus)
        } finally {
            fixture.server.shutdown()
        }
    }

    @Test
    fun loadPropagatesCancellationInsteadOfSwallowingToEmptySnapshot() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(notificationJson("slow", unread = false))
                        // 只需大于 150ms 取消时间；控制在 MockWebServer 5s shutdown 宽限内。
                        .setBodyDelay(2, TimeUnit.SECONDS)
            }
            val dataSource = WeiboMessageDataSource(actionApi(server), validCookieStore())

            val startMs = System.currentTimeMillis()
            val caught = runCatching {
                withTimeout(150L) { dataSource.load() }
            }.exceptionOrNull()
            val elapsedMs = System.currentTimeMillis() - startMs

            assertTrue("外层取消必须以 CancellationException 传播，实际=$caught", caught is CancellationException)
            assertTrue("取消应及时生效而非等待接口超时（耗时 ${elapsedMs}ms）", elapsedMs < 3_000L)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadThrowsNonCancellationExceptionWhenAllRequestsTimeOut() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(notificationJson("slow_timeout", unread = false))
                        // 大于 3.5s 自超时但小于 MockWebServer 5s shutdown 宽限，避免 teardown 竞态。
                        .setBodyDelay(4, TimeUnit.SECONDS)
            }
            val dataSource = WeiboMessageDataSource(actionApi(server), validCookieStore())

            // 外层 6s 护栏应远晚于内层单路 3.5s 超时触发：load 应在 ~3.5s 抛出非 CancellationException。
            val error = runCatching {
                withTimeout(6_000L) { dataSource.load() }
            }.exceptionOrNull()
            assertTrue("三路均超时须抛非取消异常供上层写 loadFailure，实际=$error", error != null && error !is CancellationException)
            assertTrue("超时失败应归类为网络 IO 异常，实际=$error", error is java.io.IOException)

            // 经 MessageViewModel 消费时应写入非空 loadFailure 与错误文案（而非当取消重抛静默空态）。
            val viewModel = MessageViewModel(dataSource, coroutineScope = this)
            val failedState = withTimeout(8_000L) {
                viewModel.uiState.first { it.loadFailure != null }
            }
            assertEquals(OnlineFailureKind.OFFLINE, failedState.loadFailure)
            assertTrue(viewModel.errorMessage.value.orEmpty().isNotBlank())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadPrefersRealServerErrorOverTimeoutWhenAllFail() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return when (tabForPath(request.path)) {
                        "comment" -> MockResponse().setResponseCode(500).setBody("server error")
                        "chat" -> emptyListJson()
                        else -> MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody(notificationJson("slow_${tabForPath(request.path)}", unread = false))
                            .setBodyDelay(4, TimeUnit.SECONDS)
                    }
                }
            }
            val dataSource = WeiboMessageDataSource(actionApi(server), validCookieStore())
            val error = runCatching {
                withTimeout(6_000L) { dataSource.load() }
            }.exceptionOrNull()
            assertTrue("混合全失败应优先抛真实接口 500 而非超时 IO，实际=$error", error is WeiboApiException)
            assertEquals(500, (error as WeiboApiException).httpStatus)
            assertTrue(error.message.orEmpty().contains("HTTP 500"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadMapsChatConversationsAndSumsDirectMessageUnread() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val requestedPaths = mutableListOf<String>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    synchronized(requestedPaths) { requestedPaths += request.path.orEmpty() }
                    if (tabForPath(request.path) == "chat") {
                        return jsonResponse(
                            """{"ok":1,"data":[""" +
                                """{"id":"chat-1","user":{"id":"friend-1","screen_name":"好友甲"},"last_message":{"text":"晚上好","created_at":"2026-12-27 10:00:00"},"unread":3},""" +
                                """{"id":"chat-2","user":{"id":"friend-2","screen_name":"好友乙"},"last_message":{"text":"好的","created_at":"1719900000"},"unread":2}""" +
                                """]}"""
                        )
                    }
                    return jsonResponse(notificationJson("n-1", unread = true))
                }
            }
            val dataSource = WeiboMessageDataSource(actionApi(server), validCookieStore())
            val snapshot = dataSource.load()
            // 严格核验聊天列表走 /message/msglist?page=（不再无 uid 调 /api/chat/list）
            val chatRequests = synchronized(requestedPaths) {
                requestedPaths.filter { it.substringBefore('?').endsWith("/message/msglist") }
            }
            assertEquals(1, chatRequests.size)
            assertTrue("chat 请求须带 page=1，实际=$chatRequests", chatRequests.single().contains("page=1"))
            assertTrue(requestedPaths.none { it.substringBefore('?').endsWith("/api/chat/list") })
            assertEquals(listOf("chat-1", "chat-2"), snapshot.conversations.map { it.id })
            val first = snapshot.conversations.first()
            assertEquals("friend-1", first.peer.id)
            assertEquals("好友甲", first.peer.screenName)
            assertEquals("晚上好", first.lastMessage)
            assertTrue(first.timeText.isNotBlank())
            assertEquals(3, first.unreadCount)
            assertEquals(5, snapshot.unreadCounts.directMessages)
            // 通知分区不受会话接入影响
            assertEquals(1, snapshot.mentions.size)
            assertEquals(1, snapshot.unreadCounts.mentions)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun chatFailureIsIsolatedAndChatSuccessDoesNotMaskNotificationAllFail() = runBlocking {
        val fixture = startFixture()
        try {
            // 1) 聊天失败，通知正常：仅空会话，不抛、不隐藏通知
            fixture.failTabs.value = setOf("chat")
            val chatFailed = fixture.dataSource.load()
            assertTrue(chatFailed.conversations.isEmpty())
            assertEquals(0, chatFailed.unreadCounts.directMessages)
            assertEquals(1, chatFailed.mentions.size)
            assertEquals(1, chatFailed.comments.size)
            assertEquals(1, chatFailed.likes.size)
        } finally {
            fixture.server.shutdown()
        }

        // 2) 聊天成功，三路通知全部失败：仍然抛通知异常，聊天成功不掩盖全失败
        val server = MockWebServer()
        server.start()
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (tabForPath(request.path) == "chat") {
                        return jsonResponse(
                            """{"ok":1,"data":[{"id":"c1","user":{"id":"u9","screen_name":"九"},"last_message":{"text":"hi","created_at":"2026-12-27 11:00:00"},"unread":4}]}"""
                        )
                    }
                    return MockResponse().setResponseCode(500).setBody("server error")
                }
            }
            val dataSource = WeiboMessageDataSource(actionApi(server), validCookieStore())
            val error = runCatching { dataSource.load() }.exceptionOrNull()
            assertTrue(error is WeiboApiException)
        } finally {
            server.shutdown()
        }
    }

    private fun jsonResponse(body: String): MockResponse =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body)

    private fun emptyListJson(): MockResponse = jsonResponse("""{"ok":1,"data":{"list":[]}}""")

    /** 映射 W4-1 真实接口路径（不含 query）到测试内部 tab 键。 */
    private fun tabForPath(rawPath: String?): String {
        val path = rawPath.orEmpty().substringBefore('?')
        return when {
            path.endsWith("/message/msglist") -> "chat"
            path.endsWith("/message/mentionsAt") -> "mentions"
            path.endsWith("/message/cmt") -> "comment"
            path.endsWith("/message/attitude") -> "like"
            else -> path.substringAfterLast('/')
        }
    }

    private class MutableHolder<T>(var value: T)

    private class MessageFixture(
        val server: MockWebServer,
        val dataSource: WeiboMessageDataSource,
        val failTabs: MutableHolder<Set<String>>,
    )

    private fun startFixture(): MessageFixture {
        val server = MockWebServer()
        server.start()
        val failTabs = MutableHolder(emptySet<String>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val tab = tabForPath(request.path)
                if (tab == "chat") {
                    return if ("chat" in failTabs.value) {
                        MockResponse().setResponseCode(500).setBody("chat error")
                    } else {
                        emptyListJson()
                    }
                }
                if (tab in failTabs.value) {
                    return MockResponse().setResponseCode(500).setBody("server error")
                }
                return MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(notificationJson("${tab}-1", unread = true))
            }
        }
        val dataSource = WeiboMessageDataSource(actionApi(server), validCookieStore())
        return MessageFixture(server, dataSource, failTabs)
    }

    private fun actionApi(server: MockWebServer): WeiboActionApi {
        val baseUrl = server.url("").toString().trimEnd('/')
        return WeiboActionApi(
            httpClient = OkHttpClient(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
        )
    }

    private fun notificationJson(id: String, unread: Boolean): String =
        """{"ok":1,"data":{"list":[{"idstr":"$id","text":"测试通知 $id","unread":$unread,"created_at":"1 分钟前","user":{"idstr":"u_$id","screen_name":"用户$id"},"status":{"idstr":"p_$id"}}]}}"""

    private fun validCookieStore(): SecureCookieStore = SecureCookieStore(
        MessageKvStorage(),
        PassThroughCipher(),
    ).apply {
        saveEntries(
            "u1",
            listOf(CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/")),
        )
    }

    private class MessageKvStorage : KeyValueStorage {
        private val values = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
        override fun remove(key: String) {
            values.remove(key)
        }
        override fun clear() {
            values.clear()
        }
    }

    private class PassThroughCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }
}
