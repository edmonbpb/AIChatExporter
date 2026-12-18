package com.example

import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.MessageRole
import com.example.domain.parser.ChatGptStreamDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGptOctaneImageAttachmentTest {

    private val uploadedAlt = "\u062a\u0635\u0648\u06cc\u0631\u06cc \u0628\u0627\u0631\u06af\u0630\u0627\u0631\u06cc \u0634\u062f"

    private val transcript = """{"rows":[
        {"key":"r1","frame":{"role":"user","text":"first question"}},
        {"key":"r2","frame":{"role":"assistant"},"source":{"markdown":"first answer"}},
        {"key":"r3","frame":{"role":"user","text":"","fileAttachments":[
            {"kind":"image","name":"\u062a\u0635\u0648\u06cc\u0631\u06cc \u0628\u0627\u0631\u06af\u0630\u0627\u0631\u06cc \u0634\u062f","key":"masked-0",
             "sharedImage":{"fileId":"file_00000000fa6481f4ba52a0103b445a76","publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14","messageId":"bbb2134f-63dd-4f40-8b0b-c41443b85b5e"}},
            {"kind":"file","name":"notes.txt","sharedImage":{"fileId":"file_OTHER","publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14"}},
            {"kind":"image","name":"broken image"}
        ]}},
        {"key":"r4","frame":{"role":"assistant"},"source":{"markdown":"second answer"}}
    ]}"""

    @Test
    fun octaneSharedImageAttachmentBecomesPendingPointerAndKeepsImageOnlyTurn() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeOctaneJson(transcript, "Octane image fixture"))
        assertEquals(4, payload.turns.size)
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER, MessageRole.ASSISTANT),
            payload.turns.map { it.role }
        )
        val imageTurn = payload.turns[2]
        assertEquals("", imageTurn.content)
        assertEquals(1, imageTurn.attachments.size)
        val attachment = imageTurn.attachments.single()
        assertEquals(
            "shared-image://6b2446b6-5a14-83e9-aa57-c3cad3416d14/file_00000000fa6481f4ba52a0103b445a76",
            attachment.remoteUrl
        )
        assertEquals(uploadedAlt, attachment.altText)
        assertEquals(ImageAttachmentStatus.PENDING, attachment.status)
        assertTrue(payload.turns[0].attachments.isEmpty())
        assertTrue(payload.turns[1].attachments.isEmpty())
        assertTrue(payload.turns[3].attachments.isEmpty())
        assertEquals(0, payload.rejectedTurns)
    }

    @Test
    fun duplicateSharedImagePointerInOneMessageIsKeptOnce() {
        val duplicate = """{"rows":[
            {"frame":{"role":"user","text":"","fileAttachments":[
                {"kind":"image","name":"a","sharedImage":{"fileId":"file_00000000fa6481f4ba52a0103b445a76","publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14"}},
                {"kind":"IMAGE","name":"b","sharedImage":{"fileId":"file_00000000fa6481f4ba52a0103b445a76","publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14"}}
            ]}},
            {"frame":{"role":"assistant"},"source":{"markdown":"answer"}}
        ]}"""
        val payload = requireNotNull(ChatGptStreamDecoder.decodeOctaneJson(duplicate, "dup"))
        assertEquals(2, payload.turns.size)
        assertEquals(1, payload.turns[0].attachments.size)
    }

    @Test
    fun mergeKeepsDistinctImageOnlyTurnsAndCollapsesTrueDuplicates() {
        val firstChunk = """{"rows":[
            {"frame":{"role":"user","text":"","fileAttachments":[
                {"kind":"image","name":"a","sharedImage":{"fileId":"file_ONE","publicShareId":"share-1"}}
            ]}},
            {"frame":{"role":"assistant"},"source":{"markdown":"answer one"}}
        ]}"""
        val secondChunk = """{"rows":[
            {"frame":{"role":"user","text":"","fileAttachments":[
                {"kind":"image","name":"b","sharedImage":{"fileId":"file_TWO","publicShareId":"share-1"}}
            ]}},
            {"frame":{"role":"assistant"},"source":{"markdown":"answer two"}}
        ]}"""
        val first = requireNotNull(ChatGptStreamDecoder.decodeOctaneJson(firstChunk, "first"))
        val second = requireNotNull(ChatGptStreamDecoder.decodeOctaneJson(secondChunk, "second"))
        val merged = requireNotNull(ChatGptStreamDecoder.merge(listOf(first, second)))

        val imageTurns = merged.turns.filter { it.role == MessageRole.USER }
        assertEquals(2, imageTurns.size)
        assertEquals(
            listOf("shared-image://share-1/file_ONE", "shared-image://share-1/file_TWO"),
            imageTurns.map { it.attachments.single().remoteUrl }
        )

        // The exact same image-only turn repeated across chunks is still a duplicate.
        val repeated = requireNotNull(ChatGptStreamDecoder.merge(listOf(first, first)))
        val repeatedImageTurns = repeated.turns.filter { it.role == MessageRole.USER }
        assertEquals(1, repeatedImageTurns.size)
        assertEquals("shared-image://share-1/file_ONE", repeatedImageTurns.single().attachments.single().remoteUrl)
    }
}
