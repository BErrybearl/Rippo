package dev.rippo.app.data.local

import dev.rippo.app.domain.filter.BackupCodec
import dev.rippo.app.domain.filter.BackupImportMode
import dev.rippo.app.domain.model.BackupEnvelope

/**
 * Abstraction for reading and writing backup JSON text (e.g. SAF Uri, File, or in-memory test fake).
 */
interface TextFileStorage {
    fun writeText(targetKey: String, content: String)
    fun readText(sourceKey: String): String?
}

/**
 * Persists and restores Rippo preferences + filter rules as portable v1 JSON.
 */
class PreferencesBackupStore(
    private val storage: TextFileStorage,
    private val codec: BackupCodec = BackupCodec()
) {
    fun exportToStorage(targetKey: String, envelope: BackupEnvelope): String {
        val serialized = codec.export(envelope)
        storage.writeText(targetKey, serialized)
        return serialized
    }

    fun importFromStorage(
        sourceKey: String,
        existing: BackupEnvelope,
        mode: BackupImportMode
    ): BackupEnvelope {
        val raw = storage.readText(sourceKey)
            ?: throw IllegalStateException("Backup not found at $sourceKey")
        val incoming = codec.import(raw)
        return codec.applyImport(existing, incoming, mode)
    }
}
