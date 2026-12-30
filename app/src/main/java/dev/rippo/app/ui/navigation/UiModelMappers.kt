package dev.rippo.app.ui.navigation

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
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.DirectMessageConversation
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MentionMessageItem

/**
 * UI 层与领域/接口模型之间的纯映射扩展（原 `PlaceholderScreens.kt` 拆出，包名与签名不变）。
 */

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
