package com.example.domain.exporter

import com.example.data.model.ChatSession
import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.PlatformPreset
import com.example.domain.parser.ImageAssetResolver
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Resolves persistent `shared-image://<publicShareId>/<fileId>` pointers into fresh signed
 * download URLs at export time. Those signed URLs expire after a few minutes, so resolving them
 * here keeps saved sessions and restored drafts exportable long after the share was imported.
 */
class SharedImageAttachmentResolver(
    private val httpClient: OkHttpClient
) {

    fun resolve(session: ChatSession): ChatSession {
        val hasSharedPointers = session.messages.any { message ->
            message.attachments.any { attachment ->
                attachment.status == ImageAttachmentStatus.PENDING &&
                    ImageAssetResolver.chatGptSharedImageTarget(attachment.remoteUrl) != null
            }
        }
        if (!hasSharedPointers) return session

        val sessionClient = httpClient.newBuilder().cookieJar(MemoryCookieJar()).build()
        val seededShares = HashSet<String>()
        val resolvedByPointer = HashMap<String, String?>()

        val messages = session.messages.map { message ->
            if (message.attachments.isEmpty()) {
                message
            } else {
                message.copy(
                    attachments = message.attachments.map { attachment ->
                        val target = ImageAssetResolver.chatGptSharedImageTarget(attachment.remoteUrl)
                        val pointer = attachment.remoteUrl
                        if (attachment.status != ImageAttachmentStatus.PENDING ||
                            target == null ||
                            pointer == null
                        ) {
                            attachment
                        } else {
                            val resolved = if (resolvedByPointer.containsKey(pointer)) {
                                resolvedByPointer[pointer]
                            } else {
                                val (shareId, _) = target
                                if (seededShares.add(shareId)) {
                                    seedShareCookies(shareId, sessionClient)
                                }
                                val value = ImageAssetResolver.resolveDownloadUrl(
                                    platform = PlatformPreset.CHATGPT,
                                    remoteUrl = pointer,
                                    shareUrl = "https://chatgpt.com/share/$shareId"
                                ) { endpoint -> fetchJson(endpoint, sessionClient) }
                                resolvedByPointer[pointer] = value
                                value
                            }
                            if (resolved != null) attachment.copy(remoteUrl = resolved) else attachment
                        }
                    }
                )
            }
        }
        return session.copy(messages = messages)
    }

    /**
     * Loads the public share page once so its `oai-did` cookie lands in the session's jar; the
     * anonymous file endpoint answers 404 without that cookie. Failures are ignored here and the
     * lookup simply yields null.
     */
    private fun seedShareCookies(shareId: String, httpClient: OkHttpClient) {
        runCatching {
            val request = Request.Builder()
                .url("https://chatgpt.com/share/$shareId")
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "fa,en-US;q=0.9,en;q=0.8")
                .build()
            // BridgeInterceptor stores Set-Cookie into the jar as soon as the response arrives;
            // the HTML body itself is unused, so close the response without buffering it.
            httpClient.newCall(request).execute().use { }
        }
    }

    private fun fetchJson(url: String, httpClient: OkHttpClient): String? = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "application/json")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                null
            } else {
                val body = response.body ?: return@use null
                val reader = body.charStream()
                val builder = StringBuilder()
                val buffer = CharArray(8192)
                var total = 0
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_JSON_RESPONSE_CHARS) return@use null
                    builder.append(buffer, 0, read)
                }
                builder.toString()
            }
        }
    } catch (_: Exception) {
        null
    }

    private class MemoryCookieJar : CookieJar {
        private val cookies = mutableListOf<Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            this.cookies.removeAll { old ->
                cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path }
            }
            this.cookies.addAll(cookies)
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            cookies.filter { it.matches(url) }
    }

    private companion object {
        /** Upper bound on the ChatGPT file-resolve JSON body read by [fetchJson]. */
        const val MAX_JSON_RESPONSE_CHARS = 100_000
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
