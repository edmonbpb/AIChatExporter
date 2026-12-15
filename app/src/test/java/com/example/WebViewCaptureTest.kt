package com.example

import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.domain.parser.WebViewCapture
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewCaptureTest {

    private val flatLine = """[{"title":"WebView title","current_node":"a1","mapping":{"u1":{"id":"u1","parent":null,"message":{"author":{"role":"user"},"create_time":1.0,"content":{"content_type":"text","parts":["hello from user"]},"metadata":{}}},"a1":{"id":"a1","parent":"u1","message":{"author":{"role":"assistant"},"create_time":2.0,"content":{"content_type":"text","parts":["hello from assistant"]},"metadata":{}}}}}]"""

    private fun sessionWith(vararg roles: MessageRole): ChatSession = ChatSession(
        title = "Synthetic",
        platform = PlatformPreset.CLAUDE,
        modelName = PlatformPreset.CLAUDE.displayName,
        messages = roles.mapIndexed { index, role ->
            ChatMessage(role = role, content = "message " + index)
        }
    )

    @Test
    fun hookScriptMentionsStreamCapture() {
        val hook = WebViewCapture.HOOK_SCRIPT
        assertTrue(hook.contains("ReadableStreamDefaultController"))
        assertTrue(hook.contains("prototype.enqueue"))
        assertTrue(hook.contains("__aicxChunks"))
        assertTrue(hook.contains("__aicxRestoreEnqueue"))

        val collect = WebViewCapture.collectScript()
        assertTrue(collect.contains("__reactRouterContext"))
        assertTrue(collect.contains("streamController"))
        assertTrue(collect.contains("document.documentElement.outerHTML"))
        assertTrue(collect.contains("AIChatExporter"))
        assertTrue(collect.contains("postMessage"))
        assertTrue(collect.contains("octane-conversation-transcript"))
    }

    @Test
    fun parseMessageRejectsBlankWrongTypeAndEmpty() {
        assertNull(WebViewCapture.parseMessage(null))
        assertNull(WebViewCapture.parseMessage("   "))
        assertNull(WebViewCapture.parseMessage("not json"))
        assertNull(WebViewCapture.parseMessage("[]"))
        assertNull(WebViewCapture.parseMessage("""{"type":"log","dom":"x"}"""))
        assertNull(WebViewCapture.parseMessage("""{"type":"capture"}"""))
    }

    @Test
    fun parseMessageReadsFieldsAndCapsSizes() {
        val message = JSONObject()
            .put("type", "capture")
            .put("title", "  A title  ")
            .put("dom", "<html>dom</html>")
            .put("chunks", "chunk-text")
            .put("ready", true)
            .toString()
        val payload = WebViewCapture.parseMessage(message)
        assertNotNull(payload)
        assertEquals("A title", payload!!.title)
        assertEquals("<html>dom</html>", payload.dom)
        assertEquals("chunk-text", payload.chunks)
        assertTrue(payload.ready)

        val longChunks = "abcdefghijklmnopqrstuvwxyz"
        val longDom = "0123456789012345678901234567890123456789"
        val capped = WebViewCapture.parseMessage(
            JSONObject()
                .put("type", "capture")
                .put("chunks", longChunks)
                .put("dom", longDom)
                .toString(),
            maxChunkChars = 10,
            maxDomChars = 20
        )
        assertNotNull(capped)
        assertEquals(longChunks.take(10), capped!!.chunks)
        assertEquals(longDom.take(20), capped.dom)
        assertTrue(capped.ready)

        val noReadyWithChunks = WebViewCapture.parseMessage(
            JSONObject()
                .put("type", "capture")
                .put("chunks", "hello")
                .put("dom", "<p>x</p>")
                .toString()
        )
        assertNotNull(noReadyWithChunks)
        assertTrue(noReadyWithChunks!!.ready)

        val domOnlyNoReady = WebViewCapture.parseMessage(
            JSONObject()
                .put("type", "capture")
                .put("dom", "<p>x</p>")
                .toString()
        )
        assertNotNull(domOnlyNoReady)
        assertFalse(domOnlyNoReady!!.ready)
        assertNull(domOnlyNoReady.chunks)
    }

    @Test
    fun looksCompleteFollowsReadyFlag() {
        assertTrue(
            WebViewCapture.looksComplete(
                JSONObject().put("type", "capture").put("dom", "<p>x</p>").put("ready", true).toString()
            )
        )
        assertFalse(
            WebViewCapture.looksComplete(
                JSONObject().put("type", "capture").put("dom", "<p>x</p>").put("ready", false).toString()
            )
        )
        assertFalse(WebViewCapture.looksComplete("not json"))
    }

    @Test
    fun assembleDecodesTurboStreamChunkLine() {
        val message = JSONObject()
            .put("type", "capture")
            .put("title", "page title")
            .put("chunks", flatLine + "\nnot-json")
            .put("dom", "<html>unused</html>")
            .put("ready", true)
            .toString()
        var called = false
        val session = WebViewCapture.assemble(
            message,
            PlatformPreset.CHATGPT,
            "https://chatgpt.com/share/abc-123"
        ) {
            called = true
            null
        }
        assertNotNull(session)
        assertEquals("WebView title", session!!.title)
        assertEquals(2, session.messages.size)
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT),
            session.messages.map { it.role }
        )
        assertFalse(called)
    }

    @Test
    fun assembleFallsBackToDomWhenChunksAreUnusable() {
        val dom = "<html>rendered</html>"
        val message = JSONObject()
            .put("type", "capture")
            .put("title", "page title")
            .put("chunks", "not-json-line")
            .put("dom", dom)
            .put("ready", true)
            .toString()
        val synthetic = sessionWith(MessageRole.USER, MessageRole.ASSISTANT)
        var receivedHtml: String? = null
        val session = WebViewCapture.assemble(
            message,
            PlatformPreset.CLAUDE,
            "https://claude.ai/share/abc"
        ) { html ->
            receivedHtml = html
            synthetic
        }
        assertEquals(synthetic, session)
        assertEquals(dom, receivedHtml)
    }

    @Test
    fun assembleRejectsHalfConversationFromDom() {
        val message = JSONObject()
            .put("type", "capture")
            .put("dom", "<html>rendered</html>")
            .put("ready", true)
            .toString()
        val half = sessionWith(MessageRole.USER)
        val rejected = WebViewCapture.assemble(
            message,
            PlatformPreset.CLAUDE,
            "https://claude.ai/share/abc"
        ) { half }
        assertNull(rejected)

        val nullDom = WebViewCapture.assemble(
            message,
            PlatformPreset.CLAUDE,
            "https://claude.ai/share/abc"
        ) { null }
        assertNull(nullDom)
    }

    @Test
    fun assembleReturnsNullForGarbage() {
        var called = false
        val parseHtml: (String) -> ChatSession? = {
            called = true
            null
        }
        assertNull(WebViewCapture.assemble(null, PlatformPreset.CHATGPT, "https://chatgpt.com/share/x", parseHtml))
        assertNull(WebViewCapture.assemble("  ", PlatformPreset.CHATGPT, "https://chatgpt.com/share/x", parseHtml))
        assertNull(WebViewCapture.assemble("not json", PlatformPreset.CHATGPT, "https://chatgpt.com/share/x", parseHtml))
        assertNull(
            WebViewCapture.assemble(
                """{"type":"capture"}""",
                PlatformPreset.CHATGPT,
                "https://chatgpt.com/share/x",
                parseHtml
            )
        )
        assertFalse(called)
    }
}
