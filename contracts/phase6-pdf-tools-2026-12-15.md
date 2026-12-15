# Contract — Phase 6: on-device PDF tools (2026-12-15)

Baseline: after the Phase 5 WebView commit (`Add WebView capture fallback tier for client-side share pages`).
Every agent dispatched for this contract reads THIS file first; the prompt only names the Item number.

## Ground rules for every agent

- Edit ONLY the files listed under your own item. No other file, no dependency change, no config.
- Never run `gradlew`, `adb`, or any device command. Never `git add`, `git commit`, `git push`.
- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` is allowed (it runs
  no Gradle) and must stay green: do not alter existing Persian text or its punctuation.
- Copy user-facing strings byte-for-byte from this file; do not retype Persian from memory. New
  source files that need no UI text are ASCII-only. Only `PdfToolsScreen.kt` carries the Persian
  strings quoted for it below.
- Everything runs on the device. No uploads, no new Android permissions, no new Gradle dependencies.
  Use only `android.graphics.*`, `android.graphics.pdf.PdfDocument`, `android.graphics.pdf.PdfRenderer`.
- Keep every existing public behavior unless the item says otherwise. No unrelated refactoring.
- Report back: exact files changed, numbered items done, anything not done, anything guessed.

---

## Item 13 — Pure PDF tool planner (JVM-testable)

Files: new `app/src/main/java/com/example/domain/pdf/PdfToolPlanner.kt`,
new `app/src/test/java/com/example/PdfToolPlannerTest.kt`.

Create `internal object PdfToolPlanner` in package `com.example.domain.pdf`. Pure Kotlin/JVM only (no
`android.*` imports).

1. `fun parsePageSelection(input: String, pageCount: Int): List<Int>?`:
   - `pageCount <= 0` → null. Blank `input` → null.
   - Trim, then split on `,`. More than 200 tokens → null. Any empty token → null.
   - A token with `-`: split on `-`; must be exactly two parts; both `toIntOrNull()` non-null;
     `start >= 1`, `end >= start`, `end <= pageCount`; otherwise null. Add the whole range
     `start..end` (a range wider than `pageCount` is already rejected by `end <= pageCount`).
   - A token without `-`: `toIntOrNull()` non-null and in `1..pageCount`; otherwise null.
   - Collect into a set, return the sorted unique list; return null if it is empty.
2. `fun rotateDegreesOrNull(input: String): Int?`: trimmed `"90"` → 90, `"180"` → 180, `"270"` → 270,
   anything else (including `"0"`, `"45"`, `""`, `"abc"`) → null.
3. `fun outputFileName(base: String, suffix: String): String`:
   - Helper `sanitize(value: String): String = value.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_', '-').take(40)`.
   - Base: `base.trim()`; drop the last extension with `substringBeforeLast('.')` (a string with no
     dot stays as is; a trailing dot loses the dot); then `sanitize`; empty → `"document"`.
   - Suffix: `sanitize(suffix)`; empty → `"output"`.
   - Return `"<base>_<suffix>.pdf"`.

4. Tests `PdfToolPlannerTest.kt` (plain JUnit, ASCII only):
   - `parsePageSelection`:
     `"1,3,5-7"` with 8 → `[1, 3, 5, 6, 7]`; `"3-5,1,3"` with 5 → `[1, 3, 4, 5]`;
     `""` / `"   "` → null; `"1"` with 0 → null; `"0"` → null; `"1-9"` with 8 → null;
     `"5-3"` → null; `"a"` → null; `"1,,2"` → null; `"-1"` → null; `"1-"` → null; `"1-2-3"` → null;
     `"8"` with 8 → `[8]`.
   - `rotateDegreesOrNull`: `"90"`→90, `" 180 "`→180, `"270"`→270, `"0"`→null, `"45"`→null,
     `""`→null, `"abc"`→null.
   - `outputFileName`: `("My File.v2.pdf", "merged")` → `"My_File_v2_merged.pdf"`;
     `("", "merged")` → `"document_merged.pdf"`; `("../a b", "x")` → `"a_b_x.pdf"`;
     `("Report", "  ")` → `"Report_output.pdf"`; a 60-character base is truncated so the part
     before `_` is at most 40 characters.

---

## Item 14 — Android PDF operations (glue over PdfRenderer and PdfDocument)

Files: new `app/src/main/java/com/example/domain/pdf/PdfToolEngine.kt`.

Create `internal object PdfToolEngine` in package `com.example.domain.pdf` (Android code; no JVM
test for this item, it is not JVM-testable). API:

