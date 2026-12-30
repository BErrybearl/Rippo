package dev.rippo.app.data.repo.datasource

import dev.rippo.app.data.api.FavoritesPage
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.repo.RippoAccount
import dev.rippo.app.data.repo.RoomAccountRegistry
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.BrowseHistoryItem
import dev.rippo.app.ui.profile.ReadLaterItem
import dev.rippo.app.ui.viewmodel.ProfileAccountDetails
import dev.rippo.app.ui.viewmodel.ProfileDataSource
import dev.rippo.app.ui.viewmodel.ProfileFavoritesResult
import dev.rippo.app.ui.viewmodel.ProfileLocalItems
import dev.rippo.app.ui.viewmodel.ProfileLocalStore
import dev.rippo.app.ui.viewmodel.ProfileSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * 个人主页 / 账号数据源（原 `PlaceholderScreens.kt` 拆出，行为不变）：
 * Room 账号与 CookieVault 双存储切换、主页资料刷新、移除账号回滚与无网络兜底实现。
 */
class RoomProfileDataSource(
    private val accountRegistry: RoomAccountRegistry,
    private val cookieStore: SecureCookieStore,
    private val profileFetcher: (suspend (String) -> WeiboUserProfile)? = null,
    private val profileTimeoutMs: Long = DEFAULT_PROFILE_TIMEOUT_MS,
    private val userPostsFetcher: (suspend (String) -> List<RippoPost>)? = null,
    private val albumMediaFetcher: (suspend (String) -> List<RippoMedia>)? = null,
    private val favoritesFetcher: (suspend () -> List<RippoPost>)? = null,
    private val favoritesPageFetcher: (suspend () -> FavoritesPage)? = null,
    private val likesFetcher: (suspend (String) -> List<RippoPost>)? = null,
) : ProfileDataSource {
    override suspend fun loadAccount(accountUid: String?): ProfileSnapshot {
        if (!accountUid.isNullOrBlank()) {
            switchAccountBothStores(accountUid)
        }
        val active = accountRegistry.getActive()
        val session = cookieStore.sessionSnapshotFlow.value
        val cookieUid = session.uid
        val hasValidSession = session.hasValidSession
        val visibleAccounts = filterAccountsForDisplay(
            accounts = accountRegistry.observeAll().first(),
            activeCookieUid = cookieUid,
            hasValidSession = hasValidSession,
        )
        if (active == null || !hasValidSession) {
            val guestName = if (hasValidSession) {
                "已登录 (${cookieUid ?: "微博用户"})"
            } else {
                "未登录（点击右侧添加或导入 Cookie）"
            }
            return ProfileSnapshot(
                activeAccount = ProfileAccountDetails(
                    user = RippoUser(
                        id = cookieUid ?: "guest",
                        screenName = guestName,
                    ),
                    bio = "所有凭据与本地记录仅加密保存于设备本地",
                ),
                accounts = visibleAccounts,
            )
        }

        var account = active
        var bio = ""
        var gender: String? = null
        var location = ""
        val fetcher = profileFetcher
        if (fetcher != null) {
            val profile = fetchProfileOrNull(fetcher, active.uid, profileTimeoutMs)
            if (profile != null) {
                accountRegistry.updateProfile(
                    uid = active.uid,
                    screenName = profile.user.screenName.ifBlank { active.screenName },
                    avatarUrl = profile.user.avatarUrl.ifBlank { active.avatarUrl },
                    followCount = profile.followingCount.coerceAtLeast(0).toLong(),
                    followerCount = profile.followersCount.coerceAtLeast(0).toLong(),
                    weiboCount = profile.postsCount.coerceAtLeast(0).toLong(),
                )
                account = accountRegistry.getByUid(active.uid) ?: account
                bio = profile.description
                gender = profile.gender
                location = profile.location
            }
        }

        return ProfileSnapshot(
            activeAccount = ProfileAccountDetails(
                user = RippoUser(
                    id = account.uid,
                    screenName = account.screenName,
                    avatarUrl = account.avatarUrl,
                ),
                followingCount = account.followCount.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                followersCount = account.followerCount.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                bio = bio,
                weiboCount = account.weiboCount.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                gender = gender,
                location = location,
            ),
            accounts = filterAccountsForDisplay(
                accounts = accountRegistry.observeAll().first(),
                activeCookieUid = cookieUid,
                hasValidSession = hasValidSession,
            ),
        )
    }

    /**
     * 过滤掉历史遗留的伪造 `weibo_<id>` 占位行与缺失凭据引用/昵称的空行，
     * 保证侧边栏与「账号与安全」始终显示完全一致的账号集合。
     */
    private fun filterAccountsForDisplay(
        accounts: List<RippoAccount>,
        activeCookieUid: String?,
        hasValidSession: Boolean,
    ): List<AccountSummary> = accounts
        .filterNot { account ->
            val uid = account.uid.trim()
            val name = account.screenName.trim()
            val isActiveValid = hasValidSession && uid == activeCookieUid
            uid.isEmpty() ||
                name.isEmpty() ||
                account.encryptedTokenRef.isBlank() ||
                (!isActiveValid && uid.startsWith("weibo_", ignoreCase = true)) ||
                (!isActiveValid && name.contains("weibo_", ignoreCase = true))
        }
        .map {
            AccountSummary(
                uid = it.uid,
                screenName = it.screenName,
                isActive = it.isActive,
                avatarUrl = it.avatarUrl,
            )
        }

    /**
     * Wave 6B：移除账号的本地持久化（Room 账号行 + 该 uid 的加密 Cookie 桶）。
     *
     * 顺序：先读取账号快照（不存在返回 false，不改任何存储）→ 删除 Room 账号行
     * （失败时绝不清 Cookie，避免留下凭据被清空的死行）→ 在 [NonCancellable] 下清该 uid 的加密 Cookie；
     * 若 Cookie 清理失败或被取消，则在 [NonCancellable] 下回滚恢复原 Room 账号行并抛错，保证可重试。
     */
    override suspend fun removeAccount(accountUid: String): Boolean {
        val uid = accountUid.trim()
        if (uid.isEmpty()) return false
        val snapshot = accountRegistry.getByUid(uid) ?: return false
        val removed = accountRegistry.remove(uid)
        if (!removed) {
            if (accountRegistry.getByUid(uid) == null) return true
            throw IllegalStateException("移除账号失败：本地账号记录未删除，请重试")
        }
        try {
            withContext(NonCancellable) {
                cookieStore.clearUid(uid)
            }
        } catch (e: CancellationException) {
            restoreRemovedAccount(snapshot)
            throw e
        } catch (e: Exception) {
            restoreRemovedAccount(snapshot)
            throw IllegalStateException("移除账号失败：登录凭据清理失败，请重试", e)
        }
        return true
    }

    override suspend fun loadUserPosts(accountUid: String): List<RippoPost> {
        val fetcher = userPostsFetcher ?: return emptyList()
        val uid = accountUid.trim()
        if (uid.isEmpty()) return emptyList()
        return fetcher(uid)
    }

    override suspend fun loadAlbumMedia(accountUid: String): List<RippoMedia> {
        val fetcher = albumMediaFetcher ?: return emptyList()
        val uid = accountUid.trim()
        if (uid.isEmpty()) return emptyList()
        return fetcher(uid)
    }

    override suspend fun loadFavoritePosts(accountUid: String): List<RippoPost> {
        val fetcher = favoritesFetcher ?: return emptyList()
        return fetcher()
    }

    override suspend fun loadFavoritesResult(accountUid: String): ProfileFavoritesResult {
        val pageFetcher = favoritesPageFetcher
        if (pageFetcher != null) {
            val page = pageFetcher()
            return ProfileFavoritesResult(
                posts = page.posts,
                totalCount = page.totalCount,
            )
        }
        val fallback = favoritesFetcher ?: return ProfileFavoritesResult(emptyList(), null)
        return ProfileFavoritesResult(posts = fallback(), totalCount = null)
    }

    override suspend fun loadLikedPosts(accountUid: String): List<RippoPost> {
        val fetcher = likesFetcher ?: return emptyList()
        val uid = accountUid.trim()
        if (uid.isEmpty()) return emptyList()
        return fetcher(uid)
    }

    private suspend fun restoreRemovedAccount(snapshot: RippoAccount) =
        withContext(NonCancellable) {
            runCatching {
                accountRegistry.register(
                    uid = snapshot.uid,
                    screenName = snapshot.screenName,
                    encryptedTokenRef = snapshot.encryptedTokenRef,
                    avatarUrl = snapshot.avatarUrl,
                    lastUsedAtMillis = snapshot.lastUsedAtMillis,
                    isActive = snapshot.isActive,
                    followCount = snapshot.followCount,
                    followerCount = snapshot.followerCount,
                    weiboCount = snapshot.weiboCount,
                )
            }.let { }
        }

    /**
     * 真切换 CookieVault 激活 uid 与 Room isActive：两者必须同时成功。
     * 缺 Cookie 桶时 fail-closed（不动任何存储）；Cookie 已切但 Room 切换失败/异常时
     * 回滚 CookieVault（与必要的 Room active）到切换前账号并抛出中文错误，不假装成功。
     */
    private suspend fun switchAccountBothStores(targetUid: String) {
        val previousRegistryUid = accountRegistry.getActive()?.uid
        val previousCookieUid = cookieStore.sessionSnapshotFlow.value.uid

        val cookieSwitched = try {
            cookieStore.switchUid(targetUid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        if (!cookieSwitched) {
            throw IllegalStateException("切换账号失败：该账号本地登录凭据缺失，请先登录该账号")
        }

        val registrySwitched = try {
            accountRegistry.switchTo(targetUid)
        } catch (e: CancellationException) {
            rollbackAfterPartialSwitch(previousCookieUid, previousRegistryUid, targetUid)
            throw e
        } catch (e: Exception) {
            rollbackAfterPartialSwitch(previousCookieUid, previousRegistryUid, targetUid)
            throw IllegalStateException("切换账号失败，已恢复原账号")
        }
        if (!registrySwitched) {
            rollbackAfterPartialSwitch(previousCookieUid, previousRegistryUid, targetUid)
            throw IllegalStateException("切换账号失败：本地账号记录不存在，已恢复原账号")
        }
    }

    private suspend fun rollbackAfterPartialSwitch(
        previousCookieUid: String?,
        previousRegistryUid: String?,
        targetUid: String,
    ) = withContext(NonCancellable) {
        if (previousCookieUid != null && previousCookieUid != targetUid) {
            runCatching { cookieStore.switchUid(previousCookieUid) }.let { }
        }
        if (previousRegistryUid != null && previousRegistryUid != targetUid) {
            runCatching { accountRegistry.switchTo(previousRegistryUid) }.let { }
        }
    }
}

private const val DEFAULT_PROFILE_TIMEOUT_MS = 3_500L

private suspend fun fetchProfileOrNull(
    fetcher: suspend (String) -> WeiboUserProfile,
    uid: String,
    timeoutMs: Long,
): WeiboUserProfile? {
    if (timeoutMs <= 0L) return null
    return try {
        withTimeout(timeoutMs) { fetcher(uid) }
    } catch (e: TimeoutCancellationException) {
        // 单路主页超时回退本地 Room 资料；外部协程取消（已不 active）必须透传取消异常。
        if (!currentCoroutineContext().isActive) throw e
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}

class FallbackProfileDataSource : ProfileDataSource {
    override suspend fun loadAccount(accountUid: String?): ProfileSnapshot = ProfileSnapshot(
        activeAccount = ProfileAccountDetails(
            user = RippoUser(id = "guest", screenName = "未登录用户"),
            bio = "点击设置或登录管理本地账号",
        ),
        accounts = emptyList(),
    )
}

class FallbackProfileLocalStore : ProfileLocalStore {
    override suspend fun loadItems(accountUid: String): ProfileLocalItems = ProfileLocalItems()
    override suspend fun saveReadLater(accountUid: String, items: List<ReadLaterItem>) = Unit
    override suspend fun saveBrowseHistory(accountUid: String, items: List<BrowseHistoryItem>) = Unit
}
