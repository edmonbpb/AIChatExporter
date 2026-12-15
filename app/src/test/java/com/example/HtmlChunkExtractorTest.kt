package com.example

import com.example.data.model.MessageRole
import com.example.domain.parser.HtmlChunkExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlChunkExtractorTest {

    private fun readResource(name: String): String =
        requireNotNull(javaClass.getResourceAsStream(name)) { "fixture $name missing from the test classpath" }
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private val claudeHtml = readResource("/claude_dom_chunks.html")
    private val geminiHtml = readResource("/gemini_dom_chunks.html")

    @Test
    fun nestedSameTagChunksAreReturnedWholeAndInOrder() {
        val html = "<div data-test-render-count=\"1\">" +
            "<div data-test-render-count=\"2\">inner</div>outer</div>" +
            "<div data-test-render-count=\"3\">third</div>"
        val chunks = HtmlChunkExtractor.chunksByAttribute(html, "data-test-render-count")

        assertEquals(2, chunks.size)
        assertEquals(
            "<div data-test-render-count=\"1\"><div data-test-render-count=\"2\">inner</div>outer</div>",
            chunks[0]
        )
        assertEquals("<div data-test-render-count=\"3\">third</div>", chunks[1])

        val claudeChunks = HtmlChunkExtractor.chunksByAttribute(claudeHtml, "data-test-render-count")
        assertEquals(3, claudeChunks.size)
        assertTrue(claudeChunks[2].contains("class=\"nested\""))
        assertTrue(claudeChunks[2].contains("data-testid=\"user-message\""))
    }

    @Test
    fun scanHandlesQuotedAngleBracketUppercaseAndComments() {
        val html = "<!-- <DIV data-x=\"1\">ignored</DIV> -->" +
            "<DIV data-x=\"a>b\"><span>hi</span></DIV>"

        val chunks = HtmlChunkExtractor.chunksByAttribute(html, "data-x")

        assertEquals(listOf("<DIV data-x=\"a>b\"><span>hi</span></DIV>"), chunks)
    }

    @Test
    fun geminiChunksByTagReturnsThreeWithTextAndSkipsSelfClosing() {
        val chunks = HtmlChunkExtractor.chunksByTag(geminiHtml, "share-turn-viewer")

        assertEquals(4, chunks.size)
        assertEquals(3, chunks.count { HtmlChunkExtractor.stripToText(it).isNotBlank() })
        assertEquals("", HtmlChunkExtractor.stripToText(chunks[3]))

        val parsed = requireNotNull(HtmlChunkExtractor.parseGeminiHtml(geminiHtml)) { "Gemini fixture parsed to null" }
        assertEquals("Gemini", parsed.first)
        val messages = parsed.second
        assertEquals(3, messages.size)
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER),
            messages.map { it.role }
        )
        assertEquals(
            listOf("Explain gravity", "Gravity is an attractive force.", "And inertia?"),
            messages.map { it.content }
        )
    }

    @Test
    fun claudeFixtureYieldsThreeTurnsWithExpectedRolesAndTexts() {
        val parsed = requireNotNull(HtmlChunkExtractor.parseClaudeHtml(claudeHtml)) { "Claude fixture parsed to null" }

        assertEquals("Claude", parsed.first)
        val messages = parsed.second
        assertEquals(3, messages.size)
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER),
            messages.map { it.role }
        )
        assertEquals(
            listOf("What is 2+2?", "The answer is 4 & that is final.", "Thanks"),
            messages.map { it.content }
        )
    }

    @Test
    fun plainPageWithNoMarkersReturnsNull() {
        val plain = "<html><body>plain</body></html>"

        assertNull(HtmlChunkExtractor.parseClaudeHtml(plain))
        assertNull(HtmlChunkExtractor.parseGeminiHtml(plain))
    }
}
