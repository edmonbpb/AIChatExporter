# Phase 16g Contract: Publish Updated Privacy & Terms to GitHub Pages (edmonbpb/edmonbpb.github.io)

## Goal
Replace stale legal pages on `edmonbpb.github.io` (`main` branch, root) with the reconciled v1.2 versions and remove the stale Google Drive claim from the landing `index.html`.

## Scope (cloned repo, currently at `C:\Users\edmon\AppData\Local\Temp\opencode\pages-live` — recreate if missing with `git clone https://github.com/edmonbpb/edmonbpb.github.io.git`)
Modify ONLY inside that clone:
1. `privacy.html` ← byte-for-byte copy of `C:\Users\edmon\Desktop\AIChatExporter\docs\privacy-policy.html`
2. `terms.html` ← byte-for-byte copy of `C:\Users\edmon\Desktop\AIChatExporter\docs\terms-of-service.html`
3. `index.html` ← remove ONLY the clause «پشتیبان‌گیریِ اختیاری در گوگل درایو هم دارد.» from the Persian paragraph (keep everything else byte-identical; do not reflow or rewrite the file)

Also confirm (read-only): `index.html` links to `privacy.html` and `terms.html`; `terms.html` internally references `privacy-policy.html` (PDF-style link) — do NOT change that link in this pass, just report it.

## Requirements
- Do NOT run Gradle. Do NOT touch `AIChatExporter` repo files. Do NOT commit or push (controller does).
- Preserve encoding (UTF-8) and line endings exactly for the two copies.
- Report: resulting sizes + SHA-256 (first 16 chars) of the three files, the exact removed clause from `index.html`, and confirmation that `sbedmon1@gmail.com`, `USE_BIOMETRIC`, `oaiusercontent.com`, `api.openai.com` appear in the new `privacy.html` and that no `drive.file` / Google Drive backup claims remain in the three files.
