#!/usr/bin/env bash
# Verify two disposable Android identities, then remove the downloader and exercise local Edge.
set -euo pipefail
umask 077
if [[ $# != 3 || ! -f "$1" || ! -f "$2" || ! -f "$3" ]]; then
  echo "Usage: bash model-device-check.sh <edge-debug.apk> <edge-androidTest.apk> <downloader-debug.apk>" >&2
  exit 2
fi
edge=com.nullxoid.android.edge.testbuild
models=com.nullxoid.android.models.testbuild
tests=$edge.test
checks=com.nullxoid.android.edge.ModelBoundaryChecks
runner=$tests/androidx.test.runner.AndroidJUnitRunner
probe=$tests/com.nullxoid.android.edge.DownloaderBoundaryProbe
analyzer=$(command -v apkanalyzer || true)
if [[ -z "$analyzer" ]]; then analyzer=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/cmdline-tools/latest/bin/apkanalyzer; fi
if [[ ! -x "$analyzer" || "$("$analyzer" manifest application-id "$1")" != "$edge" ||
      "$("$analyzer" manifest application-id "$2")" != "$tests" ||
      "$("$analyzer" manifest application-id "$3")" != "$models" ]]; then
  echo "Expected two isolated debug identities and their shared test instrumentation APK." >&2
  exit 2
fi
serial=${ANDROID_SERIAL:-}
if [[ -z "$serial" ]]; then
  mapfile -t devices < <(adb devices | awk '$1 ~ /^emulator-[0-9]+$/ && $2 == "device" {print $1}')
  if [[ ${#devices[@]} != 1 ]]; then echo "Select a single disposable AVD." >&2; exit 2; fi
  serial=${devices[0]}
fi
ad() { adb -s "$serial" "$@"; }
property() { ad shell getprop "$1" | tr -d '\r'; }
if [[ ! "$serial" =~ ^emulator-[0-9]+$ || "$(property ro.kernel.qemu)" != 1 && "$(property ro.boot.qemu)" != 1 ]]; then
  echo "The requested target must be a disposable emulator." >&2
  exit 2
fi
for pkg in "$edge" "$models" "$tests"; do
  if ad shell pm list packages --user 0 "$pkg" | tr -d '\r' | grep -Fxq "package:$pkg"; then
    echo "A test identity already exists on this emulator. Use the fresh test AVD." >&2
    exit 2
  fi
done

scratch=$(mktemp -d)
own_edge=false
own_models=false
own_tests=false
edge_job=
probe_job=
cleanup() {
  set +e
  for pid in "$edge_job" "$probe_job"; do if [[ -n "$pid" ]]; then kill "$pid" >/dev/null 2>&1; fi; done
  if [[ "$own_tests" == true ]]; then ad uninstall "$tests" >/dev/null 2>&1; fi
  if [[ "$own_models" == true ]]; then ad uninstall "$models" >/dev/null 2>&1; fi
  if [[ "$own_edge" == true ]]; then ad uninstall "$edge" >/dev/null 2>&1; fi
  rm -rf "$scratch"
}
trap cleanup EXIT
ad install -t "$1" >/dev/null
own_edge=true
ad install -t "$3" >/dev/null
own_models=true
ad install -t "$2" >/dev/null
own_tests=true
ad shell pm list instrumentation | tr -d '\r' > "$scratch/instruments"
grep -Fq "$runner (target=$edge)" "$scratch/instruments"
grep -Fq "$probe (target=$models)" "$scratch/instruments"
ad shell input keyevent KEYCODE_WAKEUP >/dev/null
ad shell wm dismiss-keyguard >/dev/null
echo "Emulator API $(property ro.build.version.sdk), ABI $(property ro.product.cpu.abi)"

invoke() {
  timeout 210 adb -s "$serial" shell am instrument -w -r -e class "$checks#$1" "$runner" > "$scratch/$1" 2>&1
}
report() {
  if ! grep -Eq '^OK \(1 test\)[[:space:]]*$' "$scratch/$1"; then
    echo "FAILED Android emulator: $1" >&2
    # Show relevant exception classes and source locations, without data or credentials.
    grep -Eo '([[:alnum:]_.$]+(Exception|Error)|com\.nullxoid\.[[:alnum:]_.$<>]+\([[:alnum:]_.-]+:[0-9]+\))' "$scratch/$1" | head -20 >&2 || true
    return 1
  fi
  echo "PASS Android emulator: $1"
}
run_case() { invoke "$1"; report "$1"; }
run_case identitiesPermissionsAndPrivateFixture
run_case rejectMalformedAndUngrantedHandoffs

grant_case=acceptOnlyTheRequestedGrant
invoke "$grant_case" &
edge_job=$!
for _ in {1..200}; do
  if ad exec-out run-as "$edge" cat files/model-boundary/nonce > "$scratch/request" 2>/dev/null &&
      [[ "$(wc -l < "$scratch/request")" == 2 ]]; then break; fi
  if ! kill -0 "$edge_job" 2>/dev/null; then break; fi
  sleep .15
done
mapfile -t request < "$scratch/request"
if [[ ${#request[@]} != 2 || ! "${request[0]:-}" =~ ^[0-9a-f]{32}$ || ! "${request[1]:-}" =~ ^[a-z0-9-]{1,80}$ ]]; then
  echo "FAILED: no bounded model request from Edge instrumentation." >&2
  exit 1
fi
timeout 205 adb -s "$serial" shell am instrument -w -e nonce "${request[0]}" -e model_id "${request[1]}" "$probe" > "$scratch/probe" 2>&1 &
probe_job=$!
await_mark() {
  local pkg=$1 path=$2
  for _ in {1..240}; do
    if ad shell run-as "$pkg" ls "$path" >/dev/null 2>&1; then return; fi
    if ! kill -0 "$edge_job" 2>/dev/null || ! kill -0 "$probe_job" 2>/dev/null; then break; fi
    sleep .15
  done
  echo "FAILED: the two disposable apps did not complete the one-time offer check." >&2
  grep -Eo 'boundary=FAILED [A-Za-z]+' "$scratch/probe" >&2 || true
  return 1
}
await_mark "$edge" files/model-boundary/unoffered-checked
ad shell run-as "$models" touch files/model-boundary-register
await_mark "$models" files/model-boundary-offered
ad shell run-as "$edge" touch files/model-boundary/available
edge_status=0
wait "$edge_job" || edge_status=$?
edge_job=
ad shell run-as "$models" touch files/model-boundary-done
wait "$probe_job"
probe_job=
if ! grep -Eq '^INSTRUMENTATION_RESULT: boundary=PASS[[:space:]]*$' "$scratch/probe"; then
  echo "FAILED: downloader sandbox isolation and exact grant" >&2
  grep -Eo 'boundary=FAILED [A-Za-z]+' "$scratch/probe" >&2 || true
  exit 1
fi
echo "PASS Android emulator: downloader UID cannot open the Edge fixture or retrieve its Keystore key"
report "$grant_case"
[[ "$edge_status" == 0 ]]
echo "PASS Android emulator: one-read provider descriptor; full catalog-size synthetic model rejected by Edge digest"

# Both IDs started absent. Removing the downloader leaves Edge and its test fixture installed.
ad uninstall "$models" >/dev/null
own_models=false
run_case localModelVerificationAndVaultWithoutDownloader
