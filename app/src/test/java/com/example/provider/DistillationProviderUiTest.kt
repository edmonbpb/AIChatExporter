package com.example.provider

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.FakeAccountService
import com.example.InMemoryKeyStorage
import com.example.data.local.AppDatabase
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.data.remote.gemini.GeminiClient
import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.AttemptRecord
import com.example.data.remote.provider.CapabilitySource
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.InferenceService
import com.example.data.remote.provider.ModelProvenance
import com.example.data.remote.provider.ModelScanService
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ScanEvent
import com.example.data.remote.provider.ScanRequest
import com.example.data.repository.RoomModelCatalogRepository
import com.example.data.repository.RoomProviderKeyRepository
import com.example.data.secure.ProviderKeyStorage
import com.example.ui.screens.DistillationScreen
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.ProviderDependencies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class DistillationProviderUiTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var application: Application
    private lateinit var viewModel: MainViewModel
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
        if (::viewModel.isInitialized) {
            compose.runOnIdle { viewModel.viewModelScope.cancel() }
        }
        Dispatchers.resetMain()
    }

    private fun waitUntilCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            if (!predicate()) Thread.sleep(20)
        }
        testDispatcher.scheduler.advanceUntilIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    @Test
    fun cloudProvenanceAndExplicitLocalDistillationAreShownHonestly() {
        val db = AppDatabase.getInstance(application)
        val secrets = InMemoryKeyStorage()
        val keyRepo = RoomProviderKeyRepository(db, ProviderKeyStorage(secrets))
        val catalogRepo = RoomModelCatalogRepository(db)

        val addedKey = runBlocking(Dispatchers.IO) {
            keyRepo.addKey(ProviderId.OPENAI, "کلید کاری", "sk-work-key").also {
                keyRepo.selectActiveProvider(ProviderId.OPENAI)
                keyRepo.selectKey(ProviderId.OPENAI, it.keyRecordId)
            }
        }

        val fakeInference = object : InferenceService {
            override suspend fun generate(request: GenerationRequest): OperationResult<String> {
                return OperationResult(
                    outcome = OperationOutcome.SUCCESS,
                    value = "نتیجه ابری پالایش‌شده",
                    attempts = listOf(
                        AttemptRecord(
                            operationKind = OperationKind.GENERATE,
                            providerId = ProviderId.OPENAI,
                            keyRecordId = addedKey.keyRecordId,
                            modelId = "gpt-4o-mini",
                            outcome = AttemptOutcome.FAILURE,
                            startedAtEpochMs = 100L,
                            durationMs = 50L
                        ),
                        AttemptRecord(
                            operationKind = OperationKind.GENERATE,
                            providerId = ProviderId.OPENAI,
                            keyRecordId = addedKey.keyRecordId,
                            modelId = "gpt-4o-mini",
                            outcome = AttemptOutcome.SUCCESS,
                            startedAtEpochMs = 160L,
                            durationMs = 80L
                        )
                    ),
                    provenance = ModelProvenance(
                        providerId = ProviderId.OPENAI,
                        keyRecordId = addedKey.keyRecordId,
                        requestedModelId = "gpt-4o-mini",
                        servedModelId = "gpt-4o-mini-2024-07-18",
                        pricingClass = PricingClass.FREE_ELIGIBLE,
                        capabilitySource = CapabilitySource.PROVIDER
                    )
                )
            }
        }
        val fakeScans = object : ModelScanService {
            override fun scan(request: ScanRequest): Flow<ScanEvent> = emptyFlow()
        }

        viewModel = MainViewModel(
            application,
            FakeAccountService(),
            secrets,
            ProviderDependencies(keyRepo, catalogRepo, fakeScans, fakeInference)
        )
        viewModel.rawInputText.value = "User: سلام\nAssistant: درود! چطور کمک کنم؟"
        viewModel.parseAndLoadTranscript()
        waitUntilCondition { viewModel.activeSession.value?.messages?.isNotEmpty() == true }

        compose.setContent {
            MaterialTheme {
                DistillationScreen(viewModel)
            }
        }

        waitUntilCondition { viewModel.providerState.value.activeKey != null }

        compose.onNodeWithTag("active_inference_summary").assertIsDisplayed()
        compose.onNodeWithTag("active_inference_summary").assertTextContains("کلید کاری", substring = true)

        // Run cloud distillation
        compose.onNodeWithTag("run_distillation_button").performClick()
        waitUntilCondition { viewModel.distillationState.value.currentResult == "نتیجه ابری پالایش‌شده" }

        compose.onNodeWithTag("active_inference_summary").assertTextContains("ابری", substring = true)
        compose.onNodeWithTag("active_inference_summary").assertTextContains("gpt-4o-mini", substring = true)
        compose.onNodeWithTag("active_inference_summary").assertTextContains("gpt-4o-mini-2024-07-18", substring = true)
        compose.onNodeWithTag("active_inference_summary").assertTextContains("۲", substring = true)
        compose.onNodeWithTag("distillation_provenance").assertTextContains("gpt-4o-mini-2024-07-18", substring = true)

        // Run explicit local distillation — must be labeled local and never as cloud success
        compose.onNodeWithTag("run_local_distillation_button").performClick()
        waitUntilCondition { viewModel.distillationState.value.provenance?.isLocal == true }

        val provenanceState = viewModel.distillationState.value.provenance!!
        assertTrue(provenanceState.isLocal)
        assertFalse(provenanceState.modelUsed != GeminiClient.OFFLINE_MODEL_LABEL)
        compose.onNodeWithTag("active_inference_summary").assertTextContains("محلی", substring = true)
        compose.onNodeWithTag("distillation_provenance").assertTextContains("موتور محلی", substring = true)
    }
}
