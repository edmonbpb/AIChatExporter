# Phase 8 contract - review fixes and offline Grok extraction test (2026-12-17)

Shared contract for implementer agents. Read this whole file before editing.

## Rules for every agent

- Edit ONLY the files listed for your item. Do not touch any other file.
- Never run `gradlew`, `adb`, emulator, `git add/commit/push`, or any device command.
  `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` is allowed.
- Use the `read` and `edit` tools for every change; never retype Persian text by hand.
  Copy Persian literals byte-for-byte from this contract or from the existing file text.
- Keep comments short and factual. Never write the character sequence slash-star inside a
  comment or KDoc.
- No new Android permissions, no new Gradle dependencies, no config changes.
- Report: exact files changed, what each edit did, what you did not do, anything you guessed.

---

## Item 8A - review fixes (agent 1)

Files you own:

- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `scripts/security-gate.sh`
- `app/src/test/java/com/example/CloudFeaturesTest.kt`

### 1. `SettingsScreen.kt` - about card status text

Near line 1022 the current status line starts with the literal `"حالت محلی: ..."` and
contains a stray non-Persian syllable in the word after `خارج از این`. Replace the ENTIRE
`text = "..."` argument of that Text (line ~1022) with this exact string, byte-for-byte:

```
حالت محلی: گفتگوها و پشتیبان‌ها فقط در حافظهٔ همین دستگاه می‌مانند؛ بازکردنِ لینکِ اشتراک و پالایشِ هوشمند متن را به بیرون می‌فرستد، آن‌طور که در بالا نوشته شده است.
```

Do not change any other line in the file.

### 2. `MainActivity.kt` - incoming-share toast

Near line 350 in `handleIncomingIntent()`, the Toast text is currently one literal:

```
متنِ به‌اشتراک‌گذاشته‌شده نگه داشته شد؛ بعد از بازِ‌کردنِ قفل و پاسخِ ایمیل وارد می‌شود.
```

Replace that one string argument with a conditional so the account phrase is only shown
when `CloudFeatures.ACCOUNT_ENABLED` is true:

```kotlin
if (CloudFeatures.ACCOUNT_ENABLED) {
    "متنِ به‌اشتراک‌گذاشته‌شده نگه داشته شد؛ بعد از بازِ‌کردنِ قفل و پاسخِ ایمیل وارد می‌شود."
} else {
    "متنِ به‌اشتراک‌گذاشته‌شده نگه داشته شد؛ بعد از بازِ‌کردنِ قفل وارد می‌شود."
}
```

Both Persian literals above must be copied byte-for-byte. `CloudFeatures` is already imported
in `MainActivity.kt`. Do not touch anything else in this file.

### 3. `scripts/security-gate.sh` - explicit pass on the project_id check

In check `# 2`, inside `if [ -f "$ROOT/app/google-services.json" ]; then ... fi`, the inner check
currently only has an `if ... then fail ... fi` with no else branch. Add an else branch so a
present `google-services.json` whose `project_id` is NOT in `resources.arsc` prints a pass:

```bash
  if [ -n "$project_id" ] && timeout 60 grep -a -q "$project_id" "$work/resources.arsc"; then
    fail "the Firebase project_id ($project_id) leaked from google-services.json into resources.arsc"
  else
    pass "no Firebase project_id from google-services.json in resources.arsc"
  fi
```

Also replace the garbled non-ASCII character sequence in the comment line that contains
`fine` and `the artifact was built with -PpublicBuild=true` with a plain ASCII hyphen `-`
(so the comment reads `No google-services.json on this machine: fine - the artifact was built with -PpublicBuild=true`).
Keep the script LF line endings; do not change any other check.

### 4. `app/src/test/java/com/example/CloudFeaturesTest.kt` - lock still blocks shares

Add one new `@Test` method at the end of the class (before the closing brace) named
`withAccountsDisabledTheLockStillBlocksAnIncomingShare`. It must assert both:

- `workspaceMayOpen(signedIn = false, manualSignInRequested = false, signInRequiredOnStart = false, pendingVerificationEmail = null, lockInWay = true, accountEnabled = false)` is `false`
- `workspaceMayOpen(signedIn = false, manualSignInRequested = false, signInRequiredOnStart = false, pendingVerificationEmail = null, lockInWay = false, accountEnabled = false)` is `true`

Use `assertFalse` / `assertTrue` already imported. Do not change existing tests.

