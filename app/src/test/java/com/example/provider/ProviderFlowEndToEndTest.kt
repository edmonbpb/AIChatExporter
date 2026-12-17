package com.example.provider

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.FakeAccountService
import com.example.InMemoryKeyStorage
import com.example.data.local.AppDatabase
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.ProviderKeyQuotaEntity
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.DistillationType
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.data.remote.anthropic.AnthropicProviderAdapter
import com.example.data.remote.gemini.GeminiProviderAdapter
import com.example.data.remote.openai.OpenAiProviderAdapter
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.DefaultProviderRegistry
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.InferenceService
import com.example.data.remote.provider.JsonModelPricing
import com.example.data.remote.provider.ModelScanService
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.ResetKind
import com.example.data.remote.provider.ScanEvent
import com.example.data.remote.provider.ScanRequest
import com.example.data.repository.RoomModelCatalogRepository
import com.example.data.repository.RoomProviderKeyRepository
import com.example.data.secure.GEMINI_KEY_NAME
import com.example.data.secure.LegacyGeminiKeyMigrator
import com.example.data.secure.PlainKeyStorage
import com.example.data.secure.ProviderKeyStorage
import com.example.domain.provider.InferenceRouter
import com.example.domain.provider.ModelScanner
import com.example.domain.provider.ProviderModelRanking
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.ProviderDependencies
import com.example.ui.viewmodel.ScanStatus
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProviderFlowEndToEndTest {

    private lateinit var application: Application
    private lateinit var db: AppDatabase
    private val testDispatcher = StandardTestDispatcher()

    private var nowEpochMs = LocalDate.of(2026, 11, 25).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private val nanoCounter = AtomicLong(1_000_000_000L)
    private var idSeq = 0

    private val testClock = object : Clock {
        override fun nowEpochMs(): Long = nowEpochMs
        override fun nanoTime(): Long = System.nanoTime()
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ShadowLog.clear()
        application = ApplicationProvider.getApplicationContext()
        application.getSharedPreferences("aichat_auth_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        application.getSharedPreferences("aichat_secret_keys", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(application, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.awaitCondition(
        timeoutMs: Long = 8_000L,
        predicate: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            testScheduler.advanceUntilIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (!predicate()) Thread.sleep(15)
        }
        testScheduler.advanceUntilIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun completeProviderKeyToInferenceFlow() = runTest(testDispatcher) {
        val legacyGeminiSecret = "AIza-E2E-LEGACY-SECRET-1111"
        val secondGeminiSecret = "AIza-E2E-SECOND-SECRET-2222"
        val openAiSecret = "sk-E2E-OPENAI-SECRET-3333"
        val allTestSecrets = listOf(legacyGeminiSecret, secondGeminiSecret, openAiSecret)

        // 1. Seed a legacy Gemini key and migrate it to opaque storage + Room (LegacyGeminiKeyMigrator).
        val rawSecrets = InMemoryKeyStorage()
        val clearStorage = PlainKeyStorage(application)
        clearStorage.write(GEMINI_KEY_NAME, legacyGeminiSecret)
        rawSecrets.write(GEMINI_KEY_NAME, legacyGeminiSecret)

        val migrator = LegacyGeminiKeyMigrator(
            db = db,
            secrets = rawSecrets,
            clear = clearStorage,
            clock = testClock,
            uuidGenerator = { "migrated-gemini-1" }
        )
        val migratedEntity = migrator.migrateIfNeeded()
        assertNotNull(migratedEntity)
        assertEquals("migrated-gemini-1", migratedEntity!!.keyRecordId)
        assertEquals(CredentialOrigin.LEGACY_GEMINI.name, migratedEntity.origin)

        val providerKeyStorage = ProviderKeyStorage(rawSecrets)
        assertEquals(legacyGeminiSecret, providerKeyStorage.read("migrated-gemini-1"))
        assertEquals("", rawSecrets.read(GEMINI_KEY_NAME))
        assertEquals("", clearStorage.read(GEMINI_KEY_NAME))

        // Scripted HTTP state for Gemini & OpenAI
        val generateCallCount = AtomicInteger(0)
        var failRank1With503 = false
        var rank1ModelIdToFail = ""
        var nextGenerateText = "خلاصه اولیه مکالمه"

        val httpClient = ScriptedProviderHttp.clientWithInterceptor { req, _ ->
            val url = req.url.toString()
            when {
                url.startsWith("https://generativelanguage.googleapis.com/v1beta/models?") -> {
                    val body = """
                        {
                          "models": [
                            {
                              "name": "models/gemini-2.5-flash-lite",
                              "displayName": "Gemini 2.5 Flash-Lite",
                              "inputTokenLimit": 1048576,
                              "outputTokenLimit": 65536,
                              "supportedGenerationMethods": ["generateContent"]
                            },
                            {
                              "name": "models/gemini-2.5-flash",
                              "displayName": "Gemini 2.5 Flash",
                              "inputTokenLimit": 1048576,
                              "outputTokenLimit": 65536,
                              "supportedGenerationMethods": ["generateContent"]
                            },
                            {
                              "name": "models/gemini-2.5-pro",
                              "displayName": "Gemini 2.5 Pro",
                              "inputTokenLimit": 1048576,
                              "outputTokenLimit": 65536,
                              "supportedGenerationMethods": ["generateContent"]
                            },
                            {
                              "name": "models/text-embedding-004",
                              "displayName": "Text Embedding 004",
                              "supportedGenerationMethods": ["embedContent"]
                            }
                          ]
                        }
                    """.trimIndent()
                    ScriptedProviderHttp.response(
                        request = req,
                        code = 200,
                        body = TrackingResponseBody(body.toByteArray(Charsets.UTF_8))
                    )
                }

                url.startsWith("https://api.openai.com/v1/models") -> {
                    val body = """
                        {
                          "object": "list",
                          "data": [
                            {"id": "gpt-4o-mini"},
                            {"id": "gpt-4o"},
                            {"id": "text-embedding-3-small"}
                          ]
                        }
                    """.trimIndent()
                    ScriptedProviderHttp.response(
                        request = req,
                        code = 200,
                        body = TrackingResponseBody(body.toByteArray(Charsets.UTF_8))
                    )
                }

                url.contains("generativelanguage.googleapis.com") && url.endsWith(":generateContent") -> {
                    val bodyStr = okio.Buffer().also { req.body?.writeTo(it) }.readUtf8()
                    val isProbe = bodyStr.contains("Reply with OK.")
                    if (isProbe) {
                        // Make gemini-2.5-flash-lite fastest, gemini-2.5-flash second, gemini-2.5-pro slowest
                        when {
                            url.contains("gemini-2.5-flash:") -> Thread.sleep(35)
                            url.contains("gemini-2.5-pro:") -> Thread.sleep(70)
                        }
                        val okJson = """
                            {
                              "candidates": [
                                {"content": {"parts": [{"text": "OK"}]}}
                              ]
                            }
                        """.trimIndent()
                        ScriptedProviderHttp.response(
                            request = req,
                            code = 200,
                            body = TrackingResponseBody(okJson.toByteArray(Charsets.UTF_8))
                        )
                    } else {
                        generateCallCount.incrementAndGet()
                        if (failRank1With503 && rank1ModelIdToFail.isNotBlank() && url.contains("$rank1ModelIdToFail:")) {
                            val errJson = """{"error": {"code": 503, "message": "Service unavailable", "status": "UNAVAILABLE"}}"""
                            ScriptedProviderHttp.response(
                                request = req,
                                code = 503,
                                body = TrackingResponseBody(errJson.toByteArray(Charsets.UTF_8))
                            )
                        } else {
                            val okJson = """
                                {
                                  "candidates": [
                                    {"content": {"parts": [{"text": "$nextGenerateText"}]}}
                                  ]
                                }
                            """.trimIndent()
                            ScriptedProviderHttp.response(
                                request = req,
                                code = 200,
                                body = TrackingResponseBody(okJson.toByteArray(Charsets.UTF_8))
                            )
                        }
                    }
                }

                url == "https://api.openai.com/v1/chat/completions" -> {
                    val okJson = """
                        {
                          "id": "chatcmpl-e2e",
                          "model": "gpt-4o-mini-2024-07-18",
                          "choices": [
                            {"index": 0, "message": {"role": "assistant", "content": "OK"}}
                          ]
                        }
                    """.trimIndent()
                    ScriptedProviderHttp.response(
                        request = req,
                        code = 200,
                        body = TrackingResponseBody(okJson.toByteArray(Charsets.UTF_8))
                    )
                }

                else -> ScriptedProviderHttp.response(request = req, code = 404)
            }
        }

        val keyRepo = RoomProviderKeyRepository(
            db = db,
            keyStorage = providerKeyStorage,
            clock = testClock,
            uuidGenerator = { "key-${++idSeq}" }
        )
        val catalogRepo = RoomModelCatalogRepository(db)
        val pricing = JsonModelPricing.fromAssets(application, clock = testClock)
        val ranking = ProviderModelRanking(catalogRepo, pricing)
        val registry = DefaultProviderRegistry(
            GeminiProviderAdapter(httpClient = httpClient, clock = testClock),
            OpenAiProviderAdapter(httpClient = httpClient, clock = testClock),
            AnthropicProviderAdapter(httpClient = httpClient, clock = testClock)
        )
        val scanner = ModelScanner(
            keyRepository = keyRepo,
            modelCatalog = catalogRepo,
            modelRanking = ranking,
            modelPricing = pricing,
            providerRegistry = registry,
            clock = testClock,
            uuidGenerator = { "scan-${++idSeq}" }
        )
        val router = InferenceRouter(
            keyRepository = keyRepo,
            modelRanking = ranking,
            modelCatalog = catalogRepo,
            providerRegistry = registry,
            clock = testClock
        )

        val recordedScanEvents = Collections.synchronizedList(mutableListOf<ScanEvent>())
        val recordedInferenceResults = Collections.synchronizedList(mutableListOf<OperationResult<String>>())

        val spyingScanner = object : ModelScanService {
            override fun scan(request: ScanRequest): Flow<ScanEvent> =
                scanner.scan(request).onEach { recordedScanEvents.add(it) }
        }
        val spyingInference = object : InferenceService {
            override suspend fun generate(request: GenerationRequest): OperationResult<String> =
                router.generate(request).also { recordedInferenceResults.add(it) }
        }

        val deps = ProviderDependencies(
            keys = keyRepo,
            catalog = catalogRepo,
            scans = spyingScanner,
            inference = spyingInference,
            clock = testClock,
            db = db
        )

        val vm = MainViewModel(application, FakeAccountService(), rawSecrets, deps)
        awaitCondition { vm.providerState.value.keys.size == 1 }

        // 2. Add a second Gemini key and one OpenAI key.
        vm.addProviderKey(ProviderId.GEMINI, "Gemini Second", secondGeminiSecret)
        awaitCondition { vm.providerState.value.keys.size == 2 && vm.providerState.value.scan?.status == ScanStatus.AWAITING_PAID_AUTH }

        val geminiKey2 = vm.providerState.value.keys.first { it.label == "Gemini Second" }

        // 5. Confirm a paid cap and scan (for geminiKey2).
        assertTrue(vm.providerState.value.scan?.paidAuthorizationPromptRequired == true)
        vm.confirmPaidProbes(cap = 2)
        awaitCondition { vm.providerState.value.scan?.status == ScanStatus.COMPLETED }

        // Add OpenAI key (which also auto-scans and pauses on paid models since gpt-4o/gpt-4o-mini are paid or free)
        vm.addProviderKey(ProviderId.OPENAI, "OpenAI Main", openAiSecret)
        awaitCondition {
            vm.providerState.value.keys.size == 3 &&
                (vm.providerState.value.scan?.status == ScanStatus.COMPLETED ||
                    vm.providerState.value.scan?.status == ScanStatus.AWAITING_PAID_AUTH)
        }
        if (vm.providerState.value.scan?.status == ScanStatus.AWAITING_PAID_AUTH) {
            vm.confirmPaidProbes(cap = 2)
            awaitCondition { vm.providerState.value.scan?.status == ScanStatus.COMPLETED }
        }

        val openAiKey = vm.providerState.value.keys.first { it.providerId == ProviderId.OPENAI }

        // 3. Select one key/provider (Gemini + geminiKey2).
        vm.selectActiveProvider(ProviderId.GEMINI)
        vm.selectProviderKey(ProviderId.GEMINI, geminiKey2.keyRecordId)
        awaitCondition {
            vm.providerState.value.activeProvider == ProviderId.GEMINI &&
                vm.providerState.value.activeKey?.keyRecordId == geminiKey2.keyRecordId
        }

        // 4 & 6. Verify scripted model lists, first success, loser retention, ranking, and per-key isolation.
        val gemini2Models = catalogRepo.getModels(geminiKey2.keyRecordId)
        val openAiModels = catalogRepo.getModels(openAiKey.keyRecordId)
        val gemini1Models = catalogRepo.getModels("migrated-gemini-1")

        assertEquals(4, gemini2Models.size)
        assertEquals(3, openAiModels.size)
        assertTrue("Migrated key was never scanned so its catalog must remain isolated/empty", gemini1Models.isEmpty())

        val firstSuccessEvent = recordedScanEvents
            .filterIsInstance<ScanEvent.FirstSuccess>()
            .firstOrNull { it.keyRecordId == geminiKey2.keyRecordId }
        assertNotNull(firstSuccessEvent)

        // Both free models (winner and slower loser) must be retained as usable with ranks
        val usableGemini2 = gemini2Models.filter { it.usable }.sortedBy { it.rank ?: Int.MAX_VALUE }
        assertTrue(usableGemini2.any { it.modelId == "gemini-2.5-flash-lite" })
        assertTrue(usableGemini2.any { it.modelId == "gemini-2.5-flash" })
        assertTrue(usableGemini2.any { it.modelId == "gemini-2.5-pro" && it.pricingClass == PricingClass.PAID.name })

        val rankedGemini2 = ranking.eligible(geminiKey2.keyRecordId, testClock.nowEpochMs())
        assertEquals(3, rankedGemini2.size)
        assertEquals(listOf(1, 2, 3), rankedGemini2.map { it.rank })
        assertTrue(rankedGemini2[0].rankLatencyMs <= rankedGemini2[1].rankLatencyMs)
        assertTrue(rankedGemini2[1].rankLatencyMs <= rankedGemini2[2].rankLatencyMs)
        val rank1ModelId = rankedGemini2[0].model.modelId
        val rank2ModelId = rankedGemini2[1].model.modelId
        rank1ModelIdToFail = rank1ModelId

        // Seed and load a ChatSession in Room + ViewModel for distillation
        val sessionId = "e2e-session-1"
        val sessionEntity = ChatSessionEntity(
            id = sessionId,
            title = "جلسه تست سرتاسری",
            platformId = PlatformPreset.CHATGPT.name,
            modelName = "gpt-4o",
            createdAt = nowEpochMs,
            updatedAt = nowEpochMs,
            tagsJson = "[]"
        )
        runBlocking {
            db.chatDao().insertSession(sessionEntity)
            db.chatDao().insertMessages(
                listOf(
                    ChatMessageEntity(
                        id = "m-1",
                        sessionId = sessionId,
                        role = MessageRole.USER.name,
                        content = "لطفاً این گفتگو را خلاصه کن.",
                        timestamp = nowEpochMs,
                        modelTag = null,
                        direction = "RTL",
                        reasoning = null,
                        codeSnippetsJson = "[]",
                        orderIndex = 0
                    )
                )
            )
        }
        vm.loadSessionFromDatabase(sessionEntity)
        awaitCondition { vm.activeSession.value != null }

        // 7. Run distillation with the first ranked model returning 503 and the second succeeding.
        failRank1With503 = true
        nextGenerateText = "خلاصه موفق از مدل دوم"
        vm.runDistillation(DistillationType.REPAIR_DEFECTS_ONLY)
        awaitCondition { !vm.distillationState.value.isLoading && vm.distillationState.value.currentResult != null }

        val firstDistillState = vm.distillationState.value
        assertNull(firstDistillState.errorMessage)
        assertTrue(firstDistillState.currentResult!!.contains("خلاصه موفق از مدل دوم"))
        val firstProv = firstDistillState.provenance
        assertNotNull(firstProv)
        assertEquals(ProviderId.GEMINI.id, firstProv!!.providerId)
        assertEquals(geminiKey2.keyRecordId, firstProv.keyRecordId)
        assertEquals(rank2ModelId, firstProv.modelUsed)
        assertEquals(2, firstProv.attemptCount)

        val storedAfterDistill = db.distillationDao().getDistillationsForSessionSync(sessionId)
        assertEquals(1, storedAfterDistill.size)
        assertEquals(firstProv.operationId, storedAfterDistill.single().operationId)

        // 8. Refine and verify updated provenance.
        failRank1With503 = false
        nextGenerateText = "نسخه بازنویسی شده نهایی"
        vm.runRefineChat("متن را خلاصه‌تر کن")
        awaitCondition {
            !vm.distillationState.value.isRefining &&
                vm.distillationState.value.currentResult?.contains("نسخه بازنویسی شده نهایی") == true
        }

        val refinedState = vm.distillationState.value
        val refinedProv = refinedState.provenance
        assertNotNull(refinedProv)
        assertNotEquals(firstProv.operationId, refinedProv!!.operationId)
        assertEquals(ProviderId.GEMINI.id, refinedProv.providerId)
        assertEquals(geminiKey2.keyRecordId, refinedProv.keyRecordId)

        awaitCondition {
            runBlocking { db.distillationDao().getDistillationsForSessionSync(sessionId) }
                .singleOrNull()?.operationId == refinedProv.operationId
        }

        val storedAfterRefine = db.distillationDao().getDistillationsForSessionSync(sessionId)
        assertEquals(1, storedAfterRefine.size)
        assertEquals(refinedProv.operationId, storedAfterRefine.single().operationId)
        assertTrue(storedAfterRefine.single().content.contains("نسخه بازنویسی شده نهایی"))

        // 9. Inject key-wide quota with reset metadata and verify countdown/blocked state.
        val resetAtMs = nowEpochMs + 125_000L
        catalogRepo.upsertQuota(
            ProviderKeyQuotaEntity(
                keyRecordId = geminiKey2.keyRecordId,
                providerId = ProviderId.GEMINI.id,
                scope = QuotaScope.KEY.name,
                resetKind = ResetKind.RETRY_AFTER.name,
                resetAtEpochMs = resetAtMs,
                retryAfterMs = 125_000L,
                source = "Retry-After",
                userActionRequired = true,
                errorKind = ErrorKind.QUOTA_KEY_WIDE.name,
                updatedAt = nowEpochMs
            )
        )
        awaitCondition { vm.providerState.value.quota != null }

        val quotaUi = vm.providerState.value.quota!!
        assertEquals(geminiKey2.keyRecordId, quotaUi.keyRecordId)
        assertEquals(ErrorKind.QUOTA_KEY_WIDE, quotaUi.errorKind)
        assertFalse(quotaUi.unknownReset)
        assertEquals(resetAtMs, quotaUi.resetAtEpochMs)
        assertTrue(quotaUi.formattedMessage.isNotBlank())

        // 10. Verify no silent local fallback on cloud failure.
        val callsBeforeBlocked = generateCallCount.get()
        val resultBeforeBlocked = vm.distillationState.value.currentResult
        vm.runDistillation(DistillationType.REPAIR_DEFECTS_ONLY)
        awaitCondition { !vm.distillationState.value.isLoading && vm.distillationState.value.errorMessage != null }

        assertEquals(callsBeforeBlocked, generateCallCount.get())
        assertNotNull(vm.distillationState.value.errorMessage)
        assertEquals(resultBeforeBlocked, vm.distillationState.value.currentResult)
        assertFalse(vm.distillationState.value.provenance?.isLocal == true)
        assertEquals(OperationOutcome.FAILURE, recordedInferenceResults.last().outcome)
        assertEquals(ErrorKind.QUOTA_KEY_WIDE, recordedInferenceResults.last().failure?.kind)

        // 11. Verify no test secret appears in Room, UI state, logs, or operation results.
        val sqlite = db.openHelper.readableDatabase
        val tables = listOf(
            "provider_keys",
            "provider_preferences",
            "provider_key_selections",
            "provider_models",
            "provider_scans",
            "provider_probe_observations",
            "provider_key_quotas",
            "ai_distillations",
            "chat_sessions",
            "chat_messages"
        )
        for (table in tables) {
            sqlite.query("SELECT * FROM $table").use { cursor ->
                while (cursor.moveToNext()) {
                    for (col in 0 until cursor.columnCount) {
                        val cell = cursor.getString(col).orEmpty()
                        for (secret in allTestSecrets) {
                            assertFalse("Secret leaked into Room table $table", cell.contains(secret))
                        }
                    }
                }
            }
        }

        val uiText = listOf(
            vm.providerState.value.toString(),
            vm.distillationState.value.toString(),
            vm.userMessage.value.orEmpty()
        ).joinToString("\n")
        for (secret in allTestSecrets) {
            assertFalse("Secret leaked into UI state", uiText.contains(secret))
        }

        val logsText = ShadowLog.getLogs().joinToString("\n") { "${it.tag}:${it.msg}:${it.throwable}" }
        for (secret in allTestSecrets) {
            assertFalse("Secret leaked into logs", logsText.contains(secret))
        }

        val resultsText = (recordedInferenceResults.map { it.toString() } + recordedScanEvents.map { it.toString() }).joinToString("\n")
        for (secret in allTestSecrets) {
            assertFalse("Secret leaked into operation results", resultsText.contains(secret))
        }
    }
}
