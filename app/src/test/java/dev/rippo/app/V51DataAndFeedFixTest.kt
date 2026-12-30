package dev.rippo.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.data.api.WeiboDtoParser
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.db.AccountDao
import dev.rippo.app.data.local.db.AccountEntity
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.data.media.ImageQuality
import dev.rippo.app.data.media.ImageQualityUrls
import dev.rippo.app.data.repo.FeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.RoomAccountRegistry
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.components.postCardVipBadge
import dev.rippo.app.ui.navigation.RoomProfileDataSource
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.filterRealAccounts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V51DataAndFeedFixTest {

    private val testDispatcher = StandardTestDispatcher()
    private val parser = WeiboDtoParser()

    private lateinit var db: RippoDatabase
    private lateinit var registry: RoomAccountRegistry

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        registry = RoomAccountRegistry(db.accountDao())
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    // ---- P1 #1: cursor cycle & consecutive empty load-more cap ----

    @Test
    fun feedRepository_cursorCycleABATerminatesPagination() = runTest(testDispatcher) {
        val requests = mutableListOf<String?>()
        val remote = object : TimelineRemoteSource {
            override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
                requests += maxId
                return when (maxId) {
                    null -> TimelinePage(posts = listOf(adPost("ad0")), nextMaxId = "A", hasMore = true)
                    "A" -> TimelinePage(posts = listOf(adPost("ad1")), nextMaxId = "B", hasMore = true)
                    "B" -> TimelinePage(posts = listOf(adPost("ad2")), nextMaxId = "A", hasMore = true)
                    else -> TimelinePage(posts = emptyList(), nextMaxId = null, hasMore = false)
                }
            }

            override suspend fun fetchGroups(): List<FeedGroup> = emptyList()
            override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
                TimelinePage(emptyList(), nextMaxId = null, hasMore = false)
        }
        val repo = FeedRepository(remote, HideAdEvaluator, MemoryReadPositionStore())

        repo.refresh()
        assertTrue(repo.hasMore())
        assertEquals("A", repo.nextCursor())

        repo.loadMore()
        assertTrue(repo.hasMore())
        assertEquals("B", repo.nextCursor())

        repo.loadMore()
        assertFalse("A -> B -> A 游标循环必须终止翻页", repo.hasMore())
        assertEquals(listOf(null, "A", "B"), requests)
    }

    @Test
    fun feedViewModel_loadMoreStopsOnCursorCycleABACleanly() = runTest(testDispatcher) {
        val requests = mutableListOf<String?>()
        val remote = object : TimelineRemoteSource {
            override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
                requests += maxId
                return when (maxId) {
                    null -> TimelinePage(posts = listOf(adPost("ad0")), nextMaxId = "A", hasMore = true)
                    "A" -> TimelinePage(posts = listOf(adPost("ad1")), nextMaxId = "B", hasMore = true)
                    "B" -> TimelinePage(posts = listOf(adPost("ad2")), nextMaxId = "A", hasMore = true)
                    else -> TimelinePage(posts = emptyList(), nextMaxId = "C", hasMore = true)
                }
            }

            override suspend fun fetchGroups(): List<FeedGroup> = emptyList()
            override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
                TimelinePage(emptyList(), nextMaxId = null, hasMore = false)
        }
        val repo = FeedRepository(remote, HideAdEvaluator, MemoryReadPositionStore())
        val vm = FeedViewModel(repo)

        advanceUntilIdle()

        assertFalse("游标循环结束后 isLoadingMore 必须为 false", vm.state.value.isLoadingMore)
        assertTrue("游标循环结束后应标记 isEndReached", vm.state.value.isEndReached)
        assertEquals(listOf(null, "A", "B"), requests)
    }

    @Test
    fun feedViewModel_loadMoreCapsConsecutiveEmptyFilteredPages() = runTest(testDispatcher) {
        var loadMoreCalls = 0
        val remote = object : TimelineRemoteSource {
            override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
                val pageIndex = if (maxId == null) {
                    0
                } else {
                    loadMoreCalls += 1
                    maxId.removePrefix("c").toInt()
                }
                return TimelinePage(
                    posts = listOf(adPost("ad_$pageIndex")),
                    nextMaxId = "c${pageIndex + 1}",
                    hasMore = true
                )
            }

            override suspend fun fetchGroups(): List<FeedGroup> = emptyList()
            override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
                TimelinePage(emptyList(), nextMaxId = null, hasMore = false)
        }
        val repo = FeedRepository(remote, HideAdEvaluator, MemoryReadPositionStore())
        val vm = FeedViewModel(repo)

        advanceUntilIdle()

        assertEquals(
            "连续全过滤空页必须受 MAX_CONSECUTIVE_EMPTY_LOAD_MORE_PAGES 上限约束",
            FeedViewModel.MAX_CONSECUTIVE_EMPTY_LOAD_MORE_PAGES,
            loadMoreCalls
        )
        assertFalse(vm.state.value.isLoadingMore)
        assertTrue(vm.state.value.isEndReached)
    }

    // ---- P1 #3: safe removeAccount ordering/rollback & phantom weibo_<id> filtering ----

    @Test
    fun removeAccount_roomDeleteFailureLeavesCookiesUntouched() = runTest(testDispatcher) {
        registry.register(
            uid = "u1",
            screenName = "Alice",
            encryptedTokenRef = "ref:u1",
            isActive = true,
            lastUsedAtMillis = 100L,
        )
        val store = SecureCookieStore(InMemoryStorage(), PassthroughCipher())
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "sub_u1", domain = ".weibo.cn", path = "/")))
        assertTrue(store.switchUid("u1"))

        val delegate = db.accountDao()
        var failDelete = true
        val dao = object : AccountDao {
            override fun observeAll(): Flow<List<AccountEntity>> = delegate.observeAll()
            override fun observeActive(): Flow<AccountEntity?> = delegate.observeActive()
            override suspend fun getActive(): AccountEntity? = delegate.getActive()
            override suspend fun getByUid(uid: String): AccountEntity? = delegate.getByUid(uid)
            override suspend fun upsert(account: AccountEntity) = delegate.upsert(account)
            override suspend fun clearActiveFlags() = delegate.clearActiveFlags()
            override suspend fun setActiveFlag(uid: String, lastUsedAtMillis: Long) =
                delegate.setActiveFlag(uid, lastUsedAtMillis)
            override suspend fun switchActiveAccount(uid: String, nowMillis: Long): Boolean =
                delegate.switchActiveAccount(uid, nowMillis)
            override suspend fun deleteByUid(uid: String): Int = if (failDelete) 0 else delegate.deleteByUid(uid)
        }

        val ds = RoomProfileDataSource(RoomAccountRegistry(dao), store)
        val thrown = runCatching { ds.removeAccount("u1") }.exceptionOrNull()
        assertTrue("Room 删除返回 false 必须抛错，实际=$thrown", thrown is IllegalStateException)
        assertTrue("Room 删除失败时绝不能清空 Cookie", store.hasValidSession())
        assertEquals("u1", store.getUid())
        assertNotNull(registry.getByUid("u1"))

        failDelete = false
        assertTrue(ds.removeAccount("u1"))
        assertNull(registry.getByUid("u1"))
        assertFalse(store.hasValidSession())
    }

    @Test
    fun removeAccount_cookieClearFailureRollsBackRoomRowAndActiveFlag() = runTest(testDispatcher) {
        registry.register(
            uid = "u1",
            screenName = "Alice",
            avatarUrl = "https://example.invalid/a.jpg",
            encryptedTokenRef = "ref:u1",
            isActive = true,
            lastUsedAtMillis = 123L,
            followCount = 11L,
            followerCount = 22L,
            weiboCount = 33L,
        )
        val storage = FailingStorage()
        val store = SecureCookieStore(storage, PassthroughCipher())
        store.saveEntries("u1", listOf(CookieEntry(name = "SUB", value = "sub_u1", domain = ".weibo.cn", path = "/")))
        assertTrue(store.switchUid("u1"))

        val ds = RoomProfileDataSource(registry, store)
        storage.failWrites = true
        val thrown = runCatching { ds.removeAccount("u1") }.exceptionOrNull()
        assertTrue("Cookie 清理失败必须抛错，实际=$thrown", thrown is IllegalStateException)

        val restored = registry.getByUid("u1")
        assertNotNull("Cookie 清理失败时必须回滚恢复 Room 行", restored)
        assertTrue("回滚后应恢复 isActive", restored!!.isActive)
        assertEquals("Alice", restored.screenName)
        assertEquals(11L, restored.followCount)
        assertEquals(22L, restored.followerCount)
        assertEquals(33L, restored.weiboCount)
        assertEquals("u1", registry.getActive()?.uid)

        storage.failWrites = false
        assertTrue(ds.removeAccount("u1"))
        assertNull(registry.getByUid("u1"))
        assertFalse(store.hasValidSession())
    }

    @Test
    fun loadAccount_filtersLegacyWeiboStubRowsSoCountsMatch() = runTest(testDispatcher) {
        registry.register(
            uid = "1234567890",
            screenName = "真实用户",
            encryptedTokenRef = "keystore:session:1234567890",
            isActive = true,
            lastUsedAtMillis = 200L,
        )
        registry.register(
            uid = "weibo_98765",
            screenName = "微博用户 weibo_98765",
            encryptedTokenRef = "keystore:session:weibo_98765",
            isActive = false,
            lastUsedAtMillis = 100L,
        )
        registry.register(
            uid = "555555",
            screenName = "微博用户 weibo_555555",
            encryptedTokenRef = "keystore:session:555555",
            isActive = false,
            lastUsedAtMillis = 90L,
        )
        db.accountDao().upsert(
            AccountEntity(
                uid = "666666",
                screenName = "空引用账号",
                avatarUrl = "",
                encryptedTokenRef = "",
                isActive = false,
                lastUsedAtMillis = 80L,
            )
        )
        val store = SecureCookieStore(InMemoryStorage(), PassthroughCipher())
        store.saveEntries(
            "1234567890",
            listOf(CookieEntry(name = "SUB", value = "real_sub", domain = ".weibo.cn", path = "/"))
        )
        assertTrue(store.switchUid("1234567890"))

        val snapshot = RoomProfileDataSource(registry, store).loadAccount(null)
        val drawerVisible = filterRealAccounts(snapshot.accounts)

        assertEquals(listOf("1234567890"), snapshot.accounts.map { it.uid })
        assertEquals(snapshot.accounts.size, drawerVisible.size)
        assertEquals(1, drawerVisible.count { it.isActive })
    }

    // ---- P1 #6: desktop ajax sharp pic_infos & SVIP/VVIP parsing ----

    @Test
    fun parseAjaxTimeline_picInfosChoosesSharpThumbAndOriginalIncludingRetweet() {
        val raw = """
            {
              "ok": 1,
              "statuses": [{
                "idstr": "7001",
                "text_raw": "主贴",
                "user": {"idstr": "1", "screen_name": "Main"},
                "pic_ids": ["p1", "p2"],
                "pic_infos": {
                  "p1": {
                    "thumbnail": {"url": "http://wx1.sinaimg.cn/wap180/p1.jpg", "width": 180, "height": 180},
                    "bmiddle": {"url": "http://wx1.sinaimg.cn/orj360/p1.jpg", "width": 360, "height": 480},
                    "large": {"url": "http://wx1.sinaimg.cn/orj960/p1.jpg", "width": 960, "height": 1280},
                    "original": {"url": "http://wx1.sinaimg.cn/orj1080/p1.jpg", "width": 1080, "height": 1440},
                    "mw2000": {"url": "http://wx1.sinaimg.cn/mw2000/p1.jpg", "width": 1600, "height": 2133},
                    "largest": {"url": "http://wx1.sinaimg.cn/large/p1.jpg", "width": 1600, "height": 2133}
                  },
                  "p2": {
                    "thumbnail": {"url": "https://wx2.sinaimg.cn/thumbnail/p2.jpg"},
                    "mw690": {"url": "https://wx2.sinaimg.cn/mw690/p2.jpg"},
                    "large": {"url": "https://wx2.sinaimg.cn/large/p2.jpg"},
                    "mw2000": {"url": "https://wx2.sinaimg.cn/mw2000/p2.jpg"}
                  }
                },
                "retweeted_status": {
                  "idstr": "7002",
                  "text_raw": "转发漫画",
                  "user": {"idstr": "2", "screen_name": "Origin"},
                  "pic_ids": ["rt1"],
                  "pic_infos": {
                    "rt1": {
                      "thumbnail": {"url": "https://wx3.sinaimg.cn/wap180/rt1.jpg"},
                      "bmiddle": {"url": "https://wx3.sinaimg.cn/orj360/rt1.jpg"},
                      "large": {"url": "https://wx3.sinaimg.cn/orj960/rt1.jpg"},
                      "original": {"url": "https://wx3.sinaimg.cn/orj1080/rt1.jpg"}
                    }
                  }
                }
              }]
            }
        """.trimIndent()

        val post = parser.parseAjaxTimeline(raw).posts.single()
        assertEquals(2, post.media.size)
        // p1 无 mw690：选 large (orj960)，不选 wap180/orj360；原图选 largest。
        assertEquals("https://wx1.sinaimg.cn/orj960/p1.jpg", post.media[0].thumbnailUrl)
        assertEquals("https://wx1.sinaimg.cn/large/p1.jpg", post.media[0].originalUrl)
        // p2 有 mw690：选 mw690，不选 thumbnail；原图选 mw2000。
        assertEquals("https://wx2.sinaimg.cn/mw690/p2.jpg", post.media[1].thumbnailUrl)
        assertEquals("https://wx2.sinaimg.cn/mw2000/p2.jpg", post.media[1].originalUrl)

        val rt = post.retweetedPost!!
        assertEquals(1, rt.media.size)
        assertEquals("https://wx3.sinaimg.cn/orj960/rt1.jpg", rt.media[0].thumbnailUrl)
        assertEquals("https://wx3.sinaimg.cn/large/rt1.jpg", rt.media[0].originalUrl)
    }

    @Test
    fun imageQualityUrls_recognizesAjaxSegmentsAndDoesNotDowngradeToTiny() {
        val mw690 = "https://wx1.sinaimg.cn/mw690/abc.jpg"
        val bmiddle = "https://wx1.sinaimg.cn/bmiddle/abc.jpg"
        val orj960 = "https://wx1.sinaimg.cn/orj960/abc.jpg"
        val orj180 = "https://wx1.sinaimg.cn/orj180/abc.jpg"

        assertEquals(mw690, ImageQualityUrls.urlFor(mw690, ImageQuality.AUTO))
        assertEquals(bmiddle, ImageQualityUrls.urlFor(bmiddle, ImageQuality.AUTO))
        assertEquals(mw690, ImageQualityUrls.urlFor(mw690, ImageQuality.HIGH))
        assertEquals(mw690, ImageQualityUrls.urlFor(bmiddle, ImageQuality.HIGH))
        assertEquals(mw690, ImageQualityUrls.urlFor(orj960, ImageQuality.HIGH))
        assertEquals(mw690, ImageQualityUrls.urlFor(orj180, ImageQuality.HIGH))
        assertEquals("https://wx1.sinaimg.cn/large/abc.jpg", ImageQualityUrls.urlFor(orj960, ImageQuality.ORIGINAL))
    }

    @Test
    fun parseAjaxTimeline_svipAndVvipVariantsMatchAcrossMainAndRetweetUsers() {
        val raw = """
            {
              "ok": 1,
              "statuses": [
                {
                  "idstr": "8001",
                  "text_raw": "bool svip",
                  "user": {"idstr": "u1", "screen_name": "BoolSvip", "mbtype": 11, "mbrank": 6, "svip": true},
                  "retweeted_status": {
                    "idstr": "8002",
                    "text_raw": "mbtype 12 omitted svip",
                    "user": {"idstr": "u2", "screen_name": "Mb12", "mbtype": 12, "mbrank": 6}
                  }
                },
                {
                  "idstr": "8003",
                  "text_raw": "icon_list data svip",
                  "user": {
                    "idstr": "u3",
                    "screen_name": "IconSvip",
                    "mbtype": 11,
                    "mbrank": 0,
                    "icon_list": [{"type": "vip", "data": {"level": 5, "svip": 1}}]
                  }
                },
                {
                  "idstr": "8004",
                  "text_raw": "cdn vvip_1.png filename must stay SVIP",
                  "user": {
                    "idstr": "u4",
                    "screen_name": "CdnVvipFilename",
                    "mbtype": 12,
                    "mbrank": 7,
                    "svip": 1,
                    "icon_list": [
                      {
                        "type": "vip",
                        "url": "https://h5.sinaimg.cn/upload/108/1866/2022/11/02/vvip_1.png",
                        "data": {"mbtype": 12, "mbrank": 7, "svip": 1, "url": "https://h5.sinaimg.cn/upload/108/1866/2022/11/02/vvip_1.png"}
                      }
                    ]
                  }
                },
                {
                  "idstr": "8005",
                  "text_raw": "explicit vvip flag",
                  "user": {
                    "idstr": "u5",
                    "screen_name": "TrueVvip",
                    "mbtype": 12,
                    "mbrank": 7,
                    "svip": 1,
                    "vvip": 1
                  }
                },
                {
                  "idstr": "8006",
                  "text_raw": "icon_list explicit vvip type without vvip=0",
                  "user": {
                    "idstr": "u6",
                    "screen_name": "TypeVvip",
                    "mbtype": 12,
                    "mbrank": 6,
                    "icon_list": [{"type": "vvip", "data": {"mbtype": 12, "mbrank": 6}}]
                  }
                },
                {
                  "idstr": "8007",
                  "text_raw": "regular vip",
                  "user": {"idstr": "u7", "screen_name": "RegVip", "mbtype": 11, "mbrank": 3}
                }
              ]
            }
        """.trimIndent()

        val posts = parser.parseAjaxTimeline(raw).posts
        assertEquals(6, posts.size)

        val boolSvip = posts[0].author
        assertEquals("SVIP", postCardVipBadge(boolSvip.mbType, boolSvip.mbRank, boolSvip.svip, boolSvip.vvip))

        val rtMb12 = posts[0].retweetedPost!!.author
        assertEquals("SVIP", postCardVipBadge(rtMb12.mbType, rtMb12.mbRank, rtMb12.svip, rtMb12.vvip))

        val iconSvip = posts[1].author
        assertEquals(5, iconSvip.mbRank)
        assertEquals("SVIP", postCardVipBadge(iconSvip.mbType, iconSvip.mbRank, iconSvip.svip, iconSvip.vvip))

        val cdnSvip = posts[2].author
        assertEquals(12, cdnSvip.mbType)
        assertEquals(7, cdnSvip.mbRank)
        assertEquals(1, cdnSvip.svip)
        assertEquals(0, cdnSvip.vvip)
        assertEquals("SVIP", postCardVipBadge(cdnSvip.mbType, cdnSvip.mbRank, cdnSvip.svip, cdnSvip.vvip))

        val trueVvip = posts[3].author
        assertEquals(1, trueVvip.vvip)
        assertEquals("VVIP", postCardVipBadge(trueVvip.mbType, trueVvip.mbRank, trueVvip.svip, trueVvip.vvip))

        val typeVvip = posts[4].author
        assertEquals(1, typeVvip.vvip)
        assertEquals("VVIP", postCardVipBadge(typeVvip.mbType, typeVvip.mbRank, typeVvip.svip, typeVvip.vvip))

        val regVip = posts[5].author
        assertEquals("VIP", postCardVipBadge(regVip.mbType, regVip.mbRank, regVip.svip, regVip.vvip))
    }

    // ---- helpers ----

    private fun adPost(id: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "a", screenName = "Ad"),
        text = "推广 $id",
        createdAt = "Sat Dec 27 10:00:00 +0800 2026",
        isAdOrPromoted = true,
    )

    private object HideAdEvaluator : PostFilterEvaluator {
        override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean = post.isAdOrPromoted
    }

    private class MemoryReadPositionStore : ReadPositionStore {
        private val map = mutableMapOf<String, String>()
        override suspend fun saveLastReadPostId(groupId: String, postId: String) {
            map[groupId] = postId
        }
        override suspend fun getLastReadPostId(groupId: String): String? = map[groupId]
        override suspend fun clearLastReadPostId(groupId: String) {
            map.remove(groupId)
        }
    }

    private class InMemoryStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    private class FailingStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        var failWrites: Boolean = false
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            if (failWrites) throw IllegalStateException("模拟写入失败")
            map[key] = value
        }
        override fun remove(key: String) {
            if (failWrites) throw IllegalStateException("模拟删除失败")
            map.remove(key)
        }
        override fun clear() {
            if (failWrites) throw IllegalStateException("模拟清空失败")
            map.clear()
        }
    }

    private class PassthroughCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain.copyOf()
        override fun decrypt(cipher: ByteArray): ByteArray = cipher.copyOf()
    }
}
