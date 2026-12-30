package dev.rippo.app

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoAvatarStyle
import dev.rippo.app.core.designsystem.RippoScrollCollapseState
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPageCard
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.components.PostCardActions
import dev.rippo.app.ui.components.PostCardDisplayOptions
import dev.rippo.app.ui.components.postCardLikeDisplayedCount
import dev.rippo.app.ui.feed.FeedActionResult
import dev.rippo.app.ui.feed.FeedCollapseNestedScrollConnection
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.navigation.rippoAvatarStyleFromName
import dev.rippo.app.ui.viewmodel.FeedUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipFile

/**
 * R3-3 专属单测：Compose 稳定性（config + 模型 @Immutable 注解）、PostCard 参数收敛
 * （PostCardDisplayOptions / PostCardActions 与旧 36 参数重载的渲染/回调等价）、
 * FeedScreen 用覆盖原语替代每帧 `post.copy(...)` 后的乐观赞/藏行为，
 * 以及顶栏收起态下拉刷新的嵌套滚动协作连接。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeedStabilityAndPostCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---- 夹具 ----

    private fun author() = RippoUser(
        id = "u1",
        screenName = "测试博主",
        verified = true,
        mbType = 11,
        mbRank = 6,
        svip = 1,
    )

    private fun basePost(
        id: String = "p1",
        likesCount: Int = 5,
        isLiked: Boolean = false,
        isFavorited: Boolean = false,
        withRetweet: Boolean = true,
        withPageCard: Boolean = true,
        withHotComments: Boolean = true,
    ) = RippoPost(
        id = id,
        author = author(),
        text = "这是一条用于稳定性与参数收敛验证的微博正文",
        createdAt = "5分钟前",
        source = "微博",
        regionName = "上海",
        isEdited = true,
        isTop = true,
        superTopicTag = "Rippo",
        repostsCount = 12,
        commentsCount = 34,
        likesCount = likesCount,
        isLiked = isLiked,
        isFavorited = isFavorited,
        hotCommentPreviews = if (withHotComments) listOf("沙发：好看", "板凳：支持") else emptyList(),
        pageCard = if (withPageCard) {
            RippoPageCard(
                title = "精炼文章标题",
                pageUrl = "https://example.com/article/1",
            )
        } else {
            null
        },
        retweetedPost = if (withRetweet) {
            RippoPost(
                id = "p0",
                author = RippoUser(id = "u0", screenName = "原博主"),
                text = "被转发的原微博正文",
                createdAt = "10分钟前",
                repostsCount = 3,
                commentsCount = 2,
                likesCount = 7,
            )
        } else {
            null
        },
    )

    private fun feedState(post: RippoPost) = FeedUiState(
        groups = listOf(FeedGroup(id = "following", title = "全部关注", isSystem = true)),
        selectedGroupId = "following",
        items = listOf(FeedItem.Post(post)),
    )

    // ---- 稳定性注解（类文件级） ----

    /**
     * `@Immutable` / `@Stable` 在 Compose 里是 `AnnotationRetention.BINARY`，运行期反射
     * （`isAnnotationPresent` / `KClass.annotations`）永远看不到，因此直接校验编译产物
     * 类文件里的注解描述符——也就是 Compose 编译器实际消费的稳定标记。
     */
    private fun declaresComposeStability(type: Class<*>, annotationSimpleName: String): Boolean {
        val descriptor = "Landroidx/compose/runtime/$annotationSimpleName;"
        val bytes = classBytes(type) ?: error("读取不到 ${type.name} 的类文件")
        if (String(bytes, Charsets.ISO_8859_1).contains(descriptor)) return true
        // 若未来 Compose 改为运行期保留注解，则回退到反射判断。
        return type.annotations.any { it.annotationClass.java.name == "androidx.compose.runtime.$annotationSimpleName" }
    }

    private fun classBytes(type: Class<*>): ByteArray? {
        val resource = type.name.replace('.', '/') + ".class"
        type.classLoader?.getResourceAsStream(resource)?.use { stream ->
            val bytes = stream.readBytes()
            if (bytes.isNotEmpty()) return bytes
        }
        val location = type.protectionDomain?.codeSource?.location ?: return null
        val root = File(location.toURI())
        return if (root.isDirectory) {
            File(root, resource).takeIf { it.isFile }?.readBytes()
        } else {
            ZipFile(root).use { zip ->
                zip.getEntry(resource)?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } }
            }
        }
    }

    @Test
    fun postCardOptionsAndActionsCarryStabilityAnnotations() {
        assertTrue(
            "PostCardDisplayOptions 应带 @Immutable（提示 Compose 跳过无变化的参数）",
            declaresComposeStability(PostCardDisplayOptions::class.java, "Immutable"),
        )
        assertTrue(
            "PostCardActions 应带 @Stable（回调集合按引用稳定）",
            declaresComposeStability(PostCardActions::class.java, "Stable"),
        )
        // 负向对照：证明上面的类文件检查不是恒真。
        assertFalse(
            "PostCardDisplayOptions 不应被错标 @Stable",
            declaresComposeStability(PostCardDisplayOptions::class.java, "Stable"),
        )
        assertFalse(
            "未标注的 RippoPreferencesState 不应被检出 @Immutable",
            declaresComposeStability(RippoPreferencesState::class.java, "Immutable"),
        )
    }

    @Test
    fun domainModelsCarryImmutableAnnotation() {
        val models = listOf(
            RippoPost::class.java,
            RippoUser::class.java,
            RippoComment::class.java,
            RippoMedia::class.java,
            RippoPageCard::class.java,
        )
        models.forEach { model ->
            assertTrue(
                "${model.simpleName} 应带 @Immutable 稳定性注解",
                declaresComposeStability(model, "Immutable"),
            )
        }
    }

    @Test
    fun composeCompilerConfig_listsTheAnnotatedDomainModels() {
        val entries = stabilityConfigFile().readLines()
            .map { it.substringBefore("//").trim() }
            .filter { it.isNotEmpty() }
        val expected = listOf(
            "dev.rippo.app.domain.model.RippoUser",
            "dev.rippo.app.domain.model.RippoMedia",
            "dev.rippo.app.domain.model.RippoPageCard",
            "dev.rippo.app.domain.model.RippoPost",
            "dev.rippo.app.domain.model.RippoComment",
        )
        assertTrue("稳定性配置应包含全部已标注模型：$entries", entries.containsAll(expected))
        assertTrue("稳定性配置只应列本应用类型：$entries", entries.all { it.startsWith("dev.rippo.app.") })
    }

    private fun stabilityConfigFile(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(5) {
            val current = dir ?: return@repeat
            listOf(
                File(current, "compose_compiler_config.conf"),
                File(current, "app/compose_compiler_config.conf"),
            ).firstOrNull { it.isFile }?.let { return it }
            dir = current.parentFile
        }
        error("找不到 compose_compiler_config.conf（user.dir=${System.getProperty("user.dir")}）")
    }

    // ---- 分组参数默认值 ----

    @Test
    fun optionsAndActionsDefaultsMatchLegacyOverloadDefaults() {
        val options = PostCardDisplayOptions()
        assertFalse(options.showAbsoluteTime)
        assertTrue(options.showSourceTail)
        assertFalse(options.isReadLater)
        assertEquals(null, options.likedOverride)
        assertEquals(null, options.favoritedOverride)
        assertFalse(options.postLeftIndent)
        assertFalse(options.boldName)
        assertFalse(options.nameFollowsTheme)
        assertFalse(options.showRemarkWithName)
        assertFalse(options.cardStyleDivider)
        assertEquals(RippoAvatarStyle.CIRCLE, options.avatarStyle)
        assertTrue(options.postCardStyle)
        assertTrue(options.showPostActionButtons)
        assertTrue(options.showPostFavoriteButton)
        assertTrue(options.showPostNameIcons)
        assertFalse(options.likeByLongPress)
        assertFalse(options.imageAdaptNightMode)
        assertEquals("AUTO", options.imageLoadQuality)
        assertFalse(options.previewHotComments)
        assertTrue(options.hotCommentPreviews.isEmpty())
        assertEquals(IpLocationPosition.HEADER_SUBLINE, options.ipLocationPosition)
        assertEquals(null, options.fontSizeSp)
        assertEquals(null, options.lineSpacingExtraSp)

        val actions = PostCardActions()
        assertFalse(actions.externallyControlledInteractions)
        assertEquals(null, actions.onAuthorClick)
        assertEquals(null, actions.onRetweetedPostClick)
        assertEquals(null, actions.onMediaClick)
        assertEquals(null, actions.onPageCardClick)
        assertEquals(null, actions.onMentionClick)
        assertEquals(null, actions.onTopicClick)
        assertEquals(null, actions.onLinkClick)
        assertEquals(null, actions.onQuickBlockClick)
        assertEquals(null, actions.onCopyClick)
        assertEquals(null, actions.onLoadLongText)
        assertEquals(null, actions.onOpenLongTextDetail)
        assertEquals(null, actions.onToggleReadLater)
        assertEquals(null, actions.onLikeLongPressHint)
        // 回调默认值为空实现：直接调用不抛错。
        actions.onPostClick(basePost())
        actions.onMoreClick(basePost())
        actions.onRepostClick(basePost())
        actions.onCommentClick(basePost())
        actions.onLikeClick(basePost())
        actions.onBookmarkClick(basePost())
    }

    // ---- 旧重载 vs 分组重载 ----

    @Test
    fun legacyOverload_andGroupedOverload_renderIdentically() {
        val post = basePost()
        var grouped by mutableStateOf(false)
        val cardTopPadding = 6.dp
        val displayOptions = PostCardDisplayOptions(
            showAbsoluteTime = true,
            showSourceTail = false,
            isReadLater = true,
            postLeftIndent = true,
            boldName = true,
            nameFollowsTheme = true,
            showRemarkWithName = true,
            cardStyleDivider = true,
            avatarStyle = RippoAvatarStyle.ROUNDED,
            postCardStyle = false,
            showPostActionButtons = true,
            showPostFavoriteButton = true,
            showPostNameIcons = true,
            likeByLongPress = false,
            imageAdaptNightMode = true,
            imageLoadQuality = "HIGH",
            previewHotComments = true,
            hotCommentPreviews = post.hotCommentPreviews,
            ipLocationPosition = IpLocationPosition.FOOTER_ABOVE,
            fontSizeSp = 16f,
            lineSpacingExtraSp = 2f,
        )
        val actions = PostCardActions(
            onPostClick = {},
            onLikeClick = {},
            onBookmarkClick = {},
            externallyControlledInteractions = true,
            onToggleReadLater = {},
        )
        composeRule.setContent {
            RippoTheme {
                if (grouped) {
                    PostCard(
                        post = post,
                        displayOptions = displayOptions,
                        actions = actions,
                        modifier = Modifier.padding(top = cardTopPadding),
                    )
                } else {
                    PostCard(
                        post = post,
                        modifier = Modifier.padding(top = cardTopPadding),
                        showAbsoluteTime = true,
                        showSourceTail = false,
                        onPostClick = {},
                        onLikeClick = {},
                        onBookmarkClick = {},
                        externallyControlledInteractions = true,
                        isReadLater = true,
                        onToggleReadLater = {},
                        postLeftIndent = true,
                        boldName = true,
                        nameFollowsTheme = true,
                        showRemarkWithName = true,
                        cardStyleDivider = true,
                        avatarStyle = RippoAvatarStyle.ROUNDED,
                        postCardStyle = false,
                        showPostActionButtons = true,
                        showPostFavoriteButton = true,
                        showPostNameIcons = true,
                        likeByLongPress = false,
                        imageAdaptNightMode = true,
                        imageLoadQuality = "HIGH",
                        previewHotComments = true,
                        hotCommentPreviews = post.hotCommentPreviews,
                        ipLocationPosition = IpLocationPosition.FOOTER_ABOVE,
                        fontSizeSp = 16f,
                        lineSpacingExtraSp = 2f,
                    )
                }
            }
        }

        val legacyFingerprint = semanticsFingerprint(
            composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        )
        val legacyTop = composeRule.onNodeWithTag("post_card_p1").fetchSemanticsNode().boundsInRoot.top
        val expectedTop = with(composeRule.density) { cardTopPadding.toPx() }
        assertEquals("modifier 应透传到头卡", expectedTop, legacyTop, 0.5f)
        // 关键节点与文案都在（避免两侧都为空的空断言）。
        assertTrue(legacyFingerprint.any { it.contains("tag=post_card_p1") })
        assertTrue(legacyFingerprint.any { it.contains("tag=action_like_p1") })
        assertTrue(legacyFingerprint.any { it.contains("tag=action_bookmark_p1") })
        assertTrue(legacyFingerprint.any { it.contains("tag=action_more_p1") })
        assertTrue(legacyFingerprint.any { it.contains("tag=post_hot_comments_p1") })
        assertTrue(legacyFingerprint.any { it.contains("tag=repost_stats_p0") })
        assertTrue(legacyFingerprint.any { it.contains("text=5") })
        assertTrue(legacyFingerprint.any { it.contains("text=测试博主") })

        composeRule.runOnIdle { grouped = true }
        composeRule.waitForIdle()

        val groupedFingerprint = semanticsFingerprint(
            composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        )
        val groupedTop = composeRule.onNodeWithTag("post_card_p1").fetchSemanticsNode().boundsInRoot.top
        assertEquals("分组重载的 modifier 语义应与旧重载一致", expectedTop, groupedTop, 0.5f)
        assertEquals(
            "旧 36 参数重载与分组重载应渲染出完全相同的语义树",
            legacyFingerprint,
            groupedFingerprint,
        )
    }

    @Test
    fun legacyOverload_andGroupedOverload_invokeSameCallbacks() {
        // Robolectric 默认窗口较小：去掉转发块，保证操作条与 ⋯ 菜单在可见区域内可点。
        val post = basePost(withRetweet = false)
        var grouped by mutableStateOf(false)
        val events = mutableListOf<String>()
        val actions = PostCardActions(
            onPostClick = { events += "post:${it.id}" },
            onAuthorClick = { events += "author:${it.id}" },
            onRetweetedPostClick = { events += "retweeted:${it.id}" },
            onMediaClick = { _, _ -> events += "media" },
            onPageCardClick = { events += "pageCard:${it.title}" },
            onMentionClick = { events += "mention:$it" },
            onTopicClick = { events += "topic:$it" },
            onLinkClick = { events += "link:$it" },
            onRepostClick = { events += "repost:${it.id}" },
            onCommentClick = { events += "comment:${it.id}" },
            onLikeClick = { events += "like:${it.id}" },
            onBookmarkClick = { events += "bookmark:${it.id}" },
            onQuickBlockClick = { events += "block:${it.id}" },
            onCopyClick = { events += "copy:${it.id}" },
            externallyControlledInteractions = true,
            onToggleReadLater = { events += "readLater:${it.id}" },
            onLikeLongPressHint = { events += "hint" },
        )
        composeRule.setContent {
            RippoTheme {
                if (grouped) {
                    PostCard(
                        post = post,
                        displayOptions = PostCardDisplayOptions(
                            isReadLater = true,
                            previewHotComments = true,
                            hotCommentPreviews = post.hotCommentPreviews,
                        ),
                        actions = actions,
                    )
                } else {
                    PostCard(
                        post = post,
                        onPostClick = actions.onPostClick,
                        onAuthorClick = actions.onAuthorClick,
                        onRetweetedPostClick = actions.onRetweetedPostClick,
                        onMediaClick = actions.onMediaClick,
                        onPageCardClick = actions.onPageCardClick,
                        onMentionClick = actions.onMentionClick,
                        onTopicClick = actions.onTopicClick,
                        onLinkClick = actions.onLinkClick,
                        onRepostClick = actions.onRepostClick,
                        onCommentClick = actions.onCommentClick,
                        onLikeClick = actions.onLikeClick,
                        onBookmarkClick = actions.onBookmarkClick,
                        onQuickBlockClick = actions.onQuickBlockClick,
                        onCopyClick = actions.onCopyClick,
                        externallyControlledInteractions = true,
                        isReadLater = true,
                        onToggleReadLater = actions.onToggleReadLater,
                        onLikeLongPressHint = actions.onLikeLongPressHint,
                        previewHotComments = true,
                        hotCommentPreviews = post.hotCommentPreviews,
                    )
                }
            }
        }

        fun clickAll() {
            composeRule.onNodeWithTag("post_card_p1")
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithTag("post_author_name_p1", useUnmergedTree = true).performClick()
            composeRule.onNodeWithTag("post_super_topic_p1", useUnmergedTree = true).performClick()
            composeRule.onNodeWithTag("page_card_p1", useUnmergedTree = true).performClick()
            composeRule.onNodeWithTag("action_like_p1").performClick()
            composeRule.onNodeWithTag("action_bookmark_p1").performClick()
            composeRule.onNodeWithTag("action_repost_p1").performClick()
            composeRule.onNodeWithTag("action_comment_p1").performClick()
            composeRule.onNodeWithTag("action_more_p1").performClick()
            composeRule.onNodeWithTag("post_menu_copy_p1").performClick()
            composeRule.onNodeWithTag("action_more_p1").performClick()
            composeRule.onNodeWithTag("post_menu_block_p1").performClick()
            composeRule.onNodeWithTag("action_more_p1").performClick()
            composeRule.onNodeWithTag("post_menu_read_later_p1").performClick()
            composeRule.waitForIdle()
        }

        clickAll()
        val legacyEvents = events.toList()
        events.clear()

        composeRule.runOnIdle { grouped = true }
        composeRule.waitForIdle()
        clickAll()
        val groupedEvents = events.toList()

        assertEquals(
            listOf(
                "post:p1",
                "author:p1",
                "topic:Rippo",
                "pageCard:精炼文章标题",
                "like:p1",
                "bookmark:p1",
                "repost:p1",
                "comment:p1",
                "copy:p1",
                "block:p1",
                "readLater:p1",
            ),
            legacyEvents,
        )
        assertEquals("分组重载应触发与旧重载完全相同的回调序列", legacyEvents, groupedEvents)
    }

    // ---- DisplayOptions 覆盖原语 ----

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun displayOptionsOverrides_driveLikeCountAndFavoriteIcon() {
        val post = basePost(likesCount = 5, isLiked = false, isFavorited = false)
        var likedOverride by mutableStateOf<Boolean?>(true)
        var favoritedOverride by mutableStateOf<Boolean?>(false)
        val likeClicks = mutableListOf<RippoPost>()
        val bookmarkClicks = mutableListOf<RippoPost>()
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = post,
                    displayOptions = PostCardDisplayOptions(
                        likedOverride = likedOverride,
                        favoritedOverride = favoritedOverride,
                    ),
                    actions = PostCardActions(
                        externallyControlledInteractions = true,
                        onLikeClick = { likeClicks += it },
                        onBookmarkClick = { bookmarkClicks += it },
                    ),
                )
            }
        }

        // 服务端 likesCount=5 / isLiked=false；likedOverride=true → 乐观 +1 显示 6。
        assertEquals(
            6,
            postCardLikeDisplayedCount(serverCount = 5, serverLiked = false, localLiked = true),
        )
        composeRule.onNodeWithText("6").assertIsDisplayed()
        val inactiveFavorite = iconPixels("action_bookmark_icon_p1")

        // 点收藏：回调仍拿到原始 post 实例（未被拷贝重建），展示态由覆盖原语驱动。
        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        composeRule.waitForIdle()
        assertEquals(1, bookmarkClicks.size)
        assertSame(post, bookmarkClicks.single())
        assertFalse(post.isFavorited)

        // favoritedOverride=true → 收藏图标转为激活态（像素随之变化）。
        composeRule.runOnIdle { favoritedOverride = true }
        composeRule.waitForIdle()
        val activeFavorite = iconPixels("action_bookmark_icon_p1")
        assertFalse(
            "favoritedOverride 应改变收藏图标激活态",
            inactiveFavorite.contentEquals(activeFavorite),
        )

        // likedOverride 置空回落到 post.isLiked=false → 计数显示 5；点赞回调同样拿原始实例。
        composeRule.runOnIdle { likedOverride = null }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("5").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.waitForIdle()
        assertSame(post, likeClicks.single())
        assertFalse(post.isLiked)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun displayOverrides_renderSameCardAsLegacyFeedPostCopy() {
        val base = basePost(likesCount = 56)
        var useOverrides by mutableStateOf(false)
        val legacyCopy = base.copy(isLiked = true, isFavorited = true, likesCount = 57)
        composeRule.setContent {
            RippoTheme {
                if (useOverrides) {
                    PostCard(
                        post = base,
                        displayOptions = PostCardDisplayOptions(
                            likedOverride = true,
                            favoritedOverride = true,
                        ),
                        actions = PostCardActions(externallyControlledInteractions = true),
                    )
                } else {
                    PostCard(
                        post = legacyCopy,
                        externallyControlledInteractions = true,
                    )
                }
            }
        }

        val legacyFingerprint = semanticsFingerprint(
            composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        )
        val legacyLikeIcon = iconPixels("action_like_icon_p1")
        val legacyFavoriteIcon = iconPixels("action_bookmark_icon_p1")
        composeRule.onNodeWithText("57").assertIsDisplayed()

        composeRule.runOnIdle { useOverrides = true }
        composeRule.waitForIdle()

        val overrideFingerprint = semanticsFingerprint(
            composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        )
        val overrideLikeIcon = iconPixels("action_like_icon_p1")
        val overrideFavoriteIcon = iconPixels("action_bookmark_icon_p1")
        composeRule.onNodeWithText("57").assertIsDisplayed()

        assertEquals(
            "覆盖原语（post 保持原实例 + liked/favoritedOverride）应与旧 post.copy 渲染一致",
            legacyFingerprint,
            overrideFingerprint,
        )
        assertTrue("点赞激活图标应与旧 copy 路径一致", legacyLikeIcon.contentEquals(overrideLikeIcon))
        assertTrue(
            "收藏激活图标应与旧 copy 路径一致",
            legacyFavoriteIcon.contentEquals(overrideFavoriteIcon),
        )
    }

    // ---- FeedScreen ----

    @Test
    fun feedScreen_likeAndFavoriteDriveDisplayOverrides_keepingOriginalPostInstance() {
        // 列表项保持精简，确保操作条在 Robolectric 默认窗口内可见可点。
        val post = basePost(
            likesCount = 56,
            withRetweet = false,
            withPageCard = false,
            withHotComments = false,
        )
        val likeSnapshots = mutableListOf<RippoPost>()
        var likeComplete: FeedActionResult? = null
        val favoriteSnapshots = mutableListOf<RippoPost>()
        var favoriteComplete: FeedActionResult? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = feedState(post),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onLikeClick = { clicked, onResult ->
                        likeSnapshots += clicked
                        likeComplete = onResult
                    },
                    onBookmarkClick = { clicked, onResult ->
                        favoriteSnapshots += clicked
                        favoriteComplete = onResult
                    },
                )
            }
        }

        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.waitForIdle()

        assertEquals(1, likeSnapshots.size)
        // 点击回调继续拿到原 post 的内容（isLiked 取点击前有效快照，likesCount 不预先加减）。
        assertEquals("p1", likeSnapshots.single().id)
        assertFalse(likeSnapshots.single().isLiked)
        assertEquals(56, likeSnapshots.single().likesCount)
        // 列表项改由 DisplayOptions.likedOverride 展示乐观 +1，不重建/改写源 post。
        composeRule.onNodeWithText("57").assertIsDisplayed()
        assertFalse(post.isLiked)
        assertEquals(56, post.likesCount)

        composeRule.runOnIdle { likeComplete?.invoke(true) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("57").assertIsDisplayed()

        // 已乐观 +1 后再点：点击前快照 isLiked=true，乐观态回到基线 → 计数回到 56。
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.waitForIdle()
        assertEquals(2, likeSnapshots.size)
        assertTrue(likeSnapshots[1].isLiked)
        assertEquals(56, likeSnapshots[1].likesCount)
        composeRule.onNodeWithText("56").assertIsDisplayed()
        assertFalse(post.isLiked)

        // 收藏同一路径：乐观激活后再次点击，点击前快照 isFavorited=true。
        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        composeRule.waitForIdle()
        assertEquals(1, favoriteSnapshots.size)
        assertFalse(favoriteSnapshots.single().isFavorited)
        composeRule.runOnIdle { favoriteComplete?.invoke(true) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        composeRule.waitForIdle()
        assertEquals(2, favoriteSnapshots.size)
        assertTrue(favoriteSnapshots[1].isFavorited)
        assertFalse(post.isFavorited)
    }

    @Test
    fun feedScreen_avatarStyleResolvedFromName_appliedToListItems() {
        assertEquals(RippoAvatarStyle.ROUNDED, rippoAvatarStyleFromName("ROUNDED"))
        assertEquals(RippoAvatarStyle.HIDDEN, rippoAvatarStyleFromName(" hidden "))
        assertEquals(RippoAvatarStyle.CIRCLE, rippoAvatarStyleFromName("bogus"))

        val post = basePost()
        var avatarStyle by mutableStateOf("HIDDEN")
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = feedState(post),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    postAvatarStyle = avatarStyle,
                )
            }
        }

        // 提到 items 外层解析后的头像样式同样作用于列表项：HIDDEN 不渲染头像节点。
        composeRule.onNodeWithTag("post_card_p1").assertExists()
        composeRule.onNodeWithTag("post_author_p1", useUnmergedTree = true).assertDoesNotExist()

        composeRule.runOnIdle { avatarStyle = "ROUNDED" }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("post_author_p1", useUnmergedTree = true).assertExists()
    }

    // ---- 顶栏收起态下拉刷新的嵌套滚动协作 ----

    @Test
    fun collapseNestedScrollConnection_letsPullToRefreshWinWhenListAtTop() {
        val density = Density(2f)
        // 46dp * 2 = 92px：顶栏完全收起态。
        fun collapsedBar(): RippoScrollCollapseState =
            RippoScrollCollapseState(expandedHeight = 46.dp, collapsedHeight = 0.dp, density = density)
                .apply { collapseFully() }

        val topList = LazyListState(0, 0)

        // 列表贴顶 + 下拉：折叠连接放行增量给 PullToRefreshBox，并标记 nearTop / 推进活动版本。
        val barAtTop = collapsedBar()
        assertEquals(92f, barAtTop.collapseOffsetPx, 0f)
        val atTopConnection = FeedCollapseNestedScrollConnection(barAtTop, topList)
        val consumedAtTop = atTopConnection.onPreScroll(Offset(0f, 40f), NestedScrollSource.UserInput)
        assertEquals("贴顶下拉不应先被折叠连接吃掉增量", 0f, consumedAtTop.y, 0f)
        assertEquals("顶栏应保持收起，把下拉让给刷新指示器", 92f, barAtTop.collapseOffsetPx, 0f)
        assertTrue("贴顶下拉应标记 nearTop，供停滚吸附展开顶栏", barAtTop.nearTop)
        assertTrue("需推进滚动活动版本以触发停滚吸附", barAtTop.scrollActivityVersion > 0)

        // 列表未贴顶：中段下拉仍委托折叠连接先展开顶栏。
        val scrolledList = LazyListState(firstVisibleItemIndex = 2, firstVisibleItemScrollOffset = 10)
        val barMidList = collapsedBar()
        val midListConnection = FeedCollapseNestedScrollConnection(barMidList, scrolledList)
        val consumedMid = midListConnection.onPreScroll(Offset(0f, 40f), NestedScrollSource.UserInput)
        assertEquals(40f, consumedMid.y, 0f)
        assertEquals(52f, barMidList.collapseOffsetPx, 0f)

        // 上滑折叠照旧委托。
        val expandedBar = RippoScrollCollapseState(46.dp, 0.dp, density)
        val upwardConnection = FeedCollapseNestedScrollConnection(expandedBar, topList)
        val consumedUp = upwardConnection.onPreScroll(Offset(0f, -30f), NestedScrollSource.UserInput)
        assertEquals(-30f, consumedUp.y, 0f)
        assertEquals(30f, expandedBar.collapseOffsetPx, 0f)

        // onPostScroll 原样委托（松开/过滚时把余量回流给顶栏展开）。
        val barPostScroll = collapsedBar()
        val postScrollConnection = FeedCollapseNestedScrollConnection(barPostScroll, scrolledList)
        val consumedPost = postScrollConnection.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, 30f),
            source = NestedScrollSource.UserInput,
        )
        assertEquals(30f, consumedPost.y, 0f)
        assertEquals(62f, barPostScroll.collapseOffsetPx, 0f)
    }

    // ---- 语义树 / 像素辅助 ----

    private fun semanticsFingerprint(root: SemanticsNode): List<String> {
        val lines = mutableListOf<String>()
        fun visit(node: SemanticsNode, depth: Int) {
            val config = node.config
            val parts = buildList {
                config.getOrNull(SemanticsProperties.TestTag)?.let { add("tag=$it") }
                config.getOrNull(SemanticsProperties.Text)?.let { texts ->
                    add("text=" + texts.joinToString("|") { it.text })
                }
                config.getOrNull(SemanticsProperties.ContentDescription)?.let { descriptions ->
                    add("cd=" + descriptions.joinToString("|"))
                }
                config.getOrNull(SemanticsProperties.Role)?.let { add("role=$it") }
                config.getOrNull(SemanticsActions.OnClick)?.let { add("click") }
                config.getOrNull(SemanticsActions.OnLongClick)?.let { add("longClick") }
            }
            lines += "  ".repeat(depth) + parts.joinToString(",")
            node.children.forEach { visit(it, depth + 1) }
        }
        visit(root, 0)
        return lines
    }

    private fun iconPixels(tag: String): IntArray =
        composeRule.onNodeWithTag(tag, useUnmergedTree = true)
            .captureToImage()
            .toPixelMap()
            .buffer
}
