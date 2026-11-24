package com.example.provider

import com.example.data.remote.anthropic.AnthropicProviderAdapter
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
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicProviderAdapterTest {

  private val fixedClock =
    object : Clock {
      override fun nowEpochMs(): Long = 1_700_000_000_000L

      override fun nanoTime(): Long = 1_000_000L
    }

  private fun testKey(secret: String = "sk-ant-test-secret"): ProviderKey =
    ProviderKey.forTest(
      keyRecordId = "ant-key-1",
      providerId = ProviderId.ANTHROPIC,
      origin = CredentialOrigin.USER,
      secretValue = secret,
    )

  @Test
  fun listModelsUsesBearerAndAnthropicVersionPaginatesAndFiltersActiveTextModels() = runBlocking {
    val urls = mutableListOf<String>()
    val authHeaders = mutableListOf<String>()
    val versionHeaders = mutableListOf<String>()

    val page1 =
      """
      {
        "data": [
          {"id": "claude-sonnet-4-5", "display_name": "Claude Sonnet 4.5", "lifecycle": "active", "max_input_tokens": 200000, "max_tokens": 8192},
          {"id": "claude-old", "display_name": "Claude Old", "lifecycle": "deprecated", "max_input_tokens": 100000, "max_tokens": 4096}
        ],
        "has_more": true,
        "last_id": "cursor-1"
      }
      """.trimIndent()

    val page2 =
      """
      {
        "data": [
          {"id": "claude-retired", "lifecycle": "retired", "max_input_tokens": 100000, "max_tokens": 4096},
          {"id": "claude-zero-tokens", "lifecycle": "active", "max_input_tokens": 0, "max_tokens": 4096},
          {"id": "claude-haiku-4-5", "display_name": "Claude Haiku 4.5", "max_input_tokens": 200000, "max_tokens": 4096}
        ],
        "has_more": false,
        "last_id": "cursor-2"
      }
      """.trimIndent()

    val callIndex = AtomicInteger(0)
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        urls.add(req.url.toString())
        authHeaders.add(req.header("Authorization").orEmpty())
        versionHeaders.add(req.header("anthropic-version").orEmpty())
        val body = if (callIndex.getAndIncrement() == 0) page1 else page2
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body = TrackingResponseBody(body.toByteArray(Charsets.UTF_8)),
        )
      }

    val adapter = AnthropicProviderAdapter(client, fixedClock)
    val result = adapter.listModels(testKey())

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals(
      listOf(
        "https://api.anthropic.com/v1/models?limit=1000",
        "https://api.anthropic.com/v1/models?limit=1000&after_id=cursor-1",
      ),
      urls,
    )
    assertTrue(authHeaders.all { it == "Bearer sk-ant-test-secret" })
    assertTrue(versionHeaders.all { it == "2023-06-01" })

    val byId = result.value!!.associateBy { it.modelId }
    assertEquals(5, byId.size)
    assertTrue(byId.getValue("claude-sonnet-4-5").supportsGenerate)
    assertEquals(ModelLifecycle.ACTIVE, byId.getValue("claude-sonnet-4-5").lifecycle)
    assertTrue(byId.getValue("claude-haiku-4-5").supportsGenerate)
    assertFalse(byId.getValue("claude-old").supportsGenerate)
    assertFalse(byId.getValue("claude-retired").supportsGenerate)
    assertFalse(byId.getValue("claude-zero-tokens").supportsGenerate)
  }

  @Test
  fun listModelsStopsOnRepeatedCursor() = runBlocking {
    val calls = AtomicInteger(0)
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        val idx = calls.incrementAndGet()
        val body =
          """
          {
            "data": [{"id": "claude-m-$idx", "lifecycle": "active", "max_input_tokens": 1000, "max_tokens": 1000}],
            "has_more": true,
            "last_id": "same-cursor"
          }
          """.trimIndent()
        ScriptedProviderHttp.response(req, 200, body = TrackingResponseBody(body.toByteArray()))
      }

    val result = AnthropicProviderAdapter(client, fixedClock).listModels(testKey())
    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals(2, calls.get())
    assertEquals(2, result.value!!.size)
  }

  @Test
  fun listModelsStopsAtMax20Pages() = runBlocking {
    val calls = AtomicInteger(0)
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        val idx = calls.incrementAndGet()
        val body =
          """
          {
            "data": [{"id": "claude-m-$idx", "lifecycle": "active", "max_input_tokens": 1000, "max_tokens": 1000}],
            "has_more": true,
            "last_id": "cursor-$idx"
          }
          """.trimIndent()
        ScriptedProviderHttp.response(req, 200, body = TrackingResponseBody(body.toByteArray()))
      }

    val result = AnthropicProviderAdapter(client, fixedClock).listModels(testKey())
    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals(20, calls.get())
    assertEquals(20, result.value!!.size)
  }

  @Test
  fun probeModelConcatenatesTextBlocksWithoutTemperatureAndPreservesServedModel() = runBlocking {
    var capturedBody = ""
    var capturedUrl = ""

    val responseJson =
      """
      {
        "id": "msg_123",
        "model": "claude-sonnet-4-5-20250929",
        "content": [
          {"type": "thinking", "thinking": "hmm"},
          {"type": "text", "text": "O"},
          {"type": "text", "text": "K"}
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

    val result = AnthropicProviderAdapter(client, fixedClock).probeModel(testKey(), "claude-sonnet-4-5")

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals("https://api.anthropic.com/v1/messages", capturedUrl)
    val sent = JSONObject(capturedBody)
    assertEquals("claude-sonnet-4-5", sent.getString("model"))
    assertEquals(32, sent.getInt("max_tokens"))
    assertFalse("Probe must not set temperature", sent.has("temperature"))
    assertEquals("OK", result.value!!.text)
    assertEquals("claude-sonnet-4-5-20250929", result.value!!.servedModel)
    assertEquals("claude-sonnet-4-5-20250929", result.provenance!!.servedModelId)
  }

  @Test
  fun probeModelMapsSpendLimitAndRateLimitErrors() = runBlocking {
    val spendClient =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(
          request = req,
          code = 400,
          body =
            TrackingResponseBody(
              """{"error":{"type":"enforced_spend_limit_reached","message":"Regain access at 2026-12-01T00:00:00Z"}}"""
                .toByteArray()
            ),
        )
      }
    val spendResult = AnthropicProviderAdapter(spendClient, fixedClock).probeModel(testKey(), "claude-sonnet-4-5")
    assertEquals(OperationOutcome.FAILURE, spendResult.outcome)
    assertEquals(ErrorKind.SPEND_LIMIT, spendResult.failure!!.kind)
    assertFalse(spendResult.failure!!.retryable)
    assertTrue(spendResult.failure!!.userActionRequired)

    val rateClient =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(
          request = req,
          code = 429,
          headers = Headers.headersOf("anthropic-ratelimit-requests-reset", "2023-11-14T22:13:50Z"),
          body = TrackingResponseBody("""{"error":{"type":"rate_limit_error"}}""".toByteArray()),
        )
      }
    val rateResult = AnthropicProviderAdapter(rateClient, fixedClock).probeModel(testKey(), "claude-sonnet-4-5")
    assertEquals(ErrorKind.RATE_LIMIT, rateResult.failure!!.kind)
    assertTrue(rateResult.failure!!.retryable)
    assertEquals(ResetKind.RFC3339, rateResult.failure!!.quota!!.reset.kind)
  }

  @Test
  fun generateSendsSystemPromptAndOptionsAndConcatenatesTextBlocks() = runBlocking {
    var capturedBody = ""
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        val buffer = Buffer()
        req.body!!.writeTo(buffer)
        capturedBody = buffer.readUtf8()
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          body =
            TrackingResponseBody(
              """{"model":"claude-served","content":[{"type":"text","text":"Part 1 "},{"type":"text","text":"Part 2"}]}"""
                .toByteArray()
            ),
        )
      }

    val result =
      AnthropicProviderAdapter(client, fixedClock)
        .generate(
          key = testKey(),
          modelId = "claude-sonnet-4-5",
          request =
            GenerationRequest(
              prompt = "Hello",
              systemPrompt = "System instructions",
              maxOutputTokens = 512,
              temperature = 0.5,
            ),
        )

    assertEquals(OperationOutcome.SUCCESS, result.outcome)
    assertEquals("Part 1 Part 2", result.value)
    assertEquals("claude-served", result.provenance!!.servedModelId)
    val sent = JSONObject(capturedBody)
    assertEquals("System instructions", sent.getString("system"))
    assertEquals(512, sent.getInt("max_tokens"))
    assertEquals(0.5, sent.getDouble("temperature"), 0.0001)
  }
}
