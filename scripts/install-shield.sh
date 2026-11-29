#!/usr/bin/env bash
set -euo pipefail

TARGET="${1:-192.168.1.177:5555}"
APK="${2:-app/build/outputs/apk/debug/app-debug.apk}"

if [ ! -f "$APK" ]; then
  echo "APK not found at $APK"
  echo "Build first with: ./gradlew assembleDebug (or assembleRelease)"
  exit 1
fi

echo "Connecting to Android TV at $TARGET..."
adb connect "$TARGET"
adb -s "$TARGET" wait-for-device
echo "Installing $APK..."
adb -s "$TARGET" install -r -d "$APK"

PKG="org.firefoxandroidtv.browser"
if [[ "$APK" == *"debug"* ]]; then
  PKG="org.firefoxandroidtv.browser.debug"
fi

echo "Launching $PKG..."
adb -s "$TARGET" shell am start -n "$PKG/org.firefoxandroidtv.browser.MainActivity"
