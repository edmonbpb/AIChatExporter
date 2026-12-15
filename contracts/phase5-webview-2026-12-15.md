# Contract — Phase 5: in-app WebView capture fallback for client-side share pages (2026-12-15)

Baseline: after the Phase 4 images commit (`Embed downloaded attachment images in HTML and EPUB exports`).
Every agent dispatched for this contract reads THIS file first; the prompt only names the Item number.

## Ground rules for every agent

- Edit ONLY the files listed under your own item. No other file, no dependency change, no config.
- Never run `gradlew`, `adb`, or any device command. Never `git add`, `git commit`, `git push`.
- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` is allowed (it runs
  no Gradle) and must stay green: do not alter existing Persian text or its punctuation.
- Copy user-facing strings byte-for-byte from this file; do not retype Persian from memory. New
  source files are ASCII-only (use `\u` escapes if a Persian test string is ever needed); only the
  existing `SharedLinkExtractor.kt` gets the new Persian strings quoted below.
- No new Android permissions, no new Gradle dependencies, no CAPTCHA bypass (never click, solve,
  inject tokens, or spoof a user agent in the WebView), never upload anything.
- Keep every existing public behavior unless the item says otherwise. No unrelated refactoring.
- Report back: exact files changed, numbered items done, anything not done, anything guessed.

Background you need:
- `SharedLinkExtractor.extractFromUrl` (pure JVM, `suspend`, IO dispatcher) has Tier 1 direct HTTP,
  Tier 2 Jina reader, Tier 3 AllOrigins, then Tier 4 AI structuring (`aiStructurer` callback) and
  Tier 5 raw-text fallback wrapper. `extractFromHtml(html, platform, cleanUrl)` is private.
- `ChatGptStreamDecoder.decodeTurboStream(flatText)` (already committed, Phase 2 Item 4) takes one
  turbo-stream line — a JSON array of flat values — and returns `SharedConversationPayload?`.
  `SharedLinkExtractor.sessionFromTurns(payload, url)` is `internal` and returns `ChatSession?`.
- `SharedLinkExtractor.extractFromUrl` is called from `MainViewModel.kt` around line 1335.

---

## Item 11 — Pure WebView capture protocol, scripts, and assembler (JVM-testable)

Files: new `app/src/main/java/com/example/domain/parser/WebViewCapture.kt`,
new `app/src/test/java/com/example/WebViewCaptureTest.kt`.

Create `internal object WebViewCapture` in package `com.example.domain.parser`. Pure Kotlin/JVM only
(no `android.*` imports). `org.json` is available.

1. Constants and scripts:
   - `const val BRIDGE_NAME = "AIChatExporter"` — the JS interface name the Android runner registers.
   - `const val MAX_CHUNK_CHARS = 4_000_000`, `const val MAX_DOM_CHARS = 12_000_000`.
   - `val HOOK_SCRIPT: String` — JS that installs once (guarded by `window.__aicxHookInstalled`):
     - if `window.ReadableStreamDefaultController` and its `prototype.enqueue` exist, replace
       `enqueue` with a wrapper that records `{ controller: this, chunk: chunk }` into
       `window.__aicxChunks` (create the array if missing; stop recording once 2000 entries are
       stored) and then calls the original `enqueue` with the same arguments; keep the original in
       `window.__aicxRestoreEnqueue` so it can be restored.
     - wrap the install in try/catch so a broken page never throws.
     - it must not modify the DOM, click anything, or navigate.
   - `fun collectScript(maxChunkChars: Int = MAX_CHUNK_CHARS, maxDomChars: Int = MAX_DOM_CHARS): String`
     — JS IIFE that:
     - reads `var controller = window.__reactRouterContext && window.__reactRouterContext.streamController;`
     - converts chunks recorded by the hook whose `controller === controller` to text: string as-is;
       `Uint8Array`/`ArrayBuffer` via `new TextDecoder('utf-8').decode(chunk)`; otherwise a
       `try { String(chunk) } catch (e) { '' }`; joins them with `''`; truncates to `maxChunkChars`.
     - reads `document.documentElement ? document.documentElement.outerHTML : ''` and truncates to
       `maxDomChars`.
     - computes `ready`: true when chunk text is non-empty OR the document contains any of
       `script#octane-conversation-transcript`, `[data-turn]`, `[data-test-render-count]`,
       `[data-message-author-role]`, `#__NEXT_DATA__` (use a single `querySelector` call with a
       comma-separated selector list, wrapped in try/catch).
     - builds `{ type: 'capture', title: document.title || '', chunks: joinedChunks, dom: dom, ready: ready }`,
       calls `window.AIChatExporter.postMessage(JSON.stringify(payload))` when that bridge exists,
       and wraps the whole body in try/catch. The script itself returns nothing.
   - Keep both scripts as Kotlin raw strings (`"""..."""`) with no Kotlin `$` interpolation hazards
     inside the JS (or escape `$` if any JS uses it — prefer plain string concatenation in JS).

