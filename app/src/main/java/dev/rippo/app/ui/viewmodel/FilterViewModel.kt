package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import dev.rippo.app.domain.filter.BackupImportMode
import dev.rippo.app.data.repo.BackupImportResult
import dev.rippo.app.data.repo.FilterBackupCoordinator
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.MutedUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

/** JSON 导入导出的最近一次结果，供界面展示提示。 */
sealed interface BackupUiStatus {
    object Idle : BackupUiStatus

    data class Exported(val exportedAt: String) : BackupUiStatus

    data class ImportApplied(
        val mode: BackupImportMode,
        val exportedAt: String
    ) : BackupUiStatus

    data class Failed(val reason: String) : BackupUiStatus
}

/** 过滤中心界面状态。 */
data class FilterUiState(
    val preferences: RippoPreferencesState = RippoPreferencesState(),
    val filterConfig: FilterConfig = FilterConfig(),
    val exportedJson: String? = null,
    val backupStatus: BackupUiStatus = BackupUiStatus.Idle
)

/**
 * 四维屏蔽规则与 JSON 备份 ViewModel。
 *
 * 所有规则操作都生成新的 `FilterConfig`，并通过回调通知仓库或偏好存储，确保时间线即时生效。
 */
class FilterViewModel(
    initialPreferences: RippoPreferencesState = RippoPreferencesState(),
    initialFilterConfig: FilterConfig = FilterConfig(),
    private val backupCoordinator: FilterBackupCoordinator = FilterBackupCoordinator(),
    private val onPreferencesChanged: (RippoPreferencesState) -> Unit = {},
    private val onFilterConfigChanged: (FilterConfig) -> Unit = {}
) : ViewModel() {

    private val mutableState = MutableStateFlow(
        FilterUiState(
            preferences = initialPreferences,
            filterConfig = initialFilterConfig
        )
    )
    val state: StateFlow<FilterUiState> = mutableState.asStateFlow()

    fun setHideAds(enabled: Boolean) {
        updateFilterConfig { it.copy(hideAds = enabled) }
    }

    fun setHideHotSearch(enabled: Boolean) {
        updateFilterConfig { it.copy(hideHotSearch = enabled) }
    }

    fun setHideRecommendations(enabled: Boolean) {
        updateFilterConfig { it.copy(hideRecommendations = enabled) }
    }

    fun setPreferences(preferences: RippoPreferencesState) {
        if (mutableState.value.preferences == preferences) return
        mutableState.update { it.copy(preferences = preferences) }
        onPreferencesChanged(preferences)
    }

    /**
     * R3-5：从外部状态源（DataStore / 壳层传入偏好）单向同步到 FilterViewModel，
     * 不反向触发 [onPreferencesChanged]，避免重建或冷流首帧把偏好回写覆盖到存储。
     */
    fun syncPreferencesFromExternal(preferences: RippoPreferencesState) {
        if (mutableState.value.preferences == preferences) return
        mutableState.update { it.copy(preferences = preferences) }
    }

    fun replaceFilterConfig(config: FilterConfig) {
        if (mutableState.value.filterConfig == config) return
        mutableState.update { it.copy(filterConfig = config) }
        onFilterConfigChanged(config)
    }

    fun addKeyword(rule: KeywordRule) {
        val normalized = rule.text.trim()
        if (normalized.isEmpty() || rule.scopes.isEmpty()) return

        updateFilterConfig { config ->
            val existingIndex = config.keywords.indexOfFirst {
                it.text.equals(normalized, ignoreCase = true)
            }
            val keywords = if (existingIndex >= 0) {
                config.keywords.mapIndexed { index, existing ->
                    if (index != existingIndex) {
                        existing
                    } else {
                        existing.copy(
                            text = normalized,
                            scopes = existing.scopes + rule.scopes,
                            enabled = existing.enabled || rule.enabled
                        )
                    }
                }
            } else {
                config.keywords + rule.copy(text = normalized)
            }
            config.copy(keywords = keywords)
        }
    }

    fun toggleKeyword(text: String, enabled: Boolean) {
        updateFilterConfig { config ->
            config.copy(
                keywords = config.keywords.map { rule ->
                    if (rule.text.equals(text, ignoreCase = true)) {
                        rule.copy(enabled = enabled)
                    } else {
                        rule
                    }
                }
            )
        }
    }

    fun removeKeyword(text: String) {
        updateFilterConfig { config ->
            config.copy(
                keywords = config.keywords.filterNot {
                    it.text.equals(text, ignoreCase = true)
                }
            )
        }
    }

    fun addMutedUser(user: MutedUser) {
        val uid = user.uid.trim()
        val name = user.name.trim()
        if (uid.isEmpty() && name.isEmpty()) return

        updateFilterConfig { config ->
            val existingIndex = config.mutedUsers.indexOfFirst { muted ->
                if (uid.isNotEmpty()) {
                    muted.uid == uid
                } else {
                    muted.uid.isBlank() && muted.name.equals(name, ignoreCase = true)
                }
            }
            val mutedUsers = if (existingIndex >= 0) {
                config.mutedUsers.mapIndexed { index, muted ->
                    if (index != existingIndex) {
                        muted
                    } else {
                        muted.copy(
                            name = muted.name.ifBlank { name },
                            enabled = muted.enabled || user.enabled
                        )
                    }
                }
            } else {
                config.mutedUsers + user.copy(uid = uid, name = name)
            }
            config.copy(mutedUsers = mutedUsers)
        }
    }

    fun toggleMutedUser(uid: String, enabled: Boolean) {
        updateFilterConfig { config ->
            config.copy(
                mutedUsers = config.mutedUsers.map { user ->
                    if (user.uid == uid.trim()) user.copy(enabled = enabled) else user
                }
            )
        }
    }

    fun removeMutedUser(uid: String) {
        val normalized = uid.trim()
        updateFilterConfig { config ->
            config.copy(
                mutedUsers = config.mutedUsers.filterNot { it.uid == normalized }
            )
        }
    }

    fun addMutedTopic(topic: String) {
        val normalized = ContentFilterEngine.normalizeTopic(topic) ?: return
        updateFilterConfig { config ->
            if (config.mutedTopics.any { it.equals(normalized, ignoreCase = true) }) {
                config
            } else {
                config.copy(mutedTopics = config.mutedTopics + normalized)
            }
        }
    }

    fun removeMutedTopic(topic: String) {
        val normalized = ContentFilterEngine.normalizeTopic(topic) ?: return
        updateFilterConfig { config ->
            config.copy(
                mutedTopics = config.mutedTopics.filterNot {
                    it.equals(normalized, ignoreCase = true)
                }
            )
        }
    }

    fun addMutedSource(source: String) {
        val normalized = source.trim()
        if (normalized.isEmpty()) return
        updateFilterConfig { config ->
            if (config.mutedSources.any { it.equals(normalized, ignoreCase = true) }) {
                config
            } else {
                config.copy(mutedSources = config.mutedSources + normalized)
            }
        }
    }

    fun removeMutedSource(source: String) {
        val normalized = source.trim()
        updateFilterConfig { config ->
            config.copy(
                mutedSources = config.mutedSources.filterNot {
                    it.equals(normalized, ignoreCase = true)
                }
            )
        }
    }

    /** 导出当前偏好与四维规则；返回值与状态中的 exportedJson 完全一致。 */
    fun exportJson(exportedAt: String = Instant.now().toString()): String {
        val current = mutableState.value
        val json = backupCoordinator.exportToJson(
            preferences = current.preferences,
            filters = current.filterConfig,
            exportedAt = exportedAt
        )
        mutableState.update {
            it.copy(
                exportedJson = json,
                backupStatus = BackupUiStatus.Exported(exportedAt)
            )
        }
        return json
    }

    /** 导入 JSON；成功后原子替换当前状态，失败时保持原规则不变。 */
    fun importJson(
        rawJson: String,
        mode: BackupImportMode = BackupImportMode.REPLACE
    ): BackupImportResult {
        val current = mutableState.value
        val result = backupCoordinator.importFromJson(
            rawJson = rawJson,
            currentPreferences = current.preferences,
            currentFilters = current.filterConfig,
            mode = mode
        )
        return when (result) {
            is BackupImportResult.Success -> {
                val envelope = result.envelope
                mutableState.update {
                    it.copy(
                        preferences = envelope.preferences,
                        filterConfig = envelope.filters,
                        exportedJson = null,
                        backupStatus = BackupUiStatus.ImportApplied(
                            mode = result.mode,
                            exportedAt = envelope.exportedAt
                        )
                    )
                }
                onFilterConfigChanged(envelope.filters)
                onPreferencesChanged(envelope.preferences)
                result
            }

            is BackupImportResult.Failure -> {
                mutableState.update {
                    it.copy(backupStatus = BackupUiStatus.Failed(result.reason))
                }
                result
            }
        }
    }

    private fun updateFilterConfig(transform: (FilterConfig) -> FilterConfig) {
        val current = mutableState.value.filterConfig
        val updated = transform(current)
        if (updated == current) return
        mutableState.update { it.copy(filterConfig = updated) }
        onFilterConfigChanged(updated)
    }
}
