# Phase 16j Contract: Record App-Lock Share Test + Screenshot Recapture in Final Report

## Goal
Update `docs/reports/release-readiness-v1.0-vc8-2026-12-19.md` to record two now-completed items:
1. `ACTION_SEND` while app-locked — full real-device PASS (with owner fingerprint unlock).
2. Store screenshots re-captured without the Flashlight status-bar indicator.

## Scope
Modify ONLY: `docs/reports/release-readiness-v1.0-vc8-2026-12-19.md`
Do NOT run Gradle. Do NOT commit. Do NOT touch any other file. Never print secrets.

## Measured Facts to Record Verbatim
- **App-lock share test (Task 7 Scenario 5 completion, `R58X30GS9QJ`, 2026-12-19):** App lock enabled in Settings (`settings_toggle_app_lock`, `checked=true`, `enabled=true` — so `deviceCredentialAvailable=true`); after force-stop, `ACTION_SEND` text `AppLock test: held share must appear only after unlock 2026-12-19` was sent. UI showed only LockScreen («برنامه قفل است» / «برای دیدن مکالمه‌ها، قفل دستگاه را باز کن.») with unlock + remove-lock buttons and NO manual sign-in button; the shared text was NOT visible anywhere behind the lock. Owner unlocked with fingerprint (system prompt «باز کردن برنامه» / «قفل دستگاه را باز کن» / `Scan your fingerprint.`). After unlock, the held share flushed into Workspace as a new message: `AppLock test: held share must appear only after unlock ۲۰۲۶-۱۲-۱۹` (۱ پیام کاربر, مدل: سفارشی / عمومی). App lock was then turned OFF again (`checked=false` verified in UI dump). Crash buffer empty, 0 FATAL/ANR. (Toast text itself was not captured in a UI dump — Toasts do not appear in the UI tree — but held-then-flushed behavior is directly proven.)
- **Screenshots re-captured (Task 7 Step 3):** Flashlight tile confirmed OFF (`checked=false`), then all 5 screenshots re-captured at 1080x2340 with no Flashlight pill in the status bar, using the same synthetic sample conversation («سن تقویمی c.a یعنی چه؟» — ChatGPT, ۲ پیام). Files: `store-listing/screenshots/01-import.png` (486,176 B), `02-workspace.png` (281,401 B), `03-export-studio.png` (486,755 B), `04-pdf-tools.png` (209,076 B), `05-settings.png` (363,668 B). Committed as `9d2e207`.
- **Keystore password copy placement (owner instruction 2026-12-19):** `keystore-password.txt` also copied byte-identically into the same folder as the encrypted archive (`E:\aichatexporter-release-signing-backup-2026-12-19\keystore-password.txt`, 24 B, hash-verified identical, ACL restricted to owner/Administrators/SYSTEM). Per owner instruction it stays in that folder; note in report that this means the folder alone is sufficient to restore signing (archive + password side by side) — keep the E: drive itself safe.
- **Verdict remains GO** (unchanged). Optionally-listed manual items now DONE: PIN/fingerprint-locked `ACTION_SEND` (above) and flashlight-free screenshots (above). Still optional/manual only: live ChatGPT shared-image link import eyeball check; `terms.html` internal links were already fixed and pushed (`a882009`).