2. Parsing:
   - `data class CapturePayload(val title: String?, val chunks: String?, val dom: String?, val ready: Boolean)`
   - `fun parseMessage(message: String?, maxChunkChars: Int = MAX_CHUNK_CHARS, maxDomChars: Int = MAX_DOM_CHARS): CapturePayload?`
     - null/blank → null; invalid JSON or non-object → null via `runCatching`;
     - `type` = `optString("type")`: when non-blank and not `"capture"` → null;
     - `chunks` = `optString("chunks")` when `isNotBlank`, truncated to `maxChunkChars`, else null;
     - `dom` = `optString("dom")` when `isNotBlank`, truncated to `maxDomChars`, else null;
     - `title` = trimmed `optString("title")` when non-blank, else null;
     - `ready` = `optBoolean("ready", false) || chunks != null`;
     - when both `chunks` and `dom` are null → null; otherwise return `CapturePayload`.

3. Assembly:
   - `fun looksComplete(message: String?): Boolean` — true when `parseMessage(message)?.ready == true`.
   - `fun assemble(message: String?, platform: PlatformPreset, cleanUrl: String, parseHtml: (String) -> ChatSession?): ChatSession?`:
     - `val payload = parseMessage(message) ?: return null`
     - Chunks path: when `payload.chunks != null`, split on `'\n'`, trim each line, drop blank lines,
       consider at most 400 lines. For each line: `ChatGptStreamDecoder.decodeTurboStream(line)` in
       `runCatching` (invalid lines are skipped, never thrown). For the first decoded payload, call
       `SharedLinkExtractor.sessionFromTurns(payload, cleanUrl)`; accept it when it is usable
       (has at least one USER message and at least one ASSISTANT message) and return it.
     - DOM path: when the chunks path produced nothing and `payload.dom != null`, call
       `runCatching { parseHtml(payload.dom) }.getOrNull()` and return it only when usable.
     - Otherwise return null. Note `parseHtml` is NOT called when the chunks path already succeeded.

4. Tests (`WebViewCaptureTest.kt`, plain JUnit, ASCII only):
   - `hookScriptMentionsStreamCapture`: `HOOK_SCRIPT` contains `ReadableStreamDefaultController`,
     `prototype.enqueue`, `__aicxChunks`, `__aicxRestoreEnqueue`;
     `collectScript()` contains `__reactRouterContext`, `streamController`,
     `document.documentElement.outerHTML`, `AIChatExporter`, `postMessage`, `octane-conversation-transcript`.
   - `parseMessageRejectsBlankWrongTypeAndEmpty`: null, blank, `"not json"`, `"[]"`,
     `{"type":"log","dom":"x"}`, `{"type":"capture"}` all → null.
   - `parseMessageReadsFieldsAndCapsSizes`: a JSON with title/dom/chunks/ready=true parses to the
     expected fields; calling with `maxChunkChars = 10, maxDomChars = 20` on longer values truncates
     `chunks` to 10 chars and `dom` to 20 chars; `ready` defaults to true when chunks exist even if
     the JSON omits `ready`; a payload with dom only and no `ready` has `ready == false`.
   - `looksCompleteFollowsReadyFlag`: ready=true → true; ready=false with dom → false; invalid → false.
   - `assembleDecodesTurboStreamChunkLine`: read `ChatGptTurboStreamTest.kt` and reuse a small flat
     turbo-stream JSON line in the same shape (one JSON array whose first element is an object holding
     `title`, `current_node` and `mapping` with one user node and one assistant node). Put it in a
     `chunks` payload followed by a newline and a bogus second line (`"not-json"`). Call
     `assemble(message, PlatformPreset.CHATGPT, "https://chatgpt.com/share/abc-123") { called = true; null }`.
     Assert the session is non-null, has 2 messages with USER then ASSISTANT roles, has the title from
     the flat payload, and `called == false` (parseHtml was never invoked).
   - `assembleFallsBackToDomWhenChunksAreUnusable`: payload with `chunks = "not-json-line"` and
     `dom = "<html>rendered</html>"`; `parseHtml` returns a synthetic 2-message session and records
     the received html; assert that session is returned and the recorded html equals the dom string.
   - `assembleRejectsHalfConversationFromDom`: payload with dom only; `parseHtml` returns a session
     with only a USER message → `assemble` returns null. `parseHtml` returning null → null.
   - `assembleReturnsNullForGarbage`: null, blank, invalid JSON, `{"type":"capture"}` → null without
     calling `parseHtml`.

