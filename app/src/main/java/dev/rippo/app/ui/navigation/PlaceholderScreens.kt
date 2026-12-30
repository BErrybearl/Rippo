package dev.rippo.app.ui.navigation

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.data.api.ChatConversationSummary
import dev.rippo.app.data.api.NotificationItem
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.media.ImageUploadCompressor
import dev.rippo.app.data.repo.RoomAccountRegistry
import dev.rippo.app.data.repo.RoomBrowseHistoryStore
import dev.rippo.app.data.repo.RoomDraftStore
import dev.rippo.app.data.repo.RoomReadLaterStore
import dev.rippo.app.domain.filter.BackupImportMode
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.compose.ComposeDraft
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposeVisibility
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.DirectMessageConversation
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MentionMessageItem
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.BrowseHistoryItem
import dev.rippo.app.ui.profile.ReadLaterItem
import dev.rippo.app.ui.viewmodel.ComposeDraftStore
import dev.rippo.app.ui.viewmodel.ComposePublisher
import dev.rippo.app.ui.viewmodel.ComposeSubmission
import dev.rippo.app.ui.viewmodel.DiscoverDataSource
import dev.rippo.app.ui.viewmodel.MessageDataSource
import dev.rippo.app.ui.viewmodel.MessageSnapshot
import dev.rippo.app.ui.viewmodel.MessageUnreadCounts
import dev.rippo.app.ui.viewmodel.PostInteractionGateway
import dev.rippo.app.ui.viewmodel.ProfileAccountDetails
import dev.rippo.app.ui.viewmodel.ProfileDataSource
import dev.rippo.app.ui.viewmodel.ProfileLocalItems
import dev.rippo.app.ui.viewmodel.ProfileLocalStore
import dev.rippo.app.ui.viewmodel.ProfileSnapshot
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

fun ThemeMode.toUiThemeMode(): UiThemeMode = when (this) {
    ThemeMode.SYSTEM -> UiThemeMode.SYSTEM
    ThemeMode.LIGHT -> UiThemeMode.LIGHT
    ThemeMode.DARK -> UiThemeMode.DARK
    ThemeMode.AMOLED_BLACK -> UiThemeMode.AMOLED_BLACK
}

fun UiThemeMode.toDomainThemeMode(): ThemeMode = when (this) {
    UiThemeMode.SYSTEM -> ThemeMode.SYSTEM
    UiThemeMode.LIGHT -> ThemeMode.LIGHT
    UiThemeMode.DARK -> ThemeMode.DARK
    UiThemeMode.AMOLED_BLACK -> ThemeMode.AMOLED_BLACK
}

fun DensityMode.toUiDensityMode(): UiDensityMode = when (this) {
    DensityMode.COMPACT -> UiDensityMode.COMPACT
    DensityMode.STANDARD -> UiDensityMode.STANDARD
    DensityMode.COMFORTABLE -> UiDensityMode.COMFORTABLE
}

fun UiDensityMode.toDomainDensityMode(): DensityMode = when (this) {
    UiDensityMode.COMPACT -> DensityMode.COMPACT
    UiDensityMode.STANDARD -> DensityMode.STANDARD
    UiDensityMode.COMFORTABLE -> DensityMode.COMFORTABLE
}

fun BottomTab.toUiBottomTab(): UiBottomTab = when (this) {
    BottomTab.HOME -> UiBottomTab.HOME
    BottomTab.GROUPS -> UiBottomTab.GROUPS
    BottomTab.DISCOVER -> UiBottomTab.DISCOVER
    BottomTab.MESSAGE -> UiBottomTab.MESSAGE
    BottomTab.PROFILE -> UiBottomTab.PROFILE
}

fun UiBottomTab.toDomainBottomTab(): BottomTab = when (this) {
    UiBottomTab.HOME -> BottomTab.HOME
    UiBottomTab.GROUPS -> BottomTab.GROUPS
    UiBottomTab.DISCOVER -> BottomTab.DISCOVER
    UiBottomTab.MESSAGE -> BottomTab.MESSAGE
    UiBottomTab.PROFILE -> BottomTab.PROFILE
}

