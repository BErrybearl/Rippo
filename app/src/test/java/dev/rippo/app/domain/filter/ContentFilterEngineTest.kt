package dev.rippo.app.domain.filter

import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MutedUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentFilterEngineTest {

    private val normalUser = RippoUser(id = "u1", screenName = "NormalUser")
    private val mutedAuthor = RippoUser(id = "u_muted", screenName = "SpamUser")

    private fun samplePost(
        id: String = "p1",
        author: RippoUser = normalUser,
        text: String = "Hello Rippo",
        source: String = "Android",
        isAd: Boolean = false,
        topics: List<String> = emptyList(),
        repost: RippoPost? = null
    ) = RippoPost(
        id = id,
        author = author,
        text = text,
        createdAt = "2026-12-24",
        source = source,
        retweetedPost = repost,
        isAdOrPromoted = isAd,
        topics = topics
    )

    @Test
    fun keywordRuleRespectsPostRepostCommentScopes() {
        val config = FilterConfig(
            hideAds = false,
            keywords = listOf(
                KeywordRule(text = "spoiler", scopes = setOf(FilterScope.POST)),
                KeywordRule(text = "giveaway", scopes = setOf(FilterScope.REPOST)),
                KeywordRule(text = "troll", scopes = setOf(FilterScope.COMMENT)),
                KeywordRule(text = "disabled_word", scopes = setOf(FilterScope.POST), enabled = false)
            )
        )
        val engine = ContentFilterEngine(config)

        // Post scope matches post text, not repost-only rule
        assertTrue(engine.shouldHidePost(samplePost(text = "Big SPOILER ahead")))
        assertFalse(engine.shouldHidePost(samplePost(text = "Join giveaway now")))

        // Repost scope matches retweetedPost text
        val withRepost = samplePost(
            text = "Check this out",
            repost = samplePost(id = "r1", text = "Huge Giveaway!")
        )
        assertTrue(engine.shouldHidePost(withRepost))

        // Disabled rule does not filter
        assertFalse(engine.shouldHidePost(samplePost(text = "Contains disabled_word")))

        // Comment scope matches comment, not post
        assertFalse(engine.shouldHidePost(samplePost(text = "Do not troll here")))
        val comment = RippoComment(
            id = "c1",
            author = normalUser,
            text = "You are a troll",
            createdAt = "2026-12-24"
        )
        assertTrue(engine.shouldHideComment(comment))
        assertFalse(engine.shouldHideComment(comment.copy(text = "Nice photo!")))
    }

    @Test
    fun mutedUsersTopicsSourcesAndAdsAreFiltered() {
        val config = FilterConfig(
            hideAds = true,
            keywords = emptyList(),
            mutedUsers = listOf(
                MutedUser(uid = "u_muted", name = "SpamUser", enabled = true),
                MutedUser(uid = "", name = "NameOnlyMuted", enabled = true)
            ),
            mutedTopics = listOf("#HotGossip#", "AdTopic"),
            mutedSources = listOf("MarketingBot")
        )
        val engine = ContentFilterEngine(config)

        val adPost = samplePost(id = "ad", isAd = true)
        val mutedByUid = samplePost(id = "m1", author = mutedAuthor)
        val mutedByName = samplePost(id = "m2", author = RippoUser(id = "u999", screenName = "nameonlymuted"))
        val mutedTopicInText = samplePost(id = "t1", text = "Breaking news #hotgossip# today")
        val mutedTopicInRepost = samplePost(
            id = "t2",
            repost = samplePost(id = "rt2", topics = listOf("AdTopic"))
        )
        val mutedSource = samplePost(id = "s1", source = "Auto MarketingBot Pro")
        val cleanPost = samplePost(id = "ok", text = "Quiet morning #RippoApp#", source = "Rippo Android")

        val kept = engine.filterPosts(
            listOf(adPost, mutedByUid, mutedByName, mutedTopicInText, mutedTopicInRepost, mutedSource, cleanPost)
        )
        assertEquals(listOf("ok"), kept.map { it.id })
    }

    @Test
    fun filterCommentsRecursivelyFiltersNestedSubComments() {
        val hiddenByKeyword = RippoComment(
            id = "c_keyword",
            author = normalUser,
            text = "You are a troll",
            createdAt = "2026-12-24"
        )
        val hiddenByUser = RippoComment(
            id = "c_user",
            author = mutedAuthor,
            text = "Normal reply",
            createdAt = "2026-12-24"
        )
        val hiddenByTopic = RippoComment(
            id = "c_topic",
            author = normalUser,
            text = "Join #HotGossip#",
            createdAt = "2026-12-24"
        )
        val nestedVisible = RippoComment(
            id = "c_nested",
            author = normalUser,
            text = "Visible nested reply",
            createdAt = "2026-12-24"
        )
        val cleanSubComment = RippoComment(
            id = "c_clean",
            author = normalUser,
            text = "Clean reply",
            createdAt = "2026-12-24",
            subComments = listOf(nestedVisible, hiddenByKeyword)
        )
        val parent = RippoComment(
            id = "c_parent",
            author = normalUser,
            text = "Parent comment",
            createdAt = "2026-12-24",
            subComments = listOf(cleanSubComment, hiddenByUser, hiddenByTopic)
        )

        val engine = ContentFilterEngine(
            FilterConfig(
                keywords = listOf(KeywordRule(text = "troll", scopes = setOf(FilterScope.COMMENT))),
                mutedUsers = listOf(MutedUser(uid = "u_muted", name = "SpamUser", enabled = true)),
                mutedTopics = listOf("#HotGossip#")
            )
        )

        val filtered = engine.filterComments(listOf(parent))

        assertEquals(1, filtered.size)
        assertEquals(listOf("c_clean"), filtered.single().subComments.map { it.id })
        assertEquals(listOf("c_nested"), filtered.single().subComments.single().subComments.map { it.id })
    }

    @Test
    fun adsVisibleWhenHideAdsIsFalse() {
        val engine = ContentFilterEngine(FilterConfig(hideAds = false))
        assertFalse(engine.shouldHidePost(samplePost(isAd = true)))
    }

    @Test
    fun hideRecommendationsFiltersByTitleTextOnPostAndRetweetedOrigin() {
        val engine = ContentFilterEngine(FilterConfig(hideAds = false, hideRecommendations = true))

        assertTrue(engine.shouldHidePost(samplePost(id = "rec1").copy(titleText = "为你推荐")))
        assertTrue(engine.shouldHidePost(samplePost(id = "rec2").copy(titleText = "热门")))
        assertTrue(
            engine.shouldHidePost(
                samplePost(id = "rec3", repost = samplePost(id = "r3").copy(titleText = "热门推荐"))
            )
        )
        assertFalse(engine.shouldHidePost(samplePost(id = "ok1").copy(titleText = "好友赞过")))
        assertFalse(engine.shouldHidePost(samplePost(id = "ok2")))

        val off = ContentFilterEngine(FilterConfig(hideAds = false, hideRecommendations = false))
        assertFalse(off.shouldHidePost(samplePost(id = "rec4").copy(titleText = "推荐")))
    }

    @Test
    fun hideRecommendationsIsIndependentFromHideAdsAndHideHotSearch() {
        // hideHotSearch 是发现页「隐藏热搜板块」开关，不参与 ContentFilterEngine 的微博过滤。
        val engine = ContentFilterEngine(
            FilterConfig(hideAds = false, hideHotSearch = true, hideRecommendations = false)
        )
        assertFalse(engine.shouldHidePost(samplePost(id = "p1").copy(titleText = "推荐")))
        assertFalse(engine.shouldHidePost(samplePost(id = "p2", isAd = true)))
    }
}
