#!/usr/bin/env bash
# The emulator is disposable. Keep the release apps offline for their entire lifetime.
set -euo pipefail
app=com.telefonhooshmand.app
offline() {
  adb shell cmd connectivity airplane-mode enable
  adb shell svc wifi disable
  adb shell svc data disable
  sleep 3
  test "$(adb shell settings get global airplane_mode_on | tr -d '\r')" = 1
  adb shell dumpsys connectivity > "$RUNNER_TEMP/net"
  if grep -Eq 'Active default network: [0-9]+' "$RUNNER_TEMP/net"; then
    echo 'Android emulator network is still active'
    exit 1
  fi
}
verify() {
  adb shell dumpsys package "$app" > "$RUNNER_TEMP/pkg"
  grep -F "versionCode=$1 " "$RUNNER_TEMP/pkg"
  grep -F "versionName=$2" "$RUNNER_TEMP/pkg"
  adb shell am start -W -n "$app/.MainActivity" > "$RUNNER_TEMP/start"
  grep -F 'Status: ok' "$RUNNER_TEMP/start"
  sleep 3
  adb shell pidof "$app"
  adb shell am force-stop "$app"
}
offline
adb install candidate/previous.apk
verify 219 2.1.8
adb install -r candidate/TelefonHooshmand-release.apk
verify 220 2.1.9
echo 'PASS: public APK 219 installed and upgraded in place to the signed 220 release candidate'
adb reboot
adb wait-for-device
for i in {1..100}; do
  if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]]; then break; fi
  sleep 2
done
test "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1
adb shell input keyevent 82
offline
verify 220 2.1.9
echo 'PASS: release version and launch after emulator reboot'
adb uninstall "$app"
adb install candidate/TelefonHooshmand-release.apk
verify 220 2.1.9
adb uninstall "$app"
echo 'PASS: signed candidate clean installation, launch and removal'
