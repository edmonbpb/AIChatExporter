# Phase 13 — test coverage for MAX_JSON_RESPONSE_CHARS (2026-12-18)

Follow-up to `contracts/phase12-shared-image-edge-fixes-2026-12-18.md`. Closes the last
review gap: the 100,000-character cap on the ChatGPT file-resolve JSON body in
`SharedImageAttachmentResolver.fetchJson` has no dedicated unit test.

## File owned by agent 13A

- `app/src/test/java/com/example/SharedImageAttachmentResolverTest.kt`

Touch ONLY that file. No `git`, no `adb`, no gradle/gradlew, no device or emulator work.
After the edit run only `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`
and confirm `findings=0`.

## Test to add

Read the current test file first. It already has a parameterized `startServer(fileResponses:
Map<String, Pair<Int, String>>)` helper backed by a local `HttpServer`, a `client(port)` URL-rewriting
interceptor, an `attachment(...)` helper, and companion constants (`SHARE_ID`, `FILE_ID`,
`POINTER`, `SIGNED_URL`, ...).

Add one test, e.g. `resolve_keepsPointerWhenJsonBodyExceedsResponseCap`, that:

1. Serves, from the file endpoint for `FILE_ID` (or a new file id), an HTTP 200 JSON body that is
   valid JSON but larger than 100,000 characters, e.g.:
   `"{\"status\":\"success\",\"download_url\":\"$SIGNED_URL\",\"pad\":\"" + "a".repeat(200_000) + "\"}"`
   (the body is valid JSON, so the ONLY reason resolution must fail is the character cap).
2. Calls `SharedImageAttachmentResolver(client(port)).resolve(session)` on a session with one
   `PENDING` attachment holding `POINTER` (a `shared-image://` pointer).
3. Asserts `resolve()` returns normally, the attachment `remoteUrl` is still `POINTER` (unchanged),
   and its status is still `PENDING`.
4. Stops the server in `finally`.

Keep the existing tests untouched. Do not change production code.
