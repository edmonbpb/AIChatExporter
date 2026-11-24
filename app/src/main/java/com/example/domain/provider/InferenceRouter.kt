package com.example.domain.provider

import com.example.data.remote.gemini.BuiltInGeminiPolicy
import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.AttemptRecord
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.InferenceService
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.ProviderRegistry
import com.example.data.remote.provider.QuotaReset
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.QuotaSignal
import com.example.data.remote.provider.ResetKind
import com.example.data.remote.provider.SystemClock
import com.example.data.repository.ModelCatalogRepository
import com.example.data.repository.ProviderKeyRepository
import com.example.domain.provider.ProviderModelRanking.Companion.stopsOperation
import kotlinx.coroutines.flow.first

class InferenceRouter(
  private val keyRepository: ProviderKeyRepository,
  private val modelRanking: ModelRanking,
  private val modelCatalog: ModelCatalogRepository,
  private val providerRegistry: ProviderRegistry,
  private val clock: Clock = SystemClock,
  private val buildTimeGeminiKeyProvider: () -> String? = { null },
) : InferenceService {

  override suspend fun generate(request: GenerationRequest): OperationResult<String> {
    val activeProvider = keyRepository.observeActiveProvider().first()
    val selectedKey = keyRepository.resolveSelected(activeProvider)

    if (selectedKey != null) {
      return generateWithUserKey(selectedKey, request)
    }

    if (activeProvider == null || activeProvider == ProviderId.GEMINI) {
      val hasEnabledUserGeminiKey =
        keyRepository.observeKeys().first().any { it.providerId == ProviderId.GEMINI && it.enabled }
      val buildTimeKey = buildTimeGeminiKeyProvider()
      if (BuiltInGeminiPolicy.shouldUseBuiltInFallback(hasEnabledUserGeminiKey, buildTimeKey)) {
        val builtInKey =
          ProviderKey.create(
            keyRecordId = BuiltInGeminiPolicy.RESERVED_KEY_RECORD_ID,
            providerId = ProviderId.GEMINI,
            origin = CredentialOrigin.BUILD_TIME,
            secretValue = buildTimeKey!!.trim(),
          )
        return generateWithBuiltInGemini(builtInKey, request)
      }
    }

    return OperationResult(
      outcome = OperationOutcome.FAILURE,
      failure =
        ProviderFailure(
          kind = ErrorKind.NO_CREDENTIAL,
          retryable = false,
          userActionRequired = true,
        ),
    )
  }

  private suspend fun generateWithUserKey(
    key: ProviderKey,
    request: GenerationRequest,
  ): OperationResult<String> {
    val now = clock.nowEpochMs()
    val activeQuota = modelCatalog.getQuota(key.keyRecordId)
    if (activeQuota != null && (activeQuota.resetAtEpochMs == null || now < activeQuota.resetAtEpochMs)) {
      val kind = runCatching { ErrorKind.valueOf(activeQuota.errorKind) }.getOrDefault(ErrorKind.QUOTA_KEY_WIDE)
      val scope = runCatching { QuotaScope.valueOf(activeQuota.scope) }.getOrDefault(QuotaScope.KEY)
      val resetKind = runCatching { ResetKind.valueOf(activeQuota.resetKind) }.getOrDefault(ResetKind.UNKNOWN)
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure =
          ProviderFailure(
            kind = kind,
            retryable = false,
            userActionRequired = activeQuota.userActionRequired,
            quota =
              QuotaSignal(
                scope = scope,
                reset =
                  QuotaReset(
                    kind = resetKind,
                    resetAtEpochMs = activeQuota.resetAtEpochMs,
                    retryAfterMs = activeQuota.retryAfterMs,
                    source = activeQuota.source,
                    scope = scope,
                  ),
                userActionRequired = activeQuota.userActionRequired,
              ),
          ),
      )
    }

    val ranked = modelRanking.eligible(key.keyRecordId, now)
    val candidates =
      if (!request.modelId.isNullOrBlank()) {
        ranked.filter { it.model.modelId == request.modelId }
      } else {
        ranked
      }

    if (candidates.isEmpty()) {
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = ProviderFailure(kind = ErrorKind.NO_USABLE_MODEL, retryable = false),
      )
    }

    val adapter = providerRegistry.adapterFor(key.providerId)
    val attempts = mutableListOf<AttemptRecord>()
    var lastFailure: ProviderFailure? = null

    for (candidate in candidates) {
      val result = adapter.generate(key, candidate.model.modelId, request)
      attempts.addAll(result.attempts)

      if (result.outcome == OperationOutcome.SUCCESS) {
        val latencyMs =
          result.attempts.lastOrNull { it.outcome == AttemptOutcome.SUCCESS }?.durationMs
            ?: result.attempts.sumOf { it.durationMs }
        modelRanking.recordSuccess(
          keyRecordId = key.keyRecordId,
          modelId = candidate.model.modelId,
          latencyMs = latencyMs,
          observedAtEpochMs = clock.nowEpochMs(),
        )
        return result.copy(attempts = attempts)
      }

      val failure = result.failure ?: ProviderFailure(kind = ErrorKind.UNKNOWN, retryable = false)
      lastFailure = failure
      modelRanking.recordFailure(
        keyRecordId = key.keyRecordId,
        modelId = candidate.model.modelId,
        failure = failure,
        observedAtEpochMs = clock.nowEpochMs(),
      )

      if (failure.kind.stopsOperation()) {
        return OperationResult(
          outcome = OperationOutcome.FAILURE,
          failure = failure,
          attempts = attempts,
        )
      }
    }

    return OperationResult(
      outcome = OperationOutcome.FAILURE,
      failure = lastFailure ?: ProviderFailure(kind = ErrorKind.NO_USABLE_MODEL, retryable = false),
      attempts = attempts,
    )
  }

  private suspend fun generateWithBuiltInGemini(
    builtInKey: ProviderKey,
    request: GenerationRequest,
  ): OperationResult<String> {
    val models =
      if (!request.modelId.isNullOrBlank()) {
        listOf(request.modelId)
      } else {
        BuiltInGeminiPolicy.candidateModels(hasEnabledUserGeminiKey = false)
      }

    val adapter = providerRegistry.adapterFor(ProviderId.GEMINI)
    val attempts = mutableListOf<AttemptRecord>()
    var lastFailure: ProviderFailure? = null

    for (modelId in models) {
      val result = adapter.generate(builtInKey, modelId, request)
      attempts.addAll(result.attempts)

      if (result.outcome == OperationOutcome.SUCCESS) {
        return result.copy(attempts = attempts)
      }

      val failure = result.failure ?: ProviderFailure(kind = ErrorKind.UNKNOWN, retryable = false)
      lastFailure = failure
      if (failure.kind.stopsOperation()) {
        return OperationResult(
          outcome = OperationOutcome.FAILURE,
          failure = failure,
          attempts = attempts,
        )
      }
    }

    return OperationResult(
      outcome = OperationOutcome.FAILURE,
      failure = lastFailure ?: ProviderFailure(kind = ErrorKind.NO_USABLE_MODEL, retryable = false),
      attempts = attempts,
    )
  }
}
