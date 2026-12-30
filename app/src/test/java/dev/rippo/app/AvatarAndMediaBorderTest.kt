package dev.rippo.app

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.compose.AsyncImagePainter
import coil3.decode.DataSource
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import coil3.request.crossfadeMillis
import dev.rippo.app.core.designsystem.RIPPO_AVATAR_VERIFIED_BADGE_RING_WIDTH
import dev.rippo.app.core.designsystem.RIPPO_AVATAR_VERIFIED_BADGE_SCALE
import dev.rippo.app.core.designsystem.RIPPO_MEDIA_THUMBNAIL_BORDER_WIDTH
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoMediaGrid
import dev.rippo.app.core.designsystem.buildRippoAvatarImageRequest
import dev.rippo.app.core.designsystem.rippoAvatarCachedInMemory
import dev.rippo.app.core.designsystem.rippoAvatarImageReady
import dev.rippo.app.core.designsystem.rippoAvatarVerifiedBadgeColor
import dev.rippo.app.core.designsystem.rippoAvatarVerifiedBadgeSize
import dev.rippo.app.core.designsystem.rippoMediaThumbnailBorderColor
import dev.rippo.app.core.theme.RippoAmoledThemeTokens
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.RippoMedia
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/**
 * R1-2 头像防闪与媒体描边回归测试（真测根因，不写空断言）：
 * - 头像：去掉 `mutableStateOf(false)` 首帧闪字，改按 Coil `AsyncImagePainter` 状态 + 稳定
 *   `ImageRequest`（`crossfade(false)`、`memoryCacheKey(avatarUrl)`），并预查内存缓存；
 * - 认证 V 角标：`size * 0.32f` 且限制 12–14dp，1.5dp 同色（所在面 surface）描边环；
 * - `RippoApp.newImageLoader()`：显式 MemoryCache（25% + 强引用）、DiskCache（256 MB）、
 *   全局 `crossfade(false)`；
 * - 媒体网格：每张缩略图补 0.5dp `tokens.hairline` 内描边。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AvatarAndMediaBorderTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var testLoader: ImageLoader? = null

    @Before
    fun setUp() {
        SingletonImageLoader.reset()
    }

    @After
    fun tearDown() {
        testLoader?.shutdown()
        testLoader = null
        SingletonImageLoader.reset()
    }

    private fun appContext(): Context = ApplicationProvider.getApplicationContext()

    /**
     * 只带内存缓存、不带任何 fetcher/decoder 的离线 ImageLoader：
     * 预置缓存命中 → 直接 Success；未命中 → 无 fetcher 立即 Error，全程不触网。
     */
    private fun installCacheOnlyLoader(cacheUrl: String?): ImageLoader {
        val context = appContext()
        val memoryCache = MemoryCache.Builder()
            .maxSizePercent(context, 0.25)
            .strongReferencesEnabled(true)
            .build()
        if (cacheUrl != null) {
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            memoryCache.set(
                MemoryCache.Key(cacheUrl),
                MemoryCache.Value(bitmap.asImage()),
            )
        }
        val loader = ImageLoader.Builder(context)
            .components(ComponentRegistry())
            .memoryCache(memoryCache)
            .build()
        testLoader = loader
        SingletonImageLoader.setUnsafe(loader)
        return loader
    }

    private fun sampleImage(id: String): RippoMedia = RippoMedia(
        id = id,
        type = MediaType.IMAGE,
        thumbnailUrl = "",
        originalUrl = "",
        width = 1080,
        height = 1440,
    )

    // ---- 1. 头像首帧 / 状态判定根因 ----

    @Test
    fun avatarRequest_isStableAcrossRebuilds_andPinsUrlCacheKeyWithoutCrossfade() {
        val context = appContext()
        val url = "https://tvax1.sinaimg.cn/crop.0.0.1.1.180/rippo-avatar-a.jpg"
        val first = buildRippoAvatarImageRequest(context, url, 96)
        val second = buildRippoAvatarImageRequest(context, url, 96)

        // 同输入重建出等价请求：配合 remember(avatarUrl, sizePx) 不会在重组时重启图片请求。
        assertEquals(first, second)
        assertEquals(url, first.data)
        assertEquals("内存缓存键必须固定取 avatarUrl，跨尺寸/入口共享命中", url, first.memoryCacheKey)
        assertEquals("头像请求必须关闭 crossfade，命中即直出", 0, first.crossfadeMillis)
        assertEquals(0, second.crossfadeMillis)

        val other = buildRippoAvatarImageRequest(context, url.replace("a.jpg", "b.jpg"), 96)
        assertNotEquals(first, other)
        assertNotEquals(first.memoryCacheKey, other.memoryCacheKey)

        // 反向校验：crossfade(true) 的请求会得到正毫秒数，证明上面的 0 断言有区分力。
        val crossfaded = ImageRequest.Builder(context).data(url).crossfade(true).build()
        assertTrue("crossfade(true) 应产生正的毫秒数", crossfaded.crossfadeMillis > 0)
    }

    @Test
    fun avatarImageReady_usesMemoryCacheHitOnFirstFrame_andPainterSuccessAfterLoad() {
        val url = "https://tvax1.sinaimg.cn/crop.0.0.1.1.180/rippo-avatar-ready.jpg"
        val request = buildRippoAvatarImageRequest(appContext(), url, 84)
        val bitmapImage = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).asImage()
        val success = AsyncImagePainter.State.Success(
            painter = ColorPainter(Color.Gray),
            result = SuccessResult(
                image = bitmapImage,
                request = request,
                dataSource = DataSource.MEMORY_CACHE,
            ),
        )
        val error = AsyncImagePainter.State.Error(
            painter = null,
            result = ErrorResult(image = null, request = request, throwable = IllegalStateException("boom")),
        )

        // 首帧根因：painter 还是 Empty，但内存缓存已命中 → 直接按“已加载”处理，不画兜底首字。
        assertTrue(rippoAvatarImageReady(url, AsyncImagePainter.State.Empty, cachedInMemory = true))
        // 首帧：缓存未命中 → 允许兜底首字，等异步结果。
        assertFalse(rippoAvatarImageReady(url, AsyncImagePainter.State.Empty, cachedInMemory = false))
        assertFalse(rippoAvatarImageReady(url, AsyncImagePainter.State.Loading(null), cachedInMemory = false))
        // 异步成功 → 隐藏兜底首字（即使首帧没命中缓存）。
        assertTrue(rippoAvatarImageReady(url, success, cachedInMemory = false))
        assertTrue(rippoAvatarImageReady(url, success, cachedInMemory = true))
        // 失败 → 保留兜底首字。
        assertFalse(rippoAvatarImageReady(url, error, cachedInMemory = false))
        // 无头像地址 → 永远兜底。
        assertFalse(rippoAvatarImageReady("", success, cachedInMemory = true))
        assertFalse(rippoAvatarImageReady("   ", AsyncImagePainter.State.Empty, cachedInMemory = true))
    }

    @Test
    fun avatar_memoryCacheHit_hidesFallbackLetterOnFirstComposition() {
        val url = "https://tvax1.sinaimg.cn/crop.0.0.1.1.180/rippo-avatar-cached.jpg"
        val loader = installCacheOnlyLoader(cacheUrl = url)
        assertTrue("预置的内存缓存应能被头像命中查询识别", rippoAvatarCachedInMemory(loader, url))
        assertFalse("空地址不应命中内存缓存", rippoAvatarCachedInMemory(loader, ""))

        composeRule.setContent {
            RippoTheme {
                RippoAvatar(screenName = "缓存博主", avatarUrl = url, size = 42.dp)
            }
        }
        composeRule.waitForIdle()

        // 缓存命中时任何时刻都不应出现兜底首字（首帧即隐藏）。
        composeRule.onNodeWithTag("rippo_avatar_fallback_text", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun avatar_cacheMiss_keepsFallbackLetterUntilImageLoads() {
        val url = "https://tvax1.sinaimg.cn/crop.0.0.1.1.180/rippo-avatar-miss.jpg"
        val loader = installCacheOnlyLoader(cacheUrl = null)
        assertFalse("未预置缓存时不应命中", rippoAvatarCachedInMemory(loader, url))

        composeRule.setContent {
            RippoTheme {
                RippoAvatar(screenName = "未命中博主", avatarUrl = url, size = 42.dp)
            }
        }
        composeRule.waitForIdle()

        // 离线 loader 无 fetcher → 请求失败，兜底首字必须保留。
        composeRule.onNodeWithTag("rippo_avatar_fallback_text", useUnmergedTree = true)
            .assertExists()
            .assertTextEquals("未")
    }

    @Test
    fun avatarSource_removesFirstFrameMutableStateFlash_andUsesPainterStateWithStableRequest() {
        val source = File(
            mainSourceDir(),
            "dev/rippo/app/core/designsystem/RippoAvatar.kt",
        ).readText()

        assertFalse(
            "不得再以 mutableStateOf(false) 初始化加载态（首帧闪首字根因）",
            source.contains("mutableStateOf(false)"),
        )
        assertFalse(
            "不得再用 onSuccess 回调翻 imageLoaded 标志",
            source.contains("onSuccess = { imageLoaded"),
        )
        assertTrue("需使用 rememberAsyncImagePainter", source.contains("rememberAsyncImagePainter("))
        assertTrue("需收集 painter.state", source.contains("collectAsStateWithLifecycle()"))
        assertTrue(
            "需按 AsyncImagePainter.State.Success 判断图片成功",
            source.contains("painterState is AsyncImagePainter.State.Success"),
        )
        assertTrue("请求需按 (avatarUrl, sizePx) remember 保持稳定", source.contains("remember(avatarUrl, sizePx)"))
        assertTrue("请求需固定 memoryCacheKey(avatarUrl)", source.contains(".memoryCacheKey(avatarUrl)"))
        assertTrue("请求需关闭 crossfade", source.contains(".crossfade(false)"))
        assertTrue("需预查 Coil 内存缓存命中以跳过首帧首字", source.contains("rippoAvatarCachedInMemory("))
        assertTrue("认证角标需走 0.32f + 12~14dp 限幅函数", source.contains("rippoAvatarVerifiedBadgeSize(size)"))
        assertTrue(
            "认证角标需 1.5dp 同色描边环（border + 环宽常量）",
            source.contains(".border(") &&
                source.contains("RIPPO_AVATAR_VERIFIED_BADGE_RING_WIDTH") &&
                source.contains("badgeRingColor"),
        )
    }

    // ---- 2. 认证 V 角标尺寸 + 描边环 ----

    @Test
    fun avatarVerifiedBadge_uses032ScaleClampedTo12To14Dp_andKeepsColorRules() {
        assertEquals(0.32f, RIPPO_AVATAR_VERIFIED_BADGE_SCALE, 0.0001f)
        assertEquals(1.5f, RIPPO_AVATAR_VERIFIED_BADGE_RING_WIDTH.value, 0.0001f)

        // 20dp * 0.32 = 6.4 → 下限 12dp；40dp → 12.8dp；42dp → 13.44dp；72dp * 0.32 = 23.04 → 上限 14dp。
        assertEquals(12f, rippoAvatarVerifiedBadgeSize(20.dp).value, 0.001f)
        assertEquals(12.8f, rippoAvatarVerifiedBadgeSize(40.dp).value, 0.001f)
        assertEquals(13.44f, rippoAvatarVerifiedBadgeSize(42.dp).value, 0.001f)
        assertEquals(14f, rippoAvatarVerifiedBadgeSize(72.dp).value, 0.001f)
        for (avatarSize in listOf(16, 24, 36, 44, 52, 64, 72, 96)) {
            val badge = rippoAvatarVerifiedBadgeSize(avatarSize.dp).value
            assertTrue("avatar=${avatarSize}dp 的角标 ${badge}dp 应落在 12~14dp", badge in 12f..14f)
            assertTrue("角标不应再是旧的 0.42f（${avatarSize * 0.42f}dp）", badge <= 14f)
        }

        val accent = Color(0xFF1677FF)
        assertEquals(Color(0xFF3B82F6), rippoAvatarVerifiedBadgeColor(verifiedType = 2, verifiedTypeExt = 0, accent = accent))
        assertEquals(Color(0xFFC9962E), rippoAvatarVerifiedBadgeColor(verifiedType = 0, verifiedTypeExt = 1, accent = accent))
        assertEquals(Color(0xFFE58A1F), rippoAvatarVerifiedBadgeColor(verifiedType = 0, verifiedTypeExt = 0, accent = accent))
        assertEquals(accent, rippoAvatarVerifiedBadgeColor(verifiedType = -1, verifiedTypeExt = 0, accent = accent))
    }

    @Test
    fun avatarVerifiedBadge_rendersScaledSizeAt42dp() {
        composeRule.setContent {
            RippoTheme {
                RippoAvatar(
                    screenName = "认证博主",
                    avatarUrl = "",
                    size = 42.dp,
                    verified = true,
                    verifiedType = 0,
                )
            }
        }
        val bounds = composeRule.onNodeWithTag("rippo_avatar_verified_badge", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val width = bounds.right.value - bounds.left.value
        val height = bounds.bottom.value - bounds.top.value
        // 42 * 0.32 = 13.44dp；旧 0.42f 为 17.64dp。
        assertTrue("角标宽应≈13.44dp（实际 ${width}dp）", abs(width - 13.44f) <= 0.6f)
        assertTrue("角标高应≈13.44dp（实际 ${height}dp）", abs(height - 13.44f) <= 0.6f)
        assertTrue("角标必须明显小于旧的 0.42f 尺寸（实际 ${width}dp）", width < 42f * 0.42f - 2f)
        composeRule.onNodeWithContentDescription("已认证", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun avatarVerifiedBadge_capsAt14dpOnLargeAvatar() {
        composeRule.setContent {
            RippoTheme {
                RippoAvatar(
                    screenName = "大头像博主",
                    avatarUrl = "",
                    size = 72.dp,
                    verified = true,
                )
            }
        }
        val bounds = composeRule.onNodeWithTag("rippo_avatar_verified_badge", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val width = bounds.right.value - bounds.left.value
        assertTrue("72dp 头像角标应封顶 14dp（实际 ${width}dp）", abs(width - 14f) <= 0.6f)
    }

    // ---- 3. RippoApp.newImageLoader 缓存与全局 crossfade ----

    @Test
    fun newImageLoader_configuresExplicitMemoryDiskCacheAndGlobalCrossfadeOff() {
        val app = ApplicationProvider.getApplicationContext<RippoApp>()
        val loader = app.newImageLoader(app)
        try {
            // 内存缓存：显式配置，25%（20%~25% 区间）+ 强引用。
            assertTrue(
                "内存缓存比例应在 20%~25% 区间",
                RIPPO_IMAGE_MEMORY_CACHE_PERCENT >= 0.20 && RIPPO_IMAGE_MEMORY_CACHE_PERCENT <= 0.25,
            )
            val memoryCache = loader.memoryCache
            assertNotNull("newImageLoader 必须显式挂载 MemoryCache", memoryCache)
            val activityManager = app.getSystemService(ActivityManager::class.java)
            val totalMemoryBytes = activityManager.memoryClass.toLong() * 1024L * 1024L
            val expectedMax = (RIPPO_IMAGE_MEMORY_CACHE_PERCENT * totalMemoryBytes).toLong()
            assertEquals("MemoryCache 上限应等于可用内存 * 25%", expectedMax, memoryCache!!.maxSize)

            // 强引用：RealMemoryCache 的 strongMemoryCache 不能是 EmptyStrongMemoryCache。
            val strongField = memoryCache.javaClass.getDeclaredField("strongMemoryCache")
                .apply { isAccessible = true }
            val strongCache = strongField.get(memoryCache)
            assertNotNull(strongCache)
            assertFalse(
                "强引用缓存被禁用（实际 ${strongCache!!.javaClass.simpleName}）",
                strongCache.javaClass.simpleName.startsWith("Empty"),
            )

            // 磁盘缓存：显式 256 MB，落在 cacheDir/rippo_image_cache。
            val diskCache = loader.diskCache
            assertNotNull("newImageLoader 必须显式挂载 DiskCache", diskCache)
            assertEquals(256L * 1024 * 1024, RIPPO_IMAGE_DISK_CACHE_MAX_BYTES)
            assertEquals("DiskCache 上限应为 256 MB", 256L * 1024 * 1024, diskCache!!.maxSize)
            assertTrue(
                "DiskCache 目录应以 rippo_image_cache 结尾（实际 ${diskCache.directory}）",
                diskCache.directory.toString().replace('\\', '/').endsWith(RIPPO_IMAGE_DISK_CACHE_DIR_NAME),
            )

            // 全局关闭 crossfade：用 loader 默认值构建出的请求，其 crossfade 毫秒数必须为 0。
            val defaultRequest = ImageRequest.Builder(app)
                .defaults(loader.defaults)
                .data("https://example.invalid/probe.jpg")
                .build()
            assertEquals("全局默认 crossfade 必须关闭", 0, defaultRequest.crossfadeMillis)
            val crossfadedLoader = ImageLoader.Builder(app).crossfade(true).build()
            try {
                val crossfadedRequest = ImageRequest.Builder(app)
                    .defaults(crossfadedLoader.defaults)
                    .data("https://example.invalid/probe.jpg")
                    .build()
                assertTrue(
                    "对照：crossfade(true) 的 loader 默认应有正毫秒数，证明此断言有区分力",
                    crossfadedRequest.crossfadeMillis > 0,
                )
            } finally {
                crossfadedLoader.shutdown()
            }
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun appSource_explicitlyConfiguresMemoryCacheDiskCacheAndGlobalCrossfadeFalse() {
        val source = File(mainSourceDir(), "dev/rippo/app/RippoApp.kt").readText()

        assertTrue("需显式配置 MemoryCache", source.contains(".memoryCache {"))
        assertTrue("MemoryCache 需用可用内存比例", source.contains("maxSizePercent(context, RIPPO_IMAGE_MEMORY_CACHE_PERCENT)"))
        assertTrue("MemoryCache 需开启强引用", source.contains("strongReferencesEnabled(true)"))
        assertTrue("需显式配置 DiskCache", source.contains(".diskCache {"))
        assertTrue("DiskCache 需用 256 MB", source.contains("maxSizeBytes(RIPPO_IMAGE_DISK_CACHE_MAX_BYTES)"))
        assertTrue("DiskCache 需落在 cacheDir", source.contains("context.cacheDir.resolve("))
        assertTrue("全局需关闭 crossfade", source.contains(".crossfade(false)"))
        assertTrue("内存缓存比例常量为 0.25（20%~25% 区间）", source.contains("RIPPO_IMAGE_MEMORY_CACHE_PERCENT = 0.25"))
        assertTrue(
            "磁盘缓存上限常量为 256 MB",
            source.contains("RIPPO_IMAGE_DISK_CACHE_MAX_BYTES = 256L * 1024 * 1024"),
        )
    }

    // ---- 4. 媒体网格 0.5dp hairline 内描边 ----

    @Test
    fun mediaThumbnailBorder_isHalfDpHairlineTokenAcrossThemes() {
        assertEquals(0.5f, RIPPO_MEDIA_THUMBNAIL_BORDER_WIDTH.value, 0.0001f)
        assertEquals(
            "亮色主题描边取 tokens.hairline",
            RippoLightThemeTokens.hairline,
            rippoMediaThumbnailBorderColor(RippoLightThemeTokens),
        )
        assertEquals(
            "暗色主题描边取 tokens.hairline",
            RippoDarkThemeTokens.hairline,
            rippoMediaThumbnailBorderColor(RippoDarkThemeTokens),
        )
        assertEquals(
            "AMOLED 主题描边取 tokens.hairline",
            RippoAmoledThemeTokens.hairline,
            rippoMediaThumbnailBorderColor(RippoAmoledThemeTokens),
        )
    }

    @Test
    fun mediaGrid_singleImage_hasInnerHairlineBorder() {
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(media = listOf(sampleImage("single-border")))
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals(
            "单图缩略图应有一层 0.5dp 内描边",
            1,
            composeRule.onAllNodes(hasTestTag("rippo_media_cell_border"), useUnmergedTree = true)
                .fetchSemanticsNodes().size,
        )
    }

    @Test
    fun mediaGrid_foldedTwelveImages_addsInnerBorderToEveryVisibleCell() {
        val media = (1..12).map { sampleImage("fold-border-$it") }
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(media = media, onMediaClick = { _, _ -> })
                }
            }
        }
        composeRule.waitForIdle()

        // 12 张折叠为 9 格：每格（含第 9 格 +N 遮罩）都要有 0.5dp 内描边。
        assertEquals(
            "9 个可见格（含折叠格）应各有一层内描边",
            9,
            composeRule.onAllNodes(hasTestTag("rippo_media_cell_border"), useUnmergedTree = true)
                .fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithTag("rippo_media_fold_badge", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("+3")
    }

    @Test
    fun mediaGridSource_addsHalfDpHairlineInnerBorderInBothSingleAndGridBranches() {
        val source = File(
            mainSourceDir(),
            "dev/rippo/app/core/designsystem/RippoMediaGrid.kt",
        ).readText()

        assertTrue("需定义 0.5dp 描边宽度", source.contains("RIPPO_MEDIA_THUMBNAIL_BORDER_WIDTH"))
        assertTrue("描边宽度必须为 0.5.dp", source.contains("0.5.dp"))
        assertTrue("描边颜色必须取 tokens.hairline", source.contains("rippoMediaThumbnailBorderColor(tokens)"))
        assertTrue("需使用 border 绘制内描边", source.contains(".border("))
        val borderTagCount = Regex("""testTag\("rippo_media_cell_border"\)""").findAll(source).count()
        assertTrue(
            "单图分支与多图网格分支都要补内描边（实际 $borderTagCount 处）",
            borderTagCount >= 2,
        )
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
