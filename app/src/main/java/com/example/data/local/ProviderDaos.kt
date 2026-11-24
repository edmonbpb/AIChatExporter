package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ProviderKeyDao {

    @Query("SELECT * FROM provider_keys WHERE pending_delete = 0 ORDER BY created_at ASC")
    fun observeKeys(): Flow<List<ProviderKeyEntity>>

    @Query("SELECT * FROM provider_keys WHERE pending_delete = 0 ORDER BY created_at ASC")
    suspend fun getAllKeysSync(): List<ProviderKeyEntity>

    @Query("SELECT * FROM provider_keys WHERE pending_delete = 1")
    suspend fun getPendingDeleteKeysSync(): List<ProviderKeyEntity>

    @Query("SELECT * FROM provider_keys WHERE key_record_id = :keyRecordId")
    suspend fun getKeyById(keyRecordId: String): ProviderKeyEntity?

    @Query("SELECT * FROM provider_keys WHERE origin = :origin AND pending_delete = 0 LIMIT 1")
    suspend fun getKeyByOrigin(origin: String): ProviderKeyEntity?

    @Query("SELECT * FROM provider_keys WHERE provider_id = :providerId AND enabled = 1 AND pending_delete = 0 ORDER BY created_at ASC LIMIT 1")
    suspend fun getFirstEnabledKeyForProvider(providerId: String): ProviderKeyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKey(entity: ProviderKeyEntity)

    @Query("UPDATE provider_keys SET enabled = :enabled, updated_at = :updatedAt WHERE key_record_id = :keyRecordId")
    suspend fun setEnabled(keyRecordId: String, enabled: Boolean, updatedAt: Long)

    @Query("UPDATE provider_keys SET pending_delete = :pendingDelete, updated_at = :updatedAt WHERE key_record_id = :keyRecordId")
    suspend fun setPendingDelete(keyRecordId: String, pendingDelete: Boolean, updatedAt: Long)

    @Query("DELETE FROM provider_keys WHERE key_record_id = :keyRecordId")
    suspend fun deleteKeyById(keyRecordId: String)

    @Query("SELECT active_provider_id FROM provider_preferences WHERE id = 1")
    fun observeActiveProviderId(): Flow<String?>

    @Query("SELECT * FROM provider_preferences WHERE id = 1")
    suspend fun getPreferenceSync(): ProviderPreferenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreference(entity: ProviderPreferenceEntity)

    @Query("SELECT key_record_id FROM provider_key_selections WHERE provider_id = :providerId")
    fun observeSelectedKeyId(providerId: String): Flow<String?>

    @Query("SELECT * FROM provider_key_selections WHERE provider_id = :providerId")
    suspend fun getSelectionSync(providerId: String): ProviderKeySelectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSelection(entity: ProviderKeySelectionEntity)

    @Query("DELETE FROM provider_key_selections WHERE provider_id = :providerId")
    suspend fun clearSelection(providerId: String)

    @Transaction
    suspend fun insertKeyAndSelect(
        key: ProviderKeyEntity,
        selectForProvider: Boolean,
        setAsActiveProvider: Boolean,
        nowEpochMs: Long
    ) {
        insertKey(key)
        if (selectForProvider) {
            upsertSelection(
                ProviderKeySelectionEntity(
                    providerId = key.providerId,
                    keyRecordId = key.keyRecordId,
                    updatedAt = nowEpochMs
                )
            )
        }
        if (setAsActiveProvider) {
            upsertPreference(
                ProviderPreferenceEntity(
                    id = 1,
                    activeProviderId = key.providerId,
                    updatedAt = nowEpochMs
                )
            )
        }
    }
}

@Dao
interface ProviderModelDao {

    @Query("SELECT * FROM provider_models WHERE key_record_id = :keyRecordId ORDER BY CASE WHEN rank IS NULL THEN 1 ELSE 0 END, rank ASC, model_id ASC")
    fun observeModelsForKey(keyRecordId: String): Flow<List<ProviderModelEntity>>

    @Query("SELECT * FROM provider_models WHERE key_record_id = :keyRecordId ORDER BY CASE WHEN rank IS NULL THEN 1 ELSE 0 END, rank ASC, model_id ASC")
    suspend fun getModelsForKeySync(keyRecordId: String): List<ProviderModelEntity>

    @Query("SELECT * FROM provider_models WHERE key_record_id = :keyRecordId AND usable = 1 ORDER BY CASE WHEN rank IS NULL THEN 1 ELSE 0 END, rank ASC, model_id ASC")
    suspend fun getUsableModelsForKeySync(keyRecordId: String): List<ProviderModelEntity>

    @Query("SELECT * FROM provider_models WHERE key_record_id = :keyRecordId AND model_id = :modelId")
    suspend fun getModelSync(keyRecordId: String, modelId: String): ProviderModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModels(models: List<ProviderModelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModel(model: ProviderModelEntity)

    @Query("UPDATE provider_models SET cooldown_until_epoch_ms = :cooldownUntilEpochMs, consecutive_failures = :consecutiveFailures WHERE key_record_id = :keyRecordId AND model_id = :modelId")
    suspend fun updateCooldown(
        keyRecordId: String,
        modelId: String,
        cooldownUntilEpochMs: Long?,
        consecutiveFailures: Int
    )

    @Query("DELETE FROM provider_models WHERE key_record_id = :keyRecordId")
    suspend fun deleteModelsForKey(keyRecordId: String)

    @Transaction
    suspend fun replaceModelsForKey(keyRecordId: String, models: List<ProviderModelEntity>) {
        deleteModelsForKey(keyRecordId)
        if (models.isNotEmpty()) {
            upsertModels(models)
        }
    }
}

@Dao
interface ProviderScanDao {

    @Query("SELECT * FROM provider_scans WHERE key_record_id = :keyRecordId ORDER BY started_at DESC")
    fun observeScansForKey(keyRecordId: String): Flow<List<ProviderScanEntity>>

    @Query("SELECT * FROM provider_scans WHERE scan_id = :scanId")
    suspend fun getScanById(scanId: String): ProviderScanEntity?

    @Query("SELECT * FROM provider_scans WHERE key_record_id = :keyRecordId ORDER BY started_at DESC LIMIT 1")
    suspend fun getLatestScanForKeySync(keyRecordId: String): ProviderScanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScan(scan: ProviderScanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertObservation(observation: ProviderProbeObservationEntity)

    @Query("SELECT * FROM provider_probe_observations WHERE key_record_id = :keyRecordId ORDER BY observed_at DESC")
    fun observeObservationsForKey(keyRecordId: String): Flow<List<ProviderProbeObservationEntity>>

    @Query("SELECT * FROM provider_probe_observations WHERE scan_id = :scanId ORDER BY observed_at ASC")
    suspend fun getObservationsForScanSync(scanId: String): List<ProviderProbeObservationEntity>
}

@Dao
interface ProviderQuotaDao {

    @Query("SELECT * FROM provider_key_quotas WHERE key_record_id = :keyRecordId")
    fun observeQuotaForKey(keyRecordId: String): Flow<ProviderKeyQuotaEntity?>

    @Query("SELECT * FROM provider_key_quotas WHERE key_record_id = :keyRecordId")
    suspend fun getQuotaForKeySync(keyRecordId: String): ProviderKeyQuotaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuota(quota: ProviderKeyQuotaEntity)

    @Query("DELETE FROM provider_key_quotas WHERE key_record_id = :keyRecordId")
    suspend fun clearQuotaForKey(keyRecordId: String)
}
