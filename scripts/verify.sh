#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
TOOLS_DIR="$(cd "$REPO_DIR/../tools" && pwd)"

export JAVA_HOME="${JAVA_HOME:-$TOOLS_DIR/jdk21}"
export ANDROID_HOME="${ANDROID_HOME:-$TOOLS_DIR/android-sdk}"
export ANDROID_USER_HOME="${ANDROID_USER_HOME:-$TOOLS_DIR/.android}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$TOOLS_DIR/.gradle}"

GRADLE_BIN="$TOOLS_DIR/gradle-8.11.1/bin/gradle"
if [[ ! -x "$GRADLE_BIN" ]]; then
  GRADLE_BIN="$REPO_DIR/gradlew"
fi

echo "==> Running offline unit tests and Release R8 build..."
"$GRADLE_BIN" -p "$REPO_DIR" testDebugUnitTest assembleRelease --offline

APK_PATH="$REPO_DIR/app/build/outputs/apk/release/app-release.apk"
if [[ -f "$APK_PATH" ]]; then
  APK_BYTES="$(stat -c%s "$APK_PATH")"
  APK_MB="$(awk "BEGIN { printf \"%.2f\", $APK_BYTES / 1048576 }")"
  echo "==> Verification passed. Release APK: $APK_PATH (${APK_BYTES} bytes / ${APK_MB} MB)"
else
  echo "==> Verification passed, but release APK not found at $APK_PATH" >&2
  exit 1
fi
