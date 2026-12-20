#!/usr/bin/env bash
# Install only on the fresh CI emulator created by on-disposable-avd.sh.
set -euo pipefail
: "${GITHUB_ACTIONS:?This check requires a fresh CI emulator.}"
: "${ANDROID_SERIAL:?Missing disposable emulator serial.}"
[[ "$ANDROID_SERIAL" == emulator-* && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
previous=$1
candidate=$2
package=com.nullxoid.android.edge
prior_digest=b7fd8d62fd14bb96d98103fd394466798fbb52ba9cfa4cc11b7fd65dbe991077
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
[[ "$uid_before" =~ ^package:com\.nullxoid\.android\.edge[[:space:]]uid:[0-9]+$ && "$(read_version)" == 17 ]]
adb install -r "$candidate"
[[ "$(read_identity)" == "$uid_before" && "$(read_version)" == 18 ]]
echo "PASS Android package manager: owner-signed 0.4.10 updated in place to 0.5.0 and retained its UID (version code 17 to $(read_version))." | tee -a "$GITHUB_STEP_SUMMARY"
