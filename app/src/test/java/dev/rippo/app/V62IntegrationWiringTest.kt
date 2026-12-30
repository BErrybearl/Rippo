package dev.rippo.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.ChatConversationSummary
import dev.rippo.app.data.api.CookieHeaderInterceptor
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.prefs.DataStoreRippoPreferencesRepository
import dev.rippo.app.data.local.prefs.RippoPreferenceKeys
import dev.rippo.app.data.local.prefs.toRippoPreferences
import dev.rippo.app.data.local.prefs.writeRippoPreferencesState
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MessageCallbacks
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageCategoryScreen
import dev.rippo.app.ui.message.MessageUiState
import dev.rippo.app.ui.navigation.WeiboPostInteractionGateway
import dev.rippo.app.ui.navigation.toDirectMessageConversation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V62IntegrationWiringTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun newP2PreferencesDefaultFalseAndRoundTripThroughDataStore() = runTest {
        val defaults = RippoPreferencesState()
        assertFalse(defaults.disableVideoAutoRotate)
        assertFalse(defaults.hideMediaTopBarByDefault)
        assertFalse(defaults.dualCapsuleTopBar)

        val prefsFile = File(tempFolder.root, "v62_prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { prefsFile },
        )
        val repo = DataStoreRippoPreferencesRepository(dataStore)

        repo.setDisableVideoAutoRotate(true)
        repo.setHideMediaTopBarByDefault(true)
        repo.setDualCapsuleTopBar(true)

        val loaded = repo.preferencesFlow.first().state
        assertTrue(loaded.disableVideoAutoRotate)
        assertTrue(loaded.hideMediaTopBarByDefault)
        assertTrue(loaded.dualCapsuleTopBar)

        val rawPrefs = dataStore.data.first()
        assertEquals(true, rawPrefs[RippoPreferenceKeys.DISABLE_VIDEO_AUTO_ROTATE])
        assertEquals(true, rawPrefs[RippoPreferenceKeys.HIDE_MEDIA_TOP_BAR_BY_DEFAULT])
        assertEquals(true, rawPrefs[RippoPreferenceKeys.DUAL_CAPSULE_TOP_BAR])

        val rewritten = androidx.datastore.preferences.core.mutablePreferencesOf()
        rewritten.writeRippoPreferencesState(loaded)
        val roundTripped = rewritten.toRippoPreferences().state
        assertTrue(roundTripped.disableVideoAutoRotate)
        assertTrue(roundTripped.hideMediaTopBarByDefault)
        assertTrue(roundTripped.dualCapsuleTopBar)
    }

    @Test
    fun apiWeiboComIsInExactOfficialAllowlists() {
        assertTrue("api.weibo.com" in SecureCookieStore.OFFICIAL_API_HOSTS)
        assertTrue("api.weibo.com" in CookieHeaderInterceptor.OFFICIAL_API_HOSTS)
        assertTrue(CookieHeaderInterceptor.isAllowedWeiboHost("api.weibo.com"))
        assertFalse(CookieHeaderInterceptor.isAllowedWeiboHost("open.weibo.com"))
    }

    @Test
    fun toDirectMessageConversationPreservesIsGroupAndAvatarUrl() {
        val groupSummary = ChatConversationSummary(
            id = "498765432109876543",
            user = RippoUser(
                id = "498765432109876543",
                screenName = "示例粉丝群",
                avatarUrl = "https://tvax2.sinaimg.cn/crop.0.0.100.100.180/group.jpg",
                verified = false,
            ),
            lastMessage = "晚上开黑",
            updatedAt = "2026-12-29 09:00",
            unreadCount = 3,
            isPinned = true,
            isGroup = true,
        )

        val dm = groupSummary.toDirectMessageConversation()
        assertEquals("498765432109876543", dm.id)
        assertTrue(dm.isGroup)
        assertTrue(dm.isPinned)
        assertEquals(3, dm.unreadCount)
        assertEquals(
            "https://tvax2.sinaimg.cn/crop.0.0.100.100.180/group.jpg",
            dm.peer.avatarUrl,
        )
    }

    @Test
    fun weiboPostInteractionGatewayForwardsCommentLikeAndFetchPost() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"ok":1}""")
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{
                            "ok":1,
                            "data":{
                                "idstr":"501234567890",
                                "text":"原始微博正文",
                                "created_at":"Tue Dec 29 09:00:00 +0800 2026",
                                "user":{"idstr":"10001","screen_name":"作者甲","profile_image_url":"https://tvax1.sinaimg.cn/u.jpg"}
                            }
                        }"""
                    )
            )
            val base = server.url("/").toString().trimEnd('/')
            val api = WeiboActionApi(
                httpClient = OkHttpClient(),
                mobileBaseUrl = base,
                webBaseUrl = base,
                xsrfProvider = { "tok123" },
                webXsrfProvider = { "tok123" },
            )
            val gateway = WeiboPostInteractionGateway(api)

            val liked = gateway.setCommentLiked(commentId = "c_999", liked = true)
            assertTrue(liked)
            val likeReq = server.takeRequest()
            assertEquals("POST", likeReq.method)
            assertTrue(likeReq.path!!.contains("setLike"))

            val post = gateway.fetchPost("501234567890")
            assertNotNull(post)
            assertEquals("501234567890", post!!.id)
            assertEquals("原始微博正文", post.text)
            assertEquals("作者甲", post.author.screenName)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun messageCategoryScreenForwardsLikeAndCommentClicksWithPostAndCommentIds() {
        var clickedLike: LikeMessageItem? = null
        val likeItem = LikeMessageItem(
            id = "like-1",
            sender = RippoUser(id = "u1", screenName = "小明"),
            targetExcerpt = "被赞的原微博",
            timeText = "刚刚",
            postId = "500001",
            commentId = "c-10",
        )
        val state = MessageUiState(likes = listOf(likeItem))

        composeRule.setContent {
            RippoTheme {
                MessageCategoryScreen(
                    category = MessageCategory.LIKES,
                    state = state,
                    callbacks = MessageCallbacks(
                        onLikeClick = { clickedLike = it },
                    ),
                )
            }
        }
        composeRule.onNodeWithTag("message_like_like-1").performClick()
        assertEquals("500001", clickedLike?.postId)
        assertEquals("c-10", clickedLike?.commentId)
    }

    @Test
    fun messageCategoryCommentsForwardsClickWithPostAndCommentIds() {
        var clickedComment: CommentMessageItem? = null
        val commentItem = CommentMessageItem(
            id = "cmt-1",
            sender = RippoUser(id = "u2", screenName = "小红"),
            commentText = "说得好",
            targetExcerpt = "被评的原微博",
            timeText = "1分钟前",
            postId = "500002",
            commentId = "c-20",
        )

        composeRule.setContent {
            RippoTheme {
                MessageCategoryScreen(
                    category = MessageCategory.COMMENTS,
                    state = MessageUiState(comments = listOf(commentItem)),
                    callbacks = MessageCallbacks(
                        onCommentClick = { clickedComment = it },
                    ),
                )
            }
        }
        composeRule.onNodeWithTag("message_comment_cmt-1").performClick()
        assertEquals("500002", clickedComment?.postId)
        assertEquals("c-20", clickedComment?.commentId)
    }
}
