# Phase 10 contract - ChatGPT Octane shared-image attachments (2026-12-17)

Shared contract for implementer agents. Read this whole file before editing.

## Background (measured on a live share page on 2026-12-17)

Share page `https://chatgpt.com/share/6b2446b6-5a14-83e9-aa57-c3cad3416d14` carries its
conversation in `<script id="octane-conversation-transcript" type="application/json">`.
One user row has empty `frame.text` and this in `frame.fileAttachments`:

```json
{"kind":"image","name":"<persian: uploaded picture>","key":"masked-0",
 "sharedImage":{"fileId":"file_00000000fa6481f4ba52a0103b445a76",
                "publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14",
                "messageId":"bbb2134f-63dd-4f40-8b0b-c41443b85b5e"}}
```

There is no `image_asset_pointer` anywhere. The picture is fetched with a two-step anonymous
lookup, measured working with curl:

1. GET the share page so the response sets the `oai-did` cookie.
2. GET `https://chatgpt.com/backend-anon/share/<publicShareId>/file/<fileId>` with that cookie
   and `Accept: application/json`; the JSON body has `status: "success"` and a signed
   `download_url` (oaiusercontent.com, valid about 5 minutes), plus `mime_type` and
   `file_size_bytes`.
3. GET `download_url` returns the image bytes (webp for the measured link).

Without the `oai-did` cookie step 2 answers 404 `shared_conversation_inaccessible`.
The `OAI-Session-Id` header is NOT required; the cookie alone is enough.

## Rules for every agent

- Edit ONLY the files listed for your item. Do not touch any other file.
- Never run `gradlew`, `adb`, emulator, `git add/commit/push`, or any device command.
  `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` is allowed.
- Use the `read` and `edit` tools for every change; never retype Persian text by hand.
  This contract is ASCII-only on purpose: use `\uXXXX` escapes where a Persian literal is needed.
- Keep comments short and factual. Never write the character sequence slash-star inside a
  comment or KDoc.
- No new Android permissions, no new Gradle dependencies, no config changes.
- Report: exact files changed, what each edit did, what you did not do, anything you guessed.

---

## Item 10A - resolver pointers + Octane attachment parsing + unit tests (agent 1)

Files you own:

- `app/src/main/java/com/example/domain/parser/ImageAssetResolver.kt`
- `app/src/main/java/com/example/domain/parser/ChatGptStreamDecoder.kt`
- `app/src/test/java/com/example/ImageAssetResolverTest.kt`
- `app/src/test/java/com/example/ChatGptOctaneImageAttachmentTest.kt` (new file)

### 1. `ImageAssetResolver.kt`

Add this constant next to `SHARE_ID_REGEX`:

```kotlin
    private const val SHARED_IMAGE_PREFIX = "shared-image://"
```

Add these three functions right after `chatGptResolveUrl`:

```kotlin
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
```

In `resolveDownloadUrl`, directly after `if (platform != PlatformPreset.CHATGPT) return null`,
add the shared-image branch, and replace the existing JSON-reading tail with one shared helper.
The whole function must end up exactly like this (KDoc above it: keep it, but replace the sentence
"Only ChatGPT pointers with both a file id and a share id trigger a lookup" with
"Only ChatGPT `shared-image://` pointers and `file-service://` pointers with a share id trigger a lookup"):

```kotlin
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
```

### 2. `ChatGptStreamDecoder.kt` - parse Octane shared images

In `decodeOctaneJson`, the loop body currently computes `body`, then `val content = body.trim()`,
then `if (content.isBlank()) { ... continue }`, then `turns.add(ExtractedTurn(role = ..., content = content))`.
Change only inside that loop so it reads:

```kotlin
            val attachments = octaneImageAttachments(frame)
            val content = body.trim()
            if (content.isBlank() && attachments.isEmpty()) {
                // A visible assistant row whose text could not be carried is a real loss, not chrome.
                if (role == "assistant") rejectedTurns++
                continue
            }
            turns.add(
                ExtractedTurn(
                    role = if (role == "assistant") MessageRole.ASSISTANT else MessageRole.USER,
                    content = content,
                    attachments = attachments
                )
            )
```

Add this private helper right after `decodeOctaneJson` (before `htmlUnescape`):

