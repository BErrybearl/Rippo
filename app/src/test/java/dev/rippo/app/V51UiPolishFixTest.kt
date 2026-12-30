package dev.rippo.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.auth.LoginScreen
import dev.rippo.app.ui.components.POST_CARD_ACTION_ITEM_COUNT_FONT_SIZE
import dev.rippo.app.ui.components.POST_CARD_ACTION_ITEM_HORIZONTAL_PADDING
import dev.rippo.app.ui.components.POST_CARD_ACTION_ITEM_ICON_TEXT_GAP
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.navigation.MainDrawerContent
import dev.rippo.app.ui.navigation.MainDrawerUiState
import dev.rippo.app.ui.navigation.drawerAccountChevronRotation
import dev.rippo.app.ui.navigation.rememberDrawerPagerInterop
import dev.rippo.app.ui.profile.AccountSummary
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V5.1 UI 缺陷与细节修复回归测试：
 * - P1 #2：DrawerPagerInterop 忽略 NestedScrollSource.SideEffect
 * - P1 #4：LoginScreen 顶栏避开状态栏（applyStatusBarInsets = true）并位于 Tab 之上
 * - P1 #5：PostCard 5 按钮底栏在 360dp / fontScale=1.2f 下 3–4 位数字单行不折行
 * - P2：PostDetailScreen 属地展示与 HIDDEN 隐藏、MainDrawerContent 箭头旋转、RippoAvatar 居中
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V51UiPolishFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun drawerPagerInterop_ignoresSideEffectAndHandlesUserInput() {
        var connection: NestedScrollConnection? = null
        var drawerStateRef: androidx.compose.material3.DrawerState? = null
        composeRule.setContent {
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
            drawerStateRef = drawerState
            connection = rememberDrawerPagerInterop(
                drawerState = drawerState,
                pagerState = pagerState,
                drawerFromLeft = true,
                pageCount = 4,
                enabled = true,
            )
        }
        composeRule.waitForIdle()

        val conn = requireNotNull(connection)
        val drawerState = requireNotNull(drawerStateRef)
        // SideEffect（程序/惯性过滑）必须直接忽略，不得消费位移或拉出抽屉。
        val sideEffectConsumed = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(300f, 0f),
            source = NestedScrollSource.SideEffect,
        )
        assertEquals(Offset.Zero, sideEffectConsumed)
        composeRule.waitForIdle()
        assertEquals(DrawerValue.Closed, drawerState.targetValue)

        // UserInput 超过阈值应正常消费位移并打开抽屉。
        val userInputConsumed = conn.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(300f, 0f),
            source = NestedScrollSource.UserInput,
        )
        assertTrue("UserInput overscroll should consume X offset", userInputConsumed.x > 0f)
        composeRule.waitForIdle()
        assertEquals(DrawerValue.Open, drawerState.targetValue)
    }

    @Test
    fun loginScreen_rendersTopBarWithStatusBarInsetsAboveTabs() {
        composeRule.setContent {
            RippoTheme {
                LoginScreen(onCookieSubmitted = {})
            }
        }

        composeRule.onNodeWithTag("login_topbar").assertIsDisplayed()
        composeRule.onNodeWithText("登录账号").assertIsDisplayed()
        composeRule.onNodeWithTag("login_tab_webview").assertIsDisplayed()
        composeRule.onNodeWithTag("login_tab_manual").assertIsDisplayed()

        val topBarBounds = composeRule.onNodeWithTag("login_topbar").getUnclippedBoundsInRoot()
        val tabBounds = composeRule.onNodeWithTag("login_tab_webview").getUnclippedBoundsInRoot()
        assertTrue(
            "Tabs (${tabBounds.top}) must sit below top bar bottom (${topBarBounds.bottom})",
            tabBounds.top >= topBarBounds.bottom - 1.dp,
        )
        assertTrue(
            "Top bar height (${topBarBounds.height}) must be at least 44dp",
            topBarBounds.height >= 44.dp,
        )

        val loginSource = File(mainSourceDir(), "dev/rippo/app/ui/auth/LoginScreen.kt").readText()
        assertTrue(
            "LoginScreen top bar must set applyStatusBarInsets = true",
            loginSource.contains("applyStatusBarInsets = true"),
        )
    }

    @Test
    fun postCardActionItem_keepsThreeAndFourDigitCountsSingleLineAtFontScale120On360dp() {
        assertEquals(2f, POST_CARD_ACTION_ITEM_HORIZONTAL_PADDING.value, 0f)
        assertEquals(3f, POST_CARD_ACTION_ITEM_ICON_TEXT_GAP.value, 0f)
        assertEquals(11f, POST_CARD_ACTION_ITEM_COUNT_FONT_SIZE.value, 0f)

        val post = RippoPost(
            id = "wrap_fix",
            author = RippoUser(id = "u1", screenName = "Rippo小编"),
            text = "底栏防折行测试",
            createdAt = "5分钟前",
            source = "微博",
            repostsCount = 123,
            commentsCount = 456,
            likesCount = 1234,
        )
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.2f),
            ) {
                RippoTheme {
                    Box(modifier = Modifier.width(360.dp)) {
                        PostCard(post = post)
                    }
                }
            }
        }

        listOf("123", "456", "1234").forEach { label ->
            val node = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
            val results = mutableListOf<TextLayoutResult>()
            val gotLayout = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            assertTrue("Expected text layout result for '$label'", gotLayout == true && results.isNotEmpty())
            assertEquals("Count '$label' wrapped onto multiple lines", 1, results.first().lineCount)
        }
    }

    @Test
    fun postDetailScreen_rendersRegionLocationInHeaderAndRespectsHidden() {
        val postWithRegion = RippoPost(
            id = "d1",
            author = RippoUser(id = "u1", screenName = "测试作者"),
            text = "详情属地测试正文",
            createdAt = "2026-12-28 23:57:13",
            source = "微博网页版",
            regionName = "发布于 日本",
        )
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(state = PostDetailUiState(post = postWithRegion))
            }
        }
        composeRule.onNodeWithTag("detail_header_location", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_header_location_text", useUnmergedTree = true)
            .assertTextEquals("日本")
    }

    @Test
    fun postDetailScreen_hidesRegionLocationWhenHiddenOrBlank() {
        val postWithRegion = RippoPost(
            id = "d2",
            author = RippoUser(id = "u1", screenName = "测试作者"),
            text = "详情属地隐藏测试",
            createdAt = "2026-12-28 23:57:13",
            source = "微博网页版",
            regionName = "广东",
        )
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = postWithRegion),
                    ipLocationPosition = "HIDDEN",
                )
            }
        }
        composeRule.onNodeWithTag("detail_header_location", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun mainDrawerContent_flipsAccountChevronStateWhenExpanded() {
        assertEquals(0f, drawerAccountChevronRotation(expanded = false), 0f)
        assertEquals(180f, drawerAccountChevronRotation(expanded = true), 0f)

        composeRule.setContent {
            RippoTheme {
                MainDrawerContent(
                    state = MainDrawerUiState(
                        displayName = "测试用户",
                        accounts = listOf(AccountSummary("u1", "甲", isActive = true)),
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("drawer_account_chevron", useUnmergedTree = true)
            .assertContentDescriptionEquals("切换账号")
        composeRule.onNodeWithTag("drawer_account_switch_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_account_chevron", useUnmergedTree = true)
            .assertContentDescriptionEquals("收起账号列表")
    }

    @Test
    fun postCardHeader_placesInlineVerifiedBadgeBetweenNameAndVipAndCentersBesideAvatar() {
        val post = RippoPost(
            id = "hdr1",
            author = RippoUser(
                id = "u1",
                screenName = "无心简影",
                verified = true,
                verifiedType = 0,
                verifiedTypeExt = 1,
                mbType = 12,
                mbRank = 6,
                svip = 1,
            ),
            text = "头栏 Share 风格对齐测试",
            createdAt = "5分钟前",
            source = "微博网页版",
        )
        composeRule.setContent {
            RippoTheme {
                PostCard(post = post)
            }
        }

        val avatarBounds = composeRule.onNodeWithTag("post_author_hdr1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val nameBounds = composeRule.onNodeWithTag("post_author_name_hdr1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val verifiedBounds = composeRule.onNodeWithTag("post_verified_badge_hdr1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val vipBounds = composeRule.onNodeWithTag("post_vip_badge_hdr1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val metaBounds = composeRule.onNodeWithTag("post_meta_hdr1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        assertTrue("Inline V must appear after nickname", verifiedBounds.left >= nameBounds.right - 0.5.dp)
        assertTrue("VIP badge must appear after inline V", vipBounds.left >= verifiedBounds.right - 0.5.dp)
        val avatarCenterY = (avatarBounds.top.value + avatarBounds.bottom.value) / 2f
        val blockCenterY = (nameBounds.top.value + metaBounds.bottom.value) / 2f
        assertTrue(
            "Header text block centerY=$blockCenterY should align with avatar centerY=$avatarCenterY",
            abs(blockCenterY - avatarCenterY) <= 4f,
        )
    }

    @Test
    fun postDetailHeader_rendersInlineVerifiedAndVipAndHidesWhenDisabled() {
        val post = RippoPost(
            id = "dh1",
            author = RippoUser(
                id = "u1",
                screenName = "无心简影",
                verified = true,
                verifiedType = 0,
                mbType = 12,
                mbRank = 6,
                svip = 1,
            ),
            text = "详情头栏内联角标测试",
            createdAt = "2026-12-29 00:26:40",
            regionName = "广西",
        )
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = post),
                    showPostNameIcons = true,
                )
            }
        }

        val nameBounds = composeRule.onNodeWithTag("detail_author_name", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val verifiedBounds = composeRule.onNodeWithTag("detail_verified_badge", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val vipBounds = composeRule.onNodeWithTag("detail_vip_badge", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("Detail inline V must sit right of name", verifiedBounds.left >= nameBounds.right - 0.5.dp)
        assertTrue("Detail VIP badge must sit right of inline V", vipBounds.left >= verifiedBounds.right - 0.5.dp)
    }

    @Test
    fun postDetailHeader_hidesInlineIconsWhenShowPostNameIconsFalse() {
        val post = RippoPost(
            id = "dh2",
            author = RippoUser(
                id = "u1",
                screenName = "无心简影",
                verified = true,
                verifiedType = 0,
                mbType = 12,
                mbRank = 6,
                svip = 1,
            ),
            text = "详情头栏隐藏内联角标测试",
            createdAt = "2026-12-29 00:26:40",
        )
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = post),
                    showPostNameIcons = false,
                )
            }
        }

        composeRule.onNodeWithTag("detail_verified_badge", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("detail_vip_badge", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun rippoAvatar_centersSingleCharacterPlaceholder() {
        composeRule.setContent {
            RippoTheme {
                RippoAvatar(
                    screenName = "Rippo小编",
                    avatarUrl = "",
                    size = 42.dp,
                )
            }
        }

        val textNode = composeRule.onNodeWithTag("rippo_avatar_fallback_text", useUnmergedTree = true)
        textNode.assertTextEquals("R")
        val textBounds = textNode.getUnclippedBoundsInRoot()
        val centerX = (textBounds.left.value + textBounds.right.value) / 2f
        val centerY = (textBounds.top.value + textBounds.bottom.value) / 2f
        assertTrue("Fallback char centerX=$centerX should be near 21dp", abs(centerX - 21f) <= 2f)
        assertTrue("Fallback char centerY=$centerY should be near 21dp", abs(centerY - 21f) <= 2f)
    }

    private fun mainSourceDir(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val appPath = File(dir, "app/src/main/java")
            if (appPath.isDirectory) return appPath
            val modulePath = File(dir, "src/main/java")
            if (modulePath.isDirectory) return modulePath
            dir = dir.parentFile ?: return@repeat
        }
        error("找不到 app/src/main/java，user.dir=${System.getProperty("user.dir")}")
    }
}
