package com.example.provider

import com.example.data.remote.anthropic.AnthropicProviderAdapter
import com.example.data.remote.gemini.GeminiProviderAdapter
import com.example.data.remote.openai.OpenAiProviderAdapter
import com.example.data.remote.provider.DefaultProviderRegistry
import com.example.data.remote.provider.ProviderId
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class ProviderRegistryTest {

  @Test
  fun resolvesAllThreeProvidersAndNeverIncludesOtherAdapters() {
    val http = OkHttpClient()
    val gemini = GeminiProviderAdapter(http)
    val openAi = OpenAiProviderAdapter(http)
    val anthropic = AnthropicProviderAdapter(http)

    val registry = DefaultProviderRegistry(gemini, openAi, anthropic)

    assertEquals(
      setOf(ProviderId.GEMINI, ProviderId.OPENAI, ProviderId.ANTHROPIC),
      registry.supportedProviders(),
    )
    assertSame(gemini, registry.adapterFor(ProviderId.GEMINI))
    assertSame(openAi, registry.adapterFor(ProviderId.OPENAI))
    assertSame(anthropic, registry.adapterFor(ProviderId.ANTHROPIC))
  }

  @Test
  fun rejectsMissingOrDuplicateProviderRegistrations() {
    val http = OkHttpClient()
    val gemini = GeminiProviderAdapter(http)
    val openAi = OpenAiProviderAdapter(http)

    assertThrows(IllegalArgumentException::class.java) {
      DefaultProviderRegistry(listOf(gemini, openAi))
    }

    assertThrows(IllegalArgumentException::class.java) {
      DefaultProviderRegistry(listOf(gemini, gemini, openAi, AnthropicProviderAdapter(http)))
    }
  }
}
