package dev.rippo.app.data.repo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MutedUser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomStoreAdaptersTest {

    private lateinit var db: RippoDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun filterConfigRoundTripsThroughFilterRuleDao() = runTest {
        val store = RoomFilterConfigStore(db.filterRuleDao())
        val original = FilterConfig(
            hideAds = false,
            hideHotSearch = true,
            hideRecommendations = false,
            keywords = listOf(
                KeywordRule(
                    text = "spoiler",
                    scopes = setOf(FilterScope.POST, FilterScope.COMMENT),
                    enabled = true
                ),
                KeywordRule(
                    text = "legacy",
                    scopes = setOf(FilterScope.REPOST),
                    enabled = false
                )
            ),
            mutedUsers = listOf(
                MutedUser(uid = "u-1", name = "Alice", enabled = true),
                MutedUser(uid = "u-2", name = "Bob", enabled = false)
            ),
            mutedTopics = listOf("剧透", "旧话题"),
            mutedSources = listOf("BotClient", "OldTail")
        )

        store.replaceAll(original, nowMillis = 10_000L)

        assertEquals(original, store.configFlow.first())

        store.upsertKeyword(KeywordRule("new", setOf(FilterScope.COMMENT), enabled = true), 20_000L)
        store.deleteKeyword("legacy")
        val afterKeywordEdits = store.observe().first()
        assertEquals(listOf("new", "spoiler"), afterKeywordEdits.keywords.map { it.text })
        assertEquals(
            setOf(FilterScope.COMMENT),
            afterKeywordEdits.keywords.first { it.text == "new" }.scopes
        )
    }

    @Test
    fun readLaterToggleAddsAndRemovesDomainPost() = runTest {
        val store = RoomReadLaterStore(db.readLaterDao())
        val post = RippoPost(
            id = "post-1",
            author = RippoUser(id = "author-1", screenName = "Alice", avatarUrl = "avatar"),
            text = "Keep this post for later",
            createdAt = "2026-12-24T10:00:00+08:00"
        )

        assertFalse(store.isSaved("account-1", post.id))
        assertTrue(store.toggle(post, accountUid = "account-1", savedAtMillis = 1_000L))

        val saved = store.observe("account-1").first()
        assertEquals(1, saved.size)
        assertEquals(post.id, saved.single().id)
        assertEquals(post.author, saved.single().author)
        assertEquals(post.text, saved.single().text)
        assertEquals(post.createdAt, saved.single().createdAt)
        assertTrue(store.isSaved("account-1", post.id))

        assertFalse(store.toggle(post, accountUid = "account-1", savedAtMillis = 2_000L))
        assertTrue(store.observe("account-1").first().isEmpty())
        assertFalse(store.isSaved("account-1", post.id))
    }

    @Test
    fun browseHistoryRetentionPruneKeepsRecentEntries() = runTest {
        val store = RoomBrowseHistoryStore(db.browseHistoryDao())
        val dayMillis = 24L * 60L * 60L * 1000L
        val nowMillis = 100L * dayMillis
        val oldPost = samplePost("old-post", "Expired")
        val recentPost = samplePost("recent-post", "Kotlin Compose guide")

        store.record(oldPost, accountUid = "account-1", viewedAtMillis = nowMillis - 40L * dayMillis)
        store.record(recentPost, accountUid = "account-1", viewedAtMillis = nowMillis - 2L * dayMillis)

        val pruned = store.pruneExpired(retentionDays = 30, nowMillis = nowMillis)

        assertEquals(1, pruned)
        val remaining = store.observe("account-1").first()
        assertEquals(listOf(recentPost.id), remaining.map { it.post.id })
        assertEquals(nowMillis - 2L * dayMillis, remaining.single().viewedAtMillis)
        assertEquals(listOf(recentPost.id), store.search("account-1", "Compose").map { it.post.id })
    }

    @Test
    fun draftAutosaveReusesLatestDraftForSameTarget() = runTest {
        val store = RoomDraftStore(db.draftDao())

        val firstId = store.autosave(
            accountUid = "account-1",
            mode = DraftMode.COMMENT,
            text = "Initial reply",
            targetPostId = "post-42",
            imageUris = listOf("content://image/1"),
            visibility = "friends",
            updatedAtMillis = 1_000L
        )
        val secondId = store.autosave(
            accountUid = "account-1",
            mode = DraftMode.COMMENT,
            text = "Updated reply",
            targetPostId = "post-42",
            imageUris = listOf("content://image/1", "content://image/2"),
            visibility = "friends",
            updatedAtMillis = 2_000L
        )

        assertEquals(firstId, secondId)
        val drafts = store.observeByAccount("account-1").first()
        assertEquals(1, drafts.size)
        val latest = store.getLatestAutosave("account-1", DraftMode.COMMENT, "post-42")
        assertNotNull(latest)
        assertEquals("Updated reply", latest?.text)
        assertEquals(2, latest?.imageUris?.size)
        assertEquals("friends", latest?.visibility)
        assertEquals(2_000L, latest?.updatedAtMillis)

        assertTrue(store.delete(secondId))
        assertNull(store.get(secondId))
    }

    @Test
    fun accountSwitchLeavesExactlyOneActiveAndKeepsEncryptedReference() = runTest {
        val registry = RoomAccountRegistry(db.accountDao())

        registry.register(
            uid = "account-1",
            screenName = "Alice",
            encryptedTokenRef = "encrypted-ref:account-1",
            lastUsedAtMillis = 100L,
            isActive = true
        )
        registry.register(
            uid = "account-2",
            screenName = "Bob",
            encryptedTokenRef = "encrypted-ref:account-2",
            lastUsedAtMillis = 50L
        )

        assertEquals("account-1", registry.observeActive().first()?.uid)
        assertTrue(registry.switchTo("account-2", nowMillis = 500L))

        val accounts = registry.observeAll().first()
        assertEquals(listOf("account-2", "account-1"), accounts.map { it.uid })
        assertTrue(accounts.first { it.uid == "account-2" }.isActive)
        assertFalse(accounts.first { it.uid == "account-1" }.isActive)
        assertEquals(500L, accounts.first { it.uid == "account-2" }.lastUsedAtMillis)
        assertEquals("encrypted-ref:account-1", accounts.first { it.uid == "account-1" }.encryptedTokenRef)

        var rejected = false
        try {
            registry.updateEncryptedTokenRef("account-1", "SUB=plain-cookie")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
        assertEquals("encrypted-ref:account-1", registry.getByUid("account-1")?.encryptedTokenRef)
        assertFalse(registry.switchTo("missing-account", nowMillis = 900L))
    }

    @Test
    fun accountUpdateProfilePersistsCountsAndKeepsEncryptedRefAndFlags() = runTest {
        val registry = RoomAccountRegistry(db.accountDao())
        registry.register(
            uid = "u1",
            screenName = "Old Name",
            encryptedTokenRef = "encrypted-ref:u1",
            lastUsedAtMillis = 100L,
            isActive = true,
            followCount = 1L,
            followerCount = 2L
        )
        assertEquals(0L, registry.getByUid("u1")?.weiboCount)

        val updated = registry.updateProfile(
            uid = "u1",
            screenName = "Real Name",
            avatarUrl = "https://example.invalid/u1.jpg",
            followCount = 88L,
            followerCount = 777L,
            weiboCount = 999L
        )
        assertTrue(updated)
        val loaded = registry.getByUid("u1")!!
        assertEquals("Real Name", loaded.screenName)
        assertEquals("https://example.invalid/u1.jpg", loaded.avatarUrl)
        assertEquals(88L, loaded.followCount)
        assertEquals(777L, loaded.followerCount)
        assertEquals(999L, loaded.weiboCount)
        assertEquals("encrypted-ref:u1", loaded.encryptedTokenRef)
        assertTrue(loaded.isActive)
        assertEquals(100L, loaded.lastUsedAtMillis)
        assertFalse(registry.updateProfile("missing", "n", "", 0L, 0L, 0L))
    }

    private fun samplePost(id: String, text: String): RippoPost {
        return RippoPost(
            id = id,
            author = RippoUser(id = "author-$id", screenName = "Author"),
            text = text,
            createdAt = "2026-12-24"
        )
    }
}