```kotlin
    /**
     * Pictures carried by an Octane row: `frame.fileAttachments[]` entries whose `kind` is `image`
     * and whose `sharedImage` names both the public share and the file. Each becomes a pending
     * `shared-image://` pointer that ImageAssetResolver later resolves through the share file endpoint.
     */
    private fun octaneImageAttachments(frame: JSONObject): List<ChatImageAttachment> {
        val items = frame.optJSONArray("fileAttachments") ?: return emptyList()
        val attachments = mutableListOf<ChatImageAttachment>()
        val seen = hashSetOf<String>()
        for (i in 0 until items.length()) {
            val item = items.opt(i) as? JSONObject ?: continue
            if (!text(item.opt("kind")).orEmpty().equals("image", ignoreCase = true)) continue
            val shared = item.optJSONObject("sharedImage") ?: continue
            val pointer = ImageAssetResolver.chatGptSharedImagePointer(
                text(shared.opt("publicShareId")),
                text(shared.opt("fileId"))
            ) ?: continue
            if (!seen.add(pointer)) continue
            attachments.add(
                ChatImageAttachment(
                    remoteUrl = pointer,
                    altText = text(item.opt("name")).orEmpty(),
                    status = ImageAttachmentStatus.PENDING
                )
            )
        }
        return attachments
    }
```

`ChatImageAttachment` and `ImageAttachmentStatus` are already imported at the top of this file.
`text(...)` is already a private helper at the bottom of the object. Do not touch anything else.

### 3. Tests

#### 3a. Append to `app/src/test/java/com/example/ImageAssetResolverTest.kt`

Add these tests just before the final closing brace of the class:

```kotlin
    // ---- shared-image pointers ----

    @Test
    fun sharedImagePointerBuildsAndParses() {
        val pointer = ImageAssetResolver.chatGptSharedImagePointer(
            "6b2446b6-5a14-83e9-aa57-c3cad3416d14",
            "file_00000000fa6481f4ba52a0103b445a76"
        )
        assertEquals(
            "shared-image://6b2446b6-5a14-83e9-aa57-c3cad3416d14/file_00000000fa6481f4ba52a0103b445a76",
            pointer
        )
        assertEquals(
            Pair("6b2446b6-5a14-83e9-aa57-c3cad3416d14", "file_00000000fa6481f4ba52a0103b445a76"),
            ImageAssetResolver.chatGptSharedImageTarget(pointer)
        )
    }

    @Test
    fun sharedImagePointerRejectsInvalidIdsAndShapes() {
        assertNull(ImageAssetResolver.chatGptSharedImagePointer(null, "file-AAA"))
        assertNull(ImageAssetResolver.chatGptSharedImagePointer("abc_123", "file-AAA"))
        assertNull(ImageAssetResolver.chatGptSharedImagePointer("abc-123", "bad file"))
        assertNull(ImageAssetResolver.chatGptSharedImagePointer("abc-123", ""))
        assertNull(ImageAssetResolver.chatGptSharedImageTarget(null))
        assertNull(ImageAssetResolver.chatGptSharedImageTarget(""))
        assertNull(ImageAssetResolver.chatGptSharedImageTarget("file-service://file-AAA"))
        assertNull(ImageAssetResolver.chatGptSharedImageTarget("shared-image://abc-123"))
        assertNull(ImageAssetResolver.chatGptSharedImageTarget("shared-image://abc-123/"))
        assertNull(ImageAssetResolver.chatGptSharedImageTarget("shared-image://abc-123/file-AAA/extra"))
        assertNull(ImageAssetResolver.chatGptSharedImageTarget("shared-image://abc_123/file-AAA"))
        assertEquals(
            "https://chatgpt.com/backend-anon/share/abc-123/file/file-AAA",
            ImageAssetResolver.chatGptSharedImageResolveUrl("abc-123", "file-AAA")
        )
    }

    @Test
    fun directUrlRejectsSharedImagePointer() {
        assertNull(
            ImageAssetResolver.directUrl("shared-image://abc-123/file-AAA")
        )
    }

    @Test
    fun resolveDownloadUrlResolvesSharedImagePointerThroughShareEndpoint() {
        var seenEndpoint: String? = null
        val expectedEndpoint = ImageAssetResolver.chatGptSharedImageResolveUrl(
            "6b2446b6-5a14-83e9-aa57-c3cad3416d14",
            "file_00000000fa6481f4ba52a0103b445a76"
        )
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "shared-image://6b2446b6-5a14-83e9-aa57-c3cad3416d14/file_00000000fa6481f4ba52a0103b445a76",
            shareUrl = "https://chatgpt.com/share/other-123",
            fetchJson = { endpoint ->
                seenEndpoint = endpoint
                "{\"status\":\"success\",\"download_url\":\"https://sdm.example.com/a.webp\"}"
            }
        )
        assertEquals("https://sdm.example.com/a.webp", result)
        assertEquals(expectedEndpoint, seenEndpoint)
    }

    @Test
    fun resolveDownloadUrlReturnsNullWhenSharedImageJsonHasNoDownloadUrl() {
        var calls = 0
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "shared-image://abc-123/file-AAA",
            shareUrl = "https://chatgpt.com/share/abc-123",
            fetchJson = { _ ->
                calls += 1
                "{\"status\":\"error\"}"
            }
        )
        assertNull(result)
        assertEquals(1, calls)
        assertNull(
            ImageAssetResolver.resolveDownloadUrl(
                platform = PlatformPreset.CLAUDE,
                remoteUrl = "shared-image://abc-123/file-AAA",
                shareUrl = "https://chatgpt.com/share/abc-123",
                fetchJson = { _ -> "{\"download_url\":\"https://sdm.example.com/a.webp\"}" }
            )
        )
    }
