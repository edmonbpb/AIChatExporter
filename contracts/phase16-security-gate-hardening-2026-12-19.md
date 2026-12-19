# Phase 16 Contract: Harden `scripts/security-gate.sh` (Task 1)

## Goal
Make `scripts/security-gate.sh` print an explicit PASS/FAIL in every branch and additionally scan `classes*.dex` for OpenAI/Anthropic (`sk-`) and Jina (`jina_`) key shapes.

## Scope (Disjoint File Set)
Modify ONLY: `scripts/security-gate.sh`

## Requirements
1. In check #2, inside the `if [ -f "$ROOT/app/google-services.json" ]` block, add an explicit `else pass "no Firebase project_id leaked from google-services.json into resources.arsc"` branch so a clean artifact still prints `PASS:` (today it is silent when the file exists and nothing leaked).
2. Add a non-printing scan across `classes*.dex` for:
   - OpenAI/Anthropic keys: `sk-[A-Za-z0-9_-]{20,}`
   - Jina keys: `jina_[A-Za-z0-9_-]{16,}`
   Print only counts (never the matched strings). On hits, emit `FAIL:` consistent with the existing check #1 style; on zero hits, emit a `PASS:` line.
3. Do not print, log, or echo any matched secret value.
4. Do not modify any other file. Do not run Gradle. Do not commit.
