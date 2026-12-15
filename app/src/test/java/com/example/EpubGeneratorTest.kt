package com.example

import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.CodeSnippet
import com.example.data.model.ExportFormat
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.domain.exporter.DocumentExporter
import com.example.domain.exporter.EpubGenerator
import com.example.domain.exporter.ExportOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class EpubGeneratorTest {

    private fun sampleSession(): ChatSession = ChatSession(
        id = "session-test-1",
        title = "Session Title",
        platform = PlatformPreset.CHATGPT,
        modelName = "GPT-5",
        createdAt = 1700000000000L,
        messages = listOf(
            ChatMessage(
                role = MessageRole.USER,
                content = "Hello & <world>"
            ),
            ChatMessage(
                role = MessageRole.ASSISTANT,
                content = "A & B < C",
                reasoning = "first think",
                codeSnippets = listOf(
                    CodeSnippet(
                        language = "kotlin",
                        code = "println(\"x < y\")"
                    )
                )
            )
        )
    )

    private fun readText(zip: ZipFile, name: String): String =
        zip.getInputStream(zip.getEntry(name)).use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun epubWritesRequiredContainerAndTurns() {
        val file = File.createTempFile("aicheatexporter-epub-", ".epub")
        try {
            val options = ExportOptions(
                format = ExportFormat.EPUB,
                includeMetadataTable = true,
                includeExecutiveSummary = true,
                includeCodeBlocks = true,
                convertToPersianDigits = false,
                customTitle = "My Book"
            )
            EpubGenerator.write(file, sampleSession(), "summary line", options)

            ZipFile(file).use { zip ->
                val entries = mutableListOf<ZipEntry>()
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    entries.add(enumeration.nextElement())
                }
                assertTrue("epub has no entries", entries.isNotEmpty())

                val first = entries.first()
                assertEquals("mimetype", first.name)
                assertEquals(ZipEntry.STORED, first.method)
                val mimetypeText = readText(zip, "mimetype")
                assertEquals("application/epub+zip", mimetypeText)
                assertFalse(mimetypeText.endsWith("\n"))

                val names = entries.map { it.name }.toSet()
                val required = listOf(
                    "META-INF/container.xml",
                    "OEBPS/content.opf",
                    "OEBPS/nav.xhtml",
                    "OEBPS/style.css",
                    "OEBPS/title.xhtml",
                    "OEBPS/turn001.xhtml",
                    "OEBPS/turn002.xhtml"
                )
                required.forEach { name ->
                    assertTrue("missing entry $name", names.contains(name))
                }

                val container = readText(zip, "META-INF/container.xml")
                assertTrue(container.contains("OEBPS/content.opf"))

                val opf = readText(zip, "OEBPS/content.opf")
                assertTrue(opf.contains("version=\"3.0\""))
                assertTrue(opf.contains("<dc:title>My Book</dc:title>"))
                assertTrue(opf.contains("turn001.xhtml"))
                assertTrue(opf.contains("turn002.xhtml"))
                val spine = opf.substringAfter("<spine").substringBefore("</spine>")
                assertTrue(spine.contains("idref=\"nav\""))
                assertTrue(spine.contains("idref=\"title\""))
                assertTrue(spine.contains("idref=\"turn001\""))
                assertTrue(spine.contains("idref=\"turn002\""))

                val titlePage = readText(zip, "OEBPS/title.xhtml")
                for (label in listOf("Platform", "Model", "Created", "Messages", "Words", "Tokens")) {
                    assertTrue("metadata label $label", titlePage.contains(label))
                }
                assertTrue(titlePage.contains("summary line"))

                val turn1 = readText(zip, "OEBPS/turn001.xhtml")
                assertTrue(turn1.contains("User"))
                assertTrue(turn1.contains("&amp;"))
                assertTrue(turn1.contains("&lt;"))
                assertFalse(turn1.contains("<world>"))

                val turn2 = readText(zip, "OEBPS/turn002.xhtml")
                assertTrue(turn2.contains("Assistant"))
                assertTrue(turn2.contains("first think"))
                assertTrue(turn2.contains("println(&quot;x &lt; y&quot;)"))
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun epubRespectsDisabledOptionsAndSessionTitle() {
        val file = File.createTempFile("aicheatexporter-epub-", ".epub")
        try {
            val options = ExportOptions(
                format = ExportFormat.EPUB,
                includeMetadataTable = false,
                includeExecutiveSummary = false,
                includeCodeBlocks = false,
                convertToPersianDigits = false,
                customTitle = null
            )
            EpubGenerator.write(file, sampleSession(), "summary line", options)

            ZipFile(file).use { zip ->
                val opf = readText(zip, "OEBPS/content.opf")
                assertTrue(opf.contains("<dc:title>Session Title</dc:title>"))

                val titlePage = readText(zip, "OEBPS/title.xhtml")
                assertFalse(titlePage.contains("summary line"))

                val turn2 = readText(zip, "OEBPS/turn002.xhtml")
                assertFalse(turn2.contains("println"))
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun previewLinesReturnsNullForEpub() {
        assertNull(
            DocumentExporter.previewLines(
                sampleSession(),
                null,
                ExportOptions(format = ExportFormat.EPUB),
                5
            )
        )
    }
}
