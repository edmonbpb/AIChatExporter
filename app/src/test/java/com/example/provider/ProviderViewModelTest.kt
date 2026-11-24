package com.example.provider

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.FakeAccountService
import com.example.InMemoryKeyStorage
import com.example.data.local.AppDatabase
import com.example.data.local.ProviderKeyQuotaEntity
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.DistillationType
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.data.remote.gemini.GeminiClient
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.InferenceService
import com.example.data.remote.provider.ModelScanService
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.ResetKind
import com.example.data.remote.provider.ScanEvent
import com.example.data.remote.provider.ScanRequest
import com.example.data.repository.ModelCatalogRepository
import com.example.data.repository.ProviderKeyMetadata
import com.example.data.repository.ProviderKeyRepository
import com.example.data.repository.RoomModelCatalogRepository
import com.example.data.repository.RoomProviderKeyRepository
import com.example.data.secure.GEMINI_KEY_NAME
import com.example.data.secure.ProviderKeyStorage
import com.example.domain.provider.QuotaCountdownFormatter
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.ProviderDependencies
import com.example.ui.viewmodel.ScanStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class ProviderViewModelTest {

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

    private fun sampleSession(): ChatSession = ChatSession(
        id = "session-1",
        title = "تست پالایش",
        platform = PlatformPreset.CHATGPT,
        modelName = "gpt-4o",
        messages = listOf(
            ChatMessage(id = "m1", role = MessageRole.USER, content = "سلام خوبی؟"),
            ChatMessage(id = "m2", role = MessageRole.ASSISTANT, content = "سلام! چطور کمکت کنم؟")
        )
    )

    private fun kotlinx.coroutines.test.TestScope.awaitCondition(
        timeoutMs: Long = 5_000L,
        predicate: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            testScheduler.advanceUntilIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (!predicate()) Thread.sleep(20)
        }
        testScheduler.advanceUntilIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun startupMigratesLegacyGeminiKeyOnceBeforeLoadingKeys() = runTest(testDispatcher) {
        val secrets = InMemoryKeyStorage()
        secrets.write(GEMINI_KEY_NAME, "legacy-gemini-secret")
        val db = AppDatabase.getInstance(application)
        val keyRepo = RoomProviderKeyRepository(db, ProviderKeyStorage(secrets))
        val catalogRepo = RoomModelCatalogRepository(db)
        val deps = ProviderDependencies(
            keys = keyRepo,
            catalog = catalogRepo,
            scans = FakeScanService(),
            inference = FakeInferenceService()
        )

        val vm = MainViewModel(application, FakeAccountService(), secrets, deps)
        awaitCondition { vm.providerState.value.keys.isNotEmpty() }

        val state = vm.providerState.value
        assertEquals(1, state.keys.size)
        assertEquals(ProviderId.GEMINI, state.keys.first().providerId)
        assertEquals(CredentialOrigin.LEGACY_GEMINI, state.keys.first().origin)
        assertEquals(ProviderId.GEMINI, state.activeProvider)
        assertNotNull(state.activeKey)
        assertEquals("", secrets.read(GEMINI_KEY_NAME))
    }

    @Test
    fun addProviderKeyTrimsLabelAndSecretAndStartsAutoScan() = runTest(testDispatcher) {
        val secrets = InMemoryKeyStorage()
        val keyRepo = InMemoryKeyRepository()
        val scanService = FakeScanService()
        val deps = ProviderDependencies(
            keys = keyRepo,
            catalog = FakeCatalogRepository(),
            scans = scanService,
            inference = FakeInferenceService()
        )
        val vm = MainViewModel(application, FakeAccountService(), secrets, deps)
        advanceUntilIdle()

        val longLabel = "   " + "a".repeat(55) + "   "
        vm.addProviderKey(ProviderId.OPENAI, longLabel, "  sk-test-123  ")
        awaitCondition { vm.providerState.value.scan?.status == ScanStatus.COMPLETED && vm.providerState.value.keys.isNotEmpty() }

        val added = vm.providerState.value.keys.single()
        assertEquals("a".repeat(40), added.label)
        assertEquals("sk-test-123", keyRepo.secretsById[added.keyRecordId])
        assertEquals(listOf(added.keyRecordId), scanService.requests.map { it.keyRecordId })
        assertEquals(ScanStatus.COMPLETED, vm.providerState.value.scan?.status)
    }

    @Test
    fun duplicateScanTapsDoNotStartSecondScanWhileRunning() = runTest(testDispatcher) {
        val secrets = InMemoryKeyStorage()
        val gate = CompletableDeferred<Unit>()
        val scanService = FakeScanService(gate = gate)
        val keyRepo = InMemoryKeyRepository()
        val deps = ProviderDependencies(
            keys = keyRepo,
            catalog = FakeCatalogRepository(),
            scans = scanService,
            inference = FakeInferenceService()
        )
        val vm = MainViewModel(application, FakeAccountService(), secrets, deps)
        advanceUntilIdle()

        vm.rescanProviderKey("key-1")
        vm.rescanProviderKey("key-1")
        vm.rescanProviderKey("key-1")
        testScheduler.runCurrent()

        assertEquals(1, scanService.requests.size)
        assertEquals(ScanStatus.RUNNING, vm.providerState.value.scan?.status)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(ScanStatus.COMPLETED, vm.providerState.value.scan?.status)
    }

    @Test
    fun confirmPaidProbesClampsCapToRange1To20() = runTest(testDispatcher) {
        val secrets = InMemoryKeyStorage()
        val scanService = FakeScanService(emitPaidAuthRequired = true)
        val deps = ProviderDependencies(
            keys = InMemoryKeyRepository(),
            catalog = FakeCatalogRepository(),
            scans = scanService,
            inference = FakeInferenceService()
        )
        val vm = MainViewModel(application, FakeAccountService(), secrets, deps)
        advanceUntilIdle()

        vm.rescanProviderKey("key-paid")
        advanceUntilIdle()
        assertEquals(ScanStatus.AWAITING_PAID_AUTH, vm.providerState.value.scan?.status)

        vm.confirmPaidProbes(99)
        advanceUntilIdle()
        assertEquals(20, scanService.requests.last().paidAuthorization?.cap)

        vm.rescanProviderKey("key-paid")
        advanceUntilIdle()
        vm.confirmPaidProbes(0)
        advanceUntilIdle()
        assertEquals(1, scanService.requests.last().paidAuthorization?.cap)
    }

    @Test
    fun cancelProviderScanCancelsActiveScan() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val scanService = FakeScanService(gate = gate)
        val deps = ProviderDependencies(
            keys = InMemoryKeyRepository(),
            catalog = FakeCatalogRepository(),
            scans = scanService,
            inference = FakeInferenceService()
        )
        val vm = MainViewModel(application, FakeAccountService(), InMemoryKeyStorage(), deps)
        advanceUntilIdle()

        vm.rescanProviderKey("key-cancel")
        testScheduler.runCurrent()
        assertEquals(ScanStatus.RUNNING, vm.providerState.value.scan?.status)

        vm.cancelProviderScan()
        advanceUntilIdle()
        assertEquals(ScanStatus.CANCELLED, vm.providerState.value.scan?.status)
    }

    @Test
    fun quotaStateExposesResetAndUnknownResetFlag() = runTest(testDispatcher) {
        val fixedClock = object : Clock {
            override fun nowEpochMs(): Long = 1_000_000L
            override fun nanoTime(): Long = 0L
        }
        val keyRepo = InMemoryKeyRepository()
        val catalogRepo = FakeCatalogRepository()
        val deps = ProviderDependencies(
            keys = keyRepo,
            catalog = catalogRepo,
            scans = FakeScanService(),
            inference = FakeInferenceService(),
            clock = fixedClock
        )
        val vm = MainViewModel(application, FakeAccountService(), InMemoryKeyStorage(), deps)
        advanceUntilIdle()

        vm.addProviderKey(ProviderId.GEMINI, "My Key", "secret-1")
        awaitCondition { vm.providerState.value.activeKey != null }
        val keyId = vm.providerState.value.activeKey!!.keyRecordId

        catalogRepo.upsertQuota(
            ProviderKeyQuotaEntity(
                keyRecordId = keyId,
                providerId = ProviderId.GEMINI.id,
                scope = QuotaScope.KEY.name,
                resetKind = ResetKind.UNKNOWN.name,
                resetAtEpochMs = null,
                retryAfterMs = null,
                source = "header-missing",
                userActionRequired = true,
                errorKind = ErrorKind.QUOTA_KEY_WIDE.name,
                updatedAt = 1_000_000L
            )
        )
        awaitCondition { vm.providerState.value.quota != null }

        val quota = vm.providerState.value.quota
        assertNotNull(quota)
        assertTrue(quota!!.unknownReset)
        assertEquals(QuotaCountdownFormatter.UNKNOWN_RESET_MESSAGE, quota.formattedMessage)
        assertEquals("header-missing", quota.source)
    }

    @Test
    fun cloudDistillationFailureNeverFallsBackToLocalText() = runTest(testDispatcher) {
        val inference = FakeInferenceService(
            nextResult = OperationResult(
                outcome = OperationOutcome.FAILURE,
                failure = ProviderFailure(
                    kind = ErrorKind.RATE_LIMIT,
                    httpStatus = 429,
                    retryable = true
                )
            )
        )
        val deps = ProviderDependencies(
            keys = InMemoryKeyRepository(),
            catalog = FakeCatalogRepository(),
            scans = FakeScanService(),
            inference = inference
        )
        val vm = MainViewModel(application, FakeAccountService(), InMemoryKeyStorage(), deps)
        advanceUntilIdle()

        vm.rawInputText.value = "User: سلام خوبی؟\nAssistant: سلام! چطور کمکت کنم؟"
        vm.parseAndLoadTranscript()
        awaitCondition { vm.activeSession.value != null }
        vm.runDistillation(DistillationType.EXECUTIVE_SUMMARY)
        awaitCondition { !vm.distillationState.value.isLoading && vm.distillationState.value.errorMessage != null }

        val state = vm.distillationState.value
        assertFalse(state.isLoading)
        assertNull(state.currentResult)
        assertNotNull(state.errorMessage)
    }

    @Test
    fun runLocalDistillationProducesExplicitOfflineResult() = runTest(testDispatcher) {
        val deps = ProviderDependencies(
            keys = InMemoryKeyRepository(),
            catalog = FakeCatalogRepository(),
            scans = FakeScanService(),
            inference = FakeInferenceService()
        )
        val vm = MainViewModel(application, FakeAccountService(), InMemoryKeyStorage(), deps)
        advanceUntilIdle()

        vm.rawInputText.value = "User: سلام خوبی؟\nAssistant: سلام! چطور کمکت کنم؟"
        vm.parseAndLoadTranscript()
        awaitCondition { vm.activeSession.value != null }
        vm.runLocalDistillation(DistillationType.EXECUTIVE_SUMMARY)
        awaitCondition { !vm.distillationState.value.isLoading && vm.distillationState.value.currentResult != null }

        val state = vm.distillationState.value
        assertFalse(state.isLoading)
        assertNotNull(state.currentResult)
        assertEquals(GeminiClient.OFFLINE_MODEL_LABEL, state.provenance?.modelUsed)
        assertTrue(state.provenance?.isLocal == true)
    }

    private class FakeScanService(
        private val gate: CompletableDeferred<Unit>? = null,
        private val emitPaidAuthRequired: Boolean = false
    ) : ModelScanService {
        val requests = mutableListOf<ScanRequest>()

        override fun scan(request: ScanRequest): Flow<ScanEvent> = flow {
            requests.add(request)
            gate?.await()
            if (emitPaidAuthRequired && request.paidAuthorization == null) {
                emit(
                    ScanEvent.PaidAuthorizationRequired(
                        keyRecordId = request.keyRecordId,
                        providerId = ProviderId.OPENAI,
                        candidateModels = listOf(
                            DiscoveredModel(
                                providerId = ProviderId.OPENAI,
                                modelId = "gpt-4o",
                                pricingClass = PricingClass.PAID
                            )
                        )
                    )
                )
                return@flow
            }
            emit(
                ScanEvent.Completed(
                    keyRecordId = request.keyRecordId,
                    providerId = ProviderId.OPENAI,
                    usableModels = listOf(
                        DiscoveredModel(
                            providerId = ProviderId.OPENAI,
                            modelId = "gpt-4o-mini",
                            pricingClass = PricingClass.FREE_ELIGIBLE
                        )
                    ),
                    attempts = emptyList()
                )
            )
        }
    }

    private class FakeInferenceService(
        private val nextResult: OperationResult<String> = OperationResult(
            outcome = OperationOutcome.FAILURE,
            failure = ProviderFailure(kind = ErrorKind.NO_CREDENTIAL, retryable = false)
        )
    ) : InferenceService {
        override suspend fun generate(request: GenerationRequest): OperationResult<String> = nextResult
    }

    private class InMemoryKeyRepository : ProviderKeyRepository {
        private val keysFlow = MutableStateFlow<List<ProviderKeyMetadata>>(emptyList())
        private val activeProviderFlow = MutableStateFlow<ProviderId?>(null)
        private val selectionsFlow = MutableStateFlow<Map<ProviderId, String?>>(emptyMap())
        val secretsById = mutableMapOf<String, String>()
        private var counter = 0

        override fun observeKeys(): Flow<List<ProviderKeyMetadata>> = keysFlow
        override fun observeActiveProvider(): Flow<ProviderId?> = activeProviderFlow
        override fun observeSelection(providerId: ProviderId): Flow<String?> =
            selectionsFlow.map { it[providerId] }

        override suspend fun addKey(
            providerId: ProviderId,
            label: String,
            secret: String,
            origin: CredentialOrigin
        ): ProviderKeyMetadata {
            counter++
            val id = "key-$counter"
            secretsById[id] = secret
            val meta = ProviderKeyMetadata(
                keyRecordId = id,
                providerId = providerId,
                label = label,
                origin = origin,
                enabled = true,
                isEncrypted = true,
                createdAt = counter.toLong(),
                updatedAt = counter.toLong()
            )
            keysFlow.value = keysFlow.value + meta
            if (selectionsFlow.value[providerId] == null) {
                selectionsFlow.value = selectionsFlow.value + (providerId to id)
            }
            if (activeProviderFlow.value == null) {
                activeProviderFlow.value = providerId
            }
            return meta
        }

        override suspend fun setEnabled(keyRecordId: String, enabled: Boolean) {
            keysFlow.value = keysFlow.value.map {
                if (it.keyRecordId == keyRecordId) it.copy(enabled = enabled) else it
            }
        }

        override suspend fun selectActiveProvider(providerId: ProviderId?) {
            activeProviderFlow.value = providerId
        }

        override suspend fun selectKey(providerId: ProviderId, keyRecordId: String?) {
            selectionsFlow.value = selectionsFlow.value + (providerId to keyRecordId)
        }

        override suspend fun deleteKey(keyRecordId: String) {
            keysFlow.value = keysFlow.value.filterNot { it.keyRecordId == keyRecordId }
            secretsById.remove(keyRecordId)
        }

        override suspend fun resolveKey(keyRecordId: String): ProviderKey? = null
        override suspend fun resolveSelected(providerId: ProviderId?): ProviderKey? = null
        override suspend fun repairPendingDeletes() {}
    }

    private class FakeCatalogRepository : ModelCatalogRepository {
        private val quotas = MutableStateFlow<Map<String, ProviderKeyQuotaEntity>>(emptyMap())

        override fun observeModels(keyRecordId: String) = MutableStateFlow(emptyList<com.example.data.local.ProviderModelEntity>())
        override suspend fun getModels(keyRecordId: String) = emptyList<com.example.data.local.ProviderModelEntity>()
        override suspend fun getUsableModels(keyRecordId: String) = emptyList<com.example.data.local.ProviderModelEntity>()
        override suspend fun getModel(keyRecordId: String, modelId: String) = null
        override suspend fun replaceDiscoveredModels(keyRecordId: String, models: List<com.example.data.local.ProviderModelEntity>) {}
        override suspend fun upsertModel(model: com.example.data.local.ProviderModelEntity) {}
        override suspend fun updateCooldown(keyRecordId: String, modelId: String, cooldownUntilEpochMs: Long?, consecutiveFailures: Int) {}
        override fun observeScans(keyRecordId: String) = MutableStateFlow(emptyList<com.example.data.local.ProviderScanEntity>())
        override suspend fun getScan(scanId: String) = null
        override suspend fun getLatestScan(keyRecordId: String) = null
        override suspend fun upsertScan(scan: com.example.data.local.ProviderScanEntity) {}
        override suspend fun recordObservation(observation: com.example.data.local.ProviderProbeObservationEntity) {}
        override fun observeObservations(keyRecordId: String) = MutableStateFlow(emptyList<com.example.data.local.ProviderProbeObservationEntity>())
        override suspend fun getObservationsForScan(scanId: String) = emptyList<com.example.data.local.ProviderProbeObservationEntity>()
        override fun observeQuota(keyRecordId: String): Flow<ProviderKeyQuotaEntity?> =
            quotas.map { it[keyRecordId] }
        override suspend fun getQuota(keyRecordId: String): ProviderKeyQuotaEntity? = quotas.value[keyRecordId]
        override suspend fun upsertQuota(quota: ProviderKeyQuotaEntity) {
            quotas.value = quotas.value + (quota.keyRecordId to quota)
        }
        override suspend fun clearQuota(keyRecordId: String) {
            quotas.value = quotas.value - keyRecordId
        }
    }
}
