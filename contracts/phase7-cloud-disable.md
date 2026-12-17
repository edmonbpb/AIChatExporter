# Phase 7 contract - temporarily disable Firebase Auth & Google Drive

Status: shared contract for implementer agents. Read this whole file before editing.

## Goal

The shipped app must open with NO account and NO signup/login: the device app lock
(PIN / pattern / password / biometric) is the only gate. Backup/restore writes only to the
device's app-private internal storage (`context.filesDir/backups`). Firebase Auth and Google
Drive must be unreachable from the shipped UI while their code stays dormant in the repo for a
later re-enable.

Master switches already exist in `app/src/main/java/com/example/config/CloudFeatures.kt`:

- `CloudFeatures.ACCOUNT_ENABLED = false`
- `CloudFeatures.DRIVE_BACKUP_ENABLED = false`

Already done by the controller (do not redo):

- `AuthGatePolicy.kt` predicates take `accountEnabled: Boolean = true` and return false/no-gate
  when disabled; `workspaceMayOpen(..., accountEnabled = false)` is true.
- `MainActivity.kt` shows `LockScreen` first, then `MainAppScreen` directly when accounts are off.
- `MainViewModel` constructor has `accountEnabled: Boolean = CloudFeatures.ACCOUNT_ENABLED` and
  `driveEnabled: Boolean = CloudFeatures.DRIVE_BACKUP_ENABLED`; account state guards use
  `accountEnabled`; Drive methods use `driveEnabled` and route to the local `BackupManager`.
- `FirebaseAccountService.kt` deleted, `accountServiceFor()` moved to `AccountService.kt`
  (returns `UnconfiguredAccountService`), Firebase Gradle deps/plugin removed.
- `BackupManager.kt` is now local-only (`filesDir/backups`, newest 10 kept, `backUp()` /
  `restoreLatest()` take no token); the old Drive manager lives dormant in `DriveBackupManager.kt`.
- `LocalBackupManagerTest.kt`, `CloudFeaturesTest.kt` added; `scripts/security-gate.sh` check #2
  updated.

## Rules for every agent

- Edit ONLY the files listed for your item. New files: ASCII-only source except Persian string
  literals copied byte-for-byte from this contract or from existing files.
- Never retype Persian text by hand; copy it from this contract or from an existing file.
- No `gradlew`, no `adb`, no emulator, no `git` commands. `tools\verify.ps1 -Stage 3` is allowed.
- No new Android permissions, no new Gradle dependencies, no ads, no data uploads.
- Keep comments short and factual; never write the character sequence slash-star inside a KDoc or
  comment (Kotlin nests block comments).
- Never edit files outside your item's file list.

---

## Item 7A - settings / lock / library UI (agent 1)

Files you own:

- `app/src/main/java/com/example/ui/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/example/ui/screens/LockScreen.kt`
- `app/src/main/java/com/example/ui/screens/LibraryScreen.kt`

### 1. `MainViewModel.kt` - one line

In the `_driveLinked` initializer, replace `CloudFeatures.DRIVE_BACKUP_ENABLED &&` with
`driveEnabled &&` so the injected constructor flag (and therefore dormant tests) controls the
initial value. Do not touch anything else in this file.

### 2. `SettingsScreen.kt` - hide account and Drive cards, add local backup card

Add two parameters to `SettingsScreen` (after `modifier`, all with defaults):

```kotlin
fun SettingsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    accountEnabled: Boolean = CloudFeatures.ACCOUNT_ENABLED,
    driveEnabled: Boolean = CloudFeatures.DRIVE_BACKUP_ENABLED
)
```

Import `com.example.config.CloudFeatures`.

- Header subtitle (currently `"پوسته‌ها، اندازه فونت، هوش مصنوعی و حساب کاربری"`) becomes:
  `"پوسته‌ها، اندازه فونت، هوش مصنوعی و پشتیبان‌گیری"`
- Hoist `val driveStatus by viewModel.driveBackupStatus.collectAsState()` to the top of
  `SettingsScreen` beside the other `collectAsState()` lines (so both the Drive card and the new
  local card can read it).
