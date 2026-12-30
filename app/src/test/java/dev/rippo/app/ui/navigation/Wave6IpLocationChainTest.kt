package dev.rippo.app.ui.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.profile.UserProfileScreen
import dev.rippo.app.ui.settings.AppearanceSettingsScreen
import dev.rippo.app.ui.topic.SuperTopicFeedScreen
import dev.rippo.app.ui.viewmodel.FeedUiState
import dev.rippo.app.ui.viewmodel.SuperTopicFeedUiState
import dev.rippo.app.ui.viewmodel.UserProfileUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V5 阶段 2：IP 属地显示位置偏好经 Feed / 我的（用户主页）/ 超话 / 外观实时预览的
 * 逐层透传行为验证（使用 FOOTER_ABOVE 断言 PostCard 进入底栏上方独立元信息行）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wave6IpLocationChainTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun locationPost(id: String) = RippoPost(
        id = id,
        author = RippoUser(id = "u1", screenName = "属地博主"),
        text = "IP 属地链路测试正文",
        createdAt = "5分钟前",
        source = "微博",
        regionName = "上海",
    )

    @Test
    fun feedScreen_forwardsIpLocationPositionToPostCard() {
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        groups = listOf(FeedGroup(id = "following", title = "全部关注", isSystem = true)),
                        selectedGroupId = "following",
                        items = listOf(FeedItem.Post(locationPost("feed_loc"))),
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    ipLocationPosition = IpLocationPosition.FOOTER_ABOVE,
                )
            }
        }

        composeRule.onNodeWithTag("post_footer_meta_feed_loc", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun userProfileScreen_forwardsIpLocationPositionToPostCard() {
        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(
                    state = UserProfileUiState(
                        profile = WeiboUserProfile(
                            user = RippoUser(id = "u1", screenName = "属地博主"),
                            description = "",
                            followersCount = 0,
                            followingCount = 0,
                            postsCount = 1,
                        ),
                        posts = listOf(locationPost("profile_loc")),
                    ),
                    ipLocationPosition = IpLocationPosition.FOOTER_ABOVE,
                )
            }
        }

        composeRule.onNodeWithTag("user_profile_list")
            .performScrollToIndex(2)
        composeRule.onNodeWithTag("post_footer_meta_profile_loc", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun superTopicFeedScreen_forwardsIpLocationPositionToPostCard() {
        composeRule.setContent {
            RippoTheme {
                SuperTopicFeedScreen(
                    state = SuperTopicFeedUiState(
                        topicName = "Rippo 超话",
                        containerId = "ct-topic",
                        posts = listOf(locationPost("topic_loc")),
                        hasResolved = true,
                        isFallback = false,
                        checkInDisabledReason = null,
                        isCheckedIn = false,
                        isCheckingIn = false,
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = null,
                        checkInMessage = null,
                    ),
                    ipLocationPosition = IpLocationPosition.FOOTER_ABOVE,
                )
            }
        }

        composeRule.onNodeWithTag("post_footer_meta_topic_loc", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun appearancePreview_honorsIpLocationPositionPreference() {
        composeRule.setContent {
            RippoTheme {
                AppearanceSettingsScreen(
                    preferences = RippoPreferencesState(
                        ipLocationPosition = IpLocationPosition.FOOTER_ABOVE
                    ),
                    ipLocationPosition = IpLocationPosition.FOOTER_ABOVE,
                    onDensityModeChange = {},
                    onFontScaleChange = {},
                    onLineHeightChange = {},
                    onShowAbsoluteTimeChange = {},
                    onShowSourceTailChange = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("post_footer_meta_appearance_preview", useUnmergedTree = true)
            .assertIsDisplayed()
    }
}
