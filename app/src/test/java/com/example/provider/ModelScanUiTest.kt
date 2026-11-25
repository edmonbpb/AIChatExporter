package com.example.provider

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.example.data.local.ProviderModelEntity
import com.example.data.remote.provider.CapabilitySource
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.ModelLifecycle
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.ResetKind
import com.example.domain.provider.ModelScanner
import com.example.domain.provider.QuotaCountdownFormatter
import com.example.ui.screens.settings.ModelScanSection
import com.example.ui.screens.settings.QuotaCountdown
import com.example.ui.viewmodel.QuotaUiState
import com.example.ui.viewmodel.ScanStatus
import com.example.ui.viewmodel.ScanUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class ModelScanUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun paidConfirmationShowsCountDefaultCap5AndConfirmsCustomCap() {
        val paidCandidates = listOf(
            DiscoveredModel(ProviderId.OPENAI, "gpt-4o", pricingClass = PricingClass.PAID),
            DiscoveredModel(ProviderId.OPENAI, "gpt-4.1", pricingClass = PricingClass.UNKNOWN)
        )
        val scan = ScanUiState(
            keyRecordId = "k1",
            providerId = ProviderId.OPENAI,
            status = ScanStatus.AWAITING_PAID_AUTH,
            paidCandidateModels = paidCandidates,
            paidAuthorizationPromptRequired = true
        )
        var confirmedCap: Int? = null

        compose.setContent {
            MaterialTheme {
                ModelScanSection(
                    scan = scan,
                    models = emptyList(),
                    usePersianDigits = true,
                    onConfirmPaidProbes = { confirmedCap = it },
                    onCancelScan = {}
                )
            }
        }

        compose.onNodeWithTag("paid_probe_cap").assertIsDisplayed()
        compose.onNodeWithTag("paid_probe_cap").assertTextContains("5")
        compose.onNodeWithTag("paid_probe_confirm").assertIsDisplayed()

        compose.onNodeWithTag("paid_probe_cap").performTextReplacement("12")
        compose.onNodeWithTag("paid_probe_confirm").performClick()
        compose.waitForIdle()

        assertEquals(12, confirmedCap)
    }

    @Test
    fun scanProgressCancelFirstSuccessAndRankedResultsWithExclusionReason() {
        var scan by mutableStateOf(
            ScanUiState(
                keyRecordId = "k1",
                providerId = ProviderId.GEMINI,
                status = ScanStatus.RUNNING,
                discoveredCount = 3,
                probedCount = 1,
                usableCount = 1,
                firstUsableModelId = "gemini-2.5-flash"
            )
        )
        var cancelled = false
        val models = listOf(
            ProviderModelEntity(
                keyRecordId = "k1",
                modelId = "gemini-2.5-flash",
                providerId = ProviderId.GEMINI.id,
                displayName = "Gemini 2.5 Flash",
                lifecycle = ModelLifecycle.ACTIVE.name,
                capabilitySource = CapabilitySource.PROVIDER.name,
                supportsGenerate = true,
                pricingClass = PricingClass.FREE_ELIGIBLE.name,
                pricingSource = "asset:provider_pricing.json#gemini.freeEligible",
                pricingCheckedAt = 1_700_000_000_000L,
                isTextCandidate = true,
                usable = true,
                rank = 1,
                rankLatencyMs = 210L,
                discoveredAt = 1_700_000_000_000L
            ),
            ProviderModelEntity(
                keyRecordId = "k1",
                modelId = "gemini-2.5-pro",
                providerId = ProviderId.GEMINI.id,
                displayName = "Gemini 2.5 Pro",
                lifecycle = ModelLifecycle.ACTIVE.name,
                capabilitySource = CapabilitySource.PROVIDER.name,
                supportsGenerate = true,
                pricingClass = PricingClass.PAID.name,
                pricingSource = "asset:provider_pricing.json#gemini.paidOnly",
                pricingCheckedAt = 1_700_000_000_000L,
                isTextCandidate = true,
                exclusionReason = ModelScanner.CAP_EXCLUSION_REASON,
                usable = false,
                discoveredAt = 1_700_000_000_000L
            )
        )

        compose.setContent {
            MaterialTheme {
                ModelScanSection(
                    scan = scan,
                    models = models,
                    usePersianDigits = true,
                    onConfirmPaidProbes = {},
                    onCancelScan = {
                        cancelled = true
                        scan = scan.copy(status = ScanStatus.CANCELLED)
                    }
                )
            }
        }

        compose.onNodeWithTag("scan_progress").assertIsDisplayed()
        compose.onNodeWithTag("scan_first_success").assertIsDisplayed()
        compose.onNodeWithTag("scan_first_success").assertTextContains("gemini-2.5-flash", substring = true)

        compose.onNodeWithTag("scan_result_gemini-2.5-flash").assertIsDisplayed()
        compose.onNodeWithTag("scan_result_gemini-2.5-pro").assertIsDisplayed()
        compose.onNodeWithTag("scan_result_gemini-2.5-pro")
            .assertTextContains(ModelScanner.CAP_EXCLUSION_REASON, substring = true)

        compose.onNodeWithTag("scan_cancel").performClick()
        compose.waitForIdle()
        assertTrue(cancelled)
        compose.onNodeWithTag("scan_progress").assertDoesNotExist()
    }

    @Test
    fun quotaCountdownTicksUnknownResetAndRespectsPersianDigitPreference() {
        var nowMs = 1_700_000_000_000L
        val fakeClock = object : Clock {
            override fun nowEpochMs(): Long = nowMs
            override fun nanoTime(): Long = nowMs * 1_000_000L
        }
        val formatter = QuotaCountdownFormatter(fakeClock)

        var quota by mutableStateOf(
            QuotaUiState(
                keyRecordId = "k1",
                providerId = ProviderId.OPENAI,
                scope = QuotaScope.KEY,
                resetKind = ResetKind.EPOCH_MILLIS,
                resetAtEpochMs = nowMs + 65_000L,
                unknownReset = false,
                formattedMessage = "",
                source = "header:x-ratelimit-reset-requests",
                errorKind = ErrorKind.QUOTA_KEY_WIDE
            )
        )
        var usePersianDigits by mutableStateOf(true)

        compose.setContent {
            MaterialTheme {
                QuotaCountdown(
                    quota = quota,
                    usePersianDigits = usePersianDigits,
                    clock = fakeClock,
                    formatter = formatter
                )
            }
        }

        compose.onNodeWithTag("quota_reset_text").assertTextContains("۰ ساعت و ۱ دقیقه و ۵ ثانیه")

        // Advance clock by 1 second and trigger Compose clock advance for LaunchedEffect
        nowMs += 1_000L
        compose.mainClock.advanceTimeBy(1_050L)
        compose.waitForIdle()
        compose.onNodeWithTag("quota_reset_text").assertTextContains("۰ ساعت و ۱ دقیقه و ۴ ثانیه")

        // Switch off Persian digits preference
        usePersianDigits = false
        compose.waitForIdle()
        compose.onNodeWithTag("quota_reset_text").assertTextContains("0 ساعت و 1 دقیقه و 4 ثانیه")

        // Unknown reset shows the exact required sentence
        quota = quota.copy(resetAtEpochMs = null, retryAfterMs = null, unknownReset = true)
        compose.waitForIdle()
        compose.onNodeWithTag("quota_reset_text")
            .assertTextContains(QuotaCountdownFormatter.UNKNOWN_RESET_MESSAGE)
    }
}
