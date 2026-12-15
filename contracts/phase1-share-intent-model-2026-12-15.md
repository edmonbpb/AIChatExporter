# Contract — Phase 1: Share intent, platform support labels, image attachment model (2026-12-15)

Baseline: commit `a96a806` (Octane share import). Working tree is clean before Item 1 starts.
Every agent dispatched for this contract reads THIS file first. The prompt sent to the agent only
names the Item number; nothing is retyped there.

## Ground rules for every agent

- Edit ONLY the files listed under your own item. No other file, no dependency change, no config.
- Never run `gradlew`, `adb`, or any device command. Never `git add`, `git commit`, `git push`.
- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3` is allowed (it
  runs no Gradle) and must stay green: do not alter existing Persian text or its punctuation.
- Copy user-facing strings byte-for-byte from this file; do not retype Persian from memory.
- Keep every existing public behavior unless the item says otherwise. No unrelated refactoring.
- Report back: exact files changed, numbered items done, anything not done, anything guessed.

---

## Item 1 — Accept every text/* share, and read CharSequence extras

Files: `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/example/MainActivity.kt`,
new `app/src/main/java/com/example/ui/navigation/ShareIntentPolicy.kt`,
new `app/src/test/java/com/example/ShareIntentPolicyTest.kt`.

1. `AndroidManifest.xml`: in the existing `ACTION_SEND` intent filter (currently
   `<data android:mimeType="text/plain" />`), change the mimeType to `text/*`. Keep the filter,
   its comment and everything else in the manifest unchanged.

2. `app/src/main/java/com/example/ui/navigation/ShareIntentPolicy.kt` (new, package
   `com.example.ui.navigation`): add `internal object ShareIntentPolicy` with two pure functions:
   - `fun accepts(action: String?, mimeType: String?): Boolean` — true only when
     `action == android.content.Intent.ACTION_SEND` and `mimeType` is non-null and, lowercased,
     starts with `"text/"`.
   - `fun sharedText(extraText: CharSequence?): String?` — `extraText?.toString()?.trim()` when
     non-empty, else `null`.
   Add a short KDoc explaining why: browsers share links as `text/html` / `text/uri-list` and some
   send `Spanned` extras, which `getStringExtra` silently dropped.

3. `MainActivity.kt` `handleIncomingIntent(intent: Intent?)`: replace the exact-type check
   `if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return` and the
   `getStringExtra` read with:
   - `if (intent == null || !ShareIntentPolicy.accepts(intent.action, intent.type)) return`
   - `val sharedText = ShareIntentPolicy.sharedText(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)) ?: return`
   Keep the rest of the method (workspaceMayOpen gate, holdIncomingShare, flushHeldShare, toast)
   byte-for-byte the same. Import `ShareIntentPolicy` (same package `ui.navigation` as other
   policies; import it).
   The new test `ShareIntentPolicyTest.kt` (JUnit, no Robolectric needed since the helper is pure
   strings — `Intent.ACTION_SEND` is the literal `"android.intent.action.SEND"`): covers
   `text/plain`, `text/html`, `TEXT/URI-LIST`, rejects `image/*`, rejects `null` mime or action,
   trims and rejects blank `sharedText`, accepts a `SpannableStringBuilder`.

---

## Item 2 — Honest platform support labels in the app and README

Files: `app/src/main/java/com/example/data/model/PlatformPreset.kt`,
`app/src/main/java/com/example/ui/screens/ImportScreen.kt`, `README.md`,
new `app/src/test/java/com/example/PlatformSupportStatusTest.kt`.

1. `PlatformPreset.kt`:
   - Add an enum in the same file:
     `enum class PlatformSupportStatus(val label: String) { TESTED("آزموده‌شده"), EXPERIMENTAL("آزمایشی"), UNKNOWN("ناشناخته") }`
     (the three labels must use a ZWNJ / U+200C where shown: `آزموده‌شده`, `آزمایشی` has none,
     `ناشناخته` has none).
   - Add a constructor property `val supportStatus: PlatformSupportStatus` to `PlatformPreset`
     and assign: CHATGPT = TESTED, CLAUDE = TESTED, GEMINI = EXPERIMENTAL, DEEPSEEK =
     EXPERIMENTAL, PERPLEXITY = EXPERIMENTAL, GROK = EXPERIMENTAL, OLLAMA = UNKNOWN, CUSTOM =
     UNKNOWN. Do not change ids, displayNames, emojis, colors or `fromString`.

2. `ImportScreen.kt` (the "Detected Platform Indicator" block only): change the platform text to
   include the status in parentheses. The exact new expression:
   `text = "پلتفرم شناسایی‌شده: ${detectedPlatform.displayName} ${detectedPlatform.iconEmoji} (${detectedPlatform.supportStatus.label})",`
   where the Persian prefix is copied byte-for-byte from the existing line (it already carries
   the ZWNJ). No other line in the block or file changes.

3. `README.md` "What it reads" section (English): replace the three-bullet list and the
   paragraph under it with:

```
- Tested: ChatGPT share links (`chatgpt.com`, `chat.openai.com`) and Claude share links (`claude.ai`)
- Experimental: Gemini (`gemini.google.com`, `aistudio.google.com`), DeepSeek (`deepseek.com`),
  Perplexity (`perplexity.ai`), and Grok (`grok.com`, `x.ai`)

"Tested" means the platform has its own share-page reader and a test fixture in this repository.
"Experimental" means the platform is detected and read through the general page parser; complex
pages may come back incomplete. The app fetches the shared page directly and needs no account. An
optional reader key can help when a site refuses direct requests.
```

   Also add a new test `PlatformSupportStatusTest.kt`: asserts CHATGPT and CLAUDE are TESTED,
   GEMINI/DEEPSEEK/PERPLEXITY/GROK are EXPERIMENTAL, OLLAMA/CUSTOM are UNKNOWN, and that every
   label is one of the three exact strings above.

---

## Item 3 — Image attachment model, Room v3, draft and backup round-trip

Files: `app/src/main/java/com/example/data/model/ChatMessage.kt`,
`app/src/main/java/com/example/data/local/Converters.kt`,
`app/src/main/java/com/example/data/local/Entities.kt`,
`app/src/main/java/com/example/data/local/AppDatabase.kt`,
`app/src/main/java/com/example/data/local/ProviderMigrations.kt`,
`app/src/main/java/com/example/domain/backup/BackupPayload.kt`,
`app/src/main/java/com/example/domain/backup/BackupFormat.kt`,
`app/src/main/java/com/example/data/local/ResumeDraftStore.kt`,
`app/src/main/java/com/example/ui/viewmodel/MainViewModel.kt`,
new `app/src/test/java/com/example/ImageAttachmentModelTest.kt`,
new `app/src/androidTest/java/com/example/ImageAttachmentMigrationTest.kt`.

1. Model in `ChatMessage.kt` (package `com.example.data.model`):
   - `enum class ImageAttachmentStatus { PENDING, DOWNLOADED, FAILED, MISSING }`
   - `data class ChatImageAttachment(val id: String = UUID.randomUUID().toString(), val remoteUrl: String? = null, val localPath: String? = null, val altText: String = "", val status: ImageAttachmentStatus = ImageAttachmentStatus.PENDING)`
     with a KDoc saying: `remoteUrl` is the address the page gave (a URL or a ChatGPT
     `image_asset_pointer` id), `localPath` is the file on this device once downloaded; nothing is
     uploaded.
   - `ChatMessage` gains a last field `val attachments: List<ChatImageAttachment> = emptyList()`.
     Existing constructor calls elsewhere must keep compiling (default value).

2. Persistence:
   - `Converters.kt`: add `fromImageAttachmentList(list: List<ChatImageAttachment>?): String` and
     `toImageAttachmentList(json: String?): List<ChatImageAttachment>` using org.json. JSON keys:
     `id`, `remoteUrl` (JSONObject.NULL when null), `localPath` (JSONObject.NULL when null),
     `altText`, `status` (enum name; unknown name → PENDING). Malformed JSON returns empty list,
     same tolerance as `toCodeSnippetList`. Null/blank input returns empty list; null list on write
     returns `"[]"`.
   - `Entities.kt`: `ChatMessageEntity` gains
     `@ColumnInfo(defaultValue = "'[]'") val attachmentsJson: String = "[]"` (import
     `androidx.room.ColumnInfo`). Keep the parameter last.
   - `ProviderMigrations.kt`: add
     `val MIGRATION_2_3 = object : Migration(2, 3) { override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE \`chat_messages\` ADD COLUMN \`attachmentsJson\` TEXT NOT NULL DEFAULT '[]'") } }`
     (backticks around table/column names in the SQL).
   - `AppDatabase.kt`: `version = 3` and `.addMigrations(MIGRATION_1_2, MIGRATION_2_3)`.
   - Do NOT hand-write `app/schemas/.../3.json`; KSP generates it during the controller's build.

3. Draft, backup and wiring:
   - `ResumeDraftStore.kt`: `draftToJson` writes `put("attachments", JSONArray(draftConverters.fromImageAttachmentList(msg.attachments)))`;
     `draftFromJson` reads `attachments = draftConverters.toImageAttachmentList(msg.optJSONArray("attachments")?.toString())`
     (an old draft with no `attachments` key loads with an empty list).
   - `BackupPayload.kt`: `ChatMessageEntity.toJson` adds `put("attachmentsJson", attachmentsJson)`;
     `JSONObject.toMessage` adds `attachmentsJson = optString("attachmentsJson", "[]")` so an old
     backup file restores with `[]`.
   - `BackupFormat.kt`: `VERSION` becomes `2` (a new backup carries a column the old build would
     silently drop on restore).
   - `MainViewModel.kt`: only the two message-mapping spots in `saveActiveSessionToDatabase`
     (`attachmentsJson = converters.fromImageAttachmentList(msg.attachments)`) and
     `loadSessionFromDatabase` (`attachments = converters.toImageAttachmentList(msg.attachmentsJson)`).
     Nothing else in the file.
   - Tests:
     - `ImageAttachmentModelTest.kt` (JVM, plain JUnit like BackupFormatTest): converters
       round-trip with all fields + nulls + non-ASCII alt text; `draftToJson`/`draftFromJson`
       round-trip through `org.json.JSONObject` and old draft JSON without the key; BackupPayload
       round-trip via `toJson()`/`fromJson()` and an old-format message object without
       `attachmentsJson` restores as `"[]"`; malformed attachments JSON → empty list, unknown
       status → PENDING.
     - `ImageAttachmentMigrationTest.kt` (androidTest, `MigrationTestHelper` like
       `ProviderSchemaMigrationTest`): create a v2 database, insert one `chat_messages` row (with
       all v2 columns), run `helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_2_3)`,
       assert the new column exists and equals `'[]'` for the pre-existing row. Use its own DB
       name; never the production `aichat_exporter.db`.
