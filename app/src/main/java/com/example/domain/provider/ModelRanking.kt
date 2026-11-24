package com.example.domain.provider

import com.example.data.local.ProviderKeyQuotaEntity
import com.example.data.local.ProviderModelEntity
import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.CapabilitySource
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.ModelLifecycle
import com.example.data.remote.provider.ModelPricing
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.PricingEntry
import com.example.data.remote.provider.ProbeResponse
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.ResetKind
import com.example.data.repository.ModelCatalogRepository
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.round
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class RankedModel(
  val keyRecordId: String,
  val model: DiscoveredModel,
  val pricing: PricingEntry,
  val rank: Int,
  val rankLatencyMs: Long,
  val firstSuccessOrdinal: Int?,
  val cooldownUntilEpochMs: Long?,
)

interface ModelRanking {
  suspend fun recordProbe(
    keyRecordId: String,
    modelId: String,
    result: OperationResult<ProbeResponse>,
    observedAtEpochMs: Long,
    firstSuccessOrdinal: Int? = null,
  )

  suspend fun recordFailure(
    keyRecordId: String,
    modelId: String,
    failure: ProviderFailure,
    observedAtEpochMs: Long,
  )

  suspend fun recordSuccess(
    keyRecordId: String,
    modelId: String,
    latencyMs: Long,
    observedAtEpochMs: Long,
  )

  suspend fun eligible(keyRecordId: String, nowEpochMs: Long): List<RankedModel>
}

