# Phase 14 Contract: Ignore Local Release Signing Folder in `.gitignore`

## Goal
Ensure local release signing artifacts placed inside the project folder (`release-signing/`, `*.jks`, `*.keystore`) can never be tracked or accidentally committed to git.

## Scope (Disjoint File Set)
- Modify ONLY: `.gitignore`

## Requirements
1. Append a short commented section at the bottom of `.gitignore`:
   ```gitignore
   # --- local release signing secrets: never commit ---
   /release-signing/
   *.jks
   *.keystore
   ```
2. Do NOT modify any other file.
3. Do NOT run Gradle or touch any keystore or password files.
4. Report the exact lines added.
