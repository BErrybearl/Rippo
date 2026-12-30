package dev.rippo.app.data.repo.datasource

import dev.rippo.app.data.api.ChatConversationSummary
import dev.rippo.app.data.api.NotificationItem
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.ui.navigation.toCommentMessageItem
import dev.rippo.app.ui.navigation.toDirectMessageConversation
import dev.rippo.app.ui.navigation.toLikeMessageItem
import dev.rippo.app.ui.navigation.toMentionMessageItem
import dev.rippo.app.ui.viewmodel.MessageDataSource
import dev.rippo.app.ui.viewmodel.MessageSnapshot
import dev.rippo.app.ui.viewmodel.MessageUnreadCounts
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout

/**
 * 消息页数据源（原 `PlaceholderScreens.kt` 拆出，行为不变）：
 * 三路通知 + 私信会话并发拉取、超时/失败隔离与无网络兜底实现。
 */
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

class FallbackMessageDataSource : MessageDataSource {
    override suspend fun load(): MessageSnapshot = MessageSnapshot(
        conversations = emptyList(),
        mentions = emptyList(),
        comments = emptyList(),
        likes = emptyList(),
        unreadCounts = MessageUnreadCounts(),
    )
}
