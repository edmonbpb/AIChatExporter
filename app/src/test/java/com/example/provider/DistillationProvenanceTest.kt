package com.example.provider

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.FakeAccountService
import com.example.InMemoryKeyStorage
import com.example.data.local.AIDistillationEntity
import com.example.data.local.AppDatabase
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.ExportRecordEntity
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.DistillationType
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.data.remote.provider.CapabilitySource
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.InferenceService
import com.example.data.remote.provider.ModelProvenance
import com.example.data.remote.provider.ModelScanService
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ScanEvent
import com.example.data.remote.provider.ScanRequest
import com.example.data.repository.RoomModelCatalogRepository
import com.example.data.repository.RoomProviderKeyRepository
import com.example.data.secure.ProviderKeyStorage
import com.example.domain.backup.BackupPayload
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.ProviderDependencies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DistillationProvenanceTest {

    private lateinit var application: Application
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
        application.getSharedPreferences("aichat_auth_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        application.getSharedPreferences("aichat_secret_keys", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getInstance(application).clearAllTables()
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun distillationAndRefinePersistOperationScopedProvenance() = runTest(testDispatcher) {
        val db = AppDatabase.getInstance(application)
        val secrets = InMemoryKeyStorage()
        val keyRepo = RoomProviderKeyRepository(db, ProviderKeyStorage(secrets))
        val catalogRepo = RoomModelCatalogRepository(db)

        val responses = ArrayDeque(
            listOf(
                OperationResult(
                    outcome = OperationOutcome.SUCCESS,
                    value = "خلاصه اولیه",
                    provenance = ModelProvenance(
                        providerId = ProviderId.OPENAI,
                        keyRecordId = "key-openai-1",
                        requestedModelId = "gpt-4o-mini",
                        servedModelId = "gpt-4o-mini-2024-07-18",
                        pricingClass = PricingClass.FREE_ELIGIBLE,
                        capabilitySource = CapabilitySource.PROVIDER
                    )
                ),
                OperationResult(
                    outcome = OperationOutcome.SUCCESS,
                    value = "نسخه بازنویسی‌شده",
                    provenance = ModelProvenance(
                        providerId = ProviderId.ANTHROPIC,
                        keyRecordId = "key-anthropic-2",
                        requestedModelId = "claude-3-5-haiku",
                        servedModelId = "claude-3-5-haiku-20241022",
                        pricingClass = PricingClass.PAID,
                        capabilitySource = CapabilitySource.POLICY
                    )
                )
            )
        )
        val inference = object : InferenceService {
            override suspend fun generate(request: GenerationRequest): OperationResult<String> =
                responses.removeFirst()
        }
        val deps = ProviderDependencies(
            keys = keyRepo,
            catalog = catalogRepo,
            scans = object : ModelScanService {
                override fun scan(request: ScanRequest): Flow<ScanEvent> = emptyFlow()
            },
            inference = inference
        )

        val sessionId = "session-prov-1"
        val sessionEntity = ChatSessionEntity(
            id = sessionId,
            title = "گفتگوی تست",
            platformId = PlatformPreset.CHATGPT.name,
            modelName = "gpt-4o",
            createdAt = 100L,
            updatedAt = 100L,
            tagsJson = "[]"
        )
        runBlocking {
            db.chatDao().insertSession(sessionEntity)
            db.chatDao().insertMessages(
                listOf(
                    ChatMessageEntity(
                        id = "msg-1",
                        sessionId = sessionId,
                        role = MessageRole.USER.name,
                        content = "سلام",
                        timestamp = 100L,
                        modelTag = null,
                        direction = "RTL",
                        reasoning = null,
                        codeSnippetsJson = "[]",
                        orderIndex = 0
                    )
                )
            )
        }

        val vm = MainViewModel(application, FakeAccountService(), secrets, deps)
        fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!predicate() && System.currentTimeMillis() < deadline) {
                testScheduler.advanceUntilIdle()
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (!predicate()) Thread.sleep(20)
            }
            testScheduler.advanceUntilIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        vm.loadSessionFromDatabase(sessionEntity)
        awaitCondition { vm.activeSession.value != null }

        vm.runDistillation(DistillationType.EXECUTIVE_SUMMARY)
        awaitCondition { !vm.distillationState.value.isLoading && vm.distillationState.value.savedId != null }

        val afterDistill = db.distillationDao().getDistillationsForSessionSync(sessionId).single()
        assertEquals("openai", afterDistill.providerId)
        assertEquals("key-openai-1", afterDistill.keyRecordId)
        assertEquals("gpt-4o-mini", afterDistill.requestedModel)
        assertEquals("gpt-4o-mini-2024-07-18", afterDistill.modelUsed)
        assertNotNull(afterDistill.operationId)
        val firstOpId = afterDistill.operationId

        vm.runRefineChat("کوتاه‌ترش کن")
        awaitCondition { !vm.distillationState.value.isRefining && vm.distillationState.value.currentResult == "نسخه بازنویسی‌شده" }
        awaitCondition {
            runBlocking { db.distillationDao().getDistillationsForSessionSync(sessionId) }
                .firstOrNull()?.providerId == "anthropic"
        }

        val afterRefine = db.distillationDao().getDistillationsForSessionSync(sessionId).single()
        assertEquals("anthropic", afterRefine.providerId)
        assertEquals("key-anthropic-2", afterRefine.keyRecordId)
        assertEquals("claude-3-5-haiku", afterRefine.requestedModel)
        assertEquals("claude-3-5-haiku-20241022", afterRefine.modelUsed)
        assertNotNull(afterRefine.operationId)
        assertNotEquals(firstOpId, afterRefine.operationId)
    }

    @Test
    fun backupPayloadRoundTripsProvenanceAndReadsLegacyV1WithoutSecrets() {
        val distillation = AIDistillationEntity(
            id = "d-1",
            sessionId = "s-1",
            type = DistillationType.EXECUTIVE_SUMMARY.name,
            title = "خلاصه",
            content = "متن",
            modelUsed = "gemini-2.5-flash-001",
            createdAt = 1234L,
            providerId = "gemini",
            keyRecordId = "key-rec-1",
            requestedModel = "gemini-2.5-flash",
            operationId = "op-123"
        )
        val payload = BackupPayload(
            sessions = emptyList(),
            messages = emptyList(),
            distillations = listOf(distillation),
            exportRecords = emptyList<ExportRecordEntity>()
        )

        val json = payload.toJson(999L)
        val root = JSONObject(json)
        assertFalse(root.has("providerKeys"))
        assertFalse(root.has("providerModels"))
        assertFalse(root.has("providerScans"))
        assertFalse(root.has("providerQuotas"))

        val decoded = requireNotNull(BackupPayload.fromJson(json))
        assertEquals(distillation, decoded.distillations.single())

        // Old v1 JSON without provenance columns remains readable.
        val legacyJson = """
            {
              "format": "aichatexporter-backup",
              "version": 1,
              "exportedAt": 100,
              "sessions": [],
              "messages": [],
              "distillations": [
                {
                  "id": "d-old",
                  "sessionId": "s-1",
                  "type": "EXECUTIVE_SUMMARY",
                  "title": "قدیمی",
                  "content": "محتوا",
                  "modelUsed": "gemini-2.5-flash",
                  "createdAt": 500
                }
              ],
              "exportRecords": []
            }
        """.trimIndent()
        val legacyDecoded = requireNotNull(BackupPayload.fromJson(legacyJson))
        val legacyEntity = legacyDecoded.distillations.single()
        assertEquals("d-old", legacyEntity.id)
        assertEquals("gemini-2.5-flash", legacyEntity.modelUsed)
        assertNull(legacyEntity.providerId)
        assertNull(legacyEntity.keyRecordId)
        assertNull(legacyEntity.requestedModel)
        assertNull(legacyEntity.operationId)
    }
}
