package dev.rippo.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.ChatMessage
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboApiException
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.message.ChatThreadScreen
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.DirectMessageConversation
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MessageCallbacks
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageCategoryScreen
import dev.rippo.app.ui.message.MessageScreen
import dev.rippo.app.ui.message.MessageUiState
import dev.rippo.app.ui.viewmodel.ChatThreadDataSource
import dev.rippo.app.ui.viewmodel.ChatThreadLoadState
import dev.rippo.app.ui.viewmodel.ChatThreadUiState
import dev.rippo.app.ui.viewmodel.ChatThreadViewModel
import dev.rippo.app.ui.viewmodel.DetailViewModel
import dev.rippo.app.ui.viewmodel.PostInteractionGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V62GroupChatAndCommentLikeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var client: WeiboActionApi
    private val testDispatcher = StandardTestDispatcher()
    private val mobileSt = "synthetic_mobile_st"
    private val webSt = "synthetic_web_st"

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("").toString().trimEnd('/')
        client = WeiboActionApi(
            httpClient = OkHttpClient(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
            apiBaseUrl = baseUrl,
            xsrfProvider = { mobileSt },
            webXsrfProvider = { webSt },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    // ---- Bug #1: Group chat detection, fetch, send, and UI ----

    @Test
    fun msglistDetectsGroupChatsAndPreservesExactGid() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": "dm-1",
                      "user": {"id": "1234567890", "screen_name": "普通好友", "profile_image_url": "http://tvax1.sinaimg.cn/a.jpg"},
                      "last_message": {"text": "你好", "created_at": "2026-12-28 09:00"},
                      "unread": 1
                    },
                    {
                      "gid": "4859123456789012345",
                      "user": {"id": "99887766", "screen_name": "伊利达雷投稿群"},
                      "last_message": {"text": "群消息1", "created_at": "2026-12-28 09:05"},
                      "unread": 2
                    },
                    {
                      "id": "g-flag",
                      "is_group": 1,
                      "group_name": "测试群A",
                      "last_message": {"text": "群消息2", "created_at": "2026-12-28 09:06"}
                    },
                    {
                      "id": "g-type",
                      "chat_type": "group",
                      "title": "测试群B",
                      "last_message": {"text": "群消息3", "created_at": "2026-12-28 09:07"}
                    },
                    {
                      "id": "g-numtype",
                      "type": 2,
                      "group": {"id": "4900000000000000002", "name": "测试群C", "avatar_large": "//tvax2.sinaimg.cn/group_c.jpg"},
                      "last_message": {"text": "群消息4", "created_at": "2026-12-28 09:08"}
                    },
                    {
                      "id": "5012345678901234567",
                      "user": {"id": "5012345678901234567", "screen_name": "长数字ID群"},
                      "last_message": {"text": "群消息5", "created_at": "2026-12-28 09:09"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val list = client.fetchChatList(page = 1)
        assertEquals(6, list.size)

        val dm = list[0]
        assertFalse(dm.isGroup)
        assertEquals("dm-1", dm.id)
        assertEquals("https://tvax1.sinaimg.cn/a.jpg", dm.user.avatarUrl)

        val g1 = list[1]
        assertTrue(g1.isGroup)
        assertEquals("4859123456789012345", g1.id)
        assertEquals("伊利达雷投稿群", g1.user.screenName)

        assertTrue(list[2].isGroup)
        assertEquals("测试群A", list[2].user.screenName)

        assertTrue(list[3].isGroup)
        assertEquals("测试群B", list[3].user.screenName)

        val g4 = list[4]
        assertTrue(g4.isGroup)
        assertEquals("4900000000000000002", g4.id)
        assertEquals("测试群C", g4.user.screenName)
        assertEquals("https://tvax2.sinaimg.cn/group_c.jpg", g4.user.avatarUrl)

        assertTrue(list[5].isGroup)
        assertEquals("5012345678901234567", list[5].id)
    }

    @Test
    fun fetchGroupChatMessagesParsesQueryMessagesWithRefererAndChronologicalOrder() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "messages": [
                    {
                      "id": "200",
                      "content": "<b>我发的消息</b>",
                      "time": 1735350100,
                      "from_uid": "uid_me",
                      "from_user": {
                        "id": "uid_me",
                        "screen_name": "我自己",
                        "profile_image_url": "http://tvax1.sinaimg.cn/me.jpg"
                      }
                    },
                    {
                      "id": "100",
                      "content": "群友发言",
                      "time": 1735350000,
                      "from_uid": "uid_other",
                      "from_user": {
                        "id": "uid_other",
                        "screen_name": "伊利达雷管理员",
                        "profile_image_url": " //tvax3.sinaimg.cn/admin.jpg "
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val messages = client.fetchChatMessages(
            uid = "4859123456789012345",
            maxId = "999",
            isGroup = true,
            myUid = "uid_me",
        )
        assertEquals(2, messages.size)
        // Ordered chronologically (oldest -> newest)
        assertEquals("100", messages[0].id)
        assertFalse(messages[0].fromMe)
        assertEquals("伊利达雷管理员", messages[0].senderName)
        assertEquals("https://tvax3.sinaimg.cn/admin.jpg", messages[0].senderAvatarUrl)
        assertEquals("群友发言", messages[0].text)

        assertEquals("200", messages[1].id)
        assertTrue(messages[1].fromMe)
        assertEquals("我自己", messages[1].senderName)
        assertEquals("我发的消息", messages[1].text)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/webim/groupchat/query_messages.json", req.requestUrl?.encodedPath)
        assertEquals("4859123456789012345", req.requestUrl?.queryParameter("id"))
        assertEquals("20", req.requestUrl?.queryParameter("count"))
        assertEquals("1", req.requestUrl?.queryParameter("convert_emoji"))
        assertEquals("1", req.requestUrl?.queryParameter("query_sender"))
        assertEquals("209678993", req.requestUrl?.queryParameter("source"))
        assertEquals("999", req.requestUrl?.queryParameter("max_mid"))
        assertEquals("https://api.weibo.com/chat/", req.getHeader("Referer"))
    }

    @Test
    fun fetchGroupChatMessagesMapsWebImErrorCodes() = runTest {
        server.enqueue(jsonResponse("""{"error":"expired","error_code":21315}"""))
        val error = runCatching { client.fetchGroupChatMessages("4859123456789012345") }.exceptionOrNull()
        assertTrue(error is WeiboApiException)
        assertEquals(OnlineFailureKind.NEED_LOGIN, (error as WeiboApiException).failureKind)

        server.enqueue(jsonResponse("""{"result":false}"""))
        val serverErr = runCatching { client.fetchGroupChatMessages("4859123456789012345") }.exceptionOrNull()
        assertTrue(serverErr is WeiboApiException)
        assertEquals(OnlineFailureKind.SERVER, (serverErr as WeiboApiException).failureKind)
    }

    @Test
    fun sendGroupChatMessagePostsToWebImWithoutMobileXsrf() = runTest {
        val noMobileXsrfClient = WeiboActionApi(
            httpClient = OkHttpClient(),
            mobileBaseUrl = server.url("").toString().trimEnd('/'),
            webBaseUrl = server.url("").toString().trimEnd('/'),
            apiBaseUrl = server.url("").toString().trimEnd('/'),
            xsrfProvider = { null },
        )
        server.enqueue(jsonResponse("""{"result":true,"id":"gmsg-77"}"""))

        val sentId = noMobileXsrfClient.sendChatMessage(
            uid = "4859123456789012345",
            text = "投稿测试",
            isGroup = true,
        )
        assertEquals("gmsg-77", sentId)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/webim/groupchat/send_message.json", req.requestUrl?.encodedPath)
        assertEquals("https://api.weibo.com/chat/", req.getHeader("Referer"))
        assertEquals(
            mapOf(
                "id" to "4859123456789012345",
                "content" to "投稿测试",
                "media_type" to "0",
                "source" to "209678993",
            ),
            formParams(req),
        )
    }

    @Test
    fun chatThreadViewModelAndScreenShowGroupSenderNicknames() = runTest {
        val recordedIsGroup = mutableListOf<Boolean>()
        val fake = object : ChatThreadDataSource {
            override suspend fun fetchMessages(peerUid: String, maxId: String?): List<ChatMessage> = emptyList()
            override suspend fun fetchMessages(peerUid: String, maxId: String?, isGroup: Boolean): List<ChatMessage> {
                recordedIsGroup += isGroup
                return listOf(
                    ChatMessage(id = "gm1", text = "大家好", fromMe = false, senderName = "群友小王"),
                    ChatMessage(id = "gm2", text = "收到", fromMe = true, senderName = "我自己"),
                )
            }
            override suspend fun sendMessage(peerUid: String, text: String): String = "dm"
            override suspend fun sendMessage(peerUid: String, text: String, isGroup: Boolean): String {
                recordedIsGroup += isGroup
                return "gm3"
            }
        }
        val vm = ChatThreadViewModel(
            peerUid = "4859123456789012345",
            dataSource = fake,
            coroutineScope = this,
            peerName = "伊利达雷投稿群",
            isGroup = true,
        )
        advanceUntilIdle()
        vm.onInputChange("新群消息")
        vm.send()
        advanceUntilIdle()
        assertEquals(listOf(true, true), recordedIsGroup)
        assertTrue(vm.uiState.value.isGroup)

        composeRule.setContent {
            RippoTheme {
                ChatThreadScreen(
                    state = ChatThreadUiState(
                        peerUid = "4859123456789012345",
                        peerName = "伊利达雷投稿群",
                        isGroup = true,
                        loadState = ChatThreadLoadState.READY,
                        messages = vm.uiState.value.messages,
                    ),
                    onInputChange = {},
                    onSendClick = {},
                    onRetryClick = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_sender_gm1").assertIsDisplayed().assertTextContains("群友小王")
        composeRule.onNodeWithTag("chat_sender_gm2").assertDoesNotExist()
        composeRule.onNodeWithText("发送群消息…").assertIsDisplayed()
    }

    // ---- Bug #4: DM & Group avatar URL extraction + group badge ----

    @Test
    fun msglistExtractsAndNormalizesDmAndGroupAvatarUrls() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": "av1",
                      "user": {"id": "1001", "screen_name": "微博智搜", "avatar_large": " //tvax1.sinaimg.cn/zhisou.jpg "},
                      "last_message": {"text": "m1"}
                    },
                    {
                      "id": "av2",
                      "user": {"id": "1002", "screen_name": "信号与噪声", "avatar_hd": "http://tvax2.sinaimg.cn/signal.jpg"},
                      "last_message": {"text": "m2"}
                    },
                    {
                      "id": "av3",
                      "user": {"id": "1003", "screen_name": "Value_at_Risk", "head_img": "//wx1.sinaimg.cn/var.jpg"},
                      "last_message": {"text": "m3"}
                    },
                    {
                      "gid": "4859999999999999999",
                      "user": {"id": "4859999999999999999", "screen_name": "示例粉丝群"},
                      "group_avatar": "http://tvax4.sinaimg.cn/fan_group.jpg",
                      "last_message": {"text": "m4"}
                    },
                    {
                      "id": "av5",
                      "user": {"id": "1005", "screen_name": "1024专员", "icon": "https://tvax1.sinaimg.cn/1024.jpg"},
                      "last_message": {"text": "m5"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val chats = client.fetchChatList()
        assertEquals(
            listOf(
                "https://tvax1.sinaimg.cn/zhisou.jpg",
                "https://tvax2.sinaimg.cn/signal.jpg",
                "https://wx1.sinaimg.cn/var.jpg",
                "https://tvax4.sinaimg.cn/fan_group.jpg",
                "https://tvax1.sinaimg.cn/1024.jpg",
            ),
            chats.map { it.user.avatarUrl },
        )

        composeRule.setContent {
            RippoTheme {
                MessageScreen(
                    state = MessageUiState(
                        conversations = listOf(
                            DirectMessageConversation(
                                id = "dm-1",
                                peer = RippoUser(id = "1001", screenName = "普通私信"),
                                lastMessage = "hi",
                                timeText = "12-16",
                                isGroup = false,
                            ),
                            DirectMessageConversation(
                                id = "g-1",
                                peer = RippoUser(id = "4859999999999999999", screenName = "示例粉丝群"),
                                lastMessage = "群消息",
                                timeText = "06-20",
                                isGroup = true,
                            ),
                        )
                    )
                )
            }
        }
        composeRule.onNodeWithTag("message_list").performScrollToNode(hasTestTag("message_dm_g-1"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("message_group_badge_dm_g-1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("message_group_badge_dm_dm-1", useUnmergedTree = true).assertDoesNotExist()
    }

    // ---- Bug #2: Comment like API + ViewModel optimistic toggle/rollback + UI ----

    @Test
    fun parseCommentsReadsLikedFlagAndSetCommentLikeUsesDesktopThenMobileFallback() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "idstr": "c-liked",
                      "text_raw": "已赞评论",
                      "created_at": "2026-12-28",
                      "like_counts": 5,
                      "liked": true,
                      "user": {"idstr": "u1", "screen_name": "用户1"}
                    },
                    {
                      "idstr": "c-notliked",
                      "text_raw": "未赞评论",
                      "created_at": "2026-12-28",
                      "like_counts": 2,
                      "is_liked": 0,
                      "user": {"idstr": "u2", "screen_name": "用户2"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val comments = client.fetchComments("p1")
        assertTrue(comments[0].isLiked)
        assertFalse(comments[1].isLiked)
        server.takeRequest()

        // Desktop setLike success
        server.enqueue(jsonResponse("""{"ok":1}"""))
        assertTrue(client.setCommentLike("c-notliked", liked = true))
        val setReq = server.takeRequest()
        assertEquals("POST", setReq.method)
        assertEquals("/ajax/statuses/setLike", setReq.requestUrl?.encodedPath)
        assertEquals("https://weibo.com/", setReq.getHeader("Referer"))
        val setBody = Json.parseToJsonElement(setReq.body.readUtf8()).jsonObject
        assertEquals("c-notliked", setBody["id"]?.jsonPrimitive?.content)
        assertEquals("comment", setBody["object_type"]?.jsonPrimitive?.content)

        // Desktop cancelLike fails -> mobile attitudes/destroy fallback succeeds
        server.enqueue(MockResponse().setResponseCode(500).setBody("err"))
        server.enqueue(jsonResponse("""{"ok":1}"""))
        assertTrue(client.setCommentLike("c-liked", liked = false))
        val cancelReq = server.takeRequest()
        assertEquals("/ajax/statuses/cancelLike", cancelReq.requestUrl?.encodedPath)
        val fallbackReq = server.takeRequest()
        assertEquals("/api/attitudes/destroy", fallbackReq.requestUrl?.encodedPath)
        assertEquals(
            mapOf("id" to "c-liked", "attitude" to "heart", "type" to "comment", "st" to mobileSt),
            formParams(fallbackReq),
        )

        // Both fail -> throws WeiboApiException
        server.enqueue(MockResponse().setResponseCode(500).setBody("err"))
        server.enqueue(jsonResponse("""{"ok":0}"""))
        val bothFailed = runCatching { client.setCommentLike("c-liked", liked = true) }.exceptionOrNull()
        assertTrue(bothFailed is WeiboApiException)
        server.takeRequest()
        server.takeRequest()
    }

    @Test
    fun detailViewModelOptimisticallyTogglesAndRollsBackRootAndSubComments() = runTest {
        var nextReturn = true
        var nextThrow: Exception? = null
        val calls = mutableListOf<Pair<String, Boolean>>()
        val gateway = object : PostInteractionGateway {
            override suspend fun submitComment(postId: String, text: String, alsoRepost: Boolean) {}
            override suspend fun setLiked(postId: String, liked: Boolean) {}
            override suspend fun setFavorited(postId: String, favorited: Boolean) {}
            override suspend fun setCommentLiked(commentId: String, liked: Boolean): Boolean {
                calls += commentId to liked
                nextThrow?.let { throw it }
                return nextReturn
            }
        }
        val post = RippoPost(id = "p1", author = RippoUser("a1", "作者"), text = "正文", createdAt = "1分钟前")
        val comments = listOf(
            RippoComment(
                id = "c1",
                author = RippoUser("u1", "甲"),
                text = "根评论",
                createdAt = "1分钟前",
                likesCount = 10,
                isLiked = false,
                subComments = listOf(
                    RippoComment(
                        id = "s1",
                        author = RippoUser("u2", "乙"),
                        text = "子评论",
                        createdAt = "刚刚",
                        likesCount = 0,
                        isLiked = false,
                    )
                ),
            )
        )
        val vm = DetailViewModel(
            initialPost = post,
            initialComments = comments,
            initialSort = CommentSort.HOT,
            interactionGateway = gateway,
        )

        // Root comment success
        vm.toggleCommentLike("c1")
        assertTrue(vm.state.value.comments[0].isLiked)
        assertEquals(11, vm.state.value.comments[0].likesCount)
        advanceUntilIdle()
        assertTrue(vm.state.value.comments[0].isLiked)
        assertEquals(11, vm.state.value.comments[0].likesCount)

        // Root comment unlike fails with return false -> rollback
        nextReturn = false
        vm.toggleCommentLike("c1")
        assertFalse(vm.state.value.comments[0].isLiked)
        assertEquals(10, vm.state.value.comments[0].likesCount)
        advanceUntilIdle()
        assertTrue(vm.state.value.comments[0].isLiked)
        assertEquals(11, vm.state.value.comments[0].likesCount)
        assertNotNull(vm.state.value.errorMessage)

        // Sub-comment like throws -> rollback
        nextReturn = true
        nextThrow = RuntimeException("网络错误")
        vm.toggleCommentLike("s1")
        assertTrue(vm.state.value.comments[0].subComments[0].isLiked)
        assertEquals(1, vm.state.value.comments[0].subComments[0].likesCount)
        advanceUntilIdle()
        assertFalse(vm.state.value.comments[0].subComments[0].isLiked)
        assertEquals(0, vm.state.value.comments[0].subComments[0].likesCount)
        assertEquals("网络错误", vm.state.value.errorMessage)
        assertEquals(listOf("c1" to true, "c1" to false, "s1" to true), calls)
    }

    @Test
    fun postDetailScreenCommentAndSubCommentLikeButtonsAndLongPressGuard() {
        val toggledIds = mutableListOf<String>()
        var longPressEnabled by mutableStateOf(false)
        val root = RippoComment(
            id = "c1",
            author = RippoUser("u1", "甲"),
            text = "根评论",
            createdAt = "5分钟前",
            likesCount = 12,
            isLiked = false,
            subComments = listOf(
                RippoComment(
                    id = "s1",
                    author = RippoUser("u2", "乙"),
                    text = "子评论内容",
                    createdAt = "1分钟前",
                    likesCount = 3,
                    isLiked = false,
                )
            ),
        )
        var state by mutableStateOf(
            PostDetailUiState(
                post = RippoPost(id = "p1", author = RippoUser("a1", "作者"), text = "正文", createdAt = "10分钟前"),
                comments = listOf(root),
            )
        )

        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = state,
                    likeByLongPress = longPressEnabled,
                    callbacks = PostDetailCallbacks(
                        onToggleCommentLike = { comment ->
                            toggledIds += comment.id
                            state = state.copy(
                                comments = state.comments.map { c ->
                                    if (c.id == comment.id) {
                                        c.copy(isLiked = !c.isLiked, likesCount = c.likesCount + if (c.isLiked) -1 else 1)
                                    } else {
                                        c.copy(subComments = c.subComments.map { s ->
                                            if (s.id == comment.id) {
                                                s.copy(isLiked = !s.isLiked, likesCount = s.likesCount + if (s.isLiked) -1 else 1)
                                            } else s
                                        })
                                    }
                                }
                            )
                        }
                    ),
                )
            }
        }

        // Scroll to comment and tap like button
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_comment_like_c1"))
        composeRule.onNodeWithTag("detail_comment_like_c1").performClick()
        assertEquals(listOf("c1"), toggledIds)
        composeRule.onNodeWithTag("detail_comment_like_c1").assertTextContains("13")

        // Open sub-comment dialog and tap sub-comment like button
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_subcomments_entry_c1"))
        composeRule.onNodeWithTag("detail_subcomments_entry_c1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_subcomments_thread").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_subcomment_like_s1").assertIsDisplayed().performClick()
        assertEquals(listOf("c1", "s1"), toggledIds)
        composeRule.onNodeWithTag("detail_subcomment_like_s1").assertTextContains("4")
        composeRule.onNodeWithTag("detail_subcomments_back").performClick()

        // Enable likeByLongPress: single click blocked, long-click toggles
        longPressEnabled = true
        composeRule.onNodeWithTag("detail_comment_like_c1").performClick()
        assertEquals(listOf("c1", "s1"), toggledIds)
        composeRule.onNodeWithTag("detail_comment_like_c1").performTouchInput { longClick() }
        assertEquals(listOf("c1", "s1", "c1"), toggledIds)
        composeRule.onNodeWithContentDescription("点赞", useUnmergedTree = true)
    }

    // ---- Bug #5: Notification likes & comments jump to original Weibo ----

    @Test
    fun notificationsExtractOriginalPostIdForLikesCommentsAndMentions() = runTest {
        // Likes: post like + comment like (object.status must win over object.idstr!)
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "list": [
                      {
                        "id": "lk1",
                        "user": {"id": "u1", "screen_name": "赞友1"},
                        "status": {"idstr": "500111", "text_raw": "我的原微博"},
                        "text": "赞了你的微博"
                      },
                      {
                        "id": "lk2",
                        "user": {"id": "u2", "screen_name": "赞友2"},
                        "object": {
                          "object_type": "comment",
                          "idstr": "c_888",
                          "text": "被赞的评论",
                          "status": {"idstr": "500222", "text_raw": "评论所在原微博"}
                        },
                        "text": "赞了你的评论"
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val likes = client.fetchNotifications("like")
        assertEquals(2, likes.size)
        assertEquals("500111", likes[0].postId)
        assertEquals("", likes[0].commentId)
        assertEquals("500222", likes[1].postId)
        assertEquals("c_888", likes[1].commentId)
        server.takeRequest()

        // Comments: reply_comment.status + scheme fallback
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "list": [
                      {
                        "id": "cm1",
                        "comment_id": "c_101",
                        "user": {"id": "u3", "screen_name": "评友1"},
                        "reply_comment": {
                          "idstr": "c_100",
                          "status": {"idstr": "600111", "text_raw": "原微博1"}
                        },
                        "text": "回复了你的评论"
                      },
                      {
                        "id": "cm2",
                        "user": {"id": "u4", "screen_name": "评友2"},
                        "text": "评论了你",
                        "scheme": "sinaweibo://detail?mblogid=AbCd123"
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val comments = client.fetchNotifications("comment")
        assertEquals(2, comments.size)
        assertEquals("600111", comments[0].postId)
        assertEquals("c_101", comments[0].commentId)
        assertEquals("AbCd123", comments[1].postId)
        server.takeRequest()

        // Mentions: target_status
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "list": [
                      {
                        "id": "at1",
                        "user": {"id": "u5", "screen_name": "友5"},
                        "target_status": {"idstr": "700111", "text_raw": "提及原微博"},
                        "text": "@了我"
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val mentions = client.fetchNotifications("mentions")
        assertEquals("700111", mentions.single().postId)
    }

    @Test
    fun fetchPostByIdFallsBackToDesktopAndDetailViewModelReplacesPlaceholder() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "idstr": "500222",
                  "mblogid": "AbCd123",
                  "text_raw": "真实的原微博正文",
                  "created_at": "2026-12-28 10:00",
                  "user": {"idstr": "author_9", "screen_name": "原作者"}
                }
                """.trimIndent()
            )
        )
        val fetched = client.fetchPostById("AbCd123")
        assertEquals("500222", fetched.id)
        assertEquals("真实的原微博正文", fetched.text)
        assertEquals("author_9", fetched.author.id)
        assertEquals("/statuses/show", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/ajax/statuses/show", server.takeRequest().requestUrl?.encodedPath)

        val placeholder = RippoPost(
            id = "500222",
            author = RippoUser(id = "", screenName = "微博用户"),
            text = "微博正文 #500222",
            createdAt = "",
        )
        val vm = DetailViewModel(
            initialPost = placeholder,
            interactionGateway = object : PostInteractionGateway {
                override suspend fun submitComment(postId: String, text: String, alsoRepost: Boolean) {}
                override suspend fun setLiked(postId: String, liked: Boolean) {}
                override suspend fun setFavorited(postId: String, favorited: Boolean) {}
                override suspend fun fetchPost(postId: String): RippoPost? = fetched
            },
        )
        vm.loadPostIfPlaceholder()
        advanceUntilIdle()
        assertEquals("真实的原微博正文", vm.state.value.post.text)
        assertEquals("author_9", vm.state.value.post.author.id)
    }

    @Test
    fun messageCategoryScreenForwardsLikeAndCommentClicksWithOriginalPostId() {
        val clickedLikes = mutableListOf<Pair<String, String>>()
        val clickedComments = mutableListOf<Pair<String, String>>()
        var category by mutableStateOf(MessageCategory.LIKES)
        composeRule.setContent {
            RippoTheme {
                MessageCategoryScreen(
                    category = category,
                    state = MessageUiState(
                        likes = listOf(
                            LikeMessageItem(
                                id = "lk1",
                                sender = RippoUser("u1", "点赞者"),
                                targetExcerpt = "我的微博",
                                timeText = "刚刚",
                                postId = "500222",
                                commentId = "c_888",
                            )
                        ),
                        comments = listOf(
                            CommentMessageItem(
                                id = "cm1",
                                sender = RippoUser("u2", "评论者"),
                                commentText = "不错",
                                targetExcerpt = "原微博",
                                timeText = "1分钟前",
                                postId = "600111",
                                commentId = "c_101",
                            )
                        ),
                    ),
                    callbacks = MessageCallbacks(
                        onLikeClick = { clickedLikes += it.postId to it.commentId },
                        onCommentClick = { clickedComments += it.postId to it.commentId },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("message_like_lk1").performClick()
        assertEquals(listOf("500222" to "c_888"), clickedLikes)

        category = MessageCategory.COMMENTS
        composeRule.onNodeWithTag("message_comment_cm1").performClick()
        assertEquals(listOf("600111" to "c_101"), clickedComments)
    }

    private fun jsonResponse(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json; charset=utf-8")
            .setBody(body)

    private fun formParams(request: RecordedRequest): Map<String, String> =
        request.body.readUtf8()
            .split('&')
            .filter { it.isNotBlank() }
            .associate { pair ->
                val key = URLDecoder.decode(pair.substringBefore('='), StandardCharsets.UTF_8.name())
                val value = URLDecoder.decode(pair.substringAfter('=', ""), StandardCharsets.UTF_8.name())
                key to value
            }
}
