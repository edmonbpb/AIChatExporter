package com.example.data.remote.anthropic

import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.AttemptRecord
import com.example.data.remote.provider.CapabilitySource
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.DiscoveredModel
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.ModelLifecycle
import com.example.data.remote.provider.ModelProvenance
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.OperationResult
import com.example.data.remote.provider.PricingClass
import com.example.data.remote.provider.ProbeResponse
import com.example.data.remote.provider.ProviderAdapter
import com.example.data.remote.provider.ProviderErrors
import com.example.data.remote.provider.ProviderFailure
import com.example.data.remote.provider.ProviderHttp
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.SystemClock
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class AnthropicProviderAdapter(
  private val httpClient: OkHttpClient,
  private val clock: Clock = SystemClock,
  private val baseUrl: String = DEFAULT_BASE_URL,
) : ProviderAdapter {

  override val providerId: ProviderId = ProviderId.ANTHROPIC

  override suspend fun listModels(key: ProviderKey): OperationResult<List<DiscoveredModel>> {
    if (key.secret().isBlank()) {
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = ProviderFailure(kind = ErrorKind.NO_CREDENTIAL, retryable = false, userActionRequired = true),
      )
    }

    val attempts = mutableListOf<AttemptRecord>()
    val allModels = mutableListOf<DiscoveredModel>()
    val seenCursors = mutableSetOf<String>()
    var afterId: String? = null
    var pageCount = 0

    while (pageCount < MAX_PAGES) {
      pageCount++
      val startedAtMs = clock.nowEpochMs()
      val startedNano = clock.nanoTime()

      val urlBuilder =
        "${baseUrl.trimEnd('/')}/models"
          .toHttpUrl()
          .newBuilder()
          .addQueryParameter("limit", PAGE_LIMIT.toString())
      if (!afterId.isNullOrBlank()) {
        urlBuilder.addQueryParameter("after_id", afterId)
      }

      val request =
        Request.Builder()
          .url(urlBuilder.build())
          .header("Authorization", "Bearer ${key.secret()}")
          .header("anthropic-version", ANTHROPIC_VERSION)
          .get()
          .build()

      val response =
        try {
          ProviderHttp.execute(httpClient.newCall(request))
        } catch (ce: CancellationException) {
          throw ce
        } catch (_: IOException) {
          val failure = ProviderFailure(kind = ErrorKind.NETWORK, retryable = true)
          attempts.add(attempt(OperationKind.LIST_MODELS, key, null, AttemptOutcome.FAILURE, failure, startedAtMs, startedNano))
          return OperationResult(
            outcome = OperationOutcome.FAILURE,
            failure = failure,
            attempts = attempts,
          )
        }

      val errorFailure = ProviderErrors.parse(ProviderId.ANTHROPIC, response, clock.nowEpochMs())
      if (errorFailure != null) {
        attempts.add(attempt(OperationKind.LIST_MODELS, key, null, AttemptOutcome.FAILURE, errorFailure, startedAtMs, startedNano))
        return OperationResult(
          outcome = OperationOutcome.FAILURE,
          failure = errorFailure,
          attempts = attempts,
        )
      }

      val page =
        try {
          parseModelsPage(response.body)
        } catch (_: JSONException) {
          val failure = ProviderFailure(kind = ErrorKind.INVALID_RESPONSE, httpStatus = response.code, retryable = false)
          attempts.add(attempt(OperationKind.LIST_MODELS, key, null, AttemptOutcome.FAILURE, failure, startedAtMs, startedNano))
          return OperationResult(
            outcome = OperationOutcome.FAILURE,
            failure = failure,
            attempts = attempts,
          )
        }

      attempts.add(attempt(OperationKind.LIST_MODELS, key, null, AttemptOutcome.SUCCESS, null, startedAtMs, startedNano))
      allModels.addAll(page.models)

      if (!page.hasMore) break
      val nextCursor = page.lastId
      if (nextCursor.isNullOrBlank() || !seenCursors.add(nextCursor)) {
        break
      }
      afterId = nextCursor
    }

    return OperationResult(
      outcome = OperationOutcome.SUCCESS,
      value = allModels,
      attempts = attempts,
    )
  }

  override suspend fun probeModel(key: ProviderKey, modelId: String): OperationResult<ProbeResponse> {
    val result =
      executeMessages(
        key = key,
        modelId = modelId,
        prompt = PROBE_PROMPT,
        systemPrompt = null,
        maxOutputTokens = PROBE_MAX_TOKENS,
        temperature = null,
        operationKind = OperationKind.PROBE_MODEL,
      )
    return if (result.outcome == OperationOutcome.SUCCESS && result.value != null) {
      OperationResult(
        outcome = OperationOutcome.SUCCESS,
        value = ProbeResponse(text = result.value.first, servedModel = result.value.second),
        attempts = result.attempts,
        provenance = result.provenance,
      )
    } else {
      OperationResult(
        outcome = result.outcome,
        failure = result.failure,
        attempts = result.attempts,
        provenance = result.provenance,
      )
    }
  }

  override suspend fun generate(
    key: ProviderKey,
    modelId: String,
    request: GenerationRequest,
  ): OperationResult<String> {
    val result =
      executeMessages(
        key = key,
        modelId = modelId,
        prompt = request.prompt,
        systemPrompt = request.systemPrompt,
        maxOutputTokens = request.maxOutputTokens ?: DEFAULT_MAX_TOKENS,
        temperature = request.temperature,
        operationKind = request.operationKind,
      )
    return OperationResult(
      outcome = result.outcome,
      value = result.value?.first,
      failure = result.failure,
      attempts = result.attempts,
      provenance = result.provenance,
    )
  }

  private suspend fun executeMessages(
    key: ProviderKey,
    modelId: String,
    prompt: String,
    systemPrompt: String?,
    maxOutputTokens: Int,
    temperature: Double?,
    operationKind: OperationKind,
  ): OperationResult<Pair<String, String>> {
    if (key.secret().isBlank()) {
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = ProviderFailure(kind = ErrorKind.NO_CREDENTIAL, retryable = false, userActionRequired = true),
      )
    }

    val startedAtMs = clock.nowEpochMs()
    val startedNano = clock.nanoTime()

    val messages =
      JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
    val payload =
      JSONObject()
        .put("model", modelId)
        .put("max_tokens", maxOutputTokens)
        .put("messages", messages)
    if (!systemPrompt.isNullOrBlank()) {
      payload.put("system", systemPrompt)
    }
    if (temperature != null) {
      payload.put("temperature", temperature)
    }

    val httpRequest =
      Request.Builder()
        .url("${baseUrl.trimEnd('/')}/messages")
        .header("Authorization", "Bearer ${key.secret()}")
        .header("anthropic-version", ANTHROPIC_VERSION)
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()

    val response =
      try {
        ProviderHttp.execute(httpClient.newCall(httpRequest))
      } catch (ce: CancellationException) {
        throw ce
      } catch (_: IOException) {
        val failure = ProviderFailure(kind = ErrorKind.NETWORK, retryable = true)
        return OperationResult(
          outcome = OperationOutcome.FAILURE,
          failure = failure,
          attempts = listOf(attempt(operationKind, key, modelId, AttemptOutcome.FAILURE, failure, startedAtMs, startedNano)),
        )
      }

    val errorFailure = ProviderErrors.parse(ProviderId.ANTHROPIC, response, clock.nowEpochMs())
    if (errorFailure != null) {
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = errorFailure,
        attempts = listOf(attempt(operationKind, key, modelId, AttemptOutcome.FAILURE, errorFailure, startedAtMs, startedNano)),
      )
    }

    val parsed =
      try {
        parseMessagesResponse(response.body, modelId)
      } catch (_: JSONException) {
        null
      }

    if (parsed == null) {
      val failure = ProviderFailure(kind = ErrorKind.INVALID_RESPONSE, httpStatus = response.code, retryable = false)
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = failure,
        attempts = listOf(attempt(operationKind, key, modelId, AttemptOutcome.FAILURE, failure, startedAtMs, startedNano)),
      )
    }

    val (_, servedModel) = parsed
    return OperationResult(
      outcome = OperationOutcome.SUCCESS,
      value = parsed,
      attempts = listOf(attempt(operationKind, key, modelId, AttemptOutcome.SUCCESS, null, startedAtMs, startedNano)),
      provenance =
        ModelProvenance(
          providerId = ProviderId.ANTHROPIC,
          keyRecordId = key.keyRecordId,
          requestedModelId = modelId,
          servedModelId = servedModel,
          pricingClass = PricingClass.PAID,
          capabilitySource = CapabilitySource.PROVIDER,
        ),
    )
  }

  private fun parseModelsPage(body: String): ModelsPage {
    val root = JSONObject(body)
    val data = root.getJSONArray("data")
    val models = ArrayList<DiscoveredModel>(data.length())
    for (i in 0 until data.length()) {
      val item = data.optJSONObject(i) ?: continue
      val id = item.optString("id").trim()
      if (id.isEmpty()) continue
      val displayName = item.optString("display_name").takeIf { it.isNotBlank() } ?: id
      val lifecycle = parseLifecycle(item.optString("lifecycle"))
      val maxInputTokens = if (item.has("max_input_tokens") && !item.isNull("max_input_tokens")) item.optInt("max_input_tokens", -1).takeIf { it >= 0 } else null
      val maxTokens = if (item.has("max_tokens") && !item.isNull("max_tokens")) item.optInt("max_tokens", -1).takeIf { it >= 0 } else null

      val isActiveLifecycle = lifecycle == ModelLifecycle.ACTIVE || lifecycle == ModelLifecycle.UNKNOWN
      val hasPositiveLimits = (maxInputTokens != null && maxInputTokens > 0) && (maxTokens != null && maxTokens > 0)
      val supportsGenerate = isActiveLifecycle && hasPositiveLimits

      models.add(
        DiscoveredModel(
          providerId = ProviderId.ANTHROPIC,
          modelId = id,
          displayName = displayName,
          pricingClass = PricingClass.PAID,
          lifecycle = lifecycle,
          capabilitySource = CapabilitySource.PROVIDER,
          supportsGenerate = supportsGenerate,
          inputTokenLimit = maxInputTokens,
          outputTokenLimit = maxTokens,
        )
      )
    }
    val hasMore = root.optBoolean("has_more", false)
    val lastId = root.optString("last_id").takeIf { it.isNotBlank() && it != "null" }
    return ModelsPage(models = models, hasMore = hasMore, lastId = lastId)
  }

  private fun parseLifecycle(raw: String?): ModelLifecycle =
    when (raw?.trim()?.lowercase(Locale.US)) {
      "active" -> ModelLifecycle.ACTIVE
      "deprecated" -> ModelLifecycle.DEPRECATED
      "retired" -> ModelLifecycle.RETIRED
      else -> ModelLifecycle.UNKNOWN
    }

  private fun parseMessagesResponse(body: String, requestedModelId: String): Pair<String, String>? {
    val root = JSONObject(body)
    val content = root.optJSONArray("content") ?: return null
    val textBuilder = StringBuilder()
    for (i in 0 until content.length()) {
      val block = content.optJSONObject(i) ?: continue
      if (block.optString("type") == "text") {
        textBuilder.append(block.optString("text"))
      }
    }
    val text = textBuilder.toString()
    if (text.isBlank()) return null
    val servedModel = root.optString("model").takeIf { it.isNotBlank() } ?: requestedModelId
    return text to servedModel
  }

  private fun attempt(
    kind: OperationKind,
    key: ProviderKey,
    modelId: String?,
    outcome: AttemptOutcome,
    failure: ProviderFailure?,
    startedAtMs: Long,
    startedNano: Long,
  ): AttemptRecord =
    AttemptRecord(
      operationKind = kind,
      providerId = ProviderId.ANTHROPIC,
      keyRecordId = key.keyRecordId,
      modelId = modelId,
      outcome = outcome,
      failure = failure,
      startedAtEpochMs = startedAtMs,
      durationMs = ((clock.nanoTime() - startedNano) / 1_000_000L).coerceAtLeast(0L),
    )

  private data class ModelsPage(
    val models: List<DiscoveredModel>,
    val hasMore: Boolean,
    val lastId: String?,
  )

  companion object {
    const val DEFAULT_BASE_URL: String = "https://api.anthropic.com/v1"
    const val ANTHROPIC_VERSION: String = "2023-06-01"
    const val PAGE_LIMIT: Int = 1000
    const val MAX_PAGES: Int = 20
    private const val PROBE_PROMPT: String = "Reply with exactly OK."
    private const val PROBE_MAX_TOKENS: Int = 32
    private const val DEFAULT_MAX_TOKENS: Int = 4096
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
