# Phase 11 contract — keep the shared-image pointer stable and resolve it at export time

## Context (measured, do not re-derive)

ChatGPT shared-image attachments are parsed as a stable pointer
`shared-image://<publicShareId>/<fileId>` (Phase 10A). The anonymous lookup endpoint
`https://chatgpt.com/backend-anon/share/<shareId>/file/<fileId>` (Accept: application/json)
returns a `download_url` on `oaiusercontent.com` that expires after ~5 minutes (observed:
`se=2026-12-18T06:31:27Z`, export at `06:31:43Z` failed).

Phase 10B made `SharedLinkExtractor.resolveSessionImages` replace the stable pointer with that
short-lived signed URL immediately at import time. The signed URL then gets saved in the session
and `resume_draft.json`, so HTML/EPUB exports attempted a few minutes later fail to download the
image (HTML succeeded within 5 min, EPUB 2 min later was missing `OEBPS/images/`).

Fix: keep the `shared-image://` pointer untouched in extracted sessions and resolve it fresh in
`DocumentExporter.withLocalImages` right before every export.

## Files and ownership (one agent covers all of them)

1. `app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt` — revert 10B cookie
   seeding and stop resolving shared-image pointers during extraction.
2. `app/src/main/java/com/example/domain/exporter/SharedImageAttachmentResolver.kt` — NEW file.
3. `app/src/main/java/com/example/domain/exporter/DocumentExporter.kt` — call the new resolver
   before `AttachmentImageStore.update`.
4. `app/src/test/java/com/example/SharedImageAttachmentResolverTest.kt` — NEW file.

Do not edit any other file. Do not edit `ImageAssetResolver.kt` (its API is already final:
`chatGptSharedImageTarget(remoteUrl: String?): Pair<String, String>?`,
`resolveDownloadUrl(platform: PlatformPreset, remoteUrl: String?, shareUrl: String?, fetchJson: (String) -> String?): String?`).
Do not run gradle, adb, or git. Run only:
`powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`

## 1. `SharedLinkExtractor.kt`

### 1a. Restore extractor to plain non-cookie fetching

Remove everything added for cookie carrying:
- imports `okhttp3.Cookie`, `okhttp3.CookieJar`, `okhttp3.HttpUrl`, `okhttp3.HttpUrl.Companion.toHttpUrlOrNull`
- the `BROWSER_USER_AGENT` constant and the `MemoryCookieJar` class
- in `extractFromUrl`: the two lines creating `cookieJar` / `sessionClient`
- every `tryDirectFetch`, `tryFetchJinaReader`, `tryFetchAllOrigins` call passes `httpClient`
  again (not `sessionClient`)
- every `safeResolveSessionImages(...)` call (5 call sites) is back to the 3-argument form
  `(session, platform, cleanUrl)` (or `capturedSession`).
- `safeResolveSessionImages` / `resolveSessionImages` signatures are back to
  `(session, platform, cleanUrl)`.
- remove `seedShareCookies` entirely and the `hasPendingSharedImage` block that calls it.
- `getText(url: String)` no longer takes `httpClient`; it builds the request on
  `defaultHttpClient` with the SAME minimal headers as before Phase 10B (just `.url(url)`, no
  User-Agent / Accept overrides), and the `resolveDownloadUrl` call uses
  `{ endpoint -> getText(endpoint) }`.

### 1b. NEVER replace a shared-image pointer during extraction

A shared-image pointer is resolved at export time (item 2), so extraction must leave it as-is:

- `hasPendingNonDirect` only counts attachments that are `PENDING`, have
  `ImageAssetResolver.directUrl(attachment.remoteUrl) == null`, AND
  `ImageAssetResolver.chatGptSharedImageTarget(attachment.remoteUrl) == null`.
- In the per-attachment `map`, skip (return the attachment unchanged) when
  `ImageAssetResolver.chatGptSharedImageTarget(attachment.remoteUrl) != null` — add that to the
  early-return condition alongside the existing `status != PENDING` and `directUrl != null`
  checks.

Net effect: `file-service://` pointers keep resolving inside the extractor as before; only
`shared-image://` pointers stay pending and untouched.

## 2. `SharedImageAttachmentResolver.kt` (new file, package `com.example.domain.exporter`)

