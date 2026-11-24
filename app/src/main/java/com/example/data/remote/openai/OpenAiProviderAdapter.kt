package com.example.data.remote.openai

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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class OpenAiModelClassification(
  val isTextCandidate: Boolean,
  val exclusionReason: String? = null,
)

class OpenAiProviderAdapter(
  private val httpClient: OkHttpClient,
  private val clock: Clock = SystemClock,
  private val baseUrl: String = DEFAULT_BASE_URL,
) : ProviderAdapter {

  override val providerId: ProviderId = ProviderId.OPENAI

  override suspend fun listModels(key: ProviderKey): OperationResult<List<DiscoveredModel>> {
    if (key.secret().isBlank()) {
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = ProviderFailure(kind = ErrorKind.NO_CREDENTIAL, retryable = false, userActionRequired = true),
      )
    }

    val startedAtMs = clock.nowEpochMs()
    val startedNano = clock.nanoTime()
    val request =
      Request.Builder()
        .url("${baseUrl.trimEnd('/')}/models")
        .header("Authorization", "Bearer ${key.secret()}")
        .get()
        .build()

    val response =
      try {
        ProviderHttp.execute(httpClient.newCall(request))
      } catch (ce: CancellationException) {
        throw ce
      } catch (_: IOException) {
        val failure = ProviderFailure(kind = ErrorKind.NETWORK, retryable = true)
        return OperationResult(
          outcome = OperationOutcome.FAILURE,
          failure = failure,
          attempts = listOf(attempt(OperationKind.LIST_MODELS, key, null, AttemptOutcome.FAILURE, failure, startedAtMs, startedNano)),
        )
      }

    val errorFailure = ProviderErrors.parse(ProviderId.OPENAI, response, clock.nowEpochMs())
    if (errorFailure != null) {
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = errorFailure,
        attempts = listOf(attempt(OperationKind.LIST_MODELS, key, null, AttemptOutcome.FAILURE, errorFailure, startedAtMs, startedNano)),
      )
    }

    val models =
      try {
        parseModelsResponse(response.body)
      } catch (_: JSONException) {
        val failure = ProviderFailure(kind = ErrorKind.INVALID_RESPONSE, httpStatus = response.code, retryable = false)
        return OperationResult(
          outcome = OperationOutcome.FAILURE,
          failure = failure,
          attempts = listOf(attempt(OperationKind.LIST_MODELS, key, null, AttemptOutcome.FAILURE, failure, startedAtMs, startedNano)),
        )
      }

    return OperationResult(
      outcome = OperationOutcome.SUCCESS,
      value = models,
      attempts = listOf(attempt(OperationKind.LIST_MODELS, key, null, AttemptOutcome.SUCCESS, null, startedAtMs, startedNano)),
    )
  }

  override suspend fun probeModel(key: ProviderKey, modelId: String): OperationResult<ProbeResponse> {
    val result =
      executeChatCompletion(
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
      executeChatCompletion(
        key = key,
        modelId = modelId,
        prompt = request.prompt,
        systemPrompt = request.systemPrompt,
        maxOutputTokens = request.maxOutputTokens,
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

  private suspend fun executeChatCompletion(
    key: ProviderKey,
    modelId: String,
    prompt: String,
    systemPrompt: String?,
    maxOutputTokens: Int?,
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

    val messages = JSONArray()
    if (!systemPrompt.isNullOrBlank()) {
      messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
    }
    messages.put(JSONObject().put("role", "user").put("content", prompt))

    val payload = JSONObject().put("model", modelId).put("messages", messages)
    if (maxOutputTokens != null) {
      val tokenField = if (isLegacyMaxTokensModel(modelId)) "max_tokens" else "max_completion_tokens"
      payload.put(tokenField, maxOutputTokens)
    }
    if (temperature != null) {
      payload.put("temperature", temperature)
    }

    val httpRequest =
      Request.Builder()
        .url("${baseUrl.trimEnd('/')}/chat/completions")
        .header("Authorization", "Bearer ${key.secret()}")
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

    val errorFailure = ProviderErrors.parse(ProviderId.OPENAI, response, clock.nowEpochMs())
    if (errorFailure != null) {
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = errorFailure,
        attempts = listOf(attempt(operationKind, key, modelId, AttemptOutcome.FAILURE, errorFailure, startedAtMs, startedNano)),
      )
    }

    val parsed =
      try {
        parseChatCompletionResponse(response.body, modelId)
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

    val (text, servedModel) = parsed
    return OperationResult(
      outcome = OperationOutcome.SUCCESS,
      value = parsed,
      attempts = listOf(attempt(operationKind, key, modelId, AttemptOutcome.SUCCESS, null, startedAtMs, startedNano)),
      provenance =
        ModelProvenance(
          providerId = ProviderId.OPENAI,
          keyRecordId = key.keyRecordId,
          requestedModelId = modelId,
          servedModelId = servedModel,
          pricingClass = PricingClass.PAID,
          capabilitySource = CapabilitySource.POLICY,
        ),
    )
  }

  private fun parseModelsResponse(body: String): List<DiscoveredModel> {
    val root = JSONObject(body)
    val data = root.getJSONArray("data")
    val models = ArrayList<DiscoveredModel>(data.length())
    for (i in 0 until data.length()) {
      val item = data.optJSONObject(i) ?: continue
      val id = item.optString("id").trim()
      if (id.isEmpty()) continue
      val shutdownDate =
        if (item.has("shutdown_date") && !item.isNull("shutdown_date")) {
          item.optString("shutdown_date").takeIf { it.isNotBlank() && it != "null" }
        } else {
          null
        }
      val classification = classifyModel(id, shutdownDate)
      val lifecycle =
        if (shutdownDate != null) {
          ModelLifecycle.DEPRECATED
        } else {
          ModelLifecycle.ACTIVE
        }
      models.add(
        DiscoveredModel(
          providerId = ProviderId.OPENAI,
          modelId = id,
          displayName = id,
          pricingClass = PricingClass.PAID,
          lifecycle = lifecycle,
          capabilitySource = CapabilitySource.POLICY,
          supportsGenerate = classification.isTextCandidate,
        )
      )
    }
    return models
  }

  private fun parseChatCompletionResponse(body: String, requestedModelId: String): Pair<String, String>? {
    val root = JSONObject(body)
    val choices = root.optJSONArray("choices") ?: return null
    if (choices.length() == 0) return null
    val firstChoice = choices.optJSONObject(0) ?: return null
    val message = firstChoice.optJSONObject("message") ?: return null
    if (message.isNull("content")) return null
    val content = message.optString("content")
    if (content.isBlank()) return null
    val servedModel = root.optString("model").takeIf { it.isNotBlank() } ?: requestedModelId
    return content to servedModel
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
      providerId = ProviderId.OPENAI,
      keyRecordId = key.keyRecordId,
      modelId = modelId,
      outcome = outcome,
      failure = failure,
      startedAtEpochMs = startedAtMs,
      durationMs = ((clock.nanoTime() - startedNano) / 1_000_000L).coerceAtLeast(0L),
    )

  companion object {
    const val DEFAULT_BASE_URL: String = "https://api.openai.com/v1"
    private const val PROBE_PROMPT: String = "Reply with exactly OK."
    private const val PROBE_MAX_TOKENS: Int = 32
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    fun classifyModel(modelId: String, shutdownDate: String? = null): OpenAiModelClassification {
      if (!shutdownDate.isNullOrBlank()) {
        return OpenAiModelClassification(isTextCandidate = false, exclusionReason = "shutdown_date")
      }
      val id = modelId.lowercase(Locale.US)
      val isExcluded =
        id.startsWith("gpt-image-") ||
          id.startsWith("gpt-audio-") ||
          id.startsWith("gpt-realtime-") ||
          id.startsWith("gpt-live-") ||
          id.startsWith("gpt-transcribe") ||
          id.contains("-transcribe") ||
          id.startsWith("text-embedding-") ||
          id.contains("-embedding-") ||
          id.startsWith("omni-moderation-") ||
          id.startsWith("whisper") ||
          id.startsWith("tts-")
      if (isExcluded) {
        return OpenAiModelClassification(isTextCandidate = false, exclusionReason = "excluded_family")
      }

      val isAllowed =
        id.startsWith("gpt-") ||
          id.startsWith("chatgpt-") ||
          id == "chat-latest" ||
          id.startsWith("o1") ||
          id.startsWith("o3") ||
          id.startsWith("o4")
      if (isAllowed) {
        return OpenAiModelClassification(isTextCandidate = true, exclusionReason = null)
      }

      return OpenAiModelClassification(isTextCandidate = false, exclusionReason = "unknown_family")
    }

    internal fun isLegacyMaxTokensModel(modelId: String): Boolean {
      val id = modelId.lowercase(Locale.US)
      return id.startsWith("gpt-3.5-")
    }
  }
}
