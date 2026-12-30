package dev.rippo.app.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.RippoThemeTokens
import dev.rippo.app.data.media.ImageQualityUrls
import dev.rippo.app.domain.model.RippoMedia

/** 夜间护眼缩略图亮度缩放系数（imageAdaptNightMode=true 且深色主题下生效）。 */
const val RIPPO_MEDIA_NIGHT_DIM_SCALE = 0.78f

/**
 * Lightweight, zero-leak in-memory registry mapping thumbnail keys (`id`, `thumbnailUrl`,
 * `originalUrl`) to their latest root-coordinate [Rect] (`boundsInRoot()`).
 *
 * Uses a plain synchronized LRU map (NOT Compose Snapshot state) so updating bounds while
 * scrolling never triggers recompositions. Strictly bounded to [MAX_ENTRIES] media entries
 * and cleans up secondary alias mappings on eviction.
 */
object ImageSourceBoundsRegistry {
    const val MAX_ENTRIES = 128

    private data class Entry(
        val primaryKey: String,
        val id: String,
        val thumbnailUrl: String,
        val originalUrl: String,
        var bounds: Rect,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>(MAX_ENTRIES, 0.75f, true)
    private val aliasToPrimary = HashMap<String, String>(MAX_ENTRIES * 2)

    fun record(media: RippoMedia, bounds: Rect) {
        record(
            id = media.id,
            thumbnailUrl = media.thumbnailUrl,
            originalUrl = media.originalUrl,
            bounds = bounds,
        )
    }

    fun record(media: UiMedia, bounds: Rect) {
        record(
            id = media.id,
            thumbnailUrl = media.thumbnailUrl,
            originalUrl = media.originalUrl,
            bounds = bounds,
        )
    }

    fun record(
        id: String,
        thumbnailUrl: String,
        originalUrl: String,
        bounds: Rect,
    ) {
        if (!isValidBounds(bounds)) return
        val cleanId = id.trim()
        val cleanThumb = thumbnailUrl.trim()
        val cleanOrig = originalUrl.trim()
        val primaryKey = cleanId.ifBlank { cleanOrig.ifBlank { cleanThumb } }
        if (primaryKey.isEmpty()) return

        synchronized(lock) {
            entries[primaryKey]?.let { previous ->
                removeAliasesOf(previous)
            }
            val updated = Entry(
                primaryKey = primaryKey,
                id = cleanId,
                thumbnailUrl = cleanThumb,
                originalUrl = cleanOrig,
                bounds = bounds,
            )
            entries[primaryKey] = updated
            registerAliasesOf(updated)
            evictIfNeeded()
        }
    }

    fun lookup(media: RippoMedia): Rect? = synchronized(lock) {
        findEntry(media.id.trim())
            ?: findEntry(media.originalUrl.trim())
            ?: findEntry(media.thumbnailUrl.trim())
    }

    fun lookup(media: UiMedia): Rect? = synchronized(lock) {
        findEntry(media.id.trim())
            ?: findEntry(media.originalUrl.trim())
            ?: findEntry(media.thumbnailUrl.trim())
    }

    fun size(): Int = synchronized(lock) { entries.size }

    fun clearForTest() {
        synchronized(lock) {
            entries.clear()
            aliasToPrimary.clear()
        }
    }

    private fun findEntry(rawKey: String): Rect? {
        if (rawKey.isEmpty()) return null
        val direct = entries[rawKey]
        if (direct != null) return direct.bounds
        val primaryKey = aliasToPrimary[rawKey] ?: return null
        val entry = entries[primaryKey]
        if (entry == null) {
            aliasToPrimary.remove(rawKey)
            return null
        }
        return entry.bounds
    }

    private fun registerAliasesOf(entry: Entry) {
        if (entry.id.isNotEmpty()) aliasToPrimary[entry.id] = entry.primaryKey
        if (entry.originalUrl.isNotEmpty()) aliasToPrimary[entry.originalUrl] = entry.primaryKey
        if (entry.thumbnailUrl.isNotEmpty()) aliasToPrimary[entry.thumbnailUrl] = entry.primaryKey
    }

    private fun removeAliasesOf(entry: Entry) {
        if (aliasToPrimary[entry.id] == entry.primaryKey) aliasToPrimary.remove(entry.id)
        if (aliasToPrimary[entry.originalUrl] == entry.primaryKey) aliasToPrimary.remove(entry.originalUrl)
        if (aliasToPrimary[entry.thumbnailUrl] == entry.primaryKey) aliasToPrimary.remove(entry.thumbnailUrl)
    }

    private fun evictIfNeeded() {
        while (entries.size > MAX_ENTRIES) {
            val iterator = entries.entries.iterator()
            if (!iterator.hasNext()) break
            val eldest = iterator.next().value
            iterator.remove()
            removeAliasesOf(eldest)
        }
    }

    private fun isValidBounds(bounds: Rect): Boolean =
        !bounds.isEmpty &&
            bounds.left.isFinite() &&
            bounds.top.isFinite() &&
            bounds.right.isFinite() &&
            bounds.bottom.isFinite() &&
            bounds.width > 0f &&
            bounds.height > 0f
}

/**
 * 夜间图片适配滤镜：仅在开启 [imageAdaptNightMode] 且当前主题为深色（[isDark]）时返回
 * 0.78 亮度缩放的 ColorFilter，避免高亮白图在夜间刺眼；其余情况返回 null。
 */
fun rippoMediaNightColorFilter(imageAdaptNightMode: Boolean, isDark: Boolean): ColorFilter? {
    if (!imageAdaptNightMode || !isDark) return null
    val matrix = ColorMatrix().apply {
        setToScale(
            RIPPO_MEDIA_NIGHT_DIM_SCALE,
            RIPPO_MEDIA_NIGHT_DIM_SCALE,
            RIPPO_MEDIA_NIGHT_DIM_SCALE,
            1f,
        )
    }
    return ColorFilter.colorMatrix(matrix)
}

/** 按「微博图片加载质量」偏好解析缩略图 URL（委托 [ImageQualityUrls]）。 */
fun rippoMediaResolvedThumbnailUrl(url: String, imageLoadQuality: String): String =
    ImageQualityUrls.urlForStoredValue(imageLoadQuality, url)

/** 网格列数规则：1→单图，2/4→2 列，其余（含 3/9）→3 列，空→0。 */
fun rippoMediaGridColumns(count: Int): Int = when {
    count <= 0 -> 0
    count == 1 -> 1
    count == 2 || count == 4 -> 2
    else -> 3
}

/** 列表图集折叠阈值：超过该格数只渲染前 9 格，第 9 格叠加 +N 角标。 */
const val RIPPO_MEDIA_GRID_FOLD_LIMIT = 9

/** 第 9 格 "+N" 折叠遮罩不透明度（提高至 0.55f 以保证纯白/高光图上的 WCAG 对比度）。 */
const val RIPPO_MEDIA_FOLD_SCRIM_ALPHA = 0.55f

/** P2 内联视频缩略图圆角（清晰克制的 10.dp 轮廓）。 */
val RIPPO_MEDIA_VIDEO_CORNER_RADIUS: Dp = 10.dp

/** P2 视频缩略图底部柔和暗角渐变终止不透明度。 */
const val RIPPO_MEDIA_VIDEO_SCRIM_ALPHA = 0.48f

/** P2 视频右下角时长/标签胶囊背景不透明度。 */
const val RIPPO_MEDIA_VIDEO_PILL_BG_ALPHA = 0.62f

/** 媒体缩略图内描边宽度：0.5dp 细线（避免纯白/浅色缩略图融进白卡导致断边）。 */
internal val RIPPO_MEDIA_THUMBNAIL_BORDER_WIDTH: Dp = 0.5.dp

/** 媒体缩略图内描边颜色：统一取主题 hairline 细线色（亮/暗/AMOLED 自动适配）。 */
internal fun rippoMediaThumbnailBorderColor(tokens: RippoThemeTokens): Color = tokens.hairline

/** 列表网格实际渲染的格数：0→0；≤9→原样；>9→折叠为 9 格。 */
fun rippoMediaGridVisibleCount(total: Int): Int = when {
    total <= 0 -> 0
    total <= RIPPO_MEDIA_GRID_FOLD_LIMIT -> total
    else -> RIPPO_MEDIA_GRID_FOLD_LIMIT
}

/** 折叠后被隐藏的张数：max(total - 9, 0)。 */
fun rippoMediaOverflowCount(total: Int): Int =
    (total - RIPPO_MEDIA_GRID_FOLD_LIMIT).coerceAtLeast(0)

/** 第 9 格折叠角标文案：有溢出时返回 "+N"，否则 null（9 图及以下不显示角标）。 */
fun rippoMediaFoldBadgeLabel(total: Int): String? {
    val overflow = rippoMediaOverflowCount(total)
    return if (overflow > 0) "+$overflow" else null
}

/** 长图判定：有宽高且高为宽 2 倍以上。 */
fun rippoMediaIsLongImage(media: UiMedia): Boolean =
    rippoMediaIsLongImage(media.type, media.width, media.height)

private fun rippoMediaIsLongImage(type: UiMediaType, width: Int, height: Int): Boolean =
    type == UiMediaType.IMAGE && width > 0 && height > width * 2

/** 视频时长角标：m:ss；无时长（<=0）返回 null 回退「视频」字样。 */
fun rippoMediaDurationLabel(durationSec: Int): String? {
    if (durationSec <= 0) return null
    val minutes = durationSec / 60
    val seconds = (durationSec % 60).toString().padStart(2, '0')
    return "$minutes:$seconds"
}

/** 角标文案：GIF/实况/视频（有真实时长时优先显时长）/长图；普通图为 null。 */
fun rippoMediaBadgeLabel(type: UiMediaType, isLongImage: Boolean, durationSec: Int): String? = when (type) {
    UiMediaType.GIF -> "GIF"
    UiMediaType.LIVE_PHOTO -> "实况"
    UiMediaType.VIDEO -> rippoMediaDurationLabel(durationSec) ?: "视频"
    UiMediaType.IMAGE -> if (isLongImage) "长图" else null
}

/** 角标文案（UiMedia 版，无时长信息，视频回退「视频」字样）。 */
fun rippoMediaBadgeLabel(media: UiMedia): String? =
    rippoMediaBadgeLabel(media.type, rippoMediaIsLongImage(media), durationSec = 0)

/** 单图自然宽高比：有宽高取比并钳到 [0.5, 2.5]，否则默认 4:3。 */
fun rippoMediaSingleAspectRatio(width: Int, height: Int): Float =
    if (width > 0 && height > 0) {
        (width.toFloat() / height.toFloat()).coerceIn(0.5f, 2.5f)
    } else {
        4f / 3f
    }

/**
 * 单图竖图（ratio<1）必须先按高度上限定高再由宽高比推宽：
 * 若先 fillMaxWidth 再 aspectRatio，竖图会被上限高钳成横盒（如 336×240）并裁切。
 */
fun rippoMediaSingleHeightFirst(ratio: Float): Boolean = ratio < 1f

/**
 * Fits a single media box strictly inside ([maxWidthPx], [maxHeightPx]) while preserving [ratio].
 * Prevents tall near-square/slightly-landscape images (e.g. ratio=1.13 at 320dp wide -> 283dp tall)
 * from overflowing `heightIn(max = 240.dp)` vertically over adjacent post text or page cards.
 */
fun rippoMediaFitSingleConstraints(
    maxWidthPx: Int,
    maxHeightPx: Int,
    ratio: Float,
): Pair<Int, Int> {
    val safeMaxW = maxWidthPx.coerceAtLeast(0)
    val safeMaxH = maxHeightPx.coerceAtLeast(0)
    if (safeMaxW == 0 || safeMaxH == 0 || !ratio.isFinite() || ratio <= 0f) {
        return safeMaxW to safeMaxH
    }
    val fitHeightFromWidth = (safeMaxW / ratio).toInt()
    return if (fitHeightFromWidth <= safeMaxH) {
        safeMaxW to fitHeightFromWidth.coerceAtLeast(1)
    } else {
        val fitWidthFromHeight = (safeMaxH * ratio).toInt().coerceIn(1, safeMaxW)
        fitWidthFromHeight to safeMaxH
    }
}

/** 内部格子模型：统一 UiMedia / RippoMedia 两套入参（含视频时长与原图地址）。 */
private data class RippoMediaCell(
    val id: String,
    val type: UiMediaType,
    val thumbnailUrl: String,
    val originalUrl: String,
    val width: Int,
    val height: Int,
    val durationSec: Int,
)

private fun Modifier.recordSourceBounds(cell: RippoMediaCell): Modifier =
    if (cell.type == UiMediaType.VIDEO) {
        this
    } else {
        onGloballyPositioned { coords ->
            if (coords.isAttached) {
                ImageSourceBoundsRegistry.record(
                    id = cell.id,
                    thumbnailUrl = cell.thumbnailUrl,
                    originalUrl = cell.originalUrl,
                    bounds = coords.boundsInRoot(),
                )
            }
        }
    }

@Composable
private fun RippoMediaBadge(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
private fun RippoVideoDurationPill(label: String, modifier: Modifier = Modifier) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
        ),
        color = Color.White,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black.copy(alpha = RIPPO_MEDIA_VIDEO_PILL_BG_ALPHA))
            .padding(horizontal = 5.dp, vertical = 2.dp)
            .testTag("rippo_media_video_duration_pill"),
    )
}

