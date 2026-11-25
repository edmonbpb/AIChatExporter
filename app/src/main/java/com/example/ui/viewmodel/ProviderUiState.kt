package com.example.ui.viewmodel

import com.example.data.local.AIDistillationEntity
import com.example.data.local.ProviderKeyQuotaEntity
import com.example.data.local.ProviderModelEntity
import com.example.data.remote.gemini.GeminiClient
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.ModelProvenance
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.QuotaReset
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.ResetKind
import com.example.data.repository.ProviderKeyMetadata
import com.example.domain.provider.QuotaCountdownFormatter

enum class ScanStatus {
    RUNNING,
    AWAITING_PAID_AUTH,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class ScanUiState(
    val keyRecordId: String,
    val providerId: ProviderId,
    val status: ScanStatus,
    val discoveredCount: Int = 0,
    val probedCount: Int = 0,
    val usableCount: Int = 0,
    val firstUsableModelId: String? = null,
    val paidCandidateModels: List<DiscoveredModel> = emptyList(),
    val paidAuthorizationPromptRequired: Boolean = false,
    val failure: ProviderFailure? = null,
    val errorMessage: String? = null
)

data class QuotaUiState(
    val keyRecordId: String,
    val providerId: ProviderId,
    val scope: QuotaScope,
    val resetKind: ResetKind,
    val resetAtEpochMs: Long? = null,
    val retryAfterMs: Long? = null,
    val unknownReset: Boolean,
    val formattedMessage: String,
    val source: String,
    val userActionRequired: Boolean = false,
    val errorKind: ErrorKind
) {
    companion object {
        fun fromEntity(
            entity: ProviderKeyQuotaEntity,
            formatter: QuotaCountdownFormatter
        ): QuotaUiState? {
            val providerId = ProviderId.fromId(entity.providerId) ?: return null
            val scope = runCatching { QuotaScope.valueOf(entity.scope) }.getOrDefault(QuotaScope.KEY)
            val resetKind = runCatching { ResetKind.valueOf(entity.resetKind) }.getOrDefault(ResetKind.UNKNOWN)
            val errorKind = runCatching { ErrorKind.valueOf(entity.errorKind) }.getOrDefault(ErrorKind.QUOTA_KEY_WIDE)
            val reset = QuotaReset(
                kind = resetKind,
                resetAtEpochMs = entity.resetAtEpochMs,
                retryAfterMs = entity.retryAfterMs,
                source = entity.source,
                scope = scope
            )
            val formatted = formatter.format(reset)
            val unknownReset = entity.resetAtEpochMs == null && entity.retryAfterMs == null
            return QuotaUiState(
                keyRecordId = entity.keyRecordId,
                providerId = providerId,
                scope = scope,
                resetKind = resetKind,
                resetAtEpochMs = entity.resetAtEpochMs,
                retryAfterMs = entity.retryAfterMs,
                unknownReset = unknownReset,
                formattedMessage = formatted,
                source = entity.source,
                userActionRequired = entity.userActionRequired,
                errorKind = errorKind
            )
        }
    }
}

data class ProviderUiState(
    val keys: List<ProviderKeyMetadata> = emptyList(),
    val activeProvider: ProviderId? = null,
    val selections: Map<ProviderId, String?> = emptyMap(),
    val activeKey: ProviderKeyMetadata? = null,
    val scan: ScanUiState? = null,
    val quota: QuotaUiState? = null,
    val models: List<ProviderModelEntity> = emptyList()
)

data class DistillationProvenance(
    val providerId: String? = null,
    val keyRecordId: String? = null,
    val requestedModel: String? = null,
    val modelUsed: String? = null,
    val operationId: String? = null,
    val isLocal: Boolean = false,
    val attemptCount: Int? = null
) {
    companion object {
        fun fromModelProvenance(
            provenance: ModelProvenance,
            operationId: String,
            attemptCount: Int? = null
        ): DistillationProvenance = DistillationProvenance(
            providerId = provenance.providerId.id,
            keyRecordId = provenance.keyRecordId,
            requestedModel = provenance.requestedModelId,
            modelUsed = provenance.servedModelId ?: provenance.requestedModelId,
            operationId = operationId,
            isLocal = false,
            attemptCount = attemptCount
        )

        fun local(operationId: String): DistillationProvenance = DistillationProvenance(
            providerId = null,
            keyRecordId = null,
            requestedModel = GeminiClient.OFFLINE_MODEL_LABEL,
            modelUsed = GeminiClient.OFFLINE_MODEL_LABEL,
            operationId = operationId,
            isLocal = true,
            attemptCount = 1
        )

        fun fromEntity(entity: AIDistillationEntity): DistillationProvenance = DistillationProvenance(
            providerId = entity.providerId,
            keyRecordId = entity.keyRecordId,
            requestedModel = entity.requestedModel,
            modelUsed = entity.modelUsed.takeUnless { it.isBlank() || it == "unknown" },
            operationId = entity.operationId,
            isLocal = entity.modelUsed == GeminiClient.OFFLINE_MODEL_LABEL
        )
    }
}
