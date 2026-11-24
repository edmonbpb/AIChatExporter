package com.example.provider

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.InMemoryKeyStorage
import com.example.data.local.AppDatabase
import com.example.data.remote.gemini.BuiltInGeminiPolicy
import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.AttemptRecord
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.DefaultProviderRegistry
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.JsonModelPricing
import com.example.data.remote.provider.ModelPricing
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PaidProbeAuthorization
import com.example.data.remote.provider.ProbeResponse
import com.example.data.remote.provider.ProviderAdapter
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.ScanEvent
import com.example.data.remote.provider.ScanRequest
import com.example.data.repository.RoomModelCatalogRepository
import com.example.data.repository.RoomProviderKeyRepository
import com.example.data.secure.ProviderKeyStorage
import com.example.domain.provider.ModelScanner
import com.example.domain.provider.ProviderModelRanking
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModelScannerTest {

  private lateinit var db: AppDatabase
  private lateinit var keyRepo: RoomProviderKeyRepository
  private lateinit var catalogRepo: RoomModelCatalogRepository
  private lateinit var pricing: ModelPricing
  private lateinit var ranking: ProviderModelRanking
  private var nowMs =
    LocalDate.of(2026, 11, 25).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
  private var idSeq = 0

  private val fakeClock =
    object : Clock {
      override fun nowEpochMs(): Long = nowMs

      override fun nanoTime(): Long = nowMs * 1_000_000L
    }

  @Before
  fun setUp() {
    val context = ApplicationProvider.getApplicationContext<Application>()
    db =
      Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    keyRepo =
      RoomProviderKeyRepository(
        db = db,
        keyStorage = ProviderKeyStorage(InMemoryKeyStorage()),
        clock = fakeClock,
        uuidGenerator = { "id-${++idSeq}" },
      )
    catalogRepo = RoomModelCatalogRepository(db)
    pricing = JsonModelPricing.fromAssets(context, clock = fakeClock)
    ranking = ProviderModelRanking(catalogRepo, pricing)
  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun createScanner(
    gemini: ProviderAdapter = FakeAdapter(ProviderId.GEMINI),
    openAi: ProviderAdapter = FakeAdapter(ProviderId.OPENAI),
    anthropic: ProviderAdapter = FakeAdapter(ProviderId.ANTHROPIC),
    probeDispatcher: CoroutineDispatcher = Dispatchers.IO,
  ): ModelScanner =
    ModelScanner(
      keyRepository = keyRepo,
      modelCatalog = catalogRepo,
      modelRanking = ranking,
      modelPricing = pricing,
      providerRegistry = DefaultProviderRegistry(listOf(gemini, openAi, anthropic)),
      clock = fakeClock,
      uuidGenerator = { "scan-${++idSeq}" },
      probeDispatcher = probeDispatcher,
    )

  @Test
  fun freeProbesRunWithConcurrency4_firstSuccessDoesNotCancelLosers_andPaidPausesThenResumes() =
    runTest {
      val keyMeta = keyRepo.addKey(ProviderId.GEMINI, "G", "secret-g")
      val probedModels = Collections.synchronizedList(mutableListOf<String>())
      val activeProbes = AtomicInteger(0)
      val maxConcurrent = AtomicInteger(0)

      val models =
        listOf(
          DiscoveredModel(ProviderId.GEMINI, "gemini-2.5-flash"),
          DiscoveredModel(ProviderId.GEMINI, "gemini-2.5-flash-lite"),
          DiscoveredModel(ProviderId.GEMINI, "gemini-3.1-flash-lite"),
          DiscoveredModel(ProviderId.GEMINI, "gemini-3.5-flash-lite"),
          DiscoveredModel(ProviderId.GEMINI, "gemini-3.6-flash"),
          DiscoveredModel(ProviderId.GEMINI, "gemini-2.5-pro"),
          DiscoveredModel(ProviderId.GEMINI, "gemini-3.1-pro-preview"),
          DiscoveredModel(ProviderId.GEMINI, "gemini-embedding-001", supportsGenerate = false),
        )

      val adapter =
        FakeAdapter(
          providerId = ProviderId.GEMINI,
          onList = { OperationResult(OperationOutcome.SUCCESS, models) },
          onProbe = { _, modelId ->
            probedModels.add(modelId)
            val current = activeProbes.incrementAndGet()
            maxConcurrent.updateAndGet { maxOf(it, current) }
            try {
              val latency =
                when (modelId) {
                  "gemini-2.5-flash" -> 20L
                  "gemini-2.5-flash-lite" -> 120L
                  else -> 80L
                }
              delay(latency)
              OperationResult(
                outcome = OperationOutcome.SUCCESS,
                value = ProbeResponse("OK", modelId),
                attempts =
                  listOf(
                    AttemptRecord(
                      OperationKind.PROBE_MODEL,
                      ProviderId.GEMINI,
                      keyMeta.keyRecordId,
                      modelId,
                      AttemptOutcome.SUCCESS,
                      null,
                      nowMs,
                      latency,
                    )
                  ),
              )
            } finally {
              activeProbes.decrementAndGet()
            }
          },
        )

      val scanner = createScanner(gemini = adapter)

      val firstEvents = scanner.scan(ScanRequest(keyMeta.keyRecordId)).toList()

      assertTrue(maxConcurrent.get() in 1..4)
      assertTrue(firstEvents.any { it is ScanEvent.Discovered })
      val firstSuccess = firstEvents.filterIsInstance<ScanEvent.FirstSuccess>()
      assertEquals(1, firstSuccess.size)
      assertEquals("gemini-2.5-flash", firstSuccess.first().modelId)

      val finishedFree = firstEvents.filterIsInstance<ScanEvent.ProbeFinished>()
      assertEquals(5, finishedFree.size)

      val paidAuthRequired = firstEvents.filterIsInstance<ScanEvent.PaidAuthorizationRequired>()
      assertEquals(1, paidAuthRequired.size)
      assertEquals(
        setOf("gemini-2.5-pro", "gemini-3.1-pro-preview"),
        paidAuthRequired.first().candidateModels.map { it.modelId }.toSet(),
      )

      probedModels.clear()
      val resumedEvents =
        scanner
          .scan(
            ScanRequest(
              keyRecordId = keyMeta.keyRecordId,
              paidAuthorization = PaidProbeAuthorization(cap = 1, confirmedAtEpochMs = nowMs),
            )
          )
          .toList()

      assertEquals(listOf("gemini-2.5-pro"), probedModels)
      val completed = resumedEvents.filterIsInstance<ScanEvent.Completed>().single()
      assertTrue(completed.usableModels.any { it.modelId == "gemini-2.5-flash" })
      assertTrue(completed.usableModels.any { it.modelId == "gemini-2.5-pro" })

      val overCapEntity = catalogRepo.getModel(keyMeta.keyRecordId, "gemini-3.1-pro-preview")!!
      assertFalse(overCapEntity.usable)
      assertEquals("تست نشده به دلیل سقف اسکن", overCapEntity.exclusionReason)
    }

  @Test
  fun twoKeysNeverOverlapScans() = runTest {
    val k1 = keyRepo.addKey(ProviderId.OPENAI, "K1", "sk-1")
    val k2 = keyRepo.addKey(ProviderId.OPENAI, "K2", "sk-2")
    val activeScans = AtomicInteger(0)
    val maxOverlap = AtomicInteger(0)

    val adapter =
      FakeAdapter(
        providerId = ProviderId.OPENAI,
        onList = {
          val c = activeScans.incrementAndGet()
          maxOverlap.updateAndGet { maxOf(it, c) }
          delay(50)
          activeScans.decrementAndGet()
          OperationResult(OperationOutcome.SUCCESS, listOf(DiscoveredModel(ProviderId.OPENAI, "gpt-4o-mini")))
        },
        onProbe = { _, modelId ->
          OperationResult(
            OperationOutcome.SUCCESS,
            ProbeResponse("OK", modelId),
            attempts =
              listOf(
                AttemptRecord(
                  OperationKind.PROBE_MODEL,
                  ProviderId.OPENAI,
                  "any",
                  modelId,
                  AttemptOutcome.SUCCESS,
                  null,
                  nowMs,
                  10L,
                )
              ),
          )
        },
      )

    val scanner = createScanner(openAi = adapter)
    val d1 =
      async {
        scanner
          .scan(ScanRequest(k1.keyRecordId, PaidProbeAuthorization(1, nowMs)))
          .toList()
      }
    val d2 =
      async {
        scanner
          .scan(ScanRequest(k2.keyRecordId, PaidProbeAuthorization(1, nowMs)))
          .toList()
      }
    awaitAll(d1, d2)

    assertEquals(1, maxOverlap.get())
  }

  @Test
  fun rateLimitPausesNewDispatch_whileKeyWideQuotaStopsScan() = runTest {
    val testDispatcher = StandardTestDispatcher(testScheduler)
    val keyMeta = keyRepo.addKey(ProviderId.GEMINI, "G", "secret-g")
    val models =
      listOf(
        DiscoveredModel(ProviderId.GEMINI, "gemini-2.5-flash"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-2.5-flash-lite"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-3.1-flash-lite"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-3.5-flash-lite"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-3.6-flash"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-3.8-flash"),
      )

    val rateLimitAdapter =
      FakeAdapter(
        providerId = ProviderId.GEMINI,
        onList = { OperationResult(OperationOutcome.SUCCESS, models) },
        onProbe = { _, modelId ->
          delay(20)
          OperationResult(
            outcome = OperationOutcome.FAILURE,
            failure = ProviderFailure(ErrorKind.RATE_LIMIT, httpStatus = 429, retryable = true),
            attempts =
              listOf(
                AttemptRecord(
                  OperationKind.PROBE_MODEL,
                  ProviderId.GEMINI,
                  keyMeta.keyRecordId,
                  modelId,
                  AttemptOutcome.FAILURE,
                  ProviderFailure(ErrorKind.RATE_LIMIT, 429, retryable = true),
                  nowMs,
                  20L,
                )
              ),
          )
        },
      )

    val pausedEvents =
      createScanner(gemini = rateLimitAdapter, probeDispatcher = testDispatcher)
        .scan(ScanRequest(keyMeta.keyRecordId))
        .toList()
    assertTrue(pausedEvents.any { it is ScanEvent.Paused })

    val keyWideAdapter =
      FakeAdapter(
        providerId = ProviderId.GEMINI,
        onList = { OperationResult(OperationOutcome.SUCCESS, models) },
        onProbe = { _, modelId ->
          OperationResult(
            outcome = OperationOutcome.FAILURE,
            failure =
              ProviderFailure(
                ErrorKind.QUOTA_KEY_WIDE,
                httpStatus = 429,
                retryable = false,
                userActionRequired = true,
              ),
            attempts =
              listOf(
                AttemptRecord(
                  OperationKind.PROBE_MODEL,
                  ProviderId.GEMINI,
                  keyMeta.keyRecordId,
                  modelId,
                  AttemptOutcome.FAILURE,
                  ProviderFailure(ErrorKind.QUOTA_KEY_WIDE, 429, retryable = false, userActionRequired = true),
                  nowMs,
                  10L,
                )
              ),
          )
        },
      )

    val failedEvents =
      createScanner(gemini = keyWideAdapter, probeDispatcher = testDispatcher)
        .scan(ScanRequest(keyMeta.keyRecordId))
        .toList()
    assertTrue(failedEvents.any { it is ScanEvent.Failed })
  }

  @Test
  fun cancellationPreservesPartialObservationsAndStartsNoQueuedWork() = runTest {
    val testDispatcher = StandardTestDispatcher(testScheduler)
    val keyMeta = keyRepo.addKey(ProviderId.GEMINI, "G", "secret-g")
    val models =
      listOf(
        DiscoveredModel(ProviderId.GEMINI, "gemini-2.5-flash"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-2.5-flash-lite"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-3.1-flash-lite"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-3.5-flash-lite"),
        DiscoveredModel(ProviderId.GEMINI, "gemini-3.6-flash"),
      )
    val gate = CompletableDeferred<Unit>()
    val firstFinished = CompletableDeferred<Unit>()

    val adapter =
      FakeAdapter(
        providerId = ProviderId.GEMINI,
        onList = { OperationResult(OperationOutcome.SUCCESS, models) },
        onProbe = { _, modelId ->
          if (modelId == "gemini-2.5-flash") {
            OperationResult(
              OperationOutcome.SUCCESS,
              ProbeResponse("OK", modelId),
              attempts =
                listOf(
                  AttemptRecord(
                    OperationKind.PROBE_MODEL,
                    ProviderId.GEMINI,
                    keyMeta.keyRecordId,
                    modelId,
                    AttemptOutcome.SUCCESS,
                    null,
                    nowMs,
                    15L,
                  )
                ),
            )
          } else {
            gate.await()
            OperationResult(OperationOutcome.SUCCESS, ProbeResponse("OK", modelId))
          }
        },
      )

    val scanner = createScanner(gemini = adapter, probeDispatcher = testDispatcher)
    val job = launch {
      scanner.scan(ScanRequest(keyMeta.keyRecordId)).collect { event ->
        if (event is ScanEvent.FirstSuccess) {
          firstFinished.complete(Unit)
        }
      }
    }
    firstFinished.await()
    job.cancel()
    job.join()

    val usable = catalogRepo.getUsableModels(keyMeta.keyRecordId)
    assertEquals(listOf("gemini-2.5-flash"), usable.map { it.modelId })
    assertEquals("CANCELLED", catalogRepo.getLatestScan(keyMeta.keyRecordId)?.status)
  }

  @Test
  fun builtInGeminiKeyIsNeverScanned() = runTest {
    val events = createScanner().scan(ScanRequest(BuiltInGeminiPolicy.RESERVED_KEY_RECORD_ID)).toList()
    assertEquals(1, events.size)
    assertTrue(events.first() is ScanEvent.Failed)
  }

  private class FakeAdapter(
    override val providerId: ProviderId,
    private val onList: suspend (ProviderKey) -> OperationResult<List<DiscoveredModel>> = {
      OperationResult(OperationOutcome.SUCCESS, emptyList())
    },
    private val onProbe: suspend (ProviderKey, String) -> OperationResult<ProbeResponse> = { _, id ->
      OperationResult(OperationOutcome.SUCCESS, ProbeResponse("OK", id))
    },
  ) : ProviderAdapter {
    override suspend fun listModels(key: ProviderKey) = onList(key)

    override suspend fun probeModel(key: ProviderKey, modelId: String) = onProbe(key, modelId)

    override suspend fun generate(key: ProviderKey, modelId: String, request: GenerationRequest) =
      OperationResult(OperationOutcome.SUCCESS, "ok")
  }
}
