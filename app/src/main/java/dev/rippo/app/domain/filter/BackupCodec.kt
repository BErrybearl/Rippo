package dev.rippo.app.domain.filter

import dev.rippo.app.domain.model.BackupEnvelope
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.MutedUser
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class BackupImportMode {
    REPLACE,
    MERGE
}

/**
 * JSON serializer and merger for Rippo preferences and filter rules (schemaVersion = 1).
 */
class BackupCodec(
    private val json: Json = defaultJson
) {
    fun export(envelope: BackupEnvelope): String {
        validateEnvelope(envelope)
        return json.encodeToString(envelope)
    }

    fun import(rawJson: String): BackupEnvelope {
        require(rawJson.isNotBlank()) { "Backup JSON must not be blank" }
        val envelope = json.decodeFromString<BackupEnvelope>(rawJson)
        validateEnvelope(envelope)
        return envelope
    }

    fun applyImport(
        existing: BackupEnvelope,
        incoming: BackupEnvelope,
        mode: BackupImportMode
    ): BackupEnvelope {
        validateEnvelope(existing)
        validateEnvelope(incoming)
        return when (mode) {
            BackupImportMode.REPLACE -> incoming
            BackupImportMode.MERGE -> existing.copy(
                exportedAt = incoming.exportedAt.ifBlank { existing.exportedAt },
                filters = mergeFilters(existing.filters, incoming.filters)
            )
        }
    }

    private fun validateEnvelope(envelope: BackupEnvelope) {
        require(envelope.schemaVersion == CURRENT_SCHEMA_VERSION) {
            "Unsupported backup schemaVersion: ${envelope.schemaVersion}; expected $CURRENT_SCHEMA_VERSION"
        }
        require(envelope.app == EXPECTED_APP_NAME) {
            "Unexpected app identifier: ${envelope.app}; expected $EXPECTED_APP_NAME"
        }
    }

    private fun mergeFilters(base: FilterConfig, incoming: FilterConfig): FilterConfig {
        val mergedKeywords = mergeKeywords(base.keywords, incoming.keywords)
        val mergedUsers = mergeUsers(base.mutedUsers, incoming.mutedUsers)
        val mergedTopics = (base.mutedTopics + incoming.mutedTopics)
            .mapNotNull { ContentFilterEngine.normalizeTopic(it) }
            .distinctBy { it.lowercase() }
        val mergedSources = (base.mutedSources + incoming.mutedSources)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }

        return FilterConfig(
            hideAds = base.hideAds || incoming.hideAds,
            hideHotSearch = base.hideHotSearch || incoming.hideHotSearch,
            hideRecommendations = base.hideRecommendations || incoming.hideRecommendations,
            keywords = mergedKeywords,
            mutedUsers = mergedUsers,
            mutedTopics = mergedTopics,
            mutedSources = mergedSources
        )
    }

    private fun mergeKeywords(
        base: List<KeywordRule>,
        incoming: List<KeywordRule>
    ): List<KeywordRule> {
        val byKey = LinkedHashMap<String, KeywordRule>()
        for (rule in base + incoming) {
            val normalized = rule.text.trim()
            if (normalized.isEmpty()) continue
            val key = normalized.lowercase()
            val prev = byKey[key]
            byKey[key] = if (prev == null) {
                rule.copy(text = normalized)
            } else {
                prev.copy(
                    scopes = prev.scopes + rule.scopes,
                    enabled = prev.enabled || rule.enabled
                )
            }
        }
        return byKey.values.toList()
    }

    private fun mergeUsers(
        base: List<MutedUser>,
        incoming: List<MutedUser>
    ): List<MutedUser> {
        val byKey = LinkedHashMap<String, MutedUser>()
        for (user in base + incoming) {
            val key = if (user.uid.isNotBlank()) "uid:${user.uid}" else "name:${user.name.trim().lowercase()}"
            if (key == "name:") continue
            val prev = byKey[key]
            byKey[key] = if (prev == null) {
                user
            } else {
                prev.copy(
                    name = user.name.ifBlank { prev.name },
                    enabled = prev.enabled || user.enabled
                )
            }
        }
        return byKey.values.toList()
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val SUPPORTED_SCHEMA_VERSION = CURRENT_SCHEMA_VERSION
        const val EXPECTED_APP_NAME = "Rippo"

        val defaultJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}
