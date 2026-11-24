package com.example.data.remote.provider

import com.example.data.remote.anthropic.AnthropicProviderAdapter
import com.example.data.remote.gemini.GeminiProviderAdapter
import com.example.data.remote.openai.OpenAiProviderAdapter

interface ProviderRegistry {
  fun adapterFor(providerId: ProviderId): ProviderAdapter

  fun supportedProviders(): Set<ProviderId>
}

class DefaultProviderRegistry(
  adapters: List<ProviderAdapter>,
) : ProviderRegistry {

  constructor(
    geminiAdapter: GeminiProviderAdapter,
    openAiAdapter: OpenAiProviderAdapter,
    anthropicAdapter: AnthropicProviderAdapter,
  ) : this(listOf(geminiAdapter, openAiAdapter, anthropicAdapter))

  private val adaptersById: Map<ProviderId, ProviderAdapter> = adapters.associateBy { it.providerId }

  init {
    require(adapters.size == adaptersById.size) {
      "Duplicate ProviderAdapter registration for providerId"
    }
    val missing = ProviderId.entries.toSet() - adaptersById.keys
    require(missing.isEmpty()) {
      "Missing ProviderAdapter registrations for: $missing"
    }
  }

  override fun adapterFor(providerId: ProviderId): ProviderAdapter =
    adaptersById[providerId]
      ?: throw IllegalArgumentException("No ProviderAdapter registered for $providerId")

  override fun supportedProviders(): Set<ProviderId> = adaptersById.keys
}
