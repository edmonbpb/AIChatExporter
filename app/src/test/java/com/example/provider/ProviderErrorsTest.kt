package com.example.provider

import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.ProviderErrors
import com.example.data.remote.provider.ProviderHttpResponse
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.QuotaScope
import com.example.data.remote.provider.ResetKind
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderErrorsTest {

  private val fixedNow = Instant.parse("2026-11-25T10:00:00Z").toEpochMilli()

  @Test
  fun successStatusReturnsNull() {
    val resp = ProviderHttpResponse(200, Headers.headersOf(), """{"ok":true}""")
    assertNull(ProviderErrors.parse(ProviderId.GEMINI, resp, fixedNow))
  }

  @Test
  fun parsesOpenAiDurationFormats() {
    assertEquals(360_000L, ProviderErrors.parseOpenAiDuration("6m0s"))
    assertEquals(1_000L, ProviderErrors.parseOpenAiDuration("1s"))
    assertEquals(3_723_000L, ProviderErrors.parseOpenAiDuration("1h2m3s"))
    assertEquals(500L, ProviderErrors.parseOpenAiDuration("500ms"))
    assertEquals(1_500L, ProviderErrors.parseOpenAiDuration("1.5s"))
    assertNull(ProviderErrors.parseOpenAiDuration("later"))
    assertNull(ProviderErrors.parseOpenAiDuration(""))
  }

  @Test
  fun parsesAnthropicRfc3339Reset() {
    val expected = Instant.parse("2026-11-25T12:34:56Z").toEpochMilli()
    assertEquals(expected, ProviderErrors.parseAnthropicReset("2026-11-25T12:34:56Z"))
    assertEquals(
      Instant.parse("2026-11-25T10:34:56Z").toEpochMilli(),
      ProviderErrors.parseAnthropicReset("2026-11-25T12:34:56+02:00"),
    )
    assertNull(ProviderErrors.parseAnthropicReset(null))
    assertNull(ProviderErrors.parseAnthropicReset("not-a-timestamp"))
  }

  @Test
  fun parsesRetryAfterSecondsAndHttpDate() {
    assertEquals(30_000L, ProviderErrors.parseRetryAfter("30", fixedNow))
    assertEquals(0L, ProviderErrors.parseRetryAfter("0", fixedNow))
    assertNull(ProviderErrors.parseRetryAfter("-5", fixedNow))
    assertNull(ProviderErrors.parseRetryAfter(null, fixedNow))

    val target = ZonedDateTime.ofInstant(Instant.ofEpochMilli(fixedNow + 45_000L), ZoneId.of("GMT"))
    val httpDate = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(target)
    assertEquals(45_000L, ProviderErrors.parseRetryAfter(httpDate, fixedNow))
  }

  @Test
  fun nextPacificMidnightHandlesDstTransitions() {
    val pacific = ZoneId.of("America/Los_Angeles")

    // Spring-forward day in 2026: 2026-03-08 (23-hour day in America/Los_Angeles)
    val springNoon = ZonedDateTime.of(2026, 3, 8, 12, 0, 0, 0, pacific).toInstant().toEpochMilli()
    val springNextMidnight = ProviderErrors.nextPacificMidnight(springNoon)
    assertEquals(
      ZonedDateTime.of(2026, 3, 9, 0, 0, 0, 0, pacific).toInstant().toEpochMilli(),
      springNextMidnight,
    )

    // Fall-back day in 2026: 2026-11-01 (25-hour day in America/Los_Angeles)
    val fallNoon = ZonedDateTime.of(2026, 11, 1, 12, 0, 0, 0, pacific).toInstant().toEpochMilli()
    val fallNextMidnight = ProviderErrors.nextPacificMidnight(fallNoon)
    assertEquals(
      ZonedDateTime.of(2026, 11, 2, 0, 0, 0, 0, pacific).toInstant().toEpochMilli(),
      fallNextMidnight,
    )
  }

  @Test
  fun mapsGeminiErrors() {
    val r401 = ProviderErrors.parse(ProviderId.GEMINI, ProviderHttpResponse(401, Headers.headersOf(), "{}"), fixedNow)!!
    assertEquals(ErrorKind.AUTHENTICATION, r401.kind)
    assertFalse(r401.retryable)
    assertTrue(r401.userActionRequired)

    val r403 = ProviderErrors.parse(ProviderId.GEMINI, ProviderHttpResponse(403, Headers.headersOf(), "{}"), fixedNow)!!
    assertEquals(ErrorKind.PERMISSION, r403.kind)
    assertFalse(r403.retryable)

    val r404 = ProviderErrors.parse(ProviderId.GEMINI, ProviderHttpResponse(404, Headers.headersOf(), "{}"), fixedNow)!!
    assertEquals(ErrorKind.MODEL_UNAVAILABLE, r404.kind)
    assertFalse(r404.retryable)

    val r503 = ProviderErrors.parse(ProviderId.GEMINI, ProviderHttpResponse(503, Headers.headersOf(), "{}"), fixedNow)!!
    assertEquals(ErrorKind.TRANSIENT, r503.kind)
    assertTrue(r503.retryable)

    val r429Retry =
      ProviderErrors.parse(
        ProviderId.GEMINI,
        ProviderHttpResponse(429, Headers.headersOf("Retry-After", "12"), """{"error":{"status":"RESOURCE_EXHAUSTED"}}"""),
        fixedNow,
      )!!
    assertEquals(ErrorKind.RATE_LIMIT, r429Retry.kind)
    assertTrue(r429Retry.retryable)
    assertEquals(ResetKind.RETRY_AFTER, r429Retry.quota?.reset?.kind)
    assertEquals(12_000L, r429Retry.quota?.reset?.retryAfterMs)

    val r429Rpd =
      ProviderErrors.parse(
        ProviderId.GEMINI,
        ProviderHttpResponse(429, Headers.headersOf(), """{"error":{"status":"RESOURCE_EXHAUSTED","message":"GenerateRequestsPerDay exceeded"}}"""),
        fixedNow,
      )!!
    assertEquals(ErrorKind.RATE_LIMIT, r429Rpd.kind)
    assertEquals(ResetKind.PACIFIC_RPD, r429Rpd.quota?.reset?.kind)
    assertEquals(ProviderErrors.nextPacificMidnight(fixedNow), r429Rpd.quota?.reset?.resetAtEpochMs)
  }

  @Test
  fun mapsOpenAiQuotaBillingAndRateLimitHeaders() {
    val insufficientQuota =
      ProviderErrors.parse(
        ProviderId.OPENAI,
        ProviderHttpResponse(
          429,
          Headers.headersOf(),
          """{"error":{"message":"You exceeded your current quota","type":"insufficient_quota","code":"insufficient_quota"}}""",
        ),
        fixedNow,
      )!!
    assertEquals(ErrorKind.QUOTA_KEY_WIDE, insufficientQuota.kind)
    assertFalse(insufficientQuota.retryable)
    assertTrue(insufficientQuota.userActionRequired)
    assertEquals(QuotaScope.KEY, insufficientQuota.quota?.scope)

    val billingHardLimit =
      ProviderErrors.parse(
        ProviderId.OPENAI,
        ProviderHttpResponse(
          429,
          Headers.headersOf(),
          """{"error":{"message":"Billing hard limit has been reached","type":"billing_hard_limit_reached","code":"billing_hard_limit_reached"}}""",
        ),
        fixedNow,
      )!!
    assertEquals(ErrorKind.BILLING, billingHardLimit.kind)
    assertFalse(billingHardLimit.retryable)
    assertTrue(billingHardLimit.userActionRequired)
    assertEquals(QuotaScope.KEY, billingHardLimit.quota?.scope)

    val rateLimit =
      ProviderErrors.parse(
        ProviderId.OPENAI,
        ProviderHttpResponse(
          429,
          Headers.headersOf("x-ratelimit-reset-requests", "6m0s", "x-ratelimit-reset-tokens", "1s"),
          """{"error":{"message":"Rate limit reached","type":"requests","code":"rate_limit_exceeded"}}""",
        ),
        fixedNow,
      )!!
    assertEquals(ErrorKind.RATE_LIMIT, rateLimit.kind)
    assertTrue(rateLimit.retryable)
    assertEquals(ResetKind.DURATION, rateLimit.quota?.reset?.kind)
    assertEquals(360_000L, rateLimit.quota?.reset?.retryAfterMs)
    assertEquals(fixedNow + 360_000L, rateLimit.quota?.reset?.resetAtEpochMs)
  }

  @Test
  fun mapsAnthropicSpendLimitAndRateLimitHeaders() {
    val spendLimitWithTs =
      ProviderErrors.parse(
        ProviderId.ANTHROPIC,
        ProviderHttpResponse(
          400,
          Headers.headersOf(),
          """{"type":"error","error":{"type":"enforced_spend_limit_reached","message":"You have reached your spend limit and will regain access on 2026-12-01T00:00:00Z."}}""",
        ),
        fixedNow,
      )!!
    assertEquals(ErrorKind.SPEND_LIMIT, spendLimitWithTs.kind)
    assertFalse(spendLimitWithTs.retryable)
    assertTrue(spendLimitWithTs.userActionRequired)
    assertEquals(ResetKind.MESSAGE_TIMESTAMP, spendLimitWithTs.quota?.reset?.kind)
    assertEquals(
      Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(),
      spendLimitWithTs.quota?.reset?.resetAtEpochMs,
    )

    val spendLimitNoTs =
      ProviderErrors.parse(
        ProviderId.ANTHROPIC,
        ProviderHttpResponse(
          400,
          Headers.headersOf(),
          """{"type":"error","error":{"type":"enforced_spend_limit_reached","message":"Spend limit reached."}}""",
        ),
        fixedNow,
      )!!
    assertEquals(ErrorKind.SPEND_LIMIT, spendLimitNoTs.kind)
    assertFalse(spendLimitNoTs.retryable)
    assertEquals(ResetKind.UNKNOWN, spendLimitNoTs.quota?.reset?.kind)
    assertNull(spendLimitNoTs.quota?.reset?.resetAtEpochMs)

    val resetIso = "2026-11-25T10:05:00Z"
    val rateLimit =
      ProviderErrors.parse(
        ProviderId.ANTHROPIC,
        ProviderHttpResponse(
          429,
          Headers.headersOf("anthropic-ratelimit-requests-reset", resetIso),
          """{"type":"error","error":{"type":"rate_limit_error","message":"Rate limited"}}""",
        ),
        fixedNow,
      )!!
    assertEquals(ErrorKind.RATE_LIMIT, rateLimit.kind)
    assertTrue(rateLimit.retryable)
    assertEquals(ResetKind.RFC3339, rateLimit.quota?.reset?.kind)
    assertEquals(Instant.parse(resetIso).toEpochMilli(), rateLimit.quota?.reset?.resetAtEpochMs)
    assertNotNull(rateLimit.quota?.reset?.retryAfterMs)
  }
}
