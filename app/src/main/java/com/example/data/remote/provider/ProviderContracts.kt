package com.example.data.remote.provider

import kotlinx.coroutines.flow.Flow
import okhttp3.Headers

enum class ProviderId(val id: String) {
  GEMINI("gemini"),
  OPENAI("openai"),
  ANTHROPIC("anthropic");

  companion object {
    fun fromId(id: String): ProviderId? = entries.firstOrNull { it.id == id }
  }
}

enum class CredentialOrigin {
  USER,
  LEGACY_GEMINI,
  BUILD_TIME,
}

enum class OperationKind {
  LIST_MODELS,
  PROBE_MODEL,
  GENERATE,
}

enum class OperationOutcome {
  SUCCESS,
  FAILURE,
  CANCELLED,
}

enum class AttemptOutcome {
  SUCCESS,
  FAILURE,
  CANCELLED,
}

enum class PricingClass {
  FREE_ELIGIBLE,
  PAID,
  UNKNOWN,
}

enum class ModelLifecycle {
  ACTIVE,
  DEPRECATED,
  RETIRED,
  UNKNOWN,
}

enum class CapabilitySource {
  PROVIDER,
  POLICY,
}

enum class QuotaScope {
  KEY,
  PROJECT,
  ORGANIZATION,
  WORKSPACE,
  MODEL_CLASS,
  MODEL,
  UNKNOWN,
}

enum class ResetKind {
  RETRY_AFTER,
  DURATION,
  EPOCH_MILLIS,
  RFC3339,
  PACIFIC_RPD,
  MESSAGE_TIMESTAMP,
  UNKNOWN,
}

enum class ErrorKind {
  NO_CREDENTIAL,
  NO_USABLE_MODEL,
  KEY_BLOCKED,
  AUTHENTICATION,
  PERMISSION,
  MODEL_UNAVAILABLE,
  BILLING,
  QUOTA_KEY_WIDE,
  SPEND_LIMIT,
  RATE_LIMIT,
  TRANSIENT,
  INVALID_REQUEST,
  INVALID_RESPONSE,
  NETWORK,
  CANCELLED,
  UNKNOWN,
}

data class QuotaReset(
  val kind: ResetKind,
  val resetAtEpochMs: Long? = null,
  val retryAfterMs: Long? = null,
  val source: String,
  val scope: QuotaScope = QuotaScope.UNKNOWN,
)

data class QuotaSignal(
  val scope: QuotaScope,
  val reset: QuotaReset,
  val userActionRequired: Boolean,
)

data class ProviderFailure(
  val kind: ErrorKind,
  val httpStatus: Int? = null,
  val providerCode: String? = null,
  val retryable: Boolean,
  val userActionRequired: Boolean = false,
  val quota: QuotaSignal? = null,
)

interface Clock {
  fun nowEpochMs(): Long

  fun nanoTime(): Long
}

object SystemClock : Clock {
  override fun nowEpochMs(): Long = System.currentTimeMillis()

  override fun nanoTime(): Long = System.nanoTime()
}

data class ProviderHttpResponse(
  val code: Int,
  val headers: Headers,
  val body: String,
)

class ProviderKey private constructor(
  val keyRecordId: String,
  val providerId: ProviderId,
  val origin: CredentialOrigin,
  private val secretValue: String,
) {
  internal fun secret(): String = secretValue

  override fun toString(): String =
    "ProviderKey(keyRecordId=$keyRecordId, providerId=$providerId, origin=$origin)"

  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is ProviderKey) return false
    return keyRecordId == other.keyRecordId &&
      providerId == other.providerId &&
      origin == other.origin &&
      secretValue == other.secretValue
  }

  override fun hashCode(): Int {
    var result = keyRecordId.hashCode()
    result = 31 * result + providerId.hashCode()
    result = 31 * result + origin.hashCode()
    result = 31 * result + secretValue.hashCode()
    return result
  }

  companion object {
    internal fun create(
      keyRecordId: String,
      providerId: ProviderId,
      origin: CredentialOrigin,
      secretValue: String,
    ): ProviderKey = ProviderKey(keyRecordId, providerId, origin, secretValue)

    internal fun forTest(
      keyRecordId: String = "test-key-1",
      providerId: ProviderId = ProviderId.GEMINI,
      origin: CredentialOrigin = CredentialOrigin.USER,
      secretValue: String = "test-secret",
    ): ProviderKey = ProviderKey(keyRecordId, providerId, origin, secretValue)
  }
}

