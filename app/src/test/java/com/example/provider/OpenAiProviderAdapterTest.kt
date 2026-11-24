package com.example.provider

import com.example.data.remote.openai.OpenAiProviderAdapter
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ErrorKind
import com.example.data.remote.provider.GenerationRequest
import com.example.data.remote.provider.ModelLifecycle
import com.example.data.remote.provider.OperationOutcome
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import com.example.data.remote.provider.ResetKind
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiProviderAdapterTest {

  private val fixedClock =
    object : Clock {
      override fun nowEpochMs(): Long = 1_700_000_000_000L

      override fun nanoTime(): Long = 1_000_000L
    }

  private fun testKey(secret: String = "sk-openai-test-secret"): ProviderKey =
    ProviderKey.forTest(
      keyRecordId = "openai-key-1",
      providerId = ProviderId.OPENAI,
      origin = CredentialOrigin.USER,
      secretValue = secret,
    )

  @Test
  fun listModelsMakesSingleGetWithBearerHeaderAndAppliesTextFamilyPolicy() = runBlocking {
    val callCount = AtomicInteger(0)
    var capturedUrl = ""
    var capturedAuth = ""
    var capturedMethod = ""

    val bodyJson =
      """
      {
        "object": "list",
        "data": [
          {"id": "gpt-4o"},
          {"id": "chatgpt-4o-latest"},
          {"id": "chat-latest"},
          {"id": "o1-mini"},
          {"id": "o3"},
          {"id": "o4-mini"},
          {"id": "gpt-image-1"},
          {"id": "gpt-audio-preview"},
          {"id": "gpt-realtime-preview"},
          {"id": "gpt-live-preview"},
          {"id": "gpt-transcribe-1"},
          {"id": "gpt-4o-mini-transcribe"},
          {"id": "text-embedding-3-small"},
          {"id": "custom-embedding-v1"},
          {"id": "omni-moderation-latest"},
          {"id": "whisper-1"},
          {"id": "tts-1"},
          {"id": "gpt-4o-shutdown", "shutdown_date": "2026-01-01"},
          {"id": "dall-e-3"}
        ]
      }
      """.trimIndent()

    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        callCount.incrementAndGet()
        capturedMethod = req.method
        capturedUrl = req.url.toString()
        capturedAuth = req.header("Authorization").orEmpty()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(bodyJson.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = OpenAiProviderAdapter(httpClient = client, clock = fixedClock)
    val result = adapter.listModels(testKey())

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals(1, callCount.get())
    assertEquals("GET", capturedMethod)
    assertEquals("https://api.openai.com/v1/models", capturedUrl)
    assertEquals("Bearer sk-openai-test-secret", capturedAuth)

    val models = result.value!!
    assertEquals(19, models.size)
    val byId = models.associateBy { it.modelId }

    val allowed = listOf("gpt-4o", "chatgpt-4o-latest", "chat-latest", "o1-mini", "o3", "o4-mini")
    for (id in allowed) {
      assertTrue("$id should be a text candidate", byId.getValue(id).supportsGenerate)
      assertEquals(ModelLifecycle.ACTIVE, byId.getValue(id).lifecycle)
    }

    val excluded =
      listOf(
        "gpt-image-1",
        "gpt-audio-preview",
        "gpt-realtime-preview",
        "gpt-live-preview",
        "gpt-transcribe-1",
        "gpt-4o-mini-transcribe",
        "text-embedding-3-small",
        "custom-embedding-v1",
        "omni-moderation-latest",
        "whisper-1",
        "tts-1",
        "gpt-4o-shutdown",
        "dall-e-3",
      )
    for (id in excluded) {
      assertFalse("$id should NOT be a text candidate", byId.getValue(id).supportsGenerate)
    }
    assertEquals(ModelLifecycle.DEPRECATED, byId.getValue("gpt-4o-shutdown").lifecycle)
    assertEquals("unknown_family", OpenAiProviderAdapter.classifyModel("dall-e-3").exclusionReason)
    assertEquals("shutdown_date", OpenAiProviderAdapter.classifyModel("gpt-4o-shutdown", "2026-01-01").exclusionReason)
    assertNull(OpenAiProviderAdapter.classifyModel("gpt-4o").exclusionReason)
  }

  @Test
  fun probeModelUsesMaxCompletionTokensWithoutTemperatureAndPreservesServedModel() = runBlocking {
    var capturedBody = ""
    var capturedUrl = ""

    val responseJson =
      """
      {
        "id": "chatcmpl-123",
        "model": "gpt-4o-2024-11-20",
        "choices": [
          {"index": 0, "message": {"role": "assistant", "content": "OK"}}
        ]
      }
      """.trimIndent()

    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        capturedUrl = req.url.toString()
        val buffer = Buffer()
        req.body!!.writeTo(buffer)
        capturedBody = buffer.readUtf8()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(responseJson.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = OpenAiProviderAdapter(httpClient = client, clock = fixedClock)
    val result = adapter.probeModel(testKey(), "gpt-4o")

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals("https://api.openai.com/v1/chat/completions", capturedUrl)
    val sent = JSONObject(capturedBody)
    assertEquals("gpt-4o", sent.getString("model"))
    assertEquals(32, sent.getInt("max_completion_tokens"))
    assertFalse("Probe must not set temperature", sent.has("temperature"))
    assertFalse(sent.has("max_tokens"))

    assertEquals("OK", result.value!!.text)
    assertEquals("gpt-4o-2024-11-20", result.value!!.servedModel)
    assertEquals("gpt-4o-2024-11-20", result.provenance!!.servedModelId)
  }

  @Test
  fun probeModelUsesLegacyMaxTokensOnlyForExplicitLegacyFamily() = runBlocking {
    var capturedBody = ""
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        val buffer = Buffer()
        req.body!!.writeTo(buffer)
        capturedBody = buffer.readUtf8()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody("""{"model":"gpt-3.5-turbo-0125","choices":[{"message":{"content":"OK"}}]}""".toByteArray()),
        )
      }

    val adapter = OpenAiProviderAdapter(httpClient = client, clock = fixedClock)
    val result = adapter.probeModel(testKey(), "gpt-3.5-turbo")

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    val sent = JSONObject(capturedBody)
    assertEquals(32, sent.getInt("max_tokens"))
    assertFalse(sent.has("max_completion_tokens"))
  }

  @Test
  fun probeModelMapsQuotaBillingAndRateLimitHeaders() = runBlocking {
    val quotaClient =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(
          request = req,
          code = 429,
          body = TrackingResponseBody("""{"error":{"code":"insufficient_quota","type":"insufficient_quota"}}""".toByteArray()),
        )
      }
    val quotaResult = OpenAiProviderAdapter(quotaClient, fixedClock).probeModel(testKey(), "gpt-4o")
    assertEquals(OperationOutcome.FAILURE, quotaResult.outcome)
    assertEquals(ErrorKind.QUOTA_KEY_WIDE, quotaResult.failure!!.kind)
    assertFalse(quotaResult.failure!!.retryable)
    assertTrue(quotaResult.failure!!.userActionRequired)

    val billingClient =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(
          request = req,
          code = 429,
          body = TrackingResponseBody("""{"error":{"code":"billing_hard_limit_reached"}}""".toByteArray()),
        )
      }
    val billingResult = OpenAiProviderAdapter(billingClient, fixedClock).probeModel(testKey(), "gpt-4o")
    assertEquals(ErrorKind.BILLING, billingResult.failure!!.kind)
    assertFalse(billingResult.failure!!.retryable)
    assertTrue(billingResult.failure!!.userActionRequired)

    val durationClient =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(
          request = req,
          code = 429,
          headers = Headers.headersOf("x-ratelimit-reset-requests", "6m0s", "x-ratelimit-reset-tokens", "1s"),
          body = TrackingResponseBody("""{"error":{"type":"rate_limit_exceeded"}}""".toByteArray()),
        )
      }
    val durationResult = OpenAiProviderAdapter(durationClient, fixedClock).probeModel(testKey(), "gpt-4o")
    assertEquals(ErrorKind.RATE_LIMIT, durationResult.failure!!.kind)
    assertTrue(durationResult.failure!!.retryable)
    assertNotNull(durationResult.failure!!.quota)
    assertEquals(ResetKind.DURATION, durationResult.failure!!.quota!!.reset.kind)
    assertEquals(360_000L, durationResult.failure!!.quota!!.reset.retryAfterMs)

    val retryAfterClient =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(
          request = req,
          code = 429,
          headers = Headers.headersOf("Retry-After", "45"),
          body = TrackingResponseBody("""{"error":{"type":"rate_limit_exceeded"}}""".toByteArray()),
        )
      }
    val retryAfterResult = OpenAiProviderAdapter(retryAfterClient, fixedClock).probeModel(testKey(), "gpt-4o")
    assertEquals(ResetKind.RETRY_AFTER, retryAfterResult.failure!!.quota!!.reset.kind)
    assertEquals(45_000L, retryAfterResult.failure!!.quota!!.reset.retryAfterMs)
  }

  @Test
  fun generateSendsSystemPromptAndOptionsAndPreservesServedModel() = runBlocking {
    var capturedBody = ""
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        val buffer = Buffer()
        req.body!!.writeTo(buffer)
        capturedBody = buffer.readUtf8()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody("""{"model":"gpt-4o-served","choices":[{"message":{"content":"Hello world"}}]}""".toByteArray()),
        )
      }

    val adapter = OpenAiProviderAdapter(client, fixedClock)
    val result =
      adapter.generate(
        key = testKey(),
        modelId = "gpt-4o",
        request =
          GenerationRequest(
            prompt = "Say hi",
            systemPrompt = "Be concise",
            maxOutputTokens = 256,
            temperature = 0.2,
          ),
      )

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals("Hello world", result.value)
    assertEquals("gpt-4o-served", result.provenance!!.servedModelId)
    val sent = JSONObject(capturedBody)
    assertEquals(256, sent.getInt("max_completion_tokens"))
    assertEquals(0.2, sent.getDouble("temperature"), 0.0001)
    assertEquals(2, sent.getJSONArray("messages").length())
    assertEquals("system", sent.getJSONArray("messages").getJSONObject(0).getString("role"))
    assertEquals("user", sent.getJSONArray("messages").getJSONObject(1).getString("role"))
  }
}
