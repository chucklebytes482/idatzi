#!/usr/bin/env bash
# Uji smoke emulator: aplikasi harus berjalan dan tidak crash.
# Dipanggil dari quality-gate.yml. android-emulator-runner menjalankan setiap baris
# script secara terpisah, jadi logika ada di sini, bukan di YAML.
set -euo pipefail

APP_PACKAGE="${APP_PACKAGE:-runee.fun.keyboard}"

adb wait-for-device
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell monkey -p "$APP_PACKAGE" -c android.intent.category.LAUNCHER 1
sleep 20

if ! adb shell pidof "$APP_PACKAGE" >/dev/null; then
  echo "::error::Aplikasi tidak berjalan setelah diluncurkan"
  adb logcat -d | tail -n 200 || true
  exit 1
fi

adb logcat -d > logcat.txt
if grep -q "Process: $APP_PACKAGE" logcat.txt; then
  echo "::error::Crash terdeteksi di logcat"
  grep -A 20 "FATAL EXCEPTION" logcat.txt | head -n 80
  exit 1
fi

adb exec-out screencap -p > smoke-screenshot.png
adb shell pidof "$APP_PACKAGE" || true
