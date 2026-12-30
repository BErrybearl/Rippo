package dev.rippo.app.ui.viewmodel

import dev.rippo.app.data.api.FollowListPage
import dev.rippo.app.data.api.FollowUserMeta
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.OnlineResponseShape
import dev.rippo.app.data.api.WeiboApiException
import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CancellationException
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
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class FollowListViewModelTest {

    @Test
    fun refresh_loadsFirstPage_dedupsAndSupportsLoadMore() = runTest {
        val source = FakeFollowListDataSource()
        source.enqueue(
            page = FollowListPage(
                users = listOf(user("1"), user("2"), user("1")),
                nextPage = 2,
                hasMore = true,
                userMeta = mapOf("1" to FollowUserMeta(description = "简介1", followersCount = 120)),
            )
        )
        val viewModel = FollowListViewModel(
            uid = "u-100",
            isFollowers = false,
            dataSource = source,
            coroutineScope = this,
        )
        advanceUntilIdle()

        assertEquals(listOf(Triple("u-100", false, 1)), source.requests)
        assertEquals(listOf("1", "2"), viewModel.state.value.users.map { it.id })
        assertEquals("简介1", viewModel.state.value.userMeta["1"]?.description)
        assertTrue(viewModel.state.value.hasMore)
        assertTrue(viewModel.state.value.hasLoaded)
        assertFalse(viewModel.state.value.isLoading)
        assertNull(viewModel.state.value.errorKind)

        source.enqueue(
            page = FollowListPage(
                users = listOf(user("2"), user("3")),
                nextPage = null,
                hasMore = false,
                userMeta = mapOf("3" to FollowUserMeta(description = "简介3", followersCount = 5)),
            )
        )
        viewModel.loadMore()
        advanceUntilIdle()

        assertEquals(
            listOf(Triple("u-100", false, 1), Triple("u-100", false, 2)),
            source.requests,
        )
        assertEquals(listOf("1", "2", "3"), viewModel.state.value.users.map { it.id })
        assertEquals("简介3", viewModel.state.value.userMeta["3"]?.description)
        assertFalse(viewModel.state.value.hasMore)
        assertFalse(viewModel.state.value.isLoadingMore)
    }

    @Test
    fun loadMore_errorLocksAutoRetry_untilRetryLoadMoreOrRefresh() = runTest {
        val source = FakeFollowListDataSource()
        source.enqueue(
            page = FollowListPage(
                users = listOf(user("1")),
                nextPage = 2,
                hasMore = true,
            )
        )
        val viewModel = FollowListViewModel(
            uid = "u-100",
            isFollowers = true,
            dataSource = source,
            coroutineScope = this,
        )
        advanceUntilIdle()

        source.enqueue(error = IOException("socket closed"))
        viewModel.loadMore()
        advanceUntilIdle()

        assertEquals(2, source.requests.size)
        assertEquals(listOf("1"), viewModel.state.value.users.map { it.id })
        assertEquals(OnlineFailureKind.OFFLINE.userMessage, viewModel.state.value.loadMoreErrorMessage)
        assertFalse(viewModel.state.value.isLoadingMore)

        // Error-loop guard: repeated automatic loadMore calls are ignored.
        viewModel.loadMore()
        viewModel.loadMore()
        advanceUntilIdle()
        assertEquals(2, source.requests.size)

        // Explicit retry unlocks and fetches page 2.
        source.enqueue(
            page = FollowListPage(
                users = listOf(user("2")),
                nextPage = null,
                hasMore = false,
            )
        )
        viewModel.retryLoadMore()
        advanceUntilIdle()

        assertEquals(3, source.requests.size)
        assertEquals(listOf("1", "2"), viewModel.state.value.users.map { it.id })
        assertNull(viewModel.state.value.loadMoreErrorMessage)
        assertFalse(viewModel.state.value.hasMore)
    }

    @Test
    fun loadMore_allDuplicatesOrStuckCursorStopsPagination() = runTest {
        val source = FakeFollowListDataSource()
        source.enqueue(
            page = FollowListPage(
                users = listOf(user("1")),
                nextPage = 2,
                hasMore = true,
            )
        )
        val viewModel = FollowListViewModel(
            uid = "u-100",
            isFollowers = false,
            dataSource = source,
            coroutineScope = this,
        )
        advanceUntilIdle()

        source.enqueue(
            page = FollowListPage(
                users = listOf(user("1")),
                nextPage = 3,
                hasMore = true,
            )
        )
        viewModel.loadMore()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.hasMore)
        assertEquals(listOf("1"), viewModel.state.value.users.map { it.id })
    }

    @Test
    fun refresh_preservesOnlineFailureKindWithoutRawMessage() = runTest {
        val source = FakeFollowListDataSource()
        source.enqueue(
            error = WeiboApiException(
                httpStatus = 200,
                weiboOk = -100,
                message = OnlineFailureKind.NEED_LOGIN.userMessage,
                failureKind = OnlineFailureKind.NEED_LOGIN,
                responseShape = OnlineResponseShape.JSON_OBJECT,
            )
        )
        val viewModel = FollowListViewModel(
            uid = "u-100",
            isFollowers = true,
            dataSource = source,
            coroutineScope = this,
        )
        advanceUntilIdle()

        assertEquals(OnlineFailureKind.NEED_LOGIN, viewModel.state.value.errorKind)
        assertEquals(OnlineFailureKind.NEED_LOGIN.userMessage, viewModel.state.value.errorMessage)
        assertTrue(viewModel.state.value.hasLoaded)
        assertTrue(viewModel.state.value.users.isEmpty())
    }

    @Test
    fun refresh_blankUidAndNullSourceShowErrorWithoutCallingNetwork() = runTest {
        val source = FakeFollowListDataSource()
        val blankUidVm = FollowListViewModel(
            uid = "   ",
            isFollowers = false,
            dataSource = source,
            coroutineScope = this,
        )
        advanceUntilIdle()
        assertTrue(source.requests.isEmpty())
        assertEquals(FOLLOW_LIST_MISSING_UID_MESSAGE, blankUidVm.state.value.errorMessage)
        assertTrue(blankUidVm.state.value.hasLoaded)

        val nullSourceVm = FollowListViewModel(
            uid = "u-100",
            isFollowers = true,
            dataSource = null,
            coroutineScope = this,
        )
        advanceUntilIdle()
        assertEquals(FOLLOW_LIST_UNAVAILABLE_MESSAGE, nullSourceVm.state.value.errorMessage)
        assertTrue(nullSourceVm.state.value.hasLoaded)
    }

    @Test
    fun refresh_supersedesInFlightLoadMore() = runTest {
        val source = FakeFollowListDataSource()
        source.enqueue(
            page = FollowListPage(
                users = listOf(user("1")),
                nextPage = 2,
                hasMore = true,
            )
        )
        val viewModel = FollowListViewModel(
            uid = "u-100",
            isFollowers = false,
            dataSource = source,
            coroutineScope = this,
        )
        advanceUntilIdle()

        val staleGate = CompletableDeferred<Unit>()
        source.enqueue(
            page = FollowListPage(
                users = listOf(user("stale-2")),
                nextPage = 3,
                hasMore = true,
            ),
            gate = staleGate,
        )
        viewModel.loadMore()
        runCurrent()
        assertTrue(viewModel.state.value.isLoadingMore)

        source.enqueue(
            page = FollowListPage(
                users = listOf(user("fresh-1")),
                nextPage = null,
                hasMore = false,
            )
        )
        viewModel.refresh()
        runCurrent()
        assertEquals(listOf("fresh-1"), viewModel.state.value.users.map { it.id })

        staleGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("fresh-1"), viewModel.state.value.users.map { it.id })
        assertFalse(viewModel.state.value.hasMore)
    }

    @Test
    fun refresh_propagatesCancellationException() = runTest {
        val source = FakeFollowListDataSource()
        source.enqueue(error = CancellationException("cancelled"))
        val viewModel = FollowListViewModel(
            uid = "u-100",
            isFollowers = false,
            dataSource = source,
            coroutineScope = backgroundScope,
        )
        runCurrent()
        // CancellationException was not swallowed into an error state.
        assertNull(viewModel.state.value.errorKind)
        assertNull(viewModel.state.value.errorMessage)
    }

    private fun user(id: String) = RippoUser(id = id, screenName = "合成用户$id")

    private data class QueuedResponse(
        val page: FollowListPage? = null,
        val error: Throwable? = null,
        val gate: CompletableDeferred<Unit>? = null,
    )

    private class FakeFollowListDataSource : FollowListDataSource {
        private val queue = ArrayDeque<QueuedResponse>()
        val requests = mutableListOf<Triple<String, Boolean, Int>>()

        fun enqueue(
            page: FollowListPage? = null,
            error: Throwable? = null,
            gate: CompletableDeferred<Unit>? = null,
        ) {
            queue.addLast(QueuedResponse(page = page, error = error, gate = gate))
        }

        override suspend fun fetchFollowList(
            uid: String,
            isFollowers: Boolean,
            page: Int,
        ): FollowListPage {
            requests.add(Triple(uid, isFollowers, page))
            val next = queue.removeFirst()
            next.gate?.await()
            next.error?.let { throw it }
            return next.page ?: FollowListPage(emptyList(), null, false)
        }
    }
}
