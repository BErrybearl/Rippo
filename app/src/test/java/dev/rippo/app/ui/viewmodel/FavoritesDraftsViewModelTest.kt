package dev.rippo.app.ui.viewmodel

import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.repo.RippoDraft
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** C2-F 收藏/草稿箱 ViewModel 单测：加载、刷新、取消收藏、删除、清空、错误与空态。 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesDraftsViewModelTest {

    @Test
    fun favorites_loadsFirstPage_andUnfavoriteRemovesAfterSuccess() = runTest {
        val source = FakeFavoritesDataSource().apply {
            posts = listOf(post("p1"), post("p2"), post("p3"))
        }
        val gate = CompletableDeferred<Unit>()
        source.unfavoriteGate = gate
        val viewModel = FavoritesViewModel(source, coroutineScope = this)
        runCurrent()

        assertEquals(listOf(1), source.requestedPages)
        assertEquals(listOf("p1", "p2", "p3"), viewModel.state.value.posts.map { it.id })
        assertTrue(viewModel.state.value.hasLoaded)
        assertFalse(viewModel.state.value.isLoading)
        assertNull(viewModel.state.value.errorMessage)

        viewModel.removeFavorite("p2")
        viewModel.removeFavorite("p2")
        assertTrue(viewModel.state.value.removingPostIds.contains("p2"))
        runCurrent()
        assertEquals(listOf("p2"), source.unfavoritedIds)
        assertEquals(3, viewModel.state.value.posts.size)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("p1", "p3"), viewModel.state.value.posts.map { it.id })
        assertTrue(viewModel.state.value.removingPostIds.isEmpty())
        assertNull(viewModel.state.value.actionError)
    }

    @Test
    fun favorites_refreshShowsLoading_andIgnoresDuplicateRequest() = runTest {
        val source = FakeFavoritesDataSource().apply {
            posts = listOf(post("p1"))
        }
        val gate = CompletableDeferred<Unit>()
        source.loadGate = gate
        val viewModel = FavoritesViewModel(source, coroutineScope = this)

        assertTrue(viewModel.state.value.isLoading)
        viewModel.refresh()
        runCurrent()
        assertEquals(listOf(1), source.requestedPages)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.isLoading)
        assertTrue(viewModel.state.value.hasLoaded)
        assertEquals(listOf("p1"), viewModel.state.value.posts.map { it.id })
    }

    @Test
    fun favorites_loadFailureShowsFixedMessage_andRetryRecovers() = runTest {
        val source = FakeFavoritesDataSource().apply {
            loadError = IOException("network down")
        }
        val viewModel = FavoritesViewModel(source, coroutineScope = this)
        advanceUntilIdle()

        assertFalse(viewModel.state.value.isLoading)
        assertTrue(viewModel.state.value.hasLoaded)
        assertTrue(viewModel.state.value.posts.isEmpty())
        assertEquals(OnlineFailureKind.OFFLINE.userMessage, viewModel.state.value.errorMessage)
        assertFalse(viewModel.state.value.errorMessage!!.contains("network down"))

        source.loadError = null
        source.posts = listOf(post("p1"), post("p2"))
        viewModel.refresh()
        advanceUntilIdle()
        assertNull(viewModel.state.value.errorMessage)
        assertEquals(listOf("p1", "p2"), viewModel.state.value.posts.map { it.id })
        assertEquals(listOf(1, 1), source.requestedPages)
    }

    @Test
    fun favorites_unfavoriteFailureKeepsPostAndShowsReadableError() = runTest {
        val source = FakeFavoritesDataSource().apply {
            posts = listOf(post("p1"), post("p2"))
        }
        val viewModel = FavoritesViewModel(source, coroutineScope = this)
        advanceUntilIdle()

        source.unfavoriteError = IOException("socket closed")
        viewModel.removeFavorite("p1")
        advanceUntilIdle()

        assertEquals(listOf("p1", "p2"), viewModel.state.value.posts.map { it.id })
        assertTrue(viewModel.state.value.removingPostIds.isEmpty())
        assertEquals(OnlineFailureKind.OFFLINE.userMessage, viewModel.state.value.actionError)
        assertFalse(viewModel.state.value.actionError!!.contains("socket closed"))

        viewModel.dismissActionError()
        assertNull(viewModel.state.value.actionError)
    }

    @Test
    fun favorites_nullDataSource_showsUnavailableError() = runTest {
        val viewModel = FavoritesViewModel(null, coroutineScope = this)
        advanceUntilIdle()

        assertFalse(viewModel.state.value.isLoading)
        assertTrue(viewModel.state.value.hasLoaded)
        assertEquals("收藏功能暂不可用，请稍后重试。", viewModel.state.value.errorMessage)
    }

    @Test
    fun drafts_observesAccount_andDeleteClearUpdateFromFlow() = runTest {
        val source = FakeDraftsDataSource().apply {
            draftsFlow.value = listOf(draft(1), draft(2, mode = DraftMode.REPOST))
        }
        val gate = CompletableDeferred<Unit>()
        source.deleteGate = gate
        val viewModel = DraftsViewModel("u1", source, coroutineScope = backgroundScope)
        runCurrent()

        assertEquals(listOf("u1"), source.observedUids)
        assertEquals(listOf(1L, 2L), viewModel.state.value.drafts.map { it.id })
        assertFalse(viewModel.state.value.isLoading)

        viewModel.deleteDraft(2)
        viewModel.deleteDraft(2)
        assertTrue(viewModel.state.value.deletingIds.contains(2L))
        runCurrent()
        assertEquals(listOf(2L), source.deletedIds)

        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(1L), viewModel.state.value.drafts.map { it.id })
        assertTrue(viewModel.state.value.deletingIds.isEmpty())
        assertNull(viewModel.state.value.actionError)

        viewModel.clearDrafts()
        runCurrent()
        assertEquals(listOf("u1"), source.clearedUids)
        assertTrue(viewModel.state.value.drafts.isEmpty())
        assertFalse(viewModel.state.value.isClearing)
        assertNull(viewModel.state.value.actionError)
    }

    @Test
    fun drafts_deleteAndClearFailuresKeepDataAndShowActionError() = runTest {
        val source = FakeDraftsDataSource().apply {
            draftsFlow.value = listOf(draft(1), draft(2))
            deleteError = IOException("delete failed")
            clearError = IOException("clear failed")
        }
        val viewModel = DraftsViewModel("u1", source, coroutineScope = backgroundScope)
        runCurrent()

        viewModel.deleteDraft(1)
        runCurrent()
        assertEquals(listOf(1L, 2L), viewModel.state.value.drafts.map { it.id })
        assertTrue(viewModel.state.value.deletingIds.isEmpty())
        assertEquals(OnlineFailureKind.OFFLINE.userMessage, viewModel.state.value.actionError)
        assertFalse(viewModel.state.value.actionError!!.contains("delete failed"))

        viewModel.dismissActionError()
        assertNull(viewModel.state.value.actionError)

        viewModel.clearDrafts()
        runCurrent()
        assertEquals(listOf(1L, 2L), viewModel.state.value.drafts.map { it.id })
        assertFalse(viewModel.state.value.isClearing)
        assertEquals(OnlineFailureKind.OFFLINE.userMessage, viewModel.state.value.actionError)
    }

    @Test
    fun drafts_observeFailure_showsErrorAndRetryRecovers() = runTest {
        val source = FakeDraftsDataSource().apply {
            observeError = IOException("room read failed")
        }
        val viewModel = DraftsViewModel("u1", source, coroutineScope = backgroundScope)
        runCurrent()

        assertFalse(viewModel.state.value.isLoading)
        assertNotNull(viewModel.state.value.errorMessage)
        assertTrue(viewModel.state.value.drafts.isEmpty())

        source.observeError = null
        source.draftsFlow.value = listOf(draft(1))
        viewModel.retry()
        runCurrent()
        assertNull(viewModel.state.value.errorMessage)
        assertEquals(listOf(1L), viewModel.state.value.drafts.map { it.id })
        assertEquals(listOf("u1", "u1"), source.observedUids)
    }

    @Test
    fun drafts_nullStore_showsUnavailableError() = runTest {
        val viewModel = DraftsViewModel("u1", null, coroutineScope = this)
        advanceUntilIdle()

        assertFalse(viewModel.state.value.isLoading)
        assertEquals("草稿箱暂不可用，请稍后重试。", viewModel.state.value.errorMessage)
    }
}

