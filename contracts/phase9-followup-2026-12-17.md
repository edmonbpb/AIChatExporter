# Phase 9 contract - plan Task 2 race guard and Task 4 polish (2026-12-17)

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

## Item 9A - plan Task 2: cold-start share vs resume-draft race (agent 1)

Files you own:

- `app/src/main/java/com/example/ui/viewmodel/MainViewModel.kt`
- `app/src/test/java/com/example/ShareDraftRaceTest.kt` (new file)

### 1. `MainViewModel.kt` - guard the draft-restore coroutine

In `init`, the draft restore block currently starts near line 804:

```kotlin
        viewModelScope.launch {
            val draft = withContext(Dispatchers.IO) { draftStore.load() }
            if (draft == null || draft.messages.isEmpty()) return@launch

            val stored = chatDao.getSessionById(draft.id)
            // A transcript shared into a dead process is parsed on another dispatcher and may already
            // be loaded by now; that conversation is newer than the draft and must survive.
            if (_activeSession.value != null) return@launch
```

Make exactly these two changes inside that block, keeping the existing comment lines:

1. Add this guard as the FIRST statement inside `viewModelScope.launch {` (before
   `val draft = withContext(...)`):

```kotlin
            if (_activeSession.value != null || isExtractingUrl.value || heldShare.value != null) return@launch
```

2. Replace the existing line

```kotlin
            if (_activeSession.value != null) return@launch
```

(after the comment that ends with `must survive.`) with:

```kotlin
            if (_activeSession.value != null || isExtractingUrl.value || heldShare.value != null) return@launch
```

Do not change any other line in `MainViewModel.kt`.

### 2. `ShareDraftRaceTest.kt` - new Robolectric test

Create `app/src/test/java/com/example/ShareDraftRaceTest.kt` in package `com.example`.
Follow the style of `HeldShareTest.kt` / `ResumeDraftStoreTest.kt` already in the repo.

Test class setup:

- Annotate with `@RunWith(RobolectricTestRunner::class)`, `@Config(sdk = [34])`,
  `@LooperMode(LooperMode.Mode.PAUSED)`.
- In `@Before`: get `Application` via `ApplicationProvider.getApplicationContext()`, clear
  `aichat_auth_prefs`, and delete `File(application.filesDir, "resume_draft.json")` (plus its
  `.tmp` sibling) so tests start clean.
- Helper `seedDraft(id: String): ChatSession`: build a `ChatSession` with unique id, a non-empty
  Persian title, `PlatformPreset.CHATGPT`, one USER message and one ASSISTANT message (all
  required ChatMessage fields: unique message ids, `timestamp`, `direction = TextDirection.RTL`,
  `reasoning = null`, `codeSnippets = emptyList()`), then save it with
  `ResumeDraftStore(application).save(session)` and return it. Copy field shapes from
  `ResumeDraftStoreTest.kt` (`draftSession()`) so it compiles.
- Helper `newViewModel()`: `MainViewModel(application, FakeAccountService(), InMemoryKeyStorage())`.
  Cancel `viewModelScope` in `@After` / at the end of each test (`import
  androidx.lifecycle.viewModelScope`, `import kotlinx.coroutines.cancel`).
- Helper `settleMainLooperUntilDone()` for the racing tests: under `LooperMode.PAUSED`, loop for
  up to 2 seconds doing `shadowOf(Looper.getMainLooper()).idle()` (import
  `org.robolectric.Shadows.shadowOf`, `android.os.Looper`) and `Thread.sleep(20)`, breaking early
  if `model.currentScreen.value == AppScreen.WORKSPACE`.

Tests:

1. `activeExtractionBlocksDraftRestore`: seed the draft; create the view model; IMMEDIATELY (same
   test thread, before idling the looper) set `model.isExtractingUrl.value = true`; run the
   settle loop; assert `model.currentScreen.value != AppScreen.WORKSPACE` (prefer
   `assertEquals(AppScreen.IMPORT, ...)`) and `assertNull(model.activeSession.value)`.
   Import `com.example.ui.components.AppScreen` (check the exact package where `AppScreen` lives:
   `app/src/main/java/com/example/ui/components/AppNavigation.kt`).