fun RippoPost.toUiPost(showSourceTail: Boolean = true): UiPost = UiPost(
    id = id,
    author = UiUser(
        id = author.id,
        screenName = author.screenName,
        avatarUrl = author.avatarUrl,
        verified = author.verified,
    ),
    text = text,
    createdAt = createdAt,
    source = if (showSourceTail) source else "",
    media = media.map { it.toUiMedia() },
    retweetedPost = retweetedPost?.toUiPost(showSourceTail = showSourceTail),
    repostsCount = repostsCount,
    commentsCount = commentsCount,
    likesCount = likesCount,
    isLiked = isLiked,
    isFavorited = isFavorited,
)

fun RippoMedia.toUiMedia(): UiMedia = UiMedia(
    id = id,
    type = when (type) {
        MediaType.IMAGE -> UiMediaType.IMAGE
        MediaType.GIF -> UiMediaType.GIF
        MediaType.LIVE_PHOTO -> UiMediaType.LIVE_PHOTO
        MediaType.VIDEO -> UiMediaType.VIDEO
    },
    thumbnailUrl = thumbnailUrl,
    originalUrl = originalUrl,
    width = width,
    height = height,
)

fun UiPost.toRippoPost(): RippoPost = RippoPost(
    id = id,
    author = RippoUser(
        id = author.id,
        screenName = author.screenName,
        avatarUrl = author.avatarUrl,
        verified = author.verified,
    ),
    text = text,
    createdAt = createdAt,
    source = source,
    media = media.map { it.toRippoMedia() },
    retweetedPost = retweetedPost?.toRippoPost(),
    repostsCount = repostsCount,
    commentsCount = commentsCount,
    likesCount = likesCount,
    isLiked = isLiked,
    isFavorited = isFavorited,
)

fun UiMedia.toRippoMedia(): RippoMedia = RippoMedia(
    id = id,
    type = when (type) {
        UiMediaType.IMAGE -> MediaType.IMAGE
        UiMediaType.GIF -> MediaType.GIF
        UiMediaType.LIVE_PHOTO -> MediaType.LIVE_PHOTO
        UiMediaType.VIDEO -> MediaType.VIDEO
    },
    thumbnailUrl = thumbnailUrl,
    originalUrl = originalUrl,
    width = width,
    height = height,
)

fun FeedGroup.toUiFeedGroup(): UiFeedGroup = UiFeedGroup(
    id = id,
    title = title,
    isSystem = isSystem,
)

class WeiboDiscoverDataSource(
    private val actionApi: WeiboActionApi,
    private val cookieStore: SecureCookieStore,
) : DiscoverDataSource {
    override suspend fun loadHotSearches(): List<HotSearchItem> {
        if (!cookieStore.sessionSnapshotFlow.value.hasValidSession) return emptyList()
        return runCatching {
            actionApi.fetchHotSearch().map {
                HotSearchItem(
                    rank = it.rank,
                    title = it.title,
                    heatText = it.heatText,
                    badge = it.badge,
                    isPromoted = it.isPromoted,
                )
            }
        }.getOrElse { emptyList() }
    }

    override suspend fun loadSuperTopics(): List<SuperTopicItem> {
        if (!cookieStore.sessionSnapshotFlow.value.hasValidSession) return emptyList()
        return runCatching {
            actionApi.fetchMySuperTopics().map {
                SuperTopicItem(
                    id = it.id,
                    name = it.name,
                    level = it.level,
                    memberCountText = it.memberCountText,
                    isCheckedIn = it.isCheckedIn,
                )
            }
        }.getOrElse { emptyList() }
    }

    override suspend fun checkInSuperTopic(topicId: String) {
        actionApi.checkInSuperTopic(topicId)
    }
}

internal fun NotificationItem.toMentionMessageItem(): MentionMessageItem =
    MentionMessageItem(
        id = id,
        sender = sender,
        excerpt = text,
        timeText = createdAt,
        postId = postId,
        isUnread = unread,
        commentId = commentId,
    )

