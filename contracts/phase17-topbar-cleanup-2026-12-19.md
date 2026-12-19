# Phase 17 Contract: Remove Top-Bar Badge, Lightning Icon & Save Button

## Goal
From `AppTopBar` (المؤلف: owner request 2026-12-19), remove exactly three visible items:
1. The yellow lightning app-badge box (⚡ gradient Box at the start of the title row, lines ~54-68).
2. The «BiDi Pro» badge pill (lines ~87-101, including its Box/Text). Keep the session-title Text that shares that second line; when there is no active session, the second line simply disappears (do not leave an empty spacer row).
3. The Save IconButton (`save_session_button`, lines ~133-143) from the top-bar actions.

## Scope (Disjoint File Set)
Modify ONLY:
1. `app/src/main/java/com/example/ui/components/AppTopBar.kt`
2. Test files that assert on the removed nodes, ONLY if they fail because of this removal:
   - `app/src/androidTest/java/com/example/ExportFileProofTest.kt` (check for `save_session_button`)
   - `app/src/test/java/com/example/ui/components/AppTopBarTest.kt` or any test referencing `save_session_button` / "BiDi Pro" (search first)

## Requirements
- Keep the `onSaveSession` parameter in the `AppTopBar` signature and keep `MainActivity.kt` untouched (it passes `viewModel.saveActiveSessionToDatabase()`); the button is removed, not the save functionality (sessions still auto-save/persist as before). Remove only the IconButton UI and any now-unused imports (e.g. `Icons.Default.Save` in AppTopBar.kt, `Brush`/`Indigo40`/`Cyan40`/`size` if they become unused).
- After removing the ⚡ badge Box, the title Column must still be horizontally aligned sensibly (title + optional session subtitle directly after the row start).
- If `ExportFileProofTest` (or another test) taps `save_session_button` to save before exporting, replace that tap with the equivalent existing persistence path used elsewhere in tests (e.g. rely on auto-persistence or call the same save function the UI button called — read the test and the ViewModel first). Do NOT weaken assertions.
- Do NOT run Gradle. Do NOT commit. Do NOT touch any other file (screenshots/store-listing are out of scope).
- Report: exact lines removed/changed in each file, any test rewiring done and why, and confirmation that `save_session_button` and «BiDi Pro» no longer appear in `app/src/main`.
