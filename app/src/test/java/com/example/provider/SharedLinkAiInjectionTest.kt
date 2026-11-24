package com.example.provider

import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.domain.parser.SharedLinkExtractor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedLinkAiInjectionTest {

    @Test
    fun structureUnstructuredTextWithAiUsesInjectedCallback() = runBlocking {
        var capturedPrompt: String? = null
        val session = SharedLinkExtractor.structureUnstructuredTextWithAi(
            text = "User: How do I inject dependencies?\nAssistant: Pass them to the constructor.",
            platform = PlatformPreset.CHATGPT,
            aiStructurer = { prompt ->
                capturedPrompt = prompt
                """
                {
                  "title": "تزریق وابستگی در ویومدل",
                  "messages": [
                    { "role": "user", "content": "How do I inject dependencies?" },
                    { "role": "assistant", "content": "Pass them to the constructor." }
                  ]
                }
                """.trimIndent()
            }
        )

        assertNotNull(session)
        assertFalse(capturedPrompt.isNullOrBlank())
        assertEquals("تزریق وابستگی در ویومدل", session!!.title)
        assertEquals(2, session.messages.size)
        assertEquals(MessageRole.USER, session.messages[0].role)
        assertEquals(MessageRole.ASSISTANT, session.messages[1].role)
    }

    @Test
    fun structureUnstructuredTextWithAiReturnsNullWhenCallbackReturnsNull() = runBlocking {
        val session = SharedLinkExtractor.structureUnstructuredTextWithAi(
            text = "User: hello\nAssistant: hi",
            platform = PlatformPreset.CLAUDE,
            aiStructurer = { null }
        )
        assertNull(session)
    }

    @Test
    fun extractFromUrlAllowsOmittingAiStructurer() = runBlocking {
        val result = SharedLinkExtractor.extractFromUrl("not-a-valid-url")
        assertTrue(result.isFailure)
    }
}
