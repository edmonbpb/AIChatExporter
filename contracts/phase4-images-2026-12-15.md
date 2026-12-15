# Contract — Phase 4: image attachment resolution, download store, export embedding (2026-12-15)

Baseline: after the EPUB commit (`Add EPUB 3 export for every platform`). Every agent dispatched
for this contract reads THIS file first; the prompt only names the Item number.

## Ground rules for every agent

- Edit ONLY the files listed under your own item. No other file, no dependency change, no config.
- Never run `gradlew`, `adb`, or any device command. Never `git add`, `git commit`, `git push`.
- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` is allowed (it runs
  no Gradle) and must stay green: do not alter existing Persian text or its punctuation.
- New source files for this phase are ASCII only (English strings). No Persian literals.
- Never upload anything; only fetch public image URLs. No auth tokens, no cookies, no new
  permissions.
- Keep every existing public behavior unless the item says otherwise. No unrelated refactoring.
- Report back: exact files changed, numbered items done, anything not done, anything guessed.

Background you must know:
- `ChatImageAttachment(id, remoteUrl, localPath, altText, status)` exists in
  `com.example.data.model.ChatMessage.kt`. `remoteUrl` is either an `http(s)` URL or a ChatGPT
  pointer like `file-service://file-AAA`; `status` is PENDING/DOWNLOADED/FAILED/MISSING.
- Share-page parsing is pure and synchronous; `SharedLinkExtractor.extractFromUrl` is a `suspend`
  function running on `Dispatchers.IO` that already fetches the page with its own OkHttp client.

---

## Item 8 — Image pointer resolution helpers (pure)

Files: new `app/src/main/java/com/example/domain/parser/ImageAssetResolver.kt`,
new `app/src/test/java/com/example/ImageAssetResolverTest.kt`.

Create `internal object ImageAssetResolver` in package `com.example.domain.parser`. Pure Kotlin/JVM
only (no Android imports, no network inside), wrapping `org.json`:

1. `fun directUrl(remoteUrl: String?): String?` — trimmed value when it starts with `http://` or
   `https://` (case-insensitive), else `null`.
2. `fun chatGptFileId(remoteUrl: String?): String?` — when the trimmed value starts with
   `file-service://`, return the remainder after that prefix when it is non-blank and matches
   `^[A-Za-z0-9._-]+$`; otherwise `null`. A bare `file-...` id WITHOUT the scheme is NOT accepted
   (return `null`) so unrelated strings are never turned into file requests.
3. `fun chatGptShareId(shareUrl: String?): String?` — from a URL whose path contains `/share/`,
   return the non-blank path segment right after `/share/` with any `?query` or `#fragment`
   removed and trailing `/` trimmed, matching `^[A-Za-z0-9-]+$`; otherwise `null`.
4. `fun chatGptResolveUrl(fileId: String, shareId: String): String` —
   `https://chatgpt.com/backend-anon/files/download/<fileId>?post_id=&shared_conversation_id=<url-encoded shareId>&inline=false&download_intent=false`
   using `java.net.URLEncoder.encode(shareId, "UTF-8")`.
5. `fun resolveDownloadUrl(platform: PlatformPreset, remoteUrl: String?, shareUrl: String?, fetchJson: (String) -> String?): String?`:
   - If `directUrl(remoteUrl)` is non-null → return it without calling `fetchJson`.
   - Only for `platform == PlatformPreset.CHATGPT`: with a non-null file id and share id, call
     `fetchJson(chatGptResolveUrl(fileId, shareId))` inside `runCatching`; parse the returned text
     as `JSONObject`; return `optString("download_url")` trimmed only when it starts with
     `http://` or `https://`; anything else (`null`, blank, malformed JSON, exception) → `null`.
   - Every other platform or missing inputs → `null` without calling `fetchJson`.

Tests (`ImageAssetResolverTest.kt`, plain JUnit):
- `directUrl`: null/blank/pointer → null; http/https trimmed → returned; uppercase `HTTPS://` →
  returned.
- `chatGptFileId`: `file-service://file-AAA` → `file-AAA`; `sediment://file-AAA` → null;
  bare `file-AAA` → null; `file-service://` empty → null; `file-service://bad id` → null.
- `chatGptShareId`: `https://chatgpt.com/share/6b0461fe-3818-83e9-94f4-166149c06b79` →
  `6b0461fe-3818-83e9-94f4-166149c06b79`; with `?ogimg=plain` and with trailing `/` → same id;
  `https://chatgpt.com/c/abc` → null; `https://chatgpt.com/share/` → null; non-matching characters
  → null.
- `chatGptResolveUrl`: exact expected string for `file-AAA` + share id `abc-123`, containing
  `shared_conversation_id=abc-123` and `post_id=&inline=false&download_intent=false`.
