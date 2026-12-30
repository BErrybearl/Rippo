package dev.rippo.app.core.icons

import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RippoIconsTest {
    private val icons = listOf(
        "Repost" to RippoIcons.Repost,
        "Comment" to RippoIcons.Comment,
        "LikeOutline" to RippoIcons.LikeOutline,
        "LikeFilled" to RippoIcons.LikeFilled,
        "BookmarkOutline" to RippoIcons.BookmarkOutline,
        "BookmarkFilled" to RippoIcons.BookmarkFilled,
        "FilterOff" to RippoIcons.FilterOff,
        "LivePhoto" to RippoIcons.LivePhoto,
        "GifBadge" to RippoIcons.GifBadge,
        "Download" to RippoIcons.Download,
        "BatchDownload" to RippoIcons.BatchDownload,
        "GroupSwitch" to RippoIcons.GroupSwitch,
        "Compose" to RippoIcons.Compose,
        "ThemeMoon" to RippoIcons.ThemeMoon,
        "AccountSwitch" to RippoIcons.AccountSwitch,
        "Search" to RippoIcons.Search,
        "Settings" to RippoIcons.Settings,
        "Home" to RippoIcons.Home,
        "Discover" to RippoIcons.Discover,
        "Message" to RippoIcons.Message,
        "Profile" to RippoIcons.Profile,
        "LocationPin" to RippoIcons.LocationPin,
    )

    @Test
    fun allIconsUseDefaultSizeAndViewport() {
        assertEquals(22, icons.size)
        icons.forEach { (propertyName, icon) ->
            assertEquals(24f, icon.defaultWidth.value, 0f)
            assertEquals(24f, icon.defaultHeight.value, 0f)
            assertEquals(24f, icon.viewportWidth, 0f)
            assertEquals(24f, icon.viewportHeight, 0f)
            assertTrue(
                "$propertyName should build a non-empty vector path",
                icon.root.filterIsInstance<VectorPath>()
                    .any { it.pathData.isNotEmpty() },
            )
        }
    }

    @Test
    fun allIconsHaveDistinctNamesMatchingProperties() {
        icons.forEach { (propertyName, icon) ->
            assertEquals(propertyName, icon.name)
        }
        assertEquals(icons.size, icons.map { it.second.name }.toSet().size)
    }
}
