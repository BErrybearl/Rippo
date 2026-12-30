package dev.rippo.app.core.model

/**
 * Standalone UI models & repository contract for M1 scaffold compilation.
 * Kept separate from domain.model so parallel tracks remain conflict-free.
 */
enum class UiThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED_BLACK,
}

enum class UiDensityMode {
    COMPACT,
    STANDARD,
    COMFORTABLE,
}

enum class UiBottomTab(val label: String) {
    HOME("首页"),
    GROUPS("分组"),
    MESSAGE("消息"),
    DISCOVER("发现"),
    PROFILE("我的"),
}

/**
 * W5C-2：主区 HorizontalPager 的逻辑页 key。
 * 持久化/恢复用逻辑 key 而不是下标，避免 visibleTabs 动态增删时错跳。
 */
val UiBottomTab.mainTabLogicalKey: String
    get() = when (this) {
        UiBottomTab.HOME -> "home"
        UiBottomTab.GROUPS -> "groups"
        UiBottomTab.MESSAGE -> "message"
        UiBottomTab.DISCOVER -> "discover"
        UiBottomTab.PROFILE -> "profile"
    }

enum class UiMediaType {
    IMAGE,
    GIF,
    LIVE_PHOTO,
    VIDEO,
}

data class UiUser(
    val id: String,
    val screenName: String,
    val avatarUrl: String = "",
    val verified: Boolean = false,
)

data class UiMedia(
    val id: String,
    val type: UiMediaType,
    val thumbnailUrl: String,
    val originalUrl: String,
    val width: Int = 0,
    val height: Int = 0,
)

data class UiPost(
    val id: String,
    val author: UiUser,
    val text: String,
    val createdAt: String,
    val source: String = "",
    val media: List<UiMedia> = emptyList(),
    val retweetedPost: UiPost? = null,
    val repostsCount: Int = 0,
    val commentsCount: Int = 0,
    val likesCount: Int = 0,
    val isLiked: Boolean = false,
    val isFavorited: Boolean = false,
)

data class UiFeedGroup(
    val id: String,
    val title: String,
    val isSystem: Boolean = false,
)

interface FeedRepository {
    suspend fun getGroups(): List<UiFeedGroup>
    suspend fun getTimeline(groupId: String, cursor: String? = null): List<UiPost>
}

class InMemorySampleFeedRepository : FeedRepository {
    private val groups = listOf(
        UiFeedGroup(id = "all", title = "全部关注", isSystem = true),
        UiFeedGroup(id = "special", title = "特别关注", isSystem = true),
        UiFeedGroup(id = "tech", title = "科技数码", isSystem = false),
        UiFeedGroup(id = "super_topic", title = "我的超话", isSystem = true),
    )

    private val samplePosts = listOf(
        UiPost(
            id = "1001",
            author = UiUser(id = "u1", screenName = "Rippo观察", verified = true),
            text = "今日份纯净关注时间线：无广告、无推广卡片，一屏展示更多有效信息。#Rippo 客户端# @Rippo开发组",
            createdAt = "5分钟前",
            source = "Android客户端",
            media = listOf(
                UiMedia(
                    id = "m1",
                    type = UiMediaType.IMAGE,
                    thumbnailUrl = "https://example.invalid/thumb1.jpg",
                    originalUrl = "https://example.invalid/orig1.jpg",
                ),
                UiMedia(
                    id = "m2",
                    type = UiMediaType.LIVE_PHOTO,
                    thumbnailUrl = "https://example.invalid/thumb2.jpg",
                    originalUrl = "https://example.invalid/orig2.jpg",
                ),
            ),
            repostsCount = 12,
            commentsCount = 48,
            likesCount = 256,
        ),
        UiPost(
            id = "1002",
            author = UiUser(id = "u2", screenName = "轻量排版实验室"),
            text = "转发支持三档信息密度与纯黑 AMOLED 护眼模式，单手刷博更顺滑。",
            createdAt = "18分钟前",
            source = "网页版",
            retweetedPost = UiPost(
                id = "1000",
                author = UiUser(id = "u3", screenName = "极简设计志"),
                text = "好设计靠精确留白与清晰层级，不靠重度实时模糊。",
                createdAt = "1小时前",
                source = "移动版",
                repostsCount = 5,
                commentsCount = 9,
                likesCount = 87,
            ),
            repostsCount = 4,
            commentsCount = 11,
            likesCount = 63,
        ),
    )

    override suspend fun getGroups(): List<UiFeedGroup> = groups

    override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> {
        return when (groupId) {
            "special" -> samplePosts.take(1)
            "tech" -> samplePosts.drop(1)
            else -> samplePosts
        }
    }
}
