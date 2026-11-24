package com.example.exporter

import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.CodeSnippet
import com.example.data.model.ExportFormat
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.data.model.TextDirection
import com.example.domain.exporter.DocumentExporter
import com.example.domain.exporter.ExportOptions
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlPrintLayoutTest {

    private fun sampleSession(): ChatSession = ChatSession(
        id = "html-print-1",
        title = "HTML Print Containment",
        platform = PlatformPreset.CHATGPT,
        modelName = "gpt-4o",
        messages = listOf(
            ChatMessage(
                role = MessageRole.USER,
                content = "یک پیام نمونه برای بررسی چاپ",
                direction = TextDirection.RTL
            ),
            ChatMessage(
                role = MessageRole.ASSISTANT,
                content = "Response with code.",
                direction = TextDirection.LTR,
                codeSnippets = listOf(
                    CodeSnippet(
                        language = "kotlin",
                        code = "val veryLongLine = \"" + "x".repeat(200) + "\""
                    )
                )
            )
        )
    )

    @Test
    fun htmlCentersMainAndSummaryAt780pxAndDefinesPrintContainment() {
        val html = DocumentExporter.buildHtmlText(
            session = sampleSession(),
            distillationContent = "خلاصه آزمایشی",
            options = ExportOptions(format = ExportFormat.HTML)
        )

        assertTrue(
            "section.summary must use max-width: 780px; width: 100%; margin-inline: auto;",
            Regex("""section\.summary\s*\{[^}]*max-width:\s*780px;[^}]*width:\s*100%;[^}]*margin-inline:\s*auto;""")
                .containsMatchIn(html)
        )
        assertTrue(
            "main must use max-width: 780px; width: 100%; margin-inline: auto;",
            Regex("""main\s*\{[^}]*max-width:\s*780px;[^}]*width:\s*100%;[^}]*margin-inline:\s*auto;""")
                .containsMatchIn(html)
        )
        assertTrue(
            "@media print block must be present",
            html.contains("@media print")
        )
        val printSection = html.substringAfter("@media print")
        assertTrue(
            "@media print must repeat centered 780px width limit",
            printSection.contains("max-width: 780px") && printSection.contains("margin-inline: auto")
        )
        assertTrue(
            "@media print must wrap pre blocks",
            Regex("""pre\s*\{[^}]*white-space:\s*pre-wrap;[^}]*overflow-wrap:\s*anywhere;""")
                .containsMatchIn(printSection)
        )
        assertTrue(
            "@media print must constrain tables",
            Regex("""table\s*\{[^}]*max-width:\s*100%;[^}]*table-layout:\s*fixed;""")
                .containsMatchIn(printSection)
        )
    }
}
