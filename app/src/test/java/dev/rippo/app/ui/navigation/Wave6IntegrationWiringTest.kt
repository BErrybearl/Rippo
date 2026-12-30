package dev.rippo.app.ui.navigation

import dev.rippo.app.data.api.HeartbeatResult
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.settings.AccountSettingsItem
import dev.rippo.app.ui.viewmodel.SessionValidityOutcome
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5 阶段 2 接线守卫：验证 6A/6B/6C 的 RippoNavGraph 接线、账号设置替换、
 * IP 属地偏好全链透传与纯规则映射（不执行真实网络/状态库）。
 */
class Wave6IntegrationWiringTest {

    // ---- 纯行为：心跳结果映射 / 账号条目映射 / 移除后刷新顺序 ----

    @Test
    fun sessionValidityOutcomeFromHeartbeat_mapsHonestly() {
        assertEquals(
            SessionValidityOutcome.LOGGED_OUT,
            sessionValidityOutcomeFromHeartbeat(null)
        )
        assertEquals(
            SessionValidityOutcome.ONLINE,
            sessionValidityOutcomeFromHeartbeat(HeartbeatResult(success = true))
        )
        assertEquals(
            SessionValidityOutcome.EXPIRED,
            sessionValidityOutcomeFromHeartbeat(
                HeartbeatResult(success = false, failureKind = OnlineFailureKind.NEED_LOGIN)
            )
        )
        OnlineFailureKind.entries
            .filter { it != OnlineFailureKind.NEED_LOGIN }
            .forEach { kind ->
                assertEquals(
                    "心跳失败类别 $kind 不能误判为过期",
                    SessionValidityOutcome.FAILED,
                    sessionValidityOutcomeFromHeartbeat(
                        HeartbeatResult(success = false, failureKind = kind)
                    )
                )
            }
        assertEquals(
            SessionValidityOutcome.FAILED,
            sessionValidityOutcomeFromHeartbeat(HeartbeatResult(success = false))
        )
    }

    @Test
    fun profileAccountsToSettingsItems_preservesAvatarUidActiveState() {
        val mapped = profileAccountsToSettingsItems(
            listOf(
                AccountSummary(
                    uid = "u1",
                    screenName = "主账号",
                    isActive = true,
                    avatarUrl = "https://example.invalid/u1.jpg",
                ),
                AccountSummary(uid = "u2", screenName = "小号", isActive = false),
            )
        )

        assertEquals(
            listOf(
                AccountSettingsItem(
                    uid = "u1",
                    screenName = "主账号",
                    avatarUrl = "https://example.invalid/u1.jpg",
                    isActive = true,
                ),
                AccountSettingsItem(
                    uid = "u2",
                    screenName = "小号",
                    avatarUrl = "",
                    isActive = false,
                ),
            ),
            mapped
        )
    }

    @Test
    fun runAfterAccountRemoved_refreshesOnlyDependentTabsInOrder() = runBlocking {
        val events = mutableListOf<String>()
        runAfterAccountRemoved(
            onFeedRefresh = { events += "feed" },
            onDiscoverRefresh = { events += "discover" },
            onMessageRefresh = { events += "message" },
        )
        assertEquals(listOf("feed", "discover", "message"), events)
    }

    // ---- 6A 接线：轻遮罩 / Z 轴 / contentKey / 过渡条件 / 抽屉联动 ----

    @Test
    fun rippoNavGraph_wiresWave6AMotionAndDrawerInterop() {
        val nav = navSource()
        val compactNav = nav.replace(Regex("\\s+"), " ")

        assertFalse("旧固定 0.45f 路由遮罩常量必须删除", nav.contains("ROUTE_SCRIM_ALPHA"))
        assertTrue(nav.contains("routeScrimAlpha(LocalRippoThemeTokens.current.isDark)"))
        assertTrue(nav.contains(".background(LocalRippoThemeTokens.current.canvas)"))
        assertTrue(nav.contains("scrimColor = Color.Black.copy(alpha = 0.45f)"))

        assertTrue(
            compactNav.contains(
                "rippoNavContentKey(it.depth, it.route::class.simpleName.orEmpty(), it.generation)"
            )
        )
        assertTrue(compactNav.contains("contentKey = {"))
        assertTrue(compactNav.contains("targetContentZIndex = rippoRouteContentZIndex("))
        assertTrue(compactNav.contains("targetDepth = targetState.depth"))
        assertTrue(
            compactNav.contains(
                "rippoRouteTransitionAnimated(motionEnabled, isPredictiveCommit, skipExitMotion)"
            )
        )

        assertTrue(nav.contains("drawerPagerEdgeGesturesEnabled("))
        assertTrue(
            compactNav.contains(
                "drawerPagerEdgeGesturesEnabled( latestPrefs.state.drawerFromLeft, " +
                    "pagerState.currentPage, visibleTabs.size, drawerState.isOpen, )"
            )
        )
        assertTrue(nav.contains(".drawerPagerInterop("))
        assertTrue(nav.contains("enabled = routeStack.size == 1"))
    }

