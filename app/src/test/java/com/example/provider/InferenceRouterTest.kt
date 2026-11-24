package com.example.provider

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.InMemoryKeyStorage
import com.example.data.local.AppDatabase
import com.example.data.local.ProviderModelEntity
import com.example.data.remote.gemini.BuiltInGeminiPolicy
import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.AttemptRecord
import com.example.data.remote.provider.CapabilitySource
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.DefaultProviderRegistry
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.JsonModelPricing
import com.example.data.remote.provider.ModelLifecycle
import com.example.data.remote.provider.ModelPricing
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProbeResponse
import com.example.data.remote.provider.ProviderAdapter
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.QuotaReset
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.QuotaSignal
import com.example.data.remote.provider.ResetKind
import com.example.data.repository.RoomModelCatalogRepository
import com.example.data.repository.RoomProviderKeyRepository
import com.example.data.secure.ProviderKeyStorage
import com.example.domain.provider.InferenceRouter
import com.example.domain.provider.ProviderModelRanking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InferenceRouterTest {

  private lateinit var db: AppDatabase
  private lateinit var keyRepo: RoomProviderKeyRepository
  private lateinit var catalogRepo: RoomModelCatalogRepository
  private lateinit var pricing: ModelPricing
  private lateinit var ranking: ProviderModelRanking
  private var nowMs = 1_795_564_800_000L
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

  private fun seedModel(keyRecordId: String, modelId: String) =
    ProviderModelEntity(
      keyRecordId = keyRecordId,
      modelId = modelId,
      providerId = ProviderId.GEMINI.id,
      displayName = modelId,
      lifecycle = ModelLifecycle.ACTIVE.name,
      capabilitySource = CapabilitySource.PROVIDER.name,
      supportsGenerate = true,
      pricingClass = PricingClass.FREE_ELIGIBLE.name,
      isTextCandidate = true,
      usable = false,
      discoveredAt = nowMs,
    )

  @Test
  fun callsRankedModelsSequentially_updatesEma_andHandlesCooldowns() = runTest {
    val keyMeta = keyRepo.addKey(ProviderId.GEMINI, "G", "secret-g")
    catalogRepo.replaceDiscoveredModels(
      keyMeta.keyRecordId,
      listOf(
        seedModel(keyMeta.keyRecordId, "gemini-2.5-flash"),
        seedModel(keyMeta.keyRecordId, "gemini-2.5-flash-lite"),
      ),
    )

    ranking.recordProbe(
      keyMeta.keyRecordId,
      "gemini-2.5-flash",
      OperationResult(
        OperationOutcome.SUCCESS,
        ProbeResponse("OK"),
        attempts =
          listOf(
            AttemptRecord(
              OperationKind.PROBE_MODEL,
              ProviderId.GEMINI,
              keyMeta.keyRecordId,
              "gemini-2.5-flash",
              AttemptOutcome.SUCCESS,
              null,
              nowMs,
              100L,
            )
          ),
      ),
      nowMs,
      firstSuccessOrdinal = 1,
    )
    ranking.recordProbe(
      keyMeta.keyRecordId,
      "gemini-2.5-flash-lite",
      OperationResult(
        OperationOutcome.SUCCESS,
        ProbeResponse("OK"),
        attempts =
          listOf(
            AttemptRecord(
              OperationKind.PROBE_MODEL,
              ProviderId.GEMINI,
              keyMeta.keyRecordId,
              "gemini-2.5-flash-lite",
              AttemptOutcome.SUCCESS,
              null,
              nowMs,
              200L,
            )
          ),
      ),
      nowMs,
      firstSuccessOrdinal = 2,
    )

    val calledModels = mutableListOf<String>()
    val adapter =
      FakeAdapter(ProviderId.GEMINI) { _, modelId, _ ->
        calledModels.add(modelId)
        if (modelId == "gemini-2.5-flash") {
          val failure =
            ProviderFailure(
              kind = ErrorKind.RATE_LIMIT,
              httpStatus = 429,
              retryable = true,
              quota =
                QuotaSignal(
                  scope = QuotaScope.MODEL,
                  reset = QuotaReset(ResetKind.RETRY_AFTER, retryAfterMs = 15_000L, source = "Retry-After"),
                  userActionRequired = false,
                ),
            )
          OperationResult(
            OperationOutcome.FAILURE,
            failure = failure,
            attempts =
              listOf(
                AttemptRecord(
                  OperationKind.GENERATE,
                  ProviderId.GEMINI,
                  keyMeta.keyRecordId,
                  modelId,
                  AttemptOutcome.FAILURE,
                  failure,
                  nowMs,
                  30L,
                )
              ),
          )
        } else {
          OperationResult(
            OperationOutcome.SUCCESS,
            value = "generated-text",
            attempts =
              listOf(
                AttemptRecord(
                  OperationKind.GENERATE,
                  ProviderId.GEMINI,
                  keyMeta.keyRecordId,
                  modelId,
                  AttemptOutcome.SUCCESS,
                  null,
                  nowMs,
                  50L,
                )
              ),
          )
        }
      }

    val router =
      InferenceRouter(
        keyRepository = keyRepo,
        modelRanking = ranking,
        modelCatalog = catalogRepo,
        providerRegistry =
          DefaultProviderRegistry(
            listOf(adapter, FakeAdapter(ProviderId.OPENAI), FakeAdapter(ProviderId.ANTHROPIC))
          ),
        clock = fakeClock,
      )

    val result = router.generate(GenerationRequest(prompt = "Hello"))
    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals("generated-text", result.value)
    assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-flash-lite"), calledModels)
    assertEquals(2, result.attempts.size)

    // EMA on gemini-2.5-flash-lite: round(0.7 * 200 + 0.3 * 50) = 155
    assertEquals(155L, catalogRepo.getModel(keyMeta.keyRecordId, "gemini-2.5-flash-lite")?.rankLatencyMs)
    // Cooldown on gemini-2.5-flash: nowMs + 15_000L
    assertEquals(nowMs + 15_000L, catalogRepo.getModel(keyMeta.keyRecordId, "gemini-2.5-flash")?.cooldownUntilEpochMs)

    // After cooldown expires, gemini-2.5-flash is eligible again
    nowMs += 15_000L
    val eligibleAfter = ranking.eligible(keyMeta.keyRecordId, nowMs)
    assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-flash-lite"), eligibleAfter.map { it.model.modelId })
  }

  @Test
  fun fatalKeyErrorStopsImmediatelyAndBlocksSubsequentCalls() = runTest {
    val keyMeta = keyRepo.addKey(ProviderId.GEMINI, "G", "secret-g")
    catalogRepo.replaceDiscoveredModels(
      keyMeta.keyRecordId,
      listOf(
        seedModel(keyMeta.keyRecordId, "gemini-2.5-flash"),
        seedModel(keyMeta.keyRecordId, "gemini-2.5-flash-lite"),
      ),
    )
    ranking.recordProbe(
      keyMeta.keyRecordId,
      "gemini-2.5-flash",
      OperationResult(OperationOutcome.SUCCESS, ProbeResponse("OK")),
      nowMs,
    )
    ranking.recordProbe(
      keyMeta.keyRecordId,
      "gemini-2.5-flash-lite",
      OperationResult(OperationOutcome.SUCCESS, ProbeResponse("OK")),
      nowMs,
    )

    var calls = 0
    val adapter =
      FakeAdapter(ProviderId.GEMINI) { _, modelId, _ ->
        calls++
        val failure = ProviderFailure(ErrorKind.AUTHENTICATION, 401, retryable = false, userActionRequired = true)
        OperationResult(
          OperationOutcome.FAILURE,
          failure = failure,
          attempts =
            listOf(
              AttemptRecord(
                OperationKind.GENERATE,
                ProviderId.GEMINI,
                keyMeta.keyRecordId,
                modelId,
                AttemptOutcome.FAILURE,
                failure,
                nowMs,
                10L,
              )
            ),
        )
      }

    val router =
      InferenceRouter(
        keyRepository = keyRepo,
        modelRanking = ranking,
        modelCatalog = catalogRepo,
        providerRegistry =
          DefaultProviderRegistry(
            listOf(adapter, FakeAdapter(ProviderId.OPENAI), FakeAdapter(ProviderId.ANTHROPIC))
          ),
        clock = fakeClock,
      )

    val first = router.generate(GenerationRequest("hi"))
    assertEquals(OperationOutcome.FAILURE, first.outcome)
    assertEquals(ErrorKind.AUTHENTICATION, first.failure?.kind)
    assertEquals(1, calls)

    // Subsequent call short-circuits without hitting adapter
    val second = router.generate(GenerationRequest("hi again"))
    assertEquals(OperationOutcome.FAILURE, second.outcome)
    assertEquals(ErrorKind.AUTHENTICATION, second.failure?.kind)
    assertEquals(1, calls)
    assertNull(second.value)
  }

  @Test
  fun usesBuiltInGeminiPolicyWhenNoUserKeySelected() = runTest {
    val calledModels = mutableListOf<String>()
    val adapter =
      FakeAdapter(ProviderId.GEMINI) { key, modelId, _ ->
        assertEquals(BuiltInGeminiPolicy.RESERVED_KEY_RECORD_ID, key.keyRecordId)
        calledModels.add(modelId)
        if (modelId == BuiltInGeminiPolicy.COMPATIBILITY_MODEL_ORDER.first()) {
          OperationResult(
            OperationOutcome.FAILURE,
            failure = ProviderFailure(ErrorKind.TRANSIENT, 503, retryable = true),
            attempts =
              listOf(
                AttemptRecord(
                  OperationKind.GENERATE,
                  ProviderId.GEMINI,
                  key.keyRecordId,
                  modelId,
                  AttemptOutcome.FAILURE,
                  ProviderFailure(ErrorKind.TRANSIENT, 503, retryable = true),
                  nowMs,
                  10L,
                )
              ),
          )
        } else {
          OperationResult(
            OperationOutcome.SUCCESS,
            value = "built-in-ok",
            attempts =
              listOf(
                AttemptRecord(
                  OperationKind.GENERATE,
                  ProviderId.GEMINI,
                  key.keyRecordId,
                  modelId,
                  AttemptOutcome.SUCCESS,
                  null,
                  nowMs,
                  20L,
                )
              ),
          )
        }
      }

    val router =
      InferenceRouter(
        keyRepository = keyRepo,
        modelRanking = ranking,
        modelCatalog = catalogRepo,
        providerRegistry =
          DefaultProviderRegistry(
            listOf(adapter, FakeAdapter(ProviderId.OPENAI), FakeAdapter(ProviderId.ANTHROPIC))
          ),
        clock = fakeClock,
        buildTimeGeminiKeyProvider = { "AIza-real-build-key" },
      )

    val result = router.generate(GenerationRequest("hello"))
    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals("built-in-ok", result.value)
    assertEquals(
      BuiltInGeminiPolicy.COMPATIBILITY_MODEL_ORDER.take(2),
      calledModels,
    )
    assertEquals(2, result.attempts.size)
  }

  private class FakeAdapter(
    override val providerId: ProviderId,
    private val onGenerate: suspend (ProviderKey, String, GenerationRequest) -> OperationResult<String> =
      { _, _, _ ->
        OperationResult(OperationOutcome.SUCCESS, "ok")
      },
  ) : ProviderAdapter {
    override suspend fun listModels(key: ProviderKey) =
      OperationResult<List<DiscoveredModel>>(OperationOutcome.SUCCESS, emptyList())

    override suspend fun probeModel(key: ProviderKey, modelId: String) =
      OperationResult(OperationOutcome.SUCCESS, ProbeResponse("OK", modelId))

    override suspend fun generate(key: ProviderKey, modelId: String, request: GenerationRequest) =
      onGenerate(key, modelId, request)
  }
}
