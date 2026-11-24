package com.example.data.remote.provider

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class PricingEntry(
  val pricing: PricingClass,
  val source: String,
  val checkedAtEpochMs: Long,
  val stale: Boolean,
)

interface ModelPricing {
  fun classify(providerId: ProviderId, modelId: String): PricingEntry
}

class JsonModelPricing(
  jsonContent: String,
  private val clock: Clock = SystemClock,
) : ModelPricing {

  private val checkedAtEpochMs: Long
  private val geminiFreeEligible: Set<String>
  private val geminiPaidOnly: Set<String>
  private val openAiTextDefault: PricingClass
  private val anthropicTextDefault: PricingClass
  private val validSchema: Boolean

  init {
    val parsed = parse(jsonContent)
    validSchema = parsed.validSchema
    checkedAtEpochMs = parsed.checkedAtEpochMs
    geminiFreeEligible = parsed.geminiFreeEligible
    geminiPaidOnly = parsed.geminiPaidOnly
    openAiTextDefault = parsed.openAiTextDefault
    anthropicTextDefault = parsed.anthropicTextDefault
  }

  override fun classify(providerId: ProviderId, modelId: String): PricingEntry {
    val normalizedId = modelId.trim().lowercase(Locale.US)
    val nowMs = clock.nowEpochMs()
    val stale = !validSchema || checkedAtEpochMs <= 0L || (nowMs - checkedAtEpochMs) > STALE_AFTER_MS

    if (!validSchema || normalizedId.isEmpty()) {
      return PricingEntry(
        pricing = PricingClass.UNKNOWN,
        source = if (!validSchema) "invalid_schema" else "unmatched",
        checkedAtEpochMs = checkedAtEpochMs,
        stale = stale,
      )
    }

    val (rawPricing, source) =
      when (providerId) {
        ProviderId.GEMINI ->
          when {
            normalizedId in geminiFreeEligible ->
              PricingClass.FREE_ELIGIBLE to "asset:provider_pricing.json#gemini.freeEligible"
            normalizedId in geminiPaidOnly ->
              PricingClass.PAID to "asset:provider_pricing.json#gemini.paidOnly"
            else -> PricingClass.UNKNOWN to "unmatched"
          }
        ProviderId.OPENAI ->
          openAiTextDefault to "asset:provider_pricing.json#openai.textModelDefault"
        ProviderId.ANTHROPIC ->
          anthropicTextDefault to "asset:provider_pricing.json#anthropic.textModelDefault"
      }

    val effectivePricing = if (stale) PricingClass.UNKNOWN else rawPricing
    return PricingEntry(
      pricing = effectivePricing,
      source = source,
      checkedAtEpochMs = checkedAtEpochMs,
      stale = stale,
    )
  }

  private data class ParsedPricing(
    val validSchema: Boolean,
    val checkedAtEpochMs: Long,
    val geminiFreeEligible: Set<String>,
    val geminiPaidOnly: Set<String>,
    val openAiTextDefault: PricingClass,
    val anthropicTextDefault: PricingClass,
  )

  private fun parse(jsonContent: String): ParsedPricing {
    return try {
      val root = JSONObject(jsonContent)
      if (root.optInt("schemaVersion", -1) != SUPPORTED_SCHEMA_VERSION) {
        return emptyInvalid()
      }
      val checkedAtRaw = root.optString("checkedAt", "").trim()
      val checkedAtMs = parseCheckedAtEpochMs(checkedAtRaw) ?: return emptyInvalid()

      val geminiObj = root.optJSONObject("gemini")
      val freeSet = jsonArrayToLowerSet(geminiObj?.optJSONArray("freeEligible"))
      val paidSet = jsonArrayToLowerSet(geminiObj?.optJSONArray("paidOnly"))

      val openAiDefault =
        parsePricingClass(root.optJSONObject("openai")?.optString("textModelDefault"))
      val anthropicDefault =
        parsePricingClass(root.optJSONObject("anthropic")?.optString("textModelDefault"))

      ParsedPricing(
        validSchema = true,
        checkedAtEpochMs = checkedAtMs,
        geminiFreeEligible = freeSet,
        geminiPaidOnly = paidSet,
        openAiTextDefault = openAiDefault,
        anthropicTextDefault = anthropicDefault,
      )
    } catch (_: Exception) {
      emptyInvalid()
    }
  }

  private fun emptyInvalid(): ParsedPricing =
    ParsedPricing(
      validSchema = false,
      checkedAtEpochMs = 0L,
      geminiFreeEligible = emptySet(),
      geminiPaidOnly = emptySet(),
      openAiTextDefault = PricingClass.UNKNOWN,
      anthropicTextDefault = PricingClass.UNKNOWN,
    )

  private fun jsonArrayToLowerSet(array: JSONArray?): Set<String> {
    if (array == null) return emptySet()
    val result = LinkedHashSet<String>(array.length())
    for (i in 0 until array.length()) {
      val value = array.optString(i, "").trim().lowercase(Locale.US)
      if (value.isNotEmpty()) {
        result.add(value)
      }
    }
    return result
  }

  private fun parsePricingClass(raw: String?): PricingClass {
    val normalized = raw?.trim()?.uppercase(Locale.US).orEmpty()
    return runCatching { PricingClass.valueOf(normalized) }.getOrDefault(PricingClass.UNKNOWN)
  }

  private fun parseCheckedAtEpochMs(raw: String): Long? {
    if (raw.isEmpty()) return null
    return runCatching { LocalDate.parse(raw).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
      .recoverCatching { Instant.parse(raw).toEpochMilli() }
      .getOrNull()
  }

  companion object {
    const val DEFAULT_ASSET_NAME: String = "provider_pricing.json"
    const val SUPPORTED_SCHEMA_VERSION: Int = 1
    const val STALE_AFTER_DAYS: Long = 180L
    const val STALE_AFTER_MS: Long = STALE_AFTER_DAYS * 24L * 60L * 60L * 1000L

    fun fromAssets(
      context: Context,
      assetName: String = DEFAULT_ASSET_NAME,
      clock: Clock = SystemClock,
    ): ModelPricing {
      val content =
        runCatching {
          context.assets.open(assetName).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return JsonModelPricing("{}", clock)
      return JsonModelPricing(content, clock)
    }
  }
}
