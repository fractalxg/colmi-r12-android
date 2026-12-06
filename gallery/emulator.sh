#!/usr/bin/env bash
set -euo pipefail
mkdir -p gallery-diagnostics
trap 'adb logcat -d -s AndroidRuntime:E AppWidgetService:E GlanceAppWidget:E > gallery-diagnostics/logcat.txt || true' EXIT
adb root
adb wait-for-device
adb shell setprop persist.sys.locale pt-BR
adb shell setprop persist.sys.timezone UTC
adb reboot
adb wait-for-device
timeout 180 bash -c 'until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 2; done'
adb shell getprop persist.sys.locale | tr -d '\r' | grep -qx 'pt-BR'
adb install -r app/build/outputs/apk/debug/app-debug.apk
python3 gallery/capture.py
