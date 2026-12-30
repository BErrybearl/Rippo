package dev.rippo.app.core.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object RippoIcons {
    val Repost: ImageVector by lazy {
        icon("Repost") {
            strokePath {
                moveTo(4f, 10f)
                verticalLineTo(7.5f)
                curveTo(4f, 6.1f, 5.1f, 5f, 6.5f, 5f)
                horizontalLineTo(18.5f)
                moveTo(16f, 2.5f)
                lineTo(18.5f, 5f)
                lineTo(16f, 7.5f)
                moveTo(20f, 14f)
                verticalLineTo(16.5f)
                curveTo(20f, 17.9f, 18.9f, 19f, 17.5f, 19f)
                horizontalLineTo(5.5f)
                moveTo(8f, 16.5f)
                lineTo(5.5f, 19f)
                lineTo(8f, 21.5f)
            }
        }
    }

    val Comment: ImageVector by lazy {
        icon("Comment") {
            strokePath(1.7f) {
                moveTo(5f, 5f)
                horizontalLineTo(19f)
                curveTo(20.1f, 5f, 21f, 5.9f, 21f, 7f)
                verticalLineTo(15.5f)
                curveTo(21f, 16.6f, 20.1f, 17.5f, 19f, 17.5f)
                horizontalLineTo(12.5f)
                lineTo(8f, 21f)
                verticalLineTo(17.5f)
                horizontalLineTo(5f)
                curveTo(3.9f, 17.5f, 3f, 16.6f, 3f, 15.5f)
                verticalLineTo(7f)
                curveTo(3f, 5.9f, 3.9f, 5f, 5f, 5f)
                close()
                moveTo(7f, 10f)
                horizontalLineTo(17f)
                moveTo(7f, 13.5f)
                horizontalLineTo(14.5f)
            }
        }
    }

    val LikeOutline: ImageVector by lazy {
        icon("LikeOutline") {
            strokePath(1.8f) {
                heartPath()
            }
        }
    }

    val LikeFilled: ImageVector by lazy {
        icon("LikeFilled") {
            fillPath {
                heartPath()
            }
        }
    }

    val BookmarkOutline: ImageVector by lazy {
        icon("BookmarkOutline") {
            strokePath(1.8f) {
                bookmarkPath()
            }
        }
    }

    val BookmarkFilled: ImageVector by lazy {
        icon("BookmarkFilled") {
            fillPath {
                bookmarkPath()
            }
        }
    }

    val FilterOff: ImageVector by lazy {
        icon("FilterOff") {
            strokePath(1.8f) {
                moveTo(3.5f, 5f)
                horizontalLineTo(20.5f)
                lineTo(14f, 11.5f)
                verticalLineTo(18.5f)
                lineTo(10f, 20.5f)
                verticalLineTo(11.5f)
                close()
                moveTo(4f, 4f)
                lineTo(20f, 20f)
            }
        }
    }

    val LivePhoto: ImageVector by lazy {
        icon("LivePhoto") {
            strokePath(1.7f) {
                circle(12f, 12f, 8.8f)
            }
            fillPath {
                moveTo(10.2f, 8.7f)
                lineTo(15.8f, 12f)
                lineTo(10.2f, 15.3f)
                close()
            }
        }
    }

    val GifBadge: ImageVector by lazy {
        icon("GifBadge") {
            strokePath(1.7f) {
                moveTo(5.5f, 4.5f)
                horizontalLineTo(18.5f)
                curveTo(20.2f, 4.5f, 21.5f, 5.8f, 21.5f, 7.5f)
                verticalLineTo(16.5f)
                curveTo(21.5f, 18.2f, 20.2f, 19.5f, 18.5f, 19.5f)
                horizontalLineTo(5.5f)
                curveTo(3.8f, 19.5f, 2.5f, 18.2f, 2.5f, 16.5f)
                verticalLineTo(7.5f)
                curveTo(2.5f, 5.8f, 3.8f, 4.5f, 5.5f, 4.5f)
                close()
            }
            strokePath(1.4f) {
                moveTo(9f, 9.3f)
                curveTo(8.5f, 8.5f, 7.8f, 8.1f, 7f, 8.1f)
                curveTo(5.7f, 8.1f, 4.8f, 9.5f, 4.8f, 12f)
                curveTo(4.8f, 14.5f, 5.7f, 15.9f, 7f, 15.9f)
                curveTo(8.2f, 15.9f, 9f, 15.1f, 9f, 13.7f)
                verticalLineTo(12.5f)
                horizontalLineTo(7.1f)
                moveTo(11.5f, 8.5f)
                verticalLineTo(15.5f)
                moveTo(18f, 8.5f)
                horizontalLineTo(14.2f)
                verticalLineTo(15.5f)
                moveTo(14.2f, 12f)
                horizontalLineTo(17.3f)
            }
        }
    }

    val Download: ImageVector by lazy {
        icon("Download") {
            strokePath(1.8f) {
                moveTo(12f, 3.5f)
                verticalLineTo(15.5f)
                moveTo(7.5f, 11f)
                lineTo(12f, 15.5f)
                lineTo(16.5f, 11f)
                moveTo(4f, 16.5f)
                verticalLineTo(19.5f)
                horizontalLineTo(20f)
                verticalLineTo(16.5f)
            }
        }
    }

    val BatchDownload: ImageVector by lazy {
        icon("BatchDownload") {
            strokePath(1.8f) {
                moveTo(8f, 3.5f)
                verticalLineTo(11f)
                moveTo(5f, 8f)
                lineTo(8f, 11f)
                lineTo(11f, 8f)
                moveTo(16f, 3.5f)
                verticalLineTo(11f)
                moveTo(13f, 8f)
                lineTo(16f, 11f)
                lineTo(19f, 8f)
                moveTo(4f, 15f)
                verticalLineTo(19.5f)
                horizontalLineTo(20f)
                verticalLineTo(15f)
            }
        }
    }

    val GroupSwitch: ImageVector by lazy {
        icon("GroupSwitch") {
            strokePath(1.7f) {
                circle(6f, 7.5f, 2.2f)
                circle(12f, 7.5f, 2.2f)
                circle(18f, 7.5f, 2.2f)
                circle(6f, 17.5f, 2.2f)
                circle(12f, 17.5f, 2.2f)
                circle(18f, 17.5f, 2.2f)
                moveTo(8.5f, 12.5f)
                horizontalLineTo(15.5f)
                moveTo(13.5f, 10.5f)
                lineTo(15.5f, 12.5f)
                lineTo(13.5f, 14.5f)
                moveTo(10.5f, 10.5f)
                lineTo(8.5f, 12.5f)
                lineTo(10.5f, 14.5f)
            }
        }
    }

    val Compose: ImageVector by lazy {
        icon("Compose") {
            strokePath(1.8f) {
                moveTo(4f, 20f)
                verticalLineTo(16f)
                lineTo(15.2f, 4.8f)
                curveTo(16f, 4f, 17.2f, 4f, 18f, 4.8f)
                lineTo(19.2f, 6f)
                curveTo(20f, 6.8f, 20f, 8f, 19.2f, 8.8f)
                lineTo(8f, 20f)
                close()
                moveTo(13.5f, 6.5f)
                lineTo(17.5f, 10.5f)
            }
        }
    }

    val ThemeMoon: ImageVector by lazy {
        icon("ThemeMoon") {
            fillPath {
                moveTo(18.5f, 15.6f)
                curveTo(17.1f, 16.3f, 15.6f, 16.7f, 14f, 16.7f)
                curveTo(9.1f, 16.7f, 5.3f, 12.9f, 5.3f, 8f)
                curveTo(5.3f, 6.4f, 5.7f, 4.9f, 6.4f, 3.5f)
                curveTo(3.8f, 5.1f, 2.2f, 7.9f, 2.2f, 11.1f)
                curveTo(2.2f, 16f, 6.2f, 20f, 11.1f, 20f)
                curveTo(14.3f, 20f, 17.1f, 18.3f, 18.5f, 15.6f)
                close()
            }
        }
    }

    val AccountSwitch: ImageVector by lazy {
        icon("AccountSwitch") {
            strokePath(1.7f) {
                circle(7.2f, 7.2f, 2.8f)
                moveTo(2.5f, 19.5f)
                verticalLineTo(18f)
                curveTo(2.5f, 15.3f, 4.7f, 13.5f, 7.2f, 13.5f)
                curveTo(9f, 13.5f, 10.4f, 14.2f, 11.2f, 15.5f)
                moveTo(14f, 7f)
                horizontalLineTo(21f)
                moveTo(18.5f, 4.5f)
                lineTo(21f, 7f)
                lineTo(18.5f, 9.5f)
                moveTo(18.5f, 13f)
                horizontalLineTo(11.5f)
                moveTo(14f, 10.5f)
                lineTo(11.5f, 13f)
                lineTo(14f, 15.5f)
            }
        }
    }

    val Search: ImageVector by lazy {
        icon("Search") {
            strokePath(1.8f) {
                circle(10.5f, 10.5f, 6.5f)
                moveTo(15.3f, 15.3f)
                lineTo(20f, 20f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings") {
            strokePath(1.8f) {
                circle(12f, 12f, 5.5f)
                circle(12f, 12f, 2f)
                moveTo(12f, 3.2f)
                verticalLineTo(6.5f)
                moveTo(12f, 17.5f)
                verticalLineTo(20.8f)
                moveTo(17.5f, 12f)
                horizontalLineTo(20.8f)
                moveTo(3.2f, 12f)
                horizontalLineTo(6.5f)
                moveTo(5.8f, 5.8f)
                lineTo(8.1f, 8.1f)
                moveTo(15.9f, 15.9f)
                lineTo(18.2f, 18.2f)
                moveTo(18.2f, 5.8f)
                lineTo(15.9f, 8.1f)
                moveTo(8.1f, 15.9f)
                lineTo(5.8f, 18.2f)
            }
        }
    }

    val Home: ImageVector by lazy {
        icon("Home") {
            strokePath(1.8f) {
                moveTo(3.5f, 11.2f)
                lineTo(12f, 4f)
                lineTo(20.5f, 11.2f)
                verticalLineTo(20f)
                horizontalLineTo(14.5f)
                verticalLineTo(14.5f)
                horizontalLineTo(9.5f)
                verticalLineTo(20f)
                horizontalLineTo(3.5f)
                close()
            }
        }
    }

    val Discover: ImageVector by lazy {
        icon("Discover") {
            strokePath(1.8f) {
                circle(12f, 12f, 8.5f)
            }
            fillPath {
                moveTo(16.2f, 7.8f)
                lineTo(13.8f, 13.8f)
                lineTo(7.8f, 16.2f)
                lineTo(10.2f, 10.2f)
                close()
            }
        }
    }

    val Message: ImageVector by lazy {
        icon("Message") {
            strokePath(1.8f) {
                moveTo(5f, 4.5f)
                horizontalLineTo(19f)
                curveTo(20.4f, 4.5f, 21.5f, 5.6f, 21.5f, 7f)
                verticalLineTo(15.5f)
                curveTo(21.5f, 16.9f, 20.4f, 18f, 19f, 18f)
                horizontalLineTo(11f)
                lineTo(6.5f, 21f)
                verticalLineTo(18f)
                horizontalLineTo(5f)
                curveTo(3.6f, 18f, 2.5f, 16.9f, 2.5f, 15.5f)
                verticalLineTo(7f)
                curveTo(2.5f, 5.6f, 3.6f, 4.5f, 5f, 4.5f)
                close()
            }
            strokePath(2.4f) {
                moveTo(8f, 11f)
                verticalLineTo(11.1f)
                moveTo(12f, 11f)
                verticalLineTo(11.1f)
                moveTo(16f, 11f)
                verticalLineTo(11.1f)
            }
        }
    }

    val Profile: ImageVector by lazy {
        icon("Profile") {
            strokePath(1.8f) {
                circle(12f, 7.8f, 3.3f)
                moveTo(4.8f, 20f)
                curveTo(4.8f, 16.4f, 8f, 13.8f, 12f, 13.8f)
                curveTo(16f, 13.8f, 19.2f, 16.4f, 19.2f, 20f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight") {
            strokePath(2f) {
                moveTo(9f, 5f)
                lineTo(16f, 12f)
                lineTo(9f, 19f)
            }
        }
    }

    val ChevronDown: ImageVector by lazy {
        icon("ChevronDown") {
            strokePath(2f) {
                moveTo(5f, 9f)
                lineTo(12f, 16f)
                lineTo(19f, 9f)
            }
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            strokePath(2.2f) {
                moveTo(5f, 12.5f)
                lineTo(10f, 17.5f)
                lineTo(19f, 6.5f)
            }
        }
    }

    val MoreHoriz: ImageVector by lazy {
        icon("MoreHoriz") {
            fillPath {
                circle(5f, 12f, 1.7f)
                circle(12f, 12f, 1.7f)
                circle(19f, 12f, 1.7f)
            }
        }
    }

    val Drafts: ImageVector by lazy {
        icon("Drafts") {
            strokePath(1.8f) {
                moveTo(3.5f, 6.5f)
                horizontalLineTo(20.5f)
                verticalLineTo(17.5f)
                horizontalLineTo(3.5f)
                close()
                moveTo(3.8f, 7f)
                lineTo(12f, 13.2f)
                lineTo(20.2f, 7f)
            }
        }
    }

    val History: ImageVector by lazy {
        icon("History") {
            strokePath(1.8f) {
                circle(12f, 12.5f, 8f)
                moveTo(12f, 8.5f)
                verticalLineTo(12.5f)
                lineTo(14.8f, 14.3f)
                moveTo(8.6f, 4.6f)
                lineTo(4.6f, 4.4f)
                lineTo(4.9f, 8.6f)
            }
        }
    }

    val Shield: ImageVector by lazy {
        icon("Shield") {
            strokePath(1.8f) {
                moveTo(12f, 3.5f)
                lineTo(19.5f, 6f)
                verticalLineTo(11.5f)
                curveTo(19.5f, 16.5f, 16.3f, 19.4f, 12f, 20.8f)
                curveTo(7.7f, 19.4f, 4.5f, 16.5f, 4.5f, 11.5f)
                verticalLineTo(6f)
                close()
                moveTo(8.8f, 12f)
                lineTo(11.2f, 14.4f)
                lineTo(15.4f, 9.8f)
            }
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            strokePath(2f) {
                moveTo(6f, 6f)
                lineTo(18f, 18f)
                moveTo(18f, 6f)
                lineTo(6f, 18f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            strokePath(1.9f) {
                moveTo(20f, 12f)
                curveTo(20f, 7.6f, 16.4f, 4f, 12f, 4f)
                curveTo(7.6f, 4f, 4f, 7.6f, 4f, 12f)
                curveTo(4f, 16.4f, 7.6f, 20f, 12f, 20f)
                curveTo(15.5f, 20f, 18.3f, 18.1f, 19.4f, 15.2f)
                moveTo(19.9f, 19.6f)
                lineTo(19.4f, 15.2f)
                lineTo(15.1f, 15.7f)
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        icon("ArrowBack") {
            strokePath(2f) {
                moveTo(20f, 12f)
                horizontalLineTo(4.5f)
                moveTo(10f, 6f)
                lineTo(4.5f, 12f)
                lineTo(10f, 18f)
            }
        }
    }

    val ThemeSun: ImageVector by lazy {
        icon("ThemeSun") {
            strokePath(1.8f) {
                circle(12f, 12f, 4f)
                moveTo(12f, 2.8f)
                verticalLineTo(5.2f)
                moveTo(12f, 18.8f)
                verticalLineTo(21.2f)
                moveTo(2.8f, 12f)
                horizontalLineTo(5.2f)
                moveTo(18.8f, 12f)
                horizontalLineTo(21.2f)
                moveTo(5.5f, 5.5f)
                lineTo(7.2f, 7.2f)
                moveTo(16.8f, 16.8f)
                lineTo(18.5f, 18.5f)
                moveTo(18.5f, 5.5f)
                lineTo(16.8f, 7.2f)
                moveTo(7.2f, 16.8f)
                lineTo(5.5f, 18.5f)
            }
        }
    }

    val Info: ImageVector by lazy {
        icon("Info") {
            strokePath(1.8f) {
                circle(12f, 12f, 8.7f)
                moveTo(12f, 11f)
                verticalLineTo(16f)
            }
            fillPath {
                circle(12f, 8f, 1.4f)
            }
        }
    }

    val Warning: ImageVector by lazy {
        icon("Warning") {
            strokePath(1.8f) {
                moveTo(12f, 4f)
                lineTo(20.8f, 19.3f)
                horizontalLineTo(3.2f)
                close()
                moveTo(12f, 10f)
                verticalLineTo(13.4f)
            }
            fillPath {
                circle(12f, 16f, 1.3f)
            }
        }
    }

    val Play: ImageVector by lazy {
        icon("Play") {
            fillPath {
                moveTo(8.5f, 5.5f)
                lineTo(18.5f, 12f)
                lineTo(8.5f, 18.5f)
                close()
            }
        }
    }

    /** 顶栏左侧 ≡ 抽屉入口（三条横线）。 */
    val Menu: ImageVector by lazy {
        icon("Menu") {
            strokePath(1.8f) {
                moveTo(4f, 7f)
                horizontalLineTo(20f)
                moveTo(4f, 12f)
                horizontalLineTo(20f)
                moveTo(4f, 17f)
                horizontalLineTo(20f)
            }
        }
    }

    /** 消息页「清理未读」扫帚。 */
    val Broom: ImageVector by lazy {
        icon("Broom") {
            strokePath(1.7f) {
                moveTo(20f, 4f)
                lineTo(12.5f, 11.5f)
                moveTo(10f, 10f)
                lineTo(14f, 14f)
                moveTo(11.5f, 12.5f)
                lineTo(5f, 19f)
                lineTo(4f, 20f)
                lineTo(5.5f, 20f)
                lineTo(12.5f, 14f)
                moveTo(7f, 17f)
                lineTo(8.5f, 18.5f)
                moveTo(9.5f, 15.5f)
                lineTo(11f, 17f)
            }
        }
    }

    /** 「@我的微博和评论」入口的 @ 图标。 */
    val AtSign: ImageVector by lazy {
        icon("AtSign") {
            strokePath(1.7f) {
                circle(12f, 12f, 3.4f)
                moveTo(15.4f, 12f)
                verticalLineTo(13.2f)
                curveTo(15.4f, 15.4f, 16.9f, 16.6f, 18.3f, 16.6f)
                curveTo(20.2f, 16.6f, 21f, 14.6f, 21f, 12f)
                curveTo(21f, 6.6f, 17f, 3f, 12f, 3f)
                curveTo(6.5f, 3f, 3f, 7f, 3f, 12f)
                curveTo(3f, 17f, 6.5f, 21f, 12f, 21f)
                curveTo(14.2f, 21f, 16.1f, 20.4f, 17.6f, 19.4f)
            }
        }
    }

    /** 「加入稍后再看」书签加号图标。 */
    val BookmarkAdd: ImageVector by lazy {
        icon("BookmarkAdd") {
            strokePath(1.8f) {
                bookmarkPath()
                moveTo(12f, 8.5f)
                verticalLineTo(13.5f)
                moveTo(9.5f, 11f)
                horizontalLineTo(14.5f)
            }
        }
    }

    /** V5 Wave 6C · IP 属地单色矢量定位针（12–14dp 小图标，替换字符定位 Emoji）。 */
    val LocationPin: ImageVector by lazy {
        icon("LocationPin") {
            strokePath(1.7f) {
                moveTo(12f, 21f)
                curveTo(10.8f, 19.4f, 5f, 14.6f, 5f, 9.8f)
                curveTo(5f, 5.9f, 8.1f, 3f, 12f, 3f)
                curveTo(15.9f, 3f, 19f, 5.9f, 19f, 9.8f)
                curveTo(19f, 14.6f, 13.2f, 19.4f, 12f, 21f)
                close()
            }
            fillPath {
                circle(12f, 9.8f, 1.6f)
            }
        }
    }
}

private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

private fun ImageVector.Builder.strokePath(
    width: Float = 1.8f,
    block: PathBuilder.() -> Unit,
) {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        block()
    }
}

private fun ImageVector.Builder.fillPath(block: PathBuilder.() -> Unit) {
    path(fill = SolidColor(Color.Black)) {
        block()
    }
}

private fun PathBuilder.circle(cx: Float, cy: Float, radius: Float) {
    moveTo(cx - radius, cy)
    arcTo(radius, radius, 0f, true, true, cx + radius, cy)
    arcTo(radius, radius, 0f, true, true, cx - radius, cy)
    close()
}

private fun PathBuilder.heartPath() {
    moveTo(12f, 20.2f)
    curveTo(10.9f, 19.3f, 4.5f, 15.2f, 4.5f, 9.8f)
    curveTo(4.5f, 6.9f, 6.7f, 5f, 9.2f, 5f)
    curveTo(10.5f, 5f, 11.5f, 5.6f, 12f, 6.6f)
    curveTo(12.5f, 5.6f, 13.5f, 5f, 14.8f, 5f)
    curveTo(17.3f, 5f, 19.5f, 6.9f, 19.5f, 9.8f)
    curveTo(19.5f, 15.2f, 13.1f, 19.3f, 12f, 20.2f)
    close()
}

private fun PathBuilder.bookmarkPath() {
    moveTo(7f, 4.5f)
    horizontalLineTo(17f)
    verticalLineTo(20f)
    lineTo(12f, 16.5f)
    lineTo(7f, 20f)
    close()
}
