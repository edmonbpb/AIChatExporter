package com.example.provider

import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.QuotaReset
import com.example.data.remote.provider.ResetKind
import com.example.domain.provider.QuotaCountdownFormatter
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class QuotaCountdownFormatterTest {

  private fun fixedClock(epochMs: Long): Clock =
    object : Clock {
      override fun nowEpochMs(): Long = epochMs

      override fun nanoTime(): Long = epochMs * 1_000_000L
    }

  @Test
  fun returnsFallbackMessageWhenNoResetTimeExists() {
    val formatter = QuotaCountdownFormatter(fixedClock(1_000_000L))
    assertEquals(
      "زمان شارژ مجدد را ارائه‌دهنده اعلام نکرده است.",
      formatter.format(null),
    )
    assertEquals(
      "زمان شارژ مجدد را ارائه‌دهنده اعلام نکرده است.",
      formatter.format(QuotaReset(kind = ResetKind.UNKNOWN, source = "none")),
    )
  }

  @Test
  fun formatsPersianHoursMinutesSecondsAndIsDstSafe() {
    // 2026-11-01 fall-back DST transition in America/Los_Angeles:
    // 00:30 PDT (-07:00) to 02:30 PST (-08:00) is 3 real hours + 5 minutes + 9 seconds
    val pacific = ZoneId.of("America/Los_Angeles")
    val start = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, pacific).toInstant().toEpochMilli()
    val end =
      ZonedDateTime.of(2026, 11, 1, 2, 35, 9, 0, pacific).toInstant().toEpochMilli()

    val formatter = QuotaCountdownFormatter(fixedClock(start))
    val formatted =
      formatter.format(
        reset =
          QuotaReset(
            kind = ResetKind.PACIFIC_RPD,
            resetAtEpochMs = end,
            source = "gemini.pacific_rpd",
          ),
        zone = pacific,
      )

    assertEquals("۳ ساعت و ۵ دقیقه و ۹ ثانیه", formatted)
  }

  @Test
  fun formatsRetryAfterMsAndClampsNegativeToZero() {
    val formatter = QuotaCountdownFormatter(fixedClock(10_000L))
    val formatted =
      formatter.format(
        QuotaReset(
          kind = ResetKind.RETRY_AFTER,
          retryAfterMs = 65_000L,
          source = "Retry-After",
        )
      )
    assertEquals("۰ ساعت و ۱ دقیقه و ۵ ثانیه", formatted)

    val expired =
      formatter.format(
        QuotaReset(
          kind = ResetKind.EPOCH_MILLIS,
          resetAtEpochMs = 5_000L,
          source = "expired",
        )
      )
    assertEquals("۰ ساعت و ۰ دقیقه و ۰ ثانیه", expired)
  }
}
