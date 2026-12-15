# Contract — ChatGPT Octane transcript share import (2026-12-15)

Found by the pre-release device test on `R58X30GS9QJ` with debug build `versionCode=7`:
importing `https://chatgpt.com/share/6b0461fe-3818-83e9-94f4-166149c06b79?ogimg=plain`
failed with `لایه ۱: HTTP ۲۰۰، ۱۲۰۹۲۶۷۹ بایت` and `لایه ۴/۵: نشانهٔ گفتگو نبود`.

## Measured page shape (2026-12-15, desktop/mobile HTML from chatgpt.com)

- `streamController.enqueue(` occurs **0** times; `__NEXT_DATA__` and `self.__next_f` are **0**.
- The conversation is a `<script id="octane-conversation-transcript" type="application/json">` block
  (~3.2 MB inside a ~12 MB page). Its JSON is:
  `{"label":"مکالمه","rows":[ {"key":..., "frame": {"role":"user|assistant", ...}, "source": {...}} , ...]}`
  - user row: `frame.role == "user"`, body in `frame.text` (string).
  - assistant row with markdown: `frame.role == "assistant"`, body in `source.markdown` (string).
  - assistant DIL row: `source.markdown` is `""`; body is `source.dil.fallbackMarkdown`
    (string, may contain HTML entities such as `&amp;`).
  - rows with any other role are ignored.
- Page title is in `<title>...</title>` (e.g. `طراحی پلان اپ اندروید`); `octane` `label` is only
  `مکالمه` and must not be used as the title.
- The page carries **no** model slug (`default_model_slug` occurs 0 times): `modelName` must be
  `ChatGPT` and `modelSlug` must stay `null` (honest label rule).
- Measured real page: 393 rows = 196 user + 197 assistant (193 markdown + 4 DIL, all 4 have
  `fallbackMarkdown`). A real import should produce 393 turns and `rejectedTurns == 0`.

## Ground rules for every agent

- Edit ONLY the files listed under your own item. No other file, no dependency change, no config.
- Never run `gradlew`, `adb`, or any device command. Never `git add`, `git commit`, `git push`.
- Copy user-facing strings byte-for-byte from this file; do not retype Persian from memory.
- Report: exact files changed, what you did not do, anything you guessed.

---

## Item 1 — read the Octane transcript (files: `ChatGptStreamDecoder.kt`, `SharedLinkExtractor.kt`)

1. `app/src/main/java/com/example/domain/parser/ChatGptStreamDecoder.kt`
   - Add `fun decodeOctaneTranscript(html: String): SharedConversationPayload?` that finds the
     `<script ... id="octane-conversation-transcript" ...>` block (case-insensitive, attribute
     order not assumed) and delegates to a pure `fun decodeOctaneJson(transcriptJson: String, pageTitle: String?): SharedConversationPayload?`.
   - `decodeOctaneTranscript` must not parse the whole 12 MB page: extract only the script body,
     and get the fallback title from the first `<title>...</title>` (case-insensitive, HTML
     unescape `&amp; &lt; &gt; &quot; &#39;`) trimmed, else `FALLBACK_TITLE`.
   - `decodeOctaneJson` must parse the body with `JSONObject` (org.json is on the JVM test
     classpath), iterate `rows` in order:
     - role = `frame.optString("role")` lowercased; ignore anything other than `user`/`assistant`.
     - user body = `frame.optString("text")`.
     - assistant body = first non-blank of `source.optString("markdown")`,
       `source.optJSONObject("dil")?.optString("fallbackMarkdown")`; HTML-unescape the chosen text
       (at least `&amp; &lt; &gt; &quot; &#39;`).
     - trim; skip blank bodies, except that an `assistant` row with no usable body increments
       `rejectedTurns` (same honesty rule as the rest of the decoder: it was a visible row we
       could not carry).
     - Return `null` when no turns survive; otherwise `SharedConversationPayload(title = pageTitle
       or FALLBACK_TITLE, modelName = FALLBACK_MODEL, turns = ..., modelSlug = null,
       rejectedTurns = count)`.
   - Do not change existing `decode`/flat-array behaviour or any existing string.

2. `app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt`
   - In `extractFromHtml`, `PlatformPreset.CHATGPT` branch, after
     `ChatGptStreamDecoder.decode(html)?.let { sessionFromTurns(it, cleanUrl) }?.takeIf { usable(it) }`
     and before `extractChatGptFromNextData(html)`, add the same `let { sessionFromTurns(it, cleanUrl) }?.takeIf { usable(it) }`
     step for `ChatGptStreamDecoder.decodeOctaneTranscript(html)`.
   - Nothing else in the file changes.

---

## Item 2 — tests for the Octane reader (files: `ChatGptOctaneTranscriptTest.kt`, fixture `chatgpt_octane_transcript.html`)

1. `app/src/test/resources/chatgpt_octane_transcript.html` (new, synthetic — MUST NOT contain
   text copied from the real link or any real person):
   - `<title>عنوان آزمایشی</title>` plus a `<script id="octane-conversation-transcript" type="application/json">`
     with rows in this order:
     a. user `frame.text` = `سلام تست`
     b. assistant `source.markdown` = `**پاسخ** نخست`
     c. user `frame.text` = `پرسش دوم`
     d. assistant `source.markdown` = `""` with `source.dil.fallbackMarkdown` = `خط &amp; دوم`
     e. assistant `source` with empty `markdown` and no `dil` (must count as one rejected turn)
     f. a row with role `system` (must be ignored)
   - Also include a bogus `streamController.enqueue(` string nowhere; keep the fixture small.

2. `app/src/test/java/com/example/ChatGptOctaneTranscriptTest.kt` (new, plain JUnit like
   `ChatGptStreamDecoderTest`, using `ChatGptStreamDecoder`):
   - test 1: `decodeOctaneTranscript(fixtureHtml)` returns non-null, title `عنوان آزمایشی`,
     modelName `ChatGPT`, modelSlug `null`, 4 turns, roles USER/ASSISTANT/USER/ASSISTANT, contents
     `سلام تست`, `**پاسخ** نخست`, `پرسش دوم`, `خط & دوم`, and `rejectedTurns == 1`.
   - test 2: `decodeOctaneJson` returns `null` for rows with no usable turns and for broken JSON.
   - test 3: existing stream decoder (`ChatGptStreamDecoder.decode(fixtureHtml)`) returns `null`
     on this fixture (the Octane page is not a streamController page), proving the new path is
     the one that must carry it.
   - Do not weaken or edit any existing test; do not add dependencies.