Run `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` and confirm
PASS with `findings=0`. Report the files changed and the Stage 3 result.

---

## Item 8B - decouple GrokShareImportTest from the live network (agent 2, after 8A)

Files you own:

- `app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt`
- `app/src/test/java/com/example/GrokShareImportTest.kt`
- New: `app/src/test/resources/grok_share_markdown.txt`

### 1. `SharedLinkExtractor.kt` - injectable OkHttpClient seam

Goal: tests can pass a scripted `OkHttpClient` into `extractFromUrl` so no request leaves the
JVM, while production callers stay unchanged.

- Rename the private val `httpClient` (line ~25) to `defaultHttpClient` and update its uses
  in `getText`, `executeFinalResponse`.
- Add a new fifth parameter with a default to `extractFromUrl`:
  `httpClient: OkHttpClient = defaultHttpClient` (keep the existing parameter order:
  `url, onProgress, aiStructurer, webCapture, httpClient`).
- Thread that `httpClient` parameter down to every tier and helper that performs a request:
  `tryDirectFetch`, `executeFinalResponse`, `tryFetchJinaReader`, `fetchJinaReader`,
  `tryFetchAllOrigins`. Keep their behavior and return values identical. Do not use a
  mutable/global override field; only parameter passing.
- Do not change any parsing rules, error message literals, or comments unrelated to this seam.

### 2. New fixture `app/src/test/resources/grok_share_markdown.txt`

Create this file with exactly this UTF-8 text (real reader-proxy Markdown shape saved from the
Grok share in the existing test):

```
Title: Chinese NBA Debate on Family Appropriateness | Shared Grok Conversation

URL Source: https://grok.com/share/bGVnYWN5LWNvcHk_07c07640-9b4b-487c-8ef9-c0856c02f5f8

Markdown Content:
Cookie notice. We use essential cookies.

## You

دو زن در ویدیو چه کسانی هستند

## Grok

Thought for 21s

**دو زن در ویدیو بریتنی رنر و سلینا پاول هستند.**

## You

اطلاعات بیشتری بده

## Grok

توضیح بیشتر درباره افراد مطرح‌شده.
```

Copy the Persian lines byte-for-byte from the existing test body (do not retype).

### 3. `GrokShareImportTest.kt` - deterministic offline test

Keep the two existing pure tests (`detectPlatformFromUrl_recognizesGrokShareLinks` and
`cleanShareMarkdown_preservesGrokTurns`) unchanged.

Replace `extractFromUrl_fetchesRealGrokShareAsConversation` with an offline test named
`extractFromUrl_readsGrokShareFromSavedMarkdownFixture` that:

- Reads the fixture from the test classpath with
  `javaClass.getResourceAsStream("/grok_share_markdown.txt")?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }`
  and fails with a clear message if null.
- Builds an `OkHttpClient` with a single `Interceptor` (or use `addInterceptor`) that:
  - for any request whose host is `grok.com` (or ends with `.grok.com`): returns HTTP 403 with
    an empty body (so tier 1 yields nothing and the extractor moves to tier 2);
  - for any request whose host is `r.jina.ai`: returns HTTP 200 with the fixture text as the
    response body (`text/plain; charset=utf-8`);
  - for any other host: returns HTTP 404 with an empty body.
  Use `okhttp3.Response.Builder()` with `Protocol.HTTP_1_1`, the request, a code, a message,
  `ResponseBody.create(...)` or `fixture.toResponseBody(...)` (pick the variant that compiles
  against the project's OkHttp version; check other tests such as
  `app/src/test/java/com/example/DriveAccessRefusedTest.kt` for the exact API already used).
- Calls `SharedLinkExtractor.extractFromUrl(<same grok share url>, httpClient = client)` and
  asserts the same things the old live test asserted: `result.getOrThrow().platform == PlatformPreset.GROK`,
  at least 2 messages, one message contains the first Persian question text, and an ASSISTANT
  message contains the Persian answer fragment (`بریتنی`). Copy those Persian fragments
  byte-for-byte from the existing test file.
- Never performs any real network call (no hostname resolution for grok.com / r.jina.ai is
  needed because the interceptor answers before the network).

Optionally keep a live-network test gated behind `Assume.assumeTrue(System.getProperty("runLiveNetworkTests") == "true")` only if you also keep it clearly skipped by default; the required part is that the default test run makes ZERO live requests.

