#!/usr/bin/env bash
# Build, install and select ErgoKey on the connected emulator or device, then open the test app.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew --no-daemon :app:assembleDebug -q
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable dev.ergokey/.ErgoKeyService
adb shell ime set dev.ergokey/.ErgoKeyService
adb shell am force-stop dev.ergokey
adb shell am start -n dev.ergokey/.MainActivity