    // ---- 6B 接线：真实账号存储 / 心跳检查 / 新账号页替换 / 无占坑 ----

    @Test
    fun rippoNavGraph_wiresWave6BAccountManagement() {
        val nav = navSource()
        val compactNav = nav.replace(Regex("\\s+"), " ")
        val placeholder = mainSource("dev/rippo/app/data/repo/datasource/ProfileDataSources.kt")
        val profile = mainSource("dev/rippo/app/ui/profile/ProfileScreen.kt")

        assertTrue(nav.contains("import dev.rippo.app.ui.settings.AccountSettingsScreen"))
        assertTrue(nav.contains("accounts = profileAccountsToSettingsItems(profileState.accounts)"))
        assertTrue(nav.contains("sessionValidity = profileSessionValidity"))
        assertTrue(nav.contains("onCheckSessionValidity = { profileViewModel.checkSessionValidity() }"))
        assertTrue(nav.contains("onRemoveAccount = { uid -> profileViewModel.removeAccount(uid) }"))
        assertTrue(nav.contains("onSwitchAccount = { uid -> profileViewModel.switchAccount(uid) }"))
        assertTrue(nav.contains("onImportCookie = { pushRoute(RippoRoute.Login) }"))
        assertTrue(nav.contains("onDismissError = { profileViewModel.clearError() }"))
        assertTrue(nav.contains("onImportCookie = { drawerNavigate(RippoRoute.Login) }"))
        assertTrue(nav.contains("sessionValidityChecker = sessionValidityChecker"))
        assertTrue(
            compactNav.contains(
                "sessionValidityOutcomeFromHeartbeat( " +
                    "activeContainer.refreshSessionHeartbeat(force = true) )"
            )
        )

        val removedStart = nav.indexOf("onAccountRemoved =")
        val checkerStart = nav.indexOf("sessionValidityChecker =", removedStart)
        assertTrue("onAccountRemoved 接线应存在", removedStart > 0 && checkerStart > removedStart)
        val removedBlock = nav.substring(removedStart, checkerStart)
        assertTrue(removedBlock.contains("runAfterAccountRemoved("))
        assertTrue(removedBlock.contains("feedViewModel.reloadAfterLogin()"))
        assertTrue(removedBlock.contains("discoverViewModel.refresh()"))
        assertTrue(removedBlock.contains("messageViewModel.refresh()"))
        assertFalse(
            "onAccountRemoved 不得回调 Profile 自身 refresh",
            removedBlock.contains("profileViewModel.refresh")
        )

        assertFalse(
            "旧占坑 AccountSettingsScreen 必须从 PlaceholderScreens 删除",
            placeholder.contains("fun AccountSettingsScreen(")
        )
        assertTrue(placeholder.contains("override suspend fun removeAccount(accountUid: String): Boolean"))
        assertTrue(placeholder.contains("accountRegistry.remove(uid)"))
        assertTrue(placeholder.contains("cookieStore.clearUid(uid)"))
        assertFalse(placeholder.contains("AccountSummary(uid = \"guest\""))
        val fallbackStart = placeholder.indexOf("class FallbackProfileDataSource")
        val fallbackEnd = placeholder.indexOf("class FallbackProfileLocalStore", fallbackStart)
        assertTrue(fallbackStart > 0 && fallbackEnd > fallbackStart)
        assertTrue(
            "FallbackProfileDataSource 不得把 guest 放入 accounts",
            placeholder.substring(fallbackStart, fallbackEnd).contains("accounts = emptyList()")
        )
        assertTrue(profile.contains("val avatarUrl: String = \"\""))
        assertTrue(
            "RoomProfileDataSource 账号摘要映射应统一走 filterAccountsForDisplay 且带头像",
            placeholder.contains("filterAccountsForDisplay(") &&
                placeholder.contains("avatarUrl = it.avatarUrl") &&
                (placeholder.split("avatarUrl = it.avatarUrl").size - 1 >= 2 ||
                    placeholder.split("filterAccountsForDisplay(").size - 1 >= 2)
        )
        assertFalse(nav.contains("AccountSettingsScreen(\n                        accountLabel ="))
    }

