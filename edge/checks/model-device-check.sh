#!/usr/bin/env bash
# Verify two disposable Android identities, then remove the downloader and exercise local Edge.
set -euo pipefail
umask 077
if [[ $# != 4 || ! -f "$1" || ! -f "$2" || ! -f "$3" || ! -f "$4" ]]; then
  echo "Usage: bash model-device-check.sh <edge-debug.apk> <edge-androidTest.apk> <downloader-debug.apk> <downloader-androidTest.apk>" >&2
  exit 2
fi
edge=com.nullxoid.android.edge.testbuild
models=com.nullxoid.android.models.testbuild
tests=$edge.test
model_tests=$models.test
checks=com.nullxoid.android.edge.ModelBoundaryChecks
runner=$tests/androidx.test.runner.AndroidJUnitRunner
probe=$model_tests/com.nullxoid.android.models.test.DownloaderBoundaryProbe
analyzer=$(command -v apkanalyzer || true)
if [[ -z "$analyzer" ]]; then analyzer=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/cmdline-tools/latest/bin/apkanalyzer; fi
if [[ ! -x "$analyzer" || "$("$analyzer" manifest application-id "$1")" != "$edge" ||
      "$("$analyzer" manifest application-id "$2")" != "$tests" ||
      "$("$analyzer" manifest application-id "$3")" != "$models" ||
      "$("$analyzer" manifest application-id "$4")" != "$model_tests" ]]; then
  echo "Expected the isolated Edge and Models debug apps and each app's own test APK." >&2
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
echo "Emulator API $(property ro.build.version.sdk), ABI $(property ro.product.cpu.abi)"
for pkg in "$edge" "$models" "$tests" "$model_tests"; do
  if ad shell pm list packages --user 0 "$pkg" | tr -d '\r' | grep -Fxq "package:$pkg"; then
    echo "A test identity already exists on this emulator. Use the fresh test AVD." >&2
    exit 2
  fi
done

scratch=$(mktemp -d)
own_edge=false
own_models=false
own_tests=false
own_model_tests=false
initial_airplane=$(ad shell settings get global airplane_mode_on | tr -d '\r')
case "$initial_airplane" in 0|1|null) ;; *) echo "Could not read the emulator's airplane mode." >&2; exit 2 ;; esac
changed_airplane=false
edge_job=
probe_job=
meter_listener=
airplane_state() {
  for _ in {1..25}; do
    if [[ "$(ad shell settings get global airplane_mode_on | tr -d '\r')" == "$1" ]]; then return 0; fi
    sleep .2
  done
  return 1
}
cleanup() {
  local status=$?
  set +e
  for pid in "$edge_job" "$probe_job" "$meter_listener"; do if [[ -n "$pid" ]]; then kill "$pid" >/dev/null 2>&1; fi; done
  if [[ "$changed_airplane" == true ]]; then
    ad shell cmd connectivity airplane-mode disable >/dev/null
    if [[ "$initial_airplane" == null ]]; then ad shell settings delete global airplane_mode_on >/dev/null; fi
    if ! airplane_state "$initial_airplane"; then
      echo "FAILED: could not restore the disposable emulator's initial airplane mode." >&2
      status=1
    fi
  fi
  if [[ "$own_model_tests" == true ]]; then ad uninstall "$model_tests" >/dev/null 2>&1; fi
  if [[ "$own_tests" == true ]]; then ad uninstall "$tests" >/dev/null 2>&1; fi
  if [[ "$own_models" == true ]]; then ad uninstall "$models" >/dev/null 2>&1; fi
  if [[ "$own_edge" == true ]]; then ad uninstall "$edge" >/dev/null 2>&1; fi
  rm -rf "$scratch"
  trap - EXIT
  exit "$status"
}
trap cleanup EXIT
check_registration() {
  local mode=$1 path=$2 component=$3 target=$4
  python3 - "$mode" "$path" "$component" "$target" <<'PY_REG'
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

mode, source, requested, target = sys.argv[1:]
test_package, expected_class = requested.split("/")
android = "{http://schemas.android.com/apk/res/android}"
name = re.compile(r"[A-Za-z0-9_.$]+")
found = set()
if mode == "APK":
    root = ET.parse(source).getroot()
    for node in root.findall("instrumentation"):
        found.add((root.get("package", ""), node.get(android + "name", ""), node.get(android + "targetPackage", "")))
else:
    pattern = re.compile(r"^instrumentation:([\w.]+)/([\w.$]+)\s+\(target=([\w.]+)\)\s*$")
    for line in Path(source).read_text().splitlines():
        match = pattern.fullmatch(line.strip())
        if match and match[1] == test_package:
            found.add(match.groups())

actual = set()
for pkg, cls, dest in sorted(found):
    if not all(name.fullmatch(x) for x in (pkg, cls, dest)):
        continue
    cls = pkg + cls if cls.startswith(".") else cls if "." in cls else pkg + "." + cls
    actual.add((pkg, cls, dest))
    print(f"{mode} instrumentation {pkg}/{cls} (target={dest})")
if actual != {(test_package, expected_class, target)}:
    sys.exit(f"FAILED {mode} instrumentation registration: expected solely {requested} (target={target})")
PY_REG
}
"$analyzer" manifest print "$2" > "$scratch/edge-test.xml"
"$analyzer" manifest print "$4" > "$scratch/models-test.xml"
check_registration APK "$scratch/edge-test.xml" "$runner" "$edge"
check_registration APK "$scratch/models-test.xml" "$probe" "$models"
install_apk() {
  if ! ad install -t "$1" > "$scratch/install" 2>&1; then
    echo "FAILED Android install for $2" >&2
    grep -Eo 'INSTALL_[A-Z_]+' "$scratch/install" >&2 || true
    return 1
  fi
}
install_apk "$1" "$edge"
own_edge=true
install_apk "$3" "$models"
own_models=true
install_apk "$2" "$tests"
own_tests=true
install_apk "$4" "$model_tests"
own_model_tests=true
ad shell pm list instrumentation | tr -d '\r' > "$scratch/instruments"
check_registration Android "$scratch/instruments" "$runner" "$edge"
check_registration Android "$scratch/instruments" "$probe" "$models"
ad shell input keyevent KEYCODE_WAKEUP >/dev/null
ad shell wm dismiss-keyguard >/dev/null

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
run_case() {
  local status=0
  invoke "$1" || status=$?
  report "$1" || return 1
  if [[ "$status" != 0 ]]; then echo "FAILED Android instrumentation process for $1 (exit $status)" >&2; return 1; fi
}
run_case launcherUsesEdgeArtwork
run_case identitiesPermissionsAndPrivateFixture
run_case rejectMalformedAndUngrantedHandoffs