- Wrap the existing "User Account Profile Card" content so it appears ONLY when `accountEnabled`:
  - The profile row (avatar, `userProfile?.name ?: "کاربر سامانه"`, email/role) and the
    sign-in-with-Google / disconnect button are rendered only when `accountEnabled`.
  - The Drive backup controls inside that card (Drive launchers, `LaunchedEffect(viewModel) {
    viewModel.refreshDriveConnection() }`, the `!driveLinked` connect button, the linked
    backup/restore row, the Drive explanatory text, and the `drive_status` text) are rendered
    ONLY when `driveEnabled` (and, for the drive card tests, `accountEnabled` is passed true
    alongside). Keep existing test tags `user_profile_card`, `sign_in_google_btn`,
    `disconnect_btn`, `drive_connect_btn`, `drive_backup_now`, `drive_restore`, `drive_status`
    unchanged for the enabled path.
  - Easiest safe shape: keep the Card itself inside `if (accountEnabled) { ... }` and keep the
    Drive block inside `if (driveEnabled) { ... }` within the card.
- Wrap the "Prominent Logout Card" (the `خروج از حساب کاربری` card) and the
  Logout Confirmation Dialog (`if (showLogoutDialog)`) in `if (accountEnabled) { ... }` so the
  logout card/dialog never appear when accounts are off. The Disconnect Confirmation Dialog stays
  inside `if (driveEnabled) { ... }`.
- The appearance reset dialog text `"حساب کاربری، کلیدهای API، مکالمه‌ها و اسناد صادرشده دست‌نخورده می‌مانند."`
  remains unchanged (not a cloud entry point).
- Add a new local backup Card rendered when `!driveEnabled`, placed right after the account card
  (before the theme selector card), with `Modifier.fillMaxWidth().testTag("local_backup_card")`:
  - Title row text: `"پشتیبان‌گیری محلی"`
  - Two buttons:
    - Button `onClick = { viewModel.backUpToDriveNow() }`, `Modifier.testTag("local_backup_now")`,
      label `"پشتیبان‌گیری همین حالا"`
    - OutlinedButton `onClick = { viewModel.restoreFromDrive() }`,
      `Modifier.testTag("local_restore")`, label `"بازگردانی"`
  - Explanatory text:
    `"هر روزی که برنامه را باز کنی، حداکثر یک پشتیبان خودکار ساخته می‌شود. بازگردانی هیچ گفتگویی را پاک نمی‌کند."`
  - Privacy note text:
    `"پشتیبان‌ها فقط در حافظهٔ داخلیِ خودِ برنامه روی همین گوشی ذخیره می‌شوند؛ به هیچ سروری فرستاده نمی‌شوند و با حذف برنامه پاک می‌شوند."`
  - Status text (reuse the existing expression):
    `driveStatus ?: ("آخرین پشتیبان: " + (viewModel.driveLastBackupDate()?.let { if (usePersianDigits) BidiEngine.toPersianDigits(it) else it } ?: "هنوز نه"))`
    with `Modifier.testTag("local_backup_status")`.

### 3. `LockScreen.kt` - optional manual sign-in button

Add parameter `showManualSignIn: Boolean = CloudFeatures.ACCOUNT_ENABLED` after `modifier`
(import `com.example.config.CloudFeatures`). Render the `lock_manual_signin_btn` OutlinedButton
(and its preceding Spacer) only when `showManualSignIn` is true. Unlock and remove-lock buttons
stay always visible. `MainActivity.kt` is NOT in your file list: its call uses the default
(false), which is what the shipped release needs.

### 4. `LibraryScreen.kt` - one sentence

In the library backup explanation (around line 464), replace the ending sentence
`"همگام‌سازی خودکار با Google Drive هنوز در این برنامه پیاده نشده است."`
with:
`"پشتیبان‌گیری از این فهرست فقط در حافظهٔ داخلیِ خودِ برنامه و روی همین گوشی انجام می‌شود."`
Leave everything else in the file unchanged.

---

## Item 7B - tests (agent 2, dispatched after 7A lands)

Files you own (all under `app/src/test/java/com/example/`):

- `DriveReconnectTest.kt`, `DriveGuestCardTest.kt`, `DriveDisconnectTest.kt`,
  `DriveDisconnectRestartTest.kt`, `DriveAccessRefusedTest.kt`
- `LockScreenTest.kt`
- `AuthScreenLoginTest.kt`, `AuthScreenSignupTest.kt`, `AuthPrefillTest.kt`,
  `RememberedEmailTest.kt`, `ExitAppButtonTest.kt`, `ForgotPasswordTest.kt`, `HardExitTest.kt`,
  `RealSignupVerificationTest.kt`, `VerificationScreenTest.kt`
