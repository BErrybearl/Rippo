package dev.rippo.app.data.local.db

import androidx.room.TypeConverter
import dev.rippo.app.domain.model.FilterScope
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Room type converters for Rippo local database entities.
 */
class RippoTypeConverters {

    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromFilterScopes(scopes: Set<FilterScope>): String {
        return scopes.joinToString(separator = ",") { it.name }
    }

    @TypeConverter
    fun toFilterScopes(raw: String): Set<FilterScope> {
        if (raw.isBlank()) return emptySet()
        return raw.split(',')
            .mapNotNull { token ->
                val trimmed = token.trim()
                if (trimmed.isEmpty()) null
                else runCatching { FilterScope.valueOf(trimmed) }.getOrNull()
            }
            .toSet()
    }

    @TypeConverter
    fun fromFilterRuleType(type: FilterRuleType): String = type.name

    @TypeConverter
    fun toFilterRuleType(raw: String): FilterRuleType {
        return runCatching { FilterRuleType.valueOf(raw) }.getOrDefault(FilterRuleType.KEYWORD)
    }

    @TypeConverter
    fun fromDraftMode(mode: DraftMode): String = mode.name

    @TypeConverter
    fun toDraftMode(raw: String): DraftMode {
        return runCatching { DraftMode.valueOf(raw) }.getOrDefault(DraftMode.POST)
    }

    @TypeConverter
    fun fromStringList(items: List<String>): String {
        return json.encodeToString(items)
    }

    @TypeConverter
    fun toStringList(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }
}
