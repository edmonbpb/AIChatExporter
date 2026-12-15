package com.example

import com.example.data.model.ChatImageAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ExportFormat
import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.domain.exporter.DocumentExporter
import com.example.domain.exporter.EpubGenerator
import com.example.domain.exporter.ExportOptions
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.zip.ZipFile

class ImageExportEmbeddingTest {

    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
        0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte()
    )

    private val altText = "A \"quoted\" <pic>"
    private val escapedAlt = "A &quot;quoted&quot; &lt;pic&gt;"

    private fun newTempDir(): File {
        val dir = File.createTempFile("image-export-embedding-test", "")
        dir.delete()
        if (!dir.mkdirs()) throw IllegalStateException("could not create temp directory")
        return dir
    }

    private fun attachment(
        id: String,
        localPath: String?,
        status: ImageAttachmentStatus
    ): ChatImageAttachment = ChatImageAttachment(
        id = id,
        remoteUrl = "https://cdn.example.com/$id.png",
        localPath = localPath,
        altText = altText,
        status = status
    )

    private fun sessionWith(attachments: List<ChatImageAttachment>): ChatSession = ChatSession(
        id = "embed-session-1",
        title = "Embed Test",
        platform = PlatformPreset.CHATGPT,
        modelName = "GPT-5",
        createdAt = 1700000000000L,
        messages = listOf(
            ChatMessage(
                id = "embed-message-1",
                role = MessageRole.USER,
                content = "hello image",
                attachments = attachments
            )
        )
    )

    private fun readText(zip: ZipFile, name: String): String =
        zip.getInputStream(zip.getEntry(name)).use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun htmlEmbedsDownloadedPngAsDataUri() {
        val dir = newTempDir()
        try {
            val source = File(dir, "source.png")
            source.writeBytes(pngBytes)
            val session = sessionWith(
                listOf(attachment("img-1", source.absolutePath, ImageAttachmentStatus.DOWNLOADED))
            )
            val html = DocumentExporter.buildHtmlText(
                session,
                null,
                ExportOptions(format = ExportFormat.HTML)
            )
            val expectedDataUri = "data:image/png;base64," +
                Base64.getEncoder().encodeToString(pngBytes)
            assertTrue(html.contains(expectedDataUri))
            assertTrue(html.contains("alt=\"$escapedAlt\""))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun htmlSkipsDownloadedAttachmentWhoseFileIsMissing() {
        val dir = newTempDir()
        try {
            val missing = File(dir, "missing.png")
            val session = sessionWith(
                listOf(attachment("img-1", missing.absolutePath, ImageAttachmentStatus.DOWNLOADED))
            )
            val html = DocumentExporter.buildHtmlText(
                session,
                null,
                ExportOptions(format = ExportFormat.HTML)
            )
            assertFalse(html.contains("data:image"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun epubEmbedsDownloadedPngAndListsItInManifest() {
        val dir = newTempDir()
        val epub = File.createTempFile("image-export-embedding-", ".epub")
        try {
            val source = File(dir, "source.png")
            source.writeBytes(pngBytes)
            val session = sessionWith(
                listOf(attachment("img-1", source.absolutePath, ImageAttachmentStatus.DOWNLOADED))
            )
            EpubGenerator.write(
                epub,
                session,
                null,
                ExportOptions(format = ExportFormat.EPUB)
            )
            ZipFile(epub).use { zip ->
                val entry = zip.getEntry("OEBPS/images/img001.png")
                    ?: throw AssertionError("missing OEBPS/images/img001.png entry")
                val writtenBytes = zip.getInputStream(entry).use { it.readBytes() }
                assertTrue(writtenBytes.contentEquals(pngBytes))

                val opf = readText(zip, "OEBPS/content.opf")
                assertTrue(opf.contains("id=\"img001\""))
                assertTrue(opf.contains("images/img001.png"))
                assertTrue(opf.contains("media-type=\"image/png\""))

                val turn = readText(zip, "OEBPS/turn001.xhtml")
                assertTrue(turn.contains("<img src=\"images/img001.png\""))
                assertTrue(turn.contains("alt=\"$escapedAlt\""))
            }
        } finally {
            epub.delete()
            dir.deleteRecursively()
        }
    }

    @Test
    fun pendingAndNonImageAttachmentsAreNotEmbedded() {
        val dir = newTempDir()
        val epub = File.createTempFile("image-export-embedding-", ".epub")
        try {
            val pngSource = File(dir, "source.png")
            pngSource.writeBytes(pngBytes)
            val textSource = File(dir, "notes.txt")
            textSource.writeBytes(pngBytes)
            val session = sessionWith(
                listOf(
                    attachment("pending-1", pngSource.absolutePath, ImageAttachmentStatus.PENDING),
                    attachment("text-1", textSource.absolutePath, ImageAttachmentStatus.DOWNLOADED)
                )
            )

            val html = DocumentExporter.buildHtmlText(
                session,
                null,
                ExportOptions(format = ExportFormat.HTML)
            )
            assertFalse(html.contains("data:image"))

            EpubGenerator.write(
                epub,
                session,
                null,
                ExportOptions(format = ExportFormat.EPUB)
            )
            ZipFile(epub).use { zip ->
                val entryNames = mutableListOf<String>()
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    entryNames.add(enumeration.nextElement().name)
                }
                assertFalse(entryNames.any { it.startsWith("OEBPS/images/") })

                val opf = readText(zip, "OEBPS/content.opf")
                assertFalse(opf.contains("id=\"img001\""))

                val turn = readText(zip, "OEBPS/turn001.xhtml")
                assertFalse(turn.contains("<img"))
            }
        } finally {
            epub.delete()
            dir.deleteRecursively()
        }
    }
}
