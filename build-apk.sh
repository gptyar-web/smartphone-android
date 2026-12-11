#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
sh ./gradlew clean assembleDebug
APK="app/build/outputs/apk/debug/app-debug.apk"
test -s "$APK"
cp "$APK" TelefonHooshmand-v1.0.0.apk
printf 'APK created: %s/TelefonHooshmand-v1.0.0.apk\n' "$PWD"
