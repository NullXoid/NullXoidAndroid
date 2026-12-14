#!/usr/bin/env bash
# Install only on the fresh CI emulator created by on-disposable-avd.sh.
set -euo pipefail
: "${GITHUB_ACTIONS:?This check requires a fresh CI emulator.}"
: "${ANDROID_SERIAL:?Missing disposable emulator serial.}"
[[ "$ANDROID_SERIAL" == emulator-* && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
previous=$1
candidate=$2
package=com.nullxoid.android.edge
prior_digest=488b1a6a5c845ef08ed9de2dc7d3f4fbf283dba0f0a1b55049ec5f1bd5ccc14c
[[ "$(sha256sum "$previous" | cut -d' ' -f1)" == "$prior_digest" ]]
[[ -z "$(adb shell pm list packages "$package" | tr -d '\r')" ]]
abis=$(adb shell getprop ro.product.cpu.abilist | tr -d '\r')
echo "Disposable Android ABI list: $abis"
if [[ ",$abis," != *,arm64-v8a,* ]]; then
  echo "Exact ARM64 owner APK installation pending on this emulator image." | tee -a "$GITHUB_STEP_SUMMARY"
  exit 0
fi
read_identity() { adb shell pm list packages -U "$package" | tr -d '\r'; }
read_version() { adb shell dumpsys package "$package" | sed -n 's/^[[:space:]]*versionCode=\([0-9]*\).*/\1/p' | head -1; }
adb install "$previous"
uid_before=$(read_identity)
[[ "$uid_before" =~ ^package:com\.nullxoid\.android\.edge[[:space:]]uid:[0-9]+$ && "$(read_version)" == 6 ]]
adb install -r "$candidate"
[[ "$(read_identity)" == "$uid_before" && "$(read_version)" -gt 6 ]]
echo "PASS Android package manager: original owner-signed 0.4.0 updated in place and retained its UID (version code 6 to $(read_version))." | tee -a "$GITHUB_STEP_SUMMARY"
