package dev.rippo.app.data.repo.datasource

import dev.rippo.app.data.repo.RoomBrowseHistoryStore
import dev.rippo.app.data.repo.RoomReadLaterStore
import dev.rippo.app.ui.profile.BrowseHistoryItem
import dev.rippo.app.ui.profile.ReadLaterItem
import dev.rippo.app.ui.viewmodel.ProfileLocalItems
import dev.rippo.app.ui.viewmodel.ProfileLocalStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.first

/** 我的页本地资料存储（原 `PlaceholderScreens.kt` 拆出，行为不变）：稍后再看与浏览历史。 */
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
