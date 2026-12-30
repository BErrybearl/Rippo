package dev.rippo.app.data.repo.datasource

import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import dev.rippo.app.ui.viewmodel.DiscoverDataSource

/**
 * 发现页数据源（原 `PlaceholderScreens.kt` 拆出，行为不变）：
 * 真实微博热搜 / 超话接口与无网络兜底实现。
 */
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