timeout 80 adb -s "$serial" shell am instrument -w -e scenario browser-ui "$probe" > "$scratch/browser-ui" 2>&1
if ! grep -Eq '^INSTRUMENTATION_RESULT: browser_ui=PASS[[:space:]]*$' "$scratch/browser-ui"; then
  echo "FAILED: browser download controls and file picker" >&2
  grep -Eo 'browser_ui=FAILED [A-Z]+' "$scratch/browser-ui" >&2 || true
  exit 1
fi
echo "PASS Android emulator: token-free 1B controls, pinned browser URL, optional repo-scoped token form and rejection of a synthetic picked file"

default_network() {
  # Consume the dump without logging or saving network names, routes, addresses or other diagnostics.
  ad shell dumpsys connectivity | python3 -c '
import re, sys
text = sys.stdin.read()
current = re.search(r"(?m)^\s*Active default network:\s*(\d+)\s*$", text)
if current is None: sys.exit(1)
net = current[1]
agent = re.compile(r"NetworkAgentInfo.*?(?:network\{"+net+r"\}| - "+net+r"\])")
validated = any(agent.search(line) and re.search(r"\bVALIDATED\b", line) and re.search(r"\bINTERNET\b",line)
                for line in text.splitlines())
print(net, "yes" if validated else "unconfirmed")'
}
safe_meter() {
  local key=$1 path=$2
  if [[ -f "$path" ]]; then
    sed -nE "s/^INSTRUMENTATION_(STATUS|RESULT): ${key}=(rx_bytes=[0-9]+ tx_bytes=[0-9]+ elapsed_ms=[0-9]+|UNSUPPORTED|NONMONOTONIC|CONTROL_CONNECTION_FAILED)[[:space:]]*$/\2/p" "$path"
  fi
}
connectivity=
for _ in {1..30}; do
  if connectivity=$(default_network); then break; fi
  sleep 1
done
if [[ -z "$connectivity" || "$initial_airplane" == 1 ]]; then
  echo "UNAVAILABLE: connected Edge UID measurement requires an active emulator default network." >&2
  exit 1
fi
read -r first_network validated_before <<< "$connectivity"

