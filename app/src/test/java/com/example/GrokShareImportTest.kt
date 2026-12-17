package com.example

import com.example.data.model.PlatformPreset
import com.example.domain.parser.SharedLinkExtractor
import com.example.domain.parser.cleanShareMarkdown
import com.example.domain.parser.looksLikeConversation
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
    fun extractFromUrl_readsGrokShareFromSavedMarkdownFixture() = runBlocking {
        val fixture = javaClass.getResourceAsStream("/grok_share_markdown.txt")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?: throw IllegalStateException("Missing test fixture /grok_share_markdown.txt")

        val client = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val host = chain.request().url.host
                    val (code, body) = when {
                        host == "grok.com" || host.endsWith(".grok.com") ->
                            403 to ""
                        host == "r.jina.ai" ->
                            200 to fixture
                        else ->
                            404 to ""
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code == 200) "OK" else "Blocked")
                        .body(body.toResponseBody("text/plain; charset=utf-8".toMediaType()))
                        .build()
                }
            )
            .build()

        val result = SharedLinkExtractor.extractFromUrl(
            "https://grok.com/share/bGVnYWN5LWNvcHk_07c07640-9b4b-487c-8ef9-c0856c02f5f8",
            httpClient = client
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
