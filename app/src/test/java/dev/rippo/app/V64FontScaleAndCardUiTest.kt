package dev.rippo.app

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoAmoledThemeTokens
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.components.POST_CARD_ACTION_BAR_MIN_HEIGHT
import dev.rippo.app.ui.components.POST_CARD_AVATAR_SIZE_COMPACT
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.components.deduplicateOuterRepostMedia
import dev.rippo.app.ui.components.postCardScaleMetrics
import dev.rippo.app.ui.settings.AppearanceSettingsScreen
import dev.rippo.app.ui.settings.appearanceFontScaleFromSizeSp
import dev.rippo.app.ui.settings.appearanceFontSizeSpFromScale
import dev.rippo.app.ui.settings.appearanceLineHeightMultiplierFromSpacing
import dev.rippo.app.ui.settings.appearanceLineSpacingFromMultiplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * V6.4 Issue #6 + Issue #3 UI 防御：
 * - PostCard 字体/底栏图标/头像/头栏比例联动（14pt -> 16pt -> 20pt）；
 * - 转发帖外层重复视频防御性去重（仅渲染 1 次）；
 * - 统一 Share 式「字体与卡片样式」设置页：顶部实时 PostCard 预览、字号/行距滑杆、
 *   popup 单选弹窗（无拥挤内联芯片墙、无点击轮选）、Light/Dark/AMOLED 零 M3 紫色。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V64FontScaleAndCardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePost(id: String = "v64") = RippoPost(
        id = id,
        author = RippoUser(
            id = "u1",
            screenName = "Rippo 测试",
            verified = true,
            verifiedType = 0,
            mbType = 12,
            mbRank = 6,
            svip = 1,
        ),
        text = "字体和底栏图标应当随字号同比缩放，像 Share 16pt 一样舒适。",
        createdAt = "5分钟前",
        source = "来自 Rippo 客户端",
        regionName = "上海",
        repostsCount = 6,
        commentsCount = 14,
        likesCount = 57,
    )

    // ---- 1. Proportional scale metrics & Compose bounds ----

    @Test
    fun postCardScaleMetrics_scalesProportionallyAndAvoidsDoubleScaling() {
        val m14 = postCardScaleMetrics(
            baseBodySp = 14f,
            densityFontScale = 1f,
            explicitFontSizeSp = 14f,
            baseAvatarSize = POST_CARD_AVATAR_SIZE_COMPACT,
            baseActionBarHeight = POST_CARD_ACTION_BAR_MIN_HEIGHT,
        )
        val m16 = postCardScaleMetrics(
            baseBodySp = 14f,
            densityFontScale = 1f,
            explicitFontSizeSp = 16f,
            baseAvatarSize = POST_CARD_AVATAR_SIZE_COMPACT,
            baseActionBarHeight = POST_CARD_ACTION_BAR_MIN_HEIGHT,
        )
        val m20 = postCardScaleMetrics(
            baseBodySp = 14f,
            densityFontScale = 1f,
            explicitFontSizeSp = 20f,
            baseAvatarSize = POST_CARD_AVATAR_SIZE_COMPACT,
            baseActionBarHeight = POST_CARD_ACTION_BAR_MIN_HEIGHT,
        )

        // At 16pt, bottom action icon renders ~20dp (Share 16pt proportion)
        assertTrue("16pt icon (${m16.actionIconSize}) should be ~20dp", m16.actionIconSize.value in 19.5f..21.0f)
        // Strict monotonic scaling across 14 -> 16 -> 20
        assertTrue(m14.actionIconSize < m16.actionIconSize && m16.actionIconSize < m20.actionIconSize)
        assertTrue(m14.actionCountFontSizeSp < m16.actionCountFontSizeSp && m16.actionCountFontSizeSp < m20.actionCountFontSizeSp)
        assertTrue(m14.authorFontSizeSp < m16.authorFontSizeSp && m16.authorFontSizeSp < m20.authorFontSizeSp)
        assertTrue(m14.metaFontSizeSp < m16.metaFontSizeSp && m16.metaFontSizeSp < m20.metaFontSizeSp)
        assertTrue(m14.bannerIconSize < m16.bannerIconSize && m16.bannerIconSize < m20.bannerIconSize)
        assertTrue(m14.avatarSize < m16.avatarSize && m16.avatarSize < m20.avatarSize)
        assertTrue(m16.actionBarHeight < m20.actionBarHeight)
        // Default 14pt keeps compact VIP badge <= 14dp for legacy test contracts
        assertEquals(14f, m14.vipBadgeMaxHeight.value, 0f)

        // Avoid double-scaling when LocalDensity.fontScale = 1.2f
        val m16At120 = postCardScaleMetrics(
            baseBodySp = 14f,
            densityFontScale = 1.2f,
            explicitFontSizeSp = 16f,
        )
        assertEquals(
            m16.actionCountFontSizeSp,
            m16At120.actionCountFontSizeSp * 1.2f,
            0.05f,
        )
        assertEquals(m16.actionIconSize.value, m16At120.actionIconSize.value, 0.05f)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun postCard_explicitFontSizeSp_growsActionIconsBarAndAvatarAndHeader() {
        val fontSizeState = mutableStateOf(14f)
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT, densityMode = UiDensityMode.STANDARD) {
                PostCard(
                    post = samplePost("scale"),
                    fontSizeSp = fontSizeState.value,
                )
            }
        }

        fun iconSize(): Float =
            composeRule.onNodeWithTag("action_repost_icon_scale", useUnmergedTree = true)
                .getUnclippedBoundsInRoot().width.value
        fun barHeight(): Float =
            composeRule.onNodeWithTag("post_action_bar_scale", useUnmergedTree = true)
                .getUnclippedBoundsInRoot().height.value
        fun avatarSize(): Float =
            composeRule.onNodeWithTag("post_author_scale", useUnmergedTree = true)
                .getUnclippedBoundsInRoot().width.value
        fun headerHeight(): Float =
            composeRule.onNodeWithTag("post_header_scale", useUnmergedTree = true)
                .getUnclippedBoundsInRoot().height.value

        val icon14 = iconSize()
        val avatar14 = avatarSize()
        val header14 = headerHeight()

        fontSizeState.value = 16f
        composeRule.waitForIdle()
        val icon16 = iconSize()
        val bar16 = barHeight()
        val avatar16 = avatarSize()
        val header16 = headerHeight()

        fontSizeState.value = 20f
        composeRule.waitForIdle()
        val icon20 = iconSize()
        val bar20 = barHeight()
        val avatar20 = avatarSize()
        val header20 = headerHeight()

        assertTrue("Action icon must grow 14->16->20: $icon14 -> $icon16 -> $icon20", icon14 < icon16 && icon16 < icon20)
        assertTrue("16pt action icon ($icon16) should be ~20dp", icon16 in 19.5f..21.0f)
        assertTrue("Action bar height must grow 16->20: $bar16 -> $bar20", bar16 < bar20)
        assertTrue("Avatar size must grow 14->16->20: $avatar14 -> $avatar16 -> $avatar20", avatar14 < avatar16 && avatar16 < avatar20)
        assertTrue("Header height must grow 14->20: $header14 -> $header20", header14 < header20 && header16 <= header20)
    }

    @Test
    fun postCard_themeFontScale_scalesActionIconsAutomaticallyWithoutExplicitFontSize() {
        val scaleState = mutableStateOf(0.95f)
        composeRule.setContent {
            RippoTheme(
                themeMode = UiThemeMode.LIGHT,
                densityMode = UiDensityMode.STANDARD,
                fontScale = scaleState.value,
            ) {
                PostCard(post = samplePost("theme_scale"))
            }
        }
        val iconSmall = composeRule.onNodeWithTag("action_like_icon_theme_scale", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().width.value

        scaleState.value = 1.30f
        composeRule.waitForIdle()
        val iconLarge = composeRule.onNodeWithTag("action_like_icon_theme_scale", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().width.value

        assertTrue("Action icon must scale with RippoTheme.fontScale: $iconSmall -> $iconLarge", iconLarge > iconSmall + 2f)
    }

    // ---- 2. Defense-in-depth for Issue #3 (duplicate repost video) ----

    @Test
    fun deduplicateOuterRepostMedia_stripsMatchingVideoIgnoringSchemeAndQuery() {
        val repostVideo = RippoMedia(
            id = "2026_vid_abc",
            type = MediaType.VIDEO,
            thumbnailUrl = "https://wx1.sinaimg.cn/orj480/thumb123.jpg?Expires=111",
            originalUrl = "https://f.video.weibocdn.com/o0/abc.mp4?Expires=111&ssig=aaa",
            durationSec = 5,
        )
        val duplicateOuter = RippoMedia(
            id = "outer_mirror_id",
            type = MediaType.VIDEO,
            thumbnailUrl = "http://wx1.sinaimg.cn/orj480/thumb123.jpg?Expires=999",
            originalUrl = "http://f.video.weibocdn.com/o0/abc.mp4?Expires=999&ssig=bbb",
            durationSec = 5,
        )
        val distinctOuterImage = RippoMedia(
            id = "img_distinct_1",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://wx2.sinaimg.cn/bmiddle/distinct.jpg",
            originalUrl = "https://wx2.sinaimg.cn/large/distinct.jpg",
        )

        val result = deduplicateOuterRepostMedia(
            outerMedia = listOf(duplicateOuter, distinctOuterImage),
            repostMedia = listOf(repostVideo),
        )
        assertEquals(listOf(distinctOuterImage), result)
    }

    @Test
    fun postCard_duplicateRepostVideo_rendersOnlyOnceForRippoPostAndUiPost() {
        val video = RippoMedia(
            id = "vid_dup_42",
            type = MediaType.VIDEO,
            thumbnailUrl = "https://wx1.sinaimg.cn/orj480/dup.jpg",
            originalUrl = "https://f.video.weibocdn.com/o0/dup.mp4?Expires=1",
            durationSec = 5,
        )
        val rippoPost = samplePost("outer_dup").copy(
            media = listOf(video.copy(id = "vid_outer_dup", originalUrl = "https://f.video.weibocdn.com/o0/dup.mp4?Expires=2")),
            retweetedPost = samplePost("origin_dup").copy(media = listOf(video)),
        )
        val uiVideo = UiMedia(
            id = "ui_vid_dup",
            type = UiMediaType.VIDEO,
            thumbnailUrl = "https://wx1.sinaimg.cn/orj480/ui_dup.jpg",
            originalUrl = "https://f.video.weibocdn.com/o0/ui_dup.mp4",
        )
        val uiPost = UiPost(
            id = "ui_outer_dup",
            author = UiUser("u1", "转发者"),
            text = "转发视频",
            createdAt = "刚刚",
            media = listOf(uiVideo),
            retweetedPost = UiPost(
                id = "ui_origin_dup",
                author = UiUser("u2", "原博"),
                text = "原视频",
                createdAt = "1分钟前",
                media = listOf(uiVideo),
            ),
        )

        composeRule.setContent {
            RippoTheme {
                Column {
                    PostCard(post = rippoPost)
                    PostCard(post = uiPost)
                }
            }
        }

        // Each card should render only 1 video (2 cards total = 2 play icons, never 4)
        val playIcons = composeRule.onAllNodesWithTag("rippo_media_video_play_icon", useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertEquals("Expected exactly 1 rendered video per repost card (2 total)", 2, playIcons.size)
    }

    // ---- 3. Unified Share-style AppearanceSettingsScreen ----

    @Test
    fun appearanceConversionHelpers_roundTripFontSizeAndLineSpacing() {
        assertEquals(15f, appearanceFontSizeSpFromScale(1.0f), 0.01f)
        assertEquals(16f, appearanceFontSizeSpFromScale(16f / 15f), 0.05f)
        assertEquals(1.0f, appearanceFontScaleFromSizeSp(15f), 0.001f)
        assertEquals(0f, appearanceLineSpacingFromMultiplier(1.35f), 0.01f)
        assertEquals(1.35f, appearanceLineHeightMultiplierFromSpacing(0f), 0.001f)
        assertEquals(1.8f, appearanceLineHeightMultiplierFromSpacing(10f), 0.001f)
    }

    @Test
    fun appearanceSettingsScreen_livePreviewSlidersAndPopupDialogsWorkWithoutChipWalls() {
        var latestPrefs = RippoPreferencesState(fontScale = 16f / 15f)
        var latestIpPos = IpLocationPosition.HEADER_SUBLINE

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                var prefs by remember { mutableStateOf(latestPrefs) }
                var ipPos by remember { mutableStateOf(latestIpPos) }
                AppearanceSettingsScreen(
                    preferences = prefs,
                    ipLocationPosition = ipPos,
                    onIpLocationPositionChange = {
                        ipPos = it
                        latestIpPos = it
                    },
                    onDensityModeChange = {
                        prefs = prefs.copy(densityMode = it)
                        latestPrefs = prefs
                    },
                    onFontScaleChange = {
                        prefs = prefs.copy(fontScale = it)
                        latestPrefs = prefs
                    },
                    onLineHeightChange = {
                        prefs = prefs.copy(lineHeightMultiplier = it)
                        latestPrefs = prefs
                    },
                    onShowAbsoluteTimeChange = {
                        prefs = prefs.copy(showAbsoluteTime = it)
                        latestPrefs = prefs
                    },
                    onShowSourceTailChange = {
                        prefs = prefs.copy(showSourceTail = it)
                        latestPrefs = prefs
                    },
                    onPostAvatarStyleChange = {
                        prefs = prefs.copy(postAvatarStyle = it)
                        latestPrefs = prefs
                    },
                    onPostCardStyleChange = {
                        prefs = prefs.copy(postCardStyle = it)
                        latestPrefs = prefs
                    },
                    onShowPostNameIconsChange = {
                        prefs = prefs.copy(showPostNameIcons = it)
                        latestPrefs = prefs
                    },
                    onBack = {},
                )
            }
        }

        // Top live PostCard preview is visible with action icons
        composeRule.onNodeWithTag("appearance_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("action_repost_icon_appearance_preview", useUnmergedTree = true).assertIsDisplayed()

        // Core Share-style labels displayed
        composeRule.onNodeWithText("字体与卡片样式").assertIsDisplayed()
        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasText("基础样式"))
        composeRule.onNodeWithText("基础样式").assertIsDisplayed()
        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasTestTag("slider_font_scale"))
        composeRule.onNodeWithText("微博字体大小调整").assertIsDisplayed()
        composeRule.onNodeWithText("16 pt").assertIsDisplayed()
        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasText("微博字体行距调整"))
        composeRule.onNodeWithText("微博字体行距调整").assertIsDisplayed()

        // Zero inline chip walls: unselected options are NOT rendered inline before opening popup
        composeRule.onNodeWithText("圆角方形").assertDoesNotExist()
        composeRule.onNodeWithText("舒适").assertDoesNotExist()
        composeRule.onNodeWithText("底栏上方").assertDoesNotExist()

        // Avatar style popup picker
        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasTestTag("row_post_avatar_style"))
        composeRule.onNodeWithText("调整头像样式").assertIsDisplayed()
        composeRule.onNodeWithTag("row_post_avatar_style").performClick()
        composeRule.onNodeWithTag("dialog_post_avatar_style").assertIsDisplayed()
        composeRule.onNodeWithTag("dialog_option_avatar_style_1").performClick()
        assertEquals("ROUNDED", latestPrefs.postAvatarStyle)

        // Density popup picker
        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasTestTag("row_density_mode"))
        composeRule.onNodeWithTag("row_density_mode").performClick()
        composeRule.onNodeWithTag("dialog_density_mode").assertIsDisplayed()
        composeRule.onNodeWithTag("dialog_option_density_2").performClick()
        assertEquals(DensityMode.COMFORTABLE, latestPrefs.densityMode)

        // IP location popup picker drives live preview
        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasTestTag("row_ip_location_position"))
        composeRule.onNodeWithTag("row_ip_location_position").performClick()
        composeRule.onNodeWithTag("dialog_ip_location_position").assertIsDisplayed()
        composeRule.onNodeWithTag("dialog_option_ip_location_1").performClick()
        assertEquals(IpLocationPosition.FOOTER_ABOVE, latestIpPos)
        composeRule.onNodeWithTag("post_footer_meta_appearance_preview", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun appearanceSettingsScreen_rendersInLightDarkAndAmoledWithoutPurple() {
        listOf(RippoLightThemeTokens, RippoDarkThemeTokens, RippoAmoledThemeTokens).forEach { tokens ->
            assertNotPurple("canvas", tokens.canvas)
            assertNotPurple("cardSurface", tokens.cardSurface)
            assertNotPurple("accent", tokens.accent)
            assertNotPurple("textPrimary", tokens.textPrimary)
            assertNotPurple("textSecondary", tokens.textSecondary)
        }

        val modeState = mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            val mode = modeState.value
            val uiMode = when (mode) {
                ThemeMode.DARK -> UiThemeMode.DARK
                ThemeMode.AMOLED_BLACK -> UiThemeMode.AMOLED_BLACK
                else -> UiThemeMode.LIGHT
            }
            RippoTheme(themeMode = uiMode) {
                AppearanceSettingsScreen(
                    preferences = RippoPreferencesState(themeMode = mode),
                    onDensityModeChange = {},
                    onFontScaleChange = {},
                    onLineHeightChange = {},
                    onShowAbsoluteTimeChange = {},
                    onShowSourceTailChange = {},
                    onBack = {},
                )
            }
        }

        listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.AMOLED_BLACK).forEach { mode ->
            modeState.value = mode
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("appearance_preview").assertIsDisplayed()
            composeRule.onNodeWithTag("slider_font_scale").assertIsDisplayed()
        }
    }

    private fun assertNotPurple(name: String, color: Color) {
        val isM3Purple = color.blue > color.green + 0.12f && color.red > color.green + 0.04f
        assertFalse("$name ($color) must not leak Material3 purple", isM3Purple)
    }
}