private fun post(id: String): RippoPost = RippoPost(
    id = id,
    author = RippoUser(id = "u-$id", screenName = "作者$id"),
    text = "正文$id",
    createdAt = "刚刚",
)

private fun draft(
    id: Long,
    accountUid: String = "u1",
    mode: DraftMode = DraftMode.POST,
    text: String = "草稿$id",
    updatedAtMillis: Long = 1_000L + id,
): RippoDraft = RippoDraft(
    id = id,
    accountUid = accountUid,
    mode = mode,
    text = text,
    updatedAtMillis = updatedAtMillis,
)

private class FakeFavoritesDataSource : FavoritesDataSource {
    var posts: List<RippoPost> = emptyList()
    var loadError: Throwable? = null
    var unfavoriteError: Throwable? = null
    var loadGate: CompletableDeferred<Unit>? = null
    var unfavoriteGate: CompletableDeferred<Unit>? = null
    val requestedPages = mutableListOf<Int>()
    val unfavoritedIds = mutableListOf<String>()

    override suspend fun loadFavorites(page: Int): List<RippoPost> {
        requestedPages += page
        loadGate?.await()
        loadError?.let { throw it }
        return posts
    }

    override suspend fun unfavorite(postId: String) {
        unfavoritedIds += postId
        unfavoriteGate?.await()
        unfavoriteError?.let { throw it }
    }
}

private class FakeDraftsDataSource : DraftsDataSource {
    val draftsFlow = MutableStateFlow<List<RippoDraft>>(emptyList())
    var observeError: Throwable? = null
    var deleteError: Throwable? = null
    var clearError: Throwable? = null
    var deleteGate: CompletableDeferred<Unit>? = null
    var clearGate: CompletableDeferred<Unit>? = null
    val observedUids = mutableListOf<String>()
    val deletedIds = mutableListOf<Long>()
    val clearedUids = mutableListOf<String>()

    override fun observe(accountUid: String): Flow<List<RippoDraft>> {
        observedUids += accountUid
        observeError?.let { throw it }
        return draftsFlow
    }

    override suspend fun delete(id: Long): Boolean {
        deletedIds += id
        deleteGate?.await()
        deleteError?.let { throw it }
        draftsFlow.value = draftsFlow.value.filterNot { it.id == id }
        return true
    }

    override suspend fun clear(accountUid: String): Int {
        clearedUids += accountUid
        clearGate?.await()
        clearError?.let { throw it }
        val count = draftsFlow.value.size
        draftsFlow.value = emptyList()
        return count
    }
}