data class AttemptRecord(
  val operationKind: OperationKind,
  val providerId: ProviderId,
  val keyRecordId: String,
  val modelId: String? = null,
  val outcome: AttemptOutcome,
  val failure: ProviderFailure? = null,
  val startedAtEpochMs: Long,
  val durationMs: Long,
)

data class ModelProvenance(
  val providerId: ProviderId,
  val keyRecordId: String,
  val requestedModelId: String,
  val servedModelId: String? = null,
  val pricingClass: PricingClass = PricingClass.UNKNOWN,
  val capabilitySource: CapabilitySource = CapabilitySource.PROVIDER,
)

data class OperationResult<T>(
  val outcome: OperationOutcome,
  val value: T? = null,
  val failure: ProviderFailure? = null,
  val attempts: List<AttemptRecord> = emptyList(),
  val provenance: ModelProvenance? = null,
)

data class DiscoveredModel(
  val providerId: ProviderId,
  val modelId: String,
  val displayName: String? = null,
  val pricingClass: PricingClass = PricingClass.UNKNOWN,
  val lifecycle: ModelLifecycle = ModelLifecycle.UNKNOWN,
  val capabilitySource: CapabilitySource = CapabilitySource.PROVIDER,
  val supportsGenerate: Boolean = true,
  val inputTokenLimit: Int? = null,
  val outputTokenLimit: Int? = null,
)

data class GenerationRequest(
  val prompt: String,
  val systemPrompt: String? = null,
  val modelId: String? = null,
  val maxOutputTokens: Int? = null,
  val temperature: Double? = null,
  val operationKind: OperationKind = OperationKind.GENERATE,
)

data class ProbeResponse(
  val text: String,
  val servedModel: String? = null,
)

data class PaidProbeAuthorization(
  val cap: Int,
  val confirmedAtEpochMs: Long,
)

data class ScanRequest(
  val keyRecordId: String,
  val paidAuthorization: PaidProbeAuthorization? = null,
)

sealed interface ScanEvent {
  data class Discovered(
    val keyRecordId: String,
    val providerId: ProviderId,
    val models: List<DiscoveredModel>,
  ) : ScanEvent

  data class ProbeStarted(
    val keyRecordId: String,
    val providerId: ProviderId,
    val modelId: String,
  ) : ScanEvent

  data class ProbeFinished(
    val keyRecordId: String,
    val providerId: ProviderId,
    val modelId: String,
    val outcome: AttemptOutcome,
    val response: ProbeResponse? = null,
    val failure: ProviderFailure? = null,
  ) : ScanEvent

  data class FirstSuccess(
    val keyRecordId: String,
    val providerId: ProviderId,
    val modelId: String,
    val response: ProbeResponse,
  ) : ScanEvent

  data class PaidAuthorizationRequired(
    val keyRecordId: String,
    val providerId: ProviderId,
    val candidateModels: List<DiscoveredModel>,
  ) : ScanEvent

  data class Paused(
    val keyRecordId: String,
    val providerId: ProviderId,
    val failure: ProviderFailure,
  ) : ScanEvent

  data class Completed(
    val keyRecordId: String,
    val providerId: ProviderId,
    val usableModels: List<DiscoveredModel>,
    val attempts: List<AttemptRecord>,
  ) : ScanEvent

  data class Failed(
    val keyRecordId: String,
    val providerId: ProviderId,
    val failure: ProviderFailure,
    val attempts: List<AttemptRecord>,
  ) : ScanEvent

  data class Cancelled(
    val keyRecordId: String,
    val providerId: ProviderId,
    val attempts: List<AttemptRecord>,
  ) : ScanEvent
}

interface ProviderAdapter {
  val providerId: ProviderId

  suspend fun listModels(key: ProviderKey): OperationResult<List<DiscoveredModel>>

  suspend fun probeModel(key: ProviderKey, modelId: String): OperationResult<ProbeResponse>

  suspend fun generate(
    key: ProviderKey,
    modelId: String,
    request: GenerationRequest,
  ): OperationResult<String>
}

interface ModelScanService {
  fun scan(request: ScanRequest): Flow<ScanEvent>
}

interface InferenceService {
  suspend fun generate(request: GenerationRequest): OperationResult<String>
}
