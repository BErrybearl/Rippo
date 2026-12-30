package dev.rippo.app.data.repo

import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost

/**
 * 单页时间线返回结果，携带游标 `nextMaxId` 用于 `max_id` 分页。
 */
data class TimelinePage(
    val posts: List<RippoPost>,
    val nextMaxId: String? = null,
    val hasMore: Boolean = nextMaxId != null
)

/**
 * 微博时间线远端数据源契约，由 API 层实现。
 */
interface TimelineRemoteSource {
    suspend fun fetchFollowing(maxId: String? = null, count: Int = 20): TimelinePage
    suspend fun fetchGroups(): List<FeedGroup>
    suspend fun fetchGroupTimeline(groupId: String, maxId: String? = null, count: Int = 20): TimelinePage
}

/**
 * 四维内容过滤评估器契约，包装 `FilterConfig` 对单条微博的屏蔽判定。
 */
interface PostFilterEvaluator {
    fun shouldHide(post: RippoPost, config: FilterConfig): Boolean
}

/**
 * 按分组记录与读取上次阅读位置的本地存储契约，用于冷启动恢复与断点提示。
 */
interface ReadPositionStore {
    suspend fun saveLastReadPostId(groupId: String, postId: String)
    suspend fun getLastReadPostId(groupId: String): String?
    suspend fun clearLastReadPostId(groupId: String)
}

/**
 * 首页信息流展示条目：微博正文卡片、上次阅读位置分隔提示，以及刷新衔接/断档提示。
 */
sealed interface FeedItem {
    data class Post(val post: RippoPost) : FeedItem

    data class LastReadDivider(
        val groupId: String,
        val lastReadPostId: String,
        val label: String = DEFAULT_LABEL
    ) : FeedItem {
        companion object {
            const val DEFAULT_LABEL = "已刷到上次看过的位置"
        }
    }

    /**
     * 刷新后新旧内容衔接处的轻量「上次刷到这里」提示：点击可续看（滚动到旧内容首条）。
     * [anchorPostId] 为刷新前的旧顶部微博 id，提示条插在该帖之前。
     */
    data class RefreshBoundary(
        val groupId: String,
        val anchorPostId: String,
        val label: String = DEFAULT_LABEL
    ) : FeedItem {
        companion object {
            const val DEFAULT_LABEL = "上次刷到这里"
        }
    }

    /**
     * 刷新首屏与旧内容无重叠（存在未加载空档）时插入的补拉提示：点击触发有界补拉（最多 5 页）。
     * [anchorPostId] 与 [RefreshBoundary] 同义，同为刷新前的旧顶部微博 id。
     */
    data class GapPrompt(
        val groupId: String,
        val anchorPostId: String,
        val label: String = DEFAULT_LABEL
    ) : FeedItem {
        companion object {
            const val DEFAULT_LABEL = "中间仍有未加载微博 · 点此补齐"
        }
    }
}