internal fun NotificationItem.toCommentMessageItem(): CommentMessageItem =
    CommentMessageItem(
        id = id,
        sender = sender,
        commentText = text,
        targetExcerpt = targetExcerpt,
        timeText = createdAt,
        postId = postId,
        isUnread = unread,
        commentId = commentId,
    )

internal fun NotificationItem.toLikeMessageItem(): LikeMessageItem =
    LikeMessageItem(
        id = id,
        sender = sender,
        targetExcerpt = targetExcerpt.ifBlank { text },
        timeText = createdAt,
        postId = postId,
        isUnread = unread,
        commentId = commentId,
    )

private const val NOTIFICATION_REQUEST_TIMEOUT_MS = 3_500L

private class NotificationTimeoutException(cause: Throwable) : IOException("通知请求超时", cause)

private class NotificationLoadOutcome(
    val items: List<NotificationItem>? = null,
    val failure: Throwable? = null,
)

class WeiboMessageDataSource(
    private val actionApi: WeiboActionApi,
    private val cookieStore: SecureCookieStore,
) : MessageDataSource {
    override suspend fun load(): MessageSnapshot {
        if (!cookieStore.sessionSnapshotFlow.value.hasValidSession) {
            return MessageSnapshot()
        }
        // 三路通知并发拉取并各自隔离失败：单路失败仅留空该子列表，不隐藏其余成功结果；
        // 仅当三路通知全部失败时抛失败异常（优先非自身超时错误）。外部取消始终透传。
        // 私信会话单独并发拉取：聊天接口失败/超时只回空会话，既不拖垮通知，也不掩盖三路通知全失败。
        val (notifications, chats) = coroutineScope {
            val mentionsDeferred = async { fetchNotificationList { actionApi.fetchNotifications("mentions") } }
            val commentsDeferred = async { fetchNotificationList { actionApi.fetchNotifications("comment") } }
            val likesDeferred = async { fetchNotificationList { actionApi.fetchNotifications("like") } }
            val chatDeferred = async { fetchChatListOrEmpty { actionApi.fetchChatList() } }
            listOf(mentionsDeferred.await(), commentsDeferred.await(), likesDeferred.await()) to chatDeferred.await()
        }
        val failures = notifications.mapNotNull { it.failure }
        if (failures.size == notifications.size) {
            // 优先抛真实接口错误（如 HTTP 500），避免混合失败时被并发超时的 IO 异常掩盖。
            throw failures.firstOrNull { it !is NotificationTimeoutException } ?: failures.first()
        }

        val mentionsRaw = notifications[0].items.orEmpty()
        val commentsRaw = notifications[1].items.orEmpty()
        val likesRaw = notifications[2].items.orEmpty()
        val conversations = chats.map { it.toDirectMessageConversation() }

        return MessageSnapshot(
            conversations = conversations,
            mentions = mentionsRaw.map { it.toMentionMessageItem() },
            comments = commentsRaw.map { it.toCommentMessageItem() },
            likes = likesRaw.map { it.toLikeMessageItem() },
            unreadCounts = MessageUnreadCounts(
                directMessages = conversations.sumOf { it.unreadCount },
                mentions = mentionsRaw.count { it.unread },
                comments = commentsRaw.count { it.unread },
                likes = likesRaw.count { it.unread },
            ),
        )
    }
}

private suspend fun fetchNotificationList(
    block: suspend () -> List<NotificationItem>,
): NotificationLoadOutcome = try {
    NotificationLoadOutcome(items = withTimeout(NOTIFICATION_REQUEST_TIMEOUT_MS) { block() })
} catch (e: TimeoutCancellationException) {
    // 外层取消（coroutine 已不 active）必须重抛取消；单路自身超时应转为普通异常，
    // 避免 TimeoutCancellationException 作为 CancellationException 被上层当取消吞掉而不显示失败态。
    if (!currentCoroutineContext().isActive) throw e
    NotificationLoadOutcome(failure = NotificationTimeoutException(e))
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    NotificationLoadOutcome(failure = e)
}

