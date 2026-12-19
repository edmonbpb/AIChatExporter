# Phase 16c Contract: Defense-in-Depth Backup Rules & `InlinedApi` Guard (Task 4)

## Goal
Zero `InlinedApi` lint warnings and mirrored explicit exclusions across `backup_rules.xml` and `data_extraction_rules.xml` (defense-in-depth second lock over `sharedpref`, `backups/`, `attachments/`).

## Scope (Disjoint File Set)
Modify ONLY:
1. `app/src/main/res/xml/data_extraction_rules.xml`
2. `app/src/main/res/xml/backup_rules.xml` (comments/paths for `backups/` and `attachments/` if missing)
3. `app/src/main/java/com/example/domain/exporter/FileShareHelper.kt` (`sensitiveClip`, line 86: `ClipDescription.EXTRA_IS_SENSITIVE`)
4. `app/src/test/java/com/example/SensitiveClipboardTest.kt` (only if a minimal API-29 config test is needed)
Also fix the stale comment `Backup ZIP/JSON` → `Backup JSON` inside `data_extraction_rules.xml` (in scope).

## Requirements
1. Read `SensitiveClipboardTest.kt` first. `EXTRA_IS_SENSITIVE` requires API 33 while `minSdk=29`. Guard the assignment with `if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { clip.description.setExtras(...) }` (or equivalent SDK check producing zero `InlinedApi`), preserving the current sensitive-clip behavior on API 33+. If the existing test runs under `@Config(sdk=[34])`, add a minimal `@Config(sdk=[29])` test proving `sensitiveClip` does not throw on API 29. If instead `@SuppressLint("InlinedApi")` with the string constant is safer for the test harness, use that and explain why in your report.
2. In both `<cloud-backup>` and `<device-transfer>` of `data_extraction_rules.xml`, add explicit exclusions matching `backup_rules.xml` style: `<exclude domain="sharedpref" path="." />`, `<exclude domain="file" path="." />`, `<exclude domain="file" path="backups/" />`, `<exclude domain="file" path="attachments/" />`, `<exclude domain="sharedpref" path="local_backup.xml" />` (deduplicate if already present; keep `<exclude domain="root" path="." />`).
3. Do NOT run Gradle. Do NOT commit. Do NOT touch any other file.
4. Report: exact guard approach chosen, whether a new test was added, and the final exclusion lists in both XML files.
