package dev.rippo.app.data.repo

import dev.rippo.app.domain.filter.BackupCodec
import dev.rippo.app.domain.filter.BackupImportMode
import dev.rippo.app.domain.model.BackupEnvelope
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPreferencesState
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

sealed interface BackupImportResult {
    data class Success(
        val envelope: BackupEnvelope,
        val mode: BackupImportMode
    ) : BackupImportResult

    data class Failure(
        val reason: String,
        val cause: Throwable? = null
    ) : BackupImportResult
}

/**
 * 负责屏蔽规则与偏好设置的 JSON 导出、schemaVersion 校验，以及覆盖（REPLACE）/合并（MERGE）导入。
 */
class FilterBackupCoordinator(
    json: Json = BackupCodec.defaultJson
) {
    private val codec = BackupCodec(json)

    fun exportToJson(
        preferences: RippoPreferencesState,
        filters: FilterConfig,
        exportedAt: String
    ): String {
        val envelope = BackupEnvelope(
            schemaVersion = BackupCodec.CURRENT_SCHEMA_VERSION,
            exportedAt = exportedAt,
            app = BackupCodec.EXPECTED_APP_NAME,
            preferences = preferences,
            filters = filters
        )
        return codec.export(envelope)
    }

    /**
     * 解析并校验备份 JSON，按指定模式生成最终的 `BackupEnvelope`：
     * - `REPLACE`：使用导入文件中的偏好设置与屏蔽规则完全覆盖当前配置。
     * - `MERGE`：保留当前偏好设置，并对四维屏蔽规则做去重合并。
     */
    fun importFromJson(
        rawJson: String,
        currentPreferences: RippoPreferencesState,
        currentFilters: FilterConfig,
        mode: BackupImportMode
    ): BackupImportResult {
        if (rawJson.isBlank()) {
            return BackupImportResult.Failure("Backup JSON is empty")
        }

        val incoming = try {
            codec.import(rawJson)
        } catch (e: SerializationException) {
            return BackupImportResult.Failure("Invalid backup JSON format", e)
        } catch (e: IllegalArgumentException) {
            return BackupImportResult.Failure(e.message ?: "Invalid backup payload", e)
        }

        val existing = BackupEnvelope(
            schemaVersion = BackupCodec.CURRENT_SCHEMA_VERSION,
            exportedAt = "",
            app = BackupCodec.EXPECTED_APP_NAME,
            preferences = currentPreferences,
            filters = currentFilters
        )
        val resolved = try {
            codec.applyImport(existing = existing, incoming = incoming, mode = mode)
        } catch (e: IllegalArgumentException) {
            return BackupImportResult.Failure(e.message ?: "Invalid backup payload", e)
        }
        return BackupImportResult.Success(envelope = resolved, mode = mode)
    }
}