```kotlin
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
class SharedImageAttachmentResolver(private val httpClient: OkHttpClient) {

    fun resolve(session: ChatSession): ChatSession {
        val hasSharedPointers = session.messages.any { message ->
            message.attachments.any { attachment ->
                attachment.status == ImageAttachmentStatus.PENDING &&
                    ImageAssetResolver.chatGptSharedImageTarget(attachment.remoteUrl) != null
            }
        }
        if (!hasSharedPointers) return session

        val cookieJar = MemoryCookieJar()
        val sessionClient = httpClient.newBuilder().cookieJar(cookieJar).build()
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
            httpClient.newCall(request).execute().use { response -> response.body?.string() }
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
                response.body?.string()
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
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
```

## 3. `DocumentExporter.kt`

In `withLocalImages(context: Context, session: ChatSession): ChatSession`, resolve the stable
pointers first, then hand the resolved session to `AttachmentImageStore`:

```kotlin
    private fun withLocalImages(context: Context, session: ChatSession): ChatSession {
        if (session.messages.none { it.attachments.isNotEmpty() }) return session
        return runCatching {
            val resolved = SharedImageAttachmentResolver(imageHttpClient).resolve(session)
            val store = AttachmentImageStore(File(context.filesDir, "attachments"))
            store.update(resolved, ::fetchImage)
        }.getOrElse { session }
    }
```

(Only that body changes plus the KDoc above it may mention resolving shared-image pointers first.)

## 4. `SharedImageAttachmentResolverTest.kt` (new file, package `com.example`)

Use an `OkHttpClient` with a single `Interceptor` (no network). Fixture constants:

```kotlin
private const val SHARE_ID = "6b2446b6-5a14-83e9-aa57-c3cad3416d14"
private const val FILE_ID = "file_00000000fa6481f4ba52a0103b445a76"
private const val POINTER = "shared-image://$SHARE_ID/$FILE_ID"
private const val SIGNED_URL = "https://sdmntprnortheu.oaiusercontent.com/files/test.webp?sig=abc"
```

Interceptor behavior:
- share page request (`url.encodedPath == "/share/$SHARE_ID"`): return code 200 HTML body with
  header `Set-Cookie: oai-did=test-did; Domain=chatgpt.com; Path=/`, record that no `Cookie`
  header was required.
- file endpoint (`url.encodedPath == "/backend-anon/share/$SHARE_ID/file/$FILE_ID"`): assert the
  request `Cookie` header contains `oai-did=test-did` and the `Accept` header is
  `application/json`; return code 200 HTML media type JSON body
  `{"status":"success","download_url":"$SIGNED_URL"}`.
- any other request: fail with `AssertionError`.

Test 1 `resolve_replacesSharedImagePointerWithFreshSignedUrl`:
- build session `ChatSession(id="s1", title="t", platform=PlatformPreset.CHATGPT, modelName="ChatGPT", messages=listOf(ChatMessage(id="m1", role=MessageRole.USER, content="", attachments=listOf(ChatImageAttachment(id="a1", remoteUrl=POINTER, altText="alt", status=ImageAttachmentStatus.PENDING)))))`
  (use only constructor parameters the data classes actually have — read
  `app/src/main/java/com/example/data/model/ChatSession.kt` and `ChatMessage.kt` first; defaults
  exist for timestamps etc.).
- `val out = SharedImageAttachmentResolver(client).resolve(session)`
- assert attachment `remoteUrl == SIGNED_URL`, `status == ImageAttachmentStatus.PENDING`,
  `altText == "alt"`, and the recorded request paths were exactly the share page then the file
  endpoint (in that order).

Test 2 `resolve_leavesSessionWithoutSharedImagePointersUntouched`:
- session with a direct-URL pending attachment (`https://example.com/a.png`) and one with no
  attachments; interceptor fails on any request; assert `resolve` returns the identical
  attachment remoteUrl and zero requests.

Imports needed in the test: `com.example.data.model.*` (ChatSession, ChatMessage, ChatImageAttachment,
ImageAttachmentStatus, MessageRole, PlatformPreset), `com.example.domain.exporter.SharedImageAttachmentResolver`,
`okhttp3.*` (`Interceptor`, `MediaType.Companion.toMediaType`, `OkHttpClient`, `Protocol`, `Response`,
`ResponseBody.Companion.toResponseBody`), `org.junit.Assert.*`, `org.junit.Test`.
(Plain ASCII only; no Persian literals.)

## Acceptance

- `tools\verify.ps1 -Stage 3` result line is PASS with `findings=0`.
- Report exact files changed, review of each change, and any guess/ambiguity.
