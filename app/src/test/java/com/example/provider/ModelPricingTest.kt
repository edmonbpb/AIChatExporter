package com.example.provider

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.JsonModelPricing
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProviderId
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModelPricingTest {

  private fun fixedClock(epochMs: Long): Clock =
    object : Clock {
      override fun nowEpochMs(): Long = epochMs

      override fun nanoTime(): Long = epochMs * 1_000_000L
    }

  private val checkedAtMs: Long =
    LocalDate.of(2026, 11, 24).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

  @Test
  fun assetPricingClassifiesReviewedModelsCorrectly() {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val pricing =
      JsonModelPricing.fromAssets(
        context = context,
        clock = fixedClock(checkedAtMs + 10L * 24 * 60 * 60 * 1000L),
      )

    val freeModels =
      listOf(
        "gemini-4-hydrogen",
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-2.5-flash-lite",
        "gemini-2.5-flash",
      )
    for (model in freeModels) {
      val entry = pricing.classify(ProviderId.GEMINI, model)
      assertEquals(model, PricingClass.FREE_ELIGIBLE, entry.pricing)
      assertFalse(entry.stale)
      assertEquals(checkedAtMs, entry.checkedAtEpochMs)
    }

    val paidModels =
      listOf(
        "gemini-4-carbon",
        "gemini-4-argon",
        "gemini-4-neon",
        "gemini-3.1-pro-preview",
        "gemini-2.5-pro",
      )
    for (model in paidModels) {
      val entry = pricing.classify(ProviderId.GEMINI, model)
      assertEquals(model, PricingClass.PAID, entry.pricing)
      assertFalse(entry.stale)
    }

    val unknown = pricing.classify(ProviderId.GEMINI, "gemini-99-experimental")
    assertEquals(PricingClass.UNKNOWN, unknown.pricing)
    assertFalse(unknown.stale)

    val openAi = pricing.classify(ProviderId.OPENAI, "gpt-5")
    assertEquals(PricingClass.PAID, openAi.pricing)
    assertFalse(openAi.stale)

    val anthropic = pricing.classify(ProviderId.ANTHROPIC, "claude-sonnet-4-5")
    assertEquals(PricingClass.PAID, anthropic.pricing)
    assertFalse(anthropic.stale)
  }

  @Test
  fun pricingOlderThan180DaysBecomesStaleAndUnknown() {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val exactly180Days =
      JsonModelPricing.fromAssets(
        context = context,
        clock = fixedClock(checkedAtMs + JsonModelPricing.STALE_AFTER_MS),
      )
    val fresh = exactly180Days.classify(ProviderId.GEMINI, "gemini-2.5-flash")
    assertFalse(fresh.stale)
    assertEquals(PricingClass.FREE_ELIGIBLE, fresh.pricing)

    val over180Days =
      JsonModelPricing.fromAssets(
        context = context,
        clock = fixedClock(checkedAtMs + JsonModelPricing.STALE_AFTER_MS + 1L),
      )
    val staleGemini = over180Days.classify(ProviderId.GEMINI, "gemini-2.5-flash")
    assertTrue(staleGemini.stale)
    assertEquals(PricingClass.UNKNOWN, staleGemini.pricing)

    val staleOpenAi = over180Days.classify(ProviderId.OPENAI, "gpt-5")
    assertTrue(staleOpenAi.stale)
    assertEquals(PricingClass.UNKNOWN, staleOpenAi.pricing)
  }
}