# One loopback-only listener on the disposable runner. The control's peer is outside Android
# and receives only fixed test bytes. No vault data, DNS lookup or public network destination.
python3 - "$scratch/meter-port" <<'METER_SERVER' &
import pathlib, socket, sys
with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as server:
    server.bind(("127.0.0.1", 0))
    server.listen(1)
    server.settimeout(120)
    pathlib.Path(sys.argv[1]).write_text(str(server.getsockname()[1]))
    with server.accept()[0] as peer:
        peer.settimeout(8)
        with peer.makefile("rb") as reader:
            if reader.read(32768) != b"A" * 32768:
                raise SystemExit("Synthetic meter control did not match its fixture.")
            peer.sendall(b"B" * 32768)
METER_SERVER
meter_listener=$!
for _ in {1..100}; do
  if [[ -s "$scratch/meter-port" ]]; then break; fi
  sleep .05
done
meter_port=$(cat "$scratch/meter-port")
[[ "$meter_port" =~ ^[0-9]{4,5}$ ]]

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
  safe_meter edge_meter "$scratch/$grant_case" >&2
  exit 1
fi
timeout 205 adb -s "$serial" shell am instrument -w -e nonce "${request[0]}" -e model_id "${request[1]}" -e meter_port "$meter_port" "$probe" > "$scratch/probe" 2>&1 &
probe_job=$!
await_mark() {
  local pkg=$1 path=$2
  for _ in {1..240}; do
    if ad shell run-as "$pkg" ls "$path" >/dev/null 2>&1; then return; fi
    if ! kill -0 "$edge_job" 2>/dev/null || ! kill -0 "$probe_job" 2>/dev/null; then break; fi
    sleep .15
  done
  echo "FAILED: the two disposable apps did not complete the one-time offer check." >&2
  safe_meter models_meter "$scratch/probe" >&2
  safe_meter edge_meter "$scratch/$grant_case" >&2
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
control_measure=$(safe_meter models_meter "$scratch/probe")
edge_measure=$(safe_meter edge_meter "$scratch/$grant_case")
echo "Connected Edge UID TrafficStats: ${edge_measure:-UNAVAILABLE}"
echo "Downloader UID TrafficStats positive control: ${control_measure:-UNAVAILABLE}"
if ! grep -Eq '^INSTRUMENTATION_RESULT: boundary=PASS[[:space:]]*$' "$scratch/probe"; then
  echo "FAILED: downloader sandbox isolation and exact grant" >&2
  grep -Eo 'boundary=FAILED [A-Za-z]+' "$scratch/probe" >&2 || true
  exit 1
fi
echo "PASS Android emulator: downloader UID cannot open the Edge fixture or retrieve its Keystore key"
report "$grant_case"
[[ "$edge_status" == 0 ]]
wait "$meter_listener"
meter_listener=
if [[ ! "$edge_measure" =~ ^rx_bytes=0\ tx_bytes=0\ elapsed_ms=[0-9]+$ ||
      ! "$control_measure" =~ ^rx_bytes=[1-9][0-9]*\ tx_bytes=[1-9][0-9]*\ elapsed_ms=[0-9]+$ ]]; then
  echo "FAILED: supported per-UID measurements are required from both instrumentation targets." >&2
  exit 1
fi
if ! connectivity=$(default_network); then
  echo "UNAVAILABLE: emulator default connectivity was lost during the UID measurement." >&2
  exit 1
fi
read -r last_network validated_after <<< "$connectivity"
if [[ "$first_network" != "$last_network" ]]; then
  echo "UNAVAILABLE: emulator changed its default network across the measurement." >&2
  exit 1
fi
echo "PASS Android emulator: same active default network at both endpoints (Android validation before=$validated_before after=$validated_after); downloader transferred 32768 fixed bytes each way with runner"
echo "Scope: Edge UID during model handoff, local digest verification, synthetic key read and locked-vault UI, including 2 seconds after local work. OS/other UIDs and real-model inference are outside this sample."
echo "PASS Android emulator: one-read provider descriptor; full catalog-size synthetic model rejected by Edge digest"

# Both IDs started absent. Removing the downloader leaves Edge and its test fixture installed.
ad uninstall "$model_tests" >/dev/null
own_model_tests=false
ad uninstall "$models" >/dev/null
own_models=false
if [[ "$initial_airplane" != 1 ]]; then
  changed_airplane=true
  ad shell cmd connectivity airplane-mode enable >/dev/null
fi
if ! airplane_state 1; then
  echo "FAILED: the disposable emulator did not enter airplane mode." >&2
  exit 1
fi
run_case localModelVerificationAndVaultWithoutDownloader
echo "PASS Android emulator: local vault startup and synthetic model install with airplane mode on and downloader removed"
