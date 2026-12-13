#!/usr/bin/env bash
# Run only on a fresh disposable AVD, with a debug test build and its instrumentation APK.
set +x
set -euo pipefail
umask 077

if [[ $# != 2 || ! -f "$1" || ! -f "$2" ]]; then
  echo "Usage: bash vault-device-check.sh <edge-testbuild-debug.apk> <edge-debug-androidTest.apk>" >&2
  exit 2
fi
app_apk=$1
test_apk=$2
app=com.nullxoid.android.edge.testbuild
tests=$app.test
runner=$tests/androidx.test.runner.AndroidJUnitRunner
checks=com.nullxoid.android.edge.vault.VaultDeviceChecks
analyzer=$(command -v apkanalyzer || true)
if [[ -z "$analyzer" ]]; then analyzer=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/cmdline-tools/latest/bin/apkanalyzer; fi
if [[ ! -x "$analyzer" || "$("$analyzer" manifest application-id "$app_apk")" != "$app" || "$("$analyzer" manifest application-id "$test_apk")" != "$tests" ]]; then
  echo "Expected the isolated Edge debug package and its matching instrumentation APK." >&2
  exit 2
fi
serial=${ANDROID_SERIAL:-}
if [[ -z "$serial" ]]; then
  mapfile -t candidates < <(adb devices | awk '$1 ~ /^emulator-[0-9]+$/ && $2 == "device" {print $1}')
  if [[ ${#candidates[@]} != 1 ]]; then
    echo "Select a single fresh disposable emulator with ANDROID_SERIAL." >&2
    exit 2
  fi
  serial=${candidates[0]}
fi
if [[ ! "$serial" =~ ^emulator-[0-9]+$ ]]; then
  echo "The recovery check requires a disposable emulator." >&2
  exit 2
fi
ad() { adb -s "$serial" "$@"; }
prop() { ad shell getprop "$1" | tr -d '\r'; }
if [[ "$(prop ro.kernel.qemu)" != 1 && "$(prop ro.boot.qemu)" != 1 ]]; then
  echo "The selected device did not identify as an emulator." >&2
  exit 2
fi
for pkg in "$app" "$tests"; do
  if ad shell pm list packages --user 0 "$pkg" | tr -d '\r' | grep -Fxq "package:$pkg"; then
    echo "A test package is already present. Use a fresh disposable AVD." >&2
    exit 2
  fi
done

scratch=$(mktemp -d)
pin=$(python3 -c 'import secrets; print(10000000 + secrets.randbelow(90000000))')
pin_set=false
changed_lock_timeout=false
own_app=false
own_tests=false
cleanup() {
  set +e
  if [[ "$own_tests" == true ]]; then ad uninstall "$tests" >/dev/null 2>&1; fi
  if [[ "$own_app" == true ]]; then ad uninstall "$app" >/dev/null 2>&1; fi
  if [[ "$pin_set" == true ]]; then ad shell locksettings clear --old "$pin" >/dev/null 2>&1; fi
  if [[ "$changed_lock_timeout" == true ]]; then
    if [[ "$prior_lock_timeout" == null ]]; then
      ad shell settings delete secure lock_screen_lock_after_timeout >/dev/null 2>&1
    else
      ad shell settings put secure lock_screen_lock_after_timeout "$prior_lock_timeout" >/dev/null 2>&1
    fi
  fi
  rm -rf "$scratch"
}
trap cleanup EXIT

# No credentials, canaries or fixture bytes are printed or passed to instrumentation arguments.
# A cryptographically fresh synthetic PIN is scoped to this disposable AVD.
ad shell locksettings set-pin "$pin" > "$scratch/set-pin" 2>&1
if ! grep -Eiq 'pin set|pin.*success' "$scratch/set-pin"; then
  echo "The disposable AVD could not provision its synthetic screen credential." >&2
  exit 1
fi
pin_set=true
prior_lock_timeout=$(ad shell settings get secure lock_screen_lock_after_timeout | tr -d '\r')
ad shell settings put secure lock_screen_lock_after_timeout 0
changed_lock_timeout=true

await_lock_state() {
  local state=$1
  for _ in {1..30}; do
    ad shell dumpsys trust > "$scratch/trust"
    if grep -Eq "\(current\).*deviceLocked=$state(,|[[:space:]]|$)" "$scratch/trust"; then return; fi
    sleep 0.5
  done
  echo "The disposable emulator did not reach expected keyguard state $state." >&2
  return 1
}
lock_device() {
  ad shell input keyevent KEYCODE_SLEEP
  await_lock_state 1
}
authenticate() {
  lock_device
  ad shell input keyevent KEYCODE_WAKEUP
  sleep 1
  ad shell wm dismiss-keyguard >/dev/null
  sleep 1
  ad shell input text "$pin"
  ad shell input keyevent KEYCODE_ENTER
  await_lock_state 0
}
install_pair() {
  ad install -t "$app_apk" >/dev/null
  own_app=true
  ad install -t "$test_apk" >/dev/null
  own_tests=true
  ad shell pm list instrumentation "$app" | tr -d '\r' | grep -Fq "$runner"
}
run_check() {
  local name=$1
  if [[ "${2:-unlocked}" == locked ]]; then lock_device || return 1; else authenticate || return 1; fi
  local code=0
  timeout 150 adb -s "$serial" shell am instrument -w -r -e class "$checks#$name" "$runner" \
    > "$scratch/instrument" 2>&1 || code=$?
  # am instrument can exit successfully when JUnit failed. Print only test names, exception
  # classes and source locations, never raw system logs, assertion payloads or test credentials.
  if ! python3 - "$scratch/instrument" "$name" "$code" <<'PY'
import pathlib, re, sys
output = pathlib.Path(sys.argv[1]).read_text(errors="replace")
passed = sys.argv[3] == "0" and re.search(r"(?m)^OK \(1 test\)\s*$", output)
if not passed:
    print("FAILED", sys.argv[2], "instrumentation exit", sys.argv[3])
    print("Exception classes:", sorted(set(re.findall(r"\b[\w.$]+(?:Exception|Error)\b", output)))[:12])
    for frame in re.findall(r"\bat (com\.nullxoid\.[\w.$<>]+\([\w.-]+:\d+\))", output)[:10]:
        print(frame)
    raise SystemExit(1)
PY
  then return 1; fi
  echo "PASS Android emulator: $name"
}
failures=()
independent_check() {
  if ! run_check "$@"; then failures+=("$1"); fi
}

echo "Emulator API $(prop ro.build.version.sdk), ABI $(prop ro.product.cpu.abi)"
install_pair
run_check prepareArchive
independent_check deviceLockBlocksWrappingKey locked
ad shell am force-stop "$app"
independent_check reopenAndLoseDeviceWrapper
ad exec-out run-as "$app" cat files/ci-transfer/backup > "$scratch/backup"
ad exec-out run-as "$app" cat files/ci-transfer/secret > "$scratch/secret"
[[ -s "$scratch/backup" && "$(wc -c < "$scratch/secret")" -eq 32 ]]

# Both IDs were absent at entry, installed by this script, and the target is a checked AVD.
ad uninstall "$tests" >/dev/null
own_tests=false
ad uninstall "$app" >/dev/null
own_app=false
install_pair
ad shell run-as "$app" mkdir -p files/ci-transfer
for field in backup secret; do
  ad shell -T "run-as $app sh -c 'umask 077; cat > files/ci-transfer/$field'" < "$scratch/$field"
done
if run_check recoverAfterFreshInstall; then
  ad shell am force-stop "$app"
  independent_check reopenRestoredAfterProcessDeath
else
  failures+=("recoverAfterFreshInstall")
  echo "PENDING Android emulator: reopenRestoredAfterProcessDeath needs a successful restore"
fi
independent_check migrateRealV1AndRejectCorruptDatabase
printf '%s' "$pin" | ad shell -T "run-as $app sh -c 'umask 077; cat > files/ci-transfer/credential'"
independent_check nativePromptAndScreenLock

# The canaries are unique to this synthetic run. Check device log buffers locally and discard
# them with the private scratch directory. The archive is tested again independently of the app.
ad logcat -b all -d > "$scratch/logcat"
python3 - "$scratch" <<'PY'
from base64 import b64encode
from hashlib import sha256
from pathlib import Path
import sys
root = Path(sys.argv[1])
secret = (root / "secret").read_bytes()
token = sha256(secret).hexdigest()
labels = ("before-edit", "edited", "deleted", "draft", "filename", "attachment", "thread",
          "message", "after-restore", "migration")
patterns = [f"edge-fixture-{label}-{token}".encode(encoding) for label in labels
            for encoding in ("utf-8", "utf-16le", "utf-16be")]
patterns.extend((secret, b64encode(secret)))
for name in ("logcat", "backup"):
    tail = b""
    with (root / name).open("rb") as source:
        while block := source.read(65536):
            block = tail + block
            if any(needle in block for needle in patterns):
                raise SystemExit(f"FAILED: synthetic canary in {name}")
            tail = block[-(max(map(len, patterns)) - 1):]
print("PASS Android emulator: no fixture canaries in sampled app-private files, log buffers or exported archive")
PY
if (( ${#failures[@]} )); then
  printf 'FAILED independent Android check: %s\n' "${failures[@]}"
  exit 1
fi
