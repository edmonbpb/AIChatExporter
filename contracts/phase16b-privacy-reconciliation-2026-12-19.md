# Phase 16b Contract: Reconcile Privacy Policies, Terms, and In-App Copy (Task 3)

## Goal
Make all legal/privacy disclosures mutually consistent and factually exact for the local-only v1.0 release (`versionCode=8`, cloud disabled), permanently using the GitHub Pages host `edmonbpb.github.io` (remove the temporary `dqn32v.bot-keep.xyz` site from the repo). Backup format is `.json` only — never "ZIP/JSON".

## Verified facts to align to (read the files; do not invent)
- Permissions (`AndroidManifest.xml:5-7`): `INTERNET`, `ACCESS_NETWORK_STATE`, `USE_BIOMETRIC` (optional device app lock). (`USE_FINGERPRINT` in merged APK comes from AndroidX.)
- Outbound flows (only when the user explicitly acts):
  1. Direct fetch/WebView capture of the user-supplied share URL (e.g. `chatgpt.com`, `claude.ai`, `gemini.google.com`, `deepseek.com`, `grok.com`, `perplexity.ai`).
  2. Fallback text-reader proxies `r.jina.ai` and `api.allorigins.win`.
  3. ChatGPT anonymous shared-image resolution + signed image download (`chatgpt.com/backend-anon/...`, `oaiusercontent.com`) — HTML/EPUB export only.
  4. Optional AI distillation/structuring via the user's own API key to `generativelanguage.googleapis.com`, `api.openai.com`, or `api.anthropic.com`.
- Local-only storage: conversations/backups on device only (`filesDir/backups/*.json`, manual archive `AIChatExporter_backup_*.json`); `allowBackup="false"`. Google Sign-In & Google Drive backup are DISABLED in this release (no data sent).
- No ads, no analytics, no trackers, no crash reporting.
- Support email: `sbedmon1@gmail.com`.

## Scope (Disjoint File Set)
Modify/Remove ONLY:
1. `docs/PRIVACY_POLICY.md` — fix every discrepancy: permissions incl. `USE_BIOMETRIC`; outbound hosts/flows (a–d above); backup format `.json` NOT `ZIP/JSON`; remove "در حالت مهمان کامل کار می‌کند", stale `SettingsScreen.kt:496/501/506/511` line numbers, and "این متن هنوز در هیچ آدرسی میزبانی نمی‌شود"; update date to 2026-12-19, version 1.2; keep `sbedmon1@gmail.com`.
2. `docs/privacy-policy.html` — same factual fixes (keep responsive RTL design, dark/light, no external deps; keep `mailto:sbedmon1@gmail.com`).
3. REMOVE the entire `docs/privacy-site/` directory (temporary `dqn32v.bot-keep.xyz` host). Do NOT touch the historical `B-44` row in `docs/09_DEBUG_PLAN.md`.
4. `docs/privacy-policy.md` (lowercase) — align so it no longer claims Google Sign-In / Google Drive backup are active (local-only v1.0, Persian + English summary).
5. `docs/terms-of-service.html` — remove "این برنامه در مرحلهٔ ابتدایی است و برای استفادهٔ عمومی آماده نیست"; remove active Google Drive claim; include OpenAI/Anthropic alongside Gemini for optional distillation.
6. `app/src/main/java/com/example/ui/screens/SettingsScreen.kt` (privacy card ~lines 848-867) — mention direct share fetch, `api.openai.com`/`api.anthropic.com` alongside Gemini, and shared-image resolution on HTML/EPUB export; change `"Backup ZIP/JSON"` → `"Backup JSON"`.
7. `app/src/main/java/com/example/ui/screens/LibraryScreen.kt` (line 486) — change `"Backup ZIP/JSON"` → `"Backup JSON"`. Also run `rg -n "ZIP/JSON" app/src/` and update any exact-string test assertion found (report them).

## Constraints
- Do NOT run Gradle. Do NOT commit. Do NOT touch any file outside the scope above.
- Preserve valid Persian UTF-8 (no BOM). Keep code blocks/paths LTR-safe.
- Report the exact list of files changed/removed and any test assertion updated.