- New: `LocalOnlyUiTest.kt`

Tasks:

1. In the five `Drive*Test.kt` files, every `MainViewModel(...)` construction gets named
   arguments `accountEnabled = true, driveEnabled = true` appended, and every
   `SettingsScreen(viewModel)` call gets `SettingsScreen(viewModel, accountEnabled = true,
   driveEnabled = true)`. Keep all existing assertions/tags untouched.
2. In the account tests listed above, append `accountEnabled = true` (named) to every
   `MainViewModel(...)` construction (`AuthScreenSignupTest` and `RememberedEmailTest` use
   multi-line constructors; add the argument at the end). If any test there fails for an
   unrelated reason the controller will report it; do not weaken assertions.
3. `LockScreenTest.kt`: pass `showManualSignIn = true` in `showLockScreen()` so the existing
   three-way test still describes the account-enabled lock; add one new test
   `manualSignInIsHiddenWhenAccountsAreOff` that composes `LockScreen(..., showManualSignIn = false)`
   and asserts `lock_screen`, `lock_unlock_btn` and `lock_remove_btn` exist and
   `lock_manual_signin_btn` does not exist.
4. New `LocalOnlyUiTest.kt` (Robolectric, `@Config(sdk = [34])`, `@LooperMode(PAUSED)`,
   `createComposeRule`, similar setup to `SettingsHiddenTogglesTest`):
   - `settingsShowsLocalBackupAndNoAccountOrDriveByDefault`: build
     `MainViewModel(application)` (default flags), compose
     `MaterialTheme { SettingsScreen(viewModel) }`; assert `settings_screen`,
     `local_backup_card`, `local_backup_now`, `local_restore`, `local_backup_status` exist; assert
     `user_profile_card`, `sign_in_google_btn`, `disconnect_btn`, `drive_connect_btn`,
     `drive_backup_now`, `drive_restore`, `drive_status` do not exist; assert the text
     `"خروج از حساب کاربری"` does not exist (use `onAllNodesWithText(...).fetchSemanticsNodes().isEmpty()`).
   - Clean up `viewModel.viewModelScope` in `@After` and clear preferences like the other UI tests.
   - Use only test imports already used in this project (`androidx.compose.ui.test.*`,
     `createComposeRule`, `ApplicationProvider`).

---

## Item 7C - docs and copy (agent 3, can run after 7A; no code files)

Files you own:

- `README.md`
- `docs/PRIVACY_POLICY.md`

Tasks:

1. `README.md`:
   - Features bullet `Local library of conversations and exports (Room), plus optional Google Drive backup`
     becomes: `Local library of conversations and exports (Room), plus on-device backup and restore`
   - Add one bullet right after it: `No account or sign-in: the app opens behind the optional
     device app lock (PIN, pattern, password or biometric)`
   - In the `.env` list, keep `GEMINI_API_KEY`; replace the `GOOGLE_CLIENT_ID` bullet with a note
     that Google sign-in and Google Drive backup are temporarily disabled in this release and the
     variable is unused until they are re-enabled.
2. `docs/PRIVACY_POLICY.md`:
   - Update the `آخرین به‌روزرسانی` line to `۲۰۲۶-۱۲-۱۷ (نسخۀ ۱.۱)`.
   - Section 1 already says no account; keep it and add: no signup/login form exists in this
     release; entry is only the optional device app lock.
   - Section 2: add a bullet that local automatic/manual backups are stored only in the app's
     private internal storage (`filesDir/backups`), never uploaded, and removed when the app is
     uninstalled; keep the existing local archive/export bullets.
   - Section 3: remove item 3 (`ورود با گوگل`) and add a short note that Google sign-in and Google
     Drive backup are temporarily disabled and send nothing; change `سه حالت وجود دارد` to
     `دو حالت وجود دارد` and adjust the "three hosts" wording in section 5 to two hosts.
   - Section 4: keep the no-cloud-sync bullet accurate (local backup is not cloud sync).
   - Section 5 table: keep answers accurate for this release (no account data ever leaves the
     phone; only the two service hosts in section 3 are contacted).
   - Keep the file UTF-8 Persian; copy existing Persian sentences where possible rather than
     rewriting unrelated text.
