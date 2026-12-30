package dev.rippo.app.ui.topic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.viewmodel.SUPER_TOPIC_CHECKIN_ERROR_MESSAGE
import dev.rippo.app.ui.viewmodel.SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE
import dev.rippo.app.ui.viewmodel.SUPER_TOPIC_FALLBACK_REASON_NOT_FOUND
import dev.rippo.app.ui.viewmodel.SUPER_TOPIC_LOAD_ERROR_MESSAGE
import dev.rippo.app.ui.viewmodel.SUPER_TOPIC_UNAVAILABLE_MESSAGE
import dev.rippo.app.ui.viewmodel.SuperTopicFeedUiState
import dev.rippo.app.ui.viewmodel.normalizeSuperTopicName
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SuperTopicFeedScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePost(
        id: String = "p1",
        text: String = "超话微博 $id",
    ): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u-1", screenName = "Rippo 博主"),
        text = text,
        createdAt = "2026-12-27T10:00:00Z",
        superTopicTag = "#Rippo 超话#",
        likesCount = 2,
    )

    private fun resolvedState(
        posts: List<RippoPost> = listOf(samplePost()),
    ): SuperTopicFeedUiState = SuperTopicFeedUiState(
        topicName = "Rippo 超话",
        containerId = "ct-topic",
        posts = posts,
        hasResolved = true,
        isFallback = false,
        checkInDisabledReason = null,
        isCheckedIn = false,
        isCheckingIn = false,
        isLoading = false,
        isRefreshing = false,
        errorMessage = null,
        checkInMessage = null,
    )

    @Test
    fun superTopic_resolved_showsHeaderPosts_andForwardsActions() {
        var backCalls = 0
        var refreshCalls = 0
        var checkInCalls = 0
        var openedPost: RippoPost? = null

        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(
                    state = resolvedState(),
                    callbacks = SuperTopicFeedCallbacks(
                        onBack = { backCalls++ },
                        onRefresh = { refreshCalls++ },
                        onCheckIn = { checkInCalls++ },
                        onOpenPost = { openedPost = it },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("super_topic_top_bar").assertIsDisplayed()
        composeRule.onNodeWithText("超话").assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_header").assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_name").assertTextEquals("Rippo 超话")
        composeRule.onNodeWithTag("super_topic_post_count").assertTextEquals("共 1 条微博")
        composeRule.onNodeWithTag("super_topic_checkin_button").assertIsEnabled()
        composeRule.onNodeWithText("签到").assertIsDisplayed()

        composeRule.onNodeWithTag("super_topic_back").performClick()
        composeRule.onNodeWithTag("super_topic_checkin_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, backCalls)
        assertEquals(0, refreshCalls)
        assertEquals(1, checkInCalls)
        // W5A-4：顶栏手动刷新键已移除，刷新改由 PullToRefreshBox 下拉承载。
        composeRule.onNodeWithTag("super_topic_refresh").assertDoesNotExist()
        composeRule.onNodeWithTag("super_topic_pull_to_refresh").assertIsDisplayed()

        composeRule.onNodeWithTag("super_topic_list")
            .performScrollToNode(hasTestTag("super_topic_post_p1"))
        composeRule.onNodeWithTag("super_topic_post_p1").assertIsDisplayed()
        composeRule.onNodeWithText("超话微博 p1").assertIsDisplayed()
        composeRule.onNodeWithTag("post_card_p1").performClick()
        composeRule.waitForIdle()
        assertEquals("p1", openedPost?.id)
    }

    @Test
    fun superTopic_checkingIn_thenSuccessUpdatesLabelAndMessage() {
        var state by mutableStateOf(resolvedState().copy(isCheckingIn = true))
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(state = state)
            }
        }

        composeRule.onNodeWithTag("super_topic_checkin_button").assertIsNotEnabled()
        composeRule.onNodeWithText("签到中…").assertIsDisplayed()

        composeRule.runOnIdle {
            state = state.copy(
                isCheckingIn = false,
                isCheckedIn = true,
                checkInMessage = SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE,
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("super_topic_checkin_button").assertIsNotEnabled()
        composeRule.onNodeWithText("已签到").assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_checkin_message")
            .assertTextEquals(SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE)
    }

    @Test
    fun superTopic_commentIcon_forwardsCommentClickWithoutOpeningPost() {
        val post = samplePost(id = "p1")
        var openedPost: RippoPost? = null
        var commentPost: RippoPost? = null

        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(
                    state = resolvedState(posts = listOf(post)),
                    callbacks = SuperTopicFeedCallbacks(
                        onOpenPost = { openedPost = it },
                        onCommentClick = { commentPost = it },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("super_topic_list")
            .performScrollToNode(hasTestTag("action_comment_p1"))
        composeRule.onNodeWithTag("action_comment_p1").performClick()
        composeRule.waitForIdle()

        assertEquals("p1", commentPost?.id)
        assertEquals("评论图标不应触发帖子点击", null, openedPost)

        composeRule.onNodeWithTag("post_card_p1").performClick()
        composeRule.waitForIdle()
        assertEquals("p1", openedPost?.id)
        assertEquals("p1", commentPost?.id)
    }

    @Test
    fun superTopic_checkInFailure_showsMessageAndKeepsButtonEnabledForRetry() {
        var checkInCalls = 0
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(
                    state = resolvedState().copy(
                        checkInMessage = SUPER_TOPIC_CHECKIN_ERROR_MESSAGE,
                    ),
                    callbacks = SuperTopicFeedCallbacks(onCheckIn = { checkInCalls++ }),
                )
            }
        }

        composeRule.onNodeWithTag("super_topic_checkin_button").assertIsEnabled()
        composeRule.onNodeWithTag("super_topic_checkin_message")
            .assertTextEquals(SUPER_TOPIC_CHECKIN_ERROR_MESSAGE)
        composeRule.onNodeWithTag("super_topic_checkin_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, checkInCalls)
    }

    @Test
    fun superTopic_fallback_disablesCheckInAndExplainsWhy() {
        var checkInCalls = 0
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(
                    state = SuperTopicFeedUiState(
                        topicName = "Rippo 超话",
                        containerId = "",
                        posts = listOf(samplePost("s1")),
                        hasResolved = true,
                        isFallback = true,
                        checkInDisabledReason = SUPER_TOPIC_FALLBACK_REASON_NOT_FOUND,
                    ),
                    callbacks = SuperTopicFeedCallbacks(onCheckIn = { checkInCalls++ }),
                )
            }
        }

        composeRule.onNodeWithTag("super_topic_name").assertTextEquals("Rippo 超话")
        composeRule.onNodeWithTag("super_topic_fallback_hint").assertTextEquals("相关微博")
        composeRule.onNodeWithTag("super_topic_checkin_disabled_reason")
            .assertTextEquals(SUPER_TOPIC_FALLBACK_REASON_NOT_FOUND)
        composeRule.onNodeWithTag("super_topic_checkin_button").assertIsNotEnabled()
        assertEquals(0, checkInCalls)

        composeRule.onNodeWithTag("super_topic_list")
            .performScrollToNode(hasTestTag("super_topic_post_s1"))
        composeRule.onNodeWithTag("super_topic_post_s1").assertIsDisplayed()
    }

    @Test
    fun superTopic_loadingState_showsProgressWithoutErrorOrList() {
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(
                    state = SuperTopicFeedUiState(
                        topicName = "Rippo 超话",
                        isLoading = true,
                        hasResolved = false,
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("super_topic_loading").assertIsDisplayed()
        composeRule.onNodeWithText("正在加载超话…").assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_error").assertDoesNotExist()
        composeRule.onNodeWithTag("super_topic_list").assertDoesNotExist()
        composeRule.onNodeWithTag("super_topic_pull_to_refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_refresh").assertDoesNotExist()
    }

    @Test
    fun superTopic_errorState_showsFixedMessageAndRetry() {
        var refreshCalls = 0
        var backCalls = 0
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(
                    state = SuperTopicFeedUiState(
                        topicName = "Rippo 超话",
                        hasResolved = false,
                        errorMessage = SUPER_TOPIC_LOAD_ERROR_MESSAGE,
                    ),
                    callbacks = SuperTopicFeedCallbacks(
                        onBack = { backCalls++ },
                        onRefresh = { refreshCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("super_topic_error").assertIsDisplayed()
        composeRule.onNodeWithText("无法加载超话").assertIsDisplayed()
        composeRule.onNodeWithText(SUPER_TOPIC_LOAD_ERROR_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        composeRule.onNodeWithTag("super_topic_back").performClick()
        composeRule.waitForIdle()
        assertEquals(1, refreshCalls)
        assertEquals(1, backCalls)
    }

    @Test
    fun superTopic_emptyPosts_showsEmptyStateWithHeaderCheckInAvailable() {
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(state = resolvedState(posts = emptyList()))
            }
        }

        composeRule.onNodeWithTag("super_topic_name").assertTextEquals("Rippo 超话")
        composeRule.onNodeWithTag("super_topic_checkin_button").assertIsEnabled()
        composeRule.onNodeWithTag("super_topic_list")
            .performScrollToNode(hasTestTag("super_topic_empty"))
        composeRule.onNodeWithTag("super_topic_empty").assertIsDisplayed()
        composeRule.onNodeWithText("暂无超话微博").assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_error").assertDoesNotExist()
    }

    @Test
    fun superTopic_refreshFailureWithExistingPosts_showsBannerAndRetainsList() {
        var refreshCalls = 0
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(
                    state = resolvedState().copy(errorMessage = SUPER_TOPIC_LOAD_ERROR_MESSAGE),
                    callbacks = SuperTopicFeedCallbacks(onRefresh = { refreshCalls++ }),
                )
            }
        }

        composeRule.onNodeWithTag("super_topic_refresh_error").assertIsDisplayed()
        composeRule.onNodeWithText(SUPER_TOPIC_LOAD_ERROR_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_error").assertDoesNotExist()
        composeRule.onNodeWithTag("super_topic_refresh_error_action").performClick()
        composeRule.waitForIdle()
        assertEquals(1, refreshCalls)

        composeRule.onNodeWithTag("super_topic_list")
            .performScrollToNode(hasTestTag("super_topic_post_p1"))
        composeRule.onNodeWithTag("super_topic_post_p1").assertIsDisplayed()
    }

    @Test
    fun superTopic_refreshing_usesPullToRefreshBoxInsteadOfRemovedTopBarButton() {
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(state = resolvedState().copy(isRefreshing = true))
            }
        }

        // W5A-4：LinearProgressIndicator 刷新条与顶栏刷新键均已移除，刷新态由 PullToRefreshBox 承载。
        composeRule.onNodeWithTag("super_topic_pull_to_refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_refresh").assertDoesNotExist()
        composeRule.onNodeWithTag("super_topic_refreshing").assertDoesNotExist()
        composeRule.onNodeWithTag("super_topic_name").assertTextEquals("Rippo 超话")
    }

    @Test
    fun superTopic_rendersUnderLightDarkAmoledThemes() {
        var themeMode by mutableStateOf(UiThemeMode.LIGHT)
        composeRule.setContent {
            RippoTheme(themeMode = themeMode) {
                SuperTopicFeedScreen(state = resolvedState())
            }
        }

        for (mode in listOf(UiThemeMode.LIGHT, UiThemeMode.DARK, UiThemeMode.AMOLED_BLACK)) {
            composeRule.runOnIdle { themeMode = mode }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("super_topic_name").assertTextEquals("Rippo 超话")
            composeRule.onNodeWithTag("super_topic_checkin_button").assertIsEnabled()
            composeRule.onNodeWithTag("super_topic_pull_to_refresh").assertIsDisplayed()
        }
    }

    @Test
    fun superTopicRoute_withoutApi_showsServiceUnavailableErrorAndBackWorks() {
        var backCalls = 0
        var opened = 0
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedRoute(
                    containerId = "ct-topic",
                    topicName = "Rippo 超话",
                    actionApi = null,
                    onBack = { backCalls++ },
                    onOpenPost = { opened++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("super_topic_error").assertIsDisplayed()
        composeRule.onNodeWithText(SUPER_TOPIC_UNAVAILABLE_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithTag("super_topic_back").performClick()
        composeRule.waitForIdle()
        assertEquals(1, backCalls)
        assertEquals(0, opened)
    }

    @Test
    fun normalizeSuperTopicName_stripsHashesWhitespaceAndCase() {
        assertEquals("rippo 超话", normalizeSuperTopicName("  #Rippo 超话#  "))
        assertEquals("rippofan", normalizeSuperTopicName("  RippoFan "))
        assertEquals("", normalizeSuperTopicName("  ##  "))
    }
}
