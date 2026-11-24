package com.example.provider

import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.AttemptRecord
import com.example.data.remote.provider.CapabilitySource
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.ModelLifecycle
import com.example.data.remote.provider.ModelProvenance
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PaidProbeAuthorization
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProbeResponse
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.QuotaReset
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.QuotaSignal
import com.example.data.remote.provider.ResetKind
import com.example.data.remote.provider.ScanEvent
import com.example.data.remote.provider.ScanRequest
import com.example.data.remote.provider.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderContractTest {

  @Test
  fun providerKeyToStringExcludesSecret() {
    val secret = "sk-very-secret-value-12345"
    val key =
      ProviderKey.forTest(
        keyRecordId = "rec-1",
        providerId = ProviderId.OPENAI,
        origin = CredentialOrigin.USER,
        secretValue = secret,
      )

    val rendered = key.toString()
    assertFalse("toString() must never contain the secret", rendered.contains(secret))
    assertTrue(rendered.contains("rec-1"))
    assertTrue(rendered.contains("OPENAI"))
    assertEquals(secret, key.secret())
  }

  @Test
  fun providerIdStringsMatchExpectedWireValues() {
    assertEquals("gemini", ProviderId.GEMINI.id)
    assertEquals("openai", ProviderId.OPENAI.id)
    assertEquals("anthropic", ProviderId.ANTHROPIC.id)
    assertEquals(ProviderId.GEMINI, ProviderId.fromId("gemini"))
    assertEquals(ProviderId.OPENAI, ProviderId.fromId("openai"))
    assertEquals(ProviderId.ANTHROPIC, ProviderId.fromId("anthropic"))
    assertNull(ProviderId.fromId("unknown"))
  }

  @Test
  fun systemClockReturnsPositiveEpochAndMonotonicNanoTime() {
    val epoch = SystemClock.nowEpochMs()
    val t1 = SystemClock.nanoTime()
    val t2 = SystemClock.nanoTime()
    assertTrue(epoch > 0L)
    assertTrue(t2 >= t1)
  }

  @Test
  fun contractModelsAndScanEventsConstructWithExpectedDefaults() {
    val reset = QuotaReset(kind = ResetKind.RETRY_AFTER, retryAfterMs = 5_000L, source = "Retry-After")
    assertEquals(QuotaScope.UNKNOWN, reset.scope)
    assertNull(reset.resetAtEpochMs)

    val failure = ProviderFailure(kind = ErrorKind.RATE_LIMIT, httpStatus = 429, providerCode = "rate_limit", retryable = true, quota = QuotaSignal(QuotaScope.KEY, reset, userActionRequired = false))
    assertFalse(failure.userActionRequired)

    val model = DiscoveredModel(providerId = ProviderId.GEMINI, modelId = "gemini-2.5-flash")
    assertEquals(PricingClass.UNKNOWN, model.pricingClass)
    assertEquals(ModelLifecycle.UNKNOWN, model.lifecycle)
    assertEquals(CapabilitySource.PROVIDER, model.capabilitySource)

    val scanRequest = ScanRequest(keyRecordId = "rec-1")
    assertNull(scanRequest.paidAuthorization)

    val paidAuth = PaidProbeAuthorization(cap = 3, confirmedAtEpochMs = 1_000L)
    assertEquals(3, paidAuth.cap)

    val probe = ProbeResponse(text = "ok", servedModel = "gemini-2.5-flash")
    val attempt =
      AttemptRecord(
        operationKind = OperationKind.PROBE_MODEL,
        providerId = ProviderId.GEMINI,
        keyRecordId = "rec-1",
        modelId = "gemini-2.5-flash",
        outcome = AttemptOutcome.SUCCESS,
        startedAtEpochMs = 100L,
        durationMs = 50L,
      )
    val result =
      OperationResult(
        outcome = OperationOutcome.SUCCESS,
        value = probe,
        attempts = listOf(attempt),
        provenance = ModelProvenance(ProviderId.GEMINI, "rec-1", "gemini-2.5-flash", "gemini-2.5-flash"),
      )
    assertEquals(OperationOutcome.SUCCESS, result.outcome)

    val req = GenerationRequest(prompt = "hello")
    assertEquals(OperationKind.GENERATE, req.operationKind)

    val events: List<ScanEvent> =
      listOf(
        ScanEvent.Discovered("rec-1", ProviderId.GEMINI, listOf(model)),
        ScanEvent.ProbeStarted("rec-1", ProviderId.GEMINI, "gemini-2.5-flash"),
        ScanEvent.ProbeFinished("rec-1", ProviderId.GEMINI, "gemini-2.5-flash", AttemptOutcome.SUCCESS, probe),
        ScanEvent.FirstSuccess("rec-1", ProviderId.GEMINI, "gemini-2.5-flash", probe),
        ScanEvent.PaidAuthorizationRequired("rec-1", ProviderId.GEMINI, listOf(model)),
        ScanEvent.Paused("rec-1", ProviderId.GEMINI, failure),
        ScanEvent.Completed("rec-1", ProviderId.GEMINI, listOf(model), listOf(attempt)),
        ScanEvent.Failed("rec-1", ProviderId.GEMINI, failure, listOf(attempt)),
        ScanEvent.Cancelled("rec-1", ProviderId.GEMINI, listOf(attempt)),
      )
    assertEquals(9, events.size)
  }
}