internal fun ChatConversationSummary.toDirectMessageConversation(): DirectMessageConversation =
    DirectMessageConversation(
        id = id,
        peer = user,
        lastMessage = lastMessage,
        timeText = if (updatedAt.isBlank()) "" else WeiboTimeFormatter.format(updatedAt),
        unreadCount = unreadCount.coerceAtLeast(0),
        isPinned = isPinned,
        isGroup = isGroup,
    )

private suspend fun fetchChatListOrEmpty(
    block: suspend () -> List<ChatConversationSummary>,
): List<ChatConversationSummary> = try {
    withTimeout(NOTIFICATION_REQUEST_TIMEOUT_MS) { block() }
} catch (e: TimeoutCancellationException) {
    // 单路聊天超时按空会话处理；若是外层协程已被取消则重抛取消异常。
    if (!currentCoroutineContext().isActive) throw e
    emptyList()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    emptyList()
}

class RoomProfileDataSource(
    private val accountRegistry: RoomAccountRegistry,
    private val cookieStore: SecureCookieStore,
    private val profileFetcher: (suspend (String) -> WeiboUserProfile)? = null,
    private val profileTimeoutMs: Long = DEFAULT_PROFILE_TIMEOUT_MS,
    private val userPostsFetcher: (suspend (String) -> List<dev.rippo.app.domain.model.RippoPost>)? = null,
    private val albumMediaFetcher: (suspend (String) -> List<dev.rippo.app.domain.model.RippoMedia>)? = null,
    private val favoritesFetcher: (suspend () -> List<dev.rippo.app.domain.model.RippoPost>)? = null,
    private val favoritesPageFetcher: (suspend () -> dev.rippo.app.data.api.FavoritesPage)? = null,
    private val likesFetcher: (suspend (String) -> List<dev.rippo.app.domain.model.RippoPost>)? = null,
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
        accounts: List<dev.rippo.app.data.repo.RippoAccount>,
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

    override suspend fun loadUserPosts(accountUid: String): List<dev.rippo.app.domain.model.RippoPost> {
        val fetcher = userPostsFetcher ?: return emptyList()
        val uid = accountUid.trim()
        if (uid.isEmpty()) return emptyList()
        return fetcher(uid)
    }

    override suspend fun loadAlbumMedia(accountUid: String): List<dev.rippo.app.domain.model.RippoMedia> {
        val fetcher = albumMediaFetcher ?: return emptyList()
        val uid = accountUid.trim()
        if (uid.isEmpty()) return emptyList()
        return fetcher(uid)
    }

    override suspend fun loadFavoritePosts(accountUid: String): List<dev.rippo.app.domain.model.RippoPost> {
        val fetcher = favoritesFetcher ?: return emptyList()
        return fetcher()
    }

    override suspend fun loadFavoritesResult(accountUid: String): dev.rippo.app.ui.viewmodel.ProfileFavoritesResult {
        val pageFetcher = favoritesPageFetcher
        if (pageFetcher != null) {
            val page = pageFetcher()
            return dev.rippo.app.ui.viewmodel.ProfileFavoritesResult(
                posts = page.posts,
                totalCount = page.totalCount,
            )
        }
        val fallback = favoritesFetcher ?: return dev.rippo.app.ui.viewmodel.ProfileFavoritesResult(emptyList(), null)
        return dev.rippo.app.ui.viewmodel.ProfileFavoritesResult(posts = fallback(), totalCount = null)
    }

    override suspend fun loadLikedPosts(accountUid: String): List<dev.rippo.app.domain.model.RippoPost> {
        val fetcher = likesFetcher ?: return emptyList()
        val uid = accountUid.trim()
        if (uid.isEmpty()) return emptyList()
        return fetcher(uid)
    }

    private suspend fun restoreRemovedAccount(snapshot: dev.rippo.app.data.repo.RippoAccount) =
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

class RoomProfileLocalStore(
    private val readLaterStore: RoomReadLaterStore,
    private val browseHistoryStore: RoomBrowseHistoryStore,
) : ProfileLocalStore {
    override suspend fun loadItems(accountUid: String): ProfileLocalItems {
        val readLater = readLaterStore.observe(accountUid).first().map { post ->
            ReadLaterItem(
                postId = post.id,
                authorName = post.author.screenName,
                excerpt = post.text,
                savedAtText = post.createdAt,
            )
        }
        val history = browseHistoryStore.observe(accountUid).first().map { entry ->
            BrowseHistoryItem(
                postId = entry.post.id,
                authorName = entry.post.author.screenName,
                excerpt = entry.post.text,
                viewedAtText = formatHistoryTime(entry.viewedAtMillis),
            )
        }
        return ProfileLocalItems(readLaterItems = readLater, browseHistoryItems = history)
    }

    override suspend fun saveReadLater(accountUid: String, items: List<ReadLaterItem>) {
        val keepIds = items.map { it.postId }.toSet()
        val current = readLaterStore.observe(accountUid).first()
        current.forEach { existing ->
            if (existing.id !in keepIds) {
                readLaterStore.remove(accountUid, existing.id)
            }
        }
    }

    override suspend fun saveBrowseHistory(accountUid: String, items: List<BrowseHistoryItem>) {
        if (items.isEmpty()) {
            browseHistoryStore.clear(accountUid)
        }
    }

    private fun formatHistoryTime(millis: Long): String {
        if (millis <= 0L) return ""
        return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
    }
}

class WeiboPostInteractionGateway(
    private val actionApi: WeiboActionApi,
) : PostInteractionGateway {
    override suspend fun submitComment(postId: String, text: String, alsoRepost: Boolean) {
        actionApi.postComment(postId = postId, text = text, repostAlso = alsoRepost)
    }

    override suspend fun setLiked(postId: String, liked: Boolean) {
        actionApi.setLike(postId = postId, like = liked)
    }

    override suspend fun setFavorited(postId: String, favorited: Boolean) {
        actionApi.setFavorite(postId = postId, favorite = favorited)
    }

    override suspend fun setCommentLiked(commentId: String, liked: Boolean): Boolean =
        actionApi.setCommentLike(commentId = commentId, liked = liked)

    override suspend fun fetchPost(postId: String): RippoPost? =
        actionApi.fetchPostById(postId)
}

class RoomComposeDraftStore(
    private val draftStore: RoomDraftStore,
    private val cookieStore: SecureCookieStore,
    private val targetPostId: String? = null,
) : ComposeDraftStore {
    override suspend fun save(draft: ComposeDraft) {
        val uid = cookieStore.sessionSnapshotFlow.value.uid ?: "guest"
        val mode = when (draft.mode) {
            ComposeMode.NEW_POST -> DraftMode.POST
            ComposeMode.REPOST -> DraftMode.REPOST
            ComposeMode.COMMENT -> DraftMode.COMMENT
        }
        val visibility = when (draft.visibility) {
            ComposeVisibility.PUBLIC -> "public"
            ComposeVisibility.FRIENDS -> "friends"
            ComposeVisibility.SELF -> "self"
        }
        draftStore.autosave(
            accountUid = uid,
            mode = mode,
            text = draft.text,
            targetPostId = targetPostId,
            imageUris = draft.imageUris,
            visibility = visibility,
        )
    }
}

class WeiboComposePublisher(
    private val actionApi: WeiboActionApi,
    private val targetPostId: String? = null,
    private val contentResolver: ContentResolver? = null,
) : ComposePublisher {
    override suspend fun publish(submission: ComposeSubmission) {
        when (submission.mode) {
            ComposeMode.NEW_POST -> {
                val picIds = if (submission.media.isEmpty()) {
                    emptyList()
                } else {
                    uploadSelectedImages(submission)
                }
                actionApi.postStatus(text = submission.text, picIds = picIds)
            }
            ComposeMode.REPOST -> actionApi.repostStatus(
                postId = requireNotNull(targetPostId) { "Repost targetPostId missing" },
                text = submission.text,
                commentAlso = submission.alsoComment,
            )
            ComposeMode.COMMENT -> actionApi.postComment(
                postId = requireNotNull(targetPostId) { "Comment targetPostId missing" },
                text = submission.text,
                repostAlso = submission.alsoRepost,
            )
        }
    }

    private suspend fun uploadSelectedImages(submission: ComposeSubmission): List<String> {
        val resolver = contentResolver
            ?: throw IllegalStateException("图片上传失败：缺少系统文件读取服务，请重试")
        val picIds = mutableListOf<String>()
        var lastError: String? = null
        for ((index, mediaItem) in submission.media.withIndex()) {
            val rawRead = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(mediaItem.id)
                    val mimeType = resolver.getType(uri) ?: "image/jpeg"
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IOException("无法打开已选图片")
                    if (bytes.isEmpty()) throw IOException("已选图片内容为空")
                    bytes to mimeType
                }
            }
            val (rawBytes, mimeType) = rawRead.getOrElse { error ->
                if (error is CancellationException) throw error
                lastError = error.message ?: "无法读取已选图片"
                continue
            }
            val ext = when {
                mimeType.contains("gif", ignoreCase = true) -> "gif"
                mimeType.contains("png", ignoreCase = true) -> "png"
                mimeType.contains("webp", ignoreCase = true) -> "webp"
                else -> "jpg"
            }
            val compressed = withContext(Dispatchers.IO) {
                ImageUploadCompressor.compress(
                    rawBytes = rawBytes,
                    quality = submission.uploadQuality,
                    fileName = "upload_${index + 1}.$ext",
                    mimeType = mimeType,
                )
            }
            val uploadResult = try {
                Result.success(
                    actionApi.uploadPic(
                        imageBytes = compressed.bytes,
                        fileName = compressed.fileName,
                        mimeType = compressed.mimeType,
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            uploadResult
                .onSuccess { picId ->
                    if (picId.isNotBlank()) {
                        picIds += picId
                    } else {
                        lastError = "图片上传未返回有效 ID"
                    }
                }
                .onFailure { error ->
                    lastError = error.message ?: "图片上传失败"
                }
        }
        if (picIds.isEmpty()) {
            throw IllegalStateException("图片上传失败：${lastError ?: "无法读取或上传所选图片"}")
        }
        return picIds
    }
}

class FallbackDiscoverDataSource : DiscoverDataSource {
    override suspend fun loadHotSearches(): List<HotSearchItem> = listOf(
        HotSearchItem(rank = 1, title = "Rippo 纯原生客户端", heatText = "12.4万", badge = "热"),
        HotSearchItem(rank = 2, title = "清爽关注时间线", heatText = "8.9万"),
    )

    override suspend fun loadSuperTopics(): List<SuperTopicItem> = listOf(
        SuperTopicItem(id = "st_rippo", name = "Rippo", level = 5, memberCountText = "1.2万"),
    )

    override suspend fun checkInSuperTopic(topicId: String) = Unit
}

class FallbackMessageDataSource : MessageDataSource {
    override suspend fun load(): MessageSnapshot = MessageSnapshot(
        conversations = emptyList(),
        mentions = emptyList(),
        comments = emptyList(),
        likes = emptyList(),
        unreadCounts = MessageUnreadCounts(),
    )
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

@Composable
fun FilterBackupDialog(
    initialExportJson: String?,
    statusMessage: String?,
    onDismiss: () -> Unit,
    onImport: (String, BackupImportMode) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var jsonText by remember(initialExportJson) { mutableStateOf(initialExportJson.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialExportJson != null) "导出配置 (JSON)" else "导入配置 (JSON)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    label = { Text("Rippo v1 备份 JSON") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_json_input"),
                )
                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (initialExportJson != null) {
                    OutlinedButton(
                        onClick = { clipboard.setText(AnnotatedString(jsonText)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("复制到剪贴板")
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = { onImport(jsonText, BackupImportMode.MERGE) },
                    enabled = jsonText.isNotBlank(),
                ) {
                    Text("合并导入")
                }
                Button(
                    onClick = { onImport(jsonText, BackupImportMode.REPLACE) },
                    enabled = jsonText.isNotBlank(),
                ) {
                    Text("覆盖导入")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
fun DiagnosticLogDialog(
    summaryText: String,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("脱敏诊断摘要") },
        text = {
            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodySmall,
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(summaryText))
                    onDismiss()
                },
            ) {
                Text("复制并关闭")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverSearchResultsScreen(
    query: String,
    actionApi: WeiboActionApi?,
    hasValidSession: Boolean,
    showSourceTail: Boolean,
    onBack: () -> Unit,
    onPostClick: (RippoPost) -> Unit,
    showAbsoluteTime: Boolean = false,
    onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    onCommentClick: (RippoPost) -> Unit = {},
    onLinkClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    // ---- W5E-2 微博样式进阶（默认 = 现状） ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    // ---- W5D-2 / 阅读习惯（默认值与 RippoPreferencesState 对齐） ----
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    previewHotComments: Boolean = false,
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
) {
    var isLoading by remember(query) { mutableStateOf(true) }
    var isRefreshing by remember(query) { mutableStateOf(false) }
    var reloadToken by remember(query) { mutableIntStateOf(0) }
    var results by remember(query) { mutableStateOf<List<RippoPost>>(emptyList()) }
    var errorMessage by remember(query) { mutableStateOf<String?>(null) }

    LaunchedEffect(query, hasValidSession, reloadToken) {
        if (reloadToken > 0) isRefreshing = true
        isLoading = true
        errorMessage = null
        try {
            if (actionApi == null || !hasValidSession) {
                results = emptyList()
                errorMessage = if (hasValidSession) "搜索服务不可用" else "登录后可使用实时微博搜索"
                return@LaunchedEffect
            }
            runCatching { actionApi.searchPosts(query = query) }
                .onSuccess { results = it }
                .onFailure { errorMessage = it.message ?: "搜索失败" }
        } finally {
            isLoading = false
            isRefreshing = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("搜索：$query", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { reloadToken += 1 },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("discover_search_pull_to_refresh"),
        ) {
            when {
                isLoading && !isRefreshing -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                errorMessage != null || results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = errorMessage ?: "未找到相关微博",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(results, key = { it.id }) { post ->
                            PostCard(
                                post = post,
                                showAbsoluteTime = showAbsoluteTime,
                                showSourceTail = showSourceTail,
                                onPostClick = { onPostClick(post) },
                                onCommentClick = { onCommentClick(post) },
                                onLinkClick = onLinkClick,
                                onOpenLongTextDetail = { onPostClick(post) },
                                onRetweetedPostClick = onRetweetedPostClick,
                                postLeftIndent = postLeftIndent,
                                boldName = postNameBold,
                                nameFollowsTheme = postNameFollowsTheme,
                                showRemarkWithName = showRemarkWithName,
                                cardStyleDivider = cardStyleDivider,
                                avatarStyle = rippoAvatarStyleFromName(postAvatarStyle),
                                postCardStyle = postCardStyle,
                                showPostActionButtons = showPostActionButtons,
                                showPostFavoriteButton = showPostFavoriteButton,
                                showPostNameIcons = showPostNameIcons,
                                likeByLongPress = likeByLongPress,
                                imageAdaptNightMode = imageAdaptNightMode,
                                imageLoadQuality = imageLoadQuality,
                                previewHotComments = previewHotComments,
                                ipLocationPosition = ipLocationPosition,
                                hotCommentPreviews = post.hotCommentPreviews,
                            )
                        }
                    }
                }
            }
        }
    }
}

suspend fun computeCacheSizeLabel(context: Context): String = withContext(Dispatchers.IO) {
    val bytes = directorySizeBytes(context.cacheDir)
    val mb = bytes / (1024.0 * 1024.0)
    String.format(Locale.US, "%.1f MB", mb)
}

suspend fun clearAppCacheDir(context: Context) = withContext(Dispatchers.IO) {
    context.cacheDir.listFiles()?.forEach { child ->
        child.deleteRecursively()
    }
}

private fun directorySizeBytes(file: File?): Long {
    if (file == null || !file.exists()) return 0L
    if (file.isFile) return file.length()
    return file.listFiles()?.sumOf { directorySizeBytes(it) } ?: 0L
}