class ProviderModelRanking(
  private val catalog: ModelCatalogRepository,
  private val pricing: ModelPricing,
) : ModelRanking {

  private val mutex = Mutex()
  private val firstSuccessOrdinals = ConcurrentHashMap<Pair<String, String>, Int>()
  private val ordinalCounters = ConcurrentHashMap<String, Int>()

  override suspend fun recordProbe(
    keyRecordId: String,
    modelId: String,
    result: OperationResult<ProbeResponse>,
    observedAtEpochMs: Long,
    firstSuccessOrdinal: Int?,
  ) {
    if (result.outcome == OperationOutcome.SUCCESS) {
      val latencyMs =
        result.attempts.lastOrNull { it.outcome == AttemptOutcome.SUCCESS }?.durationMs
          ?: result.attempts.sumOf { it.durationMs }
      mutex.withLock {
        val ordinal =
          firstSuccessOrdinal
            ?: firstSuccessOrdinals[keyRecordId to modelId]
            ?: ((ordinalCounters[keyRecordId] ?: 0) + 1).also { ordinalCounters[keyRecordId] = it }
        firstSuccessOrdinals[keyRecordId to modelId] = ordinal

        val entity = catalog.getModel(keyRecordId, modelId) ?: return
        catalog.upsertModel(
          entity.copy(
            usable = true,
            rankLatencyMs = latencyMs.coerceAtLeast(0L),
            cooldownUntilEpochMs = null,
            consecutiveFailures = 0,
            lastProbedAt = observedAtEpochMs,
          )
        )
        recomputeRanksLocked(keyRecordId)
      }
      return
    }

    if (result.outcome == OperationOutcome.FAILURE) {
      val failure = result.failure ?: ProviderFailure(kind = ErrorKind.UNKNOWN, retryable = false)
      recordFailureInternal(
        keyRecordId = keyRecordId,
        modelId = modelId,
        failure = failure,
        observedAtEpochMs = observedAtEpochMs,
        markProbed = true,
      )
    }
  }

  override suspend fun recordSuccess(
    keyRecordId: String,
    modelId: String,
    latencyMs: Long,
    observedAtEpochMs: Long,
  ) {
    mutex.withLock {
      val entity = catalog.getModel(keyRecordId, modelId) ?: return
      val observed = latencyMs.coerceAtLeast(0L)
      val newRankLatency =
        entity.rankLatencyMs?.let { old -> round(0.7 * old + 0.3 * observed).toLong() } ?: observed
      catalog.upsertModel(
        entity.copy(
          usable = true,
          rankLatencyMs = newRankLatency,
          cooldownUntilEpochMs = null,
          consecutiveFailures = 0,
          lastProbedAt = observedAtEpochMs,
        )
      )
      recomputeRanksLocked(keyRecordId)
    }
  }

  override suspend fun recordFailure(
    keyRecordId: String,
    modelId: String,
    failure: ProviderFailure,
    observedAtEpochMs: Long,
  ) {
    recordFailureInternal(
      keyRecordId = keyRecordId,
      modelId = modelId,
      failure = failure,
      observedAtEpochMs = observedAtEpochMs,
      markProbed = false,
    )
  }

  override suspend fun eligible(keyRecordId: String, nowEpochMs: Long): List<RankedModel> {
    val quota = catalog.getQuota(keyRecordId)
    if (quota != null) {
      val expired = quota.resetAtEpochMs != null && nowEpochMs >= quota.resetAtEpochMs
      if (!expired) {
        return emptyList()
      }
    }

    val usableModels = catalog.getUsableModels(keyRecordId)
    if (usableModels.isEmpty()) return emptyList()

    val candidates =
      usableModels.filter { entity ->
        entity.usable &&
          entity.isTextCandidate &&
          entity.supportsGenerate &&
          (entity.cooldownUntilEpochMs == null || entity.cooldownUntilEpochMs <= nowEpochMs)
      }

    val sorted =
      candidates.sortedWith(
        compareBy<ProviderModelEntity>(
          { it.rankLatencyMs ?: Long.MAX_VALUE },
          { firstSuccessOrdinals[keyRecordId to it.modelId] ?: it.rank ?: Int.MAX_VALUE },
          { it.modelId },
        )
      )

    return sorted.mapIndexed { index, entity ->
      val providerId = ProviderId.fromId(entity.providerId) ?: ProviderId.GEMINI
      val pricingEntry = pricing.classify(providerId, entity.modelId)
      RankedModel(
        keyRecordId = keyRecordId,
        model = entity.toDiscoveredModel(providerId, pricingEntry.pricing),
        pricing = pricingEntry,
        rank = index + 1,
        rankLatencyMs = entity.rankLatencyMs ?: Long.MAX_VALUE,
        firstSuccessOrdinal = firstSuccessOrdinals[keyRecordId to entity.modelId],
        cooldownUntilEpochMs = entity.cooldownUntilEpochMs,
      )
    }
  }

  private suspend fun recordFailureInternal(
    keyRecordId: String,
    modelId: String,
    failure: ProviderFailure,
    observedAtEpochMs: Long,
    markProbed: Boolean,
  ) {
    mutex.withLock {
      val entity = catalog.getModel(keyRecordId, modelId)
      val providerId =
        entity?.providerId
          ?: catalog.getModels(keyRecordId).firstOrNull()?.providerId
          ?: ProviderId.GEMINI.id

      if (failure.kind.blocksKey()) {
        val reset = failure.quota?.reset
        catalog.upsertQuota(
          ProviderKeyQuotaEntity(
            keyRecordId = keyRecordId,
            providerId = providerId,
            scope = (failure.quota?.scope ?: QuotaScope.KEY).name,
            resetKind = (reset?.kind ?: ResetKind.UNKNOWN).name,
            resetAtEpochMs = reset?.resetAtEpochMs,
            retryAfterMs = reset?.retryAfterMs,
            source = reset?.source ?: failure.providerCode ?: failure.kind.name,
            userActionRequired = failure.userActionRequired,
            errorKind = failure.kind.name,
            updatedAt = observedAtEpochMs,
          )
        )
        if (markProbed && entity != null) {
          catalog.upsertModel(entity.copy(lastProbedAt = observedAtEpochMs))
        }
        return
      }

      if (failure.kind == ErrorKind.MODEL_UNAVAILABLE) {
        if (entity != null) {
          catalog.upsertModel(
            entity.copy(
              usable = false,
              exclusionReason = "model_unavailable",
              lastProbedAt = if (markProbed) observedAtEpochMs else entity.lastProbedAt,
            )
          )
        }
        return
      }

      if (failure.kind.isTransientCooldown()) {
        val cooldownUntil = computeCooldownUntil(failure, observedAtEpochMs)
        val nextFailures = (entity?.consecutiveFailures ?: 0) + 1
        if (entity != null) {
          catalog.upsertModel(
            entity.copy(
              cooldownUntilEpochMs = cooldownUntil,
              consecutiveFailures = nextFailures,
              lastProbedAt = if (markProbed) observedAtEpochMs else entity.lastProbedAt,
            )
          )
        }
        return
      }

      if (markProbed && entity != null) {
        catalog.upsertModel(entity.copy(lastProbedAt = observedAtEpochMs))
      }
    }
  }

  private suspend fun recomputeRanksLocked(keyRecordId: String) {
    val allModels = catalog.getModels(keyRecordId)
    val usable =
      allModels
        .filter { it.usable && it.isTextCandidate && it.supportsGenerate }
        .sortedWith(
          compareBy<ProviderModelEntity>(
            { it.rankLatencyMs ?: Long.MAX_VALUE },
            { firstSuccessOrdinals[keyRecordId to it.modelId] ?: it.rank ?: Int.MAX_VALUE },
            { it.modelId },
          )
        )
    usable.forEachIndexed { index, entity ->
      val newRank = index + 1
      if (entity.rank != newRank) {
        catalog.upsertModel(entity.copy(rank = newRank))
      }
    }
  }

  private fun computeCooldownUntil(failure: ProviderFailure, nowEpochMs: Long): Long {
    val reset = failure.quota?.reset
    if (reset?.resetAtEpochMs != null && reset.resetAtEpochMs > nowEpochMs) {
      return reset.resetAtEpochMs
    }
    if (reset?.retryAfterMs != null && reset.retryAfterMs > 0L) {
      return nowEpochMs + reset.retryAfterMs
    }
    return nowEpochMs + DEFAULT_TRANSIENT_COOLDOWN_MS
  }

  private fun ProviderModelEntity.toDiscoveredModel(
    providerId: ProviderId,
    pricingClass: PricingClass,
  ): DiscoveredModel =
    DiscoveredModel(
      providerId = providerId,
      modelId = modelId,
      displayName = displayName,
      pricingClass = pricingClass,
      lifecycle = runCatching { ModelLifecycle.valueOf(lifecycle) }.getOrDefault(ModelLifecycle.UNKNOWN),
      capabilitySource =
        runCatching { CapabilitySource.valueOf(capabilitySource) }
          .getOrDefault(CapabilitySource.PROVIDER),
      supportsGenerate = supportsGenerate,
      inputTokenLimit = inputTokenLimit,
      outputTokenLimit = outputTokenLimit,
    )

  companion object {
    const val DEFAULT_TRANSIENT_COOLDOWN_MS: Long = 60_000L

    fun ErrorKind.blocksKey(): Boolean =
      when (this) {
        ErrorKind.AUTHENTICATION,
        ErrorKind.PERMISSION,
        ErrorKind.KEY_BLOCKED,
        ErrorKind.BILLING,
        ErrorKind.QUOTA_KEY_WIDE,
        ErrorKind.SPEND_LIMIT -> true
        else -> false
      }

    fun ErrorKind.stopsOperation(): Boolean =
      blocksKey() ||
        this == ErrorKind.INVALID_REQUEST ||
        this == ErrorKind.CANCELLED ||
        this == ErrorKind.NO_CREDENTIAL ||
        this == ErrorKind.NO_USABLE_MODEL

    fun ErrorKind.isTransientCooldown(): Boolean =
      this == ErrorKind.RATE_LIMIT || this == ErrorKind.TRANSIENT || this == ErrorKind.NETWORK
  }
}