Run `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` and confirm
PASS with `findings=0` (the new fixture is a captured artifact; if Stage 3 flags it as not
UTF-8 or Persian-integrity issue, report the exact stage output instead of editing around it).
Report the files changed and the Stage 3 result.

---

## Item 8C - DB write race in ProviderFlowEndToEndTest (Task 3 Step 1, agent 3)

File you own:

- `app/src/test/java/com/example/provider/ProviderFlowEndToEndTest.kt`

The test `completeProviderKeyToInferenceFlow` around lines 470-486 awaits
`!vm.distillationState.value.isRefining && currentResult contains the refined text`, then reads
`db.distillationDao().getDistillationsForSessionSync(sessionId)` synchronously. `runRefineChat`
writes the updated `AIDistillationEntity` to Room asynchronously, so the read can race the write
and see `firstProv.operationId`.

Fix:
1. After the existing `awaitCondition { ... }` block (around line 471-474) and BEFORE reading
   `storedAfterRefine`, add a second `awaitCondition` that waits until the Room row carries the
   refined provenance id:

```kotlin
        awaitCondition {
            db.distillationDao().getDistillationsForSessionSync(sessionId).singleOrNull()?.operationId ==
                refinedProv.operationId
        }
```

Note `refinedProv` is declared right after the existing await (`val refinedState =
vm.distillationState.value; val refinedProv = refinedState.provenance; assertNotNull(refinedProv)`),
so place the new awaitCondition AFTER the `refinedProv` assertions and BEFORE the
`val storedAfterRefine = ...` line. Do not change any assertion, Persian string, or other test.

**Compile fix (required):** `getDistillationsForSessionSync` is a `suspend fun`, and the
`awaitCondition` predicate lambda is not suspend, so calling it directly fails compilation with
"Suspension functions can only be called within coroutine body". Wrap the DAO call in `runBlocking`
as `DistillationProvenanceTest.kt:192` already does:

```kotlin
        awaitCondition {
            runBlocking { db.distillationDao().getDistillationsForSessionSync(sessionId) }
                .singleOrNull()?.operationId == refinedProv.operationId
        }
```

`kotlinx.coroutines.runBlocking` is already imported in this test file. Do not change
`awaitCondition`'s signature or any other test.

---

## Item 8D - bump release versionCode to 8 (agent 4, after 8C)

File you own:

- `app/build.gradle.kts`

`versionCode = 7` was already shipped (release seven, see commit 20f205c and
docs/reports/security-gate-2026-11-03.md). Per plan Task 7 Step 1, the next release must carry
`versionCode = 8`.

Change ONLY line 35 of `app/build.gradle.kts`:

- from: `    versionCode = 7`
- to:   `    versionCode = 8`

Leave `versionName = "1.0"` and every other line untouched. Do not change any signing,
publicBuild, or dependency configuration. Use the `edit` tool.

Do NOT run gradlew, adb, emulator, or git add/commit. You MAY run:
`powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`
(note: Stage 3 only scans app/src and docs; it may not cover build.gradle.kts, that is fine -
just report the result). Report the exact line changed and the Stage 3 result.

---

## Item 8E - plan Task 1: include MIGRATION_2_3 in ProviderSchemaMigrationTest (agent 5, after 8D)

File you own:

- `app/src/androidTest/java/com/example/provider/ProviderSchemaMigrationTest.kt`

The instrumented run on `R58X30GS9QJ` failed with
`IllegalStateException: A migration from 2 to 3 was required but not found` at line 59 because the
test's `Room.databaseBuilder` only registers `MIGRATION_1_2` while `AppDatabase` is version 3.
This is plan Task 1 (docs/superpowers/plans/2026-12-15-pre-release-fixes-and-release-gate.md
lines 22-67). Apply exactly the plan's Step 2:

1. Add import `com.example.data.local.MIGRATION_2_3` next to the existing
   `import com.example.data.local.MIGRATION_1_2`.
2. Change the builder call

```kotlin
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, TEST_DB)
            .addMigrations(MIGRATION_1_2)
            .build()
```

to

```kotlin
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, TEST_DB)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
```

Do not change anything else in the file (the `helper.runMigrationsAndValidate(TEST_DB, 2, true,
MIGRATION_1_2)` call stays as is). Use the `edit` tool.

Do NOT run gradlew, adb, emulator, or git add/commit. You MAY run:
`powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`
Report the exact lines changed and the Stage 3 result.

2. Run `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` and
   confirm PASS with `findings=0`. Report the edit and the result. Do not run gradlew.
