package dev.rippo.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.rippo.app.domain.model.FilterScope

/**
 * 4-dimension content filter rule category.
 */
enum class FilterRuleType {
    KEYWORD,
    USER,
    TOPIC,
    SOURCE
}

/**
 * Persisted local filter rule for keywords, muted users, topics, or client source tails.
 */
@Entity(
    tableName = "filter_rules",
    indices = [Index(value = ["ruleType", "pattern"], unique = true)]
)
data class FilterRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val ruleType: FilterRuleType,
    val pattern: String,
    val displayName: String = "",
    val scopes: Set<FilterScope> = setOf(
        FilterScope.POST,
        FilterScope.REPOST,
        FilterScope.COMMENT
    ),
    val enabled: Boolean = true,
    val createdAtMillis: Long
)
