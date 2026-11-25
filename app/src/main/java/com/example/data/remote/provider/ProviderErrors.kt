package com.example.data.remote.provider

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import org.json.JSONObject

object ProviderErrors {
  private val PACIFIC_ZONE: ZoneId = ZoneId.of("America/Los_Angeles")
  private val GO_DURATION_PART_REGEX =
    Regex("(\\d+(?:\\.\\d+)?)(ns|us|\\u00b5s|\\u03bcs|ms|s|m|h)")
  private val RFC3339_IN_TEXT_REGEX =
    Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})""")

  fun parse(
    providerId: ProviderId,
    response: ProviderHttpResponse,
    nowEpochMs: Long = SystemClock.nowEpochMs(),
  ): ProviderFailure? {
    if (response.code in 200..299) return null

    return when (providerId) {
      ProviderId.GEMINI -> parseGeminiError(response, nowEpochMs)
      ProviderId.OPENAI -> parseOpenAiError(response, nowEpochMs)
      ProviderId.ANTHROPIC -> parseAnthropicError(response, nowEpochMs)
    }
  }

  fun parseOpenAiDuration(value: String): Long? {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return null

    var index = 0
    var totalMs = 0.0
    var matchedAny = false

    while (index < trimmed.length) {
      val match = GO_DURATION_PART_REGEX.matchAt(trimmed, index) ?: return null
      matchedAny = true
      val amount = match.groupValues[1].toDoubleOrNull() ?: return null
      val unitMs =
        when (match.groupValues[2]) {
          "h" -> 3_600_000.0
          "m" -> 60_000.0
          "s" -> 1_000.0
          "ms" -> 1.0
          "us",
          "\u00b5s",
          "\u03bcs" -> 0.001
          "ns" -> 0.000001
          else -> return null
        }
      totalMs += amount * unitMs
      index = match.range.last + 1
    }

    return if (matchedAny) totalMs.toLong() else null
  }

  fun parseAnthropicReset(value: String?): Long? {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return try {
      OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
      try {
        Instant.parse(trimmed).toEpochMilli()
      } catch (_: DateTimeParseException) {
        null
      }
    }
  }

  fun parseRetryAfter(value: String?, nowEpochMs: Long): Long? {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isEmpty()) return null

    val seconds = trimmed.toLongOrNull()
    if (seconds != null) {
      return if (seconds >= 0L) seconds * 1_000L else null
    }

    return try {
      val target = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
      (target.toInstant().toEpochMilli() - nowEpochMs).coerceAtLeast(0L)
    } catch (_: DateTimeParseException) {
      null
    }
  }

  fun nextPacificMidnight(nowEpochMs: Long): Long {
    val nowPacific = Instant.ofEpochMilli(nowEpochMs).atZone(PACIFIC_ZONE)
    return nowPacific.toLocalDate().plusDays(1).atStartOfDay(PACIFIC_ZONE).toInstant().toEpochMilli()
  }

  private fun parseGeminiError(
    response: ProviderHttpResponse,
    nowEpochMs: Long,
  ): ProviderFailure {
    val errorObj = parseErrorObject(response.body)
    val status = errorObj?.optString("status")?.takeIf { it.isNotBlank() }
    val message = errorObj?.optString("message").orEmpty()
    val reason = extractGeminiReason(errorObj)
    val providerCode = reason ?: status

    return when (response.code) {
      401 ->
        ProviderFailure(
          kind = ErrorKind.AUTHENTICATION,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
          userActionRequired = true,
        )
      403 -> {
        val kind =
          when {
            reason == "API_KEY_INVALID" -> ErrorKind.AUTHENTICATION
            reason == "API_KEY_SERVICE_BLOCKED" ||
              reason == "CONSUMER_SUSPENDED" ||
              message.contains("blocked", ignoreCase = true) -> ErrorKind.KEY_BLOCKED
            message.contains("billing", ignoreCase = true) -> ErrorKind.BILLING
            else -> ErrorKind.PERMISSION
          }
        ProviderFailure(
          kind = kind,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
          userActionRequired = true,
        )
      }
      404 ->
        ProviderFailure(
          kind = ErrorKind.MODEL_UNAVAILABLE,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
        )
      429 -> {
        val retryAfterMs = parseRetryAfter(response.headers["Retry-After"], nowEpochMs)
        val reset =
          if (retryAfterMs != null) {
            QuotaReset(
              kind = ResetKind.RETRY_AFTER,
              resetAtEpochMs = nowEpochMs + retryAfterMs,
              retryAfterMs = retryAfterMs,
              source = "Retry-After",
              scope = QuotaScope.MODEL,
            )
          } else if (
            message.contains("PerDay", ignoreCase = true) ||
              message.contains("RPD", ignoreCase = true) ||
              status == "RESOURCE_EXHAUSTED"
          ) {
            QuotaReset(
              kind = ResetKind.PACIFIC_RPD,
              resetAtEpochMs = nextPacificMidnight(nowEpochMs),
              retryAfterMs = null,
              source = "gemini.pacific_rpd",
              scope = QuotaScope.PROJECT,
            )
          } else {
            QuotaReset(
              kind = ResetKind.UNKNOWN,
              source = "gemini.429",
              scope = QuotaScope.MODEL,
            )
          }
        ProviderFailure(
          kind = ErrorKind.RATE_LIMIT,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = true,
          quota = QuotaSignal(scope = reset.scope, reset = reset, userActionRequired = false),
        )
      }
      500,
      502,
      503,
      504 ->
        ProviderFailure(
          kind = ErrorKind.TRANSIENT,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = true,
          quota = retryAfterQuotaSignal(response, nowEpochMs),
        )
      else -> fallbackFailure(response, providerCode)
    }
  }

  private fun parseOpenAiError(
    response: ProviderHttpResponse,
    nowEpochMs: Long,
  ): ProviderFailure {
    val errorObj = parseErrorObject(response.body)
    val code = errorObj?.optString("code")?.takeIf { it.isNotBlank() }
    val type = errorObj?.optString("type")?.takeIf { it.isNotBlank() }
    val providerCode = code ?: type

    if (code == "insufficient_quota" || type == "insufficient_quota") {
      return ProviderFailure(
        kind = ErrorKind.QUOTA_KEY_WIDE,
        httpStatus = response.code,
        providerCode = providerCode,
        retryable = false,
        userActionRequired = true,
        quota =
          QuotaSignal(
            scope = QuotaScope.KEY,
            reset =
              QuotaReset(
                kind = ResetKind.UNKNOWN,
                source = "openai.insufficient_quota",
                scope = QuotaScope.KEY,
              ),
            userActionRequired = true,
          ),
      )
    }

    if (code == "billing_hard_limit_reached" || type == "billing_hard_limit_reached") {
      return ProviderFailure(
        kind = ErrorKind.BILLING,
        httpStatus = response.code,
        providerCode = providerCode,
        retryable = false,
        userActionRequired = true,
        quota =
          QuotaSignal(
            scope = QuotaScope.KEY,
            reset =
              QuotaReset(
                kind = ResetKind.UNKNOWN,
                source = "openai.billing_hard_limit_reached",
                scope = QuotaScope.KEY,
              ),
            userActionRequired = true,
          ),
      )
    }

    return when (response.code) {
      401 ->
        ProviderFailure(
          kind = ErrorKind.AUTHENTICATION,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
          userActionRequired = true,
        )
      403 ->
        ProviderFailure(
          kind = ErrorKind.PERMISSION,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
          userActionRequired = true,
        )
      404 ->
        ProviderFailure(
          kind = ErrorKind.MODEL_UNAVAILABLE,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
        )
      429 -> {
        val quota = parseOpenAiRateLimitQuota(response, nowEpochMs)
        ProviderFailure(
          kind = ErrorKind.RATE_LIMIT,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = true,
          quota = quota,
        )
      }
      500,
      502,
      503,
      504 ->
        ProviderFailure(
          kind = ErrorKind.TRANSIENT,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = true,
          quota = retryAfterQuotaSignal(response, nowEpochMs),
        )
      else -> fallbackFailure(response, providerCode)
    }
  }

  private fun parseAnthropicError(
    response: ProviderHttpResponse,
    nowEpochMs: Long,
  ): ProviderFailure {
    val errorObj = parseErrorObject(response.body)
    val type = errorObj?.optString("type")?.takeIf { it.isNotBlank() }
    val message = errorObj?.optString("message").orEmpty()
    val providerCode = type

    if (
      type == "enforced_spend_limit_reached" ||
        message.contains("enforced_spend_limit_reached", ignoreCase = true)
    ) {
      val regainEpochMs = extractTimestampFromMessage(message)
      val reset =
        if (regainEpochMs != null) {
          QuotaReset(
            kind = ResetKind.MESSAGE_TIMESTAMP,
            resetAtEpochMs = regainEpochMs,
            retryAfterMs = (regainEpochMs - nowEpochMs).coerceAtLeast(0L),
            source = "anthropic.error.message",
            scope = QuotaScope.WORKSPACE,
          )
        } else {
          QuotaReset(
            kind = ResetKind.UNKNOWN,
            source = "anthropic.enforced_spend_limit_reached",
            scope = QuotaScope.WORKSPACE,
          )
        }
      return ProviderFailure(
        kind = ErrorKind.SPEND_LIMIT,
        httpStatus = response.code,
        providerCode = providerCode ?: "enforced_spend_limit_reached",
        retryable = false,
        userActionRequired = true,
        quota =
          QuotaSignal(
            scope = QuotaScope.WORKSPACE,
            reset = reset,
            userActionRequired = true,
          ),
      )
    }

    return when (response.code) {
      401 ->
        ProviderFailure(
          kind = ErrorKind.AUTHENTICATION,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
          userActionRequired = true,
        )
      403 ->
        ProviderFailure(
          kind = ErrorKind.PERMISSION,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
          userActionRequired = true,
        )
      404 ->
        ProviderFailure(
          kind = ErrorKind.MODEL_UNAVAILABLE,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = false,
        )
      429 -> {
        val quota = parseAnthropicRateLimitQuota(response, nowEpochMs)
        ProviderFailure(
          kind = ErrorKind.RATE_LIMIT,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = true,
          quota = quota,
        )
      }
      500,
      502,
      503,
      504,
      529 ->
        ProviderFailure(
          kind = ErrorKind.TRANSIENT,
          httpStatus = response.code,
          providerCode = providerCode,
          retryable = true,
          quota = retryAfterQuotaSignal(response, nowEpochMs),
        )
      else -> fallbackFailure(response, providerCode)
    }
  }

  private fun parseOpenAiRateLimitQuota(
    response: ProviderHttpResponse,
    nowEpochMs: Long,
  ): QuotaSignal? {
    val retryAfterMs = parseRetryAfter(response.headers["Retry-After"], nowEpochMs)
    if (retryAfterMs != null) {
      val reset =
        QuotaReset(
          kind = ResetKind.RETRY_AFTER,
          resetAtEpochMs = nowEpochMs + retryAfterMs,
          retryAfterMs = retryAfterMs,
          source = "Retry-After",
          scope = QuotaScope.MODEL,
        )
      return QuotaSignal(scope = QuotaScope.MODEL, reset = reset, userActionRequired = false)
    }

    val candidates =
      listOf(
          "x-ratelimit-reset-requests",
          "x-ratelimit-reset-tokens",
        )
        .mapNotNull { headerName ->
          val raw = response.headers[headerName] ?: return@mapNotNull null
          val durationMs = parseOpenAiDuration(raw) ?: return@mapNotNull null
          headerName to durationMs
        }

    val longest = candidates.maxByOrNull { it.second } ?: return null
    val reset =
      QuotaReset(
        kind = ResetKind.DURATION,
        resetAtEpochMs = nowEpochMs + longest.second,
        retryAfterMs = longest.second,
        source = longest.first,
        scope = QuotaScope.MODEL,
      )
    return QuotaSignal(scope = QuotaScope.MODEL, reset = reset, userActionRequired = false)
  }

  private fun parseAnthropicRateLimitQuota(
    response: ProviderHttpResponse,
    nowEpochMs: Long,
  ): QuotaSignal? {
    val retryAfterMs = parseRetryAfter(response.headers["Retry-After"], nowEpochMs)
    if (retryAfterMs != null) {
      val reset =
        QuotaReset(
          kind = ResetKind.RETRY_AFTER,
          resetAtEpochMs = nowEpochMs + retryAfterMs,
          retryAfterMs = retryAfterMs,
          source = "Retry-After",
          scope = QuotaScope.ORGANIZATION,
        )
      return QuotaSignal(
        scope = QuotaScope.ORGANIZATION,
        reset = reset,
        userActionRequired = false,
      )
    }

    val resetHeaders =
      listOf(
          "anthropic-ratelimit-requests-reset",
          "anthropic-ratelimit-tokens-reset",
          "anthropic-ratelimit-input-tokens-reset",
          "anthropic-ratelimit-output-tokens-reset",
        )
        .mapNotNull { headerName ->
          val epochMs = parseAnthropicReset(response.headers[headerName]) ?: return@mapNotNull null
          headerName to epochMs
        }

    val latest = resetHeaders.maxByOrNull { it.second } ?: return null
    val reset =
      QuotaReset(
        kind = ResetKind.RFC3339,
        resetAtEpochMs = latest.second,
        retryAfterMs = (latest.second - nowEpochMs).coerceAtLeast(0L),
        source = latest.first,
        scope = QuotaScope.ORGANIZATION,
      )
    return QuotaSignal(scope = QuotaScope.ORGANIZATION, reset = reset, userActionRequired = false)
  }

  private fun retryAfterQuotaSignal(
    response: ProviderHttpResponse,
    nowEpochMs: Long,
  ): QuotaSignal? {
    val retryAfterMs = parseRetryAfter(response.headers["Retry-After"], nowEpochMs) ?: return null
    val reset =
      QuotaReset(
        kind = ResetKind.RETRY_AFTER,
        resetAtEpochMs = nowEpochMs + retryAfterMs,
        retryAfterMs = retryAfterMs,
        source = "Retry-After",
        scope = QuotaScope.UNKNOWN,
      )
    return QuotaSignal(scope = QuotaScope.UNKNOWN, reset = reset, userActionRequired = false)
  }

  private fun fallbackFailure(
    response: ProviderHttpResponse,
    providerCode: String?,
  ): ProviderFailure {
    val kind =
      when (response.code) {
        402 -> ErrorKind.BILLING
        in 400..499 -> ErrorKind.INVALID_REQUEST
        in 500..599 -> ErrorKind.TRANSIENT
        else -> ErrorKind.UNKNOWN
      }
    return ProviderFailure(
      kind = kind,
      httpStatus = response.code,
      providerCode = providerCode,
      retryable = kind == ErrorKind.TRANSIENT,
      userActionRequired = kind == ErrorKind.BILLING,
    )
  }

  private fun parseErrorObject(body: String): JSONObject? {
    if (body.isBlank()) return null
    return try {
      val root = JSONObject(body)
      root.optJSONObject("error") ?: root
    } catch (_: Exception) {
      null
    }
  }

  private fun extractGeminiReason(errorObj: JSONObject?): String? {
    val details = errorObj?.optJSONArray("details") ?: return null
    for (i in 0 until details.length()) {
      val item = details.optJSONObject(i) ?: continue
      val reason = item.optString("reason")
      if (reason.isNotBlank()) return reason.uppercase(Locale.US)
    }
    return null
  }

  private fun extractTimestampFromMessage(message: String): Long? {
    val match = RFC3339_IN_TEXT_REGEX.find(message) ?: return null
    return parseAnthropicReset(match.value)
  }
}
