package dev.rippo.app.domain.filter

import dev.rippo.app.domain.model.BackupEnvelope
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.MutedUser
import dev.rippo.app.domain.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {

    private val codec = BackupCodec()

    @Test
    fun exportAndImportRoundTripPreservesSchemaV1() {
        val original = BackupEnvelope(
            schemaVersion = 1,
            exportedAt = "2026-12-24T23:00:00+08:00",
            app = "Rippo",
            preferences = RippoPreferencesState(
                themeMode = ThemeMode.AMOLED_BLACK,
                densityMode = DensityMode.COMPACT
            ),
            filters = FilterConfig(
                hideAds = true,
                keywords = listOf(KeywordRule("promo", setOf(FilterScope.POST, FilterScope.REPOST))),
                mutedUsers = listOf(MutedUser("123456", "SampleUser")),
                mutedTopics = listOf("NoiseTopic"),
                mutedSources = listOf("BotClient")
            )
        )

        val json = codec.export(original)
        assertTrue(json.contains("\"schemaVersion\": 1"))
        val decoded = codec.import(json)
        assertEquals(original, decoded)
    }

    @Test(expected = IllegalArgumentException::class)
    fun importRejectsUnexpectedApp() {
        val badJson = """
            {
              "schemaVersion": 1,
              "exportedAt": "2026-12-24T23:00:00+08:00",
              "app": "OtherApp"
            }
        """.trimIndent()
        codec.import(badJson)
    }

    @Test(expected = IllegalArgumentException::class)
    fun applyImportRejectsUnsupportedSchemaVersion() {
        val existing = BackupEnvelope(exportedAt = "2026-12-24T22:00:00+08:00")
        val incoming = existing.copy(schemaVersion = 99)
        codec.applyImport(existing, incoming, BackupImportMode.REPLACE)
    }

    @Test(expected = IllegalArgumentException::class)
    fun applyImportRejectsUnexpectedApp() {
        val existing = BackupEnvelope(exportedAt = "2026-12-24T22:00:00+08:00")
        val incoming = existing.copy(app = "OtherApp")
        codec.applyImport(existing, incoming, BackupImportMode.MERGE)
    }

    @Test(expected = IllegalArgumentException::class)
    fun importRejectsUnsupportedSchemaVersion() {
        val badJson = """
            {
              "schemaVersion": 99,
              "exportedAt": "2026-12-24T23:00:00+08:00",
              "app": "Rippo"
            }
        """.trimIndent()
        codec.import(badJson)
    }

    @Test
    fun applyImportSupportsReplaceAndMergeModes() {
        val existing = BackupEnvelope(
            exportedAt = "2026-12-24T10:00:00+08:00",
            filters = FilterConfig(
                keywords = listOf(KeywordRule("alpha", setOf(FilterScope.POST))),
                mutedUsers = listOf(MutedUser("100", "UserA")),
                mutedTopics = listOf("TopicA"),
                mutedSources = listOf("SourceA")
            )
        )
        val incoming = BackupEnvelope(
            exportedAt = "2026-12-24T12:00:00+08:00",
            preferences = RippoPreferencesState(themeMode = ThemeMode.DARK),
            filters = FilterConfig(
                keywords = listOf(
                    KeywordRule("alpha", setOf(FilterScope.COMMENT)),
                    KeywordRule("beta", setOf(FilterScope.POST))
                ),
                mutedUsers = listOf(MutedUser("100", "UserA"), MutedUser("200", "UserB")),
                mutedTopics = listOf("#TopicA#", "TopicB"),
                mutedSources = listOf("SourceA", "SourceB")
            )
        )

        val replaced = codec.applyImport(existing, incoming, BackupImportMode.REPLACE)
        assertEquals(incoming, replaced)

        val merged = codec.applyImport(existing, incoming, BackupImportMode.MERGE)
        assertEquals(ThemeMode.SYSTEM, merged.preferences.themeMode)
        assertEquals(2, merged.filters.keywords.size)
        val alphaRule = merged.filters.keywords.first { it.text == "alpha" }
        assertEquals(setOf(FilterScope.POST, FilterScope.COMMENT), alphaRule.scopes)
        assertEquals(listOf("100", "200"), merged.filters.mutedUsers.map { it.uid })
        assertEquals(listOf("TopicA", "TopicB"), merged.filters.mutedTopics)
        assertEquals(listOf("SourceA", "SourceB"), merged.filters.mutedSources)
    }

    @Test
    fun importLegacyBackupWithoutIpLocationPositionFallsBackToHeaderSubline() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "exportedAt": "2026-12-27T10:00:00+08:00",
              "app": "Rippo",
              "preferences": {
                "themeMode": "DARK",
                "fontScale": 1.15
              }
            }
        """.trimIndent()

        val decoded = codec.import(legacyJson)

        assertEquals(ThemeMode.DARK, decoded.preferences.themeMode)
        assertEquals(1.15f, decoded.preferences.fontScale, 0.001f)
        assertEquals(IpLocationPosition.HEADER_SUBLINE, decoded.preferences.ipLocationPosition)
    }

    @Test
    fun exportImportRoundTripsIpLocationPosition() {
        val original = BackupEnvelope(
            exportedAt = "2026-12-28T10:00:00+08:00",
            preferences = RippoPreferencesState(ipLocationPosition = IpLocationPosition.FOOTER_ABOVE),
        )

        val json = codec.export(original)
        assertTrue(json.contains("\"ipLocationPosition\": \"FOOTER_ABOVE\""))
        assertEquals(original, codec.import(json))
    }

    @Test
    fun importLegacyBackupWithoutDetailCommentFocusOnEnterDefaultsFalse() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "exportedAt": "2026-12-27T10:00:00+08:00",
              "app": "Rippo",
              "preferences": {
                "themeMode": "DARK",
                "fontScale": 1.15
              }
            }
        """.trimIndent()

        val decoded = codec.import(legacyJson)

        assertEquals(ThemeMode.DARK, decoded.preferences.themeMode)
        assertFalse(decoded.preferences.detailCommentFocusOnEnter)
    }

    @Test
    fun exportImportRoundTripsDetailCommentFocusOnEnter() {
        val original = BackupEnvelope(
            exportedAt = "2026-12-28T11:00:00+08:00",
            preferences = RippoPreferencesState(detailCommentFocusOnEnter = true),
        )

        val json = codec.export(original)
        assertTrue(json.contains("\"detailCommentFocusOnEnter\": true"))
        assertEquals(original, codec.import(json))
    }
}
