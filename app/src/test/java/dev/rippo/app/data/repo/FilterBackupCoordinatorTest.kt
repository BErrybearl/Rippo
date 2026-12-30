package dev.rippo.app.data.repo

import dev.rippo.app.domain.filter.BackupImportMode
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.MutedUser
import dev.rippo.app.domain.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterBackupCoordinatorTest {

    private val coordinator = FilterBackupCoordinator()

    @Test
    fun exportAndReplaceImport_restoresPreferencesAndFilters() {
        val prefs = RippoPreferencesState(themeMode = ThemeMode.AMOLED_BLACK, fontScale = 1.15f)
        val filters = FilterConfig(
            hideAds = true,
            hideHotSearch = true,
            keywords = listOf(KeywordRule("spoilers")),
            mutedUsers = listOf(MutedUser("1001", "NoiseAccount")),
            mutedTopics = listOf("Clickbait"),
            mutedSources = listOf("BotClient")
        )

        val json = coordinator.exportToJson(prefs, filters, exportedAt = "2026-12-24T12:00:00Z")
        val result = coordinator.importFromJson(
            rawJson = json,
            currentPreferences = RippoPreferencesState(),
            currentFilters = FilterConfig(),
            mode = BackupImportMode.REPLACE
        )

        assertTrue(result is BackupImportResult.Success)
        val success = result as BackupImportResult.Success
        assertEquals(prefs, success.envelope.preferences)
        assertEquals(filters, success.envelope.filters)
    }

    @Test
    fun mergeImport_deduplicatesRulesAndPreservesCurrentPreferences() {
        val currentPrefs = RippoPreferencesState(themeMode = ThemeMode.DARK)
        val currentFilters = FilterConfig(
            hideAds = true,
            hideHotSearch = false,
            keywords = listOf(KeywordRule("Spoiler", setOf(FilterScope.POST))),
            mutedUsers = listOf(MutedUser("1001", "UserA")),
            mutedTopics = listOf("TopicA"),
            mutedSources = listOf("SourceA")
        )

        val importedJson = coordinator.exportToJson(
            preferences = RippoPreferencesState(themeMode = ThemeMode.LIGHT),
            filters = FilterConfig(
                hideAds = false,
                hideHotSearch = true,
                keywords = listOf(
                    KeywordRule("spoiler", setOf(FilterScope.POST)),
                    KeywordRule("Ads", setOf(FilterScope.POST, FilterScope.REPOST))
                ),
                mutedUsers = listOf(
                    MutedUser("1001", "UserA"),
                    MutedUser("1002", "UserB")
                ),
                mutedTopics = listOf("TopicA", "TopicB"),
                mutedSources = listOf("SourceA", "SourceB")
            ),
            exportedAt = "2026-12-24T12:30:00Z"
        )

        val result = coordinator.importFromJson(
            rawJson = importedJson,
            currentPreferences = currentPrefs,
            currentFilters = currentFilters,
            mode = BackupImportMode.MERGE
        )

        assertTrue(result is BackupImportResult.Success)
        val merged = (result as BackupImportResult.Success).envelope
        assertEquals(ThemeMode.DARK, merged.preferences.themeMode)
        assertTrue(merged.filters.hideAds)
        assertTrue(merged.filters.hideHotSearch)
        assertEquals(2, merged.filters.keywords.size)
        assertEquals(listOf("1001", "1002"), merged.filters.mutedUsers.map { it.uid })
        assertEquals(listOf("TopicA", "TopicB"), merged.filters.mutedTopics)
        assertEquals(listOf("SourceA", "SourceB"), merged.filters.mutedSources)
    }

    @Test
    fun importFromJson_rejectsMalformedJsonAndUnsupportedSchemaVersion() {
        val malformed = coordinator.importFromJson(
            rawJson = "{ not valid json",
            currentPreferences = RippoPreferencesState(),
            currentFilters = FilterConfig(),
            mode = BackupImportMode.REPLACE
        )
        assertTrue(malformed is BackupImportResult.Failure)

        val wrongVersionJson = """
            {
              "schemaVersion": 99,
              "exportedAt": "2026-12-24T00:00:00Z",
              "app": "Rippo"
            }
        """.trimIndent()
        val wrongVersion = coordinator.importFromJson(
            rawJson = wrongVersionJson,
            currentPreferences = RippoPreferencesState(),
            currentFilters = FilterConfig(),
            mode = BackupImportMode.REPLACE
        )
        assertTrue(wrongVersion is BackupImportResult.Failure)
        assertTrue((wrongVersion as BackupImportResult.Failure).reason.contains("schemaVersion"))
    }
}
