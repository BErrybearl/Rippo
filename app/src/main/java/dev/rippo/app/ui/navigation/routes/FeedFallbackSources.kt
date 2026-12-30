package dev.rippo.app.ui.navigation

import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.data.repo.FeedRepository as DomainFeedRepository
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.ui.viewmodel.FeedViewModel

/**
 * 无容器（预览/界面测试）路径的内存时间线源：把旧的 core [FeedRepository] 适配成
 * [TimelineRemoteSource]，让 [FeedViewModel] 与真实容器走同一条单订阅接线。
 * 旧接口用 `all` 表示全部关注，这里统一映射到 `following` 并给样本微博补上可排序的递减时间戳。
 */
internal class SampleTimelineRemoteSource(
    private val sampleRepository: FeedRepository,
) : TimelineRemoteSource {

    override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
        if (maxId != null) return TimelinePage(posts = emptyList(), nextMaxId = null, hasMore = false)
        return samplePage(sampleRepository.getTimeline(groupId = LEGACY_ALL_GROUP_ID))
    }

    override suspend fun fetchGroups(): List<FeedGroup> =
        sampleRepository.getGroups().map { group ->
            FeedGroup(
                id = mapGroupId(group.id),
                title = group.title,
                isSystem = group.isSystem,
            )
        }

    override suspend fun fetchGroupTimeline(
        groupId: String,
        maxId: String?,
        count: Int,
    ): TimelinePage {
        if (maxId != null) return TimelinePage(posts = emptyList(), nextMaxId = null, hasMore = false)
        val legacyGroupId = if (groupId == DomainFeedRepository.FOLLOWING_GROUP_ID) {
            LEGACY_ALL_GROUP_ID
        } else {
            groupId
        }
        return samplePage(sampleRepository.getTimeline(groupId = legacyGroupId))
    }

    private fun samplePage(posts: List<dev.rippo.app.core.model.UiPost>): TimelinePage =
        TimelinePage(
            posts = posts.mapIndexed { index, uiPost ->
                uiPost.toRippoPost().copy(createdAt = sampleTimestamp(index))
            },
            nextMaxId = null,
            hasMore = false,
        )

    private fun mapGroupId(groupId: String): String =
        if (groupId == LEGACY_ALL_GROUP_ID) DomainFeedRepository.FOLLOWING_GROUP_ID else groupId

    private fun sampleTimestamp(index: Int): String {
        val base = java.time.Instant.parse(SAMPLE_BASE_INSTANT)
        return base.minusSeconds(index * 60L).toString()
    }

    private companion object {
        const val LEGACY_ALL_GROUP_ID = "all"
        const val SAMPLE_BASE_INSTANT = "2026-12-24T12:00:00Z"
    }
}

internal class InMemoryReadPositionStore : ReadPositionStore {
    private val positions = mutableMapOf<String, String>()

    override suspend fun saveLastReadPostId(groupId: String, postId: String) {
        positions[groupId] = postId
    }

    override suspend fun getLastReadPostId(groupId: String): String? = positions[groupId]

    override suspend fun clearLastReadPostId(groupId: String) {
        positions.remove(groupId)
    }
}
