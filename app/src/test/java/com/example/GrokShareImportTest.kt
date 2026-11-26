package com.example

import com.example.data.model.PlatformPreset
import com.example.domain.parser.SharedLinkExtractor
import com.example.domain.parser.cleanShareMarkdown
import com.example.domain.parser.looksLikeConversation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrokShareImportTest {

    @Test
    fun detectPlatformFromUrl_recognizesGrokShareLinks() {
        assertEquals(
            PlatformPreset.GROK,
            SharedLinkExtractor.detectPlatformFromUrl(
                "https://grok.com/share/bGVnYWN5LWNvcHk_07c07640-9b4b-487c-8ef9-c0856c02f5f8"
            )
        )
        assertEquals(
            PlatformPreset.GROK,
            SharedLinkExtractor.detectPlatformFromUrl("https://x.ai/grok/share/abc123")
        )
    }

    @Test
    fun cleanShareMarkdown_preservesGrokTurns() {
        val raw = """
            Title: Chinese NBA Debate on Family Appropriateness | Shared Grok Conversation

            URL Source: https://grok.com/share/bGVnYWN5LWNvcHk_07c07640-9b4b-487c-8ef9-c0856c02f5f8

            Markdown Content:
            Cookie notice. We use essential cookies.

            ## You

            دو زن در ویدیو چه کسانی هستند

            ## Grok

            Thought for 21s

            **دو زن در ویدیو بریتنی رنر و سلینا پاول هستند.**

            ## You

            اطلاعات بیشتری بده

            ## Grok

            توضیح بیشتر درباره افراد مطرح‌شده.
        """.trimIndent()

        val cleaned = cleanShareMarkdown(raw)

        assertTrue(cleaned.contains("## You"))
        assertTrue(cleaned.contains("## Grok"))
        assertTrue(looksLikeConversation(cleaned))
    }

    @Test
    fun extractFromUrl_fetchesRealGrokShareAsConversation() = runBlocking {
        val result = SharedLinkExtractor.extractFromUrl(
            "https://grok.com/share/bGVnYWN5LWNvcHk_07c07640-9b4b-487c-8ef9-c0856c02f5f8"
        )

        val session = result.getOrThrow()
        assertEquals(PlatformPreset.GROK, session.platform)
        assertTrue("Expected conversation messages, got ${session.messages.size}", session.messages.size >= 2)
        assertTrue(session.messages.any { it.content.contains("دو زن در ویدیو") })
        assertTrue(
            session.messages.any {
                it.role.name == "ASSISTANT" && it.content.contains("بریتنی")
            }
        )
    }
}