- `resolveDownloadUrl`: direct URL passes through even for CHATGPT and `fetchJson` is never called
  (assert with a counter); ChatGPT pointer + share URL calls the endpoint once and returns
  `download_url` from `{"download_url":"https://cdn.example.com/a.png"}`; malformed JSON → null;
  `download_url` that is not http (e.g. `ftp://x`) → null; CLAUDE with the same pointer does not
  call `fetchJson`; ChatGPT pointer without a share id does not call `fetchJson`.

---

## Item 9 — Attachment image store and export-time image sync (pure JVM core + OkHttp glue)

Files: new `app/src/main/java/com/example/domain/exporter/AttachmentImageStore.kt`,
new `app/src/test/java/com/example/AttachmentImageStoreTest.kt`,
new `app/src/main/java/com/example/domain/parser/ImagePointerResolver.kt` (or add the two
functions inside `ImageAssetResolver.kt` from Item 8 — your choice, same package),
`app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt`.

1. `AttachmentImageStore.kt` (package `com.example.domain.exporter`, pure JVM, only `java.io` /
   `java.util` / model imports):
   - `data class FetchedImage(val bytes: ByteArray, val contentType: String?)`
   - `class AttachmentImageStore(private val directory: File, private val maxBytes: Int = 10 * 1024 * 1024)`:
     - `fun update(session: ChatSession, fetch: (String) -> FetchedImage?): ChatSession` — returns a
       copy where every message attachment is re-evaluated:
       - `status == DOWNLOADED` and `localPath` non-null and `File(localPath).exists()` → keep as is.
       - otherwise `directUrl = ImageAssetResolver.directUrl(remoteUrl)`; if null → keep the
         attachment with `status = FAILED` (localPath unchanged/null).
       - if this `directUrl` was already downloaded earlier in this same call → reuse the same
         resulting attachment status/localPath (no second `fetch`).
       - call `fetch(directUrl)` inside `runCatching`; `null`, empty bytes, or `bytes.size >
         maxBytes` → `status = FAILED`, `localPath = null`.
       - on success pick the extension: from `contentType` (lowercased, before any `;`):
         `image/png`→`png`, `image/jpeg`/`image/jpg`→`jpg`, `image/gif`→`gif`, `image/webp`→`webp`;
         else sniff the magic bytes (`89 50 4E 47`→`png`, `FF D8 FF`→`jpg`, `GIF8`→`gif`,
         `RIFF....WEBP`→`webp`); else `img`. File name: sanitize the attachment `id` to
         `[A-Za-z0-9_-]`, take up to 40 chars, fallback `"image"`, plus `"." + ext`. If the target
         file already exists with the same byte length, do not rewrite it; otherwise write to
         `name + ".tmp"` then rename to the target (delete a stale target first if rename fails on
         this platform). Result attachment: same `id`/`remoteUrl`/`altText`, `localPath =
         file.absolutePath`, `status = DOWNLOADED`.
       - Messages without attachments stay as they are; the session itself is copied unchanged
         otherwise.
     - `fun previewSync(...)` is NOT needed.
   - Tests (`AttachmentImageStoreTest.kt`, plain JUnit, `File.createTempFile`/temp folder deleted
     in `finally`): valid PNG bytes + `image/png` → `.png` file written, bytes equal, status
     DOWNLOADED, localPath exists; second `update` on the result does not call `fetch`;
     duplicate remoteUrl in two messages in one session calls `fetch` once; fetch returns null →
     FAILED; byte array larger than a small `maxBytes` → FAILED; remoteUrl `file-service://x` →
     FAILED without calling fetch; contentType `null` with JPEG magic bytes → `.jpg`; contentType
     `"IMAGE/PNG; charset=binary"` → `.png`; attachment id with path characters (`../a b`) stays
     inside the directory (the written file's parent equals the directory).

2. Wire pointer resolution into the share import (`SharedLinkExtractor.kt`):
   - Add a private `fun resolveSessionImages(session: ChatSession, platform: PlatformPreset,
     cleanUrl: String): ChatSession`: returns `session` unchanged when no attachment is pending or
     its `remoteUrl` is already a direct URL; otherwise, for each attachment with a non-direct
     `remoteUrl`, resolves with `ImageAssetResolver.resolveDownloadUrl(platform, remoteUrl,
     cleanUrl) { endpoint -> getText(endpoint) }` where `getText` does an OkHttp GET with the
     class's existing `httpClient`, accepts only a 2xx response with at most 100_000 chars of
     body, returns the body string or `null` on any failure (never throws); on a resolved URL the
     attachment copy gets `remoteUrl = resolvedUrl` (status stays `PENDING`); on `null` status
     becomes `FAILED`. Dedupe by `(remoteUrl)` so one pointer is resolved once.
   - In `extractFromUrl`, wrap each successful return (`Result.success(session)` in the three
     fetch tiers and the AI tier; the fallback session has no attachments) so the session goes
     through `resolveSessionImages(session, platform, cleanUrl)` inside `runCatching` (a failure
     returns the original session).
   - Do NOT download image bytes here and do NOT change any other parsing behavior.

---

## Item 10 — Embed downloaded images in HTML and EPUB exports

Files: `app/src/main/java/com/example/domain/exporter/DocumentExporter.kt`,
`app/src/main/java/com/example/domain/exporter/EpubGenerator.kt`,
new `app/src/test/java/com/example/ImageExportEmbeddingTest.kt`.

1. `DocumentExporter.kt`:
   - In `exportDocument`, after computing `targetFile` and BEFORE the `when (options.format)`,
     prepare the session: `val exportSession = withLocalImages(context, session)` (private
     function, below) and use `exportSession` in the format branch, in `record.sessionTitle` keep
     using the original session/title, and nowhere else. Any exception inside `withLocalImages`
     returns the original session.
   - Private `withLocalImages(context: Context, session: ChatSession): ChatSession`:
     - If no message has an attachment → return `session`.
     - Create `AttachmentImageStore(File(context.filesDir, "attachments"))` and an OkHttpClient
       with 15 s connect / 20 s read timeouts (a small private lazy client in this object; do not
       touch `SharedLinkExtractor`).
     - `fetch(url)` does an HTTP GET without auth, follows redirects, rejects non-2xx, reads at
       most `10 * 1024 * 1024 + 1` bytes, returns `FetchedImage(bytes, response.header("Content-Type"))`,
       or `null` on any failure (never throws).
     - Returns `store.update(session, ::fetch)`.
   - In `buildHtmlText`, after the code blocks of each message, for every attachment with
     `status == ImageAttachmentStatus.DOWNLOADED` and non-null `localPath`: read the file
     (`File(localPath)`); skip when missing, empty, larger than 5 MB, or extension not in
     png/jpg/jpeg/gif/webp; emit
     `<figure class="image"><img src="data:image/<mime>;base64,<base64>" alt="<escaped altText>" dir="auto"></figure>`
     where `<mime>` is `png`/`jpeg`/`gif`/`webp` matching the extension. Use
     `android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)`. Nothing else in
     `buildHtmlText` changes (preview behavior stays).

2. `EpubGenerator.kt`:
   - Collect embedded images before writing the zip: iterate `session.messages` with index; for
     each attachment with `status == ImageAttachmentStatus.DOWNLOADED` and non-null `localPath`
     whose file exists, non-empty and `<= 5 MB`, and extension in png/jpg/jpeg/gif/webp, build an
     `EmbeddedImage(turn = index + 1, href = "images/imgNNN.<ext>", mediaType, bytes, altText)`
     using a 3-digit zero-padded running image counter across the whole session.
   - Write each as zip entry `OEBPS/<href>`; add manifest `<item id="imgNNN" href="images/imgNNN.<ext>"
     media-type="..."/>` for each; in `turnXhtml` for that turn emit
     `<figure class="image"><img src="<href>" alt="<escaped altText>"/></figure>` after the turn's
     code blocks. Add `.image img { max-width: 100%; height: auto; }` (or equivalent) to
     `STYLE_CSS`. Everything else keeps its current output shape.

3. `ImageExportEmbeddingTest.kt` (plain JUnit, JVM only; temp files deleted in `finally`):
   - Write a tiny real PNG byte array (the 8-byte signature is enough; keep it a `byteArrayOf`)
     to a temp file; build a session whose single message has one attachment with
     `status = DOWNLOADED`, that `localPath`, `altText = "A \"quoted\" <pic>"`.
   - `DocumentExporter.buildHtmlText(session, null, ExportOptions(format = ExportFormat.HTML))`
     contains `data:image/png;base64,` and the escaped alt text `A &quot;quoted&quot; &lt;pic&gt;`.
   - Same session with an attachment whose `localPath` points to a nonexistent file → no
     `data:image` in the HTML.
   - `EpubGenerator.write(tempEpub, session, null, ExportOptions(format = ExportFormat.EPUB))`:
     the zip contains `OEBPS/images/img001.png`, its bytes equal the source bytes; `content.opf`
     contains `id="img001"` and `images/img001.png` and `media-type="image/png"`; the turn XHTML
     (turn001.xhtml) contains `<img src="images/img001.png"` with the escaped alt text and is
     well-formed enough for the assertions.
   - An attachment with `status = PENDING` and a `localPath` (or with a non-image extension
     `txt`) is NOT embedded in either format.
   Do not weaken or edit any existing test; do not add dependencies.
