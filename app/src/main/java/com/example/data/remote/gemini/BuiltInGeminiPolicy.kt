package com.example.data.remote.gemini

import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ProviderKey

object BuiltInGeminiPolicy {
  const val RESERVED_KEY_RECORD_ID: String = "builtin:gemini"

  val COMPATIBILITY_MODEL_ORDER: List<String> =
    listOf(
      "gemini-3.6-flash",
      "gemini-3.8-flash",
      "gemini-3.5-flash-lite",
      "gemini-3.1-flash-lite",
    )

  fun isBuiltInKeyRecordId(keyRecordId: String?): Boolean =
    keyRecordId == RESERVED_KEY_RECORD_ID

  fun isBuiltInKey(key: ProviderKey): Boolean =
    key.origin == CredentialOrigin.BUILD_TIME || isBuiltInKeyRecordId(key.keyRecordId)

  fun allowsScanning(keyRecordId: String?): Boolean = !isBuiltInKeyRecordId(keyRecordId)

  fun allowsScanning(key: ProviderKey): Boolean = !isBuiltInKey(key)

  fun allowsProbing(key: ProviderKey): Boolean = !isBuiltInKey(key)

  fun allowsRenderingInKeyList(keyRecordId: String?): Boolean = !isBuiltInKeyRecordId(keyRecordId)

  fun allowsRenderingInKeyList(key: ProviderKey): Boolean = !isBuiltInKey(key)

  fun shouldUseBuiltInFallback(
    hasEnabledUserGeminiKey: Boolean,
    buildTimeKey: String?,
  ): Boolean {
    if (hasEnabledUserGeminiKey) return false
    val trimmed = buildTimeKey?.trim().orEmpty()
    return trimmed.isNotEmpty() && trimmed != PLACEHOLDER_BUILD_KEY
  }

  fun candidateModels(hasEnabledUserGeminiKey: Boolean): List<String> =
    if (hasEnabledUserGeminiKey) emptyList() else COMPATIBILITY_MODEL_ORDER

  private const val PLACEHOLDER_BUILD_KEY = "MY_GEMINI_API_KEY"
}
