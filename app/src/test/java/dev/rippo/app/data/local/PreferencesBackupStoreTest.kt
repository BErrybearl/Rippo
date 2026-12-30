package dev.rippo.app.data.local

import dev.rippo.app.domain.filter.BackupImportMode
import dev.rippo.app.domain.model.BackupEnvelope
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.KeywordRule
import org.junit.Assert.assertEquals
import org.junit.Test

class PreferencesBackupStoreTest {

    private class InMemoryTextStorage : TextFileStorage {
        private val files = LinkedHashMap<String, String>()
        override fun writeText(targetKey: String, content: String) {
            files[targetKey] = content
        }
        override fun readText(sourceKey: String): String? = files[sourceKey]
    }

    @Test
    fun exportAndMergeImportRoundTrip() {
        val storage = InMemoryTextStorage()
        val store = PreferencesBackupStore(storage)

        val toExport = BackupEnvelope(
            exportedAt = "2026-12-24T23:10:00+08:00",
            filters = FilterConfig(
                keywords = listOf(KeywordRule("spam")),
                mutedTopics = listOf("Noise")
            )
        )
        store.exportToStorage("backup.json", toExport)

        val existing = BackupEnvelope(
            exportedAt = "2026-12-24T20:00:00+08:00",
            filters = FilterConfig(
                keywords = listOf(KeywordRule("existing_rule"))
            )
        )

        val merged = store.importFromStorage("backup.json", existing, BackupImportMode.MERGE)
        assertEquals(listOf("existing_rule", "spam"), merged.filters.keywords.map { it.text })
        assertEquals(listOf("Noise"), merged.filters.mutedTopics)
    }
}
