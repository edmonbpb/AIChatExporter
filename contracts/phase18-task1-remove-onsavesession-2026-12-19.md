# Phase 18 Task 1 Contract: Remove Dead onSaveSession Parameter

## Goal
`AppTopBar` no longer renders a Save button (commit 745a423), so its `onSaveSession` callback is dead. Remove it everywhere so the codebase compiles clean with no dead parameter.

## Scope (disjoint file set — modify ONLY these)
1. `app/src/main/java/com/example/ui/components/AppTopBar.kt` — remove line 30 param `onSaveSession: () -> Unit,` (and trailing comma handling).
2. `app/src/main/java/com/example/MainActivity.kt` — at line ~460 remove the argument `onSaveSession = { viewModel.saveActiveSessionToDatabase() },`.
3. `app/src/test/java/com/example/ExitAppButtonTest.kt` — at line ~71 remove `onSaveSession = { },`.

## Hard constraints
- Do NOT touch `viewModel.saveActiveSessionToDatabase()` definition or its other live callers (WorkspaceScreen.kt:370, LibraryScreen.kt:193, MainActivity.kt:561). Search to confirm each remains.
- Do NOT run Gradle, adb, emulator, or devices (owner rule: no phone testing). Controller runs tests.
- Do NOT commit. Controller commits.
- Do NOT print secrets.

## Verify before reporting (grep only)
- `rg -n "onSaveSession" app/` returns 0 matches.
- `rg -n "saveActiveSessionToDatabase" app/src/main` still shows the definition + >=3 live callers.
- `git diff --stat` shows only the 3 files above.
- Report exact diff summary per file.
