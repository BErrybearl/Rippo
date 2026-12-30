package dev.rippo.app.ui.viewmodel

import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.data.api.NotificationItem
import dev.rippo.app.data.api.OnlineException
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.ui.compose.ComposeDraft
import dev.rippo.app.ui.compose.ComposeMediaItem
import dev.rippo.app.ui.compose.ComposeVisibility
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.DirectMessageConversation
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MentionMessageItem
import dev.rippo.app.ui.message.MessageTab
import dev.rippo.app.ui.navigation.WeiboMessageDataSource
import dev.rippo.app.ui.navigation.toCommentMessageItem
import dev.rippo.app.ui.navigation.toLikeMessageItem
import dev.rippo.app.ui.navigation.toMentionMessageItem
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.BrowseHistoryItem
import dev.rippo.app.ui.profile.ReadLaterItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ExtraViewModelsTest {
    @Test
    fun discoverFiltersHotSearchesAndChecksInOptimistically() = runTest {
        val dataSource = FakeDiscoverDataSource().apply {
            hotSearches = listOf(
                HotSearchItem(rank = 1, title = "普通热搜", heatText = "100"),
                HotSearchItem(rank = 2, title = "推广热搜", isPromoted = true)
            )
            superTopics = listOf(
                SuperTopicItem(id = "topic-1", name = "旅行", level = 3),
                SuperTopicItem(id = "topic-2", name = "摄影", isCheckedIn = true)
            )
        }
        val viewModel = DiscoverViewModel(dataSource, coroutineScope = this)
        runCurrent()

        viewModel.updateSearchQuery("  新能源  ")
        viewModel.submitSearch()
        assertEquals("新能源", viewModel.uiState.value.searchQuery)

        viewModel.setHidePromoted(true)
        assertEquals(listOf("普通热搜"), viewModel.uiState.value.hotSearches.map { it.title })

        viewModel.setHideHotSearch(true)
        assertTrue(viewModel.uiState.value.hotSearches.isEmpty())
        assertTrue(viewModel.hideHotSearch.value)
        // W5A-3：uiState.hideHotSearch 与 StateFlow 同步，DiscoverScreen 才能渲染「已隐藏热搜板块」。
        assertTrue(viewModel.uiState.value.hideHotSearch)

        viewModel.setHideHotSearch(false)
        assertEquals(listOf("普通热搜"), viewModel.uiState.value.hotSearches.map { it.title })
        assertFalse(viewModel.uiState.value.hideHotSearch)
        viewModel.setHidePromoted(false)
        assertEquals(2, viewModel.uiState.value.hotSearches.size)

        val failedCheckIn = dataSource.expectCheckIn()
        viewModel.checkInSuperTopic("topic-1")
        assertTrue(viewModel.uiState.value.superTopics.first { it.id == "topic-1" }.isCheckedIn)
        runCurrent()
        failedCheckIn.completeExceptionally(IllegalStateException("网络失败"))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.superTopics.first { it.id == "topic-1" }.isCheckedIn)
        assertEquals("网络失败", viewModel.errorMessage.value)

        val successfulCheckIn = dataSource.expectCheckIn()
        viewModel.checkInSuperTopic("topic-1")
        assertTrue(viewModel.uiState.value.superTopics.first { it.id == "topic-1" }.isCheckedIn)
        runCurrent()
        successfulCheckIn.complete(Unit)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.superTopics.first { it.id == "topic-1" }.isCheckedIn)
        assertNull(viewModel.errorMessage.value)
        assertEquals(listOf("topic-1", "topic-1"), dataSource.checkInCalls)
    }

    @Test
    fun discoverRefreshKeepsHideHotSearchInUiState() = runTest {
        val dataSource = FakeDiscoverDataSource().apply {
            hotSearches = listOf(HotSearchItem(rank = 1, title = "普通热搜", heatText = "100"))
        }
        val viewModel = DiscoverViewModel(dataSource, coroutineScope = this)
        runCurrent()

        viewModel.setHideHotSearch(true)
        viewModel.refresh()
        runCurrent()
        assertTrue(viewModel.uiState.value.hideHotSearch)
        assertTrue(viewModel.uiState.value.hotSearches.isEmpty())

        viewModel.setHideHotSearch(false)
        viewModel.refresh()
        runCurrent()
        assertFalse(viewModel.uiState.value.hideHotSearch)
        assertEquals(1, viewModel.uiState.value.hotSearches.size)
    }

    @Test
    fun messageSwitchesTabsKeepsCountsAndRefreshesSelectedTab() = runTest {
        val dataSource = FakeMessageDataSource().apply {
            snapshot = MessageSnapshot(
                conversations = listOf(
                    DirectMessageConversation(
                        id = "dm-1",
                        peer = user("peer-1", "朋友甲"),
                        lastMessage = "你好",
                        timeText = "刚刚",
                        unreadCount = 2
                    )
                ),
                mentions = listOf(
                    MentionMessageItem("mention-1", user("a", "甲"), "提到了你", "1 分钟前", "post-1")
                ),
                comments = listOf(
                    CommentMessageItem("comment-1", user("b", "乙"), "写得不错", "原文", "2 分钟前", "post-2")
                ),
                likes = listOf(
                    LikeMessageItem("like-1", user("c", "丙"), "原文", "3 分钟前", "post-3")
                ),
                unreadCounts = MessageUnreadCounts(
                    directMessages = 2,
                    mentions = 1,
                    comments = 3,
                    likes = 4
                )
            )
        }
        val viewModel = MessageViewModel(dataSource, coroutineScope = this)
        runCurrent()

        assertEquals(MessageTab.DM, viewModel.uiState.value.selectedTab)
        assertEquals(1, viewModel.uiState.value.conversations.size)
        assertEquals(10, viewModel.unreadCounts.value.total)
        assertEquals(3, viewModel.unreadCounts.value.countFor(MessageTab.COMMENTS))

        viewModel.selectTab(MessageTab.COMMENTS)
        dataSource.snapshot = MessageSnapshot(
            comments = listOf(
                CommentMessageItem("comment-2", user("d", "丁"), "新评论", "新原文", "刚刚", "post-4")
            ),
            unreadCounts = MessageUnreadCounts(comments = 1)
        )
        val refreshGate = CompletableDeferred<Unit>()
        dataSource.gate = refreshGate

        viewModel.refresh()
        assertTrue(viewModel.isRefreshing.value)
        runCurrent()
        assertEquals(MessageTab.COMMENTS, viewModel.uiState.value.selectedTab)

        refreshGate.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.isRefreshing.value)
        assertEquals(listOf("comment-2"), viewModel.uiState.value.comments.map { it.id })
        assertEquals(1, viewModel.unreadCounts.value.comments)

        dataSource.failure = IllegalStateException("刷新失败")
        viewModel.refresh()
        advanceUntilIdle()
        assertEquals("刷新失败", viewModel.errorMessage.value)
        assertEquals(listOf("comment-2"), viewModel.uiState.value.comments.map { it.id })
    }

    @Test
    fun messageRefreshMapsFailureKindAndClearsOnRetrySuccess() = runTest {
        val dataSource = FakeMessageDataSource().apply {
            failure = IOException("网络断开")
        }
        val viewModel = MessageViewModel(dataSource, coroutineScope = this)
        advanceUntilIdle()
        assertEquals(OnlineFailureKind.OFFLINE, viewModel.uiState.value.loadFailure)
        assertEquals("网络断开", viewModel.errorMessage.value)
        assertFalse(viewModel.isRefreshing.value)

        dataSource.failure = OnlineException(OnlineFailureKind.NEED_LOGIN)
        viewModel.refresh()
        assertNull(viewModel.uiState.value.loadFailure)
        advanceUntilIdle()
        assertEquals(OnlineFailureKind.NEED_LOGIN, viewModel.uiState.value.loadFailure)
        assertEquals(OnlineFailureKind.NEED_LOGIN.userMessage, viewModel.errorMessage.value)

        dataSource.snapshot = MessageSnapshot(
            mentions = listOf(
                MentionMessageItem(
                    id = "mention-9",
                    sender = user("sender-9", "甲"),
                    excerpt = "提到了你",
                    timeText = "刚刚",
                    postId = "post-9",
                    isUnread = true
                )
            )
        )
        viewModel.refresh()
        assertNull(viewModel.uiState.value.loadFailure)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.loadFailure)
        assertNull(viewModel.errorMessage.value)
        assertEquals(listOf("mention-9"), viewModel.uiState.value.mentions.map { it.id })
        assertTrue(viewModel.uiState.value.mentions.single().isUnread)
    }

    @Test
    fun weiboMessageDataSourcePropagatesHttpFailureToLoadFailure() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val cookieStore = SecureCookieStore(
                MessageTestKeyValueStorage(),
                MessageTestPassthroughCipher()
            )
            cookieStore.saveEntries(
                "u1",
                listOf(CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/"))
            )
            val baseUrl = server.url("").toString().trimEnd('/')
            val actionApi = WeiboActionApi(
                httpClient = OkHttpClient(),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl
            )
            val dataSource = WeiboMessageDataSource(actionApi, cookieStore)
            // 确定性按路径分发：三路通知恒 500，聊天列表（/message/msglist）恒 200 空列表——既证明聊天成功
            // 不掩盖通知全失败，也避免并发先到者抢走唯一 enqueue 响应导致 flaky。
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path.orEmpty().substringBefore('?').endsWith("/message/msglist")) {
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"ok":1,"data":[]}""")
                    } else {
                        MockResponse().setResponseCode(500).setBody("server error")
                    }
            }

            val viewModel = MessageViewModel(dataSource, coroutineScope = this)
            val failed = withTimeout(5_000) {
                viewModel.uiState.first { it.loadFailure != null }
            }
            assertEquals(OnlineFailureKind.SERVER, failed.loadFailure)
            assertTrue(viewModel.errorMessage.value.orEmpty().contains("HTTP 500"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun notificationMappingCarriesUnreadFlag() {
        val sender = user("sender-1", "博主")
        val mention = NotificationItem(
            id = "m-1",
            sender = sender,
            text = "提到了你",
            targetExcerpt = "原文",
            createdAt = "1 分钟前",
            postId = "p-1",
            unread = true
        ).toMentionMessageItem()
        assertTrue(mention.isUnread)
        assertEquals("m-1", mention.id)
        assertEquals(sender, mention.sender)
        assertEquals("提到了你", mention.excerpt)
        assertEquals("1 分钟前", mention.timeText)
        assertEquals("p-1", mention.postId)

        val comment = NotificationItem(
            id = "c-1",
            sender = sender,
            text = "写得不错",
            targetExcerpt = "原微博",
            createdAt = "2 分钟前",
            postId = "p-2",
            unread = false
        ).toCommentMessageItem()
        assertFalse(comment.isUnread)
        assertEquals("c-1", comment.id)
        assertEquals(sender, comment.sender)
        assertEquals("写得不错", comment.commentText)
        assertEquals("原微博", comment.targetExcerpt)
        assertEquals("2 分钟前", comment.timeText)
        assertEquals("p-2", comment.postId)

        val like = NotificationItem(
            id = "l-1",
            sender = sender,
            text = "赞了你的微博",
            targetExcerpt = "",
            createdAt = "3 分钟前",
            postId = "p-3",
            unread = true
        ).toLikeMessageItem()
        assertTrue(like.isUnread)
        assertEquals("l-1", like.id)
        assertEquals(sender, like.sender)
        assertEquals("赞了你的微博", like.targetExcerpt)
        assertEquals("3 分钟前", like.timeText)
        assertEquals("p-3", like.postId)
    }

    @Test
    fun composeDebouncesDraftAndPublishesCurrentContent() = runTest {
        val draftStore = FakeComposeDraftStore()
        val publisher = FakeComposePublisher()
        val viewModel = ComposeViewModel(
            draftStore = draftStore,
            publisher = publisher,
            autosaveDelayMillis = 500L,
            coroutineScope = this
        )

        viewModel.updateText("早")
        advanceTimeBy(200)
        runCurrent()
        assertTrue(draftStore.drafts.isEmpty())

        viewModel.updateText("早安")
        advanceTimeBy(499)
        runCurrent()
        assertTrue(draftStore.drafts.isEmpty())
        advanceTimeBy(1)
        runCurrent()

        assertEquals(1, draftStore.drafts.size)
        assertEquals("早安", draftStore.drafts.single().text)
        assertFalse(viewModel.isDraftDirty.value)

        viewModel.insertMention("小明")
        assertEquals("早安@小明 ", viewModel.uiState.value.text)
        viewModel.insertTopic("旅行")
        assertEquals("早安@小明 #旅行# ", viewModel.uiState.value.text)

        viewModel.addMedia(ComposeMediaItem("media-1", "图片一"))
        viewModel.addMedia(ComposeMediaItem("media-1", "重复图片"))
        viewModel.addMedia(ComposeMediaItem("media-2", "图片二"))
        assertEquals(listOf("media-1", "media-2"), viewModel.uiState.value.selectedMedia.map { it.id })
        viewModel.removeMedia("media-1")
        viewModel.setVisibility(ComposeVisibility.FRIENDS)

        advanceTimeBy(500)
        runCurrent()
        assertEquals(2, draftStore.drafts.size)
        val latestDraft = draftStore.drafts.last()
        assertEquals("早安@小明 #旅行# ", latestDraft.text)
        assertEquals(1, latestDraft.mediaCount)
        assertEquals(ComposeVisibility.FRIENDS, latestDraft.visibility)

        val publishGate = CompletableDeferred<Unit>()
        publisher.gate = publishGate
        viewModel.submit()
        assertTrue(viewModel.uiState.value.isPublishing)
        assertEquals(ComposeSubmitStatus.Publishing, viewModel.submitStatus.value)
        runCurrent()

        assertEquals(1, publisher.submissions.size)
        val submission = publisher.submissions.single()
        assertEquals("早安@小明 #旅行# ", submission.text)
        assertEquals(listOf("media-2"), submission.media.map { it.id })
        assertEquals(ComposeVisibility.FRIENDS, submission.visibility)

        publishGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(ComposeSubmitStatus.Success, viewModel.submitStatus.value)
        assertFalse(viewModel.uiState.value.isPublishing)

        publisher.failure = IllegalStateException("发送失败")
        viewModel.submit()
        advanceUntilIdle()
        assertEquals(ComposeSubmitStatus.Failed("发送失败"), viewModel.submitStatus.value)
        assertFalse(viewModel.uiState.value.isPublishing)
    }

    @Test
    fun profileSwitchesAccountsAndUpdatesLocalLists() = runTest {
        val userA = user("u1", "甲")
        val userB = user("u2", "乙")
        val readLaterA = listOf(
            ReadLaterItem("post-1", "甲", "稍后阅读一", "今天"),
            ReadLaterItem("post-2", "甲", "稍后阅读二", "昨天")
        )
        val historyA = listOf(
            BrowseHistoryItem("post-3", "甲", "浏览记录一", "10:00"),
            BrowseHistoryItem("post-4", "甲", "浏览记录二", "09:00")
        )

        val dataSource = FakeProfileDataSource().apply {
            snapshots[null] = ProfileSnapshot(
                activeAccount = ProfileAccountDetails(userA, "简介甲", followingCount = 10),
                accounts = listOf(
                    AccountSummary("u1", "甲", isActive = true),
                    AccountSummary("u2", "乙", isActive = false)
                )
            )
            snapshots["u1"] = this.snapshots[null]!!
            snapshots["u2"] = ProfileSnapshot(
                activeAccount = ProfileAccountDetails(userB, "简介乙", followersCount = 20),
                accounts = listOf(
                    AccountSummary("u1", "甲", isActive = false),
                    AccountSummary("u2", "乙", isActive = true)
                )
            )
        }
        val localStore = FakeProfileLocalStore().apply {
            itemsByUid["u1"] = ProfileLocalItems(readLaterA, historyA)
            itemsByUid["u2"] = ProfileLocalItems(
                readLaterItems = listOf(ReadLaterItem("post-9", "乙", "乙的稍后阅读", "刚刚"))
            )
        }
        val viewModel = ProfileViewModel(dataSource, localStore, coroutineScope = this)
        runCurrent()

        assertEquals("u1", viewModel.uiState.value.currentUser.id)
        assertEquals("简介甲", viewModel.uiState.value.bio)
        assertEquals(readLaterA, viewModel.uiState.value.readLaterItems)
        assertEquals(historyA, viewModel.uiState.value.browseHistoryItems)
        assertEquals("u1", viewModel.uiState.value.accounts.single { it.isActive }.uid)

        val switchGate = CompletableDeferred<Unit>()
        dataSource.gate = switchGate
        viewModel.switchAccount("u2")
        assertEquals("u2", viewModel.switchingAccountUid.value)
        assertEquals("u2", viewModel.uiState.value.accounts.single { it.isActive }.uid)
        runCurrent()

        switchGate.complete(Unit)
        advanceUntilIdle()
        assertNull(viewModel.switchingAccountUid.value)
        assertEquals("u2", viewModel.uiState.value.currentUser.id)
        assertEquals("简介乙", viewModel.uiState.value.bio)
        assertEquals(listOf("post-9"), viewModel.uiState.value.readLaterItems.map { it.postId })
        assertTrue(viewModel.uiState.value.browseHistoryItems.isEmpty())

        viewModel.switchAccount("u1")
        advanceUntilIdle()
        assertEquals("u1", viewModel.uiState.value.currentUser.id)
        assertEquals(readLaterA, viewModel.uiState.value.readLaterItems)

        localStore.failNextSave = true
        viewModel.removeReadLater("post-1")
        assertFalse(viewModel.uiState.value.readLaterItems.any { it.postId == "post-1" })
        advanceUntilIdle()
        assertEquals(listOf("post-1", "post-2"), viewModel.uiState.value.readLaterItems.map { it.postId })
        assertNotNull(viewModel.errorMessage.value)

        viewModel.removeReadLater("post-1")
        advanceUntilIdle()
        assertEquals(listOf("post-2"), viewModel.uiState.value.readLaterItems.map { it.postId })
        assertEquals(listOf("post-2"), localStore.savedReadLater.last().second.map { it.postId })

        viewModel.clearBrowseHistory()
        assertTrue(viewModel.uiState.value.browseHistoryItems.isEmpty())
        advanceUntilIdle()
        assertTrue(localStore.savedHistory.last().second.isEmpty())
        assertTrue(localStore.itemsByUid.getValue("u1").browseHistoryItems.isEmpty())
    }
}

private fun user(id: String, name: String): RippoUser = RippoUser(id = id, screenName = name)

private class FakeDiscoverDataSource : DiscoverDataSource {
    var hotSearches: List<HotSearchItem> = emptyList()
    var superTopics: List<SuperTopicItem> = emptyList()
    val checkInCalls = mutableListOf<String>()
    private val checkInGates = mutableListOf<CompletableDeferred<Unit>>()

    fun expectCheckIn(): CompletableDeferred<Unit> {
        return CompletableDeferred<Unit>().also { checkInGates += it }
    }

    override suspend fun loadHotSearches(): List<HotSearchItem> = hotSearches

    override suspend fun loadSuperTopics(): List<SuperTopicItem> = superTopics

    override suspend fun checkInSuperTopic(topicId: String) {
        checkInCalls += topicId
        checkInGates.removeAt(0).await()
    }
}

private class FakeMessageDataSource : MessageDataSource {
    var snapshot: MessageSnapshot = MessageSnapshot()
    var gate: CompletableDeferred<Unit>? = null
    var failure: Throwable? = null

    override suspend fun load(): MessageSnapshot {
        gate?.let { pending ->
            gate = null
            pending.await()
        }
        failure?.let { error ->
            failure = null
            throw error
        }
        return snapshot
    }
}

private class FakeComposeDraftStore : ComposeDraftStore {
    val drafts = mutableListOf<ComposeDraft>()

    override suspend fun save(draft: ComposeDraft) {
        drafts += draft
    }
}

private class FakeComposePublisher : ComposePublisher {
    val submissions = mutableListOf<ComposeSubmission>()
    var gate: CompletableDeferred<Unit>? = null
    var failure: Throwable? = null

    override suspend fun publish(submission: ComposeSubmission) {
        submissions += submission
        gate?.let { pending ->
            gate = null
            pending.await()
        }
        failure?.let { error ->
            failure = null
            throw error
        }
    }
}

private class FakeProfileDataSource : ProfileDataSource {
    val snapshots = mutableMapOf<String?, ProfileSnapshot>()
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun loadAccount(accountUid: String?): ProfileSnapshot {
        gate?.let { pending ->
            gate = null
            pending.await()
        }
        return snapshots[accountUid] ?: error("没有账号 $accountUid 的测试数据")
    }
}

private class FakeProfileLocalStore : ProfileLocalStore {
    val itemsByUid = mutableMapOf<String, ProfileLocalItems>()
    val savedReadLater = mutableListOf<Pair<String, List<ReadLaterItem>>>()
    val savedHistory = mutableListOf<Pair<String, List<BrowseHistoryItem>>>()
    var failNextSave: Boolean = false

    override suspend fun loadItems(accountUid: String): ProfileLocalItems {
        return itemsByUid[accountUid] ?: ProfileLocalItems()
    }

    override suspend fun saveReadLater(accountUid: String, items: List<ReadLaterItem>) {
        failIfRequested()
        savedReadLater += accountUid to items.toList()
        val current = itemsByUid[accountUid] ?: ProfileLocalItems()
        itemsByUid[accountUid] = current.copy(readLaterItems = items.toList())
    }

    override suspend fun saveBrowseHistory(accountUid: String, items: List<BrowseHistoryItem>) {
        failIfRequested()
        savedHistory += accountUid to items.toList()
        val current = itemsByUid[accountUid] ?: ProfileLocalItems()
        itemsByUid[accountUid] = current.copy(browseHistoryItems = items.toList())
    }

    private fun failIfRequested() {
        if (failNextSave) {
            failNextSave = false
            throw IllegalStateException("本地保存失败")
        }
    }
}

private class MessageTestKeyValueStorage : KeyValueStorage {
    private val values = LinkedHashMap<String, String>()

    override fun getString(key: String): String? = values[key]

    override fun putString(key: String, value: String) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }

    override fun clear() {
        values.clear()
    }
}

private class MessageTestPassthroughCipher : CipherEngine {
    override fun encrypt(plain: ByteArray): ByteArray = plain

    override fun decrypt(cipher: ByteArray): ByteArray = cipher
}
