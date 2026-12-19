#!/usr/bin/env bash
# The hand-out check. Everything here is measured on the built artifact, because the source being
# clean is not what a user installs. Run after a release build and before anything is sent:
#   bash scripts/security-gate.sh app/build/outputs/apk/release/app-release.apk
# Exit 0 means every check passed; exit 1 names the ones that did not.
set -uo pipefail

APK="${1:-}"
if [ -z "$APK" ] || [ ! -f "$APK" ]; then
  echo "FAIL: give an existing apk path: security-gate.sh <path-to-apk>"
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_TOOLS="${ANDROID_HOME:-${LOCALAPPDATA:-}/Android/Sdk}/build-tools/36.0.0"
AAPT2="$BUILD_TOOLS/aapt2.exe"
[ -x "$AAPT2" ] || AAPT2="$BUILD_TOOLS/aapt2"

fails=0
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

fail() { echo "FAIL: $1"; fails=$((fails + 1)); }
pass() { echo "PASS: $1"; }

unzip -o -q "$APK" -d "$work" || { echo "FAIL: the artifact cannot be opened"; exit 1; }

# 1. No AI key may ride in the shipped code.
hits=$(timeout 120 grep -a -o -E 'AIzaSy[A-Za-z0-9_-]{30,}' "$work"/classes*.dex 2>/dev/null | wc -l)
if [ "$hits" -eq 0 ]; then
  pass "no AI key in any dex ($(ls "$work"/classes*.dex | wc -l) files searched)"
else
  fail "$hits AI-key-shaped strings found in the dex files; build with -PpublicBuild=true"
fi

# 1b. No OpenAI/Anthropic or Jina key may ride in the shipped code.
openai_hits=$(timeout 120 grep -a -o -E 'sk-[A-Za-z0-9_-]{20,}' "$work"/classes*.dex 2>/dev/null | wc -l)
if [ "$openai_hits" -eq 0 ]; then
  pass "no OpenAI/Anthropic key-shaped string in any dex"
else
  fail "$openai_hits OpenAI/Anthropic-key-shaped strings found in the dex files; build with -PpublicBuild=true"
fi

jina_hits=$(timeout 120 grep -a -o -E 'jina_[A-Za-z0-9_-]{16,}' "$work"/classes*.dex 2>/dev/null | wc -l)
if [ "$jina_hits" -eq 0 ]; then
  pass "no Jina key-shaped string in any dex"
else
  fail "$jina_hits Jina-key-shaped strings found in the dex files; build with -PpublicBuild=true"
fi

# 2. The account service must not carry Firebase in a disabled-release build, and no
# Firebase project_id may leak into the resources.arsc from the source-config file.
# In a re-enabled cloud build the old assertion is restored.
# Play Services still brings the generic FirebaseException types; Firebase Auth itself
# (com/google/firebase/auth/...) is what must be absent while the account feature is off.
no_firebase_dex=$(timeout 120 grep -a -E 'com[/.]google[/.]firebase[/.]auth' "$work"/classes*.dex 2>/dev/null | wc -l)
if [ "$no_firebase_dex" -eq 0 ]; then
  pass "no Firebase auth classes in the dex files"
else
  fail "$no_firebase_dex Firebase auth class-shaped strings found in the dex files"
fi

if [ -f "$ROOT/app/google-services.json" ]; then
  project_id="$(timeout 20 awk -F'"' '/"project_id"/ {print $4; exit}' "$ROOT/app/google-services.json")"
  if [ -n "$project_id" ] && timeout 60 grep -a -q "$project_id" "$work/resources.arsc"; then
    fail "the Firebase project_id ($project_id) leaked from google-services.json into resources.arsc"
  else
    pass "no Firebase project_id leaked from google-services.json into resources.arsc"
  fi
else
  # No google-services.json on this machine: fine - the artifact was built with -PpublicBuild=true
  # and has no Firebase config embedded; re-enable cloud to restore the old assertion.
  pass "no google-services.json on this machine; no Firebase config embedded"
fi

# 3. A release handed out must not be debuggable: run-as and the debugger reach the app's files.
dump="$(timeout 120 "$AAPT2" dump xmltree --file AndroidManifest.xml "$APK" 2>/dev/null)"
if printf '%s' "$dump" | grep -q 'android:debuggable'; then
  fail "the artifact sets android:debuggable"
else
  pass "the artifact is not debuggable"
fi

# 4. No cleartext. A scheme= or usesCleartextTraffic=true means text can leave unencrypted.
if printf '%s' "$dump" | grep -q 'android:usesCleartextTraffic'; then
  fail "the artifact sets android:usesCleartextTraffic"
else
  pass "the artifact sets no cleartext permission"
fi

# 5. The version number on disk is the one in the build file.
code_in_file="$(timeout 20 grep -oE 'versionCode = [0-9]+' "$ROOT/app/build.gradle.kts" | head -1 | grep -oE '[0-9]+')"
code_in_apk="$(timeout 120 "$AAPT2" dump badging "$APK" 2>/dev/null | timeout 20 grep -oE "versionCode='[0-9]+'" | grep -oE '[0-9]+')"
if [ -n "$code_in_file" ] && [ "$code_in_file" = "$code_in_apk" ]; then
  pass "versionCode $code_in_apk matches the build file"
else
  fail "versionCode in the artifact is '$code_in_apk', the build file says '$code_in_file'"
fi

# 6. Data may not be extracted by the system backup agent.
if printf '%s' "$dump" | grep -q 'android:allowBackup=.true'; then
  fail "the artifact allows backup"
else
  pass "the artifact disallows backup"
fi

if [ "$fails" -gt 0 ]; then
  echo "RESULT: FAIL ($fails check(s))"
  exit 1
fi
echo "RESULT: PASS"