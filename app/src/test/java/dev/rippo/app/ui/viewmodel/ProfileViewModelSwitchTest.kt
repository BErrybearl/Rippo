package dev.rippo.app.ui.viewmodel

import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.AccountSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelSwitchTest {

    @Test
    fun onAccountSwitchedRunsOnlyAfterSuccessfulSwitch() = runTest {
        val called = mutableListOf<String>()
        val fake = FakeProfileSource(failUids = emptySet())
        val vm = ProfileViewModel(
            dataSource = fake,
            localStore = NoopLocalStore,
            coroutineScope = this,
            onAccountSwitched = { called += it },
        )
        advanceUntilIdle()
        assertEquals("u1", vm.uiState.value.currentUser.id)
        assertTrue("初始 refresh 不应触发账号切换回调", called.isEmpty())

        vm.switchAccount("u2")
        advanceUntilIdle()

        assertEquals(listOf("u2"), called)
        assertEquals("u2", vm.uiState.value.currentUser.id)
        assertEquals("u2", vm.uiState.value.accounts.first { it.isActive }.uid)
        assertNull(vm.switchingAccountUid.value)
    }

    @Test
    fun failedSwitchRollsBackOptimisticAccountsAndSkipsCallback() = runTest {
        val called = mutableListOf<String>()
        val fake = FakeProfileSource(failUids = setOf("u2"))
        val vm = ProfileViewModel(
            dataSource = fake,
            localStore = NoopLocalStore,
            coroutineScope = this,
            onAccountSwitched = { called += it },
        )
        advanceUntilIdle()

        vm.switchAccount("u2")
        advanceUntilIdle()

        assertTrue(called.isEmpty())
        assertEquals("u1", vm.uiState.value.currentUser.id)
        assertEquals("u1", vm.uiState.value.accounts.first { it.isActive }.uid)
        assertTrue(vm.errorMessage.value.orEmpty().contains("切换账号失败"))
        assertNull(vm.switchingAccountUid.value)
    }

    @Test
    fun callbackExceptionDoesNotRollbackCompletedSwitch() = runTest {
        val runtimeVm = ProfileViewModel(
            dataSource = FakeProfileSource(failUids = emptySet()),
            localStore = NoopLocalStore,
            coroutineScope = this,
            onAccountSwitched = { throw IllegalStateException("heartbeat callback failed") },
        )
        advanceUntilIdle()
        runtimeVm.switchAccount("u2")
        advanceUntilIdle()
        assertEquals("u2", runtimeVm.uiState.value.currentUser.id)
        assertEquals("u2", runtimeVm.uiState.value.accounts.first { it.isActive }.uid)

        val cancelVm = ProfileViewModel(
            dataSource = FakeProfileSource(failUids = emptySet()),
            localStore = NoopLocalStore,
            coroutineScope = this,
            onAccountSwitched = { throw CancellationException("callback cancelled") },
        )
        advanceUntilIdle()
        cancelVm.switchAccount("u2")
        advanceUntilIdle()
        assertEquals("u2", cancelVm.uiState.value.currentUser.id)
        assertEquals("u2", cancelVm.uiState.value.accounts.first { it.isActive }.uid)
    }

    private class FakeProfileSource(
        private val failUids: Set<String>,
    ) : ProfileDataSource {
        override suspend fun loadAccount(accountUid: String?): ProfileSnapshot {
            val targetUid = accountUid ?: "u1"
            if (targetUid in failUids) {
                throw IllegalStateException("切换账号失败：该账号本地登录凭据缺失")
            }
            val name = if (targetUid == "u1") "Account One" else "Account Two"
            return ProfileSnapshot(
                activeAccount = ProfileAccountDetails(user = RippoUser(id = targetUid, screenName = name)),
                accounts = listOf(
                    AccountSummary(uid = "u1", screenName = "Account One", isActive = targetUid == "u1"),
                    AccountSummary(uid = "u2", screenName = "Account Two", isActive = targetUid == "u2"),
                ),
            )
        }
    }

    private object NoopLocalStore : ProfileLocalStore {
        override suspend fun loadItems(accountUid: String): ProfileLocalItems = ProfileLocalItems()
        override suspend fun saveReadLater(accountUid: String, items: List<dev.rippo.app.ui.profile.ReadLaterItem>) = Unit
        override suspend fun saveBrowseHistory(accountUid: String, items: List<dev.rippo.app.ui.profile.BrowseHistoryItem>) = Unit
    }
}
