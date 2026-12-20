#!/usr/bin/env bash
# Install only on the fresh CI emulator created by on-disposable-avd.sh.
set -euo pipefail
: "${GITHUB_ACTIONS:?This check requires a fresh CI emulator.}"
: "${ANDROID_SERIAL:?Missing disposable emulator serial.}"
[[ "$ANDROID_SERIAL" == emulator-* && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
previous=$1
candidate=$2
package=com.nullxoid.android.edge
prior_digest=202212be7221c6cbb1e4608f83c33060ba80f14ba14e271f6e53db54b3fa42b1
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
signer=$(ls "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)
analyzer="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
for release in "$previous" "$candidate"; do
  "$signer" verify --verbose --print-certs "$release" | grep -iF '67c1a0b4f47e9937a18e687d45b1fbc5d5936f3a50422deb6e7a3d820fcb53ab'
  [[ "$("$analyzer" manifest application-id "$release")" == "$package" ]]
  [[ "$("$analyzer" manifest debuggable "$release")" == false ]]
  echo "Verified owner release $package $("$analyzer" manifest version-name "$release")"
done
adb install "$previous"
uid_before=$(read_identity)
[[ "$uid_before" =~ ^package:com\.nullxoid\.android\.edge[[:space:]]uid:[0-9]+$ && "$(read_version)" == 11 ]]
adb install -r "$candidate"
[[ "$(read_identity)" == "$uid_before" && "$(read_version)" == 12 ]]
echo "PASS Android package manager: original owner-signed 0.4.5 updated in place and retained its UID (version code 11 to $(read_version))." | tee -a "$GITHUB_STEP_SUMMARY"
