package com.example.domain.parser

import com.example.data.model.PlatformPreset
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

/**
 * Pure helper functions for resolving chat image attachments to a downloadable URL.
 *
 * No Android imports and no network access here: callers pass in a `fetchJson` lambda when a
 * ChatGPT pointer needs a backend lookup. All whitespace handling is defensive because the input
 * comes from scraped pages.
 */
internal object ImageAssetResolver {

    private const val FILE_SERVICE_PREFIX = "file-service://"
    private const val SHARE_MARKER = "/share/"
    private const val SHARED_IMAGE_PREFIX = "shared-image://"

    private val FILE_ID_REGEX = Regex("^[A-Za-z0-9._-]+$")
    private val SHARE_ID_REGEX = Regex("^[A-Za-z0-9-]+$")

    private fun isHttp(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)

    /**
     * Returns the trimmed value when it is a direct `http` or `https` URL (scheme matched
     * case-insensitively), otherwise null.
     */
    fun directUrl(remoteUrl: String?): String? {
        val trimmed = remoteUrl?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        return if (isHttp(trimmed)) trimmed else null
    }

    /**
     * Extracts the file id from a ChatGPT `file-service://<id>` pointer. A bare `file-...` string
     * without the scheme is deliberately rejected so unrelated text is never turned into a file
     * request.
     */
    fun chatGptFileId(remoteUrl: String?): String? {
        val trimmed = remoteUrl?.trim() ?: return null
        if (!trimmed.startsWith(FILE_SERVICE_PREFIX)) return null
        val id = trimmed.substring(FILE_SERVICE_PREFIX.length)
        if (id.isBlank()) return null
        return if (FILE_ID_REGEX.matches(id)) id else null
    }

    /**
     * Extracts the conversation id from a ChatGPT share URL whose path contains `/share/`.
     * Returns the non-blank path segment right after `/share/`, without query/fragment and with
     * any trailing slash removed, when it matches the id character set.
     */
    fun chatGptShareId(shareUrl: String?): String? {
        val trimmed = shareUrl?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        val path = runCatching { URI(trimmed).path }.getOrNull() ?: return null
        val markerIndex = path.indexOf(SHARE_MARKER)
        if (markerIndex < 0) return null
        val afterMarker = path.substring(markerIndex + SHARE_MARKER.length)
        val segment = afterMarker.substringBefore('/')
        if (segment.isBlank()) return null
        return if (SHARE_ID_REGEX.matches(segment)) segment else null
    }

    /**
     * Builds the anonymous ChatGPT file download endpoint for a pointer and its share id.
     */
    fun chatGptResolveUrl(fileId: String, shareId: String): String {
        val encodedShareId = URLEncoder.encode(shareId, "UTF-8")
        return "https://chatgpt.com/backend-anon/files/download/$fileId" +
            "?post_id=&shared_conversation_id=$encodedShareId" +
            "&inline=false&download_intent=false"
    }

    /**
     * Pointer for a picture stored in a ChatGPT public share (`frame.fileAttachments[].sharedImage`):
     * `shared-image://<publicShareId>/<fileId>`. Both parts are validated; null when either fails.
     */
    fun chatGptSharedImagePointer(publicShareId: String?, fileId: String?): String? {
        val shareId = publicShareId?.trim().orEmpty()
        val file = fileId?.trim().orEmpty()
        if (!SHARE_ID_REGEX.matches(shareId) || !FILE_ID_REGEX.matches(file)) return null
        return "$SHARED_IMAGE_PREFIX$shareId/$file"
    }

    /**
     * Parses a `shared-image://<publicShareId>/<fileId>` pointer into its two parts; null for any
     * other shape, including malformed ids.
     */
    fun chatGptSharedImageTarget(remoteUrl: String?): Pair<String, String>? {
        val trimmed = remoteUrl?.trim() ?: return null
        if (!trimmed.startsWith(SHARED_IMAGE_PREFIX)) return null
        val rest = trimmed.substring(SHARED_IMAGE_PREFIX.length)
        val slash = rest.indexOf('/')
        if (slash <= 0 || slash >= rest.length - 1) return null
        val shareId = rest.substring(0, slash)
        val fileId = rest.substring(slash + 1)
        if (fileId.contains('/')) return null
        if (!SHARE_ID_REGEX.matches(shareId) || !FILE_ID_REGEX.matches(fileId)) return null
        return Pair(shareId, fileId)
    }

    /**
     * Anonymous JSON endpoint that answers with a signed `download_url` for a shared picture. The
     * caller must use the same cookie-carrying HTTP session that loaded the share page.
     */
    fun chatGptSharedImageResolveUrl(shareId: String, fileId: String): String {
        val encodedShareId = URLEncoder.encode(shareId, "UTF-8")
        val encodedFileId = URLEncoder.encode(fileId, "UTF-8")
        return "https://chatgpt.com/backend-anon/share/$encodedShareId/file/$encodedFileId"
    }

    /**
     * Resolves an attachment's remote value to a direct download URL.
     *
     * Direct URLs pass through untouched without calling [fetchJson]. Only ChatGPT `shared-image://`
     * pointers and `file-service://` pointers with a share id trigger a lookup; the JSON body's
     * `download_url` is accepted only when it is an `http`/`https` URL. Any failure yields null.
     */
    fun resolveDownloadUrl(
        platform: PlatformPreset,
        remoteUrl: String?,
        shareUrl: String?,
        fetchJson: (String) -> String?
    ): String? {
        directUrl(remoteUrl)?.let { return it }
        if (platform != PlatformPreset.CHATGPT) return null
        chatGptSharedImageTarget(remoteUrl)?.let { (shareId, fileId) ->
            return resolveJsonDownloadUrl(chatGptSharedImageResolveUrl(shareId, fileId), fetchJson)
        }
        val fileId = chatGptFileId(remoteUrl) ?: return null
        val shareId = chatGptShareId(shareUrl) ?: return null
        return resolveJsonDownloadUrl(chatGptResolveUrl(fileId, shareId), fetchJson)
    }

    private fun resolveJsonDownloadUrl(endpoint: String, fetchJson: (String) -> String?): String? {
        val body = runCatching { fetchJson(endpoint) }.getOrNull() ?: return null
        if (body.isBlank()) return null
        val downloadUrl = runCatching { JSONObject(body).optString("download_url") }
            .getOrNull()
            ?.trim()
            ?: return null
        return directUrl(downloadUrl)
    }
}
