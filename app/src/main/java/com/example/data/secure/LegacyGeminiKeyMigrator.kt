package com.example.data.secure

import com.example.data.local.AppDatabase
import com.example.data.local.ProviderKeyEntity
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.SystemClock
import java.util.UUID

/**
 * Migrates the legacy `gemini_api_key` into an opaque `llm_key_<UUID>` record in [ProviderKeyStorage]
 * paired with a Room [ProviderKeyEntity] (`origin = LEGACY_GEMINI`).
 *
 * Never touches `reader_api_key`, and only erases old `gemini_api_key` copies after Room commit
 * and opaque secret read-back both succeed (unless [secrets] and [clear] alias the same file).
 */
class LegacyGeminiKeyMigrator(
    private val db: AppDatabase,
    private val secrets: KeyStorage,
    private val clear: KeyStorage,
    private val clock: Clock = SystemClock,
    private val uuidGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private val providerKeyStorage = ProviderKeyStorage(secrets)

    suspend fun migrateIfNeeded(): ProviderKeyEntity? {
        val keyDao = db.providerKeyDao()
        val storedNamed = secrets.read(GEMINI_KEY_NAME)
        val clearNamed = clear.read(GEMINI_KEY_NAME)
        val legacyValue = valueAfterMigration(stored = storedNamed, legacy = clearNamed)

        val existingLegacy = keyDao.getKeyByOrigin(CredentialOrigin.LEGACY_GEMINI.name)
        if (existingLegacy != null) {
            var opaqueSecret = providerKeyStorage.read(existingLegacy.keyRecordId)
            if (opaqueSecret.isBlank() && legacyValue.isNotBlank()) {
                if (providerKeyStorage.write(existingLegacy.keyRecordId, legacyValue)) {
                    opaqueSecret = providerKeyStorage.read(existingLegacy.keyRecordId)
                }
            }
            if (opaqueSecret.isNotBlank()) {
                eraseNamedCopiesIfSafe()
            }
            return existingLegacy
        }

        if (legacyValue.isBlank()) return null

        val keyRecordId = uuidGenerator()
        if (!providerKeyStorage.write(keyRecordId, legacyValue)) {
            return null
        }

        val now = clock.nowEpochMs()
        val entity = ProviderKeyEntity(
            keyRecordId = keyRecordId,
            providerId = ProviderId.GEMINI.id,
            label = "Gemini (migrated)",
            origin = CredentialOrigin.LEGACY_GEMINI.name,
            enabled = true,
            isEncrypted = secrets.isEncrypted,
            pendingDelete = false,
            createdAt = now,
            updatedAt = now
        )

        val hasActiveProvider = keyDao.getPreferenceSync()?.activeProviderId != null
        val hasGeminiSelection = keyDao.getSelectionSync(ProviderId.GEMINI.id)?.keyRecordId != null

        keyDao.insertKeyAndSelect(
            key = entity,
            selectForProvider = !hasGeminiSelection,
            setAsActiveProvider = !hasActiveProvider,
            nowEpochMs = now
        )

        val committed = keyDao.getKeyById(keyRecordId)
        val readBack = providerKeyStorage.read(keyRecordId)
        if (committed != null && readBack == legacyValue) {
            eraseNamedCopiesIfSafe()
        }

        return entity
    }

    private fun eraseNamedCopiesIfSafe() {
        if (sameStore(secrets, clear)) return
        if (clear.read(GEMINI_KEY_NAME).isNotBlank()) {
            clear.write(GEMINI_KEY_NAME, "")
        }
        if (secrets.read(GEMINI_KEY_NAME).isNotBlank()) {
            secrets.write(GEMINI_KEY_NAME, "")
        }
    }
}