```kotlin
fun pageCount(file: File): Int
fun merge(inputs: List<File>, output: File): Result<Unit>
fun extractPages(input: File, pages: List<Int>, output: File): Result<Unit>
fun rotate(input: File, output: File, degrees: Int): Result<Unit>
fun compress(input: File, output: File, scalePercent: Int = 70, jpegQuality: Int = 60): Result<Unit>
fun addPageNumbers(input: File, output: File, persianDigits: Boolean = false): Result<Unit>
fun addTextWatermark(input: File, output: File, text: String): Result<Unit>
fun imagesToPdf(images: List<File>, output: File): Result<Unit>
```

Implementation rules:

1. Common helpers:
   - `private const val RENDER_SCALE = 2f` (bitmap pixels per PDF point when rasterizing),
     `A4_WIDTH = 595`, `A4_HEIGHT = 842`.
   - `renderPage(page: PdfRenderer.Page, scale: Float = RENDER_SCALE): Bitmap` — `Bitmap.createBitmap(
     (page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1),
     Bitmap.Config.ARGB_8888)`, `page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)`;
     return the bitmap.
   - `private fun <T> withInput(file: File, block: (PdfRenderer) -> T): T` — open
     `ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)`, create `PdfRenderer(pfd)`,
     close renderer and pfd in `finally`.
   - `private fun writeDocument(output: File, block: (PdfDocument) -> Unit)`: ensure
     `output.parentFile?.mkdirs()`, create `PdfDocument()`, run `block`, then `doc.writeTo(FileOutputStream(output))`
     and `doc.close()` in `finally`. If anything throws, delete a partially written `output` and
     rethrow.
   - `fun pageCount(file: File): Int`: `runCatching { withInput(file) { it.pageCount } }.getOrDefault(-1)`.
   - Every public operation wraps its work in `runCatching { ...; Unit }` and returns the `Result`;
     argument checks fail fast with `require(...)` (e.g. empty inputs, blank watermark text, bad
     degrees, empty page list, out-of-range page index). Never leave a half-written output file on
     failure.

2. `merge`: `require(inputs.isNotEmpty())`; for each input file, open with `withInput`, iterate every
   page `0 until renderer.pageCount`, open page, render at `RENDER_SCALE`, create an output page of
   the SAME dimensions in points (`page.width`, `page.height`) with a running 1-based page number in
   one shared `PdfDocument`; draw the bitmap into `RectF(0f, 0f, page.width.toFloat(), page.height.toFloat())`;
   `finishPage`; close the source page.

3. `extractPages`: `require(pages.isNotEmpty())`; for each 1-based index in `pages`, verify it is in
   `1..renderer.pageCount` (ignore out-of-range? NO — `require(index in 1..renderer.pageCount)`), open
   page `index - 1`, render at `RENDER_SCALE`, write an output page with the source page's point size
   and page number `outputIndex + 1`.

4. `rotate`: `require(degrees == 90 || degrees == 180 || degrees == 270)`; for each source page:
   render bitmap at `RENDER_SCALE`; rotate with `Matrix().apply { postRotate(degrees.toFloat()) }` and
   `Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)`; output point size is
   `(page.width, page.height)` for 180 and `(page.height, page.width)` for 90/270; draw the rotated
   bitmap into `RectF(0f, 0f, outWidth.toFloat(), outHeight.toFloat())`. Recycle intermediate
   bitmaps where practical.

5. `compress`: coerce `scalePercent` into `30..100` and `jpegQuality` into `10..100`. Render each
   page at `scale = RENDER_SCALE * scalePercent / 100f`. To make the embedded image actually
   smaller, round-trip the bitmap through JPEG: `ByteArrayOutputStream`, `bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)`,
   `BitmapFactory.decodeByteArray(bytes, 0, bytes.size)`, draw the decoded bitmap into the output page
   of the source page's point size (`RectF(0f, 0f, page.width.toFloat(), page.height.toFloat())`). If
   `decodeByteArray` returns null, fall back to drawing the rendered bitmap.

6. `addPageNumbers`: for each source page (total `pageCount`): render at `RENDER_SCALE`, draw the
   rendered bitmap into the page canvas covering `(0f, 0f, page.width, page.height)`; then draw the
   label `"<current> / <total>"` (current = 1-based index) where each number goes through
   `BidiEngine.toPersianDigits(n.toString())` when `persianDigits` is true (import
   `com.example.domain.bidi.BidiEngine`). Paint: `color = Color.DKGRAY`, `textAlign = Paint.Align.CENTER`,
   `textSize = 12f` (canvas coordinates are PDF points), position `(page.width / 2f, page.height - 24f)`.

7. `addTextWatermark`: `require(text.isNotBlank())`; for each source page: render at `RENDER_SCALE`,
   draw the rendered bitmap into the page canvas covering the whole page; then draw the watermark text
   centered and rotated: `val paint = Paint().apply { color = Color.GRAY; alpha = 70; textAlign = Paint.Align.CENTER; textSize = minOf(page.width, page.height) / 6f }`;
   `canvas.save()`, `canvas.rotate(-30f, page.width / 2f, page.height / 2f)`,
   `canvas.drawText(text, page.width / 2f, page.height / 2f, paint)`, `canvas.restore()`.

