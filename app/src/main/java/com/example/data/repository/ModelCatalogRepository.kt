package com.example.data.repository

import com.example.data.local.AppDatabase
import com.example.data.local.ProviderKeyQuotaEntity
import com.example.data.local.ProviderModelEntity
import com.example.data.local.ProviderProbeObservationEntity
import com.example.data.local.ProviderScanEntity
import kotlinx.coroutines.flow.Flow

interface ModelCatalogRepository {
    fun observeModels(keyRecordId: String): Flow<List<ProviderModelEntity>>
    suspend fun getModels(keyRecordId: String): List<ProviderModelEntity>
    suspend fun getUsableModels(keyRecordId: String): List<ProviderModelEntity>
    suspend fun getModel(keyRecordId: String, modelId: String): ProviderModelEntity?
    suspend fun replaceDiscoveredModels(keyRecordId: String, models: List<ProviderModelEntity>)
    suspend fun upsertModel(model: ProviderModelEntity)
    suspend fun updateCooldown(
        keyRecordId: String,
        modelId: String,
        cooldownUntilEpochMs: Long?,
        consecutiveFailures: Int
    )

    fun observeScans(keyRecordId: String): Flow<List<ProviderScanEntity>>
    suspend fun getScan(scanId: String): ProviderScanEntity?
    suspend fun getLatestScan(keyRecordId: String): ProviderScanEntity?
    suspend fun upsertScan(scan: ProviderScanEntity)

    suspend fun recordObservation(observation: ProviderProbeObservationEntity)
    fun observeObservations(keyRecordId: String): Flow<List<ProviderProbeObservationEntity>>
    suspend fun getObservationsForScan(scanId: String): List<ProviderProbeObservationEntity>

    fun observeQuota(keyRecordId: String): Flow<ProviderKeyQuotaEntity?>
    suspend fun getQuota(keyRecordId: String): ProviderKeyQuotaEntity?
    suspend fun upsertQuota(quota: ProviderKeyQuotaEntity)
    suspend fun clearQuota(keyRecordId: String)
}

class RoomModelCatalogRepository(
    private val db: AppDatabase
) : ModelCatalogRepository {

    private val modelDao = db.providerModelDao()
    private val scanDao = db.providerScanDao()
    private val quotaDao = db.providerQuotaDao()

    override fun observeModels(keyRecordId: String): Flow<List<ProviderModelEntity>> =
        modelDao.observeModelsForKey(keyRecordId)

    override suspend fun getModels(keyRecordId: String): List<ProviderModelEntity> =
        modelDao.getModelsForKeySync(keyRecordId)

    override suspend fun getUsableModels(keyRecordId: String): List<ProviderModelEntity> =
        modelDao.getUsableModelsForKeySync(keyRecordId)

    override suspend fun getModel(keyRecordId: String, modelId: String): ProviderModelEntity? =
        modelDao.getModelSync(keyRecordId, modelId)

    override suspend fun replaceDiscoveredModels(keyRecordId: String, models: List<ProviderModelEntity>) {
        modelDao.replaceModelsForKey(keyRecordId, models)
    }

    override suspend fun upsertModel(model: ProviderModelEntity) {
        modelDao.upsertModel(model)
    }

    override suspend fun updateCooldown(
        keyRecordId: String,
        modelId: String,
        cooldownUntilEpochMs: Long?,
        consecutiveFailures: Int
    ) {
        modelDao.updateCooldown(keyRecordId, modelId, cooldownUntilEpochMs, consecutiveFailures)
    }

    override fun observeScans(keyRecordId: String): Flow<List<ProviderScanEntity>> =
        scanDao.observeScansForKey(keyRecordId)

    override suspend fun getScan(scanId: String): ProviderScanEntity? =
        scanDao.getScanById(scanId)

    override suspend fun getLatestScan(keyRecordId: String): ProviderScanEntity? =
        scanDao.getLatestScanForKeySync(keyRecordId)

    override suspend fun upsertScan(scan: ProviderScanEntity) {
        scanDao.upsertScan(scan)
    }

    override suspend fun recordObservation(observation: ProviderProbeObservationEntity) {
        scanDao.insertObservation(observation)
    }

    override fun observeObservations(keyRecordId: String): Flow<List<ProviderProbeObservationEntity>> =
        scanDao.observeObservationsForKey(keyRecordId)

    override suspend fun getObservationsForScan(scanId: String): List<ProviderProbeObservationEntity> =
        scanDao.getObservationsForScanSync(scanId)

    override fun observeQuota(keyRecordId: String): Flow<ProviderKeyQuotaEntity?> =
        quotaDao.observeQuotaForKey(keyRecordId)

    override suspend fun getQuota(keyRecordId: String): ProviderKeyQuotaEntity? =
        quotaDao.getQuotaForKeySync(keyRecordId)

    override suspend fun upsertQuota(quota: ProviderKeyQuotaEntity) {
        quotaDao.upsertQuota(quota)
    }

    override suspend fun clearQuota(keyRecordId: String) {
        quotaDao.clearQuotaForKey(keyRecordId)
    }
}
