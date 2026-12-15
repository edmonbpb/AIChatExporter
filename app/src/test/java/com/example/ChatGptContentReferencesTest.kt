package com.example

import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.MessageRole
import com.example.domain.parser.ChatGptStreamDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGptContentReferencesTest {

    private val marker = "\uE200"
    private val citation = "\u301012\u2020source\u3011"

    private val attachmentFlat = """
        [{"title":"Attachments test","default_model_slug":"auto","mapping":{
          "u1":{"message":{"author":{"role":"user"},"create_time":1.0,
                "content":{"content_type":"text","parts":["look at these"]},
                "metadata":{}}},
          "a1":{"message":{"author":{"role":"assistant"},"create_time":2.0,
                "content":{"content_type":"multimodal_text","parts":[
                  {"content_type":"image_asset_pointer","asset_pointer":"file-service://file-AAA","caption":"first"},
                  {"content_type":"image_asset_pointer","asset_pointer":"file-service://file-AAA"},
                  {"content_type":"image_asset_pointer","asset_pointer":"file-service://file-BBB"},
                  {"content_type":"text","text":"Answer is 4.${marker}cite${marker} ${citation}"}
                ]},
                "metadata":{"content_references":[
                  {"type":"image_group","images":["file-service://file-CCC"]}
                ]}}}
        }}]
    """

    private val thoughtsFlat = """
        [{"title":"Thoughts test","default_model_slug":"auto","mapping":{
          "u1":{"message":{"author":{"role":"user"},"create_time":1.0,
                "content":{"content_type":"text","parts":["question"]},
                "metadata":{}}},
          "t1":{"message":{"author":{"role":"assistant"},"create_time":2.0,
                "content":{"content_type":"thoughts","thoughts":[{"summary":"plan first"},{"summary":""}]},
                "metadata":{}}},
          "a1":{"message":{"author":{"role":"assistant"},"create_time":3.0,
                "content":{"content_type":"text","parts":["final answer"]},
                "metadata":{}}}
        }}]
    """

    private val trailingThoughtsFlat = """
        [{"title":"Trailing thoughts","default_model_slug":"auto","mapping":{
          "u1":{"message":{"author":{"role":"user"},"create_time":1.0,
                "content":{"content_type":"text","parts":["question"]},
                "metadata":{}}},
          "a1":{"message":{"author":{"role":"assistant"},"create_time":2.0,
                "content":{"content_type":"text","parts":["answer"]},
                "metadata":{}}},
          "t1":{"message":{"author":{"role":"assistant"},"create_time":3.0,
                "content":{"content_type":"thoughts","thoughts":[{"summary":"orphan thought"}]},
                "metadata":{}}}
        }}]
    """

    private val summaryFallbackThoughtsFlat = """
        [{"title":"Summary fallback","default_model_slug":"auto","mapping":{
          "u1":{"message":{"author":{"role":"user"},"create_time":1.0,
                "content":{"content_type":"text","parts":["question"]},
                "metadata":{}}},
          "t1":{"message":{"author":{"role":"assistant"},"create_time":2.0,
                "content":{"content_type":"thoughts","summary":"plan via summary"},
                "metadata":{}}},
          "a1":{"message":{"author":{"role":"assistant"},"create_time":3.0,
                "content":{"content_type":"text","parts":["final answer"]},
                "metadata":{}}}
        }}]
    """

    @Test
    fun stripCitationMarkersRemovesMarkersAndKeepsOrdinaryText() {
        assertEquals(
            "Answer done",
            ChatGptStreamDecoder.stripCitationMarkers("Answer${marker}hidden$marker done")
        )
        assertEquals("ab", ChatGptStreamDecoder.stripCitationMarkers("a${marker}b"))
        assertEquals("See here", ChatGptStreamDecoder.stripCitationMarkers("See${citation} here"))
        assertEquals(
            "Keep [link] and \u3010line\nbreak\u3011 here",
            ChatGptStreamDecoder.stripCitationMarkers("Keep [link] and \u3010line\nbreak\u3011 here")
        )
        assertEquals("padded", ChatGptStreamDecoder.stripCitationMarkers("  padded  "))
    }

    @Test
    fun imagePointersAndImageGroupReferencesBecomeDedupedAttachments() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeFlatArray(attachmentFlat)) {
            "attachment fixture decoded to null"
        }

        assertEquals(2, payload.turns.size)
        val user = payload.turns[0]
        assertEquals(MessageRole.USER, user.role)
        assertEquals("look at these", user.content)
        assertTrue(user.attachments.isEmpty())

        val assistant = payload.turns[1]
        assertEquals(MessageRole.ASSISTANT, assistant.role)
        assertEquals("Answer is 4.", assistant.content)
        assertEquals(
            listOf("file-service://file-AAA", "file-service://file-BBB", "file-service://file-CCC"),
            assistant.attachments.map { it.remoteUrl }
        )
        assertEquals("first", assistant.attachments[0].altText)
        assertTrue(assistant.attachments.all { it.status == ImageAttachmentStatus.PENDING })
    }

    @Test
    fun thoughtSummaryBecomesReasoningOfFollowingAssistantTurn() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeFlatArray(thoughtsFlat)) {
            "thoughts fixture decoded to null"
        }

        val assistantTurns = payload.turns.filter { it.role == MessageRole.ASSISTANT }
        assertEquals(1, assistantTurns.size)
        assertEquals("final answer", assistantTurns[0].content)
        assertEquals("plan first", assistantTurns[0].reasoning)
        assertEquals(2, payload.turns.size)
        assertEquals(0, payload.rejectedTurns)
    }

    @Test
    fun thoughtSummaryOutsideArrayIsUsedAsFallback() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeFlatArray(summaryFallbackThoughtsFlat)) {
            "summary fallback fixture decoded to null"
        }

        val assistant = payload.turns.single { it.role == MessageRole.ASSISTANT }
        assertEquals("final answer", assistant.content)
        assertEquals("plan via summary", assistant.reasoning)
    }

    @Test
    fun thoughtsWithoutFollowingAssistantTextProduceNoTurnAndNoRejection() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeFlatArray(trailingThoughtsFlat)) {
            "trailing thoughts fixture decoded to null"
        }

        assertEquals(2, payload.turns.size)
        assertEquals(listOf("question", "answer"), payload.turns.map { it.content })
        assertFalse(payload.turns.any { it.content == "orphan thought" })
        assertTrue(payload.turns.all { it.reasoning == null })
        assertEquals(0, payload.rejectedTurns)
    }

    @Test
    fun malformedInputReturnsNullWithoutThrowing() {
        assertNull(ChatGptStreamDecoder.decodeFlatArray("{bad json"))
    }
}
