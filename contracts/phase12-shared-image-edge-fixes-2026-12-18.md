# Phase 12 — shared-image edge-case fixes and test gaps (2026-12-18)

Follow-up to Phase 10/11 (`contracts/phase11-shared-image-export-2026-12-18.md`). Fixes the
review findings without changing valid HTML/EPUB shared-image export behavior, without adding
Gradle dependencies or Android permissions, and keeping Persian integrity (`verify.ps1` Stage 3
findings = 0).

## Global rules for every agent

- Only touch the files assigned to you below. Never touch files owned by another item.
- No `git`, no `adb`, no `gradlev`/`gradlew`, no device or emulator work. The controller owns
  builds, commits and device runs.
- You may run only `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`
  after edits; it must report `findings=0`.
- Keep code style consistent with surrounding Kotlin (4-space indent, existing comment style,
  no emoji, English code comments).

## Item 1 — `ChatGptStreamDecoder.merge()` drops second image-only turn

Files owned by agent 12A:
- `app/src/main/java/com/example/domain/parser/ChatGptStreamDecoder.kt`
- `app/src/test/java/com/example/ChatGptOctaneImageAttachmentTest.kt`

Problem: `merge(payloads)` deduplicates turns by `turn.role to turn.content` only. Now that an
image-only user turn has `content = ""` and only `attachments`, two distinct image-only user
turns in different chunks collapse into one and the second image pointer is silently lost.

Required change:
- Include the attachment pointers in the dedup key, e.g.
  `Triple(turn.role, turn.content, turn.attachments.map { it.remoteUrl })` (or an equivalent
  key type). True duplicates (same role, same content, same attachment pointers) still collapse.
- Add a unit test proving two distinct image-only user turns with different `shared-image://`
  pointers are both preserved through the merge path, and a true duplicate is collapsed. Use the
  public entry point that goes through `merge` (e.g. call `ChatGptStreamDecoder` with two Octane
  transcript chunks if a public API exists, otherwise test the behavior through whatever public
  function reaches `merge`; if `merge` is private and no public path reaches it, expose a small
  `internal` helper `mergePayloadsForTest` or make `merge` `internal` — keep it minimal).

## Item 2 — `SharedImageAttachmentResolver` cleanup and safety

Files owned by agent 12B:
- `app/src/main/java/com/example/domain/exporter/SharedImageAttachmentResolver.kt`
- `app/src/test/java/com/example/SharedImageAttachmentResolverTest.kt`

Required changes in `SharedImageAttachmentResolver.kt`:
- Remove the unused constructor parameter `cookieJar: CookieJar` and the import if unused.
  Create a fresh `MemoryCookieJar()` inside each `resolve(session)` call (e.g.
  `val sessionClient = httpClient.newBuilder().cookieJar(MemoryCookieJar()).build()`), so a
  reused resolver instance never leaks cookies or races between calls.
- In `seedShareCookies`, do not read the whole share page HTML into a String just to get the
  `oai-did` cookie. OkHttp's `BridgeInterceptor` stores `Set-Cookie` into the jar when the
  response is received; consuming/closing the response in `.use { }` (no `body?.string()`) is
  enough. Verify the local HTTP server test still observes `oai-did=test-did` on the file
  endpoint request.
- In `fetchJson`, bound the body read to at most `100_000` characters (same bound as
  `SharedLinkExtractor.getText`), returning `null` when exceeded; also return `null` on
  non-successful responses and on any exception (existing behavior).

Required new tests in `SharedImageAttachmentResolverTest.kt` (keep the existing two tests):
  a) Multiple distinct attachments from the same `shareId` seed `/share/<shareId>` only once,
     and a duplicated pointer calls `/backend-anon/share/<shareId>/file/<fileId>` only once.
     Use two different `FILE_ID`s for the first part and a repeated pointer for the second, on
     the existing local `HttpServer` setup (add server contexts as needed).
  b) Non-`PENDING` attachments (`DOWNLOADED` and `FAILED`) holding a `shared-image://` pointer
     trigger zero network requests (use the failing interceptor pattern from the existing
     no-pointer test).
  c) When the file endpoint answers HTTP 404/500 or malformed JSON, `resolve()` does not throw
     and leaves the original `shared-image://` pointer value on the attachment unchanged.

Note: the resolver is still called lazily; tests must not hit the real network (the local HTTP
server + URL-rewriting application interceptor pattern already in the file is mandatory).

## Item 3 — `DocumentExporter` downloads images for non-image formats

Files owned by agent 12C:
- `app/src/main/java/com/example/domain/exporter/DocumentExporter.kt`

Problem: `exportDocument()` calls `withLocalImages(context, session)` for every format, but
only `ExportFormat.HTML` and `ExportFormat.EPUB` use `attachment.localPath` (see
`DocumentExporter.embeddedImageFigure` and `EpubGenerator`). TXT, MARKDOWN, JSON, PDF, DOCX and
PPTX exports perform needless shared-image resolution/downloads.

Required change:
- Only resolve `withLocalImages(context, session)` when
  `options.format == ExportFormat.HTML || options.format == ExportFormat.EPUB`; for every other
  format keep `exportSession = session` so no network/download happens. Keep the rest of
  `exportDocument` unchanged (file name, target file, publish, record).
