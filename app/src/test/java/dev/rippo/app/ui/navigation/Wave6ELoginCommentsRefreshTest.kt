package dev.rippo.app.ui.navigation

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboLoginVerifier
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.repo.FeedRepository as DomainFeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * W6E 回归：详情评论 NEED_LOGIN → 去登录 → 手动 Cookie 校验成功 → 返回同一详情项；
 * 会话变化必须让该详情项的评论加载缓存失效并自动重拉、清掉旧错误态。
 * 普通看图/详情返回不失效（由 Wave6EImageScrollRestorationTest 覆盖）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wave6ELoginCommentsRefreshTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: SecureCookieStore
    private lateinit var container: RippoContainer

    @Volatile
    private var commentCalls = 0

    @Volatile
    private var configCalls = 0

    private val targetPost = RippoPost(
        id = "need_login_post",
        author = RippoUser(id = "author", screenName = "登录回归博主"),
        text = "用于 NEED_LOGIN 后自动重拉评论的测试微博",
        createdAt = "2026-12-26T01:00:00Z",
        commentsCount = 1,
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl
                val path = url?.encodedPath.orEmpty()
                return when {
                    path == "/api/config" -> {
                        configCalls += 1
                        MockResponse()
                            .setResponseCode(200)
                            .setBody(
                                """{"ok":1,"data":{"uid":"200002","login":true,"st":"synthetic-new-session-st","user":{"id":200002,"screen_name":"新会话用户"}}}"""
                            )
                    }

                    path == "/ajax/profile/info" ->
                        MockResponse().setResponseCode(404).setBody("{}")

                    path == "/ajax/statuses/buildComments" &&
                        url?.queryParameter("id") == targetPost.id -> {
                        commentCalls += 1
                        if (commentCalls == 1) {
                            // 会话无效但本地仍有旧 Cookie：服务端 ok=-100 映射 NEED_LOGIN。
                            MockResponse()
                                .setResponseCode(200)
                                .setBody("""{"ok":-100,"msg":"请先登录"}""")
                        } else {
                            MockResponse()
                                .setResponseCode(200)
                                .setBody(
                                    """{"ok":1,"data":[{"id":"c1","text":"登录成功后恢复的评论","created_at":"2026-12-26","like_counts":3,"user":{"id":10,"screen_name":"恢复评论用户"}}]}"""
                                )
                        }
                    }

                    else -> MockResponse().setResponseCode(500).setBody("{}")
                }
            }
        }
        server.start()

        val context = ApplicationProvider.getApplicationContext<Context>()
        container = RippoContainer(context)
        cookieStore = SecureCookieStore(InMemoryStorage(), PlainCipher())
        // 旧会话仍有效于本地，但服务端返回需要重新登录。
        cookieStore.saveEntries(
            uid = "100001",
            entries = listOf(
                CookieEntry(name = "SUB", value = "old_sub", domain = ".weibo.cn", path = "/"),
            ),
        )

        val baseUrl = server.url("").toString().trimEnd('/')
        val actionApi = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
            xsrfProvider = { "synthetic-mobile-st" },
            webXsrfProvider = { "synthetic-web-xsrf" },
        )
        val verifier = WeiboLoginVerifier(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            configUrl = "$baseUrl/api/config",
            profileUrlForUid = { uid -> "$baseUrl/ajax/profile/info?uid=$uid" },
        )
        val feedRepository = DomainFeedRepository(
            remoteSource = object : TimelineRemoteSource {
                private val page = TimelinePage(
                    posts = listOf(targetPost),
                    nextMaxId = null,
                    hasMore = false,
                )

                override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage = page
                override suspend fun fetchGroups(): List<FeedGroup> = emptyList()
                override suspend fun fetchGroupTimeline(
                    groupId: String,
                    maxId: String?,
                    count: Int,
                ): TimelinePage = page
            },
            filterEvaluator = object : PostFilterEvaluator {
                override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean = false
            },
            readPositionStore = object : ReadPositionStore {
                private var lastPostId: String? = null
                override suspend fun saveLastReadPostId(groupId: String, postId: String) {
                    lastPostId = postId
                }

                override suspend fun getLastReadPostId(groupId: String): String? = lastPostId
                override suspend fun clearLastReadPostId(groupId: String) {
                    lastPostId = null
                }
            },
        )

        // RippoContainer 的依赖是延迟单例；测试用内存 Cookie/离线 API/离线时间线替换掉
        // Android Keystore 与真实微博网络，其余 Room/Preferences 使用 Robolectric 环境。
        container.injectLazy("cookieStore", cookieStore)
        container.injectLazy("weiboActionApi", actionApi)
        container.injectLazy("weiboLoginVerifier", verifier)
        container.injectLazy("feedRepository", feedRepository)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun detailNeedLoginThenLoginSuccessRefetchesCommentsAndClearsError() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    container = container,
                    visibleTabs = listOf(UiBottomTab.HOME),
                )
            }
        }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("post_body_${targetPost.id}", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("post_body_${targetPost.id}", useUnmergedTree = true)
            .performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("detail_error_state").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertTrue("首次评论请求应失败（NEED_LOGIN）", commentCalls == 1)
        composeRule.onNodeWithText("去登录").assertIsDisplayed()

        composeRule.onNodeWithText("去登录").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("login_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("login_tab_manual").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_cookie_input")
            .performTextInput("SUB=manual_new_sub; SUBP=manual_new_subp")
        composeRule.onNodeWithTag("login_cookie_submit").performClick()

        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithTag("login_screen").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithTag("detail_comment_c1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        assertTrue("登录应经过校验端点", configCalls >= 1)
        assertTrue("登录成功返回详情后应自动重拉评论（calls=$commentCalls）", commentCalls >= 2)
        assertTrue("登录后应保存新会话", cookieStore.hasValidSession())
        composeRule.onNodeWithTag("detail_comment_c1").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_error_state").assertDoesNotExist()
        composeRule.onNodeWithText("去登录").assertDoesNotExist()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("登录成功后恢复的评论", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun RippoContainer.injectLazy(propertyName: String, value: Any) {
        val fields = RippoContainer::class.java.declaredFields
        val field = fields.firstOrNull { it.name == "$propertyName\$delegate" }
            ?: fields.firstOrNull {
                it.name.startsWith(propertyName) && it.name.endsWith("\$delegate")
            }
            ?: error("未找到 RippoContainer.$propertyName 的 lazy 委托字段：${fields.map { it.name }}")
        field.isAccessible = true
        field.set(this, lazyOf(value))
    }

    private class InMemoryStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }

        override fun remove(key: String) {
            map.remove(key)
        }

        override fun clear() {
            map.clear()
        }
    }

    private class PlainCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }
}
