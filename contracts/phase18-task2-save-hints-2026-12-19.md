# Phase 18 Task 2 Contract: Fix Stale Save Hints + Regression Test

## Goal
Two Persian user-facing strings in `MainViewModel.kt` still tell the user to press a Save button "in the top bar" (نوار بالا) — that button was removed in commit 745a423. Point both at the real save paths (Workspace save button / Library), and add a regression test so the stale phrasing never returns.

## Scope (disjoint file set — modify ONLY these)
1. `app/src/main/java/com/example/ui/viewmodel/MainViewModel.kt`
   - Line 1185 (inside `createLocalBackupArchive`): replace
     `onError("هیچ مکالمهٔ ذخیره‌شده‌ای برای ساختن آرشیو نیست. در نوار بالا دکمهٔ  ذخیره را بزنید.")`
     with
     `onError("هیچ مکالمهٔ ذخیره‌شده‌ای برای ساختن آرشیو نیست. نخست در محیط کار یا کتابخانه مکالمه را ذخیره کنید.")`
   - Line 1697 (distillation success, recordId == null branch): replace
     `"پالایش هوشمند «${type.titleFa}» آماده شد. برای ماندن در تاریخچه، نخست مکالمه را با دکمهٔ  در نوار بالا ذخیره کنید."`
     with
     `"پالایش هوشمند «${type.titleFa}» آماده شد. برای ماندن در تاریخچه، نخست مکالمه را در محیط کار یا کتابخانه ذخیره کنید."`
   - Note the original strings have a double space before «ذخیره» (a removed icon slot). The replacements above remove it. Keep `${type.titleFa}` interpolation intact.
2. NEW file `app/src/test/java/com/example/CreateLocalBackupHintTest.kt` — a source-scan regression test in the style of existing tests in `app/src/test/java/com/example/` (plain JUnit4, read the source file as text):
   - Locate `MainViewModel.kt` via the same relative-path convention other source-scan tests in this folder use (check e.g. `PrivacyTextTest` or similar for the pattern; if none exists, use `File("src/main/java/com/example/ui/viewmodel/MainViewModel.kt")` with a `../` fallback walk — keep it simple and robust for Gradle test working dir = app module dir).
   - Assert: file content does NOT contain «نوار بالا».
   - Assert: file content DOES contain «در محیط کار یا کتابخانه».

## Hard constraints
- Do NOT change any logic, signatures, or other strings. Only the two lines above + the new test file.
- Do NOT run Gradle, adb, or devices (owner rule: no phone testing). Controller runs the test + Stage 3.
- Do NOT commit. Controller commits.
- Persian text must stay valid UTF-8, no BOM (existing files already are; edits via edit tool preserve this).

## Verify before reporting (grep only)
- `rg -n "نوار بالا" app/src/main` → 0 matches.
- `rg -n "در محیط کار یا کتابخانه" app/src/main` → exactly 2 matches (lines 1185, 1697 area).
- `git diff --stat` + `git status --short` show only MainViewModel.kt modified + the new test untracked.
- Report exact diff lines and the new test's assertions.
