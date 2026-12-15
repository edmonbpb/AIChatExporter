# Contract — Phase 2: ChatGPT stream/loaderData, content references and images, Claude/Gemini DOM chunks (2026-12-15)

Baseline: after Phase 1 commits (`65a3e81`, `73fa7eb`, plus the image-attachment model commit).
Every agent dispatched for this contract reads THIS file first. The prompt only names the Item number.

## Ground rules for every agent

- Edit ONLY the files listed under your own item. No other file, no dependency change, no config.
- Never run `gradlew`, `adb`, or any device command. Never `git add`, `git commit`, `git push`.
- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` is allowed (it runs
  no Gradle) and must stay green: do not alter existing Persian text or its punctuation.
- Copy user-facing strings byte-for-byte from this file; do not retype Persian from memory. Prefer
  reusing existing strings/constants already in the file over adding new Persian.
- Do NOT write tests against text copied from real share links or any real person. Fixtures are
  synthetic (ASCII where possible, plus one short Persian string with escapes where the test needs
  non-ASCII).
- Keep every existing public behavior unless the item says otherwise. No unrelated refactoring.
- Report back: exact files changed, numbered items done, anything not done, anything guessed.

---

## Item 4 — Turbo-stream tags, sentinels, and mapping root reached from `loaderData`

Files: `app/src/main/java/com/example/domain/parser/ChatGptStreamDecoder.kt`,
new `app/src/test/java/com/example/ChatGptTurboStreamTest.kt`.

Context you must read first: the existing `resolve` in `ChatGptStreamDecoder.kt` already expands
`_<n>` keys and object references; `findData` already finds `loaderData.*share*.serverResponse.data`;
`conversationNodes` sorts `mapping` by `create_time`.

1. In `ChatGptStreamDecoder.kt` add these pure helpers in the same object (keep all existing
   functions and their behavior; `decode`, `decodeOctane*`, `decodeFlatArray` signatures stay):
   - `fun decodeTurboStream(flatText: String): SharedConversationPayload?` — public entry that
     accepts one already-unescaped flat JSON array text and calls `decodeFlatArray(flatText)`
     (existing `decodeFlatArray` becomes the implementation; do not duplicate). Add a KDoc that
     this is the shared entry point the WebView capture and the page parser will both use later.
   - In `resolve`, before the plain-number handling, recognise the turbo-stream sentinel values
     `-1` (hole) through `-7` (undefined) and return `null` for them (do NOT treat them as array
     indices; currently a negative number already returns `null`, so keep that and add nothing
     that changes positive-index behavior).
   - In `resolve` for a `JSONObject` whose single key is one of the turbo-stream tag letters
     (`D`, `U`, `B`, `R`, `Y`, `S`, `M`, `N`, `P`, `E`, `Z`), handle:
     - `D`: date string -> keep the string (no Date object needed).
     - `U`: URL string -> keep the string.
     - `B`: bigint decimal string -> keep the string.
     - `R`: `[pattern, flags]` -> keep the joined string `"pattern/flags"`.
     - `S` (Set): JSON array -> JSONArray of resolved elements.
     - `M` (Map): `[k1, v1, k2, v2, ...]` -> JSONObject with resolved string keys.
     - `N` (null-prototype object): object whose keys are `_<index>` references to array slots
       naming each property -> JSONObject (same `_<n>` convention `propertyName` uses).
     - `Y`, `P`, `E`, `Z`: resolve to `null` (symbols, promises, errors and custom plugin tags are
       not conversation text; never throw).
     Resolve tag arguments through the same `resolve` so nested references work; guard against
     cycles with the existing `seen` set. Unknown tag letters and malformed tag payloads fall
     through to the existing object handling unchanged.
   - `findData`: in addition to the existing `loaderData`/`serverResponse` shortcut and
     `traverse` fallback, add a depth-limited search `private fun findMappingRoot(node: Any?, depth: Int, limit: Int = 10): JSONObject?`
     that returns the first JSONObject (or JSONArray element) holding BOTH `mapping` as a
     JSONObject and `current_node` as a non-empty String. `findData` calls it after the route
     shortcut, before `traverse`. Depth counts every object/array level descended.
   - `conversationNodes(data)`: when `data` has `mapping` (JSONObject) and `current_node` (non-empty
     String), build the node list by walking `parent` pointers from `current_node` back to the root
     (stop on a missing node, missing/blank `parent`, cycle, or after `mapping.length()` steps),
     then reverse it to root-first order. Keep the existing `linear_conversation` preference first
     and keep the `create_time` sort ONLY for the case where `mapping` exists without a usable
     `current_node` chain (e.g. `current_node` missing or pointing at an unknown node). Do not
     change `mapping` node shape handling (`node.message` vs `node`).

2. `app/src/test/java/com/example/ChatGptTurboStreamTest.kt` (new, plain JUnit like
   `ChatGptStreamDecoderTest`). Build the JSON arrays in the test as Kotlin strings (no new fixture
   file needed). Tests:
   - a flat array whose root has `loaderData` -> route key `routes/share.$id` ->
     `serverResponse.data` with `mapping` and `current_node` following a 4-message parent chain
     (user -> assistant -> user -> assistant), where `create_time` values are deliberately OUT of
     order: turns must come back in parent-chain order, roles USER/ASSISTANT/USER/ASSISTANT,
     title and `default_model_slug = "gpt-5"` preserved. Assert `decodeTurboStream` returns the
     same payload as `decodeFlatArray`.
   - a `mapping` with a branch (root has two children, `current_node` points at the second
     branch and one node of the first branch has an earlier `create_time`): only the branch on the
     `current_node` chain is read.
   - `mapping` with no `current_node`: falls back to the old `create_time` ordering (existing
     behavior).
   - tag/sentinel handling: the flat array contains a `Message` content whose metadata carries
     `{"D":"2026-01-02T03:04:05Z"}`, `{"U":"https://example.com/a"}`, `{"B":"12345678901234567890"}`,
     `{"R":["ab+","gi"]}`, `{"S":[1,2]}`, `{"M":["k",{"_3":4}]}`, `{"Y":"x"}`, `{"P":0}`,
     `{"E":"boom"}`, `{"Z":0}` and a `-1` sentinel reference; decoding must not throw and must
     still return the two text turns.
   - malformed flat JSON and unknown tag `{"Q":1}` return `null` / do not throw (as appropriate).
   Do not weaken or edit any existing test; do not add dependencies.

---

## Item 5 — Content references cleanup, image pointer attachments, thoughts reasoning

Files: `app/src/main/java/com/example/domain/parser/ChatGptStreamDecoder.kt`,
`app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt`,
new `app/src/test/java/com/example/ChatGptContentReferencesTest.kt`.

1. `ChatGptStreamDecoder.kt`:
   - `data class ExtractedTurn` gains two defaulted fields (keep constructor order, defaults so
     every existing call still compiles):
     `val reasoning: String? = null, val attachments: List<ChatImageAttachment> = emptyList()`.
     Import `com.example.data.model.ChatImageAttachment`, `ImageAttachmentStatus`.
   - Add `internal fun stripCitationMarkers(text: String): String` (pure, in the object or as a
     top-level internal function in the same file): remove every U+E200 character; remove any
     run wrapped between two U+E200 characters (regex `\\uE200[^\\uE200]*\\uE200` first); remove
     bracketed citation tokens `【[^】\\n]{1,40}】`; trim. Never collapse internal whitespace or
     touch other characters.
   - Add `private fun imageAttachmentsOf(content: JSONObject, message: JSONObject): List<ChatImageAttachment>`:
     - parts entries that are JSONObject with `content_type == "image_asset_pointer"` and a
       non-blank `asset_pointer` string -> attachment `remoteUrl = asset_pointer`,
       `altText = text(part.opt("caption")).orEmpty()`, `status = PENDING`.
     - `message.metadata.content_references` array entries with `type == "image_group"`: each
       element of the entry's `images` array that is either a non-blank string or an object with
       non-blank `asset_pointer` string -> attachment with that pointer as `remoteUrl`.
     - dedupe by `remoteUrl`, preserve first-seen order.
   - Apply in `extractTurns`:
     - body becomes `stripCitationMarkers(body)` after `bodyOf`/`codeOf`; if the stripped body is
       empty, handle as today (rejected only for attachment-only `multimodal_text`).
     - attachments = `imageAttachmentsOf(content, message)`; put them on the `ExtractedTurn`.
     - thoughts: when `content_type == "thoughts"` and role is assistant, collect the non-blank
       `summary` strings from `content.optJSONArray("thoughts")` objects (fall back to
       `content.optString("summary")` when the array is absent) joined with `"\n"` into a
       `pendingReasoning` buffer; do NOT emit a turn for the thoughts node. On the next emitted
       assistant `ExtractedTurn`, set `reasoning = pendingReasoning` (append with newline if the
       turn already had one) and clear the buffer. A non-assistant turn or end of list leaves the
       buffer to be dropped silently (not counted as rejected: thoughts are metadata, matching
       the existing rule that metadata is not a loss). Note `thoughts` is currently skipped by the
       `if (type != "text" && ...)` guard; handle it BEFORE that guard.
   - Keep `decodeFlatArray` -> `SharedConversationPayload` unchanged otherwise; `rejectedTurns`
     rules untouched.

2. `SharedLinkExtractor.kt`: only inside `sessionFromTurns` and `createMessage`:
   - `createMessage(role, content, modelSlug = null, reasoning: String? = null, attachments: List<ChatImageAttachment> = emptyList())`
     passes `reasoning = reasoning` and `attachments = attachments` to `ChatMessage`.
   - `sessionFromTurns`: map each turn to `createMessage(it.role, it.content, payload.modelSlug, it.reasoning, it.attachments)`.
   Nothing else in the file.

3. `app/src/test/java/com/example/ChatGptContentReferencesTest.kt` (new, plain JUnit):
   - `stripCitationMarkers` removes U+E200 characters, U+E200-wrapped runs, and `【12†source】`,
     leaves ordinary text (including a `[link]` and a `【` with a newline before `】`) intact.
   - a synthetic flat array (same shape as the existing `chatgpt_stream_flat.json` test style,
     built in the test) with a user `text` turn and an assistant `multimodal_text` turn whose
     parts contain `{"content_type":"image_asset_pointer","asset_pointer":"file-service://file-AAA"}`,
     `{"content_type":"image_asset_pointer","asset_pointer":"file-service://file-AAA"}` (duplicate)
     and `{"content_type":"image_asset_pointer","asset_pointer":"file-service://file-BBB"}`, plus a
     `metadata.content_references` `image_group` holding `["file-service://file-CCC"]`: the
     assistant turn has 3 attachments in order AAA, BBB, CCC with status PENDING, and the body
     has citation markers stripped.
   - an assistant `thoughts` node (summary `"plan first"`) followed by an assistant `text` node
     (`"final answer"`): only one assistant turn exists, content `"final answer"`,
     `reasoning == "plan first"`. A `thoughts` node with no following assistant text produces no
     turn and `rejectedTurns == 0`.
   - `sessionFromTurns`-level check is NOT needed here (kept for the controller's build); only
     the decoder payload assertions.
   Do not weaken or edit any existing test; do not add dependencies.

---

## Item 6 — DOM chunk extraction for Claude and Gemini pages that arrive as rendered HTML

Files: new `app/src/main/java/com/example/domain/parser/HtmlChunkExtractor.kt`,
`app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt`,
new `app/src/test/java/com/example/HtmlChunkExtractorTest.kt`,
new fixtures `app/src/test/resources/claude_dom_chunks.html` and
`app/src/test/resources/gemini_dom_chunks.html` (both synthetic).

Problem: when the reader tier (jina / allorigins) returns rendered HTML instead of Markdown, Claude
and Gemini pages carry each turn inside DOM elements the current generic HTML parser does not know.

1. `HtmlChunkExtractor.kt` (package `com.example.domain.parser`, `internal object HtmlChunkExtractor`):
   - `fun chunksByAttribute(html: String, attributeName: String): List<String>` — return the
     outerHTML of every element whose opening tag contains `attributeName` (case-insensitive,
     with `=` after it), in document order. Must handle nested elements of the same tag name
     (depth counting on opening/closing tags of the same tag), quoted attribute values that
     contain `>`, self-closing tags, uppercase tag names, comments (`<!-- -->` skipped), and
     unclosed tags (take to end of input once). Cap the returned list at 500 chunks.
   - `fun chunksByTag(html: String, tagName: String): List<String>` — same scanner for a tag name
     (e.g. custom element `share-turn-viewer`), including self-closing `<tag/>`.
   - `fun stripToText(fragmentHtml: String): String` — remove `<script>`, `<style>`, `<nav>`,
     `<svg>` blocks (case-insensitive), replace `<br>` and block-closing tags (`</p>`, `</div>`,
     `</li>`, `</h1>`..`</h6>`) with a newline, strip remaining tags, HTML-unescape
     `&amp; &lt; &gt; &quot; &#39; &nbsp;`, collapse 3+ newlines to 2, trim. Pure string work,
     no Android classes, no new dependency.

