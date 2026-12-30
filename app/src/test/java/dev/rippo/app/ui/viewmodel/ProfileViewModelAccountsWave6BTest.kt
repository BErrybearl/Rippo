package dev.rippo.app.ui.viewmodel

import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.BrowseHistoryItem
import dev.rippo.app.ui.profile.ReadLaterItem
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

/**
 * Wave 6B：ProfileViewModel 的多账号过滤、移除编排（当前号自动切换 / 最后账号回退）与
 * 会话有效性检查状态机。全部用纯 JVM 假数据源，不读写真实状态库、不联网。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelAccountsWave6BTest {

    @Test
    fun placeholderUidAndNameHelpersNormalizeCaseAndWhitespace() {
        assertTrue(isPlaceholderAccountUid(""))
        assertTrue(isPlaceholderAccountUid("   "))
        assertTrue(isPlaceholderAccountUid("guest"))
        assertTrue(isPlaceholderAccountUid(" GUEST "))
        assertTrue(isPlaceholderAccountUid("Local"))
        assertTrue(isPlaceholderAccountUid("local_user"))
        assertFalse(isPlaceholderAccountUid("u1"))

        assertTrue(isPlaceholderAccountName("未登录用户"))
        assertTrue(isPlaceholderAccountName("未登录（点击右侧添加或导入 Cookie）"))
        assertTrue(isPlaceholderAccountName(" 本地账户 "))
        assertTrue(isPlaceholderAccountName("本地帐号"))
        assertTrue(isPlaceholderAccountName("Guest User"))
        assertFalse(isPlaceholderAccountName("小明"))

        assertFalse(isRealAccount(AccountSummary("guest", "未登录用户", isActive = false)))
        assertTrue(isRealAccount(AccountSummary("u1", "小明", isActive = true)))
        assertEquals(
            listOf("u1"),
            filterRealAccounts(
                listOf(
                    AccountSummary("u1", "小明", isActive = true),
                    AccountSummary("u1", "小明", isActive = true),
                    AccountSummary("guest", "未登录用户", isActive = false),
                )
            ).map { it.uid },
        )
    }

    @Test
    fun snapshotAccountsFilterPlaceholdersAndZeroRealAccountsLeavesAccountsEmpty() = runTest {
        val mixed = FakeAccountDataSource(
            initialAccounts = listOf(
                AccountSummary("u1", "小明", isActive = true),
                AccountSummary("guest", "未登录用户", isActive = false),
                AccountSummary("LOCAL", "本地账户", isActive = false),
                AccountSummary("   ", "空白", isActive = false),
                AccountSummary("u2", "未登录用户", isActive = false),
                AccountSummary("u3", "本地用户", isActive = false),
            ),
            initialActiveUid = "u1",
        )
        val vm = ProfileViewModel(mixed, NoopWave6BLocalStore, coroutineScope = this)
        advanceUntilIdle()
        assertEquals(listOf("u1"), vm.uiState.value.accounts.map { it.uid })
        assertTrue(vm.uiState.value.accounts.single().isActive)

        val onlyPlaceholders = FakeAccountDataSource(
            initialAccounts = listOf(
                AccountSummary("guest", "未登录用户", isActive = true),
                AccountSummary("local", "本地账户", isActive = false),
            ),
            initialActiveUid = "guest",
        )
        val emptyVm = ProfileViewModel(onlyPlaceholders, NoopWave6BLocalStore, coroutineScope = this)
        advanceUntilIdle()
        assertTrue(emptyVm.uiState.value.accounts.isEmpty())
    }

    @Test
    fun switchAccountRejectsPlaceholderUid() = runTest {
        val source = FakeAccountDataSource(listOf(AccountSummary("u1", "小明", isActive = true)))
        val switched = mutableListOf<String>()
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            onAccountSwitched = { switched += it },
        )
        advanceUntilIdle()

        vm.switchAccount("guest")
        vm.switchAccount("  LOCAL ")
        advanceUntilIdle()

        assertEquals("u1", vm.uiState.value.currentUser.id)
        assertTrue(switched.isEmpty())
        assertNull(vm.switchingAccountUid.value)
    }

    @Test
    fun removeNonCurrentAccountRemovesOnlyTargetAndKeepsActive() = runTest {
        val source = FakeAccountDataSource(
            listOf(
                AccountSummary("u1", "甲", isActive = true),
                AccountSummary("u2", "乙", isActive = false),
                AccountSummary("u3", "丙", isActive = false),
            )
        )
        val switched = mutableListOf<String>()
        val removed = mutableListOf<String>()
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            onAccountSwitched = { switched += it },
            onAccountRemoved = { removed += it },
        )
        advanceUntilIdle()

        vm.removeAccount("u2")
        advanceUntilIdle()

        assertEquals(listOf("u1", "u3"), vm.uiState.value.accounts.map { it.uid })
        assertEquals("u1", vm.uiState.value.currentUser.id)
        assertTrue(vm.uiState.value.accounts.first { it.uid == "u1" }.isActive)
        assertEquals(listOf("u2"), source.removedUids)
        assertEquals(listOf("u2"), removed)
        assertTrue("删非当前账号不应触发切换回调", switched.isEmpty())
        assertNull(vm.removingAccountUid.value)
        assertNull(vm.errorMessage.value)
    }

    @Test
    fun removeCurrentAccountAutoSwitchesToFirstRemainingAccount() = runTest {
        val source = FakeAccountDataSource(
            listOf(
                AccountSummary("u1", "甲", isActive = true),
                AccountSummary("u2", "乙", isActive = false),
                AccountSummary("u3", "丙", isActive = false),
            )
        )
        val events = mutableListOf<String>()
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            onAccountSwitched = { events += "switched:$it" },
            onAccountRemoved = { events += "removed:$it" },
        )
        advanceUntilIdle()

        vm.removeAccount("u1")
        advanceUntilIdle()

        assertEquals(listOf("u2", "u3"), vm.uiState.value.accounts.map { it.uid })
        assertEquals("u2", vm.uiState.value.currentUser.id)
        assertEquals("u2", vm.uiState.value.accounts.first { it.isActive }.uid)
        assertEquals(listOf("switched:u2", "removed:u1"), events)
        assertNull(vm.errorMessage.value)
    }

    @Test
    fun successfulRemovalResetsSessionValidityEvenWhenAutoSwitching() = runTest {
        val source = FakeAccountDataSource(
            listOf(
                AccountSummary("u1", "甲", isActive = true),
                AccountSummary("u2", "乙", isActive = false),
            )
        )
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            sessionValidityChecker = { SessionValidityOutcome.ONLINE },
        )
        advanceUntilIdle()
        vm.checkSessionValidity()
        advanceUntilIdle()
        assertEquals(SessionValidityStatus.ONLINE, vm.sessionValidity.value)

        vm.removeAccount("u1")
        advanceUntilIdle()

        assertEquals("u2", vm.uiState.value.currentUser.id)
        assertEquals(SessionValidityStatus.UNCHECKED, vm.sessionValidity.value)
    }

    @Test
    fun successfulNonCurrentRemovalAlsoResetsSessionValidity() = runTest {
        val source = FakeAccountDataSource(
            listOf(
                AccountSummary("u1", "甲", isActive = true),
                AccountSummary("u2", "乙", isActive = false),
            )
        )
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            sessionValidityChecker = { SessionValidityOutcome.EXPIRED },
        )
        advanceUntilIdle()
        vm.checkSessionValidity()
        advanceUntilIdle()
        assertEquals(SessionValidityStatus.EXPIRED, vm.sessionValidity.value)

        vm.removeAccount("u2")
        advanceUntilIdle()

        assertEquals("u1", vm.uiState.value.currentUser.id)
        assertEquals(SessionValidityStatus.UNCHECKED, vm.sessionValidity.value)
    }

    @Test
    fun removeCurrentAutoSwitchFailureDoesNotRestoreDeletedAccountAndKeepsError() = runTest {
        val source = FakeAccountDataSource(
            listOf(
                AccountSummary("u1", "甲", isActive = true),
                AccountSummary("u2", "乙", isActive = false),
            )
        )
        source.failLoadUid = "u2"
        val switched = mutableListOf<String>()
        val removed = mutableListOf<String>()
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            onAccountSwitched = { switched += it },
            onAccountRemoved = { removed += it },
        )
        advanceUntilIdle()

        vm.removeAccount("u1")
        advanceUntilIdle()

        // 删除已成功：已删账号不得回滚重新显示（用无参快照重新校准到剩余账号 / 未登录态）。
        assertEquals(listOf("u2"), vm.uiState.value.accounts.map { it.uid })
        assertEquals("guest", vm.uiState.value.currentUser.id)
        assertTrue(vm.errorMessage.value.orEmpty().contains("自动切换失败"))
        assertEquals(listOf("u1"), removed)
        assertTrue("自动切换失败不应回调切换成功", switched.isEmpty())
        assertNull(vm.removingAccountUid.value)
    }

    @Test
    fun removeLastAccountFallsBackToCleanLoggedOutState() = runTest {
        val source = FakeAccountDataSource(listOf(AccountSummary("u1", "甲", isActive = true)))
        val switched = mutableListOf<String>()
        val removed = mutableListOf<String>()
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            onAccountSwitched = { switched += it },
            onAccountRemoved = { removed += it },
        )
        advanceUntilIdle()

        vm.removeAccount("u1")
        advanceUntilIdle()

        assertTrue(vm.uiState.value.accounts.isEmpty())
        assertEquals("guest", vm.uiState.value.currentUser.id)
        assertTrue(vm.uiState.value.currentUser.screenName.contains("未登录"))
        assertEquals(listOf("u1"), removed)
        assertTrue("最后账号回退不应走切换回调", switched.isEmpty())
        assertEquals(SessionValidityStatus.UNCHECKED, vm.sessionValidity.value)
    }

    @Test
    fun removeFailureKeepsAccountsAndReportsErrorWithoutFakeSuccess() = runTest {
        val source = FakeAccountDataSource(
            listOf(
                AccountSummary("u1", "甲", isActive = true),
                AccountSummary("u2", "乙", isActive = false),
            )
        )
        source.removeFailure = IllegalStateException("移除账号失败：本地存储被占用")
        val removed = mutableListOf<String>()
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            onAccountRemoved = { removed += it },
        )
        advanceUntilIdle()

        vm.removeAccount("u2")
        advanceUntilIdle()

        assertEquals(listOf("u1", "u2"), vm.uiState.value.accounts.map { it.uid })
        assertEquals("u1", vm.uiState.value.currentUser.id)
        assertTrue(vm.errorMessage.value.orEmpty().contains("移除账号失败"))
        assertTrue("失败不应回调移除成功", removed.isEmpty())
        assertNull(vm.removingAccountUid.value)

        // false = 没找到可删记录，同样按失败提示并保持界面原样。
        source.removeFailure = null
        source.removeResult = false
        vm.removeAccount("u2")
        advanceUntilIdle()
        assertEquals(listOf("u1", "u2"), vm.uiState.value.accounts.map { it.uid })
        assertTrue(vm.errorMessage.value.orEmpty().contains("移除账号失败"))
    }

    @Test
    fun removeWithUnsupportedDataSourceReportsErrorAndKeepsState() = runTest {
        val vm = ProfileViewModel(
            dataSource = object : ProfileDataSource {
                override suspend fun loadAccount(accountUid: String?): ProfileSnapshot = ProfileSnapshot(
                    activeAccount = ProfileAccountDetails(user = RippoUser(id = "u1", screenName = "甲")),
                    accounts = listOf(AccountSummary("u1", "甲", isActive = true)),
                )
            },
            localStore = NoopWave6BLocalStore,
            coroutineScope = this,
        )
        advanceUntilIdle()

        vm.removeAccount("u1")
        advanceUntilIdle()

        assertEquals(listOf("u1"), vm.uiState.value.accounts.map { it.uid })
        assertTrue(vm.errorMessage.value.orEmpty().contains("不支持移除账号"))
        assertNull(vm.removingAccountUid.value)
    }

    @Test
    fun sessionValidityMovesFromCheckingToOnline() = runTest {
        val gate = CompletableDeferred<Unit>()
        val source = FakeAccountDataSource(listOf(AccountSummary("u1", "甲", isActive = true)))
        val vm = ProfileViewModel(
            source,
            NoopWave6BLocalStore,
            coroutineScope = this,
            sessionValidityChecker = {
                gate.await()
                SessionValidityOutcome.ONLINE
            },
        )
        advanceUntilIdle()
        assertEquals(SessionValidityStatus.UNCHECKED, vm.sessionValidity.value)

        vm.checkSessionValidity()
        runCurrent()
        assertEquals(SessionValidityStatus.CHECKING, vm.sessionValidity.value)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(SessionValidityStatus.ONLINE, vm.sessionValidity.value)
    }

    @Test
    fun sessionValidityMapsEveryOutcomeHonestly() = runTest {
        for ((outcome, expected) in listOf(
            SessionValidityOutcome.ONLINE to SessionValidityStatus.ONLINE,
            SessionValidityOutcome.EXPIRED to SessionValidityStatus.EXPIRED,
            SessionValidityOutcome.LOGGED_OUT to SessionValidityStatus.LOGGED_OUT,
            SessionValidityOutcome.FAILED to SessionValidityStatus.FAILED,
        )) {
            val vm = ProfileViewModel(
                FakeAccountDataSource(listOf(AccountSummary("u1", "甲", isActive = true))),
                NoopWave6BLocalStore,
                coroutineScope = this,
                sessionValidityChecker = { outcome },
            )
            advanceUntilIdle()
            vm.checkSessionValidity()
            advanceUntilIdle()
            assertEquals(expected, vm.sessionValidity.value)
        }
    }

    @Test
    fun sessionValidityCheckerExceptionBecomesFailed() = runTest {
        val vm = ProfileViewModel(
            FakeAccountDataSource(listOf(AccountSummary("u1", "甲", isActive = true))),
            NoopWave6BLocalStore,
            coroutineScope = this,
            sessionValidityChecker = { throw IllegalStateException("网络不可用") },
        )
        advanceUntilIdle()
        vm.checkSessionValidity()
        advanceUntilIdle()
        assertEquals(SessionValidityStatus.FAILED, vm.sessionValidity.value)
    }

    @Test
    fun sessionValidityWithZeroAccountsIsLoggedOutWithoutCallingChecker() = runTest {
        var calls = 0
        val vm = ProfileViewModel(
            FakeAccountDataSource(
                listOf(AccountSummary("guest", "未登录用户", isActive = true)),
                initialActiveUid = "guest",
            ),
            NoopWave6BLocalStore,
            coroutineScope = this,
            sessionValidityChecker = {
                calls += 1
                SessionValidityOutcome.ONLINE
            },
        )
        advanceUntilIdle()
        vm.checkSessionValidity()
        advanceUntilIdle()
        assertEquals(SessionValidityStatus.LOGGED_OUT, vm.sessionValidity.value)
        assertEquals(0, calls)
    }

    @Test
    fun sessionValidityFallsBackToDataSourceWhenNoCheckerInjected() = runTest {
        val source = FakeAccountDataSource(listOf(AccountSummary("u1", "甲", isActive = true)))
        source.sessionOutcome = SessionValidityOutcome.EXPIRED
        val vm = ProfileViewModel(source, NoopWave6BLocalStore, coroutineScope = this)
        advanceUntilIdle()
        vm.checkSessionValidity()
        advanceUntilIdle()
        assertEquals(SessionValidityStatus.EXPIRED, vm.sessionValidity.value)
        assertEquals(1, source.sessionCheckCalls)
    }
}

private class FakeAccountDataSource(
    initialAccounts: List<AccountSummary>,
    initialActiveUid: String? = initialAccounts.firstOrNull { it.isActive }?.uid,
) : ProfileDataSource {
    val accounts = initialAccounts.toMutableList()
    var activeUid: String? = initialActiveUid
    val removedUids = mutableListOf<String>()
    var removeFailure: Throwable? = null
    var removeResult: Boolean? = null
    var failLoadUid: String? = null
    var sessionOutcome: SessionValidityOutcome = SessionValidityOutcome.ONLINE
    var sessionCheckCalls = 0

    override suspend fun loadAccount(accountUid: String?): ProfileSnapshot {
        if (accountUid != null && accountUid == failLoadUid) {
            throw IllegalStateException("自动切换失败：该账号本地登录凭据缺失")
        }
        if (accountUid != null) {
            if (accounts.none { it.uid == accountUid }) {
                throw IllegalStateException("切换账号失败：本地账号记录不存在")
            }
            activeUid = accountUid
        }
        val active = accounts.firstOrNull { it.uid == activeUid }
        val details = if (active == null) {
            ProfileAccountDetails(
                user = RippoUser(id = "guest", screenName = "未登录（点击右侧添加或导入 Cookie）"),
            )
        } else {
            ProfileAccountDetails(user = RippoUser(id = active.uid, screenName = active.screenName))
        }
        return ProfileSnapshot(
            activeAccount = details,
            accounts = accounts.map { it.copy(isActive = it.uid == activeUid) },
        )
    }

    override suspend fun removeAccount(accountUid: String): Boolean {
        removeFailure?.let { throw it }
        removeResult?.let { return it }
        val target = accounts.firstOrNull { it.uid == accountUid } ?: return false
        accounts.remove(target)
        removedUids += accountUid
        if (activeUid == accountUid) activeUid = null
        return true
    }

    override suspend fun checkSessionValidity(): SessionValidityOutcome {
        sessionCheckCalls += 1
        return sessionOutcome
    }
}

private object NoopWave6BLocalStore : ProfileLocalStore {
    override suspend fun loadItems(accountUid: String): ProfileLocalItems = ProfileLocalItems()
    override suspend fun saveReadLater(accountUid: String, items: List<ReadLaterItem>) = Unit
    override suspend fun saveBrowseHistory(accountUid: String, items: List<BrowseHistoryItem>) = Unit
}