/**
 * 全站统一媒体网格（UiMedia 入参）：单图按自然宽高比（竖图先定高、限高 240dp）、
 * 2/4/9 宫格紧凑缝（缝宽取设计密度令牌）、GIF/实况/长图/视频角标、视频中央
 * 播放标识；点击回调交由调用方直开看图器/视频页。
 */
@Composable
fun RippoMediaGrid(
    media: List<UiMedia>,
    modifier: Modifier = Modifier,
    onMediaClick: ((media: UiMedia, index: Int) -> Unit)? = null,
    cornerRadius: Dp = LocalRippoDensity.current.mediaCornerRadius,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    @Suppress("UNUSED_PARAMETER") allowAutoPlayMedia: Boolean = true,
) {
    RippoMediaGridImpl(
        items = media,
        modifier = modifier,
        cornerRadius = cornerRadius,
        imageAdaptNightMode = imageAdaptNightMode,
        imageLoadQuality = imageLoadQuality,
        toCell = { item, _ ->
            RippoMediaCell(
                id = item.id,
                type = item.type,
                thumbnailUrl = item.thumbnailUrl,
                originalUrl = item.originalUrl,
                width = item.width,
                height = item.height,
                durationSec = 0,
            )
        },
        onItemClick = onMediaClick,
    )
}

