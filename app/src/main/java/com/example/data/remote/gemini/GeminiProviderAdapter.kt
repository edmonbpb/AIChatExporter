package com.example.data.remote.gemini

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
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class GeminiProviderAdapter(
  private val httpClient: OkHttpClient = defaultHttpClient(),
  private val clock: Clock = SystemClock,
) : ProviderAdapter {

  override val providerId: ProviderId = ProviderId.GEMINI

  override suspend fun listModels(key: ProviderKey): OperationResult<List<DiscoveredModel>> {
    val models = mutableListOf<DiscoveredModel>()
    val attempts = mutableListOf<AttemptRecord>()
    val seenTokens = mutableSetOf<String>()
    var pageToken: String? = null
    var pageCount = 0

    while (pageCount < MAX_LIST_PAGES && models.size < MAX_DISCOVERED_MODELS) {
      pageCount++
      val request = buildListModelsRequest(key.secret(), pageToken)
      val startedAtEpochMs = clock.nowEpochMs()
      val startNano = clock.nanoTime()

      val response =
        try {
          ProviderHttp.execute(httpClient.newCall(request))
        } catch (ce: CancellationException) {
          throw ce
        } catch (_: IOException) {
          val failure = ProviderFailure(kind = ErrorKind.NETWORK, retryable = true)
          attempts.add(
            attemptRecord(
              operationKind = OperationKind.LIST_MODELS,
              key = key,
              modelId = null,
              outcome = AttemptOutcome.FAILURE,
              failure = failure,
              startedAtEpochMs = startedAtEpochMs,
              startNano = startNano,
            )
          )
          return OperationResult(
            outcome = OperationOutcome.FAILURE,
            failure = failure,
            attempts = attempts,
          )
        }

      if (response.code !in 200..299) {
        val failure =
          ProviderErrors.parse(ProviderId.GEMINI, response, clock.nowEpochMs())
            ?: ProviderFailure(
              kind = ErrorKind.UNKNOWN,
              httpStatus = response.code,
              retryable = false,
            )
        attempts.add(
          attemptRecord(
            operationKind = OperationKind.LIST_MODELS,
            key = key,
            modelId = null,
            outcome = AttemptOutcome.FAILURE,
            failure = failure,
            startedAtEpochMs = startedAtEpochMs,
            startNano = startNano,
          )
        )
        return OperationResult(
          outcome = OperationOutcome.FAILURE,
          failure = failure,
          attempts = attempts,
        )
      }

      val parsedPage =
        try {
          parseModelsPage(response.body)
        } catch (_: JSONException) {
          val failure =
            ProviderFailure(
              kind = ErrorKind.INVALID_RESPONSE,
              httpStatus = response.code,
              retryable = false,
            )
          attempts.add(
            attemptRecord(
              operationKind = OperationKind.LIST_MODELS,
              key = key,
              modelId = null,
              outcome = AttemptOutcome.FAILURE,
              failure = failure,
              startedAtEpochMs = startedAtEpochMs,
              startNano = startNano,
            )
          )
          return OperationResult(
            outcome = OperationOutcome.FAILURE,
            failure = failure,
            attempts = attempts,
          )
        }

      attempts.add(
        attemptRecord(
          operationKind = OperationKind.LIST_MODELS,
          key = key,
          modelId = null,
          outcome = AttemptOutcome.SUCCESS,
          failure = null,
          startedAtEpochMs = startedAtEpochMs,
          startNano = startNano,
        )
      )

      val remaining = MAX_DISCOVERED_MODELS - models.size
      if (remaining > 0) {
        models.addAll(parsedPage.models.take(remaining))
      }

      val nextToken = parsedPage.nextPageToken
      if (
        nextToken.isNullOrEmpty() ||
          pageCount >= MAX_LIST_PAGES ||
          models.size >= MAX_DISCOVERED_MODELS ||
          !seenTokens.add(nextToken)
      ) {
        break
      }
      pageToken = nextToken
    }

    return OperationResult(
      outcome = OperationOutcome.SUCCESS,
      value = models,
      attempts = attempts,
    )
  }

  override suspend fun probeModel(
    key: ProviderKey,
    modelId: String,
  ): OperationResult<ProbeResponse> {
    val body =
      JSONObject().apply {
        put(
          "contents",
          JSONArray().put(
            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", PROBE_PROMPT)))
          ),
        )
        put(
          "generationConfig",
          JSONObject().apply {
            put("maxOutputTokens", PROBE_MAX_OUTPUT_TOKENS)
            put("temperature", PROBE_TEMPERATURE)
          },
        )
      }
    return executeGenerateContent(
      key = key,
      modelId = modelId,
      jsonBody = body,
      operationKind = OperationKind.PROBE_MODEL,
    )
  }

  override suspend fun generate(
    key: ProviderKey,
    modelId: String,
    request: GenerationRequest,
  ): OperationResult<String> {
    val body =
      JSONObject().apply {
        put(
          "contents",
          JSONArray().put(
            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", request.prompt)))
          ),
        )
        if (!request.systemPrompt.isNullOrBlank()) {
          put(
            "systemInstruction",
            JSONObject().put(
              "parts",
              JSONArray().put(JSONObject().put("text", request.systemPrompt)),
            ),
          )
        }
        if (request.maxOutputTokens != null || request.temperature != null) {
          put(
            "generationConfig",
            JSONObject().apply {
              request.maxOutputTokens?.let { put("maxOutputTokens", it) }
              request.temperature?.let { put("temperature", it) }
            },
          )
        }
      }

    val result =
      executeGenerateContent(
        key = key,
        modelId = modelId,
        jsonBody = body,
        operationKind = request.operationKind,
      )
    return OperationResult(
      outcome = result.outcome,
      value = result.value?.text,
      failure = result.failure,
      attempts = result.attempts,
      provenance = result.provenance,
    )
  }

  private suspend fun executeGenerateContent(
    key: ProviderKey,
    modelId: String,
    jsonBody: JSONObject,
    operationKind: OperationKind,
  ): OperationResult<ProbeResponse> {
    val request = generateContentRequest(modelId, key.secret(), jsonBody)
    val startedAtEpochMs = clock.nowEpochMs()
    val startNano = clock.nanoTime()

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
          attempts =
            listOf(
              attemptRecord(
                operationKind = operationKind,
                key = key,
                modelId = modelId,
                outcome = AttemptOutcome.FAILURE,
                failure = failure,
                startedAtEpochMs = startedAtEpochMs,
                startNano = startNano,
              )
            ),
          provenance = ModelProvenance(ProviderId.GEMINI, key.keyRecordId, modelId),
        )
      }

    if (response.code !in 200..299) {
      val failure =
        ProviderErrors.parse(ProviderId.GEMINI, response, clock.nowEpochMs())
          ?: ProviderFailure(
            kind = ErrorKind.UNKNOWN,
            httpStatus = response.code,
            retryable = false,
          )
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = failure,
        attempts =
          listOf(
            attemptRecord(
              operationKind = operationKind,
              key = key,
              modelId = modelId,
              outcome = AttemptOutcome.FAILURE,
              failure = failure,
              startedAtEpochMs = startedAtEpochMs,
              startNano = startNano,
            )
          ),
        provenance = ModelProvenance(ProviderId.GEMINI, key.keyRecordId, modelId),
      )
    }

    val responseJson =
      try {
        JSONObject(response.body)
      } catch (_: JSONException) {
        val failure =
          ProviderFailure(
            kind = ErrorKind.INVALID_RESPONSE,
            httpStatus = response.code,
            retryable = false,
          )
        return OperationResult(
          outcome = OperationOutcome.FAILURE,
          failure = failure,
          attempts =
            listOf(
              attemptRecord(
                operationKind = operationKind,
                key = key,
                modelId = modelId,
                outcome = AttemptOutcome.FAILURE,
                failure = failure,
                startedAtEpochMs = startedAtEpochMs,
                startNano = startNano,
              )
            ),
          provenance = ModelProvenance(ProviderId.GEMINI, key.keyRecordId, modelId),
        )
      }

    val text = extractConcatenatedText(responseJson)
    if (text.isBlank()) {
      val failure =
        ProviderFailure(
          kind = ErrorKind.INVALID_RESPONSE,
          httpStatus = response.code,
          retryable = false,
        )
      return OperationResult(
        outcome = OperationOutcome.FAILURE,
        failure = failure,
        attempts =
          listOf(
            attemptRecord(
              operationKind = operationKind,
              key = key,
              modelId = modelId,
              outcome = AttemptOutcome.FAILURE,
              failure = failure,
              startedAtEpochMs = startedAtEpochMs,
              startNano = startNano,
            )
          ),
        provenance = ModelProvenance(ProviderId.GEMINI, key.keyRecordId, modelId),
      )
    }

    val servedModel = servedModelOf(responseJson, modelId)
    return OperationResult(
      outcome = OperationOutcome.SUCCESS,
      value = ProbeResponse(text = text, servedModel = servedModel),
      attempts =
        listOf(
          attemptRecord(
            operationKind = operationKind,
            key = key,
            modelId = modelId,
            outcome = AttemptOutcome.SUCCESS,
            failure = null,
            startedAtEpochMs = startedAtEpochMs,
            startNano = startNano,
          )
        ),
      provenance =
        ModelProvenance(
          providerId = ProviderId.GEMINI,
          keyRecordId = key.keyRecordId,
          requestedModelId = modelId,
          servedModelId = servedModel,
        ),
    )
  }

  private fun buildListModelsRequest(apiKey: String, pageToken: String?): Request {
    val urlBuilder =
      MODELS_ENDPOINT.toHttpUrl().newBuilder().addQueryParameter("pageSize", LIST_PAGE_SIZE.toString())
    if (!pageToken.isNullOrEmpty()) {
      urlBuilder.addQueryParameter("pageToken", pageToken)
    }
    return Request.Builder()
      .url(urlBuilder.build())
      .header("x-goog-api-key", apiKey)
      .get()
      .build()
  }

  private fun parseModelsPage(body: String): ModelsPage {
    val root = JSONObject(body)
    val modelsArray = root.optJSONArray("models")
    val discovered = mutableListOf<DiscoveredModel>()
    if (modelsArray != null) {
      for (i in 0 until modelsArray.length()) {
        val obj = modelsArray.optJSONObject(i) ?: continue
        val rawName = if (obj.isNull("name")) "" else obj.optString("name", "").trim()
        val modelId = rawName.removePrefix("models/").trim()
        if (modelId.isEmpty()) continue

        val displayName =
          if (obj.isNull("displayName")) null
          else obj.optString("displayName", "").trim().takeIf { it.isNotEmpty() }
        val inputTokenLimit =
          if (obj.has("inputTokenLimit") && !obj.isNull("inputTokenLimit")) {
            obj.optInt("inputTokenLimit")
          } else {
            null
          }
        val outputTokenLimit =
          if (obj.has("outputTokenLimit") && !obj.isNull("outputTokenLimit")) {
            obj.optInt("outputTokenLimit")
          } else {
            null
          }
        val methods = obj.optJSONArray("supportedGenerationMethods")
        val supportsGenerate = containsMethod(methods, "generateContent")

        discovered.add(
          DiscoveredModel(
            providerId = ProviderId.GEMINI,
            modelId = modelId,
            displayName = displayName,
            pricingClass = PricingClass.UNKNOWN,
            lifecycle = ModelLifecycle.UNKNOWN,
            capabilitySource = CapabilitySource.PROVIDER,
            supportsGenerate = supportsGenerate,
            inputTokenLimit = inputTokenLimit,
            outputTokenLimit = outputTokenLimit,
          )
        )
      }
    }
    val nextPageToken =
      if (root.isNull("nextPageToken")) null
      else root.optString("nextPageToken", "").trim().takeIf { it.isNotEmpty() }
    return ModelsPage(models = discovered, nextPageToken = nextPageToken)
  }

  private fun containsMethod(methods: JSONArray?, target: String): Boolean {
    if (methods == null) return false
    for (i in 0 until methods.length()) {
      if (!methods.isNull(i) && methods.optString(i, "") == target) {
        return true
      }
    }
    return false
  }

  private fun extractConcatenatedText(responseJson: JSONObject): String {
    val parts =
      responseJson
        .optJSONArray("candidates")
        ?.optJSONObject(0)
        ?.optJSONObject("content")
        ?.optJSONArray("parts") ?: return ""
    return buildString {
      for (i in 0 until parts.length()) {
        val part = parts.optJSONObject(i) ?: continue
        if (!part.isNull("text")) {
          val text = part.optString("text", "")
          if (text.isNotEmpty()) {
            append(text)
          }
        }
      }
    }
  }

  private fun attemptRecord(
    operationKind: OperationKind,
    key: ProviderKey,
    modelId: String?,
    outcome: AttemptOutcome,
    failure: ProviderFailure?,
    startedAtEpochMs: Long,
    startNano: Long,
  ): AttemptRecord {
    val durationMs = TimeUnit.NANOSECONDS.toMillis((clock.nanoTime() - startNano).coerceAtLeast(0L))
    return AttemptRecord(
      operationKind = operationKind,
      providerId = ProviderId.GEMINI,
      keyRecordId = key.keyRecordId,
      modelId = modelId,
      outcome = outcome,
      failure = failure,
      startedAtEpochMs = startedAtEpochMs,
      durationMs = durationMs,
    )
  }

  private data class ModelsPage(
    val models: List<DiscoveredModel>,
    val nextPageToken: String?,
  )

  companion object {
    private const val MODELS_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val LIST_PAGE_SIZE = 1000
    internal const val MAX_LIST_PAGES = 20
    internal const val MAX_DISCOVERED_MODELS = 10_000
    internal const val PROBE_PROMPT = "Reply with exactly OK."
    internal const val PROBE_MAX_OUTPUT_TOKENS = 32
    internal const val PROBE_TEMPERATURE = 0.0

    private fun defaultHttpClient(): OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(45, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()
  }
}
