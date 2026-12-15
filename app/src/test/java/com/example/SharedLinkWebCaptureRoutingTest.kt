package com.example

import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.domain.parser.SharedLinkExtractor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedLinkWebCaptureRoutingTest {

    private fun readResource(name: String): String =
        requireNotNull(javaClass.getResourceAsStream(name)) { "fixture $name missing from the test classpath" }
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test
    fun capturedClaudeDomRoutesThroughExtractorAndBuildsThreeTurnSession() {
        val fixture = readResource("/claude_dom_chunks.html")
        val captureMessage = JSONObject()
            .put("type", "capture")
            .put("title", "t")
            .put("dom", fixture)
            .put("ready", true)
            .toString()

        val session = SharedLinkExtractor.acceptCapturedPage(
            captureMessage,
            PlatformPreset.CLAUDE,
            "https://claude.ai/share/abc"
        )
        assertNotNull(session)
        assertEquals(3, session!!.messages.size)
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER),
            session.messages.map { it.role }
        )
        assertTrue(session.messages.all { it.content.isNotBlank() })
    }

    @Test
    fun acceptCapturedPageReturnsNullForMissingCapture() {
        assertNull(
            SharedLinkExtractor.acceptCapturedPage(
                null,
                PlatformPreset.CLAUDE,
                "https://claude.ai/share/abc"
            )
        )
    }
}
