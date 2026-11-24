package com.example.provider

import com.example.data.remote.gemini.GeminiProviderAdapter
import com.example.data.remote.provider.AttemptOutcome
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.OperationKind
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiProviderAdapterTest {

  private class FakeClock(
    private var epochMs: Long = 1_700_000_000_000L,
    private var nano: Long = 10_000_000L,
  ) : Clock {
    override fun nowEpochMs(): Long = epochMs

    override fun nanoTime(): Long {
      nano += 5_000_000L
      return nano
    }
  }

  private fun testKey(secret: String = "AIza-test-secret"): ProviderKey =
    ProviderKey.forTest(
      keyRecordId = "gemini-key-1",
      providerId = ProviderId.GEMINI,
      origin = CredentialOrigin.USER,
      secretValue = secret,
    )

  private fun readRequestBody(request: Request): JSONObject {
    val buffer = Buffer()
    request.body!!.writeTo(buffer)
    return JSONObject(buffer.readUtf8())
  }

  @Test
  fun listModelsFollowsPaginationStripsPrefixAndUsesHeaderAuth() = runBlocking {
    val seenUrls = mutableListOf<String>()
    val seenHeaders = mutableListOf<String?>()
    var callCount = 0

    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        callCount++
        seenUrls.add(req.url.toString())
        seenHeaders.add(req.header("x-goog-api-key"))
        val body =
          when (callCount) {
            1 ->
              """
              {
                "models": [
                  {
                    "name": "models/gemini-2.5-flash",
                    "displayName": "Gemini 2.5 Flash",
                    "inputTokenLimit": 1048576,
                    "outputTokenLimit": 65536,
                    "supportedGenerationMethods": ["generateContent", "countTokens"]
                  },
                  {
                    "name": "models/text-embedding-004",
                    "displayName": "Text Embedding 004",
                    "supportedGenerationMethods": ["embedContent"]
                  }
                ],
                "nextPageToken": "page-2"
              }
              """
                .trimIndent()
            else ->
              """
              {
                "models": [
                  {
                    "name": "models/gemini-3.6-flash",
                    "supportedGenerationMethods": ["generateContent"]
                  }
                ]
              }
              """
                .trimIndent()
          }
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(body.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = GeminiProviderAdapter(httpClient = client, clock = FakeClock())
    val result = adapter.listModels(testKey("secret-abc"))

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals(2, callCount)
    assertEquals(listOf("secret-abc", "secret-abc"), seenHeaders)
    assertTrue(seenUrls.all { !it.contains("secret-abc") && !it.contains("key=") })
    assertEquals(
      "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000",
      seenUrls[0],
    )
    assertEquals(
      "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000&pageToken=page-2",
      seenUrls[1],
    )

    val models = result.value!!
    assertEquals(3, models.size)
    assertEquals("gemini-2.5-flash", models[0].modelId)
    assertEquals("Gemini 2.5 Flash", models[0].displayName)
    assertEquals(1048576, models[0].inputTokenLimit)
    assertEquals(65536, models[0].outputTokenLimit)
    assertTrue(models[0].supportsGenerate)

    assertEquals("text-embedding-004", models[1].modelId)
    assertFalse(models[1].supportsGenerate)

    assertEquals("gemini-3.6-flash", models[2].modelId)
    assertTrue(models[2].supportsGenerate)
    assertEquals(2, result.attempts.size)
    assertTrue(result.attempts.all { it.outcome == AttemptOutcome.SUCCESS })
  }

  @Test
  fun listModelsStopsOnRepeatedPageToken() = runBlocking {
    var callCount = 0
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        callCount++
        val body =
          """
          {
            "models": [
              {
                "name": "models/gemini-model-$callCount",
                "supportedGenerationMethods": ["generateContent"]
              }
            ],
            "nextPageToken": "loop-token"
          }
          """
            .trimIndent()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(body.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = GeminiProviderAdapter(httpClient = client, clock = FakeClock())
    val result = adapter.listModels(testKey())

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals(2, callCount)
    assertEquals(listOf("gemini-model-1", "gemini-model-2"), result.value!!.map { it.modelId })
  }

  @Test
  fun listModelsCapsAtMaxPages() = runBlocking {
    var callCount = 0
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        callCount++
        val body =
          """
          {
            "models": [
              {
                "name": "models/gemini-p-$callCount",
                "supportedGenerationMethods": ["generateContent"]
              }
            ],
            "nextPageToken": "token-$callCount"
          }
          """
            .trimIndent()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(body.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = GeminiProviderAdapter(httpClient = client, clock = FakeClock())
    val result = adapter.listModels(testKey())

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals(GeminiProviderAdapter.MAX_LIST_PAGES, callCount)
    assertEquals(GeminiProviderAdapter.MAX_LIST_PAGES, result.value!!.size)
  }

  @Test
  fun probeModelSendsSyntheticPromptConcatenatesPartsAndPreservesServedModel() = runBlocking {
    var capturedUrl = ""
    var capturedApiKey: String? = null
    var capturedBody: JSONObject? = null

    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        capturedUrl = req.url.toString()
        capturedApiKey = req.header("x-goog-api-key")
        capturedBody = readRequestBody(req)
        val respJson =
          """
          {
            "modelVersion": "gemini-3.1-flash-lite",
            "candidates": [
              {
                "content": {
                  "parts": [
                    {"text": "O"},
                    {"text": "K."}
                  ]
                }
              }
            ]
          }
          """
            .trimIndent()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(respJson.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = GeminiProviderAdapter(httpClient = client, clock = FakeClock())
    val result = adapter.probeModel(testKey("probe-secret"), "gemini-3.1-flash-lite-preview")

    assertEquals(
      "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite-preview:generateContent",
      capturedUrl,
    )
    assertEquals("probe-secret", capturedApiKey)
    assertEquals(
      GeminiProviderAdapter.PROBE_PROMPT,
      capturedBody!!.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"),
    )
    val genConfig = capturedBody!!.getJSONObject("generationConfig")
    assertEquals(32, genConfig.getInt("maxOutputTokens"))
    assertEquals(0.0, genConfig.getDouble("temperature"), 0.0001)

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals("OK.", result.value!!.text)
    assertEquals("gemini-3.1-flash-lite", result.value!!.servedModel)
    assertEquals("gemini-3.1-flash-lite-preview", result.provenance!!.requestedModelId)
    assertEquals("gemini-3.1-flash-lite", result.provenance!!.servedModelId)
  }

  @Test
  fun probeModelFailsWithInvalidResponseWhenTextIsBlank() = runBlocking {
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        val respJson = """{"candidates":[{"content":{"parts":[{"text":"   "}]}}]}"""
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(respJson.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = GeminiProviderAdapter(httpClient = client, clock = FakeClock())
    val result = adapter.probeModel(testKey(), "gemini-3.6-flash")

    assertEquals(OperationOutcome.FAILURE, result.outcome)
    assertNull(result.value)
    assertEquals(ErrorKind.INVALID_RESPONSE, result.failure!!.kind)
  }

  @Test
  fun generateFallsBackToRequestedModelWhenModelVersionMissingAndMapsErrors() = runBlocking {
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        val respJson =
          """
          {
            "candidates": [
              {
                "content": {
                  "parts": [
                    {"text": "Hello "},
                    {"text": "World"}
                  ]
                }
              }
            ]
          }
          """
            .trimIndent()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(respJson.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = GeminiProviderAdapter(httpClient = client, clock = FakeClock())
    val result =
      adapter.generate(
        key = testKey(),
        modelId = "gemini-3.6-flash",
        request =
          GenerationRequest(
            prompt = "Hi",
            systemPrompt = "Be concise",
            maxOutputTokens = 128,
            temperature = 0.2,
          ),
      )

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals("Hello World", result.value)
    assertEquals("gemini-3.6-flash", result.provenance!!.servedModelId)
    assertEquals(OperationKind.GENERATE, result.attempts.single().operationKind)
  }

  @Test
  fun generateMapsHttp429ViaProviderErrors() = runBlocking {
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(
          request = req,
          code = 429,
          headers = Headers.headersOf("Retry-After", "12"),
          body =
            TrackingResponseBody(
              """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Rate limit"}}"""
                .toByteArray(Charsets.UTF_8)
            ),
        )
      }

    val adapter = GeminiProviderAdapter(httpClient = client, clock = FakeClock())
    val result = adapter.generate(testKey(), "gemini-3.6-flash", GenerationRequest(prompt = "Hi"))

    assertEquals(OperationOutcome.FAILURE, result.outcome)
    val failure = result.failure!!
    assertEquals(ErrorKind.RATE_LIMIT, failure.kind)
    assertEquals(429, failure.httpStatus)
    assertTrue(failure.retryable)
    assertNotNull(failure.quota)
    assertEquals(12_000L, failure.quota!!.reset.retryAfterMs)
  }

  @Test
  fun networkIoExceptionMapsToRetryableNetworkFailure() = runBlocking {
    val client =
      ScriptedProviderHttp.clientWithInterceptor { _, _ -> throw IOException("timeout") }

    val adapter = GeminiProviderAdapter(httpClient = client, clock = FakeClock())
    val result = adapter.listModels(testKey())

    assertEquals(OperationOutcome.FAILURE, result.outcome)
    assertEquals(ErrorKind.NETWORK, result.failure!!.kind)
    assertTrue(result.failure!!.retryable)
  }
}
