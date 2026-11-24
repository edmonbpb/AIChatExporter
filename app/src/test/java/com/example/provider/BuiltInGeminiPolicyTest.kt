package com.example.provider

import com.example.data.remote.gemini.BuiltInGeminiPolicy
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ProviderId
import com.example.data.remote.provider.ProviderKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInGeminiPolicyTest {

  @Test
  fun reservedIdIsNeverScannedProbedOrRendered() {
    assertEquals("builtin:gemini", BuiltInGeminiPolicy.RESERVED_KEY_RECORD_ID)
    assertTrue(BuiltInGeminiPolicy.isBuiltInKeyRecordId("builtin:gemini"))
    assertFalse(BuiltInGeminiPolicy.allowsScanning("builtin:gemini"))
    assertFalse(BuiltInGeminiPolicy.allowsRenderingInKeyList("builtin:gemini"))

    val buildTimeKey =
      ProviderKey.forTest(
        keyRecordId = BuiltInGeminiPolicy.RESERVED_KEY_RECORD_ID,
        providerId = ProviderId.GEMINI,
        origin = CredentialOrigin.BUILD_TIME,
        secretValue = "build-secret",
      )
    assertTrue(BuiltInGeminiPolicy.isBuiltInKey(buildTimeKey))
    assertFalse(BuiltInGeminiPolicy.allowsScanning(buildTimeKey))
    assertFalse(BuiltInGeminiPolicy.allowsProbing(buildTimeKey))
    assertFalse(BuiltInGeminiPolicy.allowsRenderingInKeyList(buildTimeKey))

    val userKey =
      ProviderKey.forTest(
        keyRecordId = "user-key-1",
        providerId = ProviderId.GEMINI,
        origin = CredentialOrigin.USER,
        secretValue = "user-secret",
      )
    assertFalse(BuiltInGeminiPolicy.isBuiltInKey(userKey))
    assertTrue(BuiltInGeminiPolicy.allowsScanning(userKey))
    assertTrue(BuiltInGeminiPolicy.allowsProbing(userKey))
    assertTrue(BuiltInGeminiPolicy.allowsRenderingInKeyList(userKey))
  }

  @Test
  fun compatibilityOrderAppliesOnlyWhenNoEnabledUserGeminiKeyIsSelected() {
    assertEquals(
      listOf(
        "gemini-3.6-flash",
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
      ),
      BuiltInGeminiPolicy.candidateModels(hasEnabledUserGeminiKey = false),
    )
    assertTrue(BuiltInGeminiPolicy.candidateModels(hasEnabledUserGeminiKey = true).isEmpty())

    assertTrue(
      BuiltInGeminiPolicy.shouldUseBuiltInFallback(
        hasEnabledUserGeminiKey = false,
        buildTimeKey = "AIza-real-build-key",
      )
    )
    assertFalse(
      BuiltInGeminiPolicy.shouldUseBuiltInFallback(
        hasEnabledUserGeminiKey = true,
        buildTimeKey = "AIza-real-build-key",
      )
    )
    assertFalse(
      BuiltInGeminiPolicy.shouldUseBuiltInFallback(
        hasEnabledUserGeminiKey = false,
        buildTimeKey = "MY_GEMINI_API_KEY",
      )
    )
    assertFalse(
      BuiltInGeminiPolicy.shouldUseBuiltInFallback(
        hasEnabledUserGeminiKey = false,
        buildTimeKey = "   ",
      )
    )
  }
}
