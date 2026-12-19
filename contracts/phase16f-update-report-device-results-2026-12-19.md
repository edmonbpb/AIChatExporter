# Phase 16f Contract: Update Final Go/No-Go Report with Real Device Results

## Goal
Update `docs/reports/release-readiness-v1.0-vc8-2026-12-19.md` to replace the earlier "NOT RUN (device disconnected)" entries for Task 6 and Task 7 with the real measured results collected on `R58X30GS9QJ` (`SM-A155F`, Android 16) on 2026-12-19.

## Scope
Modify ONLY: `docs/reports/release-readiness-v1.0-vc8-2026-12-19.md`
Do NOT run Gradle. Do NOT commit. Do NOT touch any other file.

## Measured Facts to Record Verbatim
- **Task 6 (`connectedDebugAndroidTest` on `R58X30GS9QJ` / `SM-A155F` - Android 16):**
  - First attempt hit `INSTALL_FAILED_UPDATE_INCOMPATIBLE` (previous release/signature residue); after clean `app-debug.apk` install, re-run succeeded: **29/29 PASSED**, `failures=0`, `errors=0`, `skipped=0`, `TEST_EXIT=0`, `BUILD SUCCESSFUL in 4m 18s`.
  - Suites verified: `EncryptedKeyStorageTest` (1), `ExampleInstrumentedTest` (1), `ExportFileProofTest` (4), `ImageAttachmentMigrationTest` (1), `PdfParagraphSideTest` (2), `PersistenceRoundTripTest` (1), `RealUserScenarioPhase02ImportTest` (6), `RealUserScenarioPhase35ExportTest` (5), `RealUserScenarioPhase69LifecycleTest` (6), `RestoreWriteTest` (1), `ProviderSchemaMigrationTest` (1).
  - Crash buffer (`logcat -b crash`): empty (0 crashes).
- **Task 7 (Signed `app-release.apk`, 49,512,499 B, SHA-256 `555A0085...2AD51B`, clean install on `R58X30GS9QJ`):**
  - Install: `Success`; `versionCode=8 minSdk=29 targetSdk=36 versionName=1.0`; `flags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]` (no `DEBUGGABLE`, no `ALLOW_BACKUP`).
  - Scenario 1 (Cold start & local-only UI): **PASS** (`LaunchState: COLD`, `TotalTime: 1119ms`); opened straight into Import screen (no login/signup/Drive); Settings shows `1.0 (8)`, `OpenAI`, `Anthropic`, `oaiusercontent.com`, `Backup JSON` (no `ZIP/JSON`); Library backup tab shows `Backup JSON` (no `ZIP/JSON`).
  - Scenario 2 (PDF Tools UI): **PASS** — all 7 tools visible (incl. `تبدیل تصویر به PDF`); offline generation covered by Task 6 instrumented tests.
  - Scenario 3 (Invalid URL & `ACTION_SEND`): **PASS** — `not-a-valid-url` produced clear Persian validation error; `ACTION_SEND` plain text opened straight into Workspace with parsed message.
  - Scenario 4 (8 export formats): Automated device proof passed in Task 6 (`ExportFileProofTest` 4/4, `RealUserScenarioPhase35ExportTest` 5/5). Manual viewer inspection of live shared-image ChatGPT link export not re-run interactively in this pass.
  - Scenario 5 (App Lock + `ACTION_SEND` while locked): Unlocked `ACTION_SEND` **PASS**; PIN-locked path not exercised automatically (requires manual device PIN).
  - Scenario 6 (Local backup): **PASS** — automatic JSON backup created (`aichatexporter-backup-20261219-185236.json`, 139 B); full restore round-trip covered in Task 6 (`RestoreWriteTest`, `PersistenceRoundTripTest`).
  - Scenario 7 (Stale-prefs upgrade): Covered by unit tests (Task 2); not re-seeded manually on clean release install.
  - Scenario 8 (Stability / kill+relaunch): **PASS** — force-stop + cold relaunch `TotalTime: 608ms`, `CRASH_LINES=0`, `FATAL_ANR_LINES=0`.
- **Remaining Blockers (exact verdict):**
  Keep verdict **CONDITIONAL NO-GO** — device verification (Task 6 + core Task 7) is now **DONE**; publication is blocked ONLY by:
  1. Publish the new `docs/privacy-policy.html` (local SHA-256 `277AE36006EA0B726FD1D3ECCFF25AB37BB54F3A901B321D71D9412739954786`) to the canonical live HTTPS URL (`edmonbpb.github.io`) and verify it matches (current live `privacy.html` is stale).
  2. Owner confirms off-machine encrypted backup of `release-signing/` (`aichatexporter-upload.jks` + `keystore-password.txt`).
  (Optional manual polish before store upload: test live ChatGPT share link + PIN-locked `ACTION_SEND` + update "شش قالب" chip on feature graphic if desired.)
