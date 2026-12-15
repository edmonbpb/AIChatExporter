package com.example.data.model

import java.util.UUID

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

enum class TextDirection {
    RTL,
    LTR,
    MIXED
}

data class CodeSnippet(
    val id: String = UUID.randomUUID().toString(),
    val language: String = "plaintext",
    val code: String,
    val lineCount: Int = code.lines().size
)

enum class ImageAttachmentStatus {
    PENDING,
    DOWNLOADED,
    FAILED,
    MISSING
}

/**
 * An image referenced by a message. `remoteUrl` is the address the page gave (a URL or a ChatGPT
 * `image_asset_pointer` id), while `localPath` is the file on this device once downloaded;
 * nothing is uploaded.
 */
data class ChatImageAttachment(
    val id: String = UUID.randomUUID().toString(),
    val remoteUrl: String? = null,
    val localPath: String? = null,
    val altText: String = "",
    val status: ImageAttachmentStatus = ImageAttachmentStatus.PENDING
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val modelTag: String? = null,
    val direction: TextDirection = TextDirection.MIXED,
    val reasoning: String? = null, // e.g. for DeepSeek-R1 / thinking models
    val codeSnippets: List<CodeSnippet> = emptyList(),
    val attachments: List<ChatImageAttachment> = emptyList()
)
