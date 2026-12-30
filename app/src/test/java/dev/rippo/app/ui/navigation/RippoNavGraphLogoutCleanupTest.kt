package dev.rippo.app.ui.navigation

import dev.rippo.app.ui.auth.AsyncCleanupGate
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import dev.rippo.app.ui.viewmodel.DiscoverDataSource
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.MessageDataSource
import dev.rippo.app.ui.viewmodel.MessageSnapshot
import dev.rippo.app.ui.viewmodel.MessageViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 退出登录收口（Part A NB-A / C1-5）：
 * 门禁失败不碰会话/账号；成功时按 清会话 → 清活跃账号 → 刷新离页 顺序执行；
 * 活跃账号标记清理失败不阻断已成功的退出，CancellationException 原样上抛。
 */
class RippoNavGraphLogoutCleanupTest {

    @Test
    fun logoutSuccess_clearsSessionThenActiveAccountThenFinishes() = runTest {
        val events = mutableListOf<String>()
        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete ->
                events += "remove-cookies"
                onComplete(false)
            },
            clearWebStorageData = { events += "web-storage" },
        )

        val cleared = completeLogout(
            cleanupGate = gate,
            clearSession = { events += "clear-session" },
            clearActiveAccount = { events += "clear-active" },
            onCleared = { events += "cleared" },
        )

        assertTrue(cleared)
        assertEquals(
            listOf("remove-cookies", "web-storage", "clear-session", "clear-active", "cleared"),
            events,
        )
    }

    @Test
    fun logoutGateTimeout_doesNotTouchSessionOrAccount() = runTest {
        val events = mutableListOf<String>()
        val gate = AsyncCleanupGate(
            removeAllCookies = { _ -> /* 模拟回调超时 */ },
            clearWebStorageData = { events += "web-storage" },
            timeoutMs = 50L,
        )

        val cleared = completeLogout(
            cleanupGate = gate,
            clearSession = { events += "clear-session" },
            clearActiveAccount = { events += "clear-active" },
            onCleared = { events += "cleared" },
        )

        assertFalse(cleared)
        assertTrue(events.isEmpty())
    }

    @Test
    fun logoutGateStorageFailure_doesNotTouchSessionOrAccount() = runTest {
        val events = mutableListOf<String>()
        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete -> onComplete(true) },
            clearWebStorageData = { throw IllegalStateException("storage boom") },
        )

        val cleared = completeLogout(
            cleanupGate = gate,
            clearSession = { events += "clear-session" },
            clearActiveAccount = { events += "clear-active" },
            onCleared = { events += "cleared" },
        )

        assertFalse(cleared)
        assertTrue(events.isEmpty())
    }

    @Test
    fun logoutActiveAccountCleanupFailure_doesNotAbortLogout() = runTest {
        val events = mutableListOf<String>()
        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete -> onComplete(true) },
            clearWebStorageData = { events += "web-storage" },
        )

        val cleared = completeLogout(
            cleanupGate = gate,
            clearSession = { events += "clear-session" },
            clearActiveAccount = { throw IllegalStateException("db boom") },
            onCleared = { events += "cleared" },
        )

        assertTrue(cleared)
        assertEquals(listOf("web-storage", "clear-session", "cleared"), events)
    }

    @Test
    fun logoutCancellation_propagatesWithoutFinishing() = runTest {
        var finished = false
        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete -> onComplete(true) },
            clearWebStorageData = {},
        )
        var propagated = false
        try {
            completeLogout(
                cleanupGate = gate,
                clearSession = {},
                clearActiveAccount = { throw CancellationException("cancelled") },
                onCleared = { finished = true },
            )
        } catch (_: CancellationException) {
            propagated = true
        }

        assertTrue(propagated)
        assertFalse(finished)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun logoutSuccess_refreshesFeedProfileDiscoverAndMessageTogether() = runTest {
        var discoverLoads = 0
        var messageLoads = 0
        val discoverViewModel = DiscoverViewModel(
            dataSource = object : DiscoverDataSource {
                override suspend fun loadHotSearches(): List<HotSearchItem> {
                    discoverLoads++
                    return emptyList()
                }

                override suspend fun loadSuperTopics(): List<SuperTopicItem> = emptyList()

                override suspend fun checkInSuperTopic(topicId: String) = Unit
            },
            coroutineScope = this,
        )
        val messageViewModel = MessageViewModel(
            dataSource = MessageDataSource {
                messageLoads++
                MessageSnapshot()
            },
            coroutineScope = this,
        )
        advanceUntilIdle()
        assertEquals(1, discoverLoads)
        assertEquals(1, messageLoads)

        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete -> onComplete(true) },
            clearWebStorageData = {},
        )
        val events = mutableListOf<String>()
        val refreshAll = {
            refreshAfterSessionCleared(
                onFeedRefresh = { events += "refresh-feed" },
                onProfileRefresh = { events += "refresh-profile" },
                onDiscoverRefresh = {
                    events += "refresh-discover"
                    discoverViewModel.refresh()
                },
                onMessageRefresh = {
                    events += "refresh-message"
                    messageViewModel.refresh()
                },
            )
        }

        val cleared = completeLogout(
            cleanupGate = gate,
            clearSession = { events += "clear-session" },
            clearActiveAccount = { events += "clear-active" },
            onCleared = refreshAll,
        )
        advanceUntilIdle()

        assertTrue(cleared)
        assertEquals(
            listOf(
                "clear-session",
                "clear-active",
                "refresh-feed",
                "refresh-profile",
                "refresh-discover",
                "refresh-message",
            ),
            events,
        )
        assertEquals(2, discoverLoads)
        assertEquals(2, messageLoads)

        // 无容器（container==null）分支直接走同一个刷新 helper，也覆盖四个分区。
        events.clear()
        refreshAll()
        assertEquals(
            listOf("refresh-feed", "refresh-profile", "refresh-discover", "refresh-message"),
            events,
        )
    }
}