8. `imagesToPdf`: `require(images.isNotEmpty())`; for each image file decode bounds first
   (`BitmapFactory.Options().apply { inJustDecodeBounds = true }`), reject files whose bounds are not
   positive; compute `scale = minOf(A4_WIDTH.toFloat() / bounds.outWidth, A4_HEIGHT.toFloat() / bounds.outHeight)`
   if smaller than 1 else use 1; decode with `inSampleSize` to stay near a 4 MP cap (a power-of-two
   sample size computed from the target dimensions is fine). Create one A4 page (`595 x 842`) per
   decodable image, draw the bitmap centered in `RectF` scaled by `scale`. Files that fail to decode
   are skipped; if no image decoded at all → `require`/failure (return `Result.failure(IllegalArgumentException(...))`).

9. Use `try/finally` around every source `PdfRenderer.Page` (always `page.close()`) and recycled
   bitmaps are not mandatory but no bitmap may be kept open between loops. ASCII-only source.

---

## Item 15 — PDF Tools screen and navigation wiring

Files: new `app/src/main/java/com/example/ui/screens/PdfToolsScreen.kt`,
`app/src/main/java/com/example/ui/components/AppNavigation.kt`,
`app/src/main/java/com/example/MainActivity.kt`.

1. `AppNavigation.kt`:
   - Import `Icons.Filled.PictureAsPdf` and `Icons.Outlined.PictureAsPdf` (both exist in
     material-icons-extended).
   - Append one entry at the END of the `AppScreen` enum (after `SETTINGS`):
     `PDF_TOOLS("<Persian title from table below>", "PDF Tools", Icons.Filled.PictureAsPdf, Icons.Outlined.PictureAsPdf, "tab_pdf_tools", null)`.
   - In the progressive `visibleScreens` filter in `AppBottomNavBar`, treat `AppScreen.PDF_TOOLS`
     like `LIBRARY`/`SETTINGS` (always visible):
     `screen in unlockedScreens || screen == AppScreen.IMPORT || screen == AppScreen.LIBRARY || screen == AppScreen.SETTINGS || screen == AppScreen.PDF_TOOLS`.
   - No other line changes.

2. `MainActivity.kt`:
   - Import `com.example.ui.screens.PdfToolsScreen`.
   - In the screen `when`, add `AppScreen.PDF_TOOLS -> PdfToolsScreen()`.
   - In the BackHandler side-tab condition (currently `if (currentScreen == AppScreen.LIBRARY || currentScreen == AppScreen.SETTINGS)`),
     also include `|| currentScreen == AppScreen.PDF_TOOLS` so back returns to the previous tab.
   - No other line changes.