```

#### 3b. Create `app/src/test/java/com/example/ChatGptOctaneImageAttachmentTest.kt`

Exact content (ASCII only; `\u` escapes must stay as written):

```kotlin
package com.example

import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.MessageRole
import com.example.domain.parser.ChatGptStreamDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGptOctaneImageAttachmentTest {

    private val uploadedAlt = "\u062a\u0635\u0648\u06cc\u0631\u06cc \u0628\u0627\u0631\u06af\u0630\u0627\u0631\u06cc \u0634\u062f"

    private val transcript = """{"rows":[
        {"key":"r1","frame":{"role":"user","text":"first question"}},
        {"key":"r2","frame":{"role":"assistant"},"source":{"markdown":"first answer"}},
        {"key":"r3","frame":{"role":"user","text":"","fileAttachments":[
            {"kind":"image","name":"\u062a\u0635\u0648\u06cc\u0631\u06cc \u0628\u0627\u0631\u06af\u0630\u0627\u0631\u06cc \u0634\u062f","key":"masked-0",
             "sharedImage":{"fileId":"file_00000000fa6481f4ba52a0103b445a76","publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14","messageId":"bbb2134f-63dd-4f40-8b0b-c41443b85b5e"}},
            {"kind":"file","name":"notes.txt","sharedImage":{"fileId":"file_OTHER","publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14"}},
            {"kind":"image","name":"broken image"}
        ]}},
        {"key":"r4","frame":{"role":"assistant"},"source":{"markdown":"second answer"}}
    ]}"""

    @Test
    fun octaneSharedImageAttachmentBecomesPendingPointerAndKeepsImageOnlyTurn() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeOctaneJson(transcript, "Octane image fixture"))
        assertEquals(4, payload.turns.size)
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER, MessageRole.ASSISTANT),
            payload.turns.map { it.role }
        )
        val imageTurn = payload.turns[2]
        assertEquals("", imageTurn.content)
        assertEquals(1, imageTurn.attachments.size)
        val attachment = imageTurn.attachments.single()
        assertEquals(
            "shared-image://6b2446b6-5a14-83e9-aa57-c3cad3416d14/file_00000000fa6481f4ba52a0103b445a76",
            attachment.remoteUrl
        )
        assertEquals(uploadedAlt, attachment.altText)
        assertEquals(ImageAttachmentStatus.PENDING, attachment.status)
        assertTrue(payload.turns[0].attachments.isEmpty())
        assertTrue(payload.turns[1].attachments.isEmpty())
        assertTrue(payload.turns[3].attachments.isEmpty())
        assertEquals(0, payload.rejectedTurns)
    }

    @Test
    fun duplicateSharedImagePointerInOneMessageIsKeptOnce() {
        val duplicate = """{"rows":[
            {"frame":{"role":"user","text":"","fileAttachments":[
                {"kind":"image","name":"a","sharedImage":{"fileId":"file_00000000fa6481f4ba52a0103b445a76","publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14"}},
                {"kind":"IMAGE","name":"b","sharedImage":{"fileId":"file_00000000fa6481f4ba52a0103b445a76","publicShareId":"6b2446b6-5a14-83e9-aa57-c3cad3416d14"}}
            ]}},
            {"frame":{"role":"assistant"},"source":{"markdown":"answer"}}
        ]}"""
        val payload = requireNotNull(ChatGptStreamDecoder.decodeOctaneJson(duplicate, "dup"))
        assertEquals(1, payload.turns.size + payload.turns.size - 1)
        assertEquals(2, payload.turns.size)
        assertEquals(1, payload.turns[0].attachments.size)
    }
}
```

Wait: the `duplicate` transcript has 2 turns, so the line `assertEquals(1, payload.turns.size + payload.turns.size - 1)`
is a silly tautology - write it simply as:

```kotlin
        val payload = requireNotNull(ChatGptStreamDecoder.decodeOctaneJson(duplicate, "dup"))
        assertEquals(2, payload.turns.size)
        assertEquals(1, payload.turns[0].attachments.size)
