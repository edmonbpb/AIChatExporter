package com.example

import com.example.data.model.ChatImageAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.domain.exporter.AttachmentImageStore
import com.example.domain.exporter.FetchedImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AttachmentImageStoreTest {

    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
        0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte()
    )

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00.toByte(), 0x10.toByte()
    )

    private fun newTempDir(): File {
        val dir = File.createTempFile("attachment-store-test", "")
        dir.delete()
        if (!dir.mkdirs()) throw IllegalStateException("could not create temp directory")
        return dir
    }

    private fun attachment(
        id: String = "img-1",
        remoteUrl: String? = "https://cdn.example.com/a.png",
        altText: String = "picture"
    ): ChatImageAttachment = ChatImageAttachment(
        id = id,
        remoteUrl = remoteUrl,
        altText = altText,
        status = ImageAttachmentStatus.PENDING
    )

    private fun sessionWith(vararg attachments: ChatImageAttachment): ChatSession = ChatSession(
        id = "session-1",
        title = "Test session",
        platform = PlatformPreset.CHATGPT,
        messages = listOf(
            ChatMessage(
                id = "message-1",
                role = MessageRole.USER,
                content = "hello",
                attachments = attachments.toList()
            )
        )
    )

    @Test
    fun validPngIsWrittenAndMarkedDownloaded() {
        val dir = newTempDir()
        try {
            val store = AttachmentImageStore(dir)
            val result = store.update(sessionWith(attachment())) {
                FetchedImage(pngBytes, "image/png")
            }
            val stored = result.messages.single().attachments.single()
            assertEquals(ImageAttachmentStatus.DOWNLOADED, stored.status)
            val path = stored.localPath
            assertNotNull(path)
            val file = File(requireNotNull(path))
            assertTrue(file.exists())
            assertTrue(file.name.endsWith(".png"))
            assertTrue(file.readBytes().contentEquals(pngBytes))
            assertEquals(dir.canonicalFile, file.parentFile.canonicalFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun secondUpdateDoesNotCallFetchAgain() {
        val dir = newTempDir()
        try {
            var calls = 0
            val store = AttachmentImageStore(dir)
            val fetch: (String) -> FetchedImage? = {
                calls += 1
                FetchedImage(pngBytes, "image/png")
            }
            val first = store.update(sessionWith(attachment()), fetch)
            assertEquals(1, calls)
            val second = store.update(first, fetch)
            assertEquals(1, calls)
            val stored = second.messages.single().attachments.single()
            assertEquals(ImageAttachmentStatus.DOWNLOADED, stored.status)
            assertEquals(
                first.messages.single().attachments.single().localPath,
                stored.localPath
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun duplicateRemoteUrlCallsFetchOnlyOnce() {
        val dir = newTempDir()
        try {
            var calls = 0
            val store = AttachmentImageStore(dir)
            val session = ChatSession(
                id = "session-2",
                title = "Duplicate session",
                platform = PlatformPreset.CHATGPT,
                messages = listOf(
                    ChatMessage(
                        id = "message-1",
                        role = MessageRole.USER,
                        content = "first",
                        attachments = listOf(attachment(id = "img-1"))
                    ),
                    ChatMessage(
                        id = "message-2",
                        role = MessageRole.ASSISTANT,
                        content = "second",
                        attachments = listOf(attachment(id = "img-2"))
                    )
                )
            )
            val result = store.update(session) {
                calls += 1
                FetchedImage(pngBytes, "image/png")
            }
            assertEquals(1, calls)
            val first = result.messages[0].attachments.single()
            val second = result.messages[1].attachments.single()
            assertEquals(ImageAttachmentStatus.DOWNLOADED, first.status)
            assertEquals(ImageAttachmentStatus.DOWNLOADED, second.status)
            assertEquals(first.localPath, second.localPath)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun nullFetchResultMarksFailed() {
        val dir = newTempDir()
        try {
            val store = AttachmentImageStore(dir)
            val result = store.update(sessionWith(attachment())) { null }
            val stored = result.messages.single().attachments.single()
            assertEquals(ImageAttachmentStatus.FAILED, stored.status)
            assertNull(stored.localPath)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun bytesLargerThanMaxBytesMarkFailed() {
        val dir = newTempDir()
        try {
            val store = AttachmentImageStore(dir, maxBytes = 4)
            val result = store.update(sessionWith(attachment())) {
                FetchedImage(pngBytes, "image/png")
            }
            val stored = result.messages.single().attachments.single()
            assertEquals(ImageAttachmentStatus.FAILED, stored.status)
            assertNull(stored.localPath)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pointerRemoteUrlMarksFailedWithoutCallingFetch() {
        val dir = newTempDir()
        try {
            var calls = 0
            val store = AttachmentImageStore(dir)
            val result = store.update(
                sessionWith(attachment(remoteUrl = "file-service://x"))
            ) {
                calls += 1
                FetchedImage(pngBytes, "image/png")
            }
            assertEquals(0, calls)
            val stored = result.messages.single().attachments.single()
            assertEquals(ImageAttachmentStatus.FAILED, stored.status)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun nullContentTypeSniffsJpegMagicBytes() {
        val dir = newTempDir()
        try {
            val store = AttachmentImageStore(dir)
            val result = store.update(sessionWith(attachment())) {
                FetchedImage(jpegBytes, null)
            }
            val stored = result.messages.single().attachments.single()
            assertEquals(ImageAttachmentStatus.DOWNLOADED, stored.status)
            val file = File(requireNotNull(stored.localPath))
            assertTrue(file.name.endsWith(".jpg"))
            assertTrue(file.readBytes().contentEquals(jpegBytes))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun contentTypeIsNormalizedBeforeChoosingExtension() {
        val dir = newTempDir()
        try {
            val store = AttachmentImageStore(dir)
            val bytes = byteArrayOf(1, 2, 3, 4)
            val result = store.update(sessionWith(attachment())) {
                FetchedImage(bytes, "IMAGE/PNG; charset=binary")
            }
            val stored = result.messages.single().attachments.single()
            assertEquals(ImageAttachmentStatus.DOWNLOADED, stored.status)
            val file = File(requireNotNull(stored.localPath))
            assertTrue(file.name.endsWith(".png"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun attachmentIdWithPathCharactersStaysInsideDirectory() {
        val dir = newTempDir()
        try {
            val store = AttachmentImageStore(dir)
            val result = store.update(sessionWith(attachment(id = "../a b"))) {
                FetchedImage(pngBytes, "image/png")
            }
            val stored = result.messages.single().attachments.single()
            assertEquals(ImageAttachmentStatus.DOWNLOADED, stored.status)
            val file = File(requireNotNull(stored.localPath))
            assertTrue(file.exists())
            assertEquals(dir.canonicalFile, file.parentFile.canonicalFile)
        } finally {
            dir.deleteRecursively()
        }
    }
}
