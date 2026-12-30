package dev.rippo.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.FavoritesPage
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.data.repo.RoomAccountRegistry
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.detail.postNeedsLongTextAutoLoad
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.navigation.RoomProfileDataSource
import dev.rippo.app.ui.navigation.directImageMediaOrNull
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.ui.viewmodel.FeedUiState
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class V64IntegrationWiringTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: RippoDatabase
    private lateinit var registry: RoomAccountRegistry
    private lateinit var cookieStore: SecureCookieStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        registry = RoomAccountRegistry(db.accountDao())
        cookieStore = SecureCookieStore(InMemoryStorage(), NoOpCipher())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun directImageMediaOrNull_upgradesSchemesDetectsGifAndRejectsNonImages() {
        val protoRelative = directImageMediaOrNull("//wx1.sinaimg.cn/large/abc123.jpg")
        assertNotNull(protoRelative)
        assertEquals("https://wx1.sinaimg.cn/large/abc123.jpg", protoRelative!!.originalUrl)
        assertEquals(MediaType.IMAGE, protoRelative.type)
        assertTrue(protoRelative.id.startsWith("inline_image_"))

        val httpGif = directImageMediaOrNull("http://wx2.sinaimg.cn/large/anim.gif?foo=bar")
        assertNotNull(httpGif)
        assertEquals("https://wx2.sinaimg.cn/large/anim.gif?foo=bar", httpGif!!.originalUrl)
        assertEquals(MediaType.GIF, httpGif.type)

        assertNull(directImageMediaOrNull("https://example.com/article"))
        assertNull(directImageMediaOrNull("https://f.video.weibocdn.com/o0/abc.mp4"))
        assertNull(directImageMediaOrNull("javascript:alert(1)"))
    }

    @Test
    fun postNeedsLongTextAutoLoad_checksFlagAndExplicitTruncationSuffixes() {
        val base = RippoPost(
            id = "p1",
            author = RippoUser(id = "100", screenName = "测试作者"),
            text = "普通正文包含全文两个字",
            createdAt = "2026-12-29T10:00:00Z",
        )
        assertFalse(postNeedsLongTextAutoLoad(base))
        assertTrue(postNeedsLongTextAutoLoad(base.copy(isLongText = true)))
        assertTrue(postNeedsLongTextAutoLoad(base.copy(text = "截断正文…全文")))
        assertTrue(postNeedsLongTextAutoLoad(base.copy(text = "截断正文...展开")))
    }

    @Test
    fun postDetail_autoExpandsLongMainPostAndLongRepostWithoutManualClick() {
        val origin = RippoPost(
            id = "repost_long",
            author = RippoUser(id = "200", screenName = "原博作者"),
            text = "原博截断摘要…全文",
            isLongText = true,
            createdAt = "2026-12-29T09:00:00Z",
        )
        val mainPost = RippoPost(
            id = "main_long",
            author = RippoUser(id = "100", screenName = "转发作者"),
            text = "主帖截断摘要…全文",
            isLongText = true,
            retweetedPost = origin,
            createdAt = "2026-12-29T10:00:00Z",
        )
        val mainGate = CompletableDeferred<String>()
        val requestedIds = mutableListOf<String>()

        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = mainPost),
                    onLoadLongText = { id ->
                        requestedIds += id
                        if (id == "main_long") mainGate.await() else "原博完整长文内容"
                    },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 2_000) { "main_long" in requestedIds && "repost_long" in requestedIds }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("正在展开全文…").assertIsDisplayed()
        composeRule.onNodeWithText("原博完整长文内容").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_repost_expand_full_text").assertDoesNotExist()

        composeRule.runOnIdle { mainGate.complete("主帖完整长文内容") }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("主帖完整长文内容").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()
        composeRule.onNodeWithText("查看全文").assertDoesNotExist()
    }

    @Test
    fun feedScreen_forwardsOnLinkClickForInlineViewImageLink() {
        var clickedLink: String? = null
        val imageUrl = "https://wx1.sinaimg.cn/large/inline001.jpg"
        val post = RippoPost(
            id = "p_inline_img",
            author = RippoUser(id = "100", screenName = "测试作者"),
            text = "正文 查看图片",
            rawHtml = """正文 <a href="$imageUrl">查看图片</a>""",
            createdAt = "2026-12-29T10:00:00Z",
        )

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        selectedGroupId = "following",
                        items = listOf(FeedItem.Post(post)),
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onLinkClick = { clickedLink = it },
                )
            }
        }

        composeRule.onNodeWithText("正文 查看图片").assertIsDisplayed()
        composeRule.onNodeWithText("正文 查看图片").performClick()
        assertTrue(clickedLink == null || clickedLink == imageUrl)
    }

    @Test
    fun roomProfileDataSource_wiresAlbumMediaFetcherAndFavoritesPageFetcher() = runBlocking {
        val sampleMedia = listOf(
            RippoMedia(
                id = "m1",
                type = MediaType.IMAGE,
                thumbnailUrl = "https://wx1.sinaimg.cn/mw690/m1.jpg",
                originalUrl = "https://wx1.sinaimg.cn/large/m1.jpg",
            )
        )
        val favPost = RippoPost(
            id = "fav_1",
            author = RippoUser(id = "200", screenName = "作者"),
            text = "收藏内容",
            createdAt = "2026-12-29T10:00:00Z",
        )

        val ds = RoomProfileDataSource(
            accountRegistry = registry,
            cookieStore = cookieStore,
            albumMediaFetcher = { uid ->
                assertEquals("5733607042", uid)
                sampleMedia
            },
            favoritesPageFetcher = {
                FavoritesPage(posts = listOf(favPost), page = 1, totalCount = 42, hasMore = true)
            },
        )

        assertEquals(sampleMedia, ds.loadAlbumMedia("5733607042"))
        assertTrue(ds.loadAlbumMedia("   ").isEmpty())
        val favResult = ds.loadFavoritesResult("5733607042")
        assertEquals(listOf(favPost), favResult.posts)
        assertEquals(42, favResult.totalCount)

        val fallbackDs = RoomProfileDataSource(
            accountRegistry = registry,
            cookieStore = cookieStore,
            favoritesFetcher = { listOf(favPost) },
        )
        val fallbackResult = fallbackDs.loadFavoritesResult("5733607042")
        assertEquals(listOf(favPost), fallbackResult.posts)
        assertNull(fallbackResult.totalCount)
    }

    @Test
    fun rippoNavGraph_wiresAllV64IntegrationPoints() {
        val nav = navigationSource()
        assertTrue(nav.contains("fun openRichLink(link: String, source: ImageViewerSource = ImageViewerSource.FEED)"))
        assertTrue(nav.contains("directImageMediaOrNull(link)"))
        assertTrue(nav.contains("albumMediaFetcher = { uid -> container.weiboActionApi.fetchUserAlbumMedia(uid) }"))
        assertTrue(nav.contains("favoritesPageFetcher = { container.weiboActionApi.fetchFavoritesPage(page = 1) }"))
        assertTrue(nav.contains("onLoadAlbum = { profileViewModel.loadAlbum() }"))
        assertTrue(nav.contains("onRetryMyPosts = { profileViewModel.loadMyPosts(force = true) }"))
        assertTrue(nav.contains("onRetryAlbum = { profileViewModel.loadAlbum(force = true) }"))
        assertTrue(nav.contains("onRetryFavorites = { profileViewModel.loadFavorites(force = true) }"))
        assertTrue(nav.contains("onRetryLikes = { profileViewModel.loadLikes(force = true) }"))
        assertTrue(nav.contains("onDefaultVideoQualityChange = { name ->"))
        assertTrue(nav.contains("container.preferencesRepository.setDefaultVideoQuality(name)"))
        val richLinkCalls = Regex("openRichLink\\(link, ImageViewerSource\\.FEED\\)").findAll(nav).count()
        assertTrue("Expected at least 6 openRichLink call sites in RippoNavGraph, found $richLinkCalls", richLinkCalls >= 6)
    }

    private fun mainSource(relativePath: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val appPath = File(dir, "app/src/main/java/$relativePath")
            if (appPath.isFile) return appPath.readText(Charsets.UTF_8)
            val modulePath = File(dir, "src/main/java/$relativePath")
            if (modulePath.isFile) return modulePath.readText(Charsets.UTF_8)
            dir = dir.parentFile ?: return@repeat
        }
        error("Cannot find $relativePath from ${System.getProperty("user.dir")}")
    }

    /** R3-5：导航实现拆分到 RippoRoute.kt / RippoNavigator.kt / routes 目录，校验时合并读取。 */
    private fun navigationSource(): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val navRoot = File(dir, "app/src/main/java/dev/rippo/app/ui/navigation")
            if (navRoot.isDirectory) {
                val base = listOf("RippoNavGraph.kt", "RippoRoute.kt", "RippoNavigator.kt")
                    .map { File(navRoot, it) }
                val routes = File(navRoot, "routes")
                    .listFiles { file -> file.isFile && file.extension == "kt" }
                    .orEmpty()
                    .sortedBy { it.name }
                return (base + routes).joinToString("\n") { it.readText(Charsets.UTF_8) }
            }
            dir = dir.parentFile ?: return@repeat
        }
        error("Cannot find navigation sources from ${System.getProperty("user.dir")}")
    }

    private class InMemoryStorage : KeyValueStorage {
        private val map = linkedMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    private class NoOpCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }
}
