package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.ProfileCallbacks
import dev.rippo.app.ui.profile.ProfileHubTab
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.viewmodel.ProfileAccountDetails
import dev.rippo.app.ui.viewmodel.ProfileDataSource
import dev.rippo.app.ui.viewmodel.ProfileFavoritesResult
import dev.rippo.app.ui.viewmodel.ProfileLocalItems
import dev.rippo.app.ui.viewmodel.ProfileLocalStore
import dev.rippo.app.ui.viewmodel.ProfileSnapshot
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class V64ProfileHubFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun profileHubTabBar_fitsAllFiveTabsInside360dp_withZeroClippingOrOverlap() {
        val state = ProfileUiState(
            currentUser = RippoUser(id = "5733607042", screenName = "一碗面条九块半"),
            followingCount = 292,
            followersCount = 11,
            weiboCount = 12345,
            accounts = listOf(AccountSummary("5733607042", "一碗面条九块半", isActive = true)),
        )

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                ProfileScreen(state = state)
            }
        }

        scrollTo("profile_hub_tab_bar")
        val barBounds = composeRule.onNodeWithTag("profile_hub_tab_bar").getUnclippedBoundsInRoot()
        val barWidth = barBounds.right - barBounds.left
        assertTrue("tab bar should fit within 360dp width, actual=$barWidth", barWidth.value <= 360f)

        val tabBounds = ProfileHubTab.entries.map { tab ->
            val node = composeRule.onNodeWithTag("profile_tab_${tab.name}")
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "tab ${tab.name} left (${bounds.left}) should be >= bar left (${barBounds.left})",
                bounds.left.value >= barBounds.left.value - 1f,
            )
            assertTrue(
                "tab ${tab.name} right (${bounds.right}) should be <= bar right (${barBounds.right})",
                bounds.right.value <= barBounds.right.value + 1f,
            )
            tab to bounds
        }

        // Verify compact label on POSTS tab (no redundant "(1.2万)" suffix).
        composeRule.onNodeWithTag("profile_tab_POSTS").assertTextEquals("微博")

        // Verify strictly ordered, non-overlapping tabs.
        for (i in 0 until tabBounds.lastIndex) {
            val (curTab, cur) = tabBounds[i]
            val (nextTab, next) = tabBounds[i + 1]
            assertTrue(
                "tab $curTab right (${cur.right}) overlaps $nextTab left (${next.left})",
                cur.right.value <= next.left.value + 1f,
            )
        }
    }

    @Test
    fun profileHub_switchesTabs_autoLoadsOncePerTab_andSupportsDedicatedAlbumAndRetry() {
        var loadMyPostsCalls = 0
        var loadAlbumCalls = 0
        var loadFavoritesCalls = 0
        var loadLikesCalls = 0
        var retryAlbumCalls = 0
        var retryFavoritesCalls = 0
        var openFavoritesCalls = 0

        val state by mutableStateOf(
            ProfileUiState(
                currentUser = RippoUser(id = "5733607042", screenName = "一碗面条九块半"),
                weiboCount = 221,
                favoritesCount = 0,
                accounts = listOf(AccountSummary("5733607042", "一碗面条九块半", isActive = true)),
                // Text-only post so extractAlbumMedia(myPosts) is empty -> ALBUM must call onLoadAlbum.
                myPosts = listOf(samplePost("p1", "纯文字微博")),
            )
        )

        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = state,
                    callbacks = ProfileCallbacks(
                        onLoadMyPosts = { loadMyPostsCalls++ },
                        onLoadAlbum = { loadAlbumCalls++ },
                        onLoadFavorites = { loadFavoritesCalls++ },
                        onLoadLikes = { loadLikesCalls++ },
                        onRetryAlbum = { retryAlbumCalls++ },
                        onRetryFavorites = { retryFavoritesCalls++ },
                        onOpenFavorites = { openFavoritesCalls++ },
                    ),
                )
            }
        }

        // Switch to ALBUM: triggers dedicated onLoadAlbum exactly once (not onLoadMyPosts).
        scrollTo("profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_ALBUM").performClick()
        assertEquals(1, loadAlbumCalls)
        assertEquals(0, loadMyPostsCalls)

        scrollTo("profile_album_empty")
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retryAlbumCalls)

        // Switch to FAVORITES: unknown total must NOT lie with "共 0 条收藏".
        scrollTo("profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_FAVORITES").performClick()
        assertEquals(1, loadFavoritesCalls)
        scrollTo("profile_favorites_empty")
        composeRule.onNodeWithText("共 0 条收藏", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retryFavoritesCalls)
        composeRule.onNodeWithTag("profile_favorites_open_all").performClick()
        assertEquals(1, openFavoritesCalls)

        // Switch to LIKES: triggers onLoadLikes exactly once.
        scrollTo("profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_LIKES").performClick()
        assertEquals(1, loadLikesCalls)
    }

    @Test
    fun profileHub_showsAuthoritativeFavoritesCount_whenKnown_andRendersDirectAlbumMedia() {
        val directMedia = listOf(
            RippoMedia("wall_1", MediaType.IMAGE, "https://img/w1t.jpg", "https://img/w1.jpg"),
            RippoMedia("wall_2", MediaType.VIDEO, "https://img/w2t.jpg", "https://img/w2.mp4", durationSec = 42),
        )
        var clickedIndex = -1
        val state = ProfileUiState(
            currentUser = RippoUser(id = "u1", screenName = "测试用户"),
            accounts = listOf(AccountSummary("u1", "测试用户", isActive = true)),
            albumMedia = directMedia,
            favoritesTotalCount = 42,
            favoritesLoaded = true,
        )

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                ProfileScreen(
                    state = state,
                    onMediaClick = { _, index -> clickedIndex = index },
                )
            }
        }

        // Settings remains strictly absent from ProfileScreen.
        composeRule.onNodeWithTag("profile_entry_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_settings_button").assertDoesNotExist()

        scrollTo("profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_ALBUM").performClick()
        scrollTo("profile_album_item_0")
        composeRule.onNodeWithTag("profile_album_item_0").assertIsDisplayed().performClick()
        assertEquals(0, clickedIndex)

        scrollTo("profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_FAVORITES").performClick()
        scrollTo("profile_favorites_empty")
        composeRule.onNodeWithText("共 42 条收藏", substring = true).assertIsDisplayed()
    }

    @Test
    fun profileHub_autoLoadsSelectedTabAfterLoginTransition() {
        var loggedOut by mutableStateOf(true)
        var loadFavoritesCalls = 0
        var loadAlbumCalls = 0

        composeRule.setContent {
            RippoTheme {
                val state = if (loggedOut) {
                    ProfileUiState(currentUser = RippoUser(id = "guest", screenName = "未登录"))
                } else {
                    ProfileUiState(
                        currentUser = RippoUser(id = "5733607042", screenName = "一碗面条九块半"),
                        accounts = listOf(AccountSummary("5733607042", "一碗面条九块半", isActive = true)),
                    )
                }
                ProfileScreen(
                    state = state,
                    callbacks = ProfileCallbacks(
                        onLoadAlbum = { loadAlbumCalls++ },
                        onLoadFavorites = { loadFavoritesCalls++ },
                    ),
                )
            }
        }

        // Logged out -> no API calls.
        assertEquals(0, loadAlbumCalls)
        assertEquals(0, loadFavoritesCalls)

        composeRule.runOnIdle { loggedOut = false }
        composeRule.waitForIdle()
        scrollTo("profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_FAVORITES").performClick()
        assertEquals(1, loadFavoritesCalls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun profileViewModel_refreshPreservesLoadedTabsForSameUid_andNeverCachesEmptyResults() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val media1 = RippoMedia("m1", MediaType.IMAGE, "https://img/t1.jpg", "https://img/1.jpg")
        val post1 = samplePost("p1", "第一条", media = listOf(media1))
        val fav1 = samplePost("f1", "收藏一")
        val like1 = samplePost("l1", "赞过一")

        var returnEmpty = true
        var userPostsCalls = 0
        var favoritesCalls = 0
        var likesCalls = 0

        val dataSource = object : ProfileDataSource {
            override suspend fun loadAccount(accountUid: String?): ProfileSnapshot = ProfileSnapshot(
                activeAccount = ProfileAccountDetails(
                    user = RippoUser(id = "u1", screenName = "Alice"),
                    weiboCount = 10,
                ),
                accounts = listOf(AccountSummary("u1", "Alice", isActive = true)),
            )

            override suspend fun loadUserPosts(accountUid: String): List<RippoPost> {
                userPostsCalls++
                return if (returnEmpty) emptyList() else listOf(post1)
            }

            override suspend fun loadFavoritesResult(accountUid: String): ProfileFavoritesResult {
                favoritesCalls++
                return if (returnEmpty) {
                    ProfileFavoritesResult(emptyList(), totalCount = null)
                } else {
                    ProfileFavoritesResult(listOf(fav1), totalCount = 19)
                }
            }

            override suspend fun loadLikedPosts(accountUid: String): List<RippoPost> {
                likesCalls++
                return if (returnEmpty) emptyList() else listOf(like1)
            }
        }

        val vm = ProfileViewModel(dataSource, EmptyLocalStore, coroutineScope = scope)
        advanceUntilIdle()

        // First pass returns empty -> must NOT permanently cache empty result.
        vm.loadMyPosts()
        vm.loadFavorites()
        vm.loadLikes()
        advanceUntilIdle()
        assertEquals(1, userPostsCalls)
        assertEquals(1, favoritesCalls)
        assertEquals(1, likesCalls)
        assertTrue(vm.uiState.value.myPosts.isEmpty())
        assertTrue(vm.uiState.value.favoritePosts.isEmpty())
        assertTrue(vm.uiState.value.likedPosts.isEmpty())
        assertNull(vm.uiState.value.favoritesTotalCount)

        // Second pass returns real data -> retries cleanly without needing force=true!
        returnEmpty = false
        vm.loadMyPosts()
        vm.loadFavorites()
        vm.loadLikes()
        advanceUntilIdle()
        assertEquals(2, userPostsCalls)
        assertEquals(2, favoritesCalls)
        assertEquals(2, likesCalls)
        assertEquals(listOf(post1), vm.uiState.value.myPosts)
        assertEquals(listOf(fav1), vm.uiState.value.favoritePosts)
        assertEquals(19, vm.uiState.value.favoritesTotalCount)
        assertEquals(19, vm.uiState.value.favoritesCount)
        assertEquals(listOf(like1), vm.uiState.value.likedPosts)

        // Re-tapping Profile bottom tab triggers refresh() for SAME uid -> MUST preserve loaded tabs!
        vm.refresh()
        advanceUntilIdle()
        assertEquals(listOf(post1), vm.uiState.value.myPosts)
        assertEquals(listOf(fav1), vm.uiState.value.favoritePosts)
        assertEquals(19, vm.uiState.value.favoritesTotalCount)
        assertEquals(19, vm.uiState.value.favoritesCount)
        assertEquals(listOf(like1), vm.uiState.value.likedPosts)

        // Non-forced reload does NOT re-fetch already populated tabs.
        vm.loadMyPosts()
        vm.loadFavorites()
        vm.loadLikes()
        advanceUntilIdle()
        assertEquals(2, userPostsCalls)
        assertEquals(2, favoritesCalls)
        assertEquals(2, likesCalls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun profileViewModel_loadAlbum_usesDirectWall_fallsBackToMyPosts_andRetriesOnError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val wallMedia = RippoMedia("wall_1", MediaType.IMAGE, "https://img/wt.jpg", "https://img/w.jpg")
        val postMedia = RippoMedia("post_1", MediaType.IMAGE, "https://img/pt.jpg", "https://img/p.jpg")
        val postWithMedia = samplePost("p1", "带图微博", media = listOf(postMedia))

        var albumMode = "throw" // "throw" -> "empty" -> "wall"
        var postsMode = "throw" // "throw" -> "ok"

        val dataSource = object : ProfileDataSource {
            override suspend fun loadAccount(accountUid: String?): ProfileSnapshot = ProfileSnapshot(
                activeAccount = ProfileAccountDetails(
                    user = RippoUser(id = "u1", screenName = "Alice"),
                    weiboCount = 5,
                ),
                accounts = listOf(AccountSummary("u1", "Alice", isActive = true)),
            )

            override suspend fun loadAlbumMedia(accountUid: String): List<RippoMedia> = when (albumMode) {
                "throw" -> throw IOException("album wall down")
                "empty" -> emptyList()
                else -> listOf(wallMedia)
            }

            override suspend fun loadUserPosts(accountUid: String): List<RippoPost> = when (postsMode) {
                "throw" -> throw IOException("posts down")
                else -> listOf(postWithMedia)
            }
        }

        val vm = ProfileViewModel(dataSource, EmptyLocalStore, coroutineScope = scope)
        advanceUntilIdle()

        // 1. Both album wall and myPosts fail -> surfaces error cleanly.
        vm.loadAlbum()
        advanceUntilIdle()
        assertEquals("album wall down", vm.uiState.value.albumError)
        assertTrue(vm.uiState.value.albumMedia.isEmpty())

        // 2. Album wall returns empty, myPosts succeeds -> extracts media from myPosts automatically.
        albumMode = "empty"
        postsMode = "ok"
        vm.loadAlbum(force = true)
        advanceUntilIdle()
        assertNull(vm.uiState.value.albumError)
        assertEquals(listOf(postMedia), vm.uiState.value.albumMedia)

        // 3. Direct album wall succeeds on force refresh -> prefers dedicated wall media.
        albumMode = "wall"
        vm.loadAlbum(force = true)
        advanceUntilIdle()
        assertNull(vm.uiState.value.albumError)
        assertEquals(listOf(wallMedia), vm.uiState.value.albumMedia)
    }

    private object EmptyLocalStore : ProfileLocalStore {
        override suspend fun loadItems(accountUid: String) = ProfileLocalItems()
        override suspend fun saveReadLater(accountUid: String, items: List<dev.rippo.app.ui.profile.ReadLaterItem>) {}
        override suspend fun saveBrowseHistory(accountUid: String, items: List<dev.rippo.app.ui.profile.BrowseHistoryItem>) {}
    }

    private fun scrollTo(targetTag: String) {
        composeRule.onNodeWithTag("profile_overview_list").performScrollToNode(hasTestTag(targetTag))
    }

    private fun samplePost(
        id: String,
        text: String,
        media: List<RippoMedia> = emptyList(),
    ): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "5733607042", screenName = "一碗面条九块半"),
        text = text,
        createdAt = "2026-12-29T10:00:00Z",
        media = media,
    )
}
