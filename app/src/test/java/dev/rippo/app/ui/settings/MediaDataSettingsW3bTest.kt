package dev.rippo.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.domain.model.RippoPreferencesState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaDataSettingsW3bTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mediaCategory_rendersOnlyMediaSection_andCallbacksWork() {
        var newSpeed = 0f
        var qualityCycles = 0

        composeRule.setContent {
            MaterialTheme {
                MediaAndDataSettingsScreen(
                    preferences = RippoPreferencesState(),
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = { newSpeed = it },
                    onHistoryRetentionDaysChange = {},
                    onClearCache = {},
                    onExportDiagnosticLog = {},
                    onBack = {},
                    onCycleVideoQuality = { qualityCycles++ },
                    category = SettingsCategory.MEDIA,
                )
            }
        }

        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("toggle_unwatermarked_save"))
        composeRule.onNodeWithTag("toggle_unwatermarked_save").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_autoplay_live_photo").assertIsDisplayed()
        composeRule.onNodeWithTag("row_video_quality").assertIsDisplayed()

        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("row_default_video_speed"))
        composeRule.onNodeWithTag("row_default_video_speed").performClick()
        composeRule.onNodeWithTag("speed_option_1.5").performClick()
        assertEquals(1.5f, newSpeed, 0.01f)

        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("row_video_quality"))
        composeRule.onNodeWithTag("row_video_quality").performClick()
        composeRule.onNodeWithTag("video_quality_option_FULL_HD").performClick()
        assertEquals(1, qualityCycles)

        composeRule.onNodeWithTag("retention_chip_90").assertDoesNotExist()
        composeRule.onNodeWithTag("row_clear_cache").assertDoesNotExist()
        composeRule.onNodeWithTag("row_about_version").assertDoesNotExist()
        composeRule.onNodeWithTag("row_export_diagnostic_log").assertDoesNotExist()
    }

    @Test
    fun dataCacheCategory_rendersOnlyDataCacheSection_andCallbacksWork() {
        var retention = 0
        var cleared = 0

        composeRule.setContent {
            MaterialTheme {
                MediaAndDataSettingsScreen(
                    preferences = RippoPreferencesState(),
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = {},
                    onHistoryRetentionDaysChange = { retention = it },
                    onClearCache = { cleared++ },
                    onExportDiagnosticLog = {},
                    onBack = {},
                    cacheSizeText = "24 MB",
                    category = SettingsCategory.DATA_CACHE,
                )
            }
        }

        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("row_history_retention_days"))
        composeRule.onNodeWithTag("row_history_retention_days").performClick()
        composeRule.onNodeWithTag("retention_option_90").performClick()
        assertEquals(90, retention)

        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("row_clear_cache"))
        composeRule.onNodeWithTag("row_clear_cache").performClick()
        assertEquals(1, cleared)

        composeRule.onNodeWithTag("toggle_unwatermarked_save").assertDoesNotExist()
        composeRule.onNodeWithTag("speed_chip_1.5").assertDoesNotExist()
        composeRule.onNodeWithTag("row_about_version").assertDoesNotExist()
        composeRule.onNodeWithTag("row_export_diagnostic_log").assertDoesNotExist()
    }

    @Test
    fun aboutCategory_rendersOnlyAboutSection_andCallbacksWork() {
        var exported = 0

        composeRule.setContent {
            MaterialTheme {
                MediaAndDataSettingsScreen(
                    preferences = RippoPreferencesState(),
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = {},
                    onHistoryRetentionDaysChange = {},
                    onClearCache = {},
                    onExportDiagnosticLog = { exported++ },
                    onBack = {},
                    appVersion = "0.1.0",
                    category = SettingsCategory.ABOUT,
                )
            }
        }

        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("row_about_version"))
        composeRule.onNodeWithTag("row_about_version").assertIsDisplayed()
        composeRule.onNodeWithText("v0.1.0").assertIsDisplayed()
        composeRule.onNodeWithTag("row_export_diagnostic_log").performClick()
        assertEquals(1, exported)

        composeRule.onNodeWithTag("toggle_unwatermarked_save").assertDoesNotExist()
        composeRule.onNodeWithTag("retention_chip_90").assertDoesNotExist()
        composeRule.onNodeWithTag("row_clear_cache").assertDoesNotExist()
    }
}
