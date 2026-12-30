package dev.rippo.app.ui.navigation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1 导航层接线守卫（源码守卫，风格对齐 Wave6DWiringTest）：
 * - P1-4：通知点击携带 commentId → RippoRoute.PostDetail(targetCommentId) → PostDetailUiState；
 *   通知入口不叠加 focusComments，卡片评论图标仍保留 focusComments=true；
 * - P1-3a：分组页纯 state FeedScreen 调用接入断档补拉（fillGap）；
 * - P1-3b：Discover 的 isLoading 走状态 copy 透传，不改调用签名。
 */
class P1WiringTest {

    @Test
    fun postDetailRoute_declaresTargetCommentIdAndPassesIntoUiState() {
        val nav = navSource()
        val routeDecl = block(nav, "data class PostDetail(", ") : RippoRoute")
        assertTrue(
            "PostDetail 路由应声明 targetCommentId 且默认 null（旧调用兼容）",
            routeDecl.contains("val targetCommentId: String? = null"),
        )
        assertTrue(
            "targetCommentId 应位于 focusComments 之后",
            routeDecl.indexOf("targetCommentId") > routeDecl.indexOf("focusComments"),
        )

        val compactNav = compact(nav)
        // R3-5：路由分支内容已拆到 routes/AuthDetailRoutes.kt 的 PostDetailRouteBody，
        // 改为在该函数块内核对（路由标记本身仍在 RippoRouteHost.kt 的 when 分支）。
        val detailBranch = block(compactNav, "fun PostDetailRouteBody(", "@Composable")
        assertTrue(
            "PostDetail 渲染分支应把 route.targetCommentId 传入 PostDetailUiState",
            detailBranch.contains("targetCommentId = route.targetCommentId"),
        )
        assertTrue(
            "卡片评论入口的 focusComments 接线保持不变",
            detailBranch.contains("focusCommentsOnEnter = route.focusComments"),
        )

        val detailScreen = mainSource("dev/rippo/app/ui/detail/PostDetailScreen.kt")
        assertTrue(
            "PostDetailUiState 应携带 targetCommentId",
            detailScreen.contains("val targetCommentId: String? = null"),
        )
        assertTrue(
            "通知路径仅由 targetCommentId effect 定位，focusComments effect 遇目标评论提前返回避免互相取消",
            detailScreen.contains("if (targetCommentId != null) return@LaunchedEffect"),
        )
    }

    @Test
    fun openPostById_forwardsTargetCommentIdOnCachedAndPlaceholderPaths() {
        val nav = navSource()
        val openBlock = block(nav, "fun openPostById(postId: String", "/** 转发原博统一入口")
        assertTrue(
            "openPostById 应新增可选参数 targetCommentId 且默认 null",
            openBlock.contains("fun openPostById(postId: String, targetCommentId: String? = null)"),
        )
        assertTrue(
            "缓存命中路径应透传 targetCommentId",
            openBlock.contains("pushRoute(RippoRoute.PostDetail(cached, targetCommentId = targetCommentId))"),
        )
        assertTrue(
            "占位帖子路径应透传 targetCommentId",
            openBlock.contains(
                "pushRoute(RippoRoute.PostDetail(placeholderPost, targetCommentId = targetCommentId))"
            ),
        )
    }

    @Test
    fun messageCallbacks_passNotificationCommentIdIntoOpenPostById() {
        val nav = navSource()
        val callbacks = block(nav, "fun buildMessageCallbacks(): MessageCallbacks", "\n}\n")
        assertEquals(
            "三条通知入口都应把 item.commentId（空串转 null）传给 openPostById",
            3,
            Regex("openPostById\\(item\\.postId, item\\.commentId\\.ifBlank \\{ null \\}\\)")
                .findAll(callbacks).count(),
        )
        listOf("onMentionClick", "onCommentClick", "onLikeClick").forEach { entry ->
            assertTrue(
                "$entry 应保留 postId 非空才跳转的行为",
                Regex("$entry = \\{ item -> if \\(item\\.postId\\.isNotBlank\\(\\)\\) \\{ openPostById")
                    .containsMatchIn(compact(callbacks)),
            )
        }
        assertFalse(
            "通知入口不得再叠加 focusComments = true（由 targetCommentId 定位接管）",
            callbacks.contains("focusComments = true"),
        )
    }

