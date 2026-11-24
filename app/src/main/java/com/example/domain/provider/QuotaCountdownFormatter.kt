package com.example.domain.provider

import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.QuotaReset
import com.example.data.remote.provider.SystemClock
import com.example.domain.bidi.BidiEngine
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class QuotaCountdownFormatter(
  private val clock: Clock = SystemClock,
) {

  fun format(reset: QuotaReset?, zone: ZoneId = ZoneId.systemDefault()): String {
    if (reset == null) return UNKNOWN_RESET_MESSAGE
    val nowMs = clock.nowEpochMs()
    val targetInstant =
      when {
        reset.resetAtEpochMs != null -> Instant.ofEpochMilli(reset.resetAtEpochMs)
        reset.retryAfterMs != null -> Instant.ofEpochMilli(nowMs + reset.retryAfterMs)
        else -> return UNKNOWN_RESET_MESSAGE
      }

    // Use Instant-based Duration (UTC epoch) so DST transitions in `zone` never skew elapsed time.
    val nowInstant = Instant.ofEpochMilli(nowMs).atZone(zone).toInstant()
    val remaining = Duration.between(nowInstant, targetInstant)
    val safeSeconds = if (remaining.isNegative) 0L else remaining.seconds

    val hours = safeSeconds / 3600L
    val minutes = (safeSeconds % 3600L) / 60L
    val seconds = safeSeconds % 60L

    return BidiEngine.toPersianDigits("$hours ساعت و $minutes دقیقه و $seconds ثانیه")
  }

  companion object {
    const val UNKNOWN_RESET_MESSAGE: String = "زمان شارژ مجدد را ارائه‌دهنده اعلام نکرده است."
  }
}