Do not weaken or edit any existing test; do not add dependencies.

---

## Item 12 — Android WebView runner, extractor tier, and ViewModel wiring

Files: new `app/src/main/java/com/example/domain/parser/WebViewPageCapture.kt`,
`app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt`,
`app/src/main/java/com/example/ui/viewmodel/MainViewModel.kt`,
new `app/src/test/java/com/example/SharedLinkWebCaptureRoutingTest.kt`.

1. New `WebViewPageCapture.kt` (package `com.example.domain.parser`, `internal object WebViewPageCapture`):
   - `suspend fun capture(context: Context, url: String, timeoutMs: Long = 20_000L): String?`
     - Reject any URL whose scheme (case-insensitive) is not `http` or `https` (use `android.net.Uri`)
       → return null without creating a WebView.
     - Run the whole body on `Dispatchers.Main.immediate` (WebView is main-thread only). Never block
       the main thread; the caller already runs on IO.
     - Create `WebView(context.applicationContext)` inside `runCatching`; if creation throws,
       return null.
     - Settings: `javaScriptEnabled = true`, `domStorageEnabled = true`, `allowFileAccess = false`,
       `allowContentAccess = false`, `javaScriptCanOpenWindowsAutomatically = false`,
       `setSupportMultipleWindows(false)`, `loadsImagesAutomatically = false`,
       `builtInZoomControls = false`, `displayZoomControls = false`. Do NOT change `userAgentString`.
     - Add a JS bridge object under `WebViewCapture.BRIDGE_NAME` with ONLY
       `@JavascriptInterface fun postMessage(message: String?)`. Its callback hops to the main
       `Handler(Looper.getMainLooper())` before touching state. Do not expose Context or any other
       method.
     - Measure/layout the detached view to 1080 x 1920 (EXACTLY specs) so the page has a viewport.
     - `WebViewClient`:
       - `onPageStarted`: `view.evaluateJavascript(WebViewCapture.HOOK_SCRIPT, null)` (wrapped in
         runCatching).
       - `onPageFinished`: set `finished = true`.
       - `onReceivedError` when `request.isForMainFrame`: complete the capture with the last message
         (usually null) immediately; do not wait for the timeout.
     - Polling: every 750 ms while not settled:
       - first poll also re-evaluates `WebViewCapture.HOOK_SCRIPT` (idempotent guard in the script);
       - then `view.evaluateJavascript(WebViewCapture.collectScript(), null)` (the script posts the
         payload through the bridge).
       - Each bridge message: if `WebViewCapture.looksComplete(message)` is true, settle with that
         message; otherwise remember it as `lastMessage`.
     - Timeout runnable at `timeoutMs` settles with `lastMessage` (may be null).
     - Use `suspendCancellableCoroutine`; settle at most once (guard boolean). In a `finally` block
       (running on the main dispatcher, including on cancellation): remove pending handler callbacks,
       `stopLoading()`, `removeJavascriptInterface(BRIDGE_NAME)`, `destroy()`. Wrap cleanup in
       runCatching.
     - No CAPTCHA bypass of any kind: no clicks, no token injection, no fake user agent. A challenge
       page simply produces no ready payload and the timeout returns null/lastMessage.
   - Re-read `WebViewPageCapture.kt` for compile mistakes: `JavascriptInterface` import
     (`android.webkit.JavascriptInterface`), `suspendCancellableCoroutine` and `resume` from
     `kotlin.coroutines`, `invokeOnCancellation` is not needed if `finally` handles cleanup after
     the suspend call resumes/cancels — make sure cancellation cannot leave the WebView alive.

