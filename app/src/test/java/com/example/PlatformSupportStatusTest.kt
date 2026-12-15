package com.example

import com.example.data.model.PlatformPreset
import com.example.data.model.PlatformSupportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Platform support labels must stay honest: tested platforms have their own reader and fixture,
 * experimental ones go through the general parser, and everything else is unknown.
 */
class PlatformSupportStatusTest {

    @Test
    fun testedPlatformsAreChatGptAndClaude() {
        assertEquals(PlatformSupportStatus.TESTED, PlatformPreset.CHATGPT.supportStatus)
        assertEquals(PlatformSupportStatus.TESTED, PlatformPreset.CLAUDE.supportStatus)
    }

    @Test
    fun experimentalPlatformsAreGeminiDeepSeekPerplexityAndGrok() {
        assertEquals(PlatformSupportStatus.EXPERIMENTAL, PlatformPreset.GEMINI.supportStatus)
        assertEquals(PlatformSupportStatus.EXPERIMENTAL, PlatformPreset.DEEPSEEK.supportStatus)
        assertEquals(PlatformSupportStatus.EXPERIMENTAL, PlatformPreset.PERPLEXITY.supportStatus)
        assertEquals(PlatformSupportStatus.EXPERIMENTAL, PlatformPreset.GROK.supportStatus)
    }

    @Test
    fun unknownPlatformsAreOllamaAndCustom() {
        assertEquals(PlatformSupportStatus.UNKNOWN, PlatformPreset.OLLAMA.supportStatus)
        assertEquals(PlatformSupportStatus.UNKNOWN, PlatformPreset.CUSTOM.supportStatus)
    }

    @Test
    fun everyLabelIsOneOfTheThreeExactStrings() {
        val allowed = setOf("آزموده‌شده", "آزمایشی", "ناشناخته")
        assertEquals(allowed, PlatformSupportStatus.values().map { it.label }.toSet())
        assertTrue(PlatformSupportStatus.values().all { it.label in allowed })
        assertEquals("آزموده‌شده", PlatformSupportStatus.TESTED.label)
        assertEquals("آزمایشی", PlatformSupportStatus.EXPERIMENTAL.label)
        assertEquals("ناشناخته", PlatformSupportStatus.UNKNOWN.label)
    }
}
