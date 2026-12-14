#!/usr/bin/env bash
# Installs the Android SDK pieces this app needs into $HOME/android-sdk and writes local.properties.
# Used as the cloud environment's setup script; safe to run more than once.
set -euo pipefail
SDK="${ANDROID_HOME:-$HOME/android-sdk}"
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$SDK/cmdline-tools"
  tmp="$(mktemp -d)"
  curl -sSLo "$tmp/clt.zip" https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
  unzip -q "$tmp/clt.zip" -d "$tmp"
  mv "$tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
  rm -rf "$tmp"
fi
yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null 2>&1 || true
"$SDK/cmdline-tools/latest/bin/sdkmanager" "platforms;android-35" "build-tools;34.0.0" "platform-tools" >/dev/null
repo="$(cd "$(dirname "$0")/.." && pwd)"
echo "sdk.dir=$SDK" > "$repo/local.properties"
echo "Android SDK ready at $SDK"
