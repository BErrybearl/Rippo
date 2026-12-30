package dev.rippo.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.data.repo.BrowseHistoryEntry
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.navigation.RippoMainShell
import dev.rippo.app.ui.navigation.aggregateVisitedProfilesFromHistory
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.6 集成接线与去重契约测试：
 * - ImageViewer 透明覆盖宿主不卸载底层 MainTabs / PostDetail；
 * - VisitorRecord 路由与浏览历史作者聚合；
 * - UserProfile 私信与当前账号 UID 接线；
 * - AccountSettings / MainDrawer / Profile 新回调接线；
 * - 设置二级页去重与 ProfileAlbumTile 源图位置注册。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V66IntegrationWiringTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rippoNavGraph_wiresOverlayHostVisitorRecordAndAccountAndProfileCallbacks() {
        val nav = navigationSource()
        val compact = nav.replace(Regex("\\s+"), " ")

        // ImageViewer overlay host split out of navFrame / AnimatedContent.
        assertTrue(compact.contains("val activeImageViewerRoute = routeStack.lastOrNull() as? RippoRoute.ImageViewer"))
        assertTrue(compact.contains("val baseStackEndIndex = if (activeImageViewerRoute != null) routeStack.lastIndex else routeStack.size"))
        assertTrue(compact.contains("val baseCurrentRoute = routeStack.getOrNull(baseStackEndIndex - 1) ?: RippoRoute.MainTabs"))
        assertTrue(compact.contains("activeImageViewerRoute?.let { viewerRoute -> key(activeImageViewerEntryId) {"))
        assertTrue(compact.contains("useOverlayHost = true,"))
        assertTrue(compact.contains("onDismiss = { popRoute(skipExitMotion = true) },"))
        assertTrue(compact.contains("onDragDismissed = { popRoute(skipExitMotion = true) },"))
        assertTrue(compact.contains("enabled = baseStackEndIndex > 1 && activeImageViewerRoute == null && !predictiveBackActive"))

        // VisitorRecord route & wiring.
        assertTrue(compact.contains("data object VisitorRecord : RippoRoute"))
        // R3-5：路由分支改为在 RippoRouteHost 的 when 中委派给 VisitorRecordRouteBody。
        assertTrue(compact.contains("RippoRoute.VisitorRecord -> VisitorRecordRouteBody(env)"))
        assertTrue(compact.contains("VisitorRecordRoute("))

        // UserProfile DM & currentUid wiring.
        assertTrue(compact.contains("onOpenChat = { targetUid, targetName -> if (targetUid.isNotBlank()) { pushRoute(RippoRoute.ChatThread(peerUid = targetUid, peerName = targetName)) } }"))
        assertTrue(compact.contains("currentUid = currentActiveUid,"))

        // AccountSettingsScreen new callbacks.
        assertTrue(compact.contains("onReauthAccount = { _ -> pushRoute(RippoRoute.Login) },"))
        assertTrue(compact.contains("onLogoutCurrent = {"))
        assertTrue(compact.contains("onRefreshProfile = { profileViewModel.refresh() },"))
        assertTrue(compact.contains("onClearAllCache = {"))
        assertTrue(compact.contains("cacheSizeText = cacheSizeText,"))

        // MainDrawer & Profile callbacks.
        assertTrue(compact.contains("onOpenVisitors = { drawerNavigate(RippoRoute.VisitorRecord) },"))
        assertTrue(compact.contains("onManageAccounts = { drawerNavigate(RippoRoute.SettingsSection(SettingsCategory.ACCOUNT)) },"))
        assertTrue(compact.contains("onOpenVisitors = { pushRoute(RippoRoute.VisitorRecord) },"))
    }

    @Test
    fun secondarySettingsAndProfileAlbumTile_deduplicateAndRegisterBounds() {
        val reading = mainSource("dev/rippo/app/ui/settings/ReadingHabitsScreen.kt")
        val appearance = mainSource("dev/rippo/app/ui/settings/AppearanceSettingsScreen.kt")
        val navigation = mainSource("dev/rippo/app/ui/settings/NavigationSettingsScreen.kt")
        val profile = mainSource("dev/rippo/app/ui/profile/ProfileScreen.kt")

        assertFalse("ReadingHabitsScreen must not duplicate theme style row", reading.contains("row_reading_open_theme_style"))
        assertFalse("AppearanceSettingsScreen must not duplicate theme style row", appearance.contains("row_open_theme_style"))
        assertFalse("NavigationSettingsScreen must not keep redundant toggle_auto_hide_topbar", navigation.contains("toggle_auto_hide_topbar"))
        assertTrue("ProfileAlbumTile must register ImageSourceBoundsRegistry", profile.contains("ImageSourceBoundsRegistry.record(media, coords.boundsInRoot())"))
    }

    @Test
    fun aggregateVisitedProfilesFromHistory_dedupsCountsOrdersDismissesAndClears() {
        val entry1 = BrowseHistoryEntry(
            post = RippoPost(
                id = "p1",
                author = RippoUser(id = "u1", screenName = "甲", verified = true),
                text = "one",
                createdAt = "1",
            ),
            viewedAtMillis = 1_000L,
        )
        val entry2 = BrowseHistoryEntry(
            post = RippoPost(
                id = "p2",
                author = RippoUser(id = "u2", screenName = "乙", remark = "乙备注"),
                text = "two",
                createdAt = "2",
            ),
            viewedAtMillis = 3_000L,
        )
        val entry3 = BrowseHistoryEntry(
            post = RippoPost(
                id = "p3",
                author = RippoUser(id = "u1", screenName = "甲", verified = true),
                text = "three",
                createdAt = "3",
            ),
            viewedAtMillis = 2_000L,
        )
        val entryBlank = BrowseHistoryEntry(
            post = RippoPost(
                id = "p4",
                author = RippoUser(id = "", screenName = "匿名"),
                text = "four",
                createdAt = "4",
            ),
            viewedAtMillis = 9_000L,
        )

        val result = aggregateVisitedProfilesFromHistory(listOf(entry1, entry2, entry3, entryBlank))
        assertEquals(listOf("u2", "u1"), result.map { it.uid })
        assertEquals("乙备注", result[0].screenName)
        assertEquals(1, result[0].visitCount)
        assertEquals(2, result[1].visitCount)
        assertTrue(result[1].verified)

        val dismissed = aggregateVisitedProfilesFromHistory(
            entries = listOf(entry1, entry2, entry3),
            dismissedUids = setOf("u2"),
        )
        assertEquals(listOf("u1"), dismissed.map { it.uid })

        val cleared = aggregateVisitedProfilesFromHistory(
            entries = listOf(entry1, entry2, entry3),
            clearedAll = true,
        )
        assertTrue(cleared.isEmpty())
    }

    @Test
    fun imageViewerOverlay_opensAndClosesWithoutUnmountingHomeFeed() {
        composeRule.mainClock.autoAdvance = true
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = OverlayTestFeedRepository(),
                    visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.MESSAGE, UiBottomTab.PROFILE),
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = listOf(BottomTab.HOME, BottomTab.MESSAGE, BottomTab.PROFILE),
                            startupTab = BottomTab.HOME,
                            animationSpeedScale = 1f,
                        )
                    ),
                )
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("post_card_p1")).fetchSemanticsNodes().isNotEmpty()
        }

        // Tap single image on post_card_p1 to open ImageViewer overlay.
        composeRule.onNodeWithTag("rippo_media_cell_0").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("image_viewer_root")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image_viewer_root").assertIsDisplayed()

        // Close overlay and verify Home feed returns immediately without flash/remount.
        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("image_viewer_root")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("post_card_p1").assertIsDisplayed()
    }

    private fun mainSource(relativePath: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val appPath = File(dir, "app/src/main/java/$relativePath")
            if (appPath.isFile) return appPath.readText(Charsets.UTF_8)
            val modulePath = File(dir, "src/main/java/$relativePath")
            if (modulePath.isFile) return modulePath.readText(Charsets.UTF_8)
            dir = dir.parentFile ?: return@repeat
        }
        error("Cannot find $relativePath from ${System.getProperty("user.dir")}")
    }

    /** R3-5：导航实现拆分到 RippoRoute.kt / RippoNavigator.kt / routes 目录，校验时合并读取。 */
    private fun navigationSource(): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val navRoot = File(dir, "app/src/main/java/dev/rippo/app/ui/navigation")
            if (navRoot.isDirectory) {
                val base = listOf("RippoNavGraph.kt", "RippoRoute.kt", "RippoNavigator.kt")
                    .map { File(navRoot, it) }
                val routes = File(navRoot, "routes")
                    .listFiles { file -> file.isFile && file.extension == "kt" }
                    .orEmpty()
                    .sortedBy { it.name }
                return (base + routes).joinToString("\n") { it.readText(Charsets.UTF_8) }
            }
            dir = dir.parentFile ?: return@repeat
        }
        error("Cannot find navigation sources from ${System.getProperty("user.dir")}")
    }
}

private class OverlayTestFeedRepository : FeedRepository {
    private val posts = listOf(
        UiPost(
            id = "p1",
            author = UiUser(id = "u1", screenName = "测试作者"),
            text = "带图测试微博",
            createdAt = "刚刚",
            source = "Android",
            media = listOf(
                UiMedia(
                    id = "m1",
                    type = UiMediaType.IMAGE,
                    thumbnailUrl = "https://example.com/thumb.jpg",
                    originalUrl = "https://example.com/orig.jpg",
                )
            ),
        )
    )

    override suspend fun getGroups(): List<UiFeedGroup> = listOf(
        UiFeedGroup(id = "all", title = "全部关注", isSystem = true),
    )

    override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> = posts
}
