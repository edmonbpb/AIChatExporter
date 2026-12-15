package com.example

import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.Converters
import com.example.data.local.draftFromJson
import com.example.data.local.draftToJson
import com.example.data.model.ChatImageAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.data.model.TextDirection
import com.example.domain.backup.BackupPayload
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageAttachmentModelTest {

    private val converters = Converters()

    private val sampleAttachments = listOf(
        ChatImageAttachment(
            id = "img-1",
            remoteUrl = "https://cdn.example.com/picture.png",
            localPath = "/data/user/0/app/files/picture.png",
            altText = "تصویر آزمایشی 🖼️",
            status = ImageAttachmentStatus.DOWNLOADED
        ),
        ChatImageAttachment(
            id = "img-2",
            remoteUrl = "file-service://file-abc123",
            localPath = null,
            altText = "",
            status = ImageAttachmentStatus.PENDING
        )
    )

    @Test
    fun convertersRoundTripEveryFieldAndNulls() {
        val json = converters.fromImageAttachmentList(sampleAttachments)
        assertEquals(sampleAttachments, converters.toImageAttachmentList(json))

        val second = JSONArray(json).getJSONObject(1)
        assertFalse(second.isNull("remoteUrl"))
        assertTrue(second.isNull("localPath"))
    }

    @Test
    fun convertersTolerateNullEmptyAndMalformedInput() {
        assertEquals("[]", converters.fromImageAttachmentList(null))
        assertEquals(emptyList<ChatImageAttachment>(), converters.toImageAttachmentList(null))
        assertEquals(emptyList<ChatImageAttachment>(), converters.toImageAttachmentList(""))
        assertEquals(emptyList<ChatImageAttachment>(), converters.toImageAttachmentList("   "))
        assertEquals(emptyList<ChatImageAttachment>(), converters.toImageAttachmentList("{not json"))
        assertEquals(emptyList<ChatImageAttachment>(), converters.toImageAttachmentList("{\"a\":1}"))
    }

    @Test
    fun unknownStatusFallsBackToPending() {
        val json = """
            [{
              "id": "img-9",
              "remoteUrl": null,
              "localPath": null,
              "altText": "alt",
              "status": "SOMETHING_ELSE"
            }]
        """.trimIndent()
        val restored = converters.toImageAttachmentList(json).single()
        assertEquals("img-9", restored.id)
        assertNull(restored.remoteUrl)
        assertNull(restored.localPath)
        assertEquals("alt", restored.altText)
        assertEquals(ImageAttachmentStatus.PENDING, restored.status)
    }

    @Test
    fun draftRoundTripsAttachments() {
        val session = ChatSession(
            id = "session-1",
            title = "پیام با تصویر",
            platform = PlatformPreset.CHATGPT,
            modelName = "ChatGPT",
            createdAt = 100L,
            updatedAt = 200L,
            messages = listOf(
                ChatMessage(
                    id = "msg-1",
                    role = MessageRole.USER,
                    content = "این تصویر را ببین",
                    timestamp = 150L,
                    direction = TextDirection.RTL,
                    attachments = sampleAttachments
                )
            ),
            customNotes = ""
        )

        val json = draftToJson(session)
        assertEquals(2, json.getJSONArray("messages").getJSONObject(0).getJSONArray("attachments").length())

        val restored = requireNotNull(draftFromJson(json)) { "draft did not come back" }
        assertEquals(session, restored)
        assertEquals(sampleAttachments, restored.messages.single().attachments)
    }

    @Test
    fun oldDraftWithoutAttachmentsKeyLoadsWithEmptyList() {
        val oldDraft = JSONObject(
            """
            {
              "id": "session-old",
              "title": "قدیمی",
              "platform": "chatgpt",
              "modelName": "ChatGPT",
              "createdAt": 1,
              "updatedAt": 2,
              "messages": [
                {
                  "id": "msg-old",
                  "role": "USER",
                  "content": "سلام",
                  "timestamp": 3,
                  "modelTag": null,
                  "direction": "RTL",
                  "reasoning": null,
                  "codeSnippets": []
                }
              ],
              "tags": [],
              "isBookmarked": false,
              "customNotes": ""
            }
            """.trimIndent()
        )

        val restored = requireNotNull(draftFromJson(oldDraft)) { "an old draft must still load" }
        assertEquals(emptyList<ChatImageAttachment>(), restored.messages.single().attachments)
    }

    @Test
    fun backupPayloadRoundTripsAttachmentsJson() {
        val session = ChatSessionEntity(
            id = "s1", title = "a chat", platformId = "CHATGPT", modelName = "ChatGPT",
            createdAt = 1L, updatedAt = 2L, tagsJson = "[]", isBookmarked = false, customNotes = ""
        )
        val attachmentsJson = converters.fromImageAttachmentList(sampleAttachments)
        val message = ChatMessageEntity(
            id = "m1", sessionId = "s1", role = "USER", content = "hello", timestamp = 3L,
            modelTag = null, direction = "RTL", reasoning = null, codeSnippetsJson = "[]",
            orderIndex = 0, attachmentsJson = attachmentsJson
        )

        val payload = BackupPayload(
            sessions = listOf(session),
            messages = listOf(message),
            distillations = emptyList(),
            exportRecords = emptyList()
        )
        val json = payload.toJson(9L)
        assertEquals(
            attachmentsJson,
            JSONObject(json).getJSONArray("messages").getJSONObject(0).getString("attachmentsJson")
        )

        val back = requireNotNull(BackupPayload.fromJson(json)) { "the payload did not decode" }
        assertEquals(listOf(session), back.sessions)
        assertEquals(listOf(message), back.messages)
        assertEquals(sampleAttachments, converters.toImageAttachmentList(back.messages.single().attachmentsJson))
    }

    @Test
    fun oldBackupMessageWithoutAttachmentsJsonRestoresWithEmptyList() {
        val oldBackup = """
            {
              "format": "aichatexporter-backup",
              "version": 1,
              "exportedAt": 100,
              "sessions": [],
              "messages": [
                {
                  "id": "m-old",
                  "sessionId": "s1",
                  "role": "USER",
                  "content": "hello",
                  "timestamp": 3,
                  "modelTag": null,
                  "direction": "RTL",
                  "reasoning": null,
                  "codeSnippetsJson": "[]",
                  "orderIndex": 0
                }
              ],
              "distillations": [],
              "exportRecords": []
            }
        """.trimIndent()

        val payload = requireNotNull(BackupPayload.fromJson(oldBackup)) { "old backup must still decode" }
        assertEquals("[]", payload.messages.single().attachmentsJson)
        assertEquals(emptyList<ChatImageAttachment>(), converters.toImageAttachmentList(payload.messages.single().attachmentsJson))
    }
}