/**
 * 全站统一媒体网格（领域 RippoMedia 入参）：与 UiMedia 版同一套渲染，
 * 额外把视频 durationSec 显示为时长角标（如 1:36）。
 *
 * 与 `List<UiMedia>` 版在 JVM 擦除后签名相同，故用 @JvmName 区分。
 */
@Composable
@JvmName("RippoMediaGridRippoMedia")
fun RippoMediaGrid(
    media: List<RippoMedia>,
    modifier: Modifier = Modifier,
    onMediaClick: ((media: RippoMedia, index: Int) -> Unit)? = null,
    cornerRadius: Dp = LocalRippoDensity.current.mediaCornerRadius,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    @Suppress("UNUSED_PARAMETER") allowAutoPlayMedia: Boolean = true,
) {
    RippoMediaGridImpl(
        items = media,
        modifier = modifier,
        cornerRadius = cornerRadius,
        imageAdaptNightMode = imageAdaptNightMode,
        imageLoadQuality = imageLoadQuality,
        toCell = { item, _ ->
            RippoMediaCell(
                id = item.id,
                type = UiMediaType.valueOf(item.type.name),
                thumbnailUrl = item.thumbnailUrl,
                originalUrl = item.originalUrl,
                width = item.width,
                height = item.height,
                durationSec = item.durationSec,
            )
        },
        onItemClick = onMediaClick,
    )
}

