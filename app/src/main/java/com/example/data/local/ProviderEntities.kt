package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "provider_keys",
    indices = [Index(value = ["provider_id"])]
)
data class ProviderKeyEntity(
    @PrimaryKey
    @ColumnInfo(name = "key_record_id")
    val keyRecordId: String,
    @ColumnInfo(name = "provider_id")
    val providerId: String,
    val label: String,
    val origin: String,
    val enabled: Boolean = true,
    @ColumnInfo(name = "is_encrypted")
    val isEncrypted: Boolean,
    @ColumnInfo(name = "pending_delete")
    val pendingDelete: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)

@Entity(tableName = "provider_preferences")
data class ProviderPreferenceEntity(
    @PrimaryKey
    val id: Int = 1,
    @ColumnInfo(name = "active_provider_id")
    val activeProviderId: String? = null,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)

@Entity(
    tableName = "provider_key_selections",
    foreignKeys = [
        ForeignKey(
            entity = ProviderKeyEntity::class,
            parentColumns = ["key_record_id"],
            childColumns = ["key_record_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index(value = ["key_record_id"])]
)
data class ProviderKeySelectionEntity(
    @PrimaryKey
    @ColumnInfo(name = "provider_id")
    val providerId: String,
    @ColumnInfo(name = "key_record_id")
    val keyRecordId: String? = null,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)

@Entity(
    tableName = "provider_models",
    primaryKeys = ["key_record_id", "model_id"],
    foreignKeys = [
        ForeignKey(
            entity = ProviderKeyEntity::class,
            parentColumns = ["key_record_id"],
            childColumns = ["key_record_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["key_record_id"])]
)
data class ProviderModelEntity(
    @ColumnInfo(name = "key_record_id")
    val keyRecordId: String,
    @ColumnInfo(name = "model_id")
    val modelId: String,
    @ColumnInfo(name = "provider_id")
    val providerId: String,
    @ColumnInfo(name = "display_name")
    val displayName: String? = null,
    val lifecycle: String,
    @ColumnInfo(name = "capability_source")
    val capabilitySource: String,
    @ColumnInfo(name = "supports_generate")
    val supportsGenerate: Boolean,
    @ColumnInfo(name = "input_token_limit")
    val inputTokenLimit: Int? = null,
    @ColumnInfo(name = "output_token_limit")
    val outputTokenLimit: Int? = null,
    @ColumnInfo(name = "pricing_class")
    val pricingClass: String,
    @ColumnInfo(name = "pricing_source")
    val pricingSource: String? = null,
    @ColumnInfo(name = "pricing_checked_at")
    val pricingCheckedAt: Long? = null,
    @ColumnInfo(name = "is_text_candidate")
    val isTextCandidate: Boolean,
    @ColumnInfo(name = "exclusion_reason")
    val exclusionReason: String? = null,
    val usable: Boolean = false,
    val rank: Int? = null,
    @ColumnInfo(name = "rank_latency_ms")
    val rankLatencyMs: Long? = null,
    @ColumnInfo(name = "cooldown_until_epoch_ms")
    val cooldownUntilEpochMs: Long? = null,
    @ColumnInfo(name = "consecutive_failures")
    val consecutiveFailures: Int = 0,
    @ColumnInfo(name = "discovered_at")
    val discoveredAt: Long,
    @ColumnInfo(name = "last_probed_at")
    val lastProbedAt: Long? = null
)

@Entity(
    tableName = "provider_scans",
    foreignKeys = [
        ForeignKey(
            entity = ProviderKeyEntity::class,
            parentColumns = ["key_record_id"],
            childColumns = ["key_record_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["key_record_id"])]
)
data class ProviderScanEntity(
    @PrimaryKey
    @ColumnInfo(name = "scan_id")
    val scanId: String,
    @ColumnInfo(name = "key_record_id")
    val keyRecordId: String,
    @ColumnInfo(name = "provider_id")
    val providerId: String,
    val status: String,
    @ColumnInfo(name = "started_at")
    val startedAt: Long,
    @ColumnInfo(name = "finished_at")
    val finishedAt: Long? = null,
    @ColumnInfo(name = "discovered_count")
    val discoveredCount: Int = 0,
    @ColumnInfo(name = "usable_count")
    val usableCount: Int = 0,
    @ColumnInfo(name = "error_kind")
    val errorKind: String? = null,
    @ColumnInfo(name = "paid_auth_cap")
    val paidAuthCap: Int? = null,
    @ColumnInfo(name = "paid_auth_confirmed_at")
    val paidAuthConfirmedAt: Long? = null
)

@Entity(
    tableName = "provider_probe_observations",
    foreignKeys = [
        ForeignKey(
            entity = ProviderScanEntity::class,
            parentColumns = ["scan_id"],
            childColumns = ["scan_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ProviderKeyEntity::class,
            parentColumns = ["key_record_id"],
            childColumns = ["key_record_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["scan_id"]),
        Index(value = ["key_record_id"])
    ]
)
data class ProviderProbeObservationEntity(
    @PrimaryKey
    @ColumnInfo(name = "observation_id")
    val observationId: String,
    @ColumnInfo(name = "scan_id")
    val scanId: String? = null,
    @ColumnInfo(name = "key_record_id")
    val keyRecordId: String,
    @ColumnInfo(name = "provider_id")
    val providerId: String,
    @ColumnInfo(name = "model_id")
    val modelId: String,
    @ColumnInfo(name = "operation_kind")
    val operationKind: String,
    val outcome: String,
    @ColumnInfo(name = "http_status")
    val httpStatus: Int? = null,
    @ColumnInfo(name = "error_kind")
    val errorKind: String? = null,
    @ColumnInfo(name = "provider_code")
    val providerCode: String? = null,
    @ColumnInfo(name = "served_model_id")
    val servedModelId: String? = null,
    @ColumnInfo(name = "latency_ms")
    val latencyMs: Long,
    @ColumnInfo(name = "observed_at")
    val observedAt: Long
)

@Entity(
    tableName = "provider_key_quotas",
    foreignKeys = [
        ForeignKey(
            entity = ProviderKeyEntity::class,
            parentColumns = ["key_record_id"],
            childColumns = ["key_record_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ProviderKeyQuotaEntity(
    @PrimaryKey
    @ColumnInfo(name = "key_record_id")
    val keyRecordId: String,
    @ColumnInfo(name = "provider_id")
    val providerId: String,
    val scope: String,
    @ColumnInfo(name = "reset_kind")
    val resetKind: String,
    @ColumnInfo(name = "reset_at_epoch_ms")
    val resetAtEpochMs: Long? = null,
    @ColumnInfo(name = "retry_after_ms")
    val retryAfterMs: Long? = null,
    val source: String,
    @ColumnInfo(name = "user_action_required")
    val userActionRequired: Boolean,
    @ColumnInfo(name = "error_kind")
    val errorKind: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)