    @Test
    fun groupsPageFeedScreen_wiresGapPromptToFillGap() {
        val nav = navSource()
        val compactNav = compact(nav)
        assertTrue(
            "分组页应使用实际 groupId 变量 groupsPageGroupId",
            compactNav.contains("val groupsPageGroupId = feedState.groupsPageSelectedGroupId"),
        )
        val pureStateCallCount = Regex("FeedScreen\\( state =").findAll(compactNav).count()
        assertEquals("RippoNavGraph 中纯 state FeedScreen 仅分组 pager 一处", 1, pureStateCallCount)

        val groupsCall = block(compactNav, "FeedScreen( state = groupsPageState,", "UiBottomTab.")
        assertTrue(
            "分组页纯 state FeedScreen 应接入 onGapPromptClick 并调用 fillGap(该页 groupId)",
            groupsCall.contains("onGapPromptClick = { feedViewModel.fillGap(groupsPageGroupId) }"),
        )
        assertFalse(
            "分组页不应误用首页 viewModel 重载",
            groupsCall.contains("viewModel = feedViewModel"),
        )

        val feedViewModel = mainSource("dev/rippo/app/ui/viewmodel/FeedViewModel.kt")
        assertTrue(
            "FeedViewModel.fillGap 应为公开方法且默认参数可用",
            feedViewModel.contains("fun fillGap(groupId: String = mutableState.value.selectedGroupId)"),
        )
        assertFalse(
            "fillGap 不得被声明为 private/internal",
            feedViewModel.contains("private fun fillGap(") || feedViewModel.contains("internal fun fillGap("),
        )
    }

    @Test
    fun existingMainWiring_staysIntact() {
        val nav = navSource()
        val compactNav = compact(nav)

        assertTrue(
            "首页分组 FeedScreen 仍走 ViewModel 重载（自动接 fillGap 与边界点击）",
            compactNav.contains("FeedScreen( viewModel = feedViewModel,"),
        )
        assertEquals(
            "卡片评论图标入口（首页/分组 Feed、用户主页、超话、搜索结果、我的主页）仍全部 focusComments = true",
            6,
            Regex(
                "onCommentClick = \\{ post -> pushRoute\\(RippoRoute\\.PostDetail\\(post, focusComments = true\\)\\) \\}"
            ).findAll(compactNav).count(),
        )
        assertFalse(
            "卡片评论图标不得回退到 Compose(COMMENT)",
            nav.contains("RippoRoute.Compose(ComposeMode.COMMENT"),
        )

        val feedScreen = mainSource("dev/rippo/app/ui/feed/FeedScreen.kt")
        assertTrue(
            "FeedScreen ViewModel 重载默认把 GapPrompt 接到 viewModel.fillGap",
            compact(feedScreen).contains("onGapPromptClick = onGapPromptClick ?: { item -> viewModel.fillGap(item.groupId) }"),
        )
        assertTrue(
            "FeedScreen 纯 state 重载保留 onGapPromptClick 可选参数",
            feedScreen.contains("onGapPromptClick: ((FeedItem.GapPrompt) -> Unit)? = null"),
        )

        val discoverScreen = mainSource("dev/rippo/app/ui/discover/DiscoverScreen.kt")
        assertTrue(
            "DiscoverUiState 的 isLoading 字段存在，RippoNavGraph 的 copy 自动携带",
            discoverScreen.contains("val isLoading: Boolean = false"),
        )
    }

    // ---- 源码读取与分块辅助 ----

    /** R3-5：导航实现拆分到 RippoRoute.kt / RippoNavigator.kt / routes 目录，校验时合并读取。 */
    private fun navSource(): String {
        val root = File(mainSourceDir(), "dev/rippo/app/ui/navigation")
        val base = listOf("RippoNavGraph.kt", "RippoRoute.kt", "RippoNavigator.kt").map { File(root, it) }
        val routes = File(root, "routes")
            .listFiles { file -> file.isFile && file.extension == "kt" }
            .orEmpty()
            .sortedBy { it.name }
        return (base + routes).joinToString("\n") {
            it.readText(Charsets.UTF_8).replace("\r\n", "\n")
        }
    }

    private fun compact(source: String): String = source.replace(Regex("\\s+"), " ")

    private fun block(source: String, startMarker: String, endMarker: String): String {
        val start = source.indexOf(startMarker)
        assertTrue("缺少起始标记：$startMarker", start >= 0)
        val end = source.indexOf(endMarker, start + startMarker.length)
        assertTrue("缺少结束标记：$endMarker（起始 $startMarker）", end > start)
        return source.substring(start, end)
    }

    private fun routeBlock(compactNav: String, marker: String): String {
        val start = compactNav.indexOf(marker)
        assertTrue("缺少路由块 $marker", start >= 0)
        val next = compactNav.indexOf("is RippoRoute.", start + marker.length)
        return compactNav.substring(start, if (next > start) next else compactNav.length)
    }

    private fun mainSource(relativePath: String): String =
        File(mainSourceDir(), relativePath).readText(Charsets.UTF_8)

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