2. Add a second internal object in the SAME new file (or a top-level set of functions, your
   choice, keep them `internal`):
   - `fun parseClaudeChunks(chunks: List<String>, title: String): List<ChatMessage>` — each chunk
     is one rendered turn; role = USER when the chunk contains `data-testid="user-message"` or
     `data-testid='user-message'` (case-insensitive), otherwise ASSISTANT; text =
     `stripToText(chunk)`; skip blank text; modelTag null; direction from `BidiEngine.detectDirection`.
   - `fun parseGeminiChunks(chunks: List<String>, title: String): List<ChatMessage>` — role =
     USER when the chunk contains `user-query` or `data-turn-role="user"` or
     `data-turn-role='user'` (case-insensitive), otherwise ASSISTANT; text = `stripToText(chunk)`;
     skip blank; same defaults.
   - `fun parseClaudeHtml(html: String): Pair<String, List<ChatMessage>>?` — title from first
     `<title>` (strip, HTML-unescape, fallback `"Claude"`), chunks =
     `chunksByAttribute(html, "data-test-render-count")`, returns null when no chunk yields text.
   - `fun parseGeminiHtml(html: String): Pair<String, List<ChatMessage>>?` — title from first
     `<title>` (fallback `"Google Gemini"`), chunks = `chunksByTag(html, "share-turn-viewer")`,
     null when nothing yields text.
   Import `com.example.data.model.*` and `com.example.domain.bidi.BidiEngine`. No Persian text
   other than the two ASCII fallback titles above.

