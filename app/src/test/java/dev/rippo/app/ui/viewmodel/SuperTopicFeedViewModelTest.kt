package dev.rippo.app.ui.viewmodel

import dev.rippo.app.data.api.OnlineException
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.SuperTopicSummary
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SuperTopicFeedViewModelTest {

    private fun samplePost(id: String, text: String = "超话微博 $id"): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u-1", screenName = "Rippo 博主"),
        text = text,
        createdAt = "2026-12-27T10:00:00Z",
        superTopicTag = "#Rippo 超话#",
        likesCount = 2,
    )

    private class FakeSuperTopicFeedDataSource : SuperTopicFeedDataSource {
        var myTopics: List<SuperTopicSummary> = emptyList()
        var feedPosts: List<RippoPost> = emptyList()
        var searchPostsResult: List<RippoPost> = emptyList()

        var myTopicsError: Throwable? = null
        var feedError: Throwable? = null
        var searchError: Throwable? = null
        var checkInError: Throwable? = null

        var feedGate: CompletableDeferred<Unit>? = null
        var checkInGate: CompletableDeferred<Unit>? = null

        var myTopicCalls: Int = 0
        val feedRequests = mutableListOf<Pair<String, String?>>()
        val searchRequests = mutableListOf<Pair<String, Int>>()
        val checkInRequests = mutableListOf<String>()

        override suspend fun fetchMySuperTopics(): List<SuperTopicSummary> {
            myTopicCalls += 1
            myTopicsError?.let { throw it }
            return myTopics
        }

        override suspend fun fetchSuperTopicFeed(containerId: String, sinceId: String?): List<RippoPost> {
            feedRequests += containerId to sinceId
            feedGate?.await()
            feedError?.let { throw it }
            return feedPosts
        }

        override suspend fun searchPosts(query: String, page: Int): List<RippoPost> {
            searchRequests += query to page
            searchError?.let { throw it }
            return searchPostsResult
        }

        override suspend fun checkInSuperTopic(containerId: String) {
            checkInRequests += containerId
            checkInGate?.await()
            checkInError?.let { throw it }
        }
    }

    @Test
    fun directContainerId_loadsFeedWithoutMyTopicsLookup() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            feedPosts = listOf(samplePost("p-1"), samplePost("p-2"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = " 100808TOPIC ",
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(0, fake.myTopicCalls)
        assertTrue(fake.searchRequests.isEmpty())
        assertEquals(listOf("100808TOPIC" to null), fake.feedRequests)
        assertEquals("Rippo 超话", state.topicName)
        assertEquals("100808TOPIC", state.containerId)
        assertEquals(listOf("p-1", "p-2"), state.posts.map { it.id })
        assertTrue(state.hasResolved)
        assertFalse(state.isFallback)
        assertNull(state.checkInDisabledReason)
        assertFalse(state.isCheckedIn)
        assertFalse(state.isLoading)
        assertFalse(state.isRefreshing)
        assertNull(state.errorMessage)
        assertTrue(fake.checkInRequests.isEmpty())
    }

    @Test
    fun blankContainerId_matchesMyTopicByNameIgnoringHashesAndLoadsFeed() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            myTopics = listOf(
                SuperTopicSummary(id = "other-topic", name = "别的超话"),
                SuperTopicSummary(id = "ct-topic", name = "Rippo 超话", level = 4),
            )
            feedPosts = listOf(samplePost("p-1"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = "   ",
            topicName = "  #Rippo 超话#  ",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, fake.myTopicCalls)
        assertTrue(fake.searchRequests.isEmpty())
        assertEquals(listOf("ct-topic" to null), fake.feedRequests)
        assertEquals("ct-topic", state.containerId)
        assertEquals(listOf("p-1"), state.posts.map { it.id })
        assertTrue(state.hasResolved)
        assertFalse(state.isFallback)
        assertNull(state.checkInDisabledReason)
        assertNull(state.errorMessage)
    }

    @Test
    fun blankContainerId_notFound_fallsBackToSearchPostsAndDisablesCheckIn() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            myTopics = listOf(SuperTopicSummary(id = "other-topic", name = "别的超话"))
            searchPostsResult = listOf(samplePost("s-1"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = null,
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, fake.myTopicCalls)
        assertEquals(listOf("#Rippo 超话#" to 1), fake.searchRequests)
        assertTrue(fake.feedRequests.isEmpty())
        assertEquals(listOf("s-1"), state.posts.map { it.id })
        assertTrue(state.hasResolved)
        assertTrue(state.isFallback)
        assertEquals("", state.containerId)
        assertEquals(SUPER_TOPIC_FALLBACK_REASON_NOT_FOUND, state.checkInDisabledReason)
        assertNull(state.errorMessage)

        viewModel.checkIn()
        advanceUntilIdle()
        assertTrue(fake.checkInRequests.isEmpty())
        assertFalse(viewModel.uiState.value.isCheckedIn)
        assertNull(viewModel.uiState.value.checkInMessage)
    }

    @Test
    fun blankContainerId_myTopicsFailure_fallsBackSafelyWithLoadFailedReason() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            myTopicsError = OnlineException(OnlineFailureKind.SERVER)
            searchPostsResult = listOf(samplePost("s-1"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = null,
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, fake.myTopicCalls)
        assertEquals(listOf("#Rippo 超话#" to 1), fake.searchRequests)
        assertTrue(fake.feedRequests.isEmpty())
        assertEquals(listOf("s-1"), state.posts.map { it.id })
        assertTrue(state.hasResolved)
        assertTrue(state.isFallback)
        assertEquals(SUPER_TOPIC_FALLBACK_REASON_LOAD_FAILED, state.checkInDisabledReason)
        assertNull(state.errorMessage)
        assertFalse(state.isLoading)
    }

    @Test
    fun blankContainerId_bothLookupAndSearchFail_showsErrorAndRetryRecovers() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            myTopicsError = OnlineException(OnlineFailureKind.SERVER)
            searchError = IllegalStateException("server body secret")
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = null,
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertEquals(SUPER_TOPIC_LOAD_ERROR_MESSAGE, failed.errorMessage)
        assertFalse(failed.errorMessage.orEmpty().contains("secret"))
        assertFalse(failed.hasResolved)
        assertFalse(failed.isLoading)
        assertTrue(failed.posts.isEmpty())
        assertEquals(1, fake.myTopicCalls)
        assertEquals(1, fake.searchRequests.size)

        fake.myTopicsError = null
        fake.searchError = null
        fake.myTopics = listOf(SuperTopicSummary(id = "ct-topic", name = "Rippo 超话"))
        fake.feedPosts = listOf(samplePost("p-1"))
        viewModel.refresh()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertNull(recovered.errorMessage)
        assertTrue(recovered.hasResolved)
        assertFalse(recovered.isFallback)
        assertEquals("ct-topic", recovered.containerId)
        assertEquals(listOf("p-1"), recovered.posts.map { it.id })
        assertEquals(2, fake.myTopicCalls)
        assertEquals(listOf("ct-topic" to null), fake.feedRequests)
    }

    @Test
    fun blankContainerIdAndTopicName_showsMissingInfoErrorWithoutRequests() = runTest {
        val fake = FakeSuperTopicFeedDataSource()
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = "  ",
            topicName = "  #  ",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(SUPER_TOPIC_MISSING_NAME_MESSAGE, state.errorMessage)
        assertFalse(state.hasResolved)
        assertFalse(state.isLoading)
        assertEquals(0, fake.myTopicCalls)
        assertTrue(fake.searchRequests.isEmpty())
        assertTrue(fake.feedRequests.isEmpty())
    }

    @Test
    fun nullDataSource_showsServiceUnavailableError() = runTest {
        val viewModel = SuperTopicFeedViewModel(
            dataSource = null,
            containerId = "100808TOPIC",
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(SUPER_TOPIC_UNAVAILABLE_MESSAGE, state.errorMessage)
        assertFalse(state.hasResolved)
        assertFalse(state.isLoading)
        assertTrue(state.posts.isEmpty())
    }

    @Test
    fun checkIn_successUpdatesState_preventsDoubleCall_andSurvivesRefresh() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            feedPosts = listOf(samplePost("p-1"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = "ct-topic",
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        // 初始解析完成后才可签到；进行中的门控制检查状态。
        fake.checkInGate = CompletableDeferred()
        viewModel.checkIn()
        runCurrent()
        assertTrue(viewModel.uiState.value.isCheckingIn)
        assertEquals(listOf("ct-topic"), fake.checkInRequests)

        viewModel.checkIn()
        runCurrent()
        assertEquals(1, fake.checkInRequests.size)

        fake.checkInGate?.complete(Unit)
        advanceUntilIdle()
        val checked = viewModel.uiState.value
        assertTrue(checked.isCheckedIn)
        assertFalse(checked.isCheckingIn)
        assertEquals(SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE, checked.checkInMessage)

        // 已签到后重复点击不再发请求。
        viewModel.checkIn()
        advanceUntilIdle()
        assertEquals(1, fake.checkInRequests.size)

        // 刷新同一 containerId 不清掉已签到状态。
        fake.feedPosts = listOf(samplePost("p-2"))
        viewModel.refresh()
        advanceUntilIdle()
        val refreshed = viewModel.uiState.value
        assertEquals(listOf("p-2"), refreshed.posts.map { it.id })
        assertTrue(refreshed.isCheckedIn)
        assertFalse(refreshed.isCheckingIn)
        assertNull(refreshed.errorMessage)
    }

    @Test
    fun checkIn_beforeResolution_isIgnored() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            feedPosts = listOf(samplePost("p-1"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = "ct-topic",
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        viewModel.checkIn()
        runCurrent()
        assertTrue(fake.checkInRequests.isEmpty())
        assertFalse(viewModel.uiState.value.isCheckedIn)

        advanceUntilIdle()
        assertEquals("ct-topic", viewModel.uiState.value.containerId)
        assertEquals(listOf("p-1"), viewModel.uiState.value.posts.map { it.id })
    }

    @Test
    fun matchedMyTopicAlreadyCheckedIn_marksCheckedInAndSkipsCheckInRequest() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            myTopics = listOf(
                SuperTopicSummary(id = "ct-topic", name = "Rippo 超话", isCheckedIn = true),
            )
            feedPosts = listOf(samplePost("p-1"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = null,
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("ct-topic", state.containerId)
        assertTrue(state.isCheckedIn)
        assertFalse(state.isCheckingIn)
        assertEquals(listOf("p-1"), state.posts.map { it.id })

        viewModel.checkIn()
        advanceUntilIdle()
        assertTrue(fake.checkInRequests.isEmpty())
    }

    @Test
    fun checkIn_failure_keepsUncheckedAndShowsFixedError_thenRetrySucceeds() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            feedPosts = listOf(samplePost("p-1"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = "ct-topic",
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        fake.checkInError = IllegalStateException("secret server failure")
        viewModel.checkIn()
        advanceUntilIdle()
        val failed = viewModel.uiState.value
        assertFalse(failed.isCheckedIn)
        assertFalse(failed.isCheckingIn)
        assertEquals(SUPER_TOPIC_CHECKIN_ERROR_MESSAGE, failed.checkInMessage)
        assertFalse(failed.checkInMessage.orEmpty().contains("secret"))
        assertEquals(listOf("ct-topic"), fake.checkInRequests)

        fake.checkInError = null
        viewModel.checkIn()
        advanceUntilIdle()
        val recovered = viewModel.uiState.value
        assertTrue(recovered.isCheckedIn)
        assertFalse(recovered.isCheckingIn)
        assertEquals(SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE, recovered.checkInMessage)
        assertEquals(listOf("ct-topic", "ct-topic"), fake.checkInRequests)
    }

    @Test
    fun refreshFailure_keepsOldPostsAndShowsError_thenRefreshRecovers() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            feedPosts = listOf(samplePost("p-old"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = "ct-topic",
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        fake.feedError = OnlineException(OnlineFailureKind.SERVER)
        viewModel.refresh()
        advanceUntilIdle()
        val failed = viewModel.uiState.value
        assertEquals(listOf("p-old"), failed.posts.map { it.id })
        assertTrue(failed.hasResolved)
        assertEquals(SUPER_TOPIC_LOAD_ERROR_MESSAGE, failed.errorMessage)
        assertFalse(failed.isRefreshing)
        assertFalse(failed.isLoading)

        fake.feedError = null
        fake.feedPosts = listOf(samplePost("p-new"))
        viewModel.refresh()
        advanceUntilIdle()
        val recovered = viewModel.uiState.value
        assertNull(recovered.errorMessage)
        assertEquals(listOf("p-new"), recovered.posts.map { it.id })
        assertTrue(recovered.hasResolved)
        assertEquals(3, fake.feedRequests.size)
    }

    @Test
    fun concurrentRefresh_isDeduplicated_andKeepsPostsWhileRefreshing() = runTest {
        val fake = FakeSuperTopicFeedDataSource().apply {
            feedPosts = listOf(samplePost("p-old"))
        }
        val viewModel = SuperTopicFeedViewModel(
            dataSource = fake,
            containerId = "ct-topic",
            topicName = "Rippo 超话",
            coroutineScope = this,
        )
        advanceUntilIdle()

        val gate = CompletableDeferred<Unit>()
        fake.feedGate = gate
        fake.feedPosts = listOf(samplePost("p-new"))
        viewModel.refresh()
        runCurrent()

        val refreshing = viewModel.uiState.value
        assertTrue(refreshing.isRefreshing)
        assertFalse(refreshing.isLoading)
        assertTrue(refreshing.hasResolved)
        assertEquals(listOf("p-old"), refreshing.posts.map { it.id })

        viewModel.refresh()
        runCurrent()
        assertEquals(2, fake.feedRequests.size)

        gate.complete(Unit)
        advanceUntilIdle()
        val done = viewModel.uiState.value
        assertFalse(done.isRefreshing)
        assertEquals(listOf("p-new"), done.posts.map { it.id })
        assertEquals(2, fake.feedRequests.size)
    }
}
