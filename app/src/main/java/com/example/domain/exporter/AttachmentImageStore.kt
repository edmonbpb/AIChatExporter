package com.example.domain.exporter

import com.example.data.model.ChatImageAttachment
import com.example.data.model.ChatSession
import com.example.data.model.ImageAttachmentStatus
import com.example.domain.parser.ImageAssetResolver
import java.io.File

data class FetchedImage(val bytes: ByteArray, val contentType: String?)

/**
 * Downloads direct image URLs for a session's message attachments into [directory].
 *
 * Pure JVM: the caller supplies the network [fetch] function. Attachments that are already
 * downloaded to an existing file are left untouched; non-direct pointers (for example ChatGPT
 * `file-service://...` values) are marked FAILED because only direct URLs are fetched here.
 */
class AttachmentImageStore(
    private val directory: File,
    private val maxBytes: Int = 10 * 1024 * 1024
) {

    private data class StoredOutcome(
        val status: ImageAttachmentStatus,
        val localPath: String?
    )

    fun update(session: ChatSession, fetch: (String) -> FetchedImage?): ChatSession {
        val processed = HashMap<String, StoredOutcome>()
        val messages = session.messages.map { message ->
            if (message.attachments.isEmpty()) {
                message
            } else {
                message.copy(
                    attachments = message.attachments.map { attachment ->
                        updateAttachment(attachment, fetch, processed)
                    }
                )
            }
        }
        return session.copy(messages = messages)
    }

    private fun updateAttachment(
        attachment: ChatImageAttachment,
        fetch: (String) -> FetchedImage?,
        processed: MutableMap<String, StoredOutcome>
    ): ChatImageAttachment {
        val existingPath = attachment.localPath
        if (attachment.status == ImageAttachmentStatus.DOWNLOADED &&
            existingPath != null &&
            File(existingPath).exists()
        ) {
            return attachment
        }

        val directUrl = ImageAssetResolver.directUrl(attachment.remoteUrl)
            ?: return attachment.copy(status = ImageAttachmentStatus.FAILED)

        processed[directUrl]?.let { previous ->
            return attachment.copy(localPath = previous.localPath, status = previous.status)
        }

        val fetched = runCatching { fetch(directUrl) }.getOrNull()
        val bytes = fetched?.bytes
        if (fetched == null || bytes == null || bytes.isEmpty() || bytes.size > maxBytes) {
            processed[directUrl] = StoredOutcome(ImageAttachmentStatus.FAILED, null)
            return attachment.copy(localPath = null, status = ImageAttachmentStatus.FAILED)
        }

        val storedFile = storeBytes(attachment.id, bytes, fetched.contentType)
        if (storedFile == null) {
            processed[directUrl] = StoredOutcome(ImageAttachmentStatus.FAILED, null)
            return attachment.copy(localPath = null, status = ImageAttachmentStatus.FAILED)
        }

        val absolutePath = storedFile.absolutePath
        processed[directUrl] = StoredOutcome(ImageAttachmentStatus.DOWNLOADED, absolutePath)
        return attachment.copy(localPath = absolutePath, status = ImageAttachmentStatus.DOWNLOADED)
    }

    private fun storeBytes(rawId: String, bytes: ByteArray, contentType: String?): File? {
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) return null
        if (!directory.isDirectory) return null

        val extension = extensionFor(contentType, bytes)
        val fileName = sanitizeId(rawId) + "." + extension
        val target = File(directory, fileName)

        if (target.exists() && target.length() == bytes.size.toLong()) {
            return target
        }

        val temp = File(directory, fileName + ".tmp")
        return try {
            temp.writeBytes(bytes)
            if (temp.renameTo(target)) {
                target
            } else {
                if (target.exists()) target.delete()
                if (temp.renameTo(target)) {
                    target
                } else {
                    temp.delete()
                    null
                }
            }
        } catch (_: Exception) {
            temp.delete()
            null
        }
    }

    private fun sanitizeId(rawId: String): String {
        val filtered = buildString {
            for (ch in rawId) {
                val allowed = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                    ch == '_' || ch == '-'
                if (allowed) append(ch)
            }
        }
        val limited = filtered.take(40)
        return if (limited.isEmpty()) "image" else limited
    }

    private fun extensionFor(contentType: String?, bytes: ByteArray): String {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
        return when (mime) {
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> sniffExtension(bytes)
        }
    }

    private fun sniffExtension(bytes: ByteArray): String {
        if (matches(bytes, 0, 0x89, 0x50, 0x4E, 0x47)) return "png"
        if (matches(bytes, 0, 0xFF, 0xD8, 0xFF)) return "jpg"
        if (matches(bytes, 0, 0x47, 0x49, 0x46, 0x38)) return "gif"
        if (matches(bytes, 0, 0x52, 0x49, 0x46, 0x46) &&
            matches(bytes, 8, 0x57, 0x45, 0x42, 0x50)
        ) {
            return "webp"
        }
        return "img"
    }

    private fun matches(bytes: ByteArray, offset: Int, vararg expected: Int): Boolean {
        if (offset < 0 || offset + expected.size > bytes.size) return false
        for (index in expected.indices) {
            val actual = bytes[offset + index].toInt() and 0xFF
            if (actual != expected[index]) return false
        }
        return true
    }
}
