# Phase 16i Contract: ACTION_SEND While App-Locked — Device Test (R58X30GS9QJ)

## Goal
Prove on the physical device `R58X30GS9QJ` (release APK, versionCode 8) that:
1. With the app lock enabled, cold-starting the app shows `LockScreen` (no manual sign-in button, account disabled).
2. An `ACTION_SEND` plain-text share delivered while locked is held (toast «متنِ به‌اشتراک‌گذاشته‌شده نگه داشته شد؛ بعد از بازِ‌کردنِ قفل وارد می‌شود.») and does NOT appear behind the lock.
3. After unlocking with the device credential, the held share flushes into Import/Workspace.
4. No crashes/ANRs; flashlight tile confirmed off during the run.

## Context (already verified by controller)
- `MainActivity.kt`: `lockInWay = shouldShowLock(appLockEnabled, deviceCredentialAvailable, sessionUnlocked) && !manualSignIn`; `handleIncomingIntent` holds the share when `workspaceMayOpen(...)` is false and flushes via `MainAppScreen` LaunchedEffect after unlock.
- `LockScreen.kt`: shows «برنامه قفل است», unlock button `lock_unlock_btn`, remove-lock button; manual sign-in button only when `CloudFeatures.ACCOUNT_ENABLED` (false in public build).
- `SettingsScreen.kt:919-923`: app-lock toggle `settings_toggle_app_lock`, disabled when no device credential.
- Device: `isDeviceSecure` unknown from ADB; screenshot testcap showed no visible lock prompt but that does not prove `isDeviceSecure=false`.
- Sample text to send: `AppLock test: held share must appear only after unlock 2026-12-19`.
- Screenshots already re-captured (flashlight off) — do not touch them.
- Keystore password copy already placed at `E:\aichatexporter-release-signing-backup-2026-12-19\keystore-password.txt` — do not touch it.

## Steps (ADB only, device `R58X30GS9QJ` only; never `6517e41c`, no emulator)
1. Force-stop the app, launch it, dump UI. Confirm it opens to Import (unlocked state) — if it already shows LockScreen, note that and go to step 4.
2. Go to Settings tab, find the app-lock toggle (`settings_toggle_app_lock`), tap it ON. If a biometric/device-credential prompt appears, STOP (report state; do not fabricate unlocking) — the prompt succeeding requires the owner's finger/PIN on the phone. If the toggle is disabled, report `deviceCredentialAvailable=false` evidence (e.g. toggle `enabled=false` in UI dump) and stop; do not force-enable.
3. If lock enabled successfully: force-stop the app, send the share:
   `adb -s R58X30GS9QJ shell "am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'AppLock test: held share must appear only after unlock 2026-12-19' -n com.aistudio.aichatexporter/com.example.MainActivity"`
   Wait 3s, dump UI. Record: LockScreen visible? Toast text? Share text visible anywhere?
4. Tap the unlock button (`lock_unlock_btn` / bounds from dump). If a system BiometricPrompt appears, that is the expected owner-interaction point: record its title/subtitle text and STOP, reporting «waiting for owner to unlock on phone». Do NOT try to bypass it.
5. If unlock prompt does not appear and the app opens: dump UI, check whether the held share text now appears in Import/Workspace. Record PASS/FAIL per expectation with the exact UI texts seen.
6. Always finish: `adb -s R58X30GS9QJ logcat -d -b crash` and grep for `FATAL EXCEPTION|ANR in com.aistudio.aichatexporter`.
7. Cleanup: if you enabled the app lock, turn it back OFF in Settings (via unlock if needed and possible) so the device is left as found; if you cannot turn it off because a credential prompt blocks you, say so clearly.
8. Report concisely: each step's observed UI text (short Persian strings fine), PASS/FAIL per numbered goal item, crash/ANR counts, and whether the app lock was left on or off. Do NOT edit any repo file. Do NOT commit.
