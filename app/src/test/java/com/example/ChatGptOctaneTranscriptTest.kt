package com.example

import com.example.data.model.MessageRole
import com.example.domain.parser.ChatGptStreamDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatGptOctaneTranscriptTest {

    private fun readResource(name: String): String =
        requireNotNull(javaClass.getResourceAsStream(name)) { "fixture $name missing from the test classpath" }
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private val octaneHtml = readResource("/chatgpt_octane_transcript.html")

    @Test
    fun octaneTranscriptFixtureYieldsTheFourExpectedTurns() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeOctaneTranscript(octaneHtml)) {
            "octane transcript fixture decoded to null"
        }

        assertEquals("عنوان آزمایشی", payload.title)
        assertEquals("ChatGPT", payload.modelName)
        assertNull(payload.modelSlug)
        assertEquals(4, payload.turns.size)
        assertEquals(
            listOf(
                MessageRole.USER,
                MessageRole.ASSISTANT,
                MessageRole.USER,
                MessageRole.ASSISTANT
            ),
            payload.turns.map { it.role }
        )
        assertEquals(
            listOf("سلام تست", "**پاسخ** نخست", "پرسش دوم", "خط & دوم"),
            payload.turns.map { it.content }
        )
        assertEquals(1, payload.rejectedTurns)
    }

    @Test
    fun octaneJsonWithoutUsableTurnsOrWithBrokenJsonReturnsNull() {
        assertNull(ChatGptStreamDecoder.decodeOctaneJson("""{"rows":[]}""", "عنوان"))
        assertNull(
            ChatGptStreamDecoder.decodeOctaneJson(
                """{"rows":[{"frame":{"role":"system","text":"دستور سیستم"}}]}""",
                "عنوان"
            )
        )
        assertNull(
            ChatGptStreamDecoder.decodeOctaneJson(
                """{"rows":[{"frame":{"role":"assistant"},"source":{"markdown":"   "}}]}""",
                "عنوان"
            )
        )
        assertNull(ChatGptStreamDecoder.decodeOctaneJson("""{"label":"مکالمه"}""", "عنوان"))
        assertNull(ChatGptStreamDecoder.decodeOctaneJson("{bad json", "عنوان"))
    }

    @Test
    fun streamDecoderDoesNotClaimTheOctaneFixture() {
        assertNull(ChatGptStreamDecoder.decode(octaneHtml))
    }
}
