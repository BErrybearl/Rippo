package dev.rippo.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.SessionStatus
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.data.repo.FeedRepository as DomainFeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.RoomAccountRegistry
import dev.rippo.app.data.repo.RoomDraftStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.compose.ComposeDraft
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposeVisibility
import dev.rippo.app.ui.navigation.RippoMainShell
import dev.rippo.app.ui.navigation.RoomComposeDraftStore
import dev.rippo.app.ui.navigation.RoomProfileDataSource
import dev.rippo.app.ui.navigation.WeiboDiscoverDataSource
import dev.rippo.app.ui.navigation.WeiboMessageDataSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * R1-6 会话快照接线回归：
 * 1) DECRYPT_FAILED 不得被静默当作未登录 —— 常驻重登提示条 + 「重新登录」直达登录页；
 * 2) 组合层经 sessionSnapshotFlow 实时跟随 ABSENT → PRESENT → ABSENT，旧行为不变；
 * 3) 数据源/草稿/资料层改用快照后，门禁、切号 uid 与游客回退与旧行为一致。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionSnapshotWiringTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var dbToClose: RippoDatabase? = null

    @After
    fun tearDown() {
        dbToClose?.close()
        dbToClose = null
    }

    @Test
    fun decryptFailedStore_showsReloginBanner_andActionOpensLogin() {
        // 真实坏档：先用正常加解密写入会话，再让解密抛错（模拟 Keystore 密钥失效），绝非手造状态。
        val storage = InMemoryStorage()
        seedValidSession(storage, "100001", "sub_broken")
        val brokenStore = SecureCookieStore(storage, FailingDecryptCipher())
        assertEquals(SessionStatus.DECRYPT_FAILED, brokenStore.sessionStatus())
        assertFalse(brokenStore.sessionSnapshotFlow.value.hasValidSession)

        val container = newContainer(brokenStore)
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    container = container,
                    visibleTabs = listOf(UiBottomTab.HOME),
                )
            }
        }

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("session_decrypt_failed_banner")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("session_decrypt_failed_banner").assertIsDisplayed()
        composeRule.onNodeWithText("登录凭据无法读取").assertIsDisplayed()
        composeRule.onNodeWithText("本机保存的加密凭据解密失败，请重新登录以恢复账号。").assertIsDisplayed()
        // 不得静默当游客：首页同时保持未登录态（fail-closed），但已明确告知是凭据读取失败。
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("feed_login_card").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("session_decrypt_failed_relogin").assertIsDisplayed().performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("login_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        // 已进入登录页：提示条收起，避免遮挡登录表单（返回到主界面且仍失败时会再次出现）。
        composeRule.onNodeWithTag("session_decrypt_failed_banner").assertDoesNotExist()
    }

    @Test
    fun sessionSnapshotFlow_drivesMainShellLiveAcrossAbsentPresentAndCleared() {
        val store = SecureCookieStore(InMemoryStorage(), PlainCipher())
        val container = newContainer(store)
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    container = container,
                    visibleTabs = listOf(UiBottomTab.HOME),
                )
            }
        }

        // ABSENT：与旧行为一致 —— 无解密失败提示，首页显示未登录卡片。
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("feed_login_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("session_decrypt_failed_banner").assertDoesNotExist()
        composeRule.onNodeWithText("登录后查看关注时间线").assertIsDisplayed()

        // 写入有效会话：快照流推送 hasValidSession=true，无需重建 MainShell 即切到已登录空态。
        composeRule.runOnIdle {
            store.saveEntries(
                "100001",
                listOf(CookieEntry(name = "SUB", value = "sub_live", domain = ".weibo.cn", path = "/")),
            )
        }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("feed_login_card").fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("暂时还没有新微博").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("session_decrypt_failed_banner").assertDoesNotExist()

        // 退出清空：快照回落 false，首页回到未登录卡片，仍不出现解密失败提示。
        composeRule.runOnIdle { store.clearSession() }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("feed_login_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("session_decrypt_failed_banner").assertDoesNotExist()
    }

    @Test
    fun discoverAndMessageDataSources_gateOnSessionSnapshot() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path.startsWith("/ajax/side/hotSearch") -> jsonResponse(
                            """{"ok":1,"data":{"realtime":[{"word":"普通热搜","num":"12345","realpos":1,"label_name":"热"},{"word":"推广热搜","num":"999","realpos":2,"is_ad":1}]}}"""
                        )

                        else -> jsonResponse("""{"ok":1,"data":{"list":[]}}""")
                    }
                }
            }
            val baseUrl = server.url("").toString().trimEnd('/')
            val api = WeiboActionApi(
                httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl,
                xsrfProvider = { "test-st" },
                webXsrfProvider = { "test-web-st" },
            )
            val store = SecureCookieStore(InMemoryStorage(), PlainCipher())
            val discover = WeiboDiscoverDataSource(api, store)
            val message = WeiboMessageDataSource(api, store)

            // 未登录（ABSENT）：快照门禁直接返回空，不空发网络请求。
            assertTrue(discover.loadHotSearches().isEmpty())
            val loggedOut = message.load()
            assertTrue(loggedOut.mentions.isEmpty())
            assertTrue(loggedOut.comments.isEmpty())
            assertTrue(loggedOut.likes.isEmpty())
            assertTrue(loggedOut.conversations.isEmpty())
            assertEquals(0, server.requestCount)

            // 有效会话：同一 dataSource 实例无需重建，快照变为有效后正常拉取。
            store.saveEntries(
                "200001",
                listOf(CookieEntry(name = "SUB", value = "sub_ok", domain = ".weibo.cn", path = "/")),
            )
            val hot = discover.loadHotSearches()
            assertEquals(listOf("普通热搜", "推广热搜"), hot.map { it.title })
            assertEquals(listOf(false, true), hot.map { it.isPromoted })
            assertEquals(1, server.requestCount)

            // 清空会话：快照回落，门禁重新生效且不再发请求。
            store.clearSession()
            assertTrue(discover.loadHotSearches().isEmpty())
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun profileDataSourceAndDraftStore_followSnapshotUidAcrossAccountSwitch() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        try {
            val registry = RoomAccountRegistry(db.accountDao())
            registry.register(
                uid = "u1",
                screenName = "Alice",
                encryptedTokenRef = "ref-u1",
                isActive = true,
                lastUsedAtMillis = 100L,
                followCount = 12L,
                followerCount = 34L,
            )
            registry.register(
                uid = "u2",
                screenName = "Bob",
                encryptedTokenRef = "ref-u2",
                isActive = false,
                lastUsedAtMillis = 200L,
                followCount = 56L,
                followerCount = 78L,
            )

            val store = SecureCookieStore(InMemoryStorage(), PlainCipher())
            // 先写 u2 再写 u1：两个账号桶都在，且当前激活 u1。
            store.saveEntries("u2", listOf(CookieEntry("SUB", "sub_u2", ".weibo.cn", "/")))
            store.saveEntries("u1", listOf(CookieEntry("SUB", "sub_u1", ".weibo.cn", "/")))
            assertEquals("u1", store.sessionSnapshotFlow.value.uid)
            assertTrue(store.sessionSnapshotFlow.value.hasValidSession)

            val profile = RoomProfileDataSource(registry, store)
            val u1Snapshot = profile.loadAccount(null)
            assertEquals("u1", u1Snapshot.activeAccount.user.id)
            assertEquals("Alice", u1Snapshot.activeAccount.user.screenName)
            assertEquals(12, u1Snapshot.activeAccount.followingCount)

            val drafts = RoomDraftStore(db.draftDao())
            val draftStore = RoomComposeDraftStore(drafts, store, targetPostId = null)
            draftStore.save(
                ComposeDraft(
                    mode = ComposeMode.NEW_POST,
                    text = "u1 的草稿",
                    visibility = ComposeVisibility.PUBLIC,
                    mediaCount = 0,
                )
            )
            assertEquals("u1 的草稿", drafts.getLatestAutosave("u1", DraftMode.POST)?.text)

            // 切号：真实 switchUid 推送快照 uid 变化；资料与草稿都跟随新 uid。
            assertTrue(store.switchUid("u2"))
            assertEquals("u2", store.sessionSnapshotFlow.value.uid)
            val u2Snapshot = profile.loadAccount("u2")
            assertEquals("u2", u2Snapshot.activeAccount.user.id)
            assertEquals("Bob", u2Snapshot.activeAccount.user.screenName)
            assertEquals(56, u2Snapshot.activeAccount.followingCount)
            draftStore.save(
                ComposeDraft(
                    mode = ComposeMode.NEW_POST,
                    text = "u2 的草稿",
                    visibility = ComposeVisibility.PUBLIC,
                    mediaCount = 0,
                )
            )
            assertEquals("u2 的草稿", drafts.getLatestAutosave("u2", DraftMode.POST)?.text)
            assertEquals("u1 的草稿", drafts.getLatestAutosave("u1", DraftMode.POST)?.text)

            // 清空会话：快照 uid 为空且无效；资料回退游客、草稿落 guest（与旧行为一致）。
            store.clearSession()
            assertNull(store.sessionSnapshotFlow.value.uid)
            assertFalse(store.sessionSnapshotFlow.value.hasValidSession)
            val guestSnapshot = profile.loadAccount(null)
            assertEquals("guest", guestSnapshot.activeAccount.user.id)
            assertTrue(guestSnapshot.activeAccount.user.screenName.contains("未登录"))
            draftStore.save(
                ComposeDraft(
                    mode = ComposeMode.NEW_POST,
                    text = "游客草稿",
                    visibility = ComposeVisibility.PUBLIC,
                    mediaCount = 0,
                )
            )
            assertEquals("游客草稿", drafts.getLatestAutosave("guest", DraftMode.POST)?.text)
            // 清空后旧账号桶里的草稿仍在（草稿存储按 uid 隔离，不随会话清空被误删）。
            assertEquals("u2 的草稿", drafts.getLatestAutosave("u2", DraftMode.POST)?.text)
        } finally {
            db.close()
        }
    }

    private fun jsonResponse(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private fun seedValidSession(storage: KeyValueStorage, uid: String, sub: String) {
        SecureCookieStore(storage, PlainCipher()).saveEntries(
            uid,
            listOf(CookieEntry(name = "SUB", value = sub, domain = ".weibo.cn", path = "/")),
        )
    }

    /** 测试容器：只替换会触网/碰真实 Keystore 的依赖，其余走 Robolectric 内存环境。 */
    private fun newContainer(cookieStore: SecureCookieStore): RippoContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = RippoContainer(context)
        val db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        dbToClose = db
        container.injectLazy("database", db)
        container.injectLazy("cookieStore", cookieStore)
        container.injectLazy("feedRepository", offlineFeedRepository())
        return container
    }

    private fun offlineFeedRepository(): DomainFeedRepository {
        val emptyPage = TimelinePage(posts = emptyList(), nextMaxId = null, hasMore = false)
        val remote = object : TimelineRemoteSource {
            override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage = emptyPage
            override suspend fun fetchGroups(): List<FeedGroup> = listOf(
                FeedGroup(DomainFeedRepository.FOLLOWING_GROUP_ID, "全部关注", isSystem = true)
            )

            override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
                emptyPage
        }
        return DomainFeedRepository(
            remoteSource = remote,
            filterEvaluator = object : PostFilterEvaluator {
                override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean = false
            },
            readPositionStore = object : ReadPositionStore {
                override suspend fun saveLastReadPostId(groupId: String, postId: String) = Unit
                override suspend fun getLastReadPostId(groupId: String): String? = null
                override suspend fun clearLastReadPostId(groupId: String) = Unit
            },
        )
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

    /** 模拟系统密钥失效：加密仍可用，解密直接抛错，迫使 SecureCookieStore 落入 DECRYPT_FAILED。 */
    private class FailingDecryptCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = throw IllegalStateException("keystore key invalidated")
    }
}
