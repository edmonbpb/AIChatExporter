package com.example.domain.provider

import com.example.data.local.ProviderKeyQuotaEntity
import com.example.data.local.ProviderModelEntity
import com.example.data.local.ProviderProbeObservationEntity
import com.example.data.local.ProviderScanEntity
import com.example.data.remote.gemini.BuiltInGeminiPolicy
import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.AttemptRecord
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.ModelLifecycle
import com.example.data.remote.provider.ModelPricing
import com.example.data.remote.provider.ModelScanService
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.ProviderRegistry
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.ResetKind
import com.example.data.remote.provider.ScanEvent
import com.example.data.remote.provider.ScanRequest
import com.example.data.remote.provider.SystemClock
import com.example.data.repository.ModelCatalogRepository
import com.example.data.repository.ProviderKeyRepository
import com.example.domain.provider.ProviderModelRanking.Companion.blocksKey
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class ModelScanner(
  private val keyRepository: ProviderKeyRepository,
  private val modelCatalog: ModelCatalogRepository,
  private val modelRanking: ModelRanking,
  private val modelPricing: ModelPricing,
  private val providerRegistry: ProviderRegistry,
  private val clock: Clock = SystemClock,
  private val uuidGenerator: () -> String = { UUID.randomUUID().toString() },
  private val probeDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ModelScanService {

  private val scanMutex = Mutex()

  override fun scan(request: ScanRequest): Flow<ScanEvent> = flow {
    scanMutex.withLock {
      if (!BuiltInGeminiPolicy.allowsScanning(request.keyRecordId)) {
        emit(
          ScanEvent.Failed(
            keyRecordId = request.keyRecordId,
            providerId = ProviderId.GEMINI,
            failure =
              ProviderFailure(
                kind = ErrorKind.PERMISSION,
                retryable = false,
                userActionRequired = true,
              ),
            attempts = emptyList(),
          )
        )
        return@withLock
      }

      val key = keyRepository.resolveKey(request.keyRecordId)
      if (key == null) {
        emit(
          ScanEvent.Failed(
            keyRecordId = request.keyRecordId,
            providerId = ProviderId.GEMINI,
            failure =
              ProviderFailure(
                kind = ErrorKind.NO_CREDENTIAL,
                retryable = false,
                userActionRequired = true,
              ),
            attempts = emptyList(),
          )
        )
        return@withLock
      }

      if (!BuiltInGeminiPolicy.allowsScanning(key)) {
        emit(
          ScanEvent.Failed(
            keyRecordId = key.keyRecordId,
            providerId = key.providerId,
            failure =
              ProviderFailure(
                kind = ErrorKind.PERMISSION,
                retryable = false,
                userActionRequired = true,
              ),
            attempts = emptyList(),
          )
        )
        return@withLock
      }

      val scanId = uuidGenerator()
      val startedAt = clock.nowEpochMs()
      val baseScan =
        ProviderScanEntity(
          scanId = scanId,
          keyRecordId = key.keyRecordId,
          providerId = key.providerId.id,
          status = STATUS_RUNNING,
          startedAt = startedAt,
          paidAuthCap = request.paidAuthorization?.cap?.coerceIn(MIN_PAID_CAP, MAX_PAID_CAP),
          paidAuthConfirmedAt = request.paidAuthorization?.confirmedAtEpochMs,
        )
      modelCatalog.upsertScan(baseScan)

      val allAttempts = Collections.synchronizedList(mutableListOf<AttemptRecord>())
      val adapter = providerRegistry.adapterFor(key.providerId)

      try {
        val listResult = adapter.listModels(key)
        allAttempts.addAll(listResult.attempts)

        if (listResult.outcome != OperationOutcome.SUCCESS) {
          val failure =
            listResult.failure ?: ProviderFailure(kind = ErrorKind.UNKNOWN, retryable = false)
          if (failure.kind.blocksKey()) {
            persistKeyQuota(key, failure, clock.nowEpochMs())
          }
          modelCatalog.upsertScan(
            baseScan.copy(
              status = STATUS_FAILED,
              finishedAt = clock.nowEpochMs(),
              errorKind = failure.kind.name,
            )
          )
          emit(
            ScanEvent.Failed(
              keyRecordId = key.keyRecordId,
              providerId = key.providerId,
              failure = failure,
              attempts = allAttempts.toList(),
            )
          )
          return@withLock
        }

        modelCatalog.clearQuota(key.keyRecordId)

        val discoveredRaw = listResult.value.orEmpty()
        val existingByModelId = modelCatalog.getModels(key.keyRecordId).associateBy { it.modelId }
        val isResumingWithAuth = request.paidAuthorization != null

        val enrichedModels = mutableListOf<DiscoveredModel>()
        val modelEntities = mutableListOf<ProviderModelEntity>()
        val nowMs = clock.nowEpochMs()

        for (raw in discoveredRaw) {
          val pricingEntry = modelPricing.classify(key.providerId, raw.modelId)
          val isTextCandidate = raw.supportsGenerate && raw.lifecycle != ModelLifecycle.RETIRED
          val exclusionReason =
            when {
              !raw.supportsGenerate -> "not_text_candidate"
              raw.lifecycle == ModelLifecycle.RETIRED -> "retired"
              else -> null
            }
          val enriched = raw.copy(pricingClass = pricingEntry.pricing)
          enrichedModels.add(enriched)

          val existing = existingByModelId[raw.modelId]
          val preservePriorProbe =
            isResumingWithAuth && existing != null && existing.lastProbedAt != null
          modelEntities.add(
            ProviderModelEntity(
              keyRecordId = key.keyRecordId,
              modelId = raw.modelId,
              providerId = key.providerId.id,
              displayName = raw.displayName,
              lifecycle = raw.lifecycle.name,
              capabilitySource = raw.capabilitySource.name,
              supportsGenerate = raw.supportsGenerate,
              inputTokenLimit = raw.inputTokenLimit,
              outputTokenLimit = raw.outputTokenLimit,
              pricingClass = pricingEntry.pricing.name,
              pricingSource = pricingEntry.source,
              pricingCheckedAt = pricingEntry.checkedAtEpochMs,
              isTextCandidate = isTextCandidate,
              exclusionReason =
                if (preservePriorProbe) existing?.exclusionReason ?: exclusionReason
                else exclusionReason,
              usable = if (preservePriorProbe) existing!!.usable else false,
              rank = if (preservePriorProbe) existing!!.rank else null,
              rankLatencyMs = if (preservePriorProbe) existing!!.rankLatencyMs else null,
              cooldownUntilEpochMs =
                if (preservePriorProbe) existing!!.cooldownUntilEpochMs else null,
              consecutiveFailures =
                if (preservePriorProbe) existing!!.consecutiveFailures else 0,
              discoveredAt = nowMs,
              lastProbedAt = if (preservePriorProbe) existing!!.lastProbedAt else null,
            )
          )
        }

        modelCatalog.replaceDiscoveredModels(key.keyRecordId, modelEntities)
        modelCatalog.upsertScan(baseScan.copy(discoveredCount = enrichedModels.size))
        emit(
          ScanEvent.Discovered(
            keyRecordId = key.keyRecordId,
            providerId = key.providerId,
            models = enrichedModels,
          )
        )

        val textCandidates =
          enrichedModels.filter { it.supportsGenerate && it.lifecycle != ModelLifecycle.RETIRED }

        val freeCandidates =
          textCandidates.filter { candidate ->
            if (candidate.pricingClass != PricingClass.FREE_ELIGIBLE) return@filter false
            if (!isResumingWithAuth) return@filter true
            val existing = existingByModelId[candidate.modelId]
            !(existing != null && existing.usable && existing.lastProbedAt != null)
          }

        val paidOrUnknownCandidates =
          textCandidates.filter {
            it.pricingClass == PricingClass.PAID || it.pricingClass == PricingClass.UNKNOWN
          }

        val firstSuccessModelId = AtomicReference<String?>(null)
        val firstSuccessSeq = AtomicInteger(0)

        if (freeCandidates.isNotEmpty()) {
          val phaseResult =
            probeBatch(
              scanId = scanId,
              key = key,
              candidates = freeCandidates,
              firstSuccessModelId = firstSuccessModelId,
              firstSuccessSeq = firstSuccessSeq,
              allAttempts = allAttempts,
              emitEvent = { emit(it) },
            )
          if (phaseResult.fatalFailure != null) {
            modelCatalog.upsertScan(
              baseScan.copy(
                status = STATUS_FAILED,
                finishedAt = clock.nowEpochMs(),
                discoveredCount = enrichedModels.size,
                usableCount = modelCatalog.getUsableModels(key.keyRecordId).size,
                errorKind = phaseResult.fatalFailure.kind.name,
              )
            )
            emit(
              ScanEvent.Failed(
                keyRecordId = key.keyRecordId,
                providerId = key.providerId,
                failure = phaseResult.fatalFailure,
                attempts = allAttempts.toList(),
              )
            )
            return@withLock
          }
          if (phaseResult.pausedFailure != null) {
            modelCatalog.upsertScan(
              baseScan.copy(
                status = STATUS_PAUSED,
                finishedAt = clock.nowEpochMs(),
                discoveredCount = enrichedModels.size,
                usableCount = modelCatalog.getUsableModels(key.keyRecordId).size,
                errorKind = phaseResult.pausedFailure.kind.name,
              )
            )
            emit(
              ScanEvent.Paused(
                keyRecordId = key.keyRecordId,
                providerId = key.providerId,
                failure = phaseResult.pausedFailure,
              )
            )
            return@withLock
          }
        }

        if (paidOrUnknownCandidates.isNotEmpty()) {
          val auth = request.paidAuthorization
          if (auth == null) {
            modelCatalog.upsertScan(
              baseScan.copy(
                status = STATUS_AWAITING_PAID_AUTH,
                finishedAt = clock.nowEpochMs(),
                discoveredCount = enrichedModels.size,
                usableCount = modelCatalog.getUsableModels(key.keyRecordId).size,
              )
            )
            emit(
              ScanEvent.PaidAuthorizationRequired(
                keyRecordId = key.keyRecordId,
                providerId = key.providerId,
                candidateModels = paidOrUnknownCandidates,
              )
            )
            return@withLock
          }

          val cap = auth.cap.coerceIn(MIN_PAID_CAP, MAX_PAID_CAP)
          val toProbe = paidOrUnknownCandidates.take(cap)
          val overCap = paidOrUnknownCandidates.drop(cap)

          for (skipped in overCap) {
            val entity = modelCatalog.getModel(key.keyRecordId, skipped.modelId)
            if (entity != null) {
              modelCatalog.upsertModel(
                entity.copy(
                  usable = false,
                  exclusionReason = CAP_EXCLUSION_REASON,
                )
              )
            }
          }

          if (toProbe.isNotEmpty()) {
            val phaseResult =
              probeBatch(
                scanId = scanId,
                key = key,
                candidates = toProbe,
                firstSuccessModelId = firstSuccessModelId,
                firstSuccessSeq = firstSuccessSeq,
                allAttempts = allAttempts,
                emitEvent = { emit(it) },
                maxToStart = cap,
              )
            if (phaseResult.fatalFailure != null) {
              modelCatalog.upsertScan(
                baseScan.copy(
                  status = STATUS_FAILED,
                  finishedAt = clock.nowEpochMs(),
                  discoveredCount = enrichedModels.size,
                  usableCount = modelCatalog.getUsableModels(key.keyRecordId).size,
                  errorKind = phaseResult.fatalFailure.kind.name,
                )
              )
              emit(
                ScanEvent.Failed(
                  keyRecordId = key.keyRecordId,
                  providerId = key.providerId,
                  failure = phaseResult.fatalFailure,
                  attempts = allAttempts.toList(),
                )
              )
              return@withLock
            }
            if (phaseResult.pausedFailure != null) {
              modelCatalog.upsertScan(
                baseScan.copy(
                  status = STATUS_PAUSED,
                  finishedAt = clock.nowEpochMs(),
                  discoveredCount = enrichedModels.size,
                  usableCount = modelCatalog.getUsableModels(key.keyRecordId).size,
                  errorKind = phaseResult.pausedFailure.kind.name,
                )
              )
              emit(
                ScanEvent.Paused(
                  keyRecordId = key.keyRecordId,
                  providerId = key.providerId,
                  failure = phaseResult.pausedFailure,
                )
              )
              return@withLock
            }
          }
        }

        val usableEntities = modelCatalog.getUsableModels(key.keyRecordId)
        val usableModels =
          usableEntities.map { entity ->
            DiscoveredModel(
              providerId = key.providerId,
              modelId = entity.modelId,
              displayName = entity.displayName,
              pricingClass =
                runCatching { PricingClass.valueOf(entity.pricingClass) }
                  .getOrDefault(PricingClass.UNKNOWN),
              lifecycle =
                runCatching { ModelLifecycle.valueOf(entity.lifecycle) }
                  .getOrDefault(ModelLifecycle.UNKNOWN),
              supportsGenerate = entity.supportsGenerate,
              inputTokenLimit = entity.inputTokenLimit,
              outputTokenLimit = entity.outputTokenLimit,
            )
          }

        modelCatalog.upsertScan(
          baseScan.copy(
            status = STATUS_COMPLETED,
            finishedAt = clock.nowEpochMs(),
            discoveredCount = enrichedModels.size,
            usableCount = usableModels.size,
          )
        )
        emit(
          ScanEvent.Completed(
            keyRecordId = key.keyRecordId,
            providerId = key.providerId,
            usableModels = usableModels,
            attempts = allAttempts.toList(),
          )
        )
      } catch (ce: CancellationException) {
        withContext(NonCancellable) {
          modelCatalog.upsertScan(
            baseScan.copy(
              status = STATUS_CANCELLED,
              finishedAt = clock.nowEpochMs(),
              usableCount = modelCatalog.getUsableModels(key.keyRecordId).size,
            )
          )
        }
        throw ce
      }
    }
  }

  private data class ProbeBatchOutcome(
    val fatalFailure: ProviderFailure? = null,
    val pausedFailure: ProviderFailure? = null,
  )

  private suspend fun probeBatch(
    scanId: String,
    key: ProviderKey,
    candidates: List<DiscoveredModel>,
    firstSuccessModelId: AtomicReference<String?>,
    firstSuccessSeq: AtomicInteger,
    allAttempts: MutableList<AttemptRecord>,
    emitEvent: suspend (ScanEvent) -> Unit,
    maxToStart: Int = Int.MAX_VALUE,
  ): ProbeBatchOutcome {
    val adapter = providerRegistry.adapterFor(key.providerId)
    val semaphore = Semaphore(PROBE_CONCURRENCY)
    val dispatchPaused = AtomicBoolean(false)
    val pausedFailure = AtomicReference<ProviderFailure?>(null)
    val fatalFailure = AtomicReference<ProviderFailure?>(null)
    val startedCount = AtomicInteger(0)
    val eventChannel = Channel<ScanEvent>(Channel.UNLIMITED)

    coroutineScope {
      val workers = mutableListOf<Job>()
      for (candidate in candidates) {
        val job =
          launch(probeDispatcher) {
            semaphore.withPermit {
              if (dispatchPaused.get() || fatalFailure.get() != null) {
                return@withPermit
              }
              if (startedCount.incrementAndGet() > maxToStart) {
                return@withPermit
              }

              eventChannel.send(
                ScanEvent.ProbeStarted(
                  keyRecordId = key.keyRecordId,
                  providerId = key.providerId,
                  modelId = candidate.modelId,
                )
              )

              val result = adapter.probeModel(key, candidate.modelId)
              allAttempts.addAll(result.attempts)

              val now = clock.nowEpochMs()
              val lastAttempt = result.attempts.lastOrNull()
              val latencyMs = lastAttempt?.durationMs ?: 0L

              withContext(NonCancellable) {
                modelCatalog.recordObservation(
                  ProviderProbeObservationEntity(
                    observationId = uuidGenerator(),
                    scanId = scanId,
                    keyRecordId = key.keyRecordId,
                    providerId = key.providerId.id,
                    modelId = candidate.modelId,
                    operationKind = OperationKind.PROBE_MODEL.name,
                    outcome = result.outcome.name,
                    httpStatus = result.failure?.httpStatus,
                    errorKind = result.failure?.kind?.name,
                    providerCode = result.failure?.providerCode,
                    servedModelId = result.value?.servedModel,
                    latencyMs = latencyMs,
                    observedAt = now,
                  )
                )
              }

              if (result.outcome == OperationOutcome.SUCCESS && result.value != null) {
                val ordinal = firstSuccessSeq.incrementAndGet()
                modelRanking.recordProbe(
                  keyRecordId = key.keyRecordId,
                  modelId = candidate.modelId,
                  result = result,
                  observedAtEpochMs = now,
                  firstSuccessOrdinal = ordinal,
                )
                if (firstSuccessModelId.compareAndSet(null, candidate.modelId)) {
                  eventChannel.send(
                    ScanEvent.FirstSuccess(
                      keyRecordId = key.keyRecordId,
                      providerId = key.providerId,
                      modelId = candidate.modelId,
                      response = result.value,
                    )
                  )
                }
                eventChannel.send(
                  ScanEvent.ProbeFinished(
                    keyRecordId = key.keyRecordId,
                    providerId = key.providerId,
                    modelId = candidate.modelId,
                    outcome = AttemptOutcome.SUCCESS,
                    response = result.value,
                  )
                )
              } else {
                val failure =
                  result.failure ?: ProviderFailure(kind = ErrorKind.UNKNOWN, retryable = false)
                modelRanking.recordProbe(
                  keyRecordId = key.keyRecordId,
                  modelId = candidate.modelId,
                  result = result,
                  observedAtEpochMs = now,
                )
                eventChannel.send(
                  ScanEvent.ProbeFinished(
                    keyRecordId = key.keyRecordId,
                    providerId = key.providerId,
                    modelId = candidate.modelId,
                    outcome = AttemptOutcome.FAILURE,
                    failure = failure,
                  )
                )

                if (failure.kind.blocksKey()) {
                  if (fatalFailure.compareAndSet(null, failure)) {
                    workers.forEach { it.cancel() }
                  }
                } else if (isPauseTrigger(failure)) {
                  dispatchPaused.set(true)
                  pausedFailure.compareAndSet(null, failure)
                }
              }
            }
          }
        workers.add(job)
      }

      launch {
        try {
          workers.forEach { it.join() }
        } finally {
          eventChannel.close()
        }
      }

      for (event in eventChannel) {
        emitEvent(event)
      }
    }

    return ProbeBatchOutcome(
      fatalFailure = fatalFailure.get(),
      pausedFailure = pausedFailure.get(),
    )
  }

  private fun isPauseTrigger(failure: ProviderFailure): Boolean =
    failure.kind == ErrorKind.RATE_LIMIT ||
      (failure.kind == ErrorKind.TRANSIENT && failure.httpStatus == 503) ||
      failure.httpStatus == 429

  private suspend fun persistKeyQuota(
    key: ProviderKey,
    failure: ProviderFailure,
    nowEpochMs: Long,
  ) {
    val reset = failure.quota?.reset
    modelCatalog.upsertQuota(
      ProviderKeyQuotaEntity(
        keyRecordId = key.keyRecordId,
        providerId = key.providerId.id,
        scope = (failure.quota?.scope ?: QuotaScope.KEY).name,
        resetKind = (reset?.kind ?: ResetKind.UNKNOWN).name,
        resetAtEpochMs = reset?.resetAtEpochMs,
        retryAfterMs = reset?.retryAfterMs,
        source = reset?.source ?: failure.providerCode ?: failure.kind.name,
        userActionRequired = failure.userActionRequired,
        errorKind = failure.kind.name,
        updatedAt = nowEpochMs,
      )
    )
  }

  companion object {
    const val PROBE_CONCURRENCY: Int = 4
    const val DEFAULT_PAID_CAP: Int = 5
    const val MIN_PAID_CAP: Int = 1
    const val MAX_PAID_CAP: Int = 20
    const val CAP_EXCLUSION_REASON: String = "تست نشده به دلیل سقف اسکن"

    private const val STATUS_RUNNING = "RUNNING"
    private const val STATUS_PAUSED = "PAUSED"
    private const val STATUS_AWAITING_PAID_AUTH = "AWAITING_PAID_AUTH"
    private const val STATUS_COMPLETED = "COMPLETED"
    private const val STATUS_FAILED = "FAILED"
    private const val STATUS_CANCELLED = "CANCELLED"
  }
}
