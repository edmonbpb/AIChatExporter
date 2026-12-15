package com.example.domain.parser

import com.example.data.model.ChatMessage
import com.example.data.model.MessageRole
import com.example.domain.bidi.BidiEngine

/**
 * Pure string helpers for rendered share pages (Claude and Gemini) whose turns live inside DOM
 * elements rather than Markdown or JSON. No Android classes and no extra dependencies: the scanner
 * walks tags while respecting quotes and comments, and [stripToText] turns one element into plain
 * text.
 */
internal object HtmlChunkExtractor {

    private const val MAX_CHUNKS = 500

    private val REMOVED_BLOCKS = Regex("(?is)<(script|style|nav|svg)\\b[^>]*>.*?</\\1\\s*>")
    private val COMMENT = Regex("(?s)<!--.*?-->")
    private val BLOCK_BREAK = Regex("(?i)<br\\s*/?>|</(?:p|div|li|h[1-6])\\s*>")
    private val ANY_TAG = Regex("(?s)<[^>]+>")
    private val TITLE = Regex("(?is)<title[^>]*>(.*?)</title>")

    private data class Tag(
        val start: Int,
        val end: Int,
        val name: String,
        val isClosing: Boolean,
        val isSelfClosing: Boolean,
        val raw: String
    )

    /**
     * Returns the outer HTML of every element whose opening tag carries [attributeName] followed by
     * `=`, in document order. Matching ignores case; nested elements of the same tag are kept inside
     * their outer chunk, self-closing tags yield just their own tag, comments are skipped, and an
     * element whose closing tag is missing runs once to the end of the input. At most 500 chunks are
     * returned.
     */
    fun chunksByAttribute(html: String, attributeName: String): List<String> {
        val attrPattern = Regex("(?i)\\s" + Regex.escape(attributeName) + "\\s*=")
        return collectChunks(html) { tag -> attrPattern.containsMatchIn(tag.raw) }
    }

    /**
     * Returns the outer HTML of every [tagName] element in document order, including self-closing
     * tags. Same scanning rules as [chunksByAttribute].
     */
    fun chunksByTag(html: String, tagName: String): List<String> {
        return collectChunks(html) { tag -> tag.name.equals(tagName, ignoreCase = true) }
    }

    /**
     * Turns one element chunk into readable text: drops script/style/nav/svg blocks, turns line
     * breaks and block-closing tags into newlines, strips other tags, unescapes the common HTML
     * entities, collapses runs of blank lines and trims.
     */
    fun stripToText(fragmentHtml: String): String {
        var text = fragmentHtml
        text = REMOVED_BLOCKS.replace(text, "")
        text = COMMENT.replace(text, "")
        text = BLOCK_BREAK.replace(text, "\n")
        text = ANY_TAG.replace(text, "")
        text = unescapeHtml(text)
        text = text.replace(Regex("\\n{3,}"), "\n\n")
        return text.trim()
    }

    /**
     * Builds one [ChatMessage] per non-blank Claude chunk. A chunk carrying `data-testid` =
     * `user-message` is a USER turn; every other chunk is an ASSISTANT turn.
     */
    @Suppress("UNUSED_PARAMETER")
    fun parseClaudeChunks(chunks: List<String>, title: String): List<ChatMessage> {
        val messages = mutableListOf<ChatMessage>()
        for (chunk in chunks) {
            val text = stripToText(chunk)
            if (text.isBlank()) continue
            val isUser = chunk.contains("data-testid=\"user-message\"", ignoreCase = true) ||
                chunk.contains("data-testid='user-message'", ignoreCase = true)
            val role = if (isUser) MessageRole.USER else MessageRole.ASSISTANT
            messages.add(
                ChatMessage(
                    role = role,
                    content = text,
                    direction = BidiEngine.detectDirection(text)
                )
            )
        }
        return messages
    }

    /**
     * Builds one [ChatMessage] per non-blank Gemini chunk. A chunk carrying `user-query` or a
     * `data-turn-role` of `user` is a USER turn; every other chunk is an ASSISTANT turn.
     */
    @Suppress("UNUSED_PARAMETER")
    fun parseGeminiChunks(chunks: List<String>, title: String): List<ChatMessage> {
        val messages = mutableListOf<ChatMessage>()
        for (chunk in chunks) {
            val text = stripToText(chunk)
            if (text.isBlank()) continue
            val isUser = chunk.contains("user-query", ignoreCase = true) ||
                chunk.contains("data-turn-role=\"user\"", ignoreCase = true) ||
                chunk.contains("data-turn-role='user'", ignoreCase = true)
            val role = if (isUser) MessageRole.USER else MessageRole.ASSISTANT
            messages.add(
                ChatMessage(
                    role = role,
                    content = text,
                    direction = BidiEngine.detectDirection(text)
                )
            )
        }
        return messages
    }