3. New `PdfToolsScreen.kt` (package `com.example.ui.screens`), `@Composable fun PdfToolsScreen(modifier: Modifier = Modifier)`:
   - Self-contained: uses `LocalContext.current`, `rememberCoroutineScope()`, `remember { mutableStateOf(...) }`;
     no ViewModel changes.
   - State: selected tool index (7 tools), selected input `Uri` list, page-selection text, rotate
     text, compress percent text, watermark text, `isWorking: Boolean`, `message: String?`,
     `resultRecord: ExportRecord?`.
   - Seven tools in a selectable list/cards inside a `LazyColumn` or `Column` with
     `verticalScroll(rememberScrollState())`; each card `testTag("pdf_tool_<key>")` with keys
     `merge`, `extract`, `rotate`, `compress`, `numbers`, `watermark`, `images`. Labels in the table
     below.
   - File pickers via `rememberLauncherForActivityResult`:
     - PDF single: `ActivityResultContracts.OpenDocument()` launched with `arrayOf("application/pdf")`.
     - PDF multiple (merge): `ActivityResultContracts.OpenMultipleDocuments()` launched with `arrayOf("application/pdf")`.
     - Images multiple: `ActivityResultContracts.GetMultipleContents()` launched with `"image/*"`.
     Keep selected URIs in state; show the number of picked files (with Persian digits when
     `BidiEngine.toPersianDigits` is not required — plain numbers are fine).
   - Options per tool:
     - extract: an `OutlinedTextField` for the page selection, label from table, `testTag("pdf_pages_input")`.
     - rotate: an `OutlinedTextField` for degrees (or three filter chips is fine), `testTag("pdf_rotate_input")`.
     - compress: `OutlinedTextField` for percent, `testTag("pdf_compress_input")`.
     - watermark: `OutlinedTextField` for the text, `testTag("pdf_watermark_input")`.
   - Run button (`testTag("pdf_run_btn")`), enabled when `!isWorking`; on click:
     - Validate inputs on the main thread; if missing show the matching message from the table and return.
     - Switch to `scope.launch { isWorking = true; ...; withContext(Dispatchers.IO) { ... }; isWorking = false }`.
     - Inside IO: copy each picked `Uri` to a temp file under `File(context.cacheDir, "pdf_tools_in")`
       (create the directory; file names `in_0.pdf` / `in_0.img`; copy with `contentResolver.openInputStream(uri)`),
       then call the matching `PdfToolEngine` function. Output directory: `File(context.filesDir, "documents")`
       (create if needed). Output name: `PdfToolPlanner.outputFileName(base, suffix)` where `base` is
       the picked file's display name (query `contentResolver` with `OpenableColumns.DISPLAY_NAME` for
       the first URI; if null/blank use `"document"`), suffixes: merge → `merged`, extract → `pages`,
       rotate → `rotated`, compress → `compressed`, numbers → `numbered`, watermark → `watermarked`,
       images → `images`. For extract, parse pages with `PdfToolPlanner.parsePageSelection(text, PdfToolEngine.pageCount(input))`
       — if null show the invalid-selection message. For rotate use `PdfToolPlanner.rotateDegreesOrNull(text)`.
       For compress parse the text as an Int in 30..100 (blank → 70; invalid → message). For watermark
       reject blank text.
     - On success: build `ExportRecord(sessionId = "pdf-tools", sessionTitle = output.name, fileName = output.name, format = ExportFormat.PDF, filePath = output.absolutePath, fileSizeFormatted = "<size> KB")`
       store it in `resultRecord`, set `message` to the success message + file name. On failure set
       `message` to the error prefix + `failure.message`.
     - Delete the temporary input files inside a `finally` on IO (use `runCatching`).
   - Results area: when `resultRecord != null`, show two buttons: share (calls
     `FileShareHelper.shareFile(context, record)`) and open (calls `FileShareHelper.openFile(context, record)`);
     labels from the table.
   - Message area: when `message != null`, show it in a `Text`; while `isWorking` show the working
     label. Use a `Card`/`Surface` look consistent with other screens (`MaterialTheme.colorScheme`,
     `RoundedCornerShape`, `Modifier.padding(16.dp)`, `testTag("pdf_tools_screen")` on the root).
   - Persian strings: copy byte-for-byte from this table (do not retype):
     - title: `ابزارهای PDF`
     - tool merge: `ادغام چند PDF`
     - tool extract: `جداسازی صفحات`
     - tool rotate: `چرخش صفحات`
     - tool compress: `فشرده‌سازی PDF`
     - tool numbers: `شماره‌گذاری صفحات`
     - tool watermark: `واترمارک متنی`
     - tool images: `تبدیل تصویر به PDF`
     - pick PDF single: `انتخاب فایل PDF`
     - pick PDF multiple: `انتخاب چند فایل PDF`
     - pick images: `انتخاب تصاویر`
     - label pages: `شماره صفحات (مثلاً 1-3,5)`
     - label rotate: `درجه چرخش (90، 180 یا 270)`
     - label compress: `کیفیت فشرده‌سازی (30 تا 100)`
     - label watermark: `متن واترمارک`
     - run: `اجرا`
     - share: `اشتراک‌گذاری`
     - open: `باز کردن`
     - working: `در حال پردازش...`
     - done prefix: `انجام شد: `
     - error prefix: `خطا: `
     - missing PDF: `ابتدا یک فایل PDF انتخاب کنید.`
     - missing images: `ابتدا تصاویر را انتخاب کنید.`
     - invalid pages: `شماره صفحات معتبر نیست.`
     - invalid rotate: `درجه چرخش باید 90، 180 یا 270 باشد.`
     - invalid compress: `کیفیت فشرده‌سازی باید بین 30 تا 100 باشد.`
     - missing watermark: `متن واترمارک را وارد کنید.`

4. Check compile-level details: imports for `android.net.Uri`, `android.provider.OpenableColumns`,
   `androidx.activity.compose.rememberLauncherForActivityResult`, `androidx.activity.result.contract.ActivityResultContracts`,
   `androidx.compose.foundation.rememberScrollState`, `androidx.compose.foundation.verticalScroll`,
   `kotlinx.coroutines.Dispatchers`, `kotlinx.coroutines.launch`, `kotlinx.coroutines.withContext`,
   `com.example.data.model.ExportFormat`, `com.example.data.model.ExportRecord`,
   `com.example.domain.exporter.FileShareHelper`, `com.example.domain.pdf.PdfToolEngine`,
   `com.example.domain.pdf.PdfToolPlanner`. In Kotlin KDoc/comments never write a literal slash-star
   sequence (it nests block comments and breaks the build).
