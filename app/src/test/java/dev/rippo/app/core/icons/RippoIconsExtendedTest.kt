package dev.rippo.app.core.icons

import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RippoIconsExtendedTest {
    private val newIcons = listOf(
        "ChevronRight" to RippoIcons.ChevronRight,
        "ChevronDown" to RippoIcons.ChevronDown,
        "Check" to RippoIcons.Check,
        "MoreHoriz" to RippoIcons.MoreHoriz,
        "Drafts" to RippoIcons.Drafts,
        "History" to RippoIcons.History,
        "Shield" to RippoIcons.Shield,
        "Close" to RippoIcons.Close,
        "Refresh" to RippoIcons.Refresh,
        "ArrowBack" to RippoIcons.ArrowBack,
        "ThemeSun" to RippoIcons.ThemeSun,
        "Info" to RippoIcons.Info,
        "Warning" to RippoIcons.Warning,
        "Play" to RippoIcons.Play,
    )

    private val existingNames = setOf(
        "Repost", "Comment", "LikeOutline", "LikeFilled", "BookmarkOutline",
        "BookmarkFilled", "FilterOff", "LivePhoto", "GifBadge", "Download",
        "BatchDownload", "GroupSwitch", "Compose", "ThemeMoon", "AccountSwitch",
        "Search", "Settings", "Home", "Discover", "Message", "Profile",
    )

    @Test
    fun extendedIconsUseDefaultSizeAndNonEmptyPaths() {
        newIcons.forEach { (propertyName, icon) ->
            assertEquals(24f, icon.defaultWidth.value, 0f)
            assertEquals(24f, icon.defaultHeight.value, 0f)
            assertEquals(24f, icon.viewportWidth, 0f)
            assertEquals(24f, icon.viewportHeight, 0f)
            assertTrue(
                "$propertyName should build a non-empty vector path",
                icon.root.filterIsInstance<VectorPath>().any { it.pathData.isNotEmpty() },
            )
        }
    }

    @Test
    fun extendedIconsHaveDistinctNamesMatchingProperties() {
        newIcons.forEach { (propertyName, icon) ->
            assertEquals(propertyName, icon.name)
            assertTrue("$propertyName collides with an existing icon", propertyName !in existingNames)
        }
        assertEquals(newIcons.size, newIcons.map { it.second.name }.toSet().size)
    }
}