    /**
     * Parses a rendered Claude share page into its title and rendered turns, or `null` when no
     * `data-test-render-count` chunk yields text.
     */
    fun parseClaudeHtml(html: String): Pair<String, List<ChatMessage>>? {
        val title = extractTitle(html, "Claude")
        val chunks = chunksByAttribute(html, "data-test-render-count")
        val messages = parseClaudeChunks(chunks, title)
        if (messages.isEmpty()) return null
        return title to messages
    }

    /**
     * Parses a rendered Gemini share page into its title and rendered turns, or `null` when no
     * `share-turn-viewer` chunk yields text.
     */
    fun parseGeminiHtml(html: String): Pair<String, List<ChatMessage>>? {
        val title = extractTitle(html, "Google Gemini")
        val chunks = chunksByTag(html, "share-turn-viewer")
        val messages = parseGeminiChunks(chunks, title)
        if (messages.isEmpty()) return null
        return title to messages
    }

    private fun collectChunks(html: String, matches: (Tag) -> Boolean): List<String> {
        val chunks = mutableListOf<String>()
        var pos = 0
        while (chunks.size < MAX_CHUNKS) {
            val tag = nextTag(html, pos) ?: break
            if (!tag.isClosing && matches(tag)) {
                if (tag.isSelfClosing) {
                    chunks.add(tag.raw)
                    pos = tag.end
                } else {
                    val end = matchingCloseEnd(html, tag)
                    if (end < 0) {
                        chunks.add(html.substring(tag.start))
                        break
                    }
                    chunks.add(html.substring(tag.start, end))
                    pos = end
                }
            } else {
                pos = tag.end
            }
        }
        return chunks
    }

    private fun matchingCloseEnd(html: String, open: Tag): Int {
        var depth = 1
        var pos = open.end
        while (true) {
            val tag = nextTag(html, pos) ?: return -1
            if (tag.name.equals(open.name, ignoreCase = true)) {
                if (tag.isClosing) {
                    depth--
                    if (depth == 0) return tag.end
                } else if (!tag.isSelfClosing) {
                    depth++
                }
            }
            pos = tag.end
        }
    }

    private fun nextTag(html: String, from: Int): Tag? {
        val n = html.length
        var i = from
        while (i < n) {
            val lt = html.indexOf('<', i)
            if (lt < 0 || lt + 1 >= n) return null
            if (html.startsWith("<!--", lt)) {
                val close = html.indexOf("-->", lt + 4)
                if (close < 0) return null
                i = close + 3
                continue
            }
            val head = html[lt + 1]
            if (head == '!' || head == '?') {
                val close = findTagEnd(html, lt + 2)
                if (close < 0) return null
                i = close + 1
                continue
            }
            if (head == '/') {
                var nameStart = lt + 2
                while (nameStart < n && html[nameStart].isWhitespace()) nameStart++
                var nameEnd = nameStart
                while (nameEnd < n && isTagNameChar(html[nameEnd])) nameEnd++
                if (nameEnd == nameStart) {
                    i = lt + 1
                    continue
                }
                val close = findTagEnd(html, nameEnd)
                if (close < 0) return null
                return Tag(
                    start = lt,
                    end = close + 1,
                    name = html.substring(nameStart, nameEnd),
                    isClosing = true,
                    isSelfClosing = false,
                    raw = html.substring(lt, close + 1)
                )
            }
            if (!isTagNameStart(head)) {
                i = lt + 1
                continue
            }
            var nameEnd = lt + 1
            while (nameEnd < n && isTagNameChar(html[nameEnd])) nameEnd++
            val name = html.substring(lt + 1, nameEnd)
            val close = findTagEnd(html, nameEnd)
            if (close < 0) return null
            var k = close - 1
            while (k > nameEnd && html[k].isWhitespace()) k--
            val selfClosing = k >= nameEnd && html[k] == '/'
            return Tag(
                start = lt,
                end = close + 1,
                name = name,
                isClosing = false,
                isSelfClosing = selfClosing,
                raw = html.substring(lt, close + 1)
            )
        }
        return null
    }

    private fun findTagEnd(html: String, from: Int): Int {
        var quote: Char? = null
        var i = from
        while (i < html.length) {
            val c = html[i]
            if (quote != null) {
                if (c == quote) quote = null
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '>') {
                return i
            }
            i++
        }
        return -1
    }

    private fun isTagNameStart(c: Char): Boolean = c.isLetter()

    private fun isTagNameChar(c: Char): Boolean =
        c.isLetterOrDigit() || c == '-' || c == '_' || c == ':'

    private fun extractTitle(html: String, fallback: String): String {
        val raw = TITLE.find(html)?.groupValues?.get(1) ?: return fallback
        val cleaned = unescapeHtml(ANY_TAG.replace(raw, "")).trim()
        return cleaned.ifBlank { fallback }
    }

    private fun unescapeHtml(text: String): String = text
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&amp;", "&")
}
