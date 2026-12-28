#!/usr/bin/env bash
# Run only on a fresh disposable AVD, with a debug test build and its instrumentation APK.
set +x
set -euo pipefail
unset ADB_TRACE
umask 077

if [[ $# != 2 && $# != 4 ]]; then
  echo "Usage: bash vault-device-check.sh <M3-debug.apk> <M3-androidTest.apk> [<M2-debug.apk> <M2-androidTest.apk>]" >&2
  exit 2
fi
stage=${EDGE_VAULT_STAGE:-m3}
if [[ "$stage" != m2 && "$stage" != m3 || "$stage" == m2 && $# != 2 ]]; then
  echo "Use EDGE_VAULT_STAGE=m2 with the two reference APKs, or m3 with the current APKs." >&2
  exit 2
fi
suite=${EDGE_VAULT_TESTS:-full}
if [[ "$suite" != full && "$suite" != recovery && "$suite" != ui && "$suite" != browsing && "$suite" != upgrade || "$suite" == ui && $# != 2 ]]; then
  echo "Use EDGE_VAULT_TESTS=full, recovery, ui, browsing, or upgrade. The UI suite takes one pair of test APKs." >&2
  exit 2
fi
for apk in "$@"; do [[ -f "$apk" ]] || { echo "Missing test APK" >&2; exit 2; }; done
app_apk=$1
test_apk=$2
app=com.nullxoid.android.edge.testbuild
tests=$app.test
runner=$tests/androidx.test.runner.AndroidJUnitRunner
checks=com.nullxoid.android.edge.vault.VaultDeviceChecks
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
analyzer=$(command -v apkanalyzer || true)
if [[ -z "$analyzer" ]]; then analyzer=$sdk/cmdline-tools/latest/bin/apkanalyzer; fi
signer=$(command -v apksigner || true)
if [[ -z "$signer" ]]; then
  signer=$(compgen -G "$sdk/build-tools/*/apksigner" | sort -V | tail -1 || true)
fi
[[ -x "$analyzer" && -x "$signer" ]] || { echo "Android SDK apkanalyzer and apksigner are required." >&2; exit 2; }
check_ids() {
  [[ "$("$analyzer" manifest application-id "$1")" == "$app" &&
     "$("$analyzer" manifest debuggable "$1")" == true &&
     "$("$analyzer" manifest application-id "$2")" == "$tests" ]] ||
    { echo "Expected isolated debuggable Edge and its matching instrumentation package." >&2; return 1; }
}
check_ids "$1" "$2" || exit 2
if [[ $# == 4 ]]; then check_ids "$3" "$4" || exit 2; fi
cert_digest() {
  "$signer" verify --print-certs "$1" | python3 -c '
import re, sys
digests = {match.group(1).lower() for line in sys.stdin
           if "source stamp" not in line.lower()
           if (match := re.search(r"\bcertificate\s+SHA-?256\s+digest:\s*([0-9a-f]{64})\s*$", line, re.I))}
if len(digests) != 1:
    raise SystemExit(1)
print(digests.pop())'
}
certificate=$(cert_digest "$1") || { echo "Could not verify Edge test APK." >&2; exit 2; }
[[ "$certificate" =~ ^[0-9a-f]{64}$ ]] || { echo "Expected a single verified test signing certificate." >&2; exit 2; }
for apk in "${@:2}"; do
  candidate=$(cert_digest "$apk") || { echo "Could not verify a test APK." >&2; exit 2; }
  [[ "$candidate" == "$certificate" ]] ||
    { echo "The test packages must share this runner's signing certificate." >&2; exit 2; }
done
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
ui_path=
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
  if [[ -n "$ui_path" ]]; then ad shell rm -f "$ui_path" >/dev/null 2>&1; fi
  rm -rf "$scratch"
}
trap cleanup EXIT
ui_path=$(ad shell 'umask 077; mktemp /data/local/tmp/edge-ci-keyguard.XXXXXX' | tr -d '\r')
[[ "$ui_path" =~ ^/data/local/tmp/edge-ci-keyguard\.[[:alnum:]]{6}$ ]]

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

lock_state() {
  ad shell dumpsys trust > "$scratch/trust" || return 1
  ad shell dumpsys window policy > "$scratch/window" || return 1
  python3 - "$scratch" <<'PY'
import pathlib, re, sys
d = pathlib.Path(sys.argv[1])
t = re.search(r"(?im)^.*\(current\).*?\bdeviceLocked=(0|1|true|false)\b", (d/"trust").read_text(errors="replace"))
w = re.search(r"(?im)^\s*showing=(true|false)\b", (d/"window").read_text(errors="replace"))
def bit(match):
    return "?" if match is None else str(int(match.group(1).lower() in ("true", "1")))
print(bit(t), bit(w))
PY
}
await_lock_state() {
  local state=$1 count=${2:-25} seen=
  for (( attempt=0; attempt<count; attempt++ )); do
    seen=$(lock_state) || return 1
    # The secure device can already be locked while its display is asleep and its keyguard
    # window hidden. On wake, wait for the lock panel to disappear before addressing the app.
    if [[ "$state" == 1 && "$seen" == "1 "* || "$seen" == "$state $state" ||
          "$seen" == "$state ?" || "$seen" == "? $state" ]]; then return; fi
    sleep 0.5
  done
  if [[ "$count" -ge 20 ]]; then
    local power
    power=$(ad shell dumpsys power | sed -nE 's/^[[:space:]]*mWakefulness=(Awake|Asleep|Dozing|Dreaming).*/\1/p' | head -1)
    echo "Keyguard transition failed (expected=$state; trust/window=${seen:-unavailable}; power=${power:-unknown})." >&2
  fi
  return 1
}
keypad() {
  # Only hierarchy from the still-locked, checked AVD is sampled, before entering credentials.
  # Consume it locally to locate real SystemUI keys and never emit text or raw coordinates.
  ad shell "cat /dev/null > $ui_path" || return 1
  timeout 12 adb -s "$serial" shell uiautomator dump "$ui_path" > "$scratch/uia-status" 2>&1 || return 1
  ad exec-out cat "$ui_path" > "$scratch/keyguard.xml" || return 1
  python3 - "$scratch/keyguard.xml" > "$scratch/keypad" <<'PY'
from pathlib import Path
import re, sys, xml.etree.ElementTree as ET
try:
    page = ET.fromstring(Path(sys.argv[1]).read_bytes())
except (ET.ParseError, OSError):
    raise SystemExit(1)
keys = {}
for node in page.iter("node"):
    a = node.attrib
    if a.get("package") not in ("com.android.systemui", "android", "com.android.settings"):
        continue
    view = a.get("resource-id", "").split("/")[-1].lower()
    text = (a.get("text") or a.get("content-desc") or "").strip().lower()
    key = re.fullmatch(r"(?:key|digit|num)_?([0-9])", view)
    digit = key.group(1) if key else text if re.fullmatch(r"[0-9]", text) else None
    if digit is None and (view in {"key_enter", "keyenter", "enter_key", "confirm_button"} or
                          text in {"enter", "ok", "confirm", "submit"}):
        digit = "enter"
    bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", a.get("bounds", ""))
    if digit is not None and bounds:
        x1, y1, x2, y2 = map(int, bounds.groups())
        if x2 > x1 and y2 > y1:
            keys.setdefault(digit, ((x1+x2)//2, (y1+y2)//2))
if not all(str(i) in keys for i in range(10)): raise SystemExit(1)
for key, (x,y) in keys.items(): print(key, x, y)
PY
}
show_bouncer() {
  local size width height
  size=$(ad shell wm size | tr -d '\r' | awk '/(Physical|Override) size:/ {n=$NF} END {print n}')
  [[ "$size" =~ ^([0-9]+)x([0-9]+)$ ]] || return 1
  width=${BASH_REMATCH[1]}
  height=${BASH_REMATCH[2]}
  ad shell input swipe "$((width / 2))" "$((height * 85 / 100))" "$((width / 2))" "$((height / 5))" 350
  sleep 0.5
}
enter_pin() {
  local mode=$1 digit xy index
  if [[ "$mode" == touch ]]; then
    for ((index=0; index<${#pin}; index++)); do
      digit=${pin:index:1}
      xy=$(awk -v d="$digit" '$1==d {print $2, $3}' "$scratch/keypad")
      [[ "$xy" =~ ^([0-9]+)[[:space:]]([0-9]+)$ ]] || return 1
      ad shell input tap "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}" || return 1
    done
    xy=$(awk '$1=="enter" {print $2, $3}' "$scratch/keypad")
    if [[ "$xy" =~ ^([0-9]+)[[:space:]]([0-9]+)$ ]]; then
      ad shell input tap "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}"
    else
      ad shell input keyevent KEYCODE_ENTER
    fi
  else
    # Hardware delivery can outpace SystemUI on a cold software-rendered AVD.
    # Keep events separated, and send them only while this test's keyguard is up.
    [[ "$(lock_state)" == "1 1" ]] || return 1
    for ((index=0; index<${#pin}; index++)); do
      ad shell input keyevent "KEYCODE_${pin:index:1}" >/dev/null 2>&1 || return 1
    done
    ad shell input keyevent KEYCODE_ENTER
  fi
}
lock_device() {
  ad shell input keyevent KEYCODE_SLEEP
  await_lock_state 1
}
authenticate() {
  lock_device || return 1
  ad shell input keyevent KEYCODE_WAKEUP || return 1
  # Wait for SystemUI to own the awake display before requesting its credential view.
  local mode=touch power attempt
  for ((attempt=0; attempt<30; attempt++)); do
    power=$(ad shell dumpsys power | sed -nE 's/^[[:space:]]*mWakefulness=(Awake|Asleep|Dozing|Dreaming).*/\1/p' | head -1)
    [[ "$power" == Awake && "$(lock_state)" == "1 1" ]] && break
    sleep .25
  done
  if (( attempt == 30 )); then
    echo "Disposable keyguard did not settle after waking." >&2
    return 1
  fi
  ad shell wm dismiss-keyguard >/dev/null || return 1
  sleep .75
  if ! keypad; then
    show_bouncer || return 1
    if ! keypad; then mode=hardware; fi
  fi
  enter_pin "$mode" || return 1
  if ! await_lock_state 0 5; then
    # A dropped key can leave a partial entry. Only clear a still-locked AVD.
    [[ "$(lock_state)" == "1 1" ]] || return 1
    ad shell wm dismiss-keyguard >/dev/null || return 1
    sleep .75
    if ! keypad; then
      show_bouncer || return 1
      if keypad; then mode=touch; else mode=hardware; fi
    else mode=touch; fi
    [[ "$(lock_state)" == "1 1" ]] || return 1
    ad shell input keyevent KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL >/dev/null 2>&1 || return 1
    enter_pin "$mode" || return 1
    await_lock_state 0 || { echo "Credential bouncer did not unlock (method=$mode)." >&2; return 1; }
  fi
  # Verify the actual synthetic credential with Android. The tests separately exercise the
  # auth-bound AndroidKeyStore AES key, including its refusal while the screen is locked.
  ad shell locksettings verify --old "$pin" > "$scratch/verify" 2>&1 &&
    grep -Fiq 'credential verified successfully' "$scratch/verify" ||
    { echo "Android did not verify the synthetic credential (method=$mode)." >&2; return 1; }
}
install_pair() {
  ad install -t "${1:-$app_apk}" >/dev/null || return 1
  own_app=true
  ad install -t "${2:-$test_apk}" >/dev/null || return 1
  own_tests=true
  ad shell pm list instrumentation "$app" | tr -d '\r' | grep -Fq "$runner"
}
uninstall_pair() {
  if [[ "$own_tests" == true ]]; then ad uninstall "$tests" >/dev/null || return 1; own_tests=false; fi
  if [[ "$own_app" == true ]]; then ad uninstall "$app" >/dev/null || return 1; own_app=false; fi
}
run_check() {
  local name=$1
  if [[ "${2:-unlocked}" == locked ]]; then lock_device || return 1; else authenticate || return 1; fi
  if [[ "$name" == nativePromptAndScreenLock && "$stage" == m3 ]]; then
    # Do not restart SystemUI or change animation timing while authenticating the
    # disposable Android keyguard. Apply the visual test configuration before launch.
    ad shell settings put secure show_ime_with_hard_keyboard 1 || return 1
    if [[ "${EDGE_LARGE_TEXT:-0}" == 1 ]]; then
      ad shell cmd uimode night yes || return 1
      ad shell settings put global animator_duration_scale 0 || return 1
    else
      ad shell cmd uimode night no || return 1
    fi
    await_lock_state 0 || return 1
  fi
  local code=0
  timeout 480 adb -s "$serial" shell am instrument -w -r -e class "$checks#$name" "$runner" \
    > "$scratch/instrument" 2>&1 || code=$?
  # am instrument can exit successfully when JUnit failed. Print only test names, exception
  # classes and source locations, never raw system logs, assertion payloads or test credentials.
  if ! python3 - "$scratch/instrument" "$name" "$code" <<'PY'
import pathlib, re, sys
output = pathlib.Path(sys.argv[1]).read_text(errors="replace")
passed = sys.argv[3] == "0" and re.search(r"(?m)^OK \(1 test\)\s*$", output)
for key, value in re.findall(r"EDGE_BROWSE_METRIC[=: ]+([a-z0-9_]+)=(\d{1,12})", output):
    print("Synthetic Android browse metric", key, value)
for status in re.findall(r"EDGE_VISUAL[=: ]+(chooser=(?:linear|orbital) keyboard=editor,composer themes=both)", output):
    print("Synthetic visual checks", status)
if not passed:
    print("FAILED", sys.argv[2], "instrumentation exit", sys.argv[3])
    print("Exception classes:", sorted(set(re.findall(r"\b[\w.$]+(?:Exception|Error)\b", output)))[:12])
    for state in sorted(set(re.findall(r"EDGE_UI_STATE phase=(?:NEW|HIDDEN|OPEN|LOCKED|CHECKING) roots=\d{1,3} setup=(?:true|false) unlock=(?:true|false)", output))):
        print(state)
    for state in sorted(set(re.findall(r"EDGE_CREDENTIAL stable=(?:true|false) received=(?:true|false) method=(?:NONE|EDITOR|KEYS) confirm=(?:NONE|CLOSED|IME|KEY) visible=(?:true|false)", output))):
        print(state)
    for state in sorted(set(re.findall(r"EDGE_WINDOW stage=(?:PRE_ON_CREATE|CREATED|STARTED|RESUMED|PAUSED|STOPPED|RESTARTED|DESTROYED) focus=(?:true|false) auth=(?:PENDING|IDLE|CANCELLED|UNAVAILABLE|NO_LOCK)", output))):
        print(state)
    for state in sorted(set(re.findall(r"EDGE_PROMPT top=(?:NONE|OTHER|SYSTEM|KEYGUARD) editor=(?:true|false) focused=(?:true|false) fallback=(?:true|false)", output))):
        print(state)
    if "Process crashed" in output: print("Android instrumentation reported a process crash")
    labels = ("Set up vault", "Unlock vault", "new vault screen", "native system credential prompt",
              "settled native credential editor", "credential key delivered", "credential field accepted input",
              "native credential window dismissed", "visible unlocked vault", "encrypted recovery acknowledgement", "protected chat loaded",
              "encrypted entry in the visible journal", "the saved entry rendered in the activity",
              "encrypted chat draft saved", "real Activity.onStop", "rejection of the late protected completion",
              "locked screen on return", "rendered lock screen with private text removed",
              "protected chat draft restored", "screen-off lock and redacted view",
              "screen picker button", "screen picker", "held upward swipe opened picker", "model import control",
              "vault restore control", "scroll fixtures saved", "scrollable notes", "vertical note scroll",
              "notes scroll position on return", "editable chat field", "journal draft editor", "chat draft retained on return",
              "sample journal rendered","open synthetic source","open original words","back to journal","sample chat rendered",
              "private search ready","return to journal list","new entry action",
              "note draft retained on return", "lock from screen picker", "locked chat and dismissed picker",
              *(f"{action} {page}" for action in ("destination", "screen choice") for page in ("Journal", "Discuss", "Search", "Calendar", "Settings", "Memory")))
    for stage in re.findall(r"Timed out waiting for (browse [A-Za-z0-9 ]{1,48}|memory [A-Za-z ]{1,48}|off-page draft [a-z ]{1,20})", output):
        print("Synthetic browsing stage:", stage)
    for label in labels:
        if "Timed out waiting for " + label in output: print("UI stage:", label)
    if "infinity maximum height constraints" in output or "infinity maximum width constraints" in output:
        print("UI measurement: unbounded nested scroll")
    for frame in re.findall(r"\bat (com\.nullxoid\.[\w.$<>]+\([\w.-]+:\d+\))", output)[:10]:
        print(frame)
    raise SystemExit(1)
PY
  then
    # Instrumentation may finish its target process normally. Report crash/ANR evidence separately.
    if [[ "$name" == nativePromptAndScreenLock ]]; then
      ad shell dumpsys activity exit-info "$app" > "$scratch/process-exits" 2>/dev/null || true
      python3 - "$scratch/process-exits" <<'PY'
import pathlib, re, sys
exits = pathlib.Path(sys.argv[1]).read_text(errors="replace")
print("Android exit reasons (disposable test app):", sorted(set(re.findall(
    r"reason=\d+\s+\((CRASH|CRASH NATIVE|ANR|LOW MEMORY|EXIT SELF|SIGNALED)\)", exits))) or "no matched reason")
PY
    fi
    return 1
  fi
  echo "PASS Android emulator: $name"
  if [[ "$name" == nativePromptAndScreenLock && "$stage" == m3 ]]; then
    echo "PASS Android emulator: Journal and Discuss swipes, screen picker, Search and Settings navigation, editor drafts and lock redaction"
  fi
}
failures=()
independent_check() {
  if ! run_check "$@"; then failures+=("$1"); fi
}
run_ui_check() {
  printf '%s' "$pin" | ad shell -T "run-as $app sh -c 'umask 077; cat > files/ci-transfer/credential'"
  independent_check nativePromptAndScreenLock
  if [[ "$stage" == m3 ]]; then
    mkdir -p build/journal-screens
    for screen in journal menu editor editor-ime discuss composer-ime history titles search milestone-day fast-scroll \
        alternate-journal alternate-menu alternate-editor alternate-editor-ime alternate-discuss alternate-composer-ime \
        calendar alternate-calendar memory alternate-memory alternate-fast-scroll locked confirmed; do
      if ad shell run-as "$app" test -s "files/screens/$screen.png"; then
        ad exec-out run-as "$app" cat "files/screens/$screen.png" > "build/journal-screens/$screen.png"
      else
        failures+=("missing-synthetic-$screen")
      fi
    done
    for screen in memory-review memory-detail; do
      if ad shell run-as "$app" test -s "files/screens/$screen.png"; then
        ad exec-out run-as "$app" cat "files/screens/$screen.png" > "build/journal-screens/$screen.png"
      fi
    done
    if [[ -s build/journal-screens/editor.png && -s build/journal-screens/journal.png ]] &&
       cmp -s build/journal-screens/editor.png build/journal-screens/journal.png; then
      failures+=("editor-capture-still-shows-journal")
    fi
  fi
}
upgrade_check() {
  local old_app=$1 old_tests=$2 uid generation wrapper original model_stamp
  local model_probe=no_backup/models/update-continuity.fixture
  local prepare=prepareArchive recover=recoverAfterFreshInstall reopen=reopenRestoredAfterProcessDeath
  if [[ "${EDGE_VAULT_BASE_VERSION:-2}" == 12 ]]; then
    [[ "$("$analyzer" manifest version-code "$old_app")" == 19 && "$("$analyzer" manifest version-code "$app_apk")" == 25 ]] || return 1
    prepare=prepareSchema12Archive
    recover=recoverSchema12AfterFreshInstall
    reopen=reopenRestoredSchema12AfterProcessDeath
  fi
  install_pair "$old_app" "$old_tests" || return 1
  echo "Preparing synthetic data on the prior disposable installation"
  run_check "$prepare" || return 1
  uid=$(ad shell run-as "$app" id -u | tr -d '\r') || return 1
  generation=$(ad exec-out run-as "$app" cat no_backup/ci-vault/current) || return 1
  [[ "$uid" =~ ^[0-9]+$ && "$generation" =~ ^v-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$ ]] || return 1
  wrapper="no_backup/ci-vault/$generation/device.wrap"
  original=$(ad shell run-as "$app" sha256sum "$wrapper" | awk '{print $1}') || return 1
  [[ "$original" =~ ^[0-9a-f]{64}$ ]] || return 1
  # The in-place check has no archive to import. The original DB and original device key stay installed.
  if [[ "${EDGE_VAULT_BASE_VERSION:-2}" -ge 5 ]]; then
    # Exercise Android's private model directory without fabricating a verified catalog model.
    ad shell run-as "$app" mkdir -p no_backup/models || return 1
    printf '%s' 'NullXoid synthetic model storage fixture' |
      ad shell -T "run-as $app sh -c 'cat > $model_probe'" || return 1
    model_stamp=$(ad shell run-as "$app" sha256sum "$model_probe" | awk '{print $1}') || return 1
    [[ "$model_stamp" =~ ^[0-9a-f]{64}$ ]] || return 1
    ad exec-out run-as "$app" cat files/ci-transfer/backup > "$scratch/backup" || return 1
    ad exec-out run-as "$app" cat files/ci-transfer/secret > "$scratch/secret" || return 1
  fi
  ad shell run-as "$app" rm files/ci-transfer/backup || return 1
  ad install -r -t "$app_apk" >/dev/null || return 1
  ad install -r -t "$test_apk" >/dev/null || return 1
  [[ "$(ad shell run-as "$app" id -u | tr -d '\r')" == "$uid" ]] ||
    { echo "FAILED Android emulator: package UID changed at update"; return 1; }
  if [[ "${EDGE_VAULT_BASE_VERSION:-2}" == 15 ]]; then run_check upgradeExistingV15WithoutRestore || return 1
  elif [[ "${EDGE_VAULT_BASE_VERSION:-2}" == 14 ]]; then run_check upgradeExistingV14WithoutRestore || return 1
  elif [[ "${EDGE_VAULT_BASE_VERSION:-2}" == 12 ]]; then run_check upgradeExistingV12WithoutRestore || return 1
  elif [[ "${EDGE_VAULT_BASE_VERSION:-2}" == 7 ]]; then run_check upgradeExistingV7WithoutRestore || return 1
  elif [[ "${EDGE_VAULT_BASE_VERSION:-2}" == 5 ]]; then run_check upgradeExistingV5WithoutRestore || return 1
  elif [[ "${EDGE_VAULT_BASE_VERSION:-2}" == 3 ]]; then run_check upgradeExistingV3WithoutRestore || return 1
  else run_check upgradeExistingV2WithoutRestore || return 1; fi
  [[ "$(ad shell run-as "$app" sha256sum "$wrapper" | awk '{print $1}')" == "$original" ]] ||
    { echo "FAILED Android emulator: update replaced the original wrapper"; return 1; }
  echo "PASS Android emulator: same-signer in-place debug APK update retained UID, original wrapper and vault records"
  if [[ "${EDGE_VAULT_BASE_VERSION:-2}" -ge 5 ]]; then
    [[ "$(ad shell run-as "$app" sha256sum "$model_probe" | awk '{print $1}')" == "$model_stamp" ]] ||
      { echo "FAILED Android emulator: model storage fixture changed on update"; return 1; }
    echo "PASS Android emulator: update preserved bytes in the private model directory"
    uninstall_pair || return 1
    install_pair || return 1
    ad shell run-as "$app" mkdir -p files/ci-transfer || return 1
    for field in backup secret; do
      ad shell -T "run-as $app sh -c 'umask 077; cat > files/ci-transfer/$field'" < "$scratch/$field" || return 1
    done
    run_check "$recover" || return 1
    ad shell am force-stop "$app"
    run_check "$reopen" || return 1
    echo "PASS Android emulator: authentic schema ${EDGE_VAULT_BASE_VERSION} archive restored into a fresh installation"
  fi
}

echo "Emulator API $(prop ro.build.version.sdk), ABI $(prop ro.product.cpu.abi)"
if [[ "$suite" == upgrade ]]; then
  [[ $# == 4 ]] && upgrade_check "$3" "$4"
  exit $?
fi
if [[ "$suite" == browsing ]]; then
  install_pair
  checks=com.nullxoid.android.edge.vault.JournalBrowsingChecks
  for test in chatDeletionAndEmptyTurns repeatedRequestsAndMissingEvidence longChatAndJournal memoryPrototype organizationLifecycle organizationRecovery memoryLifecycle memoryRecovery privatePlanningAndRecall linkedActivityProgress connectedPlanner overnightAndScheduleEdits fieldVoiceAndTimer reviewedPlanning reviewedMove climbLifecycle climbSessionCorrections climbLargeLedger universePagingAndSources connectedCardLifecycle vaultWideSearch searchAtScale largeEncryptedJournal largeJournalRecovery cancellationAndIndexes capacityPreservesDraft; do
    independent_check "$test"
  done
  [[ ${#failures[@]} == 0 ]]
  exit $?
fi
if [[ "$suite" == ui ]]; then
  if [[ "${EDGE_LARGE_TEXT:-0}" == 1 ]]; then
    ad shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
    for _ in {1..20}; do
      [[ "$(ad shell settings get secure navigation_mode | tr -d '\r')" == 2 ]] && break
      sleep .25
    done
    [[ "$(ad shell settings get secure navigation_mode | tr -d '\r')" == 2 ]]
    ad shell settings put system font_scale 1.45
    [[ "$(ad shell settings get system font_scale | tr -d '\r')" == 1.45 ]]
  fi
  install_pair
  python3 -c 'import secrets, sys; sys.stdout.buffer.write(secrets.token_bytes(32))' > "$scratch/secret"
  ad shell run-as "$app" mkdir -p files/ci-transfer
  ad shell -T "run-as $app sh -c 'umask 077; cat > files/ci-transfer/secret'" < "$scratch/secret"
  run_ui_check
else
if [[ $# == 4 ]]; then
  if ! upgrade_check "$3" "$4"; then failures+=("M2-to-M3-in-place-update"); fi
  uninstall_pair
elif [[ "$stage" == m3 ]]; then
  echo "PENDING Android emulator: M2 to M3 APK update requires both reference APKs"
fi
install_pair
run_check prepareArchive
independent_check deviceLockBlocksWrappingKey locked
ad shell am force-stop "$app"
independent_check reopenAndLoseDeviceWrapper
ad exec-out run-as "$app" cat files/ci-transfer/backup > "$scratch/backup"
ad exec-out run-as "$app" cat files/ci-transfer/secret > "$scratch/secret"
[[ -s "$scratch/backup" && "$(wc -c < "$scratch/secret")" -eq 32 ]]

# Both IDs were absent at entry, installed by this script, and the target is a checked AVD.
uninstall_pair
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
if [[ "$stage" == m3 ]]; then
  independent_check recoverV2ConversationsAndRejectRevokedWrites
  independent_check upgradePrototypeV3WithOriginalKey
  independent_check journalPermissionsCorrectionsAndMilestones
fi
if [[ "$suite" == full ]]; then run_ui_check; fi
fi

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
names = ("logcat", "backup") if (root / "backup").is_file() else ("logcat",)
for name in names:
    tail = b""
    with (root / name).open("rb") as source:
        while block := source.read(65536):
            block = tail + block
            if any(needle in block for needle in patterns):
                raise SystemExit(f"FAILED: synthetic canary in {name}")
            tail = block[-(max(map(len, patterns)) - 1):]
print("PASS Android emulator: synthetic canaries absent from " + ", ".join(names))
PY
if (( ${#failures[@]} )); then
  printf 'FAILED independent Android check: %s\n' "${failures[@]}"
  exit 1
fi
