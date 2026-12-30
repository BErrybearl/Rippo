package dev.rippo.app.ui.navigation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.data.local.db.AccountDao
import dev.rippo.app.data.local.db.AccountEntity
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.data.repo.RoomAccountRegistry
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.BrowseHistoryItem
import dev.rippo.app.ui.profile.ReadLaterItem
import dev.rippo.app.ui.viewmodel.ProfileLocalItems
import dev.rippo.app.ui.viewmodel.ProfileLocalStore
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomProfileDataSourceTest {

    private lateinit var db: RippoDatabase
    private lateinit var registry: RoomAccountRegistry
    private lateinit var store: SecureCookieStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        registry = RoomAccountRegistry(db.accountDao())
        store = SecureCookieStore(InMemoryKeyValueStorage(), PassthroughCipherEngine())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedAccount() {
        registry.register(
            uid = "u1",
            screenName = "Alice Real",
            encryptedTokenRef = "encrypted-ref:u1",
            isActive = true,
            lastUsedAtMillis = 100L,
            followCount = 12L,
            followerCount = 34L,
            weiboCount = 56L
        )
    }

    @Test
    fun validSessionShowsActiveAccountDetails() = runTest {
        seedAccount()
        store.saveEntries(
            "u1",
            listOf(CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/"))
        )
        assertTrue(store.hasValidSession())

        val snapshot = RoomProfileDataSource(registry, store).loadAccount(null)

        assertEquals("u1", snapshot.activeAccount.user.id)
        assertEquals("Alice Real", snapshot.activeAccount.user.screenName)
        assertEquals(12, snapshot.activeAccount.followingCount)
        assertEquals(34, snapshot.activeAccount.followersCount)
        assertEquals(56, snapshot.activeAccount.weiboCount)
        assertEquals("", snapshot.activeAccount.bio)
    }

    @Test
    fun noValidSessionDoesNotExposeActiveAccountDetails() = runTest {
        seedAccount()
        assertFalse(store.hasValidSession())

        val snapshot = RoomProfileDataSource(registry, store).loadAccount(null)

        assertEquals("guest", snapshot.activeAccount.user.id)
        assertFalse(snapshot.activeAccount.user.screenName.contains("Alice"))
        assertTrue(snapshot.activeAccount.user.screenName.contains("未登录"))
        assertEquals(0, snapshot.activeAccount.followingCount)
        assertEquals(0, snapshot.activeAccount.followersCount)
        assertNull(snapshot.activeAccount.weiboCount)
    }

    @Test
    fun profileFetcherSuccessPersistsStatsAndReturnsRealBioForSwitchedAccount() = runTest {
        seedAccount()
        registry.register(
            uid = "u2",
            screenName = "Bob Old",
            encryptedTokenRef = "encrypted-ref:u2",
            isActive = false,
            lastUsedAtMillis = 50L
        )
        store.saveEntries(
            "u2",
            listOf(CookieEntry(name = "SUB", value = "cn_sub_u2", domain = ".weibo.cn", path = "/"))
        )
        assertTrue(store.hasValidSession())

        val requestedUids = mutableListOf<String>()
        val fetcher: suspend (String) -> WeiboUserProfile = { uid ->
            requestedUids += uid
            WeiboUserProfile(
                user = RippoUser(id = uid, screenName = "Bob 新昵称", avatarUrl = "https://example.invalid/u2.jpg"),
                description = "这是 Bob 的真实微博简介",
                followersCount = 777,
                followingCount = 88,
                postsCount = 999,
            )
        }
        val ds = RoomProfileDataSource(registry, store, profileFetcher = fetcher)
        val snapshot = ds.loadAccount("u2")

        assertEquals(listOf("u2"), requestedUids)
        assertTrue(registry.getByUid("u2")!!.isActive)
        val details = snapshot.activeAccount
        assertEquals("u2", details.user.id)
        assertEquals("Bob 新昵称", details.user.screenName)
        assertEquals("https://example.invalid/u2.jpg", details.user.avatarUrl)
        assertEquals("这是 Bob 的真实微博简介", details.bio)
        assertEquals(88, details.followingCount)
        assertEquals(777, details.followersCount)
        assertEquals(999, details.weiboCount)

        // 已持久化到 Room 且未破坏加密引用；u1 未被串改。
        val cachedU2 = registry.getByUid("u2")!!
        assertEquals(88L, cachedU2.followCount)
        assertEquals(777L, cachedU2.followerCount)
        assertEquals(999L, cachedU2.weiboCount)
        assertEquals("encrypted-ref:u2", cachedU2.encryptedTokenRef)
        assertEquals(12L, registry.getByUid("u1")!!.followCount)
    }

    @Test
    fun profileFetcherFailureFallsBackToRoomCacheWithoutEngineeringBio() = runTest {
        seedAccount()
        store.saveEntries(
            "u1",
            listOf(CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/"))
        )
        val ds = RoomProfileDataSource(registry, store, profileFetcher = { throw IOException("network down") })
        val snapshot = ds.loadAccount(null)
        val details = snapshot.activeAccount
        assertEquals("Alice Real", details.user.screenName)
        assertEquals(12, details.followingCount)
        assertEquals(34, details.followersCount)
        assertEquals(56, details.weiboCount)
        assertEquals("", details.bio)
        assertFalse(details.bio.contains("本地加密"))
        assertEquals(12L, registry.getByUid("u1")!!.followCount)
    }

    @Test
    fun profileFetcherCancellationIsRethrownNotSwallowed() = runTest {
        seedAccount()
        store.saveEntries(
            "u1",
            listOf(CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/"))
        )
        val ds = RoomProfileDataSource(registry, store, profileFetcher = { throw CancellationException("cancelled") })
        var thrown: Throwable? = null
        try {
            ds.loadAccount(null)
        } catch (e: CancellationException) {
            thrown = e
        }
        assertNotNull(thrown)
        assertTrue(thrown is CancellationException)
    }

    @Test
    fun profileViewModelMapsWeiboCountIncludingZeroAndGuestNull() = runTest {
        seedAccount()
        store.saveEntries(
            "u1",
            listOf(CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/"))
        )
        val dsZero = RoomProfileDataSource(registry, store, profileFetcher = { uid ->
            WeiboUserProfile(user = RippoUser(id = uid, screenName = "Alice Real"), postsCount = 0)
        })
        val snapshotZero = dsZero.loadAccount(null)
        assertEquals(0, snapshotZero.activeAccount.weiboCount)
        val vmZero = ProfileViewModel(
            object : dev.rippo.app.ui.viewmodel.ProfileDataSource {
                override suspend fun loadAccount(accountUid: String?) = snapshotZero
            },
            EmptyLocalStore,
            coroutineScope = this,
        )
        advanceUntilIdle()
        assertEquals(0, vmZero.uiState.value.weiboCount)
        assertEquals(0, vmZero.uiState.value.followingCount)

        // 访客分支：weiboCount 保持 null，UI 显示「—」。
        store.clearSession()
        val dsGuest = RoomProfileDataSource(registry, store)
        val snapshotGuest = dsGuest.loadAccount(null)
        assertNull(snapshotGuest.activeAccount.weiboCount)
        val vmGuest = ProfileViewModel(
            object : dev.rippo.app.ui.viewmodel.ProfileDataSource {
                override suspend fun loadAccount(accountUid: String?) = snapshotGuest
            },
            EmptyLocalStore,
            coroutineScope = this,
        )
        advanceUntilIdle()
        assertNull(vmGuest.uiState.value.weiboCount)
    }

    @Test
    fun profileFetcherSelfTimeoutFallsBackToCacheInVirtualTime() = runTest {
        seedAccount()
        store.saveEntries(
            "u1",
            listOf(CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/"))
        )
        // 用可注入的短超时（80ms 虚拟时间）验证默认 3_500L 超时机制，不实际等待 3.5s。
        val ds = RoomProfileDataSource(
            accountRegistry = registry,
            cookieStore = store,
            profileFetcher = {
                delay(10_000L)
                WeiboUserProfile(user = RippoUser(id = "u1", screenName = "不应返回"), postsCount = 12345)
            },
            profileTimeoutMs = 80L,
        )
        val startMs = testScheduler.currentTime
        val snapshot = ds.loadAccount(null)
        val elapsedVirtualMs = testScheduler.currentTime - startMs

        assertTrue("虚拟时间应在超时点即返回而非等满 10s，实际=${elapsedVirtualMs}ms", elapsedVirtualMs in 50L..1_000L)
        val details = snapshot.activeAccount
        assertEquals("Alice Real", details.user.screenName)
        assertEquals(12, details.followingCount)
        assertEquals(34, details.followersCount)
        assertEquals(56, details.weiboCount)
        assertEquals("", details.bio)
        // Room 缓存未被慢请求覆盖
        assertEquals(12L, registry.getByUid("u1")!!.followCount)
    }

    @Test
    fun profileFetcherExternalCancellationStillPropagates() = runTest {
        seedAccount()
        store.saveEntries(
            "u1",
            listOf(CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/"))
        )
        val ds = RoomProfileDataSource(
            accountRegistry = registry,
            cookieStore = store,
            profileFetcher = {
                delay(10_000L)
                WeiboUserProfile(user = RippoUser(id = "u1", screenName = "不应返回"))
            },
            profileTimeoutMs = 3_500L,
        )
        // 外层 50ms 取消：内部 3_500L 超时尚未到点即被父取消，必须向上抛取消而非回退。
        val caught = runCatching {
            withTimeout(50L) { ds.loadAccount(null) }
        }.exceptionOrNull()
        assertTrue("外部取消须传播 CancellationException，实际=$caught", caught is CancellationException)
        assertEquals(12L, registry.getByUid("u1")!!.followCount)
    }

    @Test
    fun switchAccountSwitchesBothCookieVaultAndRegistry() = runTest {
        seedAccount()
        registry.register(
            uid = "u2",
            screenName = "Second Account",
            encryptedTokenRef = "encrypted-ref:u2",
            isActive = false,
            lastUsedAtMillis = 50L,
        )
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "val_sub_u1", domain = ".weibo.cn", path = "/")))
        store.saveEntries("u2", listOf(CookieEntry(name = "SUB", value = "val_sub_u2", domain = ".weibo.cn", path = "/")))
        assertTrue(store.switchUid("u1"))
        assertEquals("u1", store.getUid())
        assertEquals("u1", registry.getActive()?.uid)

        val snapshot = RoomProfileDataSource(registry, store).loadAccount("u2")

        assertEquals("u2", store.getUid())
        val header = store.headerFor("m.weibo.cn").orEmpty()
        assertTrue("Cookie 头应携带新账号 SUB，实际=$header", header.contains("val_sub_u2") && !header.contains("val_sub_u1"))
        assertEquals("u2", registry.getActive()?.uid)
        assertEquals("u2", snapshot.activeAccount.user.id)
        assertEquals("u2", snapshot.accounts.first { it.isActive }.uid)
    }

    @Test
    fun switchAccountMissingCookieBucketFailsClosedOnBothStores() = runTest {
        seedAccount()
        registry.register(
            uid = "u_no_cookie",
            screenName = "无凭据账号",
            encryptedTokenRef = "encrypted-ref:no-cookie",
            isActive = false,
            lastUsedAtMillis = 50L,
        )
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "val_sub_u1", domain = ".weibo.cn", path = "/")))
        assertEquals("u1", store.getUid())

        var thrown: Throwable? = null
        try {
            RoomProfileDataSource(registry, store).loadAccount("u_no_cookie")
        } catch (e: Exception) {
            thrown = e
        }
        assertTrue("缺 Cookie 桶必须抛错提示，实际=$thrown", thrown is IllegalStateException)
        assertTrue(thrown!!.message.orEmpty().contains("切换账号失败"))
        // 两边都保持原账号，不假装切换
        assertEquals("u1", store.getUid())
        assertEquals("u1", registry.getActive()?.uid)
    }

    @Test
    fun switchAccountRollsBackCookieVaultWhenRoomSwitchFails() = runTest {
        seedAccount()
        // 仅在 CookieVault 有桶、Room registry 无该账号：模拟 Room 侧切换失败
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "val_sub_u1", domain = ".weibo.cn", path = "/")))
        store.saveEntries("u_orphan", listOf(CookieEntry(name = "SUB", value = "val_sub_orphan", domain = ".weibo.cn", path = "/")))
        assertTrue(store.switchUid("u1"))

        var thrown: Throwable? = null
        try {
            RoomProfileDataSource(registry, store).loadAccount("u_orphan")
        } catch (e: Exception) {
            thrown = e
        }
        assertTrue("Room 切换失败必须抛错并回滚，实际=$thrown", thrown is IllegalStateException)
        assertEquals("u1", store.getUid())
        val header = store.headerFor("m.weibo.cn").orEmpty()
        assertTrue("回滚后 Cookie 头应回到原账号，实际=$header", header.contains("val_sub_u1") && !header.contains("val_sub_orphan"))
        assertEquals("u1", registry.getActive()?.uid)
    }

    @Test
    fun addingAccountBucketPreservesExistingCookieBuckets() = runTest {
        registry.register(uid = "u1", screenName = "一号", encryptedTokenRef = "ref:u1", isActive = true, lastUsedAtMillis = 100L)
        registry.register(uid = "u2", screenName = "二号", encryptedTokenRef = "ref:u2", isActive = false, lastUsedAtMillis = 50L)
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "val_u1_only", domain = ".weibo.cn", path = "/")))
        // 新增账号保存自己的桶
        store.saveEntries("u2", listOf(CookieEntry(name = "SUB", value = "val_u2_only", domain = ".weibo.cn", path = "/")))
        assertTrue(store.switchUid("u1"))
        assertTrue(store.headerFor("m.weibo.cn").orEmpty().contains("val_u1_only"))
        assertTrue(store.switchUid("u2"))
        assertTrue(store.headerFor("m.weibo.cn").orEmpty().contains("val_u2_only"))
        assertTrue(store.switchUid("u1"))
        val again = store.headerFor("m.weibo.cn").orEmpty()
        assertTrue("切回旧账号后桶内凭据仍在，实际=$again", again.contains("val_u1_only") && !again.contains("val_u2_only"))
        assertEquals("u1", registry.getActive()?.uid)
    }

    @Test
    fun switchAccountRollsBackBothStoresWithNonCancellableOnCancellation() = runTest {
        seedAccount()
        registry.register(
            uid = "u2",
            screenName = "Second Account",
            encryptedTokenRef = "encrypted-ref:u2",
            isActive = false,
            lastUsedAtMillis = 50L,
        )
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "val_sub_u1", domain = ".weibo.cn", path = "/")))
        store.saveEntries("u2", listOf(CookieEntry(name = "SUB", value = "val_sub_u2", domain = ".weibo.cn", path = "/")))
        assertTrue(store.switchUid("u1"))
        assertEquals("u1", registry.getActive()?.uid)

        val delegate = db.accountDao()
        var threwCancellationForU2 = false
        var rollbackCalledForU1 = false
        var rollbackRanActive = false
        val spyDao = object : AccountDao {
            override fun observeAll(): Flow<List<AccountEntity>> = delegate.observeAll()
            override fun observeActive(): Flow<AccountEntity?> = delegate.observeActive()
            override suspend fun getActive(): AccountEntity? = delegate.getActive()
            override suspend fun getByUid(uid: String): AccountEntity? = delegate.getByUid(uid)
            override suspend fun upsert(account: AccountEntity) = delegate.upsert(account)
            override suspend fun clearActiveFlags() = delegate.clearActiveFlags()
            override suspend fun setActiveFlag(uid: String, lastUsedAtMillis: Long) =
                delegate.setActiveFlag(uid, lastUsedAtMillis)

            override suspend fun switchActiveAccount(uid: String, nowMillis: Long): Boolean {
                if (uid == "u2" && !threwCancellationForU2) {
                    // 先把 Room active 切到 u2，再取消协程并抛 CancellationException，模拟半切换取消。
                    delegate.switchActiveAccount(uid, nowMillis)
                    threwCancellationForU2 = true
                    currentCoroutineContext()[Job]?.cancel()
                    throw CancellationException("cancelled mid-switch")
                }
                if (uid == "u1") {
                    rollbackCalledForU1 = true
                    rollbackRanActive = currentCoroutineContext().isActive
                }
                return delegate.switchActiveAccount(uid, nowMillis)
            }

            override suspend fun deleteByUid(uid: String): Int = delegate.deleteByUid(uid)
        }

        val spyRegistry = RoomAccountRegistry(spyDao)
        var capturedFailure: Throwable? = null
        val job = launch {
            try {
                RoomProfileDataSource(spyRegistry, store).loadAccount("u2")
            } catch (e: CancellationException) {
                capturedFailure = e
                throw e
            }
        }
        job.join()

        assertTrue(threwCancellationForU2)
        assertTrue("应传播 CancellationException，实际=$capturedFailure", capturedFailure is CancellationException)
        assertTrue("回滚必须调用 switchTo(u1)", rollbackCalledForU1)
        assertTrue("回滚必须在 NonCancellable 上下文中执行（isActive=true）", rollbackRanActive)
        assertEquals("u1", registry.getActive()?.uid)
        assertEquals("u1", store.getUid())
        val header = store.headerFor("m.weibo.cn").orEmpty()
        assertTrue("回滚后 Cookie 头应恢复 u1，实际=$header", header.contains("val_sub_u1") && !header.contains("val_sub_u2"))
    }

    @Test
    fun accountSummariesCarryAvatarUrlInBothSessionStates() = runTest {
        registry.register(
            uid = "u_avatar",
            screenName = "头像账号",
            avatarUrl = "https://example.invalid/avatar.jpg",
            encryptedTokenRef = "ref:avatar",
            isActive = true,
            lastUsedAtMillis = 100L,
        )
        val ds = RoomProfileDataSource(registry, store)

        val loggedOut = ds.loadAccount(null)
        assertEquals("https://example.invalid/avatar.jpg", loggedOut.accounts.single().avatarUrl)

        store.saveEntries(
            "u_avatar",
            listOf(CookieEntry(name = "SUB", value = "val_avatar", domain = ".weibo.cn", path = "/"))
        )
        val loggedIn = ds.loadAccount(null)
        assertEquals("https://example.invalid/avatar.jpg", loggedIn.accounts.single().avatarUrl)
    }

    @Test
    fun removeNonCurrentAccountClearsOnlyItsRowAndCookieBucket() = runTest {
        seedAccount()
        registry.register(
            uid = "u2",
            screenName = "Second Account",
            encryptedTokenRef = "encrypted-ref:u2",
            isActive = false,
            lastUsedAtMillis = 50L,
        )
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "val_sub_u1", domain = ".weibo.cn", path = "/")))
        store.saveEntries("u2", listOf(CookieEntry(name = "SUB", value = "val_sub_u2", domain = ".weibo.cn", path = "/")))
        assertTrue(store.switchUid("u1"))

        val ds = RoomProfileDataSource(registry, store)
        assertTrue(ds.removeAccount("u2"))

        assertNull(registry.getByUid("u2"))
        assertEquals("u1", registry.getActive()?.uid)
        assertEquals("u1", store.getUid())
        assertTrue(store.hasValidSession())
        val header = store.headerFor("m.weibo.cn").orEmpty()
        assertTrue("移除 u2 后 u1 Cookie 必须保留，实际=$header", header.contains("val_sub_u1"))
        assertFalse("u2 的加密 Cookie 桶应已删除", store.switchUid("u2"))
    }

    @Test
    fun removeActiveAccountClearsRowAndBucketAndLeavesOtherAccountSwitchable() = runTest {
        seedAccount()
        registry.register(
            uid = "u2",
            screenName = "Second Account",
            encryptedTokenRef = "encrypted-ref:u2",
            isActive = false,
            lastUsedAtMillis = 50L,
        )
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "val_sub_u1", domain = ".weibo.cn", path = "/")))
        store.saveEntries("u2", listOf(CookieEntry(name = "SUB", value = "val_sub_u2", domain = ".weibo.cn", path = "/")))
        assertTrue(store.switchUid("u1"))

        val ds = RoomProfileDataSource(registry, store)
        assertTrue(ds.removeAccount("u1"))

        assertNull(registry.getByUid("u1"))
        assertNull(registry.getActive())
        assertNull(store.getUid())
        assertFalse(store.hasValidSession())
        assertFalse(store.switchUid("u1"))

        // 剩余账号的 Cookie 桶仍在，可被自动切换/手动切换正常激活。
        val snapshot = ds.loadAccount("u2")
        assertEquals("u2", snapshot.activeAccount.user.id)
        assertEquals("u2", registry.getActive()?.uid)
    }

    @Test
    fun removeMissingAccountReturnsFalseAndLeavesStoresUntouched() = runTest {
        seedAccount()
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "val_sub_u1", domain = ".weibo.cn", path = "/")))
        val ds = RoomProfileDataSource(registry, store)

        assertFalse(ds.removeAccount("u_unknown"))
        assertFalse(ds.removeAccount("   "))
        assertNotNull(registry.getByUid("u1"))
        assertEquals("u1", registry.getActive()?.uid)
        assertTrue(store.hasValidSession())
        assertEquals("u1", store.getUid())
    }

    @Test
    fun removeAccount_cookieClearFailureLeavesRowAndActiveIntactAndCanRetry() = runTest {
        seedAccount()
        val storage = FailingKeyValueStorage()
        val failingStore = SecureCookieStore(storage, PassthroughCipherEngine())
        failingStore.saveEntries(
            "u1",
            listOf(CookieEntry(name = "SUB", value = "val_sub_u1", domain = ".weibo.cn", path = "/"))
        )
        assertTrue(failingStore.switchUid("u1"))
        val ds = RoomProfileDataSource(registry, failingStore)

        storage.failWrites = true
        var thrown: Throwable? = null
        try {
            ds.removeAccount("u1")
        } catch (e: Throwable) {
            thrown = e
        }
        assertTrue("Cookie 清理失败必须抛错，不假成功，实际=$thrown", thrown is IllegalStateException)
        assertNotNull("Cookie 清理失败时账号行必须保留", registry.getByUid("u1"))
        assertEquals("u1", registry.getActive()?.uid)

        storage.failWrites = false
        assertTrue("存储恢复后重试应成功", ds.removeAccount("u1"))
        assertNull(registry.getByUid("u1"))
        assertFalse(failingStore.hasValidSession())
    }

    private object EmptyLocalStore : ProfileLocalStore {
        override suspend fun loadItems(accountUid: String): ProfileLocalItems = ProfileLocalItems()
        override suspend fun saveReadLater(accountUid: String, items: List<ReadLaterItem>) = Unit
        override suspend fun saveBrowseHistory(accountUid: String, items: List<BrowseHistoryItem>) = Unit
    }

    private class InMemoryKeyValueStorage : KeyValueStorage {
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

    private class FailingKeyValueStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        var failWrites: Boolean = false
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            if (failWrites) throw IllegalStateException("模拟 Cookie 存储写入失败")
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
        override fun clear() {
            map.clear()
        }
    }

    private class PassthroughCipherEngine : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }
}
