package dev.rippo.app.ui.viewmodel

import dev.rippo.app.data.api.OnlineException
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserProfileViewModelTest {

    private fun sampleUser(uid: String = "u-1", name: String = "Rippo 用户"): RippoUser = RippoUser(
        id = uid,
        screenName = name,
        avatarUrl = "https://example.com/avatar.jpg",
        verified = true,
    )

    private fun sampleProfile(uid: String = "u-1"): WeiboUserProfile = WeiboUserProfile(
        user = sampleUser(uid = uid),
        description = "真实用户简介",
        followersCount = 34_000,
        followingCount = 12_345,
        postsCount = 88,
        location = "上海",
    )

    private fun samplePost(id: String, text: String = "用户微博 $id"): RippoPost = RippoPost(
        id = id,
        author = sampleUser(uid = "u-1", name = "Rippo 用户"),
        text = text,
        createdAt = "2026-12-27T10:00:00Z",
        likesCount = 3,
        commentsCount = 2,
        repostsCount = 1,
    )

    private class FakeUserProfileDataSource : UserProfileDataSource {
        var profile: WeiboUserProfile? = null
        var posts: List<RippoPost> = emptyList()
        var resolveUid: String? = null
        var searchUsersResult: List<RippoUser> = emptyList()

        var profileError: Throwable? = null
        var postsError: Throwable? = null
        var resolveError: Throwable? = null
        var searchUsersError: Throwable? = null

        var profileGate: CompletableDeferred<Unit>? = null
        var postsGate: CompletableDeferred<Unit>? = null

        val profileRequests = mutableListOf<String>()
        val postsRequests = mutableListOf<Pair<String, String?>>()
        val resolveRequests = mutableListOf<String>()
        val searchUsersRequests = mutableListOf<String>()

        override suspend fun fetchUserProfile(uid: String): WeiboUserProfile {
            profileRequests += uid
            profileGate?.await()
            profileError?.let { throw it }
            val fixture = requireNotNull(profile) { "profile fixture missing" }
            return fixture.copy(user = fixture.user.copy(id = uid))
        }

        override suspend fun fetchUserPosts(uid: String, sinceId: String?): List<RippoPost> {
            postsRequests += uid to sinceId
            postsGate?.await()
            postsError?.let { throw it }
            return posts
        }

        override suspend fun resolveUserUidByScreenName(screenName: String): String? {
            resolveRequests += screenName
            resolveError?.let { throw it }
            return resolveUid
        }

        override suspend fun searchUsers(query: String): List<RippoUser> {
            searchUsersRequests += query
            searchUsersError?.let { throw it }
            return searchUsersResult
        }
    }

    @Test
    fun uidProvided_loadsProfileAndPostsDirectly() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            profile = sampleProfile("u-fixture")
            posts = listOf(samplePost("p-1"), samplePost("p-2"))
        }
        val viewModel = UserProfileViewModel(
            dataSource = fake,
            uid = " 1001 ",
            screenName = "shouldNotResolve",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf("1001"), fake.profileRequests)
        assertEquals(listOf("1001" to null), fake.postsRequests)
        assertTrue(fake.resolveRequests.isEmpty())
        assertTrue(fake.searchUsersRequests.isEmpty())
        assertEquals("1001", state.profile?.user?.id)
        assertEquals("Rippo 用户", state.profile?.user?.screenName)
        assertEquals("真实用户简介", state.profile?.description)
        assertEquals(34_000, state.profile?.followersCount)
        assertEquals(listOf("p-1", "p-2"), state.posts.map { it.id })
        assertFalse(state.isLoading)
        assertFalse(state.isRefreshing)
        assertFalse(state.isPostsLoading)
        assertNull(state.errorMessage)
        assertNull(state.postsErrorMessage)
    }

    @Test
    fun screenNameResolvesUidBeforeFetchingProfileAndPosts() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            resolveUid = "u-99"
            profile = sampleProfile("u-fixture")
            posts = listOf(samplePost("p-1"))
        }
        val viewModel = UserProfileViewModel(
            dataSource = fake,
            uid = "   ",
            screenName = "  @Alice ",
            coroutineScope = this,
        )
        advanceUntilIdle()

        assertEquals(listOf("Alice"), fake.resolveRequests)
        assertTrue(fake.searchUsersRequests.isEmpty())
        assertEquals(listOf("u-99"), fake.profileRequests)
        assertEquals(listOf("u-99" to null), fake.postsRequests)
        assertEquals("u-99", viewModel.uiState.value.profile?.user?.id)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun screenNameUsesSearchUsersExactFallbackWhenResolverReturnsNull() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            resolveUid = null
            searchUsersResult = listOf(
                RippoUser(id = "u-prefix", screenName = "AliceFan"),
                RippoUser(id = "u-exact", screenName = "@alice"),
            )
            profile = sampleProfile("u-fixture")
            posts = listOf(samplePost("p-1"))
        }
        val viewModel = UserProfileViewModel(
            dataSource = fake,
            uid = null,
            screenName = "Alice",
            coroutineScope = this,
        )
        advanceUntilIdle()

        assertEquals(listOf("Alice"), fake.resolveRequests)
        assertEquals(listOf("Alice"), fake.searchUsersRequests)
        assertEquals(listOf("u-exact"), fake.profileRequests)
        assertEquals(listOf("u-exact" to null), fake.postsRequests)
        assertNull(viewModel.uiState.value.errorMessage)
        assertEquals("u-exact", viewModel.uiState.value.profile?.user?.id)
    }

    @Test
    fun notFoundWhenResolveAndSearchHaveNoExactMatch() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            resolveUid = null
            searchUsersResult = listOf(RippoUser(id = "u-prefix", screenName = "AliceFan"))
            profile = sampleProfile()
        }
        val viewModel = UserProfileViewModel(
            dataSource = fake,
            uid = null,
            screenName = "@Alice",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf("Alice"), fake.resolveRequests)
        assertEquals(listOf("Alice"), fake.searchUsersRequests)
        assertTrue(fake.profileRequests.isEmpty())
        assertTrue(fake.postsRequests.isEmpty())
        assertEquals(USER_PROFILE_NOT_FOUND_MESSAGE, state.errorMessage)
        assertNull(state.profile)
        assertTrue(state.posts.isEmpty())
        assertFalse(state.isLoading)
        assertFalse(state.isRefreshing)
    }

    @Test
    fun blankTargets_showMissingInformationErrorWithoutAnyRequest() = runTest {
        val fake = FakeUserProfileDataSource()
        val viewModel = UserProfileViewModel(
            dataSource = fake,
            uid = "   ",
            screenName = "  @  ",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(fake.resolveRequests.isEmpty())
        assertTrue(fake.searchUsersRequests.isEmpty())
        assertTrue(fake.profileRequests.isEmpty())
        assertEquals(USER_PROFILE_MISSING_TARGET_MESSAGE, state.errorMessage)
        assertNull(state.profile)
        assertFalse(state.isLoading)
    }

    @Test
    fun nullDataSource_showsServiceUnavailableMessage() = runTest {
        val viewModel = UserProfileViewModel(
            dataSource = null,
            uid = "1001",
            screenName = null,
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(USER_PROFILE_UNAVAILABLE_MESSAGE, state.errorMessage)
        assertNull(state.profile)
        assertTrue(state.posts.isEmpty())
        assertFalse(state.isLoading)
        assertFalse(state.isRefreshing)
    }

    @Test
    fun profileFailure_neverLeaksRawExceptionText() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            profileError = IllegalStateException("secret server body 418")
        }
        val viewModel = UserProfileViewModel(fake, "1001", coroutineScope = this)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(USER_PROFILE_LOAD_ERROR_MESSAGE, state.errorMessage)
        assertFalse(state.errorMessage.orEmpty().contains("secret"))
        assertFalse(state.errorMessage.orEmpty().contains("418"))
        assertNull(state.profile)
        assertNull(state.postsErrorMessage)
        assertFalse(state.isLoading)
    }

    @Test
    fun profileFailure_needLoginUsesFixedReloginMessage() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            profileError = OnlineException(OnlineFailureKind.NEED_LOGIN)
        }
        val viewModel = UserProfileViewModel(fake, "1001", coroutineScope = this)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("登录状态已失效，请重新登录后重试", state.errorMessage)
        assertEquals(
            USER_PROFILE_LOAD_ERROR_MESSAGE,
            userProfileLoadErrorMessage(IllegalStateException("other")),
        )
        assertNull(state.profile)
        assertNull(state.postsErrorMessage)
    }

    @Test
    fun resolverFailure_showsLoadErrorNotNotFound() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            resolveError = OnlineException(OnlineFailureKind.SERVER)
            profile = sampleProfile()
        }
        val viewModel = UserProfileViewModel(
            dataSource = fake,
            uid = null,
            screenName = "Alice",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(USER_PROFILE_LOAD_ERROR_MESSAGE, state.errorMessage)
        assertTrue(fake.profileRequests.isEmpty())
        assertNull(state.profile)
        assertFalse(state.isLoading)
    }

    @Test
    fun postsFailure_keepsProfileAndRetryPostsRecovers() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            profile = sampleProfile()
            postsError = OnlineException(OnlineFailureKind.SERVER)
        }
        val viewModel = UserProfileViewModel(fake, "1001", coroutineScope = this)
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertNotNull(failed.profile)
        assertEquals("Rippo 用户", failed.profile?.user?.screenName)
        assertTrue(failed.posts.isEmpty())
        assertEquals(USER_PROFILE_POSTS_ERROR_MESSAGE, failed.postsErrorMessage)
        assertNull(failed.errorMessage)
        assertFalse(failed.isPostsLoading)

        fake.postsError = null
        fake.posts = listOf(samplePost("p-1"), samplePost("p-2"), samplePost("p-3"))
        viewModel.retryPosts()
        assertTrue(viewModel.uiState.value.isPostsLoading)
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertEquals(listOf("p-1", "p-2", "p-3"), recovered.posts.map { it.id })
        assertNull(recovered.postsErrorMessage)
        assertFalse(recovered.isPostsLoading)
        assertEquals(1, fake.profileRequests.size)
        assertEquals(2, fake.postsRequests.size)
        assertTrue(fake.resolveRequests.isEmpty())
    }

    @Test
    fun refreshFailure_clearsProfileAndNextRefreshRecovers() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            profile = sampleProfile()
            posts = listOf(samplePost("p-old"))
        }
        val viewModel = UserProfileViewModel(fake, "1001", coroutineScope = this)
        advanceUntilIdle()
        assertEquals(listOf("p-old"), viewModel.uiState.value.posts.map { it.id })

        fake.profileError = OnlineException(OnlineFailureKind.OFFLINE)
        viewModel.refresh()
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertNull(failed.profile)
        assertTrue(failed.posts.isEmpty())
        assertEquals("网络连接不可用，请检查网络后重试", failed.errorMessage)
        assertFalse(failed.isLoading)
        assertFalse(failed.isRefreshing)

        fake.profileError = null
        fake.posts = listOf(samplePost("p-new"))
        viewModel.refresh()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertNull(recovered.errorMessage)
        assertNotNull(recovered.profile)
        assertEquals(listOf("p-new"), recovered.posts.map { it.id })
        assertEquals(3, fake.profileRequests.size)
    }

    @Test
    fun concurrentRefresh_isDeduplicated_andExistingContentStaysDuringRefresh() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            profile = sampleProfile()
            posts = listOf(samplePost("p-old"))
        }
        val viewModel = UserProfileViewModel(fake, "1001", coroutineScope = this)
        advanceUntilIdle()
        assertEquals(1, fake.profileRequests.size)

        val nextProfileGate = CompletableDeferred<Unit>()
        fake.profileGate = nextProfileGate
        fake.posts = listOf(samplePost("p-new"))
        viewModel.refresh()
        runCurrent()

        val refreshing = viewModel.uiState.value
        assertTrue(refreshing.isRefreshing)
        assertFalse(refreshing.isLoading)
        assertEquals(listOf("p-old"), refreshing.posts.map { it.id })
        assertEquals("Rippo 用户", refreshing.profile?.user?.screenName)

        // 刷新进行中再次触发必须被去重，不追加请求。
        viewModel.refresh()
        runCurrent()
        assertEquals(2, fake.profileRequests.size)

        nextProfileGate.complete(Unit)
        advanceUntilIdle()
        val done = viewModel.uiState.value
        assertFalse(done.isRefreshing)
        assertEquals(listOf("p-new"), done.posts.map { it.id })
        assertEquals(2, fake.profileRequests.size)
    }

    @Test
    fun initialLoading_isDeduplicatedUntilGateCompletes() = runTest {
        val fake = FakeUserProfileDataSource().apply {
            profile = sampleProfile()
            posts = listOf(samplePost("p-1"))
            profileGate = CompletableDeferred()
        }
        val viewModel = UserProfileViewModel(fake, "1001", coroutineScope = this)
        runCurrent()

        assertTrue(viewModel.uiState.value.isLoading)
        assertNull(viewModel.uiState.value.profile)
        viewModel.refresh()
        runCurrent()
        assertEquals(1, fake.profileRequests.size)

        fake.profileGate?.complete(Unit)
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals("Rippo 用户", state.profile?.user?.screenName)
        assertEquals(listOf("p-1"), state.posts.map { it.id })
    }
}