2. `heldShareBlocksDraftRestore`: seed the draft; create the view model; IMMEDIATELY call
   `model.holdIncomingShare("https://chatgpt.com/share/6b0461fe-3818-83e9-94f4-166149c06b79")`;
   run the settle loop; assert `model.currentScreen.value != AppScreen.WORKSPACE` and
   `assertNull(model.activeSession.value)`.
3. `draftStillRestoresWhenNothingIsHappening`: seed the draft; create the view model; loop for up
   to 3 seconds idling the main looper until `model.currentScreen.value == AppScreen.WORKSPACE`;
   assert the draft id became `model.activeSession.value?.id`.

The test file must have NO non-ASCII literals unless copied byte-for-byte from this contract
or from an existing file. Use the Persian title from this contract only if you need a Persian
title:
`گفتگوی آزمایشی`
(The contract author copied it from a UTF-8 source; copy it byte-for-byte.)

### 3. Run the allowed check

Run:
`powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`
and report the result line (`findings=0` expected).

---

## Item 9B - plan Task 4 part 1: `PdfToolsScreen` counter, Persian digits, Downloads, subtitle wiring + UI test (agent 2)

Files you own:

- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/ui/screens/PdfToolsScreen.kt`
- `app/src/test/java/com/example/PdfToolsUiTest.kt` (new file)

### 1. `PdfToolsScreen.kt` - parameter and count label

1. Add import `com.example.domain.bidi.BidiEngine` next to the other `com.example` imports
   (keep imports alphabetical if the surrounding block is alphabetical).
2. Change the composable signature (currently line 76) from:

```kotlin
@Composable
fun PdfToolsScreen(modifier: Modifier = Modifier) {
```

to:

```kotlin
@Composable
fun PdfToolsScreen(
    modifier: Modifier = Modifier,
    usePersianDigits: Boolean = true
) {
```

3. Replace the counter `Text` block (currently lines 196-199):

```kotlin
            Text(
                text = pickedUris.size.toString(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
```

with:

```kotlin
            val selectedCount = if (usePersianDigits) {
                BidiEngine.toPersianDigits(pickedUris.size.toString())
            } else {
                pickedUris.size.toString()
            }
            Text(
                text = "تعداد فایل انتخاب‌شده: $selectedCount",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
```

The Persian literal above (`تعداد فایل انتخاب‌شده: ` including the ZWNJ in `انتخاب‌شده`) must be
copied byte-for-byte from this contract.

4. In the `"numbers"` branch of the `when (toolKey)` (currently lines 369-372), change:

```kotlin
                                        "numbers" -> PdfToolEngine.addPageNumbers(
                                            inputs.first(),
                                            outputFile
                                        )
```

to:

```kotlin
                                        "numbers" -> PdfToolEngine.addPageNumbers(
                                            inputs.first(),
                                            outputFile,
                                            persianDigits = usePersianDigits
                                        )
```

### 2. `PdfToolsScreen.kt` - publish the PDF to public Download

1. Add import `com.example.domain.exporter.DownloadsPublisher`.
2. In the success branch of the tool run (currently lines 384-398), replace:

```kotlin
                                    } else {
                                        val sizeKb = (outputFile.length() / 1024).coerceAtLeast(1L)
                                        val record = ExportRecord(
                                            sessionId = "pdf-tools",
                                            sessionTitle = outputFile.name,
                                            fileName = outputFile.name,
                                            format = ExportFormat.PDF,
                                            filePath = outputFile.absolutePath,
                                            fileSizeFormatted = "$sizeKb KB"
                                        )
                                        PdfToolOutcome(
                                            record = record,
                                            message = "$PDF_DONE_PREFIX${outputFile.name}"
                                        )
                                    }
```

with:

```kotlin
                                    } else {
                                        val sizeKb = (outputFile.length() / 1024).coerceAtLeast(1L)
                                        val record = ExportRecord(
                                            sessionId = "pdf-tools",
                                            sessionTitle = outputFile.name,
                                            fileName = outputFile.name,
                                            format = ExportFormat.PDF,
                                            filePath = outputFile.absolutePath,
                                            fileSizeFormatted = "$sizeKb KB"
                                        )
                                        val publish = DownloadsPublisher.publish(
                                            context,
                                            outputFile,
                                            outputFile.name,
                                            "application/pdf"
                                        )
                                        val downloadNote = if (publish is DownloadsPublisher.Outcome.Published) {
                                            "\nرونوشت در پوشهٔ Download ذخیره شد: ${publish.displayName}"
                                        } else {
                                            ""
                                        }
                                        PdfToolOutcome(
                                            record = record,
                                            message = "$PDF_DONE_PREFIX${outputFile.name}$downloadNote"
                                        )
                                    }
```

The Persian string inside `downloadNote` must be copied byte-for-byte from this contract (it is
the same wording `DocumentExporter.kt` line 93 uses). Do not change any other line.

### 3. `MainActivity.kt` - pass the digit preference

At the `AppScreen.PDF_TOOLS` branch (currently line 519) change:

```kotlin
                    AppScreen.PDF_TOOLS -> PdfToolsScreen()
```

to:

```kotlin
                    AppScreen.PDF_TOOLS -> PdfToolsScreen(usePersianDigits = usePersianDigits)
```

`usePersianDigits` is already collected in that composable scope (near line 468). Do not change
anything else in `MainActivity.kt`.

### 4. `PdfToolsUiTest.kt` - new Robolectric Compose test

Create `app/src/test/java/com/example/PdfToolsUiTest.kt` in package `com.example`.

- Use the same setup style as `ExportTargetUiTest.kt`: `@RunWith(RobolectricTestRunner::class)`,
  `@Config(sdk = [34])`, `@LooperMode(LooperMode.Mode.PAUSED)`, `@get:Rule val compose =
  createComposeRule()`.
- One test `pdfToolsScreenShowsPersianLabeledCounterAndNoBareZero`:
  - `compose.setContent { MaterialTheme { PdfToolsScreen(usePersianDigits = true) } }`
  - assert the node with exact text `تعداد فایل انتخاب‌شده: ۰` exists (`onNodeWithText(...).assertExists()`).
  - assert no node has exact text `0`:
    `compose.onAllNodesWithText("0").fetchSemanticsNodes().isEmpty()` is true.
- Copy the two Persian strings (`تعداد فایل انتخاب‌شده: ۰`) byte-for-byte from this contract.
- Do not use a ViewModel in this test.

---

## Item 9C - plan Task 4 part 2: export subtitle and extractor typo (agent 3)

Files you own:

- `app/src/main/java/com/example/ui/screens/ExportStudioScreen.kt`
- `app/src/main/java/com/example/domain/parser/SharedLinkExtractor.kt`

### 1. `ExportStudioScreen.kt` - subtitle mentions HTML and EPUB

At line 159 the banner currently reads:

```kotlin
                            text = "تولید Word (.docx)، PDF، اسلایدهای ارائه (.pptx)، Markdown و JSON",
```

Replace the whole literal with this exact string, byte-for-byte:

```kotlin
                            text = "تولید Word (.docx)، PDF، اسلاید (.pptx)، HTML، EPUB، Markdown و JSON",
```

Do not change any other line in the file.

### 2. `SharedLinkExtractor.kt` - fix the typo in the diagnostic strings

The word `کاراکار` appears 4 times in this file (near lines 214, 223, 711, 722). Replace every
occurrence of `کاراکار` with `کاراکتر` using the `edit` tool with `replaceAll = true`. Do not
change any other word or punctuation.

### 3. Run the allowed check

Run:
`powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`
and report the result line (`findings=0` expected).
