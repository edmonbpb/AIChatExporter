# Phase 15 Contract: Store Listing Package, Privacy Policy HTML, and 512×512 Vector Icon

## Goal
Prepare the non-Google-Play store listing package (Cafe Bazaar / Myket / direct APK release) for `AIChatExporter` (`versionCode=8`), plus a standalone web-ready Persian RTL `privacy-policy.html` and exact vector SVG of the app icon for rasterization to `512×512` PNG.

## Scope (Disjoint File Set)
Create ONLY these 3 files:
1. `store-listing/listing-fa.md`
2. `docs/privacy-policy.html`
3. `store-listing/icon-512.svg`

Do NOT modify any Kotlin/Java/Gradle/res files. Do NOT run Gradle. Do NOT commit.

## Requirements

### 1. `store-listing/listing-fa.md`
Ready-to-paste Persian store listing copy for Cafe Bazaar / Myket, strictly faithful to the real current release (`versionCode=8`, cloud/Firebase Auth/Google Drive temporarily disabled, local-only storage & backups, no ads/analytics/tracking):
- **نام برنامه (App Name):** `AIChatExporter — خروجی حرفه‌ای چت‌های هوش مصنوعی` (and short option `AIChatExporter`)
- **توضیح کوتاه (Short Description — max 80 chars, count and verify ≤ 80 chars):** concise Persian tagline about turning ChatGPT/Claude/Gemini/DeepSeek chats into clean RTL PDF, Word, EPUB, HTML & PowerPoint.
- **توضیحات کامل (Full Description):** well-structured Persian copy with clear headings and bullet points covering:
  - Extraction from shared links (ChatGPT, Claude, Gemini, DeepSeek, Grok) or pasted/text files — including embedded images in HTML/EPUB exports
  - 8 export formats: PDF (clean RTL/BiDi Persian + English + code blocks), Word (`.docx`), PowerPoint (`.pptx`), HTML (standalone RTL web page with embedded images), EPUB (`.epub` e-book with embedded images), Markdown (`.md`), TXT, JSON
  - 7 built-in offline PDF tools (merge, split, compress, rotate, reorder/delete pages, watermark, Persian/English page numbers)
  - Optional AI distillation/summarization with the user's own API key
  - Privacy-first: 100% local on device, no account/login required, no ads, no analytics, no cloud tracking, optional device lock (PIN/biometric) and local ZIP/JSON backup
- **تغییرات این نسخه (What's New / v1.0 — versionCode 8):** concise Persian release notes.
- **دسته‌بندی و برچسب‌ها (Category & Tags):** Productivity / Tools + 8–10 relevant Persian/English tags.
- **راهنمای سریع بارگذاری در مارکت و انتشار سیاست حریم خصوصی:** short checklist noting where `app-release.apk`, `icon-512.png`, `screenshots/`, and `docs/privacy-policy.html` (GitHub Pages URL `https://edmonbpb.github.io/AIChatExporter/privacy-policy.html`) are located.

### 2. `docs/privacy-policy.html`
A clean, standalone, responsive Persian RTL HTML5 page (`dir="rtl" lang="fa"`) based accurately on `docs/PRIVACY_POLICY.md`, suitable for direct public hosting on GitHub Pages or any HTTPS host:
- Clean modern readable styling (inline `<style>`, system Persian/sans-serif font stack, dark/light `prefers-color-scheme` support, responsive max-width container, zero external CDN/font/script dependencies so it works offline and loads fast).
- Remove internal developer notes/references (no `B-۳۲`, no `docs/09_DEBUG_PLAN.md`, no `SettingsScreen.kt:506` line numbers, no "این متن هنوز میزبانی نمی‌شود"). Keep every factual privacy commitment 100% accurate to `docs/PRIVACY_POLICY.md`:
  - No account, no login, no phone/email, optional device lock
  - Local-only storage & local backups (`allowBackup="false"`)
  - Network only when user explicitly opens a shared link (via `r.jina.ai` / `api.allorigins.win`) or runs optional AI distillation (via user's own API key to `generativelanguage.googleapis.com` / configured provider)
  - Cloud login & Google Drive backup disabled in this release
  - Zero ads, zero analytics, zero trackers, zero crash-reporting SDKs
  - Data safety summary table
  - Contact section with clear placeholder (`[ایمیل پشتیبانی خود را اینجا قرار دهید]`) that the owner can fill before publishing.

### 3. `store-listing/icon-512.svg`
Exact 1-to-1 SVG translation of `app/src/main/res/drawable/ic_launcher_background.xml` and `app/src/main/res/drawable/ic_launcher_foreground.xml`:
- `width="512" height="512" viewBox="0 0 108 108"`
- `<defs>` linearGradient from `(0,0)` to `(108,108)` with `gradientUnits="userSpaceOnUse"`, stops `0% #0F172A`, `50% #1E1B4B`, `100% #31104B`
- Background rect `0,0,108,108` filled with that gradient
- Subtle glow orb circle/path (`M54,18 A36,36 0 0,1 90,54 A36,36 0 0,1 54,90 A36,36 0 0,1 18,54 A36,36 0 0,1 54,18 Z`) with `fill="#6366F1" fill-opacity="0.082"` (matching Android `#156366F1` where `0x15/255 ≈ 0.082`)
- All 6 foreground paths from `ic_launcher_foreground.xml` verbatim with exact colors, stroke-width `3`, `stroke-linecap="round"`, `fill="none"` on the stroke-only code lines path.
