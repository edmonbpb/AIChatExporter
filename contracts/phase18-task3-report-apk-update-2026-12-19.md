# Phase 18 Task 3 (report part) Contract: Update Readiness Report with Rebuilt APK

## Goal
`docs/reports/release-readiness-v1.0-vc8-2026-12-19.md` still lists the STALE pre-745a423 APK (49,512,499 B, built 2026-12-19 14:56:39). Update it to the rebuilt signed APK that contains commits 745a423 (top-bar cleanup), 53216f4 (dead param removed), 027330a (save hints fixed).

## Measured facts (controller-verified on disk — copy exactly)
- Path: `app/build/outputs/apk/release/app-release.apk`
- Size: 49,496,115 bytes
- Built: 2026-12-19 22:05:26 (after commits 745a423, 53216f4, 027330a)
- SHA-256: 4936DD3FBBDDB5297A52232BC6BA15A91E68CA55222A7A659F58856202DD88D6
- versionCode: 8, versionName: 1.0 (badging verified)
- `scripts/security-gate.sh` (Git Bash): 9/9 PASS, exit 0 — including the versionCode check (now reads `versionCode='8'` from the artifact) and the `${LOCALAPPDATA:-}` guard fix in `security-gate.sh:15` (committed with this report).
- `apksigner verify --verbose --print-certs`: Verifies, v2 scheme true, 1 signer, DN `CN=AIChatExporter, OU=Release, O=AIStudio, L=Tehran, ST=Tehran, C=IR`, cert SHA-256 `ce86d0654e9332b50ce09301c3f1991c37168d3f855892a0be88a3336d734941`, cert SHA-1 `5544dbeb5c77eb164d545d098492121a871016a0` (unchanged identity).
- Gap honestly noted: on-device smoke re-verification was SKIPPED per owner instruction «روی گوشی تست نکن» — the rebuilt APK has NOT been installed/run on a device. (The previous APK's device results in this report remain valid for the pre-cleanup binary; the code delta since is only: top-bar UI elements removed, dead param removed, two hint strings changed, one source-scan test added.)

## Scope
Modify ONLY `docs/reports/release-readiness-v1.0-vc8-2026-12-19.md`:
1. Replace the stale APK size/hash/date wherever they appear with the facts above (search for `49,512,499` and the old hash `36F4D…`/`36f4` fragments and the old mtime).
2. Add a short «بازسازی پس از پاک‌سازی نوار بالا» note with the new hash/size/gate+signer results and the honest skipped-smoke gap.
3. Keep verdict GO unchanged. Keep Persian RTL format. Do NOT print any secret.

## Hard constraints
- Do NOT run Gradle/adb. Do NOT commit (controller commits + pushes).
- Do NOT touch any other file.
- Report: which lines changed (line numbers), confirmation the old size/hash no longer appear anywhere in the file (`rg` evidence).