2. `SharedLinkExtractor.kt`:
   - Add parameter to `extractFromUrl`, AFTER `aiStructurer`:
     `webCapture: (suspend (String) -> String?)? = null`.
   - Add `internal fun acceptCapturedPage(captureMessage: String?, platform: PlatformPreset, cleanUrl: String): ChatSession?`
     that returns `WebViewCapture.assemble(captureMessage, platform, cleanUrl) { html -> extractFromHtml(html, platform, cleanUrl) }?.takeIf { usable(it) }`.
   - In `extractFromUrl`, AFTER the Tier 3 block (after its `if (!fallbackHtml...) { ... }` closes) and
     BEFORE `val rawCandidateText = ...`:
     - `var capturedDom: String? = null`
     - When `webCapture != null`:
       - `onProgress?.invoke("اجرای صفحه در نمای داخلی برنامه برای خواندن گفتگو...")`
       - call `webCapture(cleanUrl)` inside try/catch: rethrow `CancellationException`, treat any
         other exception as null.
       - `capturedDom = WebViewCapture.parseMessage(captureMessage)?.dom`
       - `val session = acceptCapturedPage(captureMessage, platform, cleanUrl)`
       - when `session != null`: `onProgress?.invoke("تکمیل و نهایی‌سازی...")` and
         `return@withContext Result.success(safeResolveSessionImages(session, platform, cleanUrl))`
       - when `captureMessage != null` (a capture arrived but no usable conversation):
         `diagnostics.add("${layer(4)}: نمایش داخلی صفحه هیچ گفتگویی برنگرداند.")`
     - Extend the raw candidate chain with a last fallback:
       `?: capturedDom?.let { stripHtmlToText(it) }` so the AI and fallback tiers can still use the
       rendered text.
   - Renumbering so layer labels stay honest: the AI structuring tier becomes Tier 5 and the
     fallback wrapper becomes Tier 6:
     - in the comments `// Tier 4:` → `// Tier 5:`, `// Tier 5:` → `// Tier 6:`;
     - every `layer(4)` inside the AI structuring block (three diagnostics lines) becomes
       `layer(5)`;
     - the `layer(5)` in the fallback-wrapper diagnostic becomes `layer(6)`;
     - do not change any other Persian text.
   - Import `kotlinx.coroutines.CancellationException` if not already imported.

3. `MainViewModel.kt`:
   - At the `SharedLinkExtractor.extractFromUrl(...)` call (~line 1335), add:
     `webCapture = { url -> com.example.domain.parser.WebViewPageCapture.capture(getApplication(), url) }`
     (keeping `url`, `onProgress`, `aiStructurer` exactly as they are). `getApplication()` is the
     `AndroidViewModel` application; if Kotlin needs a type argument, use
     `getApplication<android.app.Application>()`.
   - Nothing else in the file changes.

4. `app/src/test/java/com/example/SharedLinkWebCaptureRoutingTest.kt` (new, plain JUnit, JVM only,
   ASCII only):
   - Load the existing resource `/claude_dom_chunks.html` from the test classpath.
   - Build a capture message JSON `{"type":"capture","title":"t","dom":<escaped fixture>,"ready":true}`
     using `org.json.JSONObject().put("type", "capture")...put("dom", fixture).toString()`.
   - Call `SharedLinkExtractor.acceptCapturedPage(message, PlatformPreset.CLAUDE, "https://claude.ai/share/abc")`.
   - Assert a non-null session with 3 messages, USER then ASSISTANT then USER roles, and non-blank content.
   - Assert `acceptCapturedPage(null, PlatformPreset.CLAUDE, "https://claude.ai/share/abc")` is null.
   - Do not weaken or edit any existing test.

Do not add dependencies, permissions, or scripts in `MainActivity`/manifest.
