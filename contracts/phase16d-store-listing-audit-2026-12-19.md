# Phase 16d Contract: Store Listing & Visual Assets Audit (Task 5)

## Goal
Market-ready `store-listing/` for Cafe Bazaar/Myket: fix stale lines in `listing-fa.md` (backup is `.json` only; support email already set) and copy a verified `1024x500` feature graphic into `store-listing/` if accurate.

## Scope (Disjoint File Set)
Modify/Copy ONLY:
1. `store-listing/listing-fa.md`
2. `store-listing/feature-graphic-1024x500.png` (copy from `docs/store/feature-graphic-1024x500.png` ONLY if you verified it is exactly 1024x500 and its copy matches v1.0 local-only/no-login/no-Drive — otherwise do NOT copy, create nothing, and report why)

## Requirements
1. In `listing-fa.md`: replace `ZIP/JSON` with `JSON` (matches `MainViewModel.kt` local backup `.json`); remove the stale instruction to replace `[ایمیل پشتیبانی خود را اینجا قرار دهید]` (`sbedmon1@gmail.com` is already set); ensure `dqn32v.bot-keep.xyz` appears NOWHERE in `store-listing/`; re-verify the short description is ≤ 80 chars (report the measured length).
2. Visually/Programmatically inspect: icon `512x512`; screenshots `1080x2340` (01-import through 05-settings) — report any private user data (emails, phone numbers, API keys, real conversation identifiers) if visible. The Octane share conversation text in `02-workspace.png` is synthetic sample content created during testing — do not modify the screenshots.
3. Inspect `docs/store/feature-graphic-1024x500.png`: verify dimensions are exactly `1024x500` and copy is accurate for v1.0 (no login/Drive claims). If accurate, copy it byte-for-byte to `store-listing/feature-graphic-1024x500.png`. If inaccurate/missing, do not fabricate one — report it as a finding for the controller.
4. Do NOT run Gradle. Do NOT commit. Do NOT touch any other file.
5. Report: exact lines changed, short-description length, image dimensions, privacy findings, and whether the feature graphic was copied.