3. `SharedLinkExtractor.kt`:
   - Add a `PlatformPreset.CLAUDE` chain step: existing `extractClaudeFromHtml(...)` (NextData)
     first, then `extractClaudeFromDomChunks(html)` (new private function calling
     `HtmlChunkExtractor.parseClaudeHtml`), then generic HTML. Session: platform CLAUDE,
     modelName `PlatformPreset.CLAUDE.displayName`, title from the pair.
   - Add a `PlatformPreset.GEMINI` branch to the `when` (it currently falls into `else`):
     `extractGeminiFromDomChunks(html)` first, then existing generic NextData/html chain. Session:
     platform GEMINI, modelName `PlatformPreset.GEMINI.displayName`.
   - Keep the file's existing `stripHtmlToText` and all other platforms unchanged. Only add the
     two private functions and the branch lines.

4. Fixtures (synthetic, small, English only):
   - `claude_dom_chunks.html`: `<title>Claude</title>` with a `<body>` containing three
     `<div data-test-render-count="1">` blocks: first has `<div data-testid="user-message">What is 2+2?</div>`,
     second has `<p>The answer is 4.</p>`, third has a nested `<div>` and
     `<div data-testid="user-message">Thanks</div>`. One script tag with junk to prove it is
     stripped. HTML entities (`&amp;`) in one text.
   - `gemini_dom_chunks.html`: `<title>Gemini</title>` with three `<share-turn-viewer>` custom
     elements: first contains `<div class="user-query">Explain gravity</div>`, second contains
     `<p>Gravity is ...</p>`, third contains `<user-query>And inertia?</user-query>` (tag presence
     counts as the `user-query` marker). Include one self-closing `<share-turn-viewer/>` that
     yields no text.
5. `HtmlChunkExtractorTest.kt` (plain JUnit, reads fixtures from the test classpath like
   `ChatGptStreamDecoderTest` does):
   - nested same-tag chunks are returned whole and in order; chunksByTag on Gemini returns 3
     with text; self-closing chunk yields blank text and is skipped.
   - `parseClaudeHtml` returns 3 messages roles USER/ASSISTANT/USER with the expected texts and
     unescaped `&`; `parseGeminiHtml` returns 3 messages roles USER/ASSISTANT/USER.
   - a page with none of the markers returns null (via `parseClaudeHtml`/`parseGeminiHtml` on
     `<html><body>plain</body></html>`).
   Do not weaken or edit any existing test; do not add dependencies.
