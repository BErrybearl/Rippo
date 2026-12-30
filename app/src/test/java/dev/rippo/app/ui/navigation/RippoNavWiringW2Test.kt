package dev.rippo.app.ui.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.OnlineException
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboApiException
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.data.repo.RippoDraft
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposeVisibility
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.feed.FEED_LIKE_FAILED_MESSAGE
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.viewmodel.FeedUiState
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * W2 接线单专属测试：媒体落点与错误 kind 纯函数、PostCard/FeedScreen 媒体回调携带
 * 正确列表（正文或转发原博）、详情页赞藏按钮回调、Shell 评论直达详情（Wave 6D）/ 转发进编辑页路由。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoNavWiringW2Test {

    @get:Rule
    val composeRule = createComposeRule()

    private fun author(id: String = "u1", name: String = "测试博主") =
        RippoUser(id = id, screenName = name)

    private fun media(id: String, type: MediaType) = RippoMedia(
        id = id,
        type = type,
        thumbnailUrl = "https://example.invalid/$id.jpg",
        originalUrl = "https://example.invalid/$id.orig",
    )

    private fun post(
        id: String = "p1",
        text: String = "正文",
        media: List<RippoMedia> = emptyList(),
        retweetedPost: RippoPost? = null,
    ) = RippoPost(
        id = id,
        author = author(),
        text = text,
        createdAt = "5分钟前",
        source = "微博",
        media = media,
        retweetedPost = retweetedPost,
    )

    private fun retweetOriginWithMedia(media: List<RippoMedia>): RippoPost = RippoPost(
        id = "origin1",
        author = author("u2", "原博主"),
        text = "原博正文",
        createdAt = "1小时前",
        media = media,
        repostsCount = 1,
        commentsCount = 2,
        likesCount = 3,
    )

    @Test
    fun resolveMediaOpenTarget_imageFiltersVideosAndRemapsIndex() {
        val post = post(
            media = listOf(
                media("i1", MediaType.IMAGE),
                media("v1", MediaType.VIDEO),
                media("i2", MediaType.GIF),
            ),
            retweetedPost = retweetOriginWithMedia(listOf(media("ri", MediaType.IMAGE))),
        )

        val target = resolveMediaOpenTarget(post, post.media, index = 2)

        assertNull(target.video)
        assertEquals(listOf("i1", "i2"), target.viewerList.map { it.id })
        assertEquals(1, target.viewerIndex)
        assertEquals(ImageViewerSource.FEED, target.source)
    }

    @Test
    fun resolveMediaOpenTarget_retweetOriginUsesRepostSourceWhenPrimaryMediaEmpty() {
        val origin = retweetOriginWithMedia(
            listOf(media("ri1", MediaType.IMAGE), media("ri2", MediaType.LIVE_PHOTO))
        )
        val post = post(media = emptyList(), retweetedPost = origin)

        val target = resolveMediaOpenTarget(post, origin.media, index = 1)

        assertNull(target.video)
        assertEquals(listOf("ri1", "ri2"), target.viewerList.map { it.id })
        assertEquals(1, target.viewerIndex)
        assertEquals(ImageViewerSource.REPOST, target.source)
    }

    @Test
    fun resolveMediaOpenTarget_videoReturnsVideoInsteadOfViewer() {
        val video = media("v1", MediaType.VIDEO)
        val post = post(media = listOf(media("i1", MediaType.IMAGE), video))

        val target = resolveMediaOpenTarget(post, post.media, index = 1)

        assertSame(video, target.video)
        assertEquals(ImageViewerSource.FEED, target.source)
    }

    @Test
    fun onlineFailureKindOf_usesFromThrowableMapping() {
        assertEquals(
            OnlineFailureKind.NEED_LOGIN,
            onlineFailureKindOf(OnlineException(OnlineFailureKind.NEED_LOGIN)),
        )
        assertEquals(
            OnlineFailureKind.SERVER,
            onlineFailureKindOf(WeiboApiException(httpStatus = 500, message = "err")),
        )
        assertEquals(
            OnlineFailureKind.OFFLINE,
            onlineFailureKindOf(IOException("socket closed")),
        )
        assertEquals(
            OnlineFailureKind.UNKNOWN,
            onlineFailureKindOf(IllegalStateException("no kind field")),
        )
    }

    @Test
    fun pageCardExternalUrl_trimsAndRejectsBlank() {
        assertNull(pageCardExternalUrl(""))
        assertNull(pageCardExternalUrl("   "))
        assertEquals("https://example.invalid/page", pageCardExternalUrl(" https://example.invalid/page "))
        assertEquals("http://example.invalid/a?x=1", pageCardExternalUrl("http://example.invalid/a?x=1"))
    }

    @Test
    fun pageCardExternalUrl_onlyAllowsCleanHttpAndHttps() {
        val rejected = listOf(
            "sinaweibo://weibo.com/ttarticle/p/show?id=1",
            "intent://weibo.com/#Intent;scheme=https;end",
            "file:///sdcard/a.html",
            "javascript:alert(1)",
            "tel:10086",
            "market://details?id=com.sina.weibo",
            "https://example.invalid\npath",
            "https://example.invalid/a b",
            "https://example.invalid\tpath",
            "java\u0000script:alert(1)",
            "https://example.invalid\\@evil.invalid",
            "https://",
            "ftp://example.invalid/file",
        )
        for (url in rejected) {
            assertNull("pageCardExternalUrl 应拒绝: $url", pageCardExternalUrl(url))
        }
        assertEquals(
            "HTTPS://example.invalid/path?u=1",
            pageCardExternalUrl("  HTTPS://example.invalid/path?u=1  "),
        )
    }

    @Test
    fun longTextLoaderOf_nullReturnsNullAndNonNullFetchesExtendEndpoint() = runBlocking {
        assertNull(longTextLoaderOf(null))

        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("").toString().trimEnd('/')
            val api = WeiboActionApi(
                httpClient = OkHttpClient(),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl,
            )
            val loader = longTextLoaderOf(api)
            assertNotNull(loader)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"ok":1,"data":{"longTextContent":"合成完整长文内容"}}"""),
            )
            val text = loader!!.invoke("post-long-1")

            assertEquals("合成完整长文内容", text)
            val request = server.takeRequest(5, TimeUnit.SECONDS)
            assertNotNull(request)
            assertEquals("/statuses/extend", request!!.path?.substringBefore('?'))
            assertEquals("post-long-1", request.requestUrl?.queryParameter("id"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun draftToComposeMapping_coversModesVisibilityAndInitialState() {
        assertEquals(ComposeMode.NEW_POST, draftModeToComposeMode(DraftMode.POST))
        assertEquals(ComposeMode.REPOST, draftModeToComposeMode(DraftMode.REPOST))
        assertEquals(ComposeMode.COMMENT, draftModeToComposeMode(DraftMode.COMMENT))
        assertEquals(ComposeVisibility.PUBLIC, draftVisibilityToComposeVisibility("public"))
        assertEquals(ComposeVisibility.FRIENDS, draftVisibilityToComposeVisibility("friends"))
        assertEquals(ComposeVisibility.SELF, draftVisibilityToComposeVisibility("SELF"))
        assertEquals(ComposeVisibility.PUBLIC, draftVisibilityToComposeVisibility("unknown"))

        val origin = post(id = "target-1", text = "原博摘要")
        val draft = RippoDraft(
            id = 7L,
            accountUid = "u1",
            mode = DraftMode.COMMENT,
            targetPostId = "target-1",
            text = "草稿正文",
            imageUris = listOf("content://img/1", "content://img/2"),
            visibility = "self",
            updatedAtMillis = 100L,
        )
        val withDraft = composeDraftInitialState(ComposeMode.NEW_POST, null, draft)
        assertEquals(ComposeMode.COMMENT, withDraft.mode)
        assertEquals("草稿正文", withDraft.text)
        assertEquals(ComposeVisibility.SELF, withDraft.visibility)
        assertEquals(listOf("content://img/1", "content://img/2"), withDraft.selectedMedia.map { it.id })
        assertEquals("target-1", composeTargetPostIdFor(null, draft))
        assertEquals("target-1", composeTargetPostIdFor(origin, draft))

        val fresh = composeDraftInitialState(ComposeMode.NEW_POST, null, null)
        assertEquals(ComposeMode.NEW_POST, fresh.mode)
        assertEquals("", fresh.text)
        assertEquals(ComposeVisibility.PUBLIC, fresh.visibility)
        val repost = composeDraftInitialState(ComposeMode.REPOST, origin, null)
        assertEquals(ComposeMode.REPOST, repost.mode)
        assertEquals("@${origin.author.screenName}: 原博摘要", repost.targetPreview)
    }

    @Test
    fun mentionTopicAndDraftAccountHelpers_normalizeInputs() {
        assertEquals("Alice", cleanMentionScreenNameForRoute("  @Alice  "))
        assertEquals("Bob", cleanMentionScreenNameForRoute("Bob"))
        assertEquals("", cleanMentionScreenNameForRoute("@"))
        assertEquals("Rippo", cleanTopicNameForRoute("#Rippo#"))
        assertEquals("Rippo", cleanTopicNameForRoute("Rippo"))
        assertEquals("旅行", cleanTopicNameForRoute(" # 旅行 # "))

        assertEquals("u-cookie", draftsAccountUid("u-cookie", "u-profile"))
        assertEquals("u-profile", draftsAccountUid(" ", "u-profile"))
        assertEquals("u-profile", draftsAccountUid(null, "u-profile"))
        assertEquals("guest", draftsAccountUid(null, ""))
    }

    @Test
    fun accountSwitchCallback_runsHeartbeatBeforeRefreshingFourTabs() = runBlocking {
        val events = mutableListOf<String>()
        runAfterAccountSwitched(
            refreshHeartbeat = { events += "heartbeat" },
            onFeedRefresh = { events += "feed" },
            onProfileRefresh = { events += "profile" },
            onDiscoverRefresh = { events += "discover" },
            onMessageRefresh = { events += "message" },
        )
        assertEquals(listOf("heartbeat", "feed", "profile", "discover", "message"), events)
    }

    @Test
    fun postCard_retweetVideoCallbackCarriesOriginListAndIndex() {
        val origin = retweetOriginWithMedia(listOf(media("rv1", MediaType.VIDEO)))
        val retweet = post(id = "rt1", text = "转发视频", retweetedPost = origin)

        var clickedListIds: List<String>? = null
        var clickedIndex = -1
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = retweet,
                    onMediaClick = { list, index ->
                        clickedListIds = list.map { it.id }
                        clickedIndex = index
                    },
                )
            }
        }

        composeRule.onNodeWithContentDescription("视频", useUnmergedTree = true)
            .performTouchInput { click() }
        composeRule.waitForIdle()

        assertEquals(listOf("rv1"), clickedListIds)
        assertEquals(0, clickedIndex)
    }

    @Test
    fun feedScreen_retweetVideoCallbackCarriesOriginListAndIndex() {
        val origin = retweetOriginWithMedia(listOf(media("rv2", MediaType.VIDEO)))
        val retweet = post(id = "rt2", text = "转发视频", retweetedPost = origin)
        val state = FeedUiState(
            groups = listOf(FeedGroup(id = "following", title = "全部关注", isSystem = true)),
            selectedGroupId = "following",
            items = listOf(FeedItem.Post(retweet)),
        )

        var clickedPostId: String? = null
        var clickedListIds: List<String>? = null
        var clickedIndex = -1
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state,
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onMediaClick = { clickedPost, list, index ->
                        clickedPostId = clickedPost.id
                        clickedListIds = list.map { it.id }
                        clickedIndex = index
                    },
                )
            }
        }

        composeRule.onNodeWithContentDescription("视频", useUnmergedTree = true)
            .performTouchInput { click() }
        composeRule.waitForIdle()

        assertEquals("rt2", clickedPostId)
        assertEquals(listOf("rv2"), clickedListIds)
        assertEquals(0, clickedIndex)
    }

    @Test
    fun feedScreen_likeAndFavoriteTwicePassCurrentEffectiveSnapshot() {
        val state = FeedUiState(
            groups = listOf(FeedGroup(id = "following", title = "全部关注", isSystem = true)),
            selectedGroupId = "following",
            items = listOf(FeedItem.Post(post(id = "tw1"))),
        )
        val likeTargets = mutableListOf<Boolean>()
        val favoriteTargets = mutableListOf<Boolean>()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state,
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onLikeClick = { post, onResult ->
                        likeTargets += !post.isLiked
                        onResult(true)
                    },
                    onBookmarkClick = { post, onResult ->
                        favoriteTargets += !post.isFavorited
                        onResult(true)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("action_like_tw1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_like_tw1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_bookmark_tw1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_bookmark_tw1").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(true, false), likeTargets)
        assertEquals(listOf(true, false), favoriteTargets)
    }

    @Test
    fun mainShell_likeWithoutContainerReportsFailureAndRollsBackCount() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = SinglePostRepository(
                        UiPost(
                            id = "lf1",
                            author = UiUser(id = "u1", screenName = "测试博主"),
                            text = "验证失败回滚",
                            createdAt = "5分钟前",
                            likesCount = 56,
                        )
                    )
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("action_like_lf1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_lf1").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("56").assertIsDisplayed()
        assertEquals(FEED_LIKE_FAILED_MESSAGE, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun detailTopBar_likeAndFavoriteButtonsInvokeCallbacks() {
        var likeCalls = 0
        var favoriteCalls = 0
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = post(id = "d1")),
                    callbacks = PostDetailCallbacks(
                        onToggleLike = { likeCalls += 1 },
                        onToggleFavorite = { favoriteCalls += 1 },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("detail_like_toggle").performClick()
        composeRule.onNodeWithTag("detail_favorite_toggle").performClick()

        assertEquals(1, likeCalls)
        assertEquals(1, favoriteCalls)
    }

    @Test
    fun mainShell_commentOpensDetailComments_andRepostOpensComposeInRepostMode() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = SinglePostRepository(
                        UiPost(
                            id = "n1",
                            author = UiUser(id = "u1", screenName = "测试博主"),
                            text = "用于路由验证的一条短微博",
                            createdAt = "5分钟前",
                        )
                    )
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("action_comment_n1").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("action_comment_n1").performClick()
        composeRule.waitForIdle()
        // V5 Wave 6D：卡片评论图标直达正文页评论区，不再进入评论编辑页。
        composeRule.onNodeWithTag("detail_quick_comment_input").assertIsDisplayed()
        composeRule.onNodeWithText("发表评论").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("action_repost_n1").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("action_repost_n1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("转发微博").assertIsDisplayed()
    }

    @Test
    fun mainShell_retweetVideoClickOpensVideoPlayerFromOriginList() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = SinglePostRepository(
                        UiPost(
                            id = "rv1",
                            author = UiUser(id = "u1", screenName = "转发者"),
                            text = "转发原博视频",
                            createdAt = "5分钟前",
                            retweetedPost = UiPost(
                                id = "ro1",
                                author = UiUser(id = "u2", screenName = "原博主"),
                                text = "原博视频正文",
                                createdAt = "1小时前",
                                media = listOf(
                                    UiMedia(
                                        id = "v1",
                                        type = UiMediaType.VIDEO,
                                        thumbnailUrl = "https://example.invalid/v1.jpg",
                                        originalUrl = "https://example.invalid/v1.mp4",
                                    )
                                ),
                            ),
                        )
                    )
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithContentDescription("视频", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("视频", useUnmergedTree = true)
            .performTouchInput { click() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("video_player_root").assertExists()
    }

    private class SinglePostRepository(private val post: UiPost) : FeedRepository {
        override suspend fun getGroups(): List<UiFeedGroup> =
            listOf(UiFeedGroup(id = "all", title = "全部关注", isSystem = true))

        override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> =
            listOf(post)
    }
}
