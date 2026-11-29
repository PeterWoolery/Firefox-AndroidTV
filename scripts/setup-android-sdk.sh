#!/usr/bin/env bash
set -euo pipefail

SDK_DIR="${ANDROID_HOME:-$PWD/.agent/android-sdk}"
CMDLINE_TOOLS_REV="16111833"
CMDLINE_URL="https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_REV}_latest.zip"

mkdir -p "$SDK_DIR/cmdline-tools"

if [ ! -x "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "Downloading Android cmdline-tools (${CMDLINE_TOOLS_REV})..."
  TMP_ZIP="$(mktemp /tmp/cmdline-tools-XXXXXX.zip)"
  TMP_DIR="$(mktemp -d /tmp/cmdline-tools-XXXXXX)"
  trap 'rm -rf "$TMP_ZIP" "$TMP_DIR"' EXIT
  curl -fSL "$CMDLINE_URL" -o "$TMP_ZIP"
  unzip -q "$TMP_ZIP" -d "$TMP_DIR"
  rm -rf "$SDK_DIR/cmdline-tools/latest"
  mv "$TMP_DIR/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
fi

export ANDROID_HOME="$SDK_DIR"
export ANDROID_SDK_ROOT="$SDK_DIR"
SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"

yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses >/dev/null || true

echo "Installing Android SDK platform 37.2, build-tools 37.0.0, platform-tools..."
"$SDKMANAGER" --sdk_root="$SDK_DIR" \
  "platform-tools" \
  "platforms;android-37.2" \
  "build-tools;37.0.0"

echo "Android SDK ready at $SDK_DIR"
