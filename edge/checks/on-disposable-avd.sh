#!/usr/bin/env bash
# Run a command on a new CI-only emulator. Startup diagnostics precede creating any test credential.
set -euo pipefail
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_SERIAL=emulator-5554
export ANDROID_AVD_HOME="$RUNNER_TEMP/nullxoid-avds"
mkdir -p "$ANDROID_AVD_HOME"
name="edge_ci_${GITHUB_RUN_ID}_${GITHUB_RUN_ATTEMPT}"
image='system-images;android-35;google_apis;x86_64'
sudo chmod a+rw /dev/kvm
adb start-server
if ! timeout 540 sdkmanager "$image" emulator > "$RUNNER_TEMP/edge-sdk.log" 2>&1; then
  tail -n 15 "$RUNNER_TEMP/edge-sdk.log"
  exit 1
fi
# The hosted runner omits libpulse even for the emulator's -no-audio mode.
sudo apt-get -qq -o Acquire::Retries=3 update
sudo apt-get -qq -o Acquire::Retries=3 install --no-install-recommends \
    libpulse0 libx11-xcb1 libxkbcommon-x11-0 libxcb-cursor0 libxcb-xinerama0 libgl1
emulator -version
emulator -accel-check
printf 'no\n' | avdmanager create avd --name "$name" --package "$image" --device pixel_5
df -h "$ANDROID_AVD_HOME"
emulator -avd "$name" -port 5554 -memory 2048 -cores 2 -partition-size 2048 \
    -no-window -no-audio -no-snapshot -no-boot-anim -gpu software -feature -Vulkan \
    -camera-back none -camera-front none -no-metrics </dev/null > "$RUNNER_TEMP/edge-emu.log" 2>&1 &
emupid=$!
cleanup() {
  adb -s "$ANDROID_SERIAL" emu kill >/dev/null 2>&1 || true
  kill "$emupid" >/dev/null 2>&1 || true
}
trap cleanup EXIT
started=$SECONDS
while (( SECONDS - started < 420 )); do
  if ! kill -0 "$emupid" 2>/dev/null; then
    tail -n 45 "$RUNNER_TEMP/edge-emu.log"
    exit 1
  fi
  if timeout 5 adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' | grep -qx 1; then
    echo "Android emulator booted in $((SECONDS - started)) seconds."
    "$@"
    exit 0
  fi
  sleep 3
done
adb devices
tail -n 45 "$RUNNER_TEMP/edge-emu.log"
exit 1