```

### 4. Run the allowed check

Run: `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`
and report the result (`findings=0` expected). Do NOT run gradle.

---

## Item 10B - cookie-carrying resolution in SharedLinkExtractor (agent 2)

Files you own:

- `app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt`

Depend on Item 10A's API (written by another agent; do not edit that file):
`ImageAssetResolver.chatGptSharedImageTarget(remoteUrl: String?): Pair<String, String>?`
returns non-null only for `shared-image://...` pointers.

### 1. Imports and cookie jar

Add these imports next to the existing `okhttp3.*` imports:

```kotlin
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
```

Add this private class and constant inside `object SharedLinkExtractor`, right after
`defaultHttpClient`:

```kotlin
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    /**
     * Minimal in-memory cookie jar: ChatGPT sets `oai-did` on the share page response and the
     * shared-image lookup endpoint refuses requests that do not carry that cookie back.
     */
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
```

### 2. `extractFromUrl` - use a cookie-carrying session client and pass it to resolution

Right after `val platform = detectPlatformFromUrl(cleanUrl)` add:

```kotlin
        // Share pages hand out an `oai-did` cookie that the shared-image lookup endpoint requires; a
        // private jar on a copy of the client keeps that cookie between the page fetch and the lookup.
        val cookieJar = MemoryCookieJar()
        val sessionClient = httpClient.newBuilder().cookieJar(cookieJar).build()
```

Then replace the three fetch calls inside `extractFromUrl` so they pass `sessionClient`:

- `tryDirectFetch(cleanUrl, 1, onProgress, sessionClient)`
- `tryFetchJinaReader(cleanUrl, 2, onProgress, sessionClient)`
- `tryFetchAllOrigins(cleanUrl, 3, onProgress, sessionClient)`

and replace ALL six calls to `safeResolveSessionImages(session, platform, cleanUrl)` /
`safeResolveSessionImages(capturedSession, platform, cleanUrl)` in `extractFromUrl` with the
five-argument form `safeResolveSessionImages(..., platform, cleanUrl, sessionClient, cookieJar)`.

### 3. `safeResolveSessionImages`, `resolveSessionImages`, `seedShareCookies`, `getText`

Replace `safeResolveSessionImages` with:

```kotlin
    private fun safeResolveSessionImages(
        session: ChatSession,
        platform: PlatformPreset,
        cleanUrl: String,
        httpClient: OkHttpClient,
        cookieJar: CookieJar
    ): ChatSession = runCatching {
        resolveSessionImages(session, platform, cleanUrl, httpClient, cookieJar)
    }.getOrDefault(session)
```

In `resolveSessionImages`, add the two parameters `httpClient: OkHttpClient, cookieJar: CookieJar`
to its signature. After the existing `if (!hasPendingNonDirect) return session` line, add:

```kotlin
        val hasPendingSharedImage = session.messages.any { message ->
            message.attachments.any { attachment ->
                attachment.status == ImageAttachmentStatus.PENDING &&
                    ImageAssetResolver.chatGptSharedImageTarget(attachment.remoteUrl) != null
            }
        }
        if (hasPendingSharedImage && platform == PlatformPreset.CHATGPT) {
            seedShareCookies(cleanUrl, httpClient, cookieJar)
        }
```

Then in the same function, change the resolve call from `) { endpoint -> getText(endpoint) }` to
`) { endpoint -> getText(endpoint, httpClient) }`.

Add this helper just before `getText`:

```kotlin
    /**
     * Loads the public share page once so its `oai-did` cookie lands in [cookieJar]; the anonymous
     * shared-image endpoint answers 404 without it. Any failure is ignored - the attachment simply
     * stays unresolved and turns FAILED.
     */
    private fun seedShareCookies(url: String, httpClient: OkHttpClient, cookieJar: CookieJar) {
        val shareUrl = runCatching { url.toHttpUrlOrNull() }.getOrNull() ?: return
        if (cookieJar.loadForRequest(shareUrl).any { it.name == "oai-did" }) return
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "fa,en-US;q=0.9,en;q=0.8")
                .build()
            httpClient.newCall(request).execute().use { response -> response.body?.string() }
        }
    }
```

Replace `getText(url: String)` with:

```kotlin
    private fun getText(url: String, httpClient: OkHttpClient): String? {
        return try {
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
                        if (total > MAX_RESOLVE_RESPONSE_CHARS) return@use null
                        builder.append(buffer, 0, read)
                    }
                    builder.toString()
                }
            }
        } catch (_: Exception) {
            null
        }
    }
```

Do not change any other function in this file (tier behavior, diagnostics, copy stay as they are).

### 4. Run the allowed check

Run: `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`
and report the result (`findings=0` expected). Do NOT run gradle.
