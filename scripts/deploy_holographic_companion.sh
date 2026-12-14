#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ $# != 1 ]]; then
    echo "Usage: $0 adb-device-serial" >&2
    exit 2
fi
device=(adb -s "$1")
[[ "$("${device[@]}" get-state)" == device ]]
./gradlew :app:assembleDebug
"${device[@]}" install -r app/build/outputs/apk/debug/app-debug.apk
"${device[@]}" shell am start -W -n com.cortana.hologram/.MainActivity
echo "Grant overlay, notifications, microphone and accessibility only through Android settings."
