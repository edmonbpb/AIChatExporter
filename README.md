**Status: beta / early development.** This is a personal, work-in-progress
project. File formats, internal APIs, and the build may change without notice,
and it is not ready for general use or redistribution.
Use only on content you have the right to access. Any misuse — violating a
service's Terms, privacy, or the law — is solely your responsibility.

# AIChatExporter

An Android app that turns a shared AI-chat link into a document you can keep.
Paste a public share link, the app reads the conversation, cleans it up, and
exports it as Word, PDF, PowerPoint, EPUB, HTML, Markdown, plain text, or JSON.

## What it reads

- Tested: ChatGPT share links (`chatgpt.com`, `chat.openai.com`) and Claude share links (`claude.ai`)
- Experimental: Gemini (`gemini.google.com`, `aistudio.google.com`), DeepSeek (`deepseek.com`),
  Perplexity (`perplexity.ai`), and Grok (`grok.com`, `x.ai`)

"Tested" means the platform has its own share-page reader and a test fixture in this repository.
"Experimental" means the platform is detected and read through the general page parser; complex
pages may come back incomplete. The app fetches the shared page directly and needs no account. An
optional reader key can help when a site refuses direct requests.

## Features

- Paragraph-level text direction: Persian runs right-to-left and English runs
  left-to-right inside the same document, in every export format
- Export studio with per-format options
- Local library of conversations and exports (Room), plus on-device backup and restore
- No account or sign-in: the app opens behind the optional device app lock (PIN, pattern, password or biometric)
- Daily automatic backup, and a restore that never overwrites newer local data
- Background export, so long documents do not block the screen

## Build

Requirements: JDK 17, Android SDK 36, and a device or emulator running
Android 10 (API 29) or newer.

```bash
cp .env.example .env      # then fill in the values
./gradlew :app:assembleDebug
```

`.env` holds:

- `GEMINI_API_KEY` - optional; importing links works without it

Google sign-in and Google Drive backup are temporarily disabled in this release, so
`GOOGLE_CLIENT_ID` is unused until they are re-enabled.

Release builds are signed from three environment variables: `KEYSTORE_PATH`,
`STORE_PASSWORD`, and `KEY_PASSWORD`. Add `-PpublicBuild=true` to leave the AI
key out of the artifact.

## Release

This project is distributed as a signed APK handed out directly; there is no store listing. The
artifact is `app/build/outputs/apk/release/app-release.apk`, package
`com.aistudio.aichatexporter`, signed with the release key.

```bash
./gradlew --stop
./gradlew --no-configuration-cache -PpublicBuild=true :app:assembleRelease
```

`--stop` together with `--no-configuration-cache` is mandatory after any public build: a cached
configuration keeps the stripped-key state and the next ordinary build fails with an unresolved
`GEMINI_API_KEY` instead of a message about the key.

The `publicBuild` artifact carries no `GEMINI_API_KEY`; a recipient who wants AI refinement enters
their own key in Settings. The app shows its own version at Settings → about, so two downloaded files
can be told apart; bump `versionCode` (and `versionName`) in `app/build.gradle.kts` for every new
hand-out, otherwise Android treats the files as the same version.

Recipients install it by allowing "install unknown apps" for the app they downloaded it with.

## Layout

- `app/src/main/java/com/example/domain/parser` - link extraction and the
  ChatGPT stream decoder
- `app/src/main/java/com/example/domain/bidi` - paragraph direction rules shared
  by every writer
- `app/src/main/java/com/example/domain/exporter` - PDF, OOXML, HTML, and JSON writers
- `app/src/main/java/com/example/data` - Room storage, Drive backup, Gemini client
- `app/src/main/java/com/example/ui` - Compose screens
- `contracts/` - behavior the app and the export writers agree on
- `docs/privacy-policy.md` - the privacy policy

## Privacy

Conversations stay on the device. Reading a share link fetches only that page.
Cloud backup is opt-in and uses the `drive.file` scope, which limits the app to
files it created. See `docs/privacy-policy.md`.
