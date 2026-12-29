#!/usr/bin/env bash
# Install only on the fresh CI emulator created by on-disposable-avd.sh.
set -euo pipefail
: "${GITHUB_ACTIONS:?This check requires a fresh CI emulator.}"
: "${ANDROID_SERIAL:?Missing disposable emulator serial.}"
[[ "$ANDROID_SERIAL" == emulator-* && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
previous=$1
candidate=$2
package=com.nullxoid.android.edge
prior_build=$3
case "$prior_build" in
  18) prior_digest=78875a55fc3940838c337aa1929792c52e3a89fd45b048d49e52e75e6e84a24e ;;
  19) prior_digest=a4c404363288697858dca15509e58ad69e98746c3c10cd0881c5b98ec7bfba25 ;;
  22) prior_digest=a9e35584ef1ce059797bb40c60aa41ca7d52dbc6c9cb9c583467c64d2d47b6be ;;
  24) prior_digest=8e2e10c47a8a8b3b8726a854c84dcee62388070c7293186210eca04d54cde652 ;;
  25) prior_digest=d1647d5e8f8df82883d09991d60224b07afb83461689ee13d4b513a16e26c820 ;;
  *) echo "Unexpected baseline version" >&2; exit 2 ;;
esac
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
[[ "$uid_before" =~ ^package:com\.nullxoid\.android\.edge[[:space:]]uid:[0-9]+$ && "$(read_version)" == "$prior_build" ]]
adb install -r "$candidate"
[[ "$(read_identity)" == "$uid_before" && "$(read_version)" == 26 ]]
echo "PASS Android package manager: owner-signed build $prior_build updated in place to 0.11.0 and retained its UID (version code $(read_version))." | tee -a "$GITHUB_STEP_SUMMARY"
