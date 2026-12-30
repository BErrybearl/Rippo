package dev.rippo.app

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.core.designsystem.RippoShimmerBlockTestTag
import dev.rippo.app.core.designsystem.isRippoShimmerSystemMotionEnabled
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.components.postCardVipBadgeColors
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.profile.FavoritesCallbacks
import dev.rippo.app.ui.profile.FavoritesScreen
import dev.rippo.app.ui.profile.ProfileCallbacks
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.profile.UserProfileCallbacks
import dev.rippo.app.ui.profile.UserProfileScreen
import dev.rippo.app.ui.viewmodel.FavoritesUiState
import dev.rippo.app.ui.viewmodel.FeedUiState
import dev.rippo.app.ui.viewmodel.UserProfileUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * R2-6 身份卡去重与骨架屏加载态：
 * - 「我 → 关于」删除重复身份卡，UID/性别/简介/属地轻量收归 ProfileHubHeader；
 * - UserProfileScreen 统计块平铺进头卡（无第二层灰底 Surface），VIP 胶囊改用 postCardVipBadgeColors；
 * - UserProfile / Favorites / Feed 空态加载用 RippoShimmerBlock 骨架替换裸 CircularProgressIndicator。
 *
 * 断言全部来自真实 Compose 渲染（语义树 / 节点像素 / 系统动画开关），不写源码字串断言。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProfileDedupAndSkeletonTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---------- ProfileScreen：关于不再重复身份卡 ----------

    @Test
    fun profileAbout_dropsDuplicateIdentityCard_andShowsUidInHeader() {
        var openedVisitors = 0
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                ProfileScreen(
                    state = ProfileUiState(
                        currentUser = RippoUser(
                            id = "5733607042",
                            screenName = "一碗面条九块半",
                            verified = true,
                        ),
                        bio = "简洁阅读微博",
                        gender = "m",
                        location = "上海",
                        followingCount = 292,
                        followersCount = 11,
                        weiboCount = 221,
                        draftsCount = 2,
                    ),
                    callbacks = ProfileCallbacks(
                        onOpenVisitors = { openedVisitors++ },
                    ),
                )
            }
        }

        // 头部资料区一张卡展示全部轻量身份信息：昵称 + 性别 + 简介 + UID + 属地。
        composeRule.onNodeWithTag("profile_hub_header").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_user_name").assertTextEquals("一碗面条九块半")
        composeRule.onNodeWithTag("profile_gender_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_bio").assertTextEquals("简洁阅读微博")
        composeRule.onNodeWithTag("profile_uid")
            .assertIsDisplayed()
            .assertTextEquals("UID 5733607042")
        composeRule.onNodeWithTag("profile_location").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_meta_row").assertIsDisplayed()

        // 重复身份卡已删除，「关于」Tab 直接从「我的工具」开始。
        composeRule.onNodeWithTag("profile_about_identity_card").assertDoesNotExist()
        val list = composeRule.onNodeWithTag("profile_overview_list")
        list.performScrollToNode(hasTestTag("profile_entry_visitors"))
        composeRule.onNodeWithTag("profile_about_identity_card").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_features_section").assertExists()
        composeRule.onNodeWithTag("profile_entry_visitors").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_entry_visitors").performClick()
        assertEquals(1, openedVisitors)
    }

    @Test
    fun profilePlaceholderUid_neverShownAsUid_orIdentityCard() {
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                ProfileScreen(
                    state = ProfileUiState(
                        currentUser = RippoUser(id = "local", screenName = "本地账户"),
                        gender = "f",
                        location = "IP 属地：北京",
                    ),
                )
            }
        }

        // 占位 uid（local）不得以 UID 形式露出，也不会退化出重复身份卡。
        composeRule.onNodeWithTag("profile_uid").assertDoesNotExist()
        composeRule.onNodeWithText("UID local").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_about_identity_card").assertDoesNotExist()
    }

    // ---------- UserProfileScreen：统计块平铺 + VIP 徽标统一配色 ----------

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun userProfileHero_statsAreFlatRowWithoutNestedGrayCard_andStayInteractive() {
        var followingClicks = 0
        var followersClicks = 0
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                UserProfileScreen(
                    state = userProfileState(),
                    callbacks = UserProfileCallbacks(
                        onFollowingClick = { followingClicks++ },
                        onFollowersClick = { followersClicks++ },
                    ),
                )
            }
        }

        // 统计三格语义与点击保留。
        composeRule.onNodeWithTag("user_profile_stat_posts")
            .assertContentDescriptionEquals("微博 88")
        composeRule.onNodeWithTag("user_profile_stat_following")
            .assertContentDescriptionEquals("关注 1.2万")
        composeRule.onNodeWithTag("user_profile_stat_followers")
            .assertContentDescriptionEquals("粉丝 3.4万")
        composeRule.onNodeWithTag("user_profile_stat_following").performClick()
        composeRule.onNodeWithTag("user_profile_stat_followers").performClick()
        composeRule.waitForIdle()
        assertEquals(1, followingClicks)
        assertEquals(1, followersClicks)

        // 结构像素断言：统计块内部落在头卡底色上（白），不再是三层嵌套里的灰色圆角 Surface。
        val statsImage = composeRule.onNodeWithTag("user_profile_stats").captureToImage()
        val pixels = statsImage.toPixelMap()
        val sampleX = with(composeRule.density) { 10.dp.toPx() }.toInt()
            .coerceIn(0, pixels.width - 1)
        val sampleY = with(composeRule.density) { 3.dp.toPx() }.toInt()
            .coerceIn(0, pixels.height - 1)
        val pixel = pixels[sampleX, sampleY]
        val cardSurface = RippoLightThemeTokens.cardSurface
        val nestedSurface = RippoLightThemeTokens.surfaceHigh
        assertTrue(
            "统计块内应为头卡底色（无独立灰底 Surface）：pixel=$pixel card=$cardSurface",
            colorDistance(pixel, cardSurface) <= 0.02f,
        )
        assertTrue(
            "统计块不得再呈现嵌套灰底：pixel=$pixel nested=$nestedSurface",
            colorDistance(pixel, nestedSurface) > 0.05f,
        )
        // 统计块仍位于头卡内部（同一张卡），而非拆成第二张卡。
        val statsTop = composeRule.onNodeWithTag("user_profile_stats").fetchSemanticsNode().boundsInRoot.top
        val headerBottom = composeRule.onNodeWithTag("user_profile_header").fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("统计块应位于头卡范围内：statsTop=$statsTop headerBottom=$headerBottom", statsTop < headerBottom)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun userProfileVipBadge_usesSharedPostCardVipBadgeColors() {
        var themeMode by mutableStateOf(UiThemeMode.LIGHT)
        var svip by mutableStateOf(true)
        composeRule.setContent {
            RippoTheme(themeMode = themeMode) {
                val user = if (svip) {
                    profileUser(mbType = 11, mbRank = 6, svip = 1)
                } else {
                    profileUser(mbType = 12, mbRank = 6, vvip = 1)
                }
                UserProfileScreen(
                    state = userProfileState(profile = sampleProfile(user = user)),
                )
            }
        }

        // 浅色 SVIP：底色应为共享 postCardVipBadgeColors 的柔和底色，而非旧的实心暗红 #8C1F1F。
        val svipBadge = composeRule.onNodeWithTag("user_profile_vip_badge")
        svipBadge.assertIsDisplayed()
        svipBadge.assertTextEquals("SVIP")
        val lightExpected = postCardVipBadgeColors("SVIP", isDark = false)
        val lightPixel = badgeBackgroundPixel()
        assertTrue(
            "SVIP 浅色徽标底色应来自 postCardVipBadgeColors：pixel=$lightPixel expected=${lightExpected.background}",
            colorDistance(lightPixel, lightExpected.background) <= 0.02f,
        )
        assertTrue(
            "SVIP 徽标不得再用旧实心暗红 #8C1F1F：pixel=$lightPixel",
            colorDistance(lightPixel, Color(0xFF8C1F1F)) > 0.1f,
        )

        // 深色 VVIP：底色同样来自共享配色的深色分支，而非旧的 #2B2A28。
        composeRule.runOnIdle {
            svip = false
            themeMode = UiThemeMode.DARK
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("user_profile_vip_badge").assertTextEquals("VVIP")
        val darkExpected = postCardVipBadgeColors("VVIP", isDark = true)
        val darkPixel = badgeBackgroundPixel()
        assertTrue(
            "VVIP 深色徽标底色应来自 postCardVipBadgeColors：pixel=$darkPixel expected=${darkExpected.background}",
            colorDistance(darkPixel, darkExpected.background) <= 0.02f,
        )
        assertTrue(
            "VVIP 徽标不得再用旧实心 #2B2A28：pixel=$darkPixel",
            colorDistance(darkPixel, Color(0xFF2B2A28)) > 0.02f,
        )
    }

    // ---------- 骨架屏替换裸 CircularProgressIndicator ----------

    @Test
    fun userProfile_wholePageLoading_usesShimmerSkeletonInsteadOfSpinner() {
        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(state = UserProfileUiState(isLoading = true))
            }
        }

        composeRule.onNodeWithTag("user_profile_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_loading")
            .assertContentDescriptionEquals("正在加载")
        composeRule.onNodeWithText("正在加载用户主页…").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_error").assertDoesNotExist()
        assertTrue(
            "整页加载应出现骨架块",
            shimmerBlockCountInside("user_profile_loading") > 0,
        )
        assertNoSpinnerInside("user_profile_loading")
    }

    @Test
    fun userProfile_postsLoading_usesShimmerSkeletonInsteadOfSpinner() {
        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(
                    state = UserProfileUiState(
                        profile = sampleProfile(),
                        posts = emptyList(),
                        isPostsLoading = true,
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("user_profile_name").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_list")
            .performScrollToNode(hasTestTag("user_profile_posts_loading"))
        composeRule.onNodeWithTag("user_profile_posts_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_posts_loading")
            .assertContentDescriptionEquals("正在加载")
        assertTrue(
            "帖子加载应出现骨架块",
            shimmerBlockCountInside("user_profile_posts_loading") > 0,
        )
        assertNoSpinnerInside("user_profile_posts_loading")
        composeRule.onNodeWithTag("user_profile_posts_empty").assertDoesNotExist()
    }

    @Test
    fun favorites_loading_usesShimmerSkeleton_andStillReachesEmptyState() {
        var state by mutableStateOf(FavoritesUiState(isLoading = true, hasLoaded = false))
        composeRule.setContent {
            RippoTheme {
                FavoritesScreen(
                    state = state,
                    callbacks = FavoritesCallbacks(),
                )
            }
        }

        composeRule.onNodeWithTag("favorites_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_loading")
            .assertContentDescriptionEquals("正在加载")
        assertTrue(
            "收藏加载应出现骨架块",
            shimmerBlockCountInside("favorites_loading") > 0,
        )
        assertNoSpinnerInside("favorites_loading")

        composeRule.runOnIdle {
            state = FavoritesUiState(isLoading = false, hasLoaded = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorites_empty").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_loading").assertDoesNotExist()
    }

    @Test
    fun feed_loading_usesShimmerSkeleton_andStillReachesEmptyState() {
        var state by mutableStateOf(FeedUiState(isLoadingMore = true))
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state,
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                )
            }
        }

        composeRule.onNodeWithTag("feed_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_loading").assertContentDescriptionEquals("正在加载")
        composeRule.onNodeWithTag("feed_empty_state").assertDoesNotExist()
        assertTrue(
            "首页空态加载应出现骨架块",
            shimmerBlockCountInside("feed_loading") > 0,
        )
        assertNoSpinnerInside("feed_loading")

        composeRule.runOnIdle { state = FeedUiState() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("feed_empty_state").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_loading").assertDoesNotExist()
    }

    @Test
    fun shimmerLoading_staysVisibleWhenSystemAnimationsDisabled() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val resolver = appContext.contentResolver
        val previousScale = Settings.Global.getFloat(
            resolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        try {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
            assertTrue(!isRippoShimmerSystemMotionEnabled(appContext))
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                RippoTheme {
                    FavoritesScreen(
                        state = FavoritesUiState(isLoading = true, hasLoaded = false),
                        callbacks = FavoritesCallbacks(),
                    )
                }
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("favorites_loading").assertIsDisplayed()
            assertTrue(
                "系统关闭动画时仍应渲染静态骨架块",
                shimmerBlockCountInside("favorites_loading") > 0,
            )
            assertNoSpinnerInside("favorites_loading")
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
        }
    }

    // ---------- 辅助 ----------

    private fun profileUser(
        id: String = "u-1",
        mbType: Int = 0,
        mbRank: Int = 0,
        svip: Int = 0,
        vvip: Int = 0,
    ): RippoUser = RippoUser(
        id = id,
        screenName = "Rippo 用户",
        avatarUrl = "https://example.com/avatar.jpg",
        verified = true,
        mbType = mbType,
        mbRank = mbRank,
        svip = svip,
        vvip = vvip,
    )

    private fun sampleProfile(user: RippoUser = profileUser()): WeiboUserProfile = WeiboUserProfile(
        user = user,
        description = "真实简介 第二行",
        followersCount = 34_000,
        followingCount = 12_345,
        postsCount = 88,
        location = "上海",
    )

    private fun userProfileState(
        profile: WeiboUserProfile = sampleProfile(),
    ): UserProfileUiState = UserProfileUiState(profile = profile, posts = emptyList())

    private fun badgeBackgroundPixel(): Color {
        val image = composeRule.onNodeWithTag("user_profile_vip_badge").captureToImage()
        val pixels = image.toPixelMap()
        // 徽标左缘中段（圆角区之外、文字像素之前）是纯底色采样点。
        val x = 0
        val y = pixels.height / 2
        return pixels[x, y]
    }

    private fun shimmerBlockCountInside(tag: String): Int =
        composeRule.onAllNodes(
            hasTestTag(RippoShimmerBlockTestTag) and hasAnyAncestor(hasTestTag(tag)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().size

    private fun assertNoSpinnerInside(tag: String) {
        val spinners = composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo) and
                hasAnyAncestor(hasTestTag(tag)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue(
            "$tag 内不应再残留裸 CircularProgressIndicator（实际 ${spinners.size} 个进度节点）",
            spinners.isEmpty(),
        )
    }

    private fun colorDistance(a: Color, b: Color): Float = maxOf(
        abs(a.red - b.red),
        abs(a.green - b.green),
        abs(a.blue - b.blue),
        abs(a.alpha - b.alpha),
    )
}
