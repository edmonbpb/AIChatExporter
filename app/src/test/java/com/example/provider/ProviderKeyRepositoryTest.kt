package com.example.provider

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.InMemoryKeyStorage
import com.example.data.local.AppDatabase
import com.example.data.local.ProviderKeyQuotaEntity
import com.example.data.local.ProviderModelEntity
import com.example.data.local.ProviderProbeObservationEntity
import com.example.data.local.ProviderScanEntity
import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.CapabilitySource
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.ModelLifecycle
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.ResetKind
import com.example.data.repository.RoomModelCatalogRepository
import com.example.data.repository.RoomProviderKeyRepository
import com.example.data.secure.ProviderKeyStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProviderKeyRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var rawStorage: InMemoryKeyStorage
    private lateinit var keyStorage: ProviderKeyStorage
    private lateinit var keyRepo: RoomProviderKeyRepository
    private lateinit var catalogRepo: RoomModelCatalogRepository
    private var nowMs = 1_000_000L
    private var idSeq = 0

    private val fakeClock = object : Clock {
        override fun nowEpochMs(): Long = nowMs
        override fun nanoTime(): Long = nowMs * 1_000_000L
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        rawStorage = InMemoryKeyStorage()
        keyStorage = ProviderKeyStorage(rawStorage)
        keyRepo = RoomProviderKeyRepository(
            db = db,
            keyStorage = keyStorage,
            clock = fakeClock,
            uuidGenerator = { "rec-${++idSeq}" }
        )
        catalogRepo = RoomModelCatalogRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun firstAddedKey_becomesSelectedForProviderAndActiveProvider() = runTest {
        val first = keyRepo.addKey(ProviderId.GEMINI, "Primary Gemini", "secret-1")
        assertEquals(ProviderId.GEMINI, keyRepo.observeActiveProvider().first())
        assertEquals(first.keyRecordId, keyRepo.observeSelection(ProviderId.GEMINI).first())

        val second = keyRepo.addKey(ProviderId.GEMINI, "Backup Gemini", "secret-2")
        assertEquals(first.keyRecordId, keyRepo.observeSelection(ProviderId.GEMINI).first())
        assertEquals(ProviderId.GEMINI, keyRepo.observeActiveProvider().first())

        val openAi = keyRepo.addKey(ProviderId.OPENAI, "OpenAI Main", "sk-openai")
        assertEquals(ProviderId.GEMINI, keyRepo.observeActiveProvider().first())
        assertEquals(openAi.keyRecordId, keyRepo.observeSelection(ProviderId.OPENAI).first())
        assertEquals("secret-1", keyRepo.resolveSelected()?.let { it.keyRecordId }?.let { rawStorage.read("llm_key_$it") })
        assertNotNull(second)
    }

    @Test
    fun setEnabledFalse_blocksResolutionWithoutDeleting() = runTest {
        val meta = keyRepo.addKey(ProviderId.ANTHROPIC, "Claude", "sk-ant-123")
        assertNotNull(keyRepo.resolveKey(meta.keyRecordId))

        keyRepo.setEnabled(meta.keyRecordId, false)
        assertNull(keyRepo.resolveKey(meta.keyRecordId))
        assertNull(keyRepo.resolveSelected(ProviderId.ANTHROPIC))

        keyRepo.setEnabled(meta.keyRecordId, true)
        assertNotNull(keyRepo.resolveSelected(ProviderId.ANTHROPIC))
    }

    @Test
    fun deleteKey_clearsSelectionAndCascadesModelsScansObservationsAndQuota() = runTest {
        val meta = keyRepo.addKey(ProviderId.GEMINI, "To Delete", "AIza-delete-me")
        val recId = meta.keyRecordId

        catalogRepo.replaceDiscoveredModels(
            recId,
            listOf(
                ProviderModelEntity(
                    keyRecordId = recId,
                    modelId = "gemini-3.6-flash",
                    providerId = ProviderId.GEMINI.id,
                    displayName = "Gemini 3.6 Flash",
                    lifecycle = ModelLifecycle.ACTIVE.name,
                    capabilitySource = CapabilitySource.PROVIDER.name,
                    supportsGenerate = true,
                    pricingClass = PricingClass.FREE_ELIGIBLE.name,
                    isTextCandidate = true,
                    usable = true,
                    rank = 1,
                    rankLatencyMs = 120L,
                    discoveredAt = nowMs
                )
            )
        )
        catalogRepo.upsertScan(
            ProviderScanEntity(
                scanId = "scan-1",
                keyRecordId = recId,
                providerId = ProviderId.GEMINI.id,
                status = "COMPLETED",
                startedAt = nowMs,
                finishedAt = nowMs + 500,
                discoveredCount = 1,
                usableCount = 1
            )
        )
        catalogRepo.recordObservation(
            ProviderProbeObservationEntity(
                observationId = "obs-1",
                scanId = "scan-1",
                keyRecordId = recId,
                providerId = ProviderId.GEMINI.id,
                modelId = "gemini-3.6-flash",
                operationKind = OperationKind.PROBE_MODEL.name,
                outcome = AttemptOutcome.SUCCESS.name,
                httpStatus = 200,
                servedModelId = "gemini-3.6-flash",
                latencyMs = 120L,
                observedAt = nowMs
            )
        )
        catalogRepo.upsertQuota(
            ProviderKeyQuotaEntity(
                keyRecordId = recId,
                providerId = ProviderId.GEMINI.id,
                scope = QuotaScope.KEY.name,
                resetKind = ResetKind.RETRY_AFTER.name,
                retryAfterMs = 5000L,
                source = "retry-after",
                userActionRequired = false,
                errorKind = "RATE_LIMIT",
                updatedAt = nowMs
            )
        )

        keyRepo.deleteKey(recId)

        assertNull(keyRepo.observeSelection(ProviderId.GEMINI).first())
        assertNull(keyRepo.resolveKey(recId))
        assertEquals("", rawStorage.read("llm_key_$recId"))
        assertTrue(catalogRepo.getModels(recId).isEmpty())
        assertNull(catalogRepo.getLatestScan(recId))
        assertTrue(catalogRepo.getObservationsForScan("scan-1").isEmpty())
        assertNull(catalogRepo.getQuota(recId))
    }

    @Test
    fun repairPendingDeletes_cleansInterruptedDelete() = runTest {
        val meta = keyRepo.addKey(ProviderId.OPENAI, "Interrupted", "sk-interrupted")
        db.providerKeyDao().setPendingDelete(meta.keyRecordId, true, nowMs + 10)

        keyRepo.repairPendingDeletes()

        assertEquals("", rawStorage.read("llm_key_${meta.keyRecordId}"))
        assertNull(db.providerKeyDao().getKeyById(meta.keyRecordId))
    }
}
