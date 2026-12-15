package com.example.domain.exporter

import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.MessageRole
import com.example.domain.bidi.AlignSide
import com.example.domain.bidi.BidiEngine
import com.example.domain.bidi.paragraphSide
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes a conversation as an EPUB 3.0 e-book: a ZIP package with an uncompressed `mimetype`
 * entry first, an OPF package document, navigation, a title page, one XHTML page per turn, and
 * one shared stylesheet. Pure JVM only, shared by every platform.
 */
internal object EpubGenerator {

    private const val MIMETYPE_CONTENT = "application/epub+zip"
    private const val XHTML_MEDIA_TYPE = "application/xhtml+xml"
    private const val MAX_IMAGE_BYTES = 5 * 1024 * 1024

    private data class EmbeddedImage(
        val turn: Int,
        val id: String,
        val href: String,
        val mediaType: String,
        val bytes: ByteArray,
        val altText: String
    )

    fun write(
        file: File,
        session: ChatSession,
        distillationContent: String?,
        options: ExportOptions
    ) {
        val title = options.customTitle ?: session.title
        val bookId = "urn:uuid:" + session.id.ifBlank { UUID.randomUUID().toString() }
        val modified = utcTimestamp(System.currentTimeMillis())
        val shown: (String) -> String = { value ->
            if (options.convertToPersianDigits) BidiEngine.toPersianDigits(value) else value
        }
        val num: (Int) -> String = { value -> shown(value.toString()) }
        val images = collectImages(session)

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            writeMimetype(zip)
            writeEntry(zip, "META-INF/container.xml", containerXml())
            writeEntry(zip, "OEBPS/content.opf", contentOpf(bookId, title, modified, session, images))
            writeEntry(zip, "OEBPS/nav.xhtml", navXhtml(title, session, num))
            writeEntry(zip, "OEBPS/style.css", STYLE_CSS)
            writeEntry(
                zip,
                "OEBPS/title.xhtml",
                titleXhtml(title, session, distillationContent, options, shown, num)
            )
            session.messages.forEachIndexed { index, message ->
                val turn = index + 1
                val turnImages = images.filter { it.turn == turn }
                writeEntry(zip, "OEBPS/${turnId(turn)}.xhtml", turnXhtml(turn, message, options, num, turnImages))
            }
            images.forEach { image ->
                writeBinaryEntry(zip, "OEBPS/${image.href}", image.bytes)
            }
        }
    }

    private fun collectImages(session: ChatSession): List<EmbeddedImage> {
        val images = mutableListOf<EmbeddedImage>()
        var counter = 0
        session.messages.forEachIndexed { index, message ->
            for (attachment in message.attachments) {
                if (attachment.status != ImageAttachmentStatus.DOWNLOADED) continue
                val localPath = attachment.localPath ?: continue
                val source = File(localPath)
                if (!source.isFile) continue
                val length = source.length()
                if (length <= 0L || length > MAX_IMAGE_BYTES) continue
                val extension = source.extension.lowercase(Locale.US)
                val mediaType = when (extension) {
                    "png" -> "image/png"
                    "jpg", "jpeg" -> "image/jpeg"
                    "gif" -> "image/gif"
                    "webp" -> "image/webp"
                    else -> continue
                }
                val bytes = runCatching { source.readBytes() }.getOrNull() ?: continue
                if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) continue
                counter += 1
                val id = "img" + String.format(Locale.US, "%03d", counter)
                images.add(
                    EmbeddedImage(
                        turn = index + 1,
                        id = id,
                        href = "images/$id.$extension",
                        mediaType = mediaType,
                        bytes = bytes,
                        altText = attachment.altText
                    )
                )
            }
        }
        return images
    }

    private fun turnId(turn: Int): String = "turn" + String.format(Locale.US, "%03d", turn)

    private fun writeBinaryEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        try {
            zip.write(bytes)
        } finally {
            zip.closeEntry()
        }
    }

    private fun writeMimetype(zip: ZipOutputStream) {
        val bytes = MIMETYPE_CONTENT.toByteArray(Charsets.US_ASCII)
        val crc = CRC32()
        crc.update(bytes)
        val entry = ZipEntry("mimetype")
        entry.method = ZipEntry.STORED
        entry.size = bytes.size.toLong()
        entry.compressedSize = bytes.size.toLong()
        entry.crc = crc.value
        zip.putNextEntry(entry)
        try {
            zip.write(bytes)
        } finally {
            zip.closeEntry()
        }
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        try {
            zip.write(content.toByteArray(Charsets.UTF_8))
        } finally {
            zip.closeEntry()
        }
    }

    private fun containerXml(): String = buildString {
        appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        appendLine("<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">")
        appendLine("  <rootfiles>")
        appendLine("    <rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/>")
        appendLine("  </rootfiles>")
        appendLine("</container>")
    }

    private fun contentOpf(
        bookId: String,
        title: String,
        modified: String,
        session: ChatSession,
        images: List<EmbeddedImage>
    ): String = buildString {
        appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        appendLine("<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"book-id\" xml:lang=\"fa\">")
        appendLine("  <metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">")
        appendLine("    <dc:identifier id=\"book-id\">${escapeXml(bookId)}</dc:identifier>")
        appendLine("    <dc:title>${escapeXml(title)}</dc:title>")
        appendLine("    <dc:language>fa</dc:language>")
        appendLine("    <dc:creator>AIChatExporter</dc:creator>")
        appendLine("    <meta property=\"dcterms:modified\">$modified</meta>")
        appendLine("  </metadata>")
        appendLine("  <manifest>")
        appendLine("    <item id=\"nav\" href=\"nav.xhtml\" media-type=\"$XHTML_MEDIA_TYPE\" properties=\"nav\"/>")
        appendLine("    <item id=\"css\" href=\"style.css\" media-type=\"text/css\"/>")
        appendLine("    <item id=\"title\" href=\"title.xhtml\" media-type=\"$XHTML_MEDIA_TYPE\"/>")
        session.messages.indices.forEach { index ->
            val id = turnId(index + 1)
            appendLine("    <item id=\"$id\" href=\"$id.xhtml\" media-type=\"$XHTML_MEDIA_TYPE\"/>")
        }
        images.forEach { image ->
            appendLine("    <item id=\"${image.id}\" href=\"${image.href}\" media-type=\"${image.mediaType}\"/>")
        }
        appendLine("  </manifest>")
        appendLine("  <spine>")
        appendLine("    <itemref idref=\"nav\"/>")
        appendLine("    <itemref idref=\"title\"/>")
        session.messages.indices.forEach { index ->
            appendLine("    <itemref idref=\"${turnId(index + 1)}\"/>")
        }
        appendLine("  </spine>")
        appendLine("</package>")
    }

    private fun xhtmlPage(heading: String, body: String): String = buildString {
        appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        appendLine("<!DOCTYPE html>")
        appendLine("<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\" dir=\"rtl\" xml:lang=\"fa\" lang=\"fa\">")
        appendLine("<head>")
        appendLine("  <meta charset=\"utf-8\"/>")
        appendLine("  <title>${escapeXml(heading)}</title>")
        appendLine("  <link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/>")
        appendLine("</head>")
        appendLine("<body>")
        append(body)
        appendLine()
        appendLine("</body>")
        appendLine("</html>")
    }

    private fun navXhtml(title: String, session: ChatSession, num: (Int) -> String): String {
        val body = buildString {
            appendLine("<nav epub:type=\"toc\" id=\"toc\">")
            appendLine("  <h1>Contents</h1>")
            appendLine("  <ol>")
            appendLine("    <li><a href=\"title.xhtml\">${escapeXml(title)}</a></li>")
            session.messages.forEachIndexed { index, message ->
                val turn = index + 1
                val roleLabel = if (message.role == MessageRole.USER) "User" else "Assistant"
                appendLine("    <li><a href=\"${turnId(turn)}.xhtml\">Turn ${num(turn)} - $roleLabel</a></li>")
            }
            appendLine("  </ol>")
            appendLine("</nav>")
        }
        return xhtmlPage(title, body)
    }

    private fun titleXhtml(
        title: String,
        session: ChatSession,
        distillationContent: String?,
        options: ExportOptions,
        shown: (String) -> String,
        num: (Int) -> String
    ): String {
        val body = buildString {
            appendLine("<h1>${escapeXml(title)}</h1>")
            if (options.includeMetadataTable) {
                appendLine("<dl class=\"meta\">")
                appendLine("  <dt>Platform</dt><dd>${escapeXml(session.platform.displayName)}</dd>")
                appendLine("  <dt>Model</dt><dd>${escapeXml(session.modelName)}</dd>")
                appendLine("  <dt>Created</dt><dd>${escapeXml(shown(createdTimestamp(session.createdAt)))}</dd>")
                appendLine("  <dt>Messages</dt><dd>${num(session.messages.size)}</dd>")
                appendLine("  <dt>Words</dt><dd>${num(session.totalWords)}</dd>")
                appendLine("  <dt>Tokens</dt><dd>${num(session.tokenEstimate)}</dd>")
                appendLine("</dl>")
            }
            if (options.includeExecutiveSummary && !distillationContent.isNullOrBlank()) {
                appendLine("<h2>Summary</h2>")
                val direction = BidiEngine.detectDirection(distillationContent)
                distillationContent.lineSequence()
                    .filter { it.isNotBlank() }
                    .forEach { line ->
                        val dir = if (paragraphSide(direction, line) == AlignSide.RIGHT) "rtl" else "ltr"
                        appendLine("<p dir=\"$dir\">${escapeXml(line.trim())}</p>")
                    }
            }
        }
        return xhtmlPage(title, body)
    }

    private fun turnXhtml(
        turn: Int,
        message: ChatMessage,
        options: ExportOptions,
        num: (Int) -> String,
        images: List<EmbeddedImage>
    ): String {
        val isUser = message.role == MessageRole.USER
        val roleClass = if (isUser) "user" else "assistant"
        val roleLabel = if (isUser) "User" else "Assistant"
        val body = buildString {
            appendLine("<section class=\"turn $roleClass\">")
            appendLine("  <h2>$roleLabel <span class=\"num\">#${num(turn)}</span></h2>")
            if (!message.reasoning.isNullOrBlank()) {
                appendLine("  <div class=\"reasoning\"><h3>Reasoning</h3><pre>${escapeXml(message.reasoning)}</pre></div>")
            }
            message.content.lineSequence()
                .filter { it.isNotBlank() }
                .forEach { line ->
                    val dir = if (paragraphSide(message.direction, line) == AlignSide.RIGHT) "rtl" else "ltr"
                    appendLine("  <p dir=\"$dir\">${escapeXml(line.trim())}</p>")
                }
            if (options.includeCodeBlocks) {
                message.codeSnippets.forEach { snippet ->
                    val language = sanitizeLanguage(snippet.language)
                    appendLine("  <pre class=\"code\"><code class=\"language-${escapeXml(language)}\">${escapeXml(snippet.code)}</code></pre>")
                }
            }
            images.forEach { image ->
                appendLine("  <figure class=\"image\"><img src=\"${image.href}\" alt=\"${escapeXml(image.altText)}\"/></figure>")
            }
            appendLine("</section>")
        }
        return xhtmlPage("Turn ${num(turn)} - $roleLabel", body)
    }

    private fun sanitizeLanguage(language: String): String =
        language.replace(Regex("[^A-Za-z0-9_+#.-]"), "").ifBlank { "plaintext" }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun utcTimestamp(now: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(now))

    private fun createdTimestamp(createdAt: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(createdAt))

    private const val STYLE_CSS = """
body {
  direction: rtl;
  text-align: right;
  font-family: "Vazirmatn", "Segoe UI", Tahoma, sans-serif;
  line-height: 1.85;
  max-width: 42em;
  margin: 0 auto;
  padding: 1em;
  color: #0f172a;
  background: #f8fafc;
}
h1, h2, h3 { line-height: 1.4; }
dl.meta dt { font-weight: bold; margin-top: 0.4em; }
dl.meta dd { margin: 0 0 0.4em 0; }
.turn {
  border: 1px solid #cbd5e1;
  border-inline-start: 4px solid #4f46e5;
  border-radius: 8px;
  padding: 0.8em 1em;
  margin: 0 0 1em 0;
  background: #ffffff;
}
.turn.user { border-inline-start-color: #16a34a; }
.reasoning {
  background: #f1f5f9;
  color: #64748b;
  border-radius: 6px;
  padding: 0.5em 0.8em;
  margin: 0 0 0.8em 0;
  font-size: 0.9em;
}
.reasoning h3 { margin: 0 0 0.3em 0; font-size: 0.95em; }
pre, .code {
  direction: ltr;
  text-align: left;
  font-family: "DejaVu Sans Mono", Consolas, monospace;
  font-size: 0.9em;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  background: #0f172a;
  color: #e2e8f0;
  padding: 0.8em;
  border-radius: 6px;
}
.reasoning pre {
  background: transparent;
  color: inherit;
  padding: 0;
}
p { margin: 0 0 0.6em 0; }
.image img { max-width: 100%; height: auto; }
"""
}