@Composable
private fun <T> RippoMediaGridImpl(
    items: List<T>,
    modifier: Modifier,
    cornerRadius: Dp,
    imageAdaptNightMode: Boolean,
    imageLoadQuality: String,
    toCell: (item: T, index: Int) -> RippoMediaCell,
    onItemClick: ((item: T, index: Int) -> Unit)?,
) {
    val visibleCount = rippoMediaGridVisibleCount(items.size)
    if (visibleCount == 0) return
    val visible = items.take(visibleCount)
    val overflowCount = rippoMediaOverflowCount(items.size)
    val foldBadge = rippoMediaFoldBadgeLabel(items.size)
    // 缝宽统一取设计密度令牌（随密度模式），不再自写固定值。
    val spacing = LocalRippoDensity.current.mediaGridSpacing
    val shape = RoundedCornerShape(cornerRadius)
    val tokens = LocalRippoThemeTokens.current
    val isDark = tokens.isDark
    val thumbnailBorderColor = rippoMediaThumbnailBorderColor(tokens)
    val nightColorFilter = rippoMediaNightColorFilter(
        imageAdaptNightMode = imageAdaptNightMode,
        isDark = isDark,
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        if (visible.size == 1) {
            val item = visible.first()
            val cell = toCell(item, 0)
            val ratio = rippoMediaSingleAspectRatio(cell.width, cell.height)
            // Measure strictly within (maxWidth, 240.dp) so aspectRatio can never overflow the
            // layout slot vertically and clip hashtags / page cards on real devices.
            val singleModifier = Modifier.layout { measurable, constraints ->
                val maxHeightPx = minOf(
                    if (constraints.hasBoundedHeight) constraints.maxHeight else Int.MAX_VALUE,
                    240.dp.roundToPx(),
                )
                val maxWidthPx = if (constraints.hasBoundedWidth) {
                    constraints.maxWidth
                } else {
                    240.dp.roundToPx()
                }
                val (fittedW, fittedH) = rippoMediaFitSingleConstraints(maxWidthPx, maxHeightPx, ratio)
                val placeable = measurable.measure(Constraints.fixed(fittedW, fittedH))
                layout(fittedW, fittedH) {
                    placeable.placeRelative(0, 0)
                }
            }
            val singleShape = if (cell.type == UiMediaType.VIDEO) {
                RoundedCornerShape(RIPPO_MEDIA_VIDEO_CORNER_RADIUS)
            } else {
                shape
            }
            Box(
                modifier = singleModifier
                    .recordSourceBounds(cell)
                    .clip(singleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .testTag("rippo_media_cell_0")
                    .then(
                        if (onItemClick != null) {
                            Modifier.clickable { onItemClick(item, 0) }
                        } else {
                            Modifier
                        }
                    ),
            ) {
                RippoMediaCellContent(
                    cell = cell,
                    imageLoadQuality = imageLoadQuality,
                    colorFilter = nightColorFilter,
                )
                // 0.5dp hairline 内描边：给缩略图补一圈细轮廓，纯白图不再融进白卡。
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .border(
                            width = RIPPO_MEDIA_THUMBNAIL_BORDER_WIDTH,
                            color = thumbnailBorderColor,
                            shape = singleShape,
                        )
                        .testTag("rippo_media_cell_border"),
                )
            }
        } else {
            val columns = rippoMediaGridColumns(visible.size)
            visible.chunked(columns).forEachIndexed { rowIndex, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    rowItems.forEachIndexed { colIndex, item ->
                        val globalIndex = rowIndex * columns + colIndex
                        val cell = toCell(item, globalIndex)
                        val cellFoldBadge = foldBadge?.takeIf { globalIndex == RIPPO_MEDIA_GRID_FOLD_LIMIT - 1 }
                        val cellShape = if (cell.type == UiMediaType.VIDEO && cellFoldBadge == null) {
                            RoundedCornerShape(RIPPO_MEDIA_VIDEO_CORNER_RADIUS)
                        } else {
                            shape
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .recordSourceBounds(cell)
                                .clip(cellShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .testTag("rippo_media_cell_$globalIndex")
                                .then(
                                    if (onItemClick != null) {
                                        Modifier.clickable { onItemClick(item, globalIndex) }
                                    } else {
                                        Modifier
                                    }
                                ),
                        ) {
                            RippoMediaCellContent(
                                cell = cell,
                                imageLoadQuality = imageLoadQuality,
                                colorFilter = nightColorFilter,
                                foldBadge = cellFoldBadge,
                                extraCount = if (cellFoldBadge != null) overflowCount else 0,
                            )
                            // 0.5dp hairline 内描边：给每张缩略图补一圈细轮廓，纯白图不再融进白卡。
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .border(
                                        width = RIPPO_MEDIA_THUMBNAIL_BORDER_WIDTH,
                                        color = thumbnailBorderColor,
                                        shape = cellShape,
                                    )
                                    .testTag("rippo_media_cell_border"),
                            )
                        }
                    }
                    repeat(columns - rowItems.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.RippoMediaCellContent(
    cell: RippoMediaCell,
    imageLoadQuality: String,
    colorFilter: ColorFilter?,
    foldBadge: String? = null,
    extraCount: Int = 0,
) {
    if (cell.thumbnailUrl.isNotBlank()) {
        val resolvedUrl = rippoMediaResolvedThumbnailUrl(cell.thumbnailUrl, imageLoadQuality)
        AsyncImage(
            model = resolvedUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = colorFilter,
            modifier = Modifier.matchParentSize(),
        )
    }
    val showFoldBadge = foldBadge != null
    if (showFoldBadge) {
        // 第 9 格折叠遮罩：0.55f 中性黑底压暗缩略图，确保纯白/浅色图片上 "+N" 可读性。
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = RIPPO_MEDIA_FOLD_SCRIM_ALPHA)),
        )
    }
    val isVideo = cell.type == UiMediaType.VIDEO
    if (isVideo && !showFoldBadge) {
        // P2 视频缩略图底部柔和暗角渐变（零实时模糊，提升右下角时长胶囊可读性）。
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.45f)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = RIPPO_MEDIA_VIDEO_SCRIM_ALPHA),
                        ),
                    ),
                )
                .testTag("rippo_media_video_scrim"),
        )
    }
    val badge = rippoMediaBadgeLabel(
        type = cell.type,
        isLongImage = rippoMediaIsLongImage(cell.type, cell.width, cell.height),
        durationSec = cell.durationSec,
    )
    if (badge != null) {
        if (isVideo) {
            if (!showFoldBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                ) {
                    RippoVideoDurationPill(badge)
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp),
            ) {
                RippoMediaBadge(badge)
            }
        }
    }
    // 折叠格（第 9 格叠加 +N）隐藏居中的视频播放图标，避免二者在中心重叠。
    if (isVideo && !showFoldBadge) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(36.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.55f))
                .testTag("rippo_media_video_play_icon"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = RippoIcons.Play,
                contentDescription = "视频",
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
    if (foldBadge != null) {
        Text(
            text = foldBadge,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.Center)
                .semantics {
                    if (extraCount > 0) {
                        contentDescription = "还有 $extraCount 张图片"
                    }
                }
                .testTag("rippo_media_fold_badge"),
        )
    }
}
