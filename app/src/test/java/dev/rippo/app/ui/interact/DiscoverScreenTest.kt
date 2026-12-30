package dev.rippo.app.ui.interact

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.discover.DiscoverCallbacks
import dev.rippo.app.ui.discover.DiscoverScreen
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.discover.DiscoverUiState
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import dev.rippo.app.ui.discover.formatHotSearchHeat
import dev.rippo.app.ui.navigation.DiscoverSearchResultsScreen
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiscoverScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun discover_search_hide_promoted_and_super_topic_checkin() {
        var state by mutableStateOf(
            DiscoverUiState(
                hotSearches = listOf(
                    HotSearchItem(rank = 1, title = "普通热搜词条", heatText = "120万", isPromoted = false),
                    HotSearchItem(rank = 2, title = "商业推广词条", heatText = "荐", isPromoted = true)
                ),
                superTopics = listOf(
                    SuperTopicItem(
                        id = "st1",
                        name = "安卓开发超话",
                        level = 8,
                        memberCountText = "12万关注",
                        isCheckedIn = false
                    )
                )
            )
        )
        var submittedQuery = ""

        composeRule.setContent {
            MaterialTheme {
                DiscoverScreen(
                    state = state,
                    callbacks = DiscoverCallbacks(
                        onSearchQueryChange = { state = state.copy(searchQuery = it) },
                        onSearchSubmit = { submittedQuery = it },
                        onSelectTab = { state = state.copy(selectedTab = it) },
                        onToggleHidePromoted = { state = state.copy(hidePromoted = it) },
                        onCheckInSuperTopic = { topicId ->
                            state = state.copy(
                                superTopics = state.superTopics.map {
                                    if (it.id == topicId) it.copy(isCheckedIn = true) else it
                                }
                            )
                        }
                    )
                )
            }
        }

        // 1. 搜索输入与提交
        composeRule.onNodeWithTag("discover_search_input").performTextInput("Rippo")
        composeRule.onNodeWithTag("discover_search_submit").performClick()
        assertEquals("Rippo", submittedQuery)

        // 2. 默认即隐藏推广热搜；从榜单底部恢复入口显示后再用「去推广」重新隐藏
        composeRule.onNodeWithText("商业推广词条").assertDoesNotExist()
        composeRule.onNodeWithTag("discover_show_promoted_entry").performClick()
        composeRule.onNodeWithText("商业推广词条").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_hide_promoted_switch").performClick()
        composeRule.onNodeWithText("商业推广词条").assertDoesNotExist()
        composeRule.onNodeWithText("普通热搜词条").assertIsDisplayed()

        // 3. 切到超话页并一键签到
        composeRule.onNodeWithTag("discover_tab_${DiscoverTab.SUPER_TOPICS.name}").performClick()
        composeRule.onNodeWithText("安卓开发超话").assertIsDisplayed()
        composeRule.onNodeWithText("签到").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_checkin_btn_st1").performClick()
        composeRule.onNodeWithText("已签到").assertIsDisplayed()
    }

    @Test
    fun discover_shell_is_compact_and_heat_and_badges_are_readable() {
        val state = DiscoverUiState(
            hotSearches = listOf(
                HotSearchItem(rank = 1, title = "热词一", heatText = "2217000", badge = "热"),
                HotSearchItem(rank = 2, title = "新词二", heatText = "123456789", badge = "新"),
                HotSearchItem(rank = 3, title = "爆词三", heatText = "45600", badge = "爆"),
                HotSearchItem(rank = 4, title = "沸词四", heatText = "8900", badge = "沸")
            )
        )

        composeRule.setContent {
            MaterialTheme {
                DiscoverScreen(state = state)
            }
        }

        // V4：统一 38dp 胶囊搜索栏（与消息页一致）+ 38dp 标签行；「去推广」胶囊默认收起，不再有整行开关。
        composeRule.onNodeWithTag("discover_pull_to_refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_search_bar").assertHeightIsEqualTo(38.dp)
        composeRule.onNodeWithTag("discover_search_pill").assertHeightIsEqualTo(38.dp)
        composeRule.onNodeWithTag("discover_tab_row").assertHeightIsEqualTo(38.dp)
        composeRule.onNodeWithTag("discover_hide_promoted_switch").assertDoesNotExist()
        composeRule.onNodeWithText("去推广").assertDoesNotExist()

        // 原始热度统一收敛为易读数字，热/新/爆/沸挂彩色圆角小标签。
        composeRule.onNodeWithText("221.7万").assertIsDisplayed()
        composeRule.onNodeWithText("1.2亿").assertIsDisplayed()
        composeRule.onNodeWithText("4.6万").assertIsDisplayed()
        composeRule.onNodeWithText("8900").assertIsDisplayed()
        (1..4).forEach { rank ->
            composeRule.onNodeWithTag("discover_hot_badge_$rank", useUnmergedTree = true)
                .assertIsDisplayed()
        }

        assertEquals("221.7万", formatHotSearchHeat("2217000"))
        assertEquals("221.7万", formatHotSearchHeat("221.7万"))
        assertEquals("120万", formatHotSearchHeat("120万"))
        assertEquals("1.2亿", formatHotSearchHeat("123456789"))
        assertEquals("1.2万", formatHotSearchHeat("12345"))
        assertEquals("8900", formatHotSearchHeat("8900"))
        assertEquals("荐", formatHotSearchHeat("荐"))
        assertEquals("", formatHotSearchHeat("  "))
    }

    @Test
    fun discover_hideHotSearch_showsHiddenPlateInsteadOfHotList() {
        val state = DiscoverUiState(
            hotSearches = listOf(
                HotSearchItem(rank = 1, title = "普通热搜词条", heatText = "120万")
            ),
            hideHotSearch = true
        )
        composeRule.setContent {
            MaterialTheme { DiscoverScreen(state = state) }
        }

        composeRule.onNodeWithTag("discover_hot_search_hidden").assertIsDisplayed()
        composeRule.onNodeWithText("普通热搜词条").assertDoesNotExist()
    }

    @Test
    fun discoverSearchResults_hasPullToRefreshTag() {
        composeRule.setContent {
            MaterialTheme {
                DiscoverSearchResultsScreen(
                    query = "Rippo",
                    actionApi = null,
                    hasValidSession = false,
                    showSourceTail = true,
                    onBack = {},
                    onPostClick = {},
                )
            }
        }

        composeRule.onNodeWithTag("discover_search_pull_to_refresh").assertIsDisplayed()
    }

    @Test
    fun discoverSearchResults_commentIcon_forwardsCommentClickWithoutOpeningPost() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"ok":1,"data":{"cards":[{"card_type":"11","mblog":{"id":"s1","idstr":"s1","mid":"s1","created_at":"2026-12-27","text_raw":"合成搜索微博","user":{"id":61,"screen_name":"合成博主"},"attitudes_count":3,"comments_count":2,"reposts_count":1}}]}}"""
                    )
            )
            val baseUrl = server.url("").toString().trimEnd('/')
            val api = WeiboActionApi(
                httpClient = OkHttpClient(),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl,
                xsrfProvider = { "st-token" },
            )
            var commentPost: RippoPost? = null
            var openedPost: RippoPost? = null
            composeRule.setContent {
                MaterialTheme {
                    DiscoverSearchResultsScreen(
                        query = "Rippo",
                        actionApi = api,
                        hasValidSession = true,
                        showSourceTail = true,
                        onBack = {},
                        onPostClick = { openedPost = it },
                        onCommentClick = { commentPost = it },
                    )
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("action_comment_s1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("action_comment_s1").performClick()
            composeRule.waitForIdle()

            assertEquals("s1", commentPost?.id)
            assertNull("评论图标不应触发帖子点击", openedPost)

            composeRule.onNodeWithTag("post_card_s1").performClick()
            composeRule.waitForIdle()
            assertEquals("s1", openedPost?.id)
            assertEquals("s1", commentPost?.id)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun discoverScreen_acceptsScrollToTopTrigger() {
        val state = DiscoverUiState(
            hotSearches = listOf(HotSearchItem(rank = 1, title = "回顶热搜词", heatText = "100"))
        )
        composeRule.setContent {
            MaterialTheme { DiscoverScreen(state = state, scrollToTopTrigger = 1) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("回顶热搜词").assertIsDisplayed()
    }
}
