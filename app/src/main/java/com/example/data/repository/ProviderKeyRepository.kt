package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.ProviderKeyEntity
import com.example.data.local.ProviderKeySelectionEntity
import com.example.data.local.ProviderPreferenceEntity
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.SystemClock
import com.example.data.secure.ProviderKeyStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class ProviderKeyMetadata(
    val keyRecordId: String,
    val providerId: ProviderId,
    val label: String,
    val origin: CredentialOrigin,
    val enabled: Boolean,
    val isEncrypted: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

interface ProviderKeyRepository {
    fun observeKeys(): Flow<List<ProviderKeyMetadata>>
    fun observeActiveProvider(): Flow<ProviderId?>
    fun observeSelection(providerId: ProviderId): Flow<String?>
    suspend fun addKey(
        providerId: ProviderId,
        label: String,
        secret: String,
        origin: CredentialOrigin = CredentialOrigin.USER
    ): ProviderKeyMetadata
    suspend fun setEnabled(keyRecordId: String, enabled: Boolean)
    suspend fun selectActiveProvider(providerId: ProviderId?)
    suspend fun selectKey(providerId: ProviderId, keyRecordId: String?)
    suspend fun deleteKey(keyRecordId: String)
    suspend fun resolveKey(keyRecordId: String): ProviderKey?
    suspend fun resolveSelected(providerId: ProviderId? = null): ProviderKey?
    suspend fun repairPendingDeletes()
}

class RoomProviderKeyRepository(
    private val db: AppDatabase,
    private val keyStorage: ProviderKeyStorage,
    private val clock: Clock = SystemClock,
    private val uuidGenerator: () -> String = { UUID.randomUUID().toString() }
) : ProviderKeyRepository {

    private val keyDao = db.providerKeyDao()

    override fun observeKeys(): Flow<List<ProviderKeyMetadata>> =
        keyDao.observeKeys().map { list -> list.mapNotNull { it.toMetadata() } }

    override fun observeActiveProvider(): Flow<ProviderId?> =
        keyDao.observeActiveProviderId().map { id -> id?.let { ProviderId.fromId(it) } }

    override fun observeSelection(providerId: ProviderId): Flow<String?> =
        keyDao.observeSelectedKeyId(providerId.id)

    override suspend fun addKey(
        providerId: ProviderId,
        label: String,
        secret: String,
        origin: CredentialOrigin
    ): ProviderKeyMetadata {
        val trimmed = secret.trim()
        require(trimmed.isNotBlank()) { "API key secret must not be blank" }

        val keyRecordId = uuidGenerator()
        check(keyStorage.write(keyRecordId, trimmed)) {
            "Failed to verify stored secret for key record $keyRecordId"
        }

        val now = clock.nowEpochMs()
        val entity = ProviderKeyEntity(
            keyRecordId = keyRecordId,
            providerId = providerId.id,
            label = label.trim().ifBlank { providerId.id },
            origin = origin.name,
            enabled = true,
            isEncrypted = keyStorage.isEncrypted,
            pendingDelete = false,
            createdAt = now,
            updatedAt = now
        )

        db.withTransaction {
            val hasSelection = keyDao.getSelectionSync(providerId.id)?.keyRecordId != null
            val hasActiveProvider = keyDao.getPreferenceSync()?.activeProviderId != null
            keyDao.insertKeyAndSelect(
                key = entity,
                selectForProvider = !hasSelection,
                setAsActiveProvider = !hasActiveProvider,
                nowEpochMs = now
            )
        }

        return entity.toMetadata()!!
    }

    override suspend fun setEnabled(keyRecordId: String, enabled: Boolean) {
        keyDao.setEnabled(keyRecordId, enabled, clock.nowEpochMs())
    }

    override suspend fun selectActiveProvider(providerId: ProviderId?) {
        keyDao.upsertPreference(
            ProviderPreferenceEntity(
                id = 1,
                activeProviderId = providerId?.id,
                updatedAt = clock.nowEpochMs()
            )
        )
    }

    override suspend fun selectKey(providerId: ProviderId, keyRecordId: String?) {
        val now = clock.nowEpochMs()
        if (keyRecordId == null) {
            keyDao.upsertSelection(
                ProviderKeySelectionEntity(
                    providerId = providerId.id,
                    keyRecordId = null,
                    updatedAt = now
                )
            )
            return
        }
        val key = keyDao.getKeyById(keyRecordId)
            ?: throw IllegalArgumentException("Unknown keyRecordId: $keyRecordId")
        require(key.providerId == providerId.id && !key.pendingDelete) {
            "Key $keyRecordId cannot be selected for provider ${providerId.id}"
        }
        keyDao.upsertSelection(
            ProviderKeySelectionEntity(
                providerId = providerId.id,
                keyRecordId = keyRecordId,
                updatedAt = now
            )
        )
    }

    override suspend fun deleteKey(keyRecordId: String) {
        val now = clock.nowEpochMs()
        keyDao.setPendingDelete(keyRecordId, true, now)
        keyStorage.delete(keyRecordId)
        if (keyStorage.read(keyRecordId).isBlank()) {
            keyDao.deleteKeyById(keyRecordId)
        }
    }

    override suspend fun resolveKey(keyRecordId: String): ProviderKey? {
        val entity = keyDao.getKeyById(keyRecordId) ?: return null
        if (!entity.enabled || entity.pendingDelete) return null
        val providerId = ProviderId.fromId(entity.providerId) ?: return null
        val origin = runCatching { CredentialOrigin.valueOf(entity.origin) }.getOrNull() ?: return null
        val secret = keyStorage.read(keyRecordId)
        if (secret.isBlank()) return null
        return ProviderKey.create(
            keyRecordId = entity.keyRecordId,
            providerId = providerId,
            origin = origin,
            secretValue = secret
        )
    }

    override suspend fun resolveSelected(providerId: ProviderId?): ProviderKey? {
        val targetProvider = providerId
            ?: keyDao.getPreferenceSync()?.activeProviderId?.let { ProviderId.fromId(it) }
            ?: return null
        val selectedId = keyDao.getSelectionSync(targetProvider.id)?.keyRecordId ?: return null
        return resolveKey(selectedId)
    }

    override suspend fun repairPendingDeletes() {
        val pending = keyDao.getPendingDeleteKeysSync()
        for (entity in pending) {
            keyStorage.delete(entity.keyRecordId)
            if (keyStorage.read(entity.keyRecordId).isBlank()) {
                keyDao.deleteKeyById(entity.keyRecordId)
            }
        }
    }

    private fun ProviderKeyEntity.toMetadata(): ProviderKeyMetadata? {
        val pId = ProviderId.fromId(providerId) ?: return null
        val credOrigin = runCatching { CredentialOrigin.valueOf(origin) }.getOrNull() ?: return null
        return ProviderKeyMetadata(
            keyRecordId = keyRecordId,
            providerId = pId,
            label = label,
            origin = credOrigin,
            enabled = enabled,
            isEncrypted = isEncrypted,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }
}
