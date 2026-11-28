#!/usr/bin/env bash
# Dev-only spec DEV-03: the new signed Dev APK installs over the published one and keeps the app's data.
# Runs on an emulator (google_apis image: adb root works). Usage: scripts/update-check.sh <new.apk>
set -euo pipefail
new="${1:?new apk}"
pkg=com.alondra1.app.dev
url="https://github.com/alondrauno/alondra1-android/releases/download/dev-latest/Alondra1-dev.apk"
tmp="$(mktemp -d)"
if ! curl -fsSL -o "$tmp/previous.apk" "$url"; then
  echo "::warning::no published Dev APK yet: nothing to update over"; exit 0
fi
adb wait-for-device
adb root >/dev/null 2>&1 || true
adb wait-for-device
adb install "$tmp/previous.apk"
adb shell am start -W -n "$pkg/com.alondra1.app.MainActivity" >/dev/null
sleep 8
before_first="$(adb shell dumpsys package $pkg | sed -n 's/.*firstInstallTime=//p' | head -1 | tr -d '\r')"
before_version="$(adb shell dumpsys package $pkg | sed -n 's/.*versionName=//p' | head -1 | tr -d '\r')"
db="/data/data/$pkg/databases/alondra1.db"
adb shell "ls -i $db" | tr -d '\r' > "$tmp/db-before" || { echo "the previous build did not create its database"; exit 1; }
adb shell am force-stop $pkg
# -r: replace, keeping data. A different signing key fails here (INSTALL_FAILED_UPDATE_INCOMPATIBLE).
adb install -r "$new"
after_first="$(adb shell dumpsys package $pkg | sed -n 's/.*firstInstallTime=//p' | head -1 | tr -d '\r')"
after_update="$(adb shell dumpsys package $pkg | sed -n 's/.*lastUpdateTime=//p' | head -1 | tr -d '\r')"
adb shell "ls -i $db" | tr -d '\r' > "$tmp/db-after"
[ "$before_first" = "$after_first" ] || { echo "first install time changed: the app was reinstalled, not updated"; exit 1; }
cmp -s "$tmp/db-before" "$tmp/db-after" || { echo "the database file was replaced"; exit 1; }
adb shell am start -W -n "$pkg/com.alondra1.app.MainActivity" >/dev/null
sleep 5
adb shell pidof $pkg >/dev/null || { echo "the updated app does not start"; exit 1; }
echo "update ok: $before_version -> $(adb shell dumpsys package $pkg | sed -n 's/.*versionName=//p' | head -1 | tr -d '\r'), installed $before_first, updated $after_update, data kept"