    // ---- 6C 接线：偏好 + Appearance + 全部 PostCard 调用链 ----

    @Test
    fun rippoNavGraph_wiresWave6CIpLocationPositionToAllCardChains() {
        val nav = navSource()
        val feed = mainSource("dev/rippo/app/ui/feed/FeedScreen.kt")
        val userProfile = mainSource("dev/rippo/app/ui/profile/UserProfileScreen.kt")
        val superTopic = mainSource("dev/rippo/app/ui/topic/SuperTopicFeedScreen.kt")
        val placeholder = mainSource("dev/rippo/app/ui/discover/DiscoverSearchResultsScreen.kt")
        val appearance = mainSource("dev/rippo/app/ui/settings/AppearanceSettingsScreen.kt")

        val navPasses = Regex(
            "ipLocationPosition = (latestPrefs|preferences)\\.state\\.ipLocationPosition"
        ).findAll(nav).count()
        assertTrue("NavGraph 至少应把 IP 位置传给 6 个消费点，实际=$navPasses", navPasses >= 6)
        assertTrue(nav.contains("ipLocationPosition = preferences.state.ipLocationPosition"))
        assertTrue(nav.contains("onIpLocationPositionChange = {"))
        assertTrue(nav.contains("setIpLocationPosition(position)"))

        val defaultParam = "ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE"
        assertEquals(
            "FeedScreen 两重载都应声明默认参数",
            2,
            feed.split(defaultParam).size - 1
        )
        assertEquals(
            "FeedScreen 两重载都应透传 ipLocationPosition",
            2,
            feed.split("ipLocationPosition = ipLocationPosition").size - 1
        )
        listOf("UserProfileScreen" to userProfile, "SuperTopicFeedScreen" to superTopic).forEach { (name, source) ->
            assertEquals(
                "$name Route/Screen/Content 应逐层声明默认参数",
                3,
                source.split(defaultParam).size - 1
            )
            assertEquals(
                "$name 应逐层透传 ipLocationPosition",
                3,
                source.split("ipLocationPosition = ipLocationPosition").size - 1
            )
            assertTrue("$name 应导入 IpLocationPosition", source.contains("import dev.rippo.app.domain.model.IpLocationPosition"))
        }
        assertEquals(
            "PlaceholderScreens 预览应声明默认参数",
            1,
            placeholder.split(defaultParam).size - 1
        )
        assertEquals(
            "PlaceholderScreens 预览应透传 ipLocationPosition 给 PostCard",
            1,
            placeholder.split("ipLocationPosition = ipLocationPosition").size - 1
        )
        assertTrue(appearance.contains("ipLocationPosition = previewIpLocationPosition"))
        assertTrue(appearance.contains("onIpLocationPositionChange(next)"))
    }

    private fun mainSource(relativePath: String): String =
        File(mainSourceDir(), relativePath).readText(Charsets.UTF_8)

    /** R3-5：导航实现拆分到 RippoRoute.kt / RippoNavigator.kt / routes 目录，校验时合并读取。 */
    private fun navSource(): String {
        val root = File(mainSourceDir(), "dev/rippo/app/ui/navigation")
        val base = listOf("RippoNavGraph.kt", "RippoRoute.kt", "RippoNavigator.kt").map { File(root, it) }
        val routes = File(root, "routes")
            .listFiles { file -> file.isFile && file.extension == "kt" }
            .orEmpty()
            .sortedBy { it.name }
        return (base + routes).joinToString("\n") { it.readText(Charsets.UTF_8) }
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